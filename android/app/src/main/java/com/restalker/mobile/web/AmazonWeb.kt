package com.restalker.mobile.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.restalker.mobile.core.MiniJson
import com.restalker.mobile.core.Stores
import com.restalker.mobile.core.Page
import java.io.ByteArrayInputStream
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The app's own browser for Amazon, used by the engine (another thread) through [Page]. Every call to the WebView happens on the main
 *  thread; the engine waits for the answer.
 *  The desktop's Amazon checkout (assets/engine: catalog.js, logic.js, content.js inside amz_part.js - unchanged copies) is put into each
 *  Amazon page after it has loaded, wrapped the way the desktop's other buying browsers do it (rk_phone.js). Its answers come back
 *  through a message channel that only amazon.com pages, main frame only, may use. It never leaves amazon.com: any other address the
 *  page tries to open is refused. Nothing is ever typed into a page by the app (no password, no card number). */
class AmazonWeb(private val appCtx: Context) : Page {
    private val main = Handler(Looper.getMainLooper())
    val ctxWrap = MutableContextWrapper(appCtx.applicationContext)
    lateinit var web: WebView
        private set
    @Volatile private var nav = 0
    @Volatile private var startedNav = -1
    private val token = ByteArray(9).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val script: String by lazy { build(appCtx, token) }
    /** 1.1.11: the desktop's page part for the other stores (store_content.js / bb_content.js), wrapped the way the desktop wraps
     *  it for its other buying browsers (multibuy.py _part_source) - made once per part. */
    private val storeScripts = ConcurrentHashMap<String, String>()
    /** 1.1.12 (the owner's phone, 2026-12-03: every look at another store answered "unknown question" - the words of the AMAZON part.
     *  A new page had been asked for, the browser said "it is there" for the end of the page BEFORE it, and the question went to that
     *  old page, an Amazon one). The page that is open when a new one is asked for is marked as old; a question is never put to a
     *  page that carries the mark - it waits for the new one. A new page never has the mark. */
    private val oldMark = "__rk_${token}_old"
    private fun markOld() { try { web.evaluateJavascript("try{window['$oldMark']=1}catch(e){}", null) } catch (e: Exception) { } }
    private fun scriptFor(u: Uri): String? {
        if (amazon(u)) return script
        val st = Stores.ofUrl(u.toString()) ?: return null
        return storeScripts.getOrPut(st.part) { buildStore(appCtx, token, st.part) }
    }
    private val pending = ConcurrentHashMap<String, AtomicReference<Map<String, Any?>?>>()
    private val latches = ConcurrentHashMap<String, CountDownLatch>()
    @Volatile private var loadDone = CountDownLatch(1)
    @Volatile private var commitDone = CountDownLatch(1)      // 1.1.5: the page asked for exists (its first content is in)
    @Volatile private var committedNav = -1
    @Volatile private var lastFinished = ""
    @Volatile var currentUrl = ""; private set
    @Volatile var available = true; private set
    var onPageShown: ((String) -> Unit)? = null

    /** 1.1.18: the browser identity this page lives in - null = the app's usual one (where you are signed in); a name = the
     *  WATCHING identity (web/WatchProfile.kt: not signed in anywhere, its own cookies, thrown away and made anew when a store
     *  refuses it). Set before [create]; [renew] moves the page to a new one. */
    @Volatile var profile: String? = null
    @Volatile private var profileOn = false
    @Volatile private var profCookies: CookieManager? = null
    @Volatile private var anon = false
    override fun sessionless(on: Boolean) { anon = on }
    /** The page is made anew in the identity [name] (main thread work; the old page is gone). */
    fun renew(name: String?) = onMain {
        try {
            val old = web
            val parent = old.parent as? android.view.ViewGroup
            try { old.stopLoading() } catch (e: Throwable) { }
            parent?.removeView(old)
            try { old.destroy() } catch (e: Throwable) { }
            profile = name
            web = newWebView(); baseNav = -1
            val (wPx, hPx) = sizePx()
            if (parent != null && !(PageHost.on && PageHost.attach(web, wPx, hPx))) parent.addView(web)
        } catch (e: Throwable) { }
        try { loadDone.countDown(); commitDone.countDown() } catch (e: Throwable) { }
    }

