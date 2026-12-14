package com.restalker.mobile.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.restalker.mobile.BrowserShown
import com.restalker.mobile.RkApp
import com.restalker.mobile.WatchService
import com.restalker.mobile.web.AmazonWeb

/** The app's Amazon browser on screen: to sign in to Amazon yourself, to finish a check Amazon shows, or to watch a checkout live.
 *  When watching is running it shows the very browser the watcher uses (watching pauses while it is on screen - also when you leave it
 *  with Home: it goes on again at once); otherwise a browser of its own (the sign-in is shared: the app keeps one set of Amazon
 *  cookies). Back goes back a page. Nothing is typed by the app. */
class BrowserActivity : Activity() {
    private var own: WebView? = null
    private lateinit var box: FrameLayout
    private lateinit var note: TextView
    private var url: String? = null
    private var loadedOnce = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 1.0.7: an app made for Android 16 is no longer told about Back through onBackPressed - it registers for it (Android 13+)
        if (android.os.Build.VERSION.SDK_INT >= 33)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        url = intent.getStringExtra(EXTRA_URL)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(24, 16, 24, 8); gravity = Gravity.CENTER_VERTICAL }
        note = TextView(this).apply {
            // (1.1.11: the other stores have their pages here too - the note names the store whose page was asked for)
            val other = com.restalker.mobile.core.Stores.ofUrl(url)
            text = if (url == SIGNIN_URL) "Sign in to Amazon yourself. Tick \"Keep me signed in\" so the app stays signed in."
                   else if (other != null && url == other.signin) "Sign in to ${other.name} yourself. Tick \"Keep me signed in\" so the app stays signed in. Nothing is typed by the app."
                   else if (other != null) "Restalker's browser at ${other.name}. Watching goes on; only ${other.name}'s own looks pause while this is open."
                   else "Restalker's Amazon browser - on a page of its own. Routine looks pause while it is open; a restock alert is still acted on."
            textSize = 14f; setTextColor(Color.DKGRAY); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val done = Button(this).apply { text = "Done"; setOnClickListener { finish() } }
        bar.addView(note); bar.addView(done)
        root.addView(bar)
        box = FrameLayout(this)
        root.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        // 1.0.7: from Android 15 on, an app is drawn under the status bar and the navigation bar (this screen's note and its Done button
        // sat under the clock and the battery mark, white on white). The bar and the page are kept clear of both, and of the keyboard;
        // the status bar's marks are dark, as the bar under them is white. Older Android keeps the bars to itself - nothing changes there.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                insets
            }
            val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(light, light)
            root.requestApplyInsets()
        }
        makeOwn()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private var targetHome = false; private var targetPressed = false
    private fun makeOwn() {
        val w = WebView(this)
        w.settings.javaScriptEnabled = true; w.settings.domStorageEnabled = true
        w.settings.useWideViewPort = true; w.settings.loadWithOverviewMode = true
        w.settings.builtInZoomControls = true; w.settings.displayZoomControls = false
        w.settings.databaseEnabled = true
        val agent = w.settings.userAgentString
        // (the same face the watcher's page shows that site - a sign-in or a passed check belongs to the browser that made it)
        val st0 = com.restalker.mobile.core.Stores.ofUrl(url)
        val face = if (st0 == null) "desktop" else (try { WatchService.instance?.engine?.buyFaceFor(st0.key) } catch (e: Exception) { null }) ?: "tablet"
        AmazonWeb.applyFace(w.settings, agent, face)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest) =
                request.isForMainFrame && !AmazonWeb.allowed(request.url)
            // (the page process ended - low memory: this screen closes instead of the whole app; open it again from where you came)
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                try { (view.parent as? ViewGroup)?.removeView(view); view.destroy() } catch (e: Throwable) { }
                own = null
                try { finish() } catch (e: Throwable) { }
                return true
            }
            override fun onPageFinished(view: WebView, u: String) {
                if (!targetHome || targetPressed || !Regex("^https://www\\.target\\.com/?(\\?.*)?$").matches(u)) return
                targetPressed = true
                // (the button is drawn a moment after the page: looked for up to 12 s; pressed once)
                view.evaluateJavascript("(function(){var n=0;var t=setInterval(function(){n++;var b=[].slice.call(document.querySelectorAll('button,a')).filter(function(e){var r=e.getClientRects();" +
                    "return r.length>0&&r[0].width>2&&/^sign in or create account$/i.test((e.innerText||'').trim())})[0];if(b){clearInterval(t);b.click()}else if(n>24)clearInterval(t)},500)})()", null)
            }
            override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                val hook = AmazonWeb.testSite ?: return null                    // (tests only: nothing reaches the real internet)
                val r = hook(request.url.toString(), request.method ?: "GET")
                return if (r == null) android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                else android.webkit.WebResourceResponse(r.first, "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), java.io.ByteArrayInputStream(r.second.toByteArray()))
            }
        }
        own = w
        box.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // 1.1.18 (read on the real store from a test phone, 2026-12-13 - the owner since 12-04: "I am still unable to complete the sign
        // in at target"): Target shows NO sign-in form at the address the app opened (its account page: a page without a form, or
        // "Loading content" for good; its sign-in address opened directly: sent back to the home page). From its HOME page its own
        // "Sign in or create account" button opens the form, every time. So Target's sign-in opens the home page, and that button is
        // pressed for you once (nothing is typed by the app - you sign in yourself).
        val tg = com.restalker.mobile.core.Stores.byKey("target")
        if (tg != null && url == tg.signin) { targetHome = true; w.loadUrl("https://www.target.com/") } else
        w.loadUrl(url ?: "https://www.amazon.com/")
    }

    // 1.1.14 (owner, 2026-12-03: "It appears to just be opening a single browser page that is shared by all of the watched items,
    // because I can see the page change and cycle through products ... the banner shows a static message not to touch the page
    // because there is an active checkout"): this screen has a page of its OWN, always. Watching goes on behind it on the watcher's
    // pages; only the site you have open here is left alone meanwhile (its looks pause - no page of it is asked for from two sides).
    // What you do here - a sign-in, a store's check - counts for the watcher's pages too: one app, one set of sign-ins.
    private var site: String? = null
    /** (the tests: this screen's own page) */
    val ownPage: WebView? get() = own
    override fun onStart() {
        super.onStart()
        if (own == null) makeOwn()
        // (the watcher rests its pages between looks, and Android's "pause the timers" counts for every page of the app: this
        //  page's must run while you use it - and the watcher does not rest its pages while this screen is shown)
        try { own?.onResume(); own?.resumeTimers() } catch (e: Exception) { }
        val other = com.restalker.mobile.core.Stores.ofUrl(url)
        site = other?.key ?: "amazon"
        BrowserShown.on = true
        WatchService.instance?.engine?.let { e -> if (site == "amazon") e.pausedFor = "Amazon is open in the app's browser" else e.userAt = site }
    }

    override fun onStop() {
        BrowserShown.on = false
        CookieManager.getInstance().flush()
        // 1.1.14: you signed in at a store here (you left its sign-in for another page of that store) - Other stores says "Signed in"
        try { com.restalker.mobile.core.Stores.noteBrowser(RkApp.store(), url, own?.url, System.currentTimeMillis())?.let { k ->
            RkApp.store().log("${com.restalker.mobile.core.Stores.byKey(k)?.name ?: k}: signed in (seen in the app's browser)."); RkApp.changed() } } catch (e: Exception) { }
        WatchService.instance?.engine?.let { e -> if (e.userAt == site) e.userAt = null; if (site == "amazon") e.pausedFor = null }
        // you may have signed in: checkouts may try again (if Amazon still wants a sign-in, it asks again and you are told)
        if (RkApp.store().settings().signinNeededAt > 0) { RkApp.store().setSettings { it.copy(signinNeededAt = 0) }; RkApp.store().log("Sign-in hold cleared (the browser was used).") }
        // (1.1.11: the same for a store that asked to sign in at its checkout)
        if (RkApp.store().settings().storeSigninAt.isNotEmpty()) { RkApp.store().setSettings { it.copy(storeSigninAt = emptyMap()) }; RkApp.store().log("Store sign-in hold cleared (the browser was used).") }
        // (1.1.11: a store you opened here - to sign in, or to pass its check yourself - is looked at again; 1.1.14: and what its
        //  check stopped is gone back for at once)
        com.restalker.mobile.core.Stores.ofUrl(url)?.let { st -> try { WatchService.instance?.engine?.send(com.restalker.mobile.core.Engine.Cmd.StoreOpened(st.key)) } catch (e: Exception) { } }
        // 1.1.15: Amazon was open here (its robot check, a sign-in) and is closed: the quick look and Amazon's pages are tried again now
        if (site == "amazon") try { WatchService.instance?.engine?.send(com.restalker.mobile.core.Engine.Cmd.StoreOpened("amazon")) } catch (e: Exception) { }
        // 1.1.15 (owner, 2026-12-04: "I am still unable to complete the sign in at target for some reason" - and the report could not
        // say where it stopped): a store's sign-in that was closed while still on a sign-in page leaves ONE line for the report - the
        // page's address without what follows "?" and its title. Nothing you typed, no name, no e-mail.
        try {
            val st = com.restalker.mobile.core.Stores.ofUrl(url)
            val end = own?.url
            if (st != null && url == st.signin && end != null && (st.isSignin(end) || com.restalker.mobile.core.Stores.ofUrl(end)?.key != st.key))
                RkApp.store().log("${st.name}: its sign-in was closed while not signed in - the page was " + end.substringBefore("?").take(90) + ", title \"" + (own?.title ?: "").take(60) + "\" (shown as " +
                    ((try { WatchService.instance?.engine?.buyFaceFor(st.key) } catch (e: Exception) { null }) ?: "tablet") + ").", quiet = true)
        } catch (e: Exception) { }
        super.onStop()
    }

    @Deprecated("Back goes back a page in the browser first.")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        val w = own
        if (w != null && w.canGoBack()) w.goBack() else finish()
    }

    override fun onDestroy() {
        own?.let { CookieManager.getInstance().flush(); it.destroy() }
        RkApp.store().log("Browser closed.")
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val SIGNIN_URL = "https://www.amazon.com/gp/sign-in.html"
    }
}