    /** Creates the WebView (main thread). */
    fun create() = onMain {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) available = false
        web = newWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(): WebView {
        val w = WebView(ctxWrap)
        profileOn = false; profCookies = null
        val pf = profile
        if (pf != null) try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val prof = androidx.webkit.ProfileStore.getInstance().getOrCreateProfile(pf)
                WebViewCompat.setProfile(w, pf)
                profCookies = prof.cookieManager; profileOn = true
            }
        } catch (e: Throwable) { profileOn = false; profCookies = null }
        val st = w.settings
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.databaseEnabled = true
        st.useWideViewPort = true
        st.loadWithOverviewMode = true
        st.builtInZoomControls = true
        st.displayZoomControls = false
        st.setSupportMultipleWindows(false)
        st.javaScriptCanOpenWindowsAutomatically = false
        st.mediaPlaybackRequiresUserGesture = true
        st.textZoom = 100
        st.cacheMode = WebSettings.LOAD_DEFAULT
        val own = st.userAgentString
        ownAgent = own
        applyFace(st, own, faceNow)                // (Amazon's desktop pages: the ones the desktop checkout is made for; 1.1.14: the other stores' page says what it is)
        (profCookies ?: CookieManager.getInstance()).let { cm -> try { cm.setAcceptCookie(true); cm.setAcceptThirdPartyCookies(w, true) } catch (e: Throwable) { } }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            // (1.1.11: the other stores' pages answer the app the same way - their own sites only, core/Stores.kt)
            val sites = LinkedHashSet<String>().apply { add("https://amazon.com"); add("https://*.amazon.com"); Stores.ALL.forEach { add("https://${it.host}"); add("https://*.${it.host}") } }
            WebViewCompat.addWebMessageListener(w, "RkHost", sites) { _, message, _, isMainFrame, _ ->
                if (!isMainFrame) return@addWebMessageListener
                val m = MiniJson.obj(message.data) ?: return@addWebMessageListener
                val id = m["id"] as? String ?: return@addWebMessageListener
                val ref = pending[id] ?: return@addWebMessageListener
                @Suppress("UNCHECKED_CAST")
                ref.set(when { m["none"] != null -> NONE; m["err"] != null -> mapOf("ok" to false, "error" to m["err"]); else -> (m["v"] as? Map<String, Any?>) ?: mapOf("ok" to false) })
                latches[id]?.countDown()
            }
        }
        // (1.1.19: a store's page that asks "can you do passkeys?" gets an answer here too - "no" - instead of a script error)
        try { passkeyAnswer(w, native = false) } catch (e: Throwable) { }
        w.webViewClient = Client()
        layoutDetached(w)
        return w
    }

    /** Not on screen: the page is still laid out at a desktop size (1280 x 2400 page pixels) so the checkout can see every button. */
    fun layoutDetached(w: View = web) {
        val (wPx, hPx) = sizePx()
        w.measure(View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY))
        w.layout(0, 0, wPx, hPx)
    }
    private fun sizePx(): Pair<Int, Int> { val d = appCtx.resources.displayMetrics.density; return (1280 * d).toInt() to (2400 * d).toInt() }

    /** 1.1.15: the page moves into the app's hidden window (web/PageHost.kt), where it is really drawn - at the same desktop size.
     *  -> false when this phone has no such window (the page stays as it was: laid out, never drawn). */
    fun host(): Boolean {
        var ok = false
        onMain { try { if (PageHost.on) { val (wPx, hPx) = sizePx(); ok = PageHost.attach(web, wPx, hPx) } } catch (e: Throwable) { } }
        return ok
    }
    val hosted: Boolean get() = try { PageHost.holds(web) } catch (e: Throwable) { false }

    /** A plain question to the page that is open (the report's facts, the tests): what the script returns, as text. */
    fun eval(js: String, timeoutMs: Long = 4_000): String? {
        val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
        onMain { try { web.evaluateJavascript(js) { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
        l.await(timeoutMs, TimeUnit.MILLISECONDS)
        val v = ref.get() ?: return null
        return try { org.json.JSONTokener(v).nextValue()?.toString() } catch (e: Exception) { v }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            return !allowed(request.url)                 // (true = refused: the app's browser stays on Amazon)
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            // 1.1.8 (data): while only LOOKING (pictures off), fonts and video are not fetched either - a look reads words and prices
            // 1.1.16 (data): nor are adverts, tracking and review / rich-content add-ons of other companies - never a store's own
            // parts, and never its own robot check (blocking that would only bring more checks)
            if (testSite == null) return if (lean && (HEAVY.containsMatchIn(request.url.path ?: "") || (!request.isForMainFrame && EXTRAS.containsMatchIn(request.url.host ?: ""))))
                WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0))) else null
            val hook = testSite ?: return null
            val r = hook(request.url.toString(), request.method ?: "GET")
            return if (r == null) WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            else WebResourceResponse(r.first, "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(r.second.toByteArray()))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            currentUrl = url; startedNav = nav
            synchronized(seen) { seen.add(Uri.parse(url).path ?: ""); while (seen.size > 50) seen.removeAt(0) }
        }

        // 1.1.5 (owner, 2026-11-24: "as soon as the program detects enough information ... it should move on to the next step"): the
        // Amazon part is put into the page the moment the NEW page exists (its first content is in), not when everything on it has
        // loaded - so the product page can be asked while it arrives. (Put in again when the page has finished: it does nothing twice.)
        override fun onPageCommitVisible(view: WebView, url: String) {
            currentUrl = url
            if (baseNav != nav) scriptFor(Uri.parse(url))?.let { view.evaluateJavascript(it, null) }
            if (startedNav == nav) { committedNav = nav; commitDone.countDown() }
        }

        override fun onPageFinished(view: WebView, url: String) {
            currentUrl = url
            if (baseNav != nav) scriptFor(Uri.parse(url))?.let { view.evaluateJavascript(it, null) }      // (1.1.9: not into the light look's empty document)
            lastFinished = url
            if (startedNav == nav) { commitDone.countDown(); loadDone.countDown() }       // (only the page asked for - not the end of the one before it)
            onPageShown?.invoke(url)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // the browser's page process ended (low memory): a new browser is made, the app keeps running
            // (1.1.14: the app has several pages now and all of them lose their page process together - each makes itself a new one;
            //  whatever goes wrong while doing so must not end the app: "true" tells Android the app carries on)
            try {
                val parent = view.parent as? android.view.ViewGroup
                parent?.removeView(view)
                try { view.destroy() } catch (e: Throwable) { }
                if (view === web) {
                    web = newWebView(); baseNav = -1
                    val (wPx, hPx) = sizePx()
                    if (!(PageHost.on && PageHost.attach(web, wPx, hPx))) parent?.addView(web)
                }
            } catch (e: Throwable) { }
            try { loadDone.countDown(); commitDone.countDown() } catch (e: Throwable) { }
            return true
        }
    }

    // ------------------------------------------------------------------ Page (called from the engine's thread)
    @Volatile var resting = false
        private set

    override fun rest() {
        if (!available || resting || com.restalker.mobile.BrowserShown.on) return
        resting = true
        onMain { try {
            // (1.1.9: the light look's small page has no script and no advert - it stays, only paused; any other page is closed as before)
            if (baseNav != nav) { web.stopLoading(); nav++; web.loadUrl("about:blank") }
            web.onPause(); web.pauseTimers() } catch (e: Exception) { } }
    }

    /** (also when the browser is shown to you) */
    fun wake() { if (resting) { resting = false; onMain { try { web.onResume(); web.resumeTimers() } catch (e: Exception) { } } } }

    // 1.1.14: see Page.yieldIf / Page.face / Page.facts
    @Volatile private var yieldF: (() -> Boolean)? = null
    override fun yieldIf(f: (() -> Boolean)?) { yieldF = f }
    private fun yielding(): Boolean = try { yieldF?.invoke() == true } catch (e: Exception) { false }
    /** Waits for [l] in short pieces, so the wait can be given up for a restock alert. */
    private fun awaitY(l: CountDownLatch, ms: Long): Boolean {
        val until = System.currentTimeMillis() + ms
        while (true) {
            val left = until - System.currentTimeMillis()
            if (left <= 0) return l.count == 0L
            if (l.await(minOf(left, 250L), TimeUnit.MILLISECONDS)) return true
            if (yielding()) return false
        }
    }
    @Volatile private var faceNow = "desktop"
    private var ownAgent = ""
    override fun face(f: String) {
        if (f == faceNow || (f != "tablet" && f != "desktop")) return
        faceNow = f
        onMain { try { applyFace(web.settings, ownAgent, f) } catch (e: Exception) { } }
    }
    override fun facts(): String {
        val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
        val js = "(function(){try{var t=(document.body&&document.body.innerText||'');return JSON.stringify({u:location.origin+location.pathname,t:(document.title||'').slice(0,70)," +
            "n:t.length,r:document.readyState,v:document.visibilityState,p:(typeof window['__rk_$token']==='function')," +
            // 1.1.16 (owner, 2026-12-06: "We don't need or want any location data to be stored or transmitted at all"): the page's first
            // words are NOT taken any more (at Walmart and Target they carry the town and ZIP the store shows) - a plain reason instead
            "k:(/robot or human|are you a human|verify (that )?you|captcha|access denied|unusual activity|press (&|and) hold/i.test(t.slice(0,4000))?'blocked':" +
            "/sign.?in|log.?in/i.test(document.title||'')?'sign-in needed':" +
            "/not found|does not exist|doesn.t exist|couldn.t find|no longer available/i.test((document.title||'')+' '+t.slice(0,300))?'not found':" +
            "(location.protocol==='chrome-error:'||/webpage not available/i.test(document.title||'')||t.length<200)?'cut off':'not read')})}catch(e){return ''}})()"
        onMain { try { web.evaluateJavascript(js) { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
        l.await(2, TimeUnit.SECONDS)
        val m = try { MiniJson.obj(org.json.JSONTokener(ref.get() ?: "").nextValue() as? String ?: "") } catch (e: Exception) { null } ?: return ""
        return "page ${m["u"]}, title \"${m["t"]}\", ${m["n"]} letters, ${m["r"]}, ${if (m["v"] == "visible") "drawn" else "not drawn"}, page part ${if (m["p"] == true) "in" else "NOT in"}, shown as $faceNow, reason: ${m["k"]}"
    }

    override fun goto(url: String, timeoutMs: Long): Boolean {
        if (!available) return false
        wake()
        val l = CountDownLatch(1)
        onMain { web.stopLoading(); markOld(); nav++; loadDone = l; web.loadUrl(url) }
        val ok = awaitY(l, timeoutMs)
        if (!ok) onMain { web.stopLoading() }
        Thread.sleep(250)                              // (the page's own scripts start; the part answers right after)
        return ok
    }

    /** 1.1.5: like [goto], but comes back as soon as the new page exists and the Amazon part is in it (the page is still arriving). */
    override fun open(url: String, timeoutMs: Long): Boolean {
        if (!available) return false
        wake()
        val c = CountDownLatch(1); val l = CountDownLatch(1)
        onMain { web.stopLoading(); markOld(); nav++; commitDone = c; loadDone = l; web.loadUrl(url) }
        val ok = awaitY(c, timeoutMs)
        if (!ok) onMain { web.stopLoading() }
        return ok
    }

    override fun ask(msg: Map<String, Any?>, timeoutMs: Long): Map<String, Any?>? {
        wake()                                         // (2.0: never ask a resting page - its scripts would not answer)
        val until = System.currentTimeMillis() + timeoutMs
        val json = MiniJson.write(msg)
        var injectedAgain = false
        while (System.currentTimeMillis() < until) {
            val id = token.take(6) + System.nanoTime().toString(36)
            val ref = AtomicReference<Map<String, Any?>?>(null); val l = CountDownLatch(1)
            pending[id] = ref; latches[id] = l
            val js = "(function(){var P=window.RkHost,f=window['__rk_$token'];if(!P)return 'nohost';" +
                "if(!f||window['$oldMark']){P.postMessage(JSON.stringify({id:'$id',none:1}));return 'none'}" +
                "try{f($json,{},function(v){P.postMessage(JSON.stringify({id:'$id',v:(v===undefined?null:v)}))})}catch(e){P.postMessage(JSON.stringify({id:'$id',err:String(e)}))}return 'asked'})()"
            onMain { web.evaluateJavascript(js, null) }
            val left = until - System.currentTimeMillis()
            if (!awaitY(l, minOf(left.coerceAtLeast(1), 6_000)) && yielding()) { pending.remove(id); latches.remove(id); return null }
            pending.remove(id); latches.remove(id)
            val v = ref.get()
            if (v != null && v !== NONE) return v
            if (v === NONE && !injectedAgain && (lastFinished.isNotEmpty() || committedNav == nav)) {      // the page is there but has no part: put it in again
                injectedAgain = true
                onMain { scriptFor(Uri.parse(web.url ?: ""))?.let { web.evaluateJavascript("if(!window['$oldMark']){" + it + "}", null) } }
            }
            Thread.sleep(150)
        }
        return null
    }

    /** 1.1.11: put ONCE (a request that presses a button). The page part is put in first when the page has none yet - that is not
     *  the request itself. null = no answer came (the page may have moved on because of the press). */
    override fun askOnce(msg: Map<String, Any?>, timeoutMs: Long): Map<String, Any?>? {
        wake()
        val until = System.currentTimeMillis() + timeoutMs
        val json = MiniJson.write(msg)
        // is the part there? (asked without the request; put in when missing - at most a few times while the page arrives)
        var tries = 0
        while (System.currentTimeMillis() < until && tries < 8) {
            val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
            onMain { try { web.evaluateJavascript("(typeof window['__rk_$token']==='function'&&!window['$oldMark'])?'yes':'no'") { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
            l.await(3, TimeUnit.SECONDS)
            if (ref.get()?.contains("yes") == true) break
            onMain { scriptFor(Uri.parse(web.url ?: ""))?.let { web.evaluateJavascript(it, null) } }
            tries++; Thread.sleep(250)
        }
        val id = token.take(6) + System.nanoTime().toString(36)
        val ref = AtomicReference<Map<String, Any?>?>(null); val l = CountDownLatch(1)
        pending[id] = ref; latches[id] = l
        val js = "(function(){var P=window.RkHost,f=window['__rk_$token'];if(!P)return 'nohost';" +
            "if(!f||window['$oldMark']){P.postMessage(JSON.stringify({id:'$id',none:1}));return 'none'}" +
            "try{f($json,{},function(v){P.postMessage(JSON.stringify({id:'$id',v:(v===undefined?null:v)}))})}catch(e){P.postMessage(JSON.stringify({id:'$id',err:String(e)}))}return 'asked'})()"
        onMain { web.evaluateJavascript(js, null) }
        l.await((until - System.currentTimeMillis()).coerceAtLeast(1), TimeUnit.MILLISECONDS)
        pending.remove(id); latches.remove(id)
        val v = ref.get()
        return if (v != null && v !== NONE) v else null
    }

    /** 1.1.11: the address of the page that is open (as the browser itself knows it - a page that moved without loading anew too). */
    override fun url(): String {
        val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
        onMain { try { ref.set(web.url) } catch (e: Exception) { } finally { l.countDown() } }
        l.await(2, TimeUnit.SECONDS)
        return ref.get() ?: currentUrl
    }

    // ------------------------------------------------------------------ 1.1.9: the light look (core/ListLook.kt)
    override fun canPeek(): Boolean = available
    private val peekJs: String by lazy { appCtx.assets.open("engine/rk_peek.js").bufferedReader().use { it.readText() } }
    private val peekKey = "__rkPeek_$token"
    private val BASE_URL = "https://www.amazon.com/robots.txt"
    /** The empty document of Amazon's own address the list is asked from is the one open right now (nothing was opened since). */
    @Volatile private var baseNav = -1

    /** Asks Amazon for one small answer (its list of all offers of a product) without opening a page: from an EMPTY document that
     *  only carries Amazon's address - nothing of Amazon's is loaded for it, no picture, no script. The answer is read as text by
     *  assets/engine/rk_peek.js. -> its result (ListLook.read), null when this phone's browser cannot do it. */
    override fun peek(url: String, timeoutMs: Long): Map<String, Any?>? = peekEarly(url, timeoutMs, -1.0)
    override fun peekEarly(url: String, timeoutMs: Long, stopCap: Double): Map<String, Any?>? {
        if (!available || !amazon(Uri.parse(url)) || url.contains('\'') || url.contains('\\')) return null
        val wall0 = System.currentTimeMillis(); var baseMs = 0L
        wake()
        if (baseNav != nav || !baseReady(150)) {
            // A small page of Amazon's own to ask from: its plain-text robots file (a few KB of text - no script, no picture, no
            // advert), so it can stay open between the light looks - the rest only pauses it. (An empty page made up on the phone was tried first: on the test phones with Android 13-16 the
            // question put from it never came back.)
            val l = CountDownLatch(1)
            onMain {
                try { web.stopLoading() } catch (e: Exception) { }
                markOld()
                nav++; baseNav = nav; loadDone = l; commitDone = CountDownLatch(1)
                web.loadUrl(BASE_URL)
            }
            l.await(8_000, TimeUnit.MILLISECONDS)
            // (the page before it - the blank page of the rest - may still be finishing: wait until THIS one is the one that is open,
            // or a question put into the other is lost when it is replaced)
            if (!baseReady(4_000)) { baseNav = -1; return mapOf("err" to "the small page for the question did not open", "base" to (System.currentTimeMillis() - wall0)) }
            baseMs = System.currentTimeMillis() - wall0
        }
        val id = token.take(6) + System.nanoTime().toString(36)
        val js = peekJs.replace("__KEY__", peekKey).replace("__ID__", id).replace("__URL__", url).replace("__REF__", "https://www.amazon.com/dp/" + (Uri.parse(url).getQueryParameter("asin") ?: "").filter { it.isLetterOrDigit() }.take(10))
            .replace("__TIMEOUT__", timeoutMs.coerceIn(2_000, 30_000).toString()).replace("__CRED__", if (anon) "omit" else "include")
            .replace("__STOP__", if (stopCap < 0 || stopCap.isNaN() || stopCap.isInfinite()) "-1" else String.format(java.util.Locale.US, "%.2f", stopCap.coerceIn(0.0, 1_000_000.0)))
        onMain { web.evaluateJavascript(js, null) }
        val ask = "(function(){var s=window['$peekKey'];return (s&&s.id==='$id'&&s.done)?JSON.stringify(s):''})()"
        val until = System.currentTimeMillis() + timeoutMs + 2_000
        while (System.currentTimeMillis() < until) {
            Thread.sleep(70)
            val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
            onMain { try { web.evaluateJavascript(ask) { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
            l.await(3, TimeUnit.SECONDS)
            val v = ref.get() ?: continue
            val text = try { org.json.JSONTokener(v).nextValue() as? String } catch (e: Exception) { null }
            if (text.isNullOrEmpty()) continue
            // (1.1.10: with how long the whole look took here, and how long getting the small page ready took)
            val m = MiniJson.obj(text) ?: return mapOf("err" to "the answer could not be read")
            return LinkedHashMap<String, Any?>(m).also { it["base"] = baseMs; it["wall"] = System.currentTimeMillis() - wall0 }
        }
        return mapOf("err" to "no answer in time", "ms" to timeoutMs, "base" to baseMs, "wall" to (System.currentTimeMillis() - wall0))
    }

    /** The page that is open is the light look's small one, and it has finished loading. */
    private fun baseReady(waitMs: Long): Boolean {
        val until = System.currentTimeMillis() + waitMs
        val ask = "(location.origin==='https://www.amazon.com'&&location.pathname==='/robots.txt'&&document.readyState==='complete')?'yes':'no'"
        while (true) {
            val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
            onMain { try { web.evaluateJavascript(ask) { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
            l.await(2, TimeUnit.SECONDS)
            if (ref.get()?.contains("yes") == true) return true
            if (System.currentTimeMillis() >= until) return false
            Thread.sleep(40)
        }
    }

    /** 1.1.14 (core/StoreLight.kt): a store's small data answer, asked from that store's own small text page - nothing is drawn. */
    /** 1.1.15: one POST of [json] to [url] from inside the small page [base] of the same site (its own address and cookies) - Best
     *  Buy's own add-to-cart request. Sent exactly once; -> (the answer's number, its text), null = not sent / no answer in time. */
    override fun postJson(base: String, url: String, json: String, timeoutMs: Long): Pair<Int, String>? {
        val u = Uri.parse(url)
        if (!available || !allowed(u) || !allowed(Uri.parse(base)) || url.contains('\'') || url.contains('\\') || amazon(u)) return null
        wake()
        if (!goto(base, 12_000)) return null
        val key = "__rkPost_$token"; val id = token.take(6) + System.nanoTime().toString(36)
        val body = org.json.JSONObject.quote(json)
        val js = "(function(){var k='$key';window[k]={id:'$id',done:false};try{fetch('$url',{method:'POST',credentials:'include',headers:{'content-type':'application/json; charset=UTF-8','accept':'application/json'},body:$body})" +
            ".then(function(r){return r.text().then(function(t){window[k]={id:'$id',done:true,status:r.status,text:String(t).slice(0,20000)}})})" +
            ".catch(function(e){window[k]={id:'$id',done:true,status:0,text:String(e)}})}catch(e){window[k]={id:'$id',done:true,status:0,text:String(e)}}})()"
        onMain { web.evaluateJavascript(js, null) }
        val ask = "(function(){var s=window['$key'];return (s&&s.id==='$id'&&s.done)?JSON.stringify(s):''})()"
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            Thread.sleep(80)
            val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
            onMain { try { web.evaluateJavascript(ask) { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
            l.await(3, TimeUnit.SECONDS)
            val text = try { org.json.JSONTokener(ref.get() ?: continue).nextValue() as? String } catch (e: Exception) { null }
            if (text.isNullOrEmpty()) continue
            val m = MiniJson.obj(text) ?: return null
            return ((m["status"] as? Number)?.toInt() ?: 0) to (m["text"] as? String ?: "")
        }
        return null
    }

    /** 1.1.15: this browser's cookies for [url] (only to read the place - store and zip - Target's own pages use; never logged). */
    override fun cookies(url: String): String = try { (profCookies ?: android.webkit.CookieManager.getInstance()).getCookie(url) ?: "" } catch (e: Throwable) { "" }
    /** 1.1.18: does this page really live in an identity of its own (the phone's browser part can keep one)? */
    val ownIdentity: Boolean get() = profileOn

    override fun fetchText(base: String, url: String, timeoutMs: Long): Pair<Int, String>? {
        val u = Uri.parse(url)
        if (!available || !allowed(u) || !allowed(Uri.parse(base)) || url.contains('\'') || url.contains('\\') || amazon(u)) return null
        wake()
        fun at(): Boolean {
            val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
            onMain { try { web.evaluateJavascript("(location.origin+location.pathname)") { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
            l.await(2, TimeUnit.SECONDS)
            return ref.get()?.trim('"') == base
        }
        if (!at()) { if (!goto(base, 12_000) && yielding()) return null; if (!at()) return null }
        val key = "__rkFetch_$token"; val id = token.take(6) + System.nanoTime().toString(36)
        val js = "(function(){var k='$key';window[k]={id:'$id',done:false};try{fetch('$url',{credentials:'include',headers:{'accept':'application/json, text/plain, */*'}})" +
            ".then(function(r){return r.text().then(function(t){window[k]={id:'$id',done:true,status:r.status,text:String(t).slice(0,600000)}})})" +
            ".catch(function(e){window[k]={id:'$id',done:true,status:0,text:String(e)}})}catch(e){window[k]={id:'$id',done:true,status:0,text:String(e)}}})()"
        onMain { web.evaluateJavascript(js, null) }
        val ask = "(function(){var s=window['$key'];return (s&&s.id==='$id'&&s.done)?JSON.stringify(s):''})()"
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            Thread.sleep(80)
            if (yielding()) return null
            val ref = AtomicReference<String?>(null); val l = CountDownLatch(1)
            onMain { try { web.evaluateJavascript(ask) { v -> ref.set(v); l.countDown() } } catch (e: Exception) { l.countDown() } }
            l.await(3, TimeUnit.SECONDS)
            val text = try { org.json.JSONTokener(ref.get() ?: continue).nextValue() as? String } catch (e: Exception) { null }
            if (text.isNullOrEmpty()) continue
            val m = MiniJson.obj(text) ?: return null
            return ((m["status"] as? Number)?.toInt() ?: 0) to (m["text"] as? String ?: "")
        }
        return null
    }

    override fun images(on: Boolean) { lean = !on; onMain { web.settings.blockNetworkImage = !on } }
    /** 1.1.8: stops what the page is still downloading (the page itself stays and can still be asked). */
    override fun stop() = onMain { try { web.stopLoading() } catch (e: Exception) { } }
    @Volatile private var lean = false

    private val seen = ArrayList<String>()
    override fun visited(): List<String> = synchronized(seen) { val l = seen.toList(); seen.clear(); l }

    fun destroy() = onMain { try { web.stopLoading(); (web.parent as? android.view.ViewGroup)?.removeView(web); web.destroy() } catch (e: Exception) {} }

    private fun onMain(f: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) { f(); return }
        val l = CountDownLatch(1)
        main.post { try { f() } finally { l.countDown() } }
        l.await(10, TimeUnit.SECONDS)
    }

    companion object {
        private val EXTRAS = Regex("(^|\\.)(doubleclick\\.net|googlesyndication\\.com|google-analytics\\.com|googletagmanager\\.com|googleadservices\\.com|" +
            "facebook\\.net|facebook\\.com|adsrvr\\.org|criteo\\.com|criteo\\.net|amazon-adsystem\\.com|scorecardresearch\\.com|demdex\\.net|omtrdc\\.net|" +
            "everesttech\\.net|bing\\.com|pinterest\\.com|pinimg\\.com|tiktok\\.com|snapchat\\.com|sc-static\\.net|quantummetric\\.com|contentsquare\\.net|" +
            "fullstory\\.com|hotjar\\.com|medallia\\.com|qualtrics\\.com|bazaarvoice\\.com|powerreviews\\.com|syndigo\\.com|salsify\\.com|youtube\\.com|" +
            "ytimg\\.com|vimeo\\.com|taboola\\.com|outbrain\\.com|rubiconproject\\.com|pubmatic\\.com|adnxs\\.com|yahoo\\.com|twitter\\.com|t\\.co|" +
            "branch\\.io|mparticle\\.com|segment\\.io|segment\\.com|newrelic\\.com|nr-data\\.net|go-mpulse\\.net|akstat\\.io)$", RegexOption.IGNORE_CASE)
        private val HEAVY = Regex("\\.(woff2?|ttf|otf|eot|mp4|webm|m3u8|mpd|m4s|m4v|mp3|aac)$", RegexOption.IGNORE_CASE)
        private val NONE = mapOf<String, Any?>("__none" to true)
        /** Tests only: a stand-in site answers every request (nothing reaches the real internet while it is set). */
        @Volatile var testSite: ((url: String, method: String) -> Pair<String, String>?)? = null

        /** The addresses the app's browser may open: Amazon's and (1.1.11) the other stores' own sites - Target, Walmart, Best Buy,
         *  GameStop, their sign-in pages included (core/Stores.kt). Anything else is refused. */
        fun allowed(u: Uri): Boolean = u.scheme == "https" && Stores.allowedHost(u.host)

        /** 1.1.19: a "no passkeys here" answer for a page whose browser has no passkey part at all (see BrowserActivity). It adds
         *  nothing where the browser has one, and it never claims a passkey exists. */
        const val PASSKEY_STUB = "(function(){try{if(!window.PublicKeyCredential){var f=function(){return Promise.resolve(false)};var P=function(){};P.isUserVerifyingPlatformAuthenticatorAvailable=f;P.isConditionalMediationAvailable=f;P.isExternalCTAP2SecurityKeySupported=f;" +
            "P.getClientCapabilities=function(){return Promise.resolve({})};window.PublicKeyCredential=P;window.__rkStub=1}}catch(e){}})();"
        /** Makes [w] able to answer a store's "can you do passkeys?" - [native]: by the browser's own passkey part when this phone
         *  has it; else (and where it has none) by the stand-in answer, put in before the page's own scripts run where the browser
         *  can do that, else when the page has arrived (passkeyLate). -> how, in words (for the report). */
        fun passkeyAnswer(w: WebView, native: Boolean): String {
            try {
                if (native && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
                    androidx.webkit.WebSettingsCompat.setWebAuthenticationSupport(w.settings, androidx.webkit.WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP)
                    return "the browser's own passkey part"
                }
            } catch (e: Throwable) { }
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    val sites = LinkedHashSet<String>().apply { Stores.ALL.forEach { add("https://${it.host}"); add("https://*.${it.host}") } }
                    WebViewCompat.addDocumentStartJavaScript(w, PASSKEY_STUB, sites)
                    return "a stand-in answer at the page's start"
                }
            } catch (e: Throwable) { }
            return "a stand-in answer when the page has arrived"
        }
        /** (the page has arrived: the stand-in answer once more - it does nothing where an answer is already there; stores only) */
        fun passkeyLate(w: WebView) { val u = w.url ?: return; if (Stores.ofUrl(u) != null) w.evaluateJavascript(PASSKEY_STUB, null) }

        /** Amazon's own pages (the Amazon checkout part and the light look belong there only). */
        fun amazon(u: Uri): Boolean {
            val h = (u.host ?: "").lowercase()
            return u.scheme == "https" && (h == "amazon.com" || h.endsWith(".amazon.com"))
        }

        /** The browser also tells sites it is an app's browser (the X-Requested-With header with the app's name, and "Android WebView"
         *  in its client hints). Both are switched to what desktop Chrome sends, where this phone's WebView allows it. */
        fun lookLikeChrome(st: WebSettings, own: String) {
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
                    androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(st, emptySet())
            } catch (e: Throwable) { }
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                    val major = Regex("Chrome/([0-9]+)").find(own)?.groupValues?.get(1) ?: "131"
                    fun bv(b: String, v: String) = androidx.webkit.UserAgentMetadata.BrandVersion.Builder().setBrand(b).setMajorVersion(v).setFullVersion("$v.0.0.0").build()
                    val md = androidx.webkit.UserAgentMetadata.Builder()
                        .setBrandVersionList(listOf(bv("Google Chrome", major), bv("Chromium", major), bv("Not_A Brand", "24")))
                        .setFullVersion("$major.0.0.0").setPlatform("Windows").setPlatformVersion("10.0.0").setArchitecture("x86")
                        .setModel("").setMobile(false).setBitness(64).setWow64(false).build()
                    androidx.webkit.WebSettingsCompat.setUserAgentMetadata(st, md)
                }
            } catch (e: Throwable) { }
        }

        /** 1.1.14: "tablet" = what the device is - Chrome on Android, its own version and model - without the two marks of an app's
         *  built-in browser ("; wv" and "Version/4.0") and without the word "Mobile", so a site sends its wide pages (the ones the
         *  desktop's page parts read), as it does to a tablet. Nothing is invented: the platform, the processor and the touch screen
         *  a site can see for itself now agree with what the browser says. "desktop" = a Windows PC, as until 1.1.13. */
        fun tabletAgent(own: String): String {
            // (exactly what Chrome itself sends from an Android tablet today: its short form - "Android 10; K" whatever the device -
            //  with its major version; the details go in the hints below, as Chrome sends them)
            val major = Regex("Chrome/([0-9]+)").find(own)?.groupValues?.get(1) ?: "131"
            return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
        }
        fun applyFace(st: WebSettings, own: String, face: String) {
            if (face != "tablet") { st.userAgentString = desktopAgent(own); lookLikeChrome(st, own); return }
            st.userAgentString = tabletAgent(own)
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
                    androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(st, emptySet())
            } catch (e: Throwable) { }
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                    val full = Regex("Chrome/([0-9.]+)").find(own)?.groupValues?.get(1) ?: "131.0.0.0"
                    val major = full.substringBefore('.')
                    fun bv(b: String, v: String, f: String) = androidx.webkit.UserAgentMetadata.BrandVersion.Builder().setBrand(b).setMajorVersion(v).setFullVersion(f).build()
                    val md = androidx.webkit.UserAgentMetadata.Builder()
                        .setBrandVersionList(listOf(bv("Google Chrome", major, full), bv("Chromium", major, full), bv("Not_A Brand", "24", "24.0.0.0")))
                        .setFullVersion(full).setPlatform("Android").setPlatformVersion(android.os.Build.VERSION.RELEASE ?: "13")
                        .setModel(android.os.Build.MODEL ?: "").setMobile(false).build()
                    androidx.webkit.WebSettingsCompat.setUserAgentMetadata(st, md)
                }
            } catch (e: Throwable) { }
        }

        fun desktopAgent(own: String): String {
            val chrome = Regex("Chrome/([0-9]+)").find(own)?.groupValues?.get(1) ?: "131"
            return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome.0.0.0 Safari/537.36"
        }

        /** 1.1.11: the desktop's page part for Target / Walmart / GameStop (store_content.js) or Best Buy (bb_content.js), UNCHANGED,
         *  wrapped exactly as the desktop wraps it for its other buying browsers (multibuy.py _part_source): `chrome` is a local
         *  stand-in, its answer function is registered on window under this browser's own random name (the same name the Amazon
         *  part uses on Amazon's pages - a page has one or the other), and its "already here" flag is under that name too. */
        fun buildStore(ctx: Context, token: String, part: String): String {
            val src = ctx.assets.open("engine/$part").bufferedReader().use { it.readText() }
            return wrapStore(src, token, part)
        }
        fun wrapStore(src: String, token: String, part: String): String {
            val flag = if (part == "bb_content.js") "__RK_BB_CONTENT__" else "__RK_ST_CONTENT__"
            return "(() => { const chrome = {runtime: {onMessage: {addListener(fn) { Object.defineProperty(window, '__rk_$token', {value: fn}); }}," +
                " sendMessage: () => Promise.resolve()}};\n" + src.replace(flag, "__rk_${token}_on") + "\n})();"
        }

        /** The page part, built exactly as the desktop builds it (multibuy.py _part_source), plus the phone wrapper. */
        fun build(ctx: Context, token: String): String {
            fun rd(f: String) = ctx.assets.open("engine/$f").bufferedReader().use { it.readText() }
            val bundle = rd("catalog.js") + "\n;\n" + rd("logic.js") + "\n;\n" + rd("content.js") +
                "\n;globalThis.__rkAmzEntry = () => { const e = purchaseEntry(); return e ? e.kind : null; };\n"
            val part = rd("amz_part.js").replace("/*__RK_AMZ_BUNDLE__*/", bundle).replace("__RK_AMZ_PART__", "__rk_${token}_on")
            return rd("rk_phone.js").replace("__TOKEN__", token).replace("/*__RK_PART__*/", part)
        }
    }
}
