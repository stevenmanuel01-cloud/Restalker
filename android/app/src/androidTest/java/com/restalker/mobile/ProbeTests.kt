package com.restalker.mobile

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.restalker.mobile.core.ListLook
import com.restalker.mobile.core.MiniJson
import com.restalker.mobile.web.AmazonWeb
import com.restalker.mobile.web.PageHost
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

/** 1.1.15 - NOT a test of the app: a look at the REAL stores from a test phone on the open internet (asked for by name only:
 *  "-e probe 1"; every other run skips it). It opens real product pages in the app's own browser part - no sign-in, nothing is
 *  added to a cart, nothing is ordered - and writes down what came back: what the page part reads, whether the page counts as
 *  drawn, how fast its timers run. The notes are read from the run's log. */
@RunWith(AndroidJUnit4::class)
class ProbeTests {
    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun arg(k: String): String? = InstrumentationRegistry.getArguments().getString(k)
    private fun say(s: String) {
        s.chunked(3000).forEach { Log.i("RKPROBE", it) }
        try { InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply { putString("stream", "\nRKPROBE " + s.take(6000)) }) } catch (e: Throwable) { }
    }
    private fun main(f: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync { f() }

    private val MEASURE = "window.__m={r:0,t:0,io:0};(function f(){__m.r++;requestAnimationFrame(f)})();(function g(){__m.t++;setTimeout(g,50)})();" +
        "try{new IntersectionObserver(function(e){__m.io+=e.length}).observe(document.documentElement)}catch(e){};'ok'"
    private val READ = "JSON.stringify({vis:document.visibilityState,raf:__m.r,timer:__m.t,io:__m.io,w:innerWidth,h:innerHeight,dpr:devicePixelRatio})"
    private fun measure(w: AmazonWeb, label: String) {
        w.eval(MEASURE); Thread.sleep(3_000)
        say("MEASURE $label (3 s: timer of 50 ms should count ~60, frames ~100+): " + w.eval(READ))
    }

    private val FACTS = "(function(){try{var q=function(s){return document.querySelectorAll(s).length};" +
        "var b=document.querySelector('.js-add-to-cart,[data-gtmdata*=\"productInfo\"]');" +
        "var money=[].slice.call(document.querySelectorAll('span,div,p,strong,b')).filter(function(e){return e.children.length==0&&/^\\s*\\$\\s*\\d[\\d,]*\\.\\d\\d\\s*$/.test(e.textContent||'')}).slice(0,8)" +
        ".map(function(e){return e.tagName+'.'+String(e.className||'').slice(0,50)+'|'+e.textContent.trim()+'|rects='+e.getClientRects().length+'|par='+String((e.parentElement&&e.parentElement.className)||'').slice(0,50)});" +
        "return JSON.stringify({u:location.href.slice(0,140),t:document.title.slice(0,80),rs:document.readyState,vis:document.visibilityState,len:(document.body&&document.body.innerText||'').length," +
        "h1:((document.querySelector('h1')||{}).innerText||'').slice(0,80),h2:((document.querySelector('h2.product-name,.product-name')||{}).innerText||'').slice(0,80)," +
        "atc:q('.js-add-to-cart'),gtm:q('[data-gtmdata]'),ip:q('[itemprop=\"price\"]'),ap:q('[class*=\"actual-price\" i]'),pp:q('[class*=\"primary-price\" i]'),tp:q('[data-test=\"product-price\"]')," +
        "btn:b?b.outerHTML.slice(0,900):'',money:money,txt:(document.body&&document.body.innerText||'').replace(/\\s+/g,' ').slice(0,400)})}catch(e){return 'ERR '+e}})()"

    private fun page(w: AmazonWeb, label: String, url: String, face: String, ask: Boolean = true, settle: Long = 0) {
        try {
            w.face(face)
            val t0 = System.currentTimeMillis()
            val ok = w.open(url, 35_000)
            val tOpen = System.currentTimeMillis() - t0
            var pdp: Map<String, Any?>? = null
            if (ask) pdp = try { w.ask(mapOf("bb" to "pdp", "want" to mapOf("sku" to null, "tokens" to emptyList<String>(), "forbid" to emptyList<String>(), "name" to ""), "ship" to true, "wait" to 10_000), 25_000) } catch (e: Exception) { mapOf("exception" to e.toString()) }
            val tAsk = System.currentTimeMillis() - t0
            say("PAGE $label [$face, drawn=${w.hosted}] open=$ok in ${tOpen} ms, answered after ${tAsk} ms\n  PART: " + (pdp?.let { MiniJson.write(it).take(1500) } ?: "(no answer)") + "\n  FACTS: " + (w.eval(FACTS, 6_000) ?: "(none)").take(2600))
            if (settle > 0) {
                Thread.sleep(settle)
                val again = if (ask) try { w.ask(mapOf("bb" to "pdp", "want" to mapOf("sku" to null, "tokens" to emptyList<String>(), "forbid" to emptyList<String>(), "name" to ""), "ship" to true, "wait" to 2_000), 10_000) } catch (e: Exception) { null } else null
                say("PAGE $label +${settle} ms\n  PART: " + (again?.let { MiniJson.write(it).take(900) } ?: "-") + "\n  FACTS: " + (w.eval(FACTS, 6_000) ?: "(none)").take(1800))
            }
        } catch (e: Throwable) { say("PAGE $label FAILED: $e") }
    }

    private fun fetch(w: AmazonWeb, label: String, base: String, url: String) {
        val r = try { w.fetchText(base, url, 20_000) } catch (e: Throwable) { null }
        say("FETCH $label: " + (if (r == null) "no answer" else "HTTP ${r.first}, ${r.second.length} letters: " + r.second.replace(Regex("\\s+"), " ").take(1400)))
    }

    @Test fun probe() {
        Assume.assumeTrue("asked for by name only", arg("probe") == "1")
        AmazonWeb.testSite = null
        WatchService.stop(ctx); Thread.sleep(1_500)
        val dev = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        try { dev.wakeUp() } catch (e: Throwable) { }
        say("PHONE Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), WebView " + (try { androidx.webkit.WebViewCompat.getCurrentWebViewPackage(ctx)?.versionName } catch (e: Throwable) { "?" }))
        val only = arg("only") ?: ""
        fun want(k: String) = only.isEmpty() || only.split(",").contains(k)

        // ---- 1) a page that belongs to no window (as until 1.1.14) against a page in the app's hidden window
        val plain = AmazonWeb(ctx); plain.create()
        var started = false
        main { started = PageHost.start(ctx) }
        say("HIDDEN WINDOW started=$started ${PageHost.text()}")
        val drawn = AmazonWeb(ctx); drawn.create(); val placed = drawn.host()
        say("HIDDEN WINDOW page placed=$placed hosted=${drawn.hosted}")
        if (want("measure")) {
            plain.goto("https://www.gamestop.com/robots.txt", 20_000); measure(plain, "no window, screen on")
            drawn.goto("https://www.gamestop.com/robots.txt", 20_000); measure(drawn, "hidden window, screen on")
            try { dev.sleep(); Thread.sleep(4_000) } catch (e: Throwable) { say("screen off failed: $e") }
            measure(plain, "no window, screen OFF"); measure(drawn, "hidden window, screen OFF")
            Thread.sleep(20_000)
            measure(drawn, "hidden window, screen OFF for 25 s")
            try { dev.wakeUp(); Thread.sleep(1_500) } catch (e: Throwable) { }
            measure(drawn, "hidden window, screen on again")
        }

        // ---- 2) the real stores
        val gsLong = "https://www.gamestop.com/toys-games/trading-cards/products/magic-the-gathering-secrets-of-strixhaven-collector-booster-box/20033176.html"
        val gsShort = "https://www.gamestop.com/toys-games/trading-cards/products/magic-the-gathering-the-hobbit-collector-booster-box/446252.html"
        if (want("gamestop")) {
            page(plain, "GameStop product (long number), NOT drawn", gsLong, "desktop", settle = 6_000)
            page(drawn, "GameStop product (long number)", gsLong, "desktop", settle = 6_000)
            page(drawn, "GameStop product (short number)", gsShort, "desktop")
            page(drawn, "GameStop product (long number) as tablet", gsLong, "tablet")
            page(drawn, "GameStop cart (empty)", "https://www.gamestop.com/cart/", "desktop", ask = false)
            drawn.face("desktop")
            val tile = "https://www.gamestop.com/on/demandware.store/Sites-gamestop-us-Site/default/Tile-GetProductsJSON?data="
            fetch(drawn, "GameStop quick check, the PC's way (numbers with commas)", "https://www.gamestop.com/robots.txt", tile + "20033176%2C446252%2C20036547%2C20037511&useTileImage=false")
            fetch(drawn, "GameStop quick check, the app's way until 1.1.14 (a list)", "https://www.gamestop.com/robots.txt", tile + java.net.URLEncoder.encode("[\"20033176\",\"446252\"]", "UTF-8") + "&useTileImage=false")
        }
        if (want("target")) {
            page(drawn, "Target product (live link)", "https://www.target.com/p/magic-the-gathering-star-trek-beam-me-up-bundle/-/A-1012944771", "tablet")
            page(drawn, "Target product (the link the PC also finds dead)", "https://www.target.com/p/-/A-1008962948", "tablet")
            page(drawn, "Target account (asks to sign in)", "https://www.target.com/account", "tablet", ask = false, settle = 5_000)
            page(drawn, "Target product (live link) as desktop", "https://www.target.com/p/magic-the-gathering-star-trek-beam-me-up-bundle/-/A-1012944771", "desktop")
        }
        if (want("bestbuy")) {
            page(drawn, "Best Buy product (new kind of link)", "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7", "tablet")
            page(drawn, "Best Buy product (old kind of link)", "https://www.bestbuy.com/site/wizards-of-the-coast-magic-the-gathering-edge-of-eternities-collector-booster-box-12-packs/6620416.p?skuId=6620416", "tablet")
            page(drawn, "Best Buy product (new kind of link) as desktop", "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7", "desktop")
            drawn.face("tablet")
            fetch(drawn, "Best Buy quick check (prices)", "https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/api/3.0/priceBlocks?skus=6620416,6678107,6678101")
            fetch(drawn, "Best Buy quick check (button words)", "https://www.bestbuy.com/robots.txt",
                "https://www.bestbuy.com/api/tcfb/model.json?paths=" + java.net.URLEncoder.encode("[[\"shop\",\"buttonstate\",\"v5\",\"item\",\"skus\",[6620416,6678107,6678101],\"conditions\",\"NONE\",\"destinationZipCode\",\"10001\",\"storeId\",\"\",\"context\",\"cyp\",\"addAll\",\"false\"]]", "UTF-8") + "&method=get")
        }
        if (only.split(",").contains("deep")) {
            // a page of its own (as the app's sign-in window makes it), with what the page itself complains about written down
            val SEE2 = "(function(){try{var vis=function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&r[0].height>2};" +
                "var ins=[].slice.call(document.querySelectorAll('input,select')).filter(vis).slice(0,12).map(function(e){return (e.type||e.tagName)+':'+(e.name||e.id||'').slice(0,30)});" +
                "var bt=[].slice.call(document.querySelectorAll('button,a[role=button],input[type=submit]')).filter(vis).slice(0,12).map(function(e){return (e.innerText||e.value||e.getAttribute('aria-label')||'').trim().slice(0,40)});" +
                "return JSON.stringify({u:location.href.slice(0,120),t:document.title.slice(0,80),len:(document.body&&document.body.innerText||'').length,inputs:ins,buttons:bt," +
                "pk:(typeof window.PublicKeyCredential),words:(document.body&&document.body.innerText||'').replace(/\\s+/g,' ').slice(0,300)})}catch(e){return 'ERR '+e}})()"
            fun raw(label: String, url: String, face: String?, webauthn: Boolean, waitMs: Long, after: String? = null) {
                try {
                    var w: android.webkit.WebView? = null
                    val notes = java.util.Collections.synchronizedList(ArrayList<String>())
                    main {
                        val v = android.webkit.WebView(ctx); w = v
                        v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true; v.settings.databaseEnabled = true
                        val own = v.settings.userAgentString
                        if (face != null) AmazonWeb.applyFace(v.settings, own, face)
                        if (webauthn) try {
                            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_AUTHENTICATION))
                                androidx.webkit.WebSettingsCompat.setWebAuthenticationSupport(v.settings, androidx.webkit.WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP)
                            else notes.add("WEB_AUTHENTICATION not supported by this WebView")
                        } catch (e: Throwable) { notes.add("webauthn: $e") }
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
                        v.webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && notes.size < 14) notes.add("console: " + m.message().take(200) + " @" + (m.sourceId() ?: "").takeLast(50))
                                return true
                            }
                        }
                        v.webViewClient = object : android.webkit.WebViewClient() {
                            override fun onReceivedError(view: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) {
                                if (notes.size < 14) notes.add("load error ${e.errorCode} ${e.description} " + (if (r.isForMainFrame) "MAIN " else "") + r.url.toString().take(90))
                            }
                            override fun onReceivedHttpError(view: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceResponse) {
                                if (notes.size < 14 && (r.isForMainFrame || e.statusCode >= 403)) notes.add("http ${e.statusCode} " + (if (r.isForMainFrame) "MAIN " else "") + r.url.toString().take(90))
                            }
                        }
                        v.layout(0, 0, 1080, 1920)
                        v.loadUrl(url)
                    }
                    Thread.sleep(waitMs)
                    fun ev(js: String): String {
                        val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                        main { try { w!!.evaluateJavascript(js) { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }
                        l.await(20, java.util.concurrent.TimeUnit.SECONDS); return (ref.get() ?: "(none)")
                    }
                    say("DEEP $label [face=${face ?: "the phone's own"}, passkeys=${webauthn}] " + ev(SEE2).take(1500) + "\n  NOTES: " + notes.joinToString(" | ").take(2200))
                    if (after != null) say("DEEP $label -> " + ev(after).take(3000))
                    main { try { w?.destroy() } catch (e: Throwable) { } }
                } catch (e: Throwable) { say("DEEP $label FAILED: $e") }
            }
            val tgLogin = "https://www.target.com/login?client_id=ecom-web-1.0.0&ui_namespace=ui-default&back_button_action=browser&keep_me_signed_in=true&kmsi_default=false&actions=create_session_signin"
            raw("Target sign-in address", tgLogin, "tablet", false, 18_000)
            raw("Target sign-in address", tgLogin, "desktop", false, 18_000)
            raw("Target sign-in address", tgLogin, "tablet", true, 18_000)
            raw("Target sign-in address", tgLogin, "desktop", true, 18_000)
            raw("Target sign-in address", tgLogin, null, false, 18_000)
            raw("Target sign-in address", tgLogin, null, true, 18_000)
            val bb = "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7"
            raw("Best Buy product page", bb, null, false, 12_000)
            // the product page asked for as a small request from Best Buy's own small page (the way its quick check is asked)
            val FETCH = "(function(){window.__f='wait';fetch('$bb',{credentials:'include'}).then(function(r){return r.text().then(function(t){var m=/\"sku(?:Id)?\"\\s*:\\s*\"?(\\d{5,9})/.exec(t);var pr=/\"(?:customerPrice|currentPrice)\"\\s*:\\s*([\\d.]+)/.exec(t);" +
                "window.__f=JSON.stringify({status:r.status,len:t.length,title:(/<title[^>]*>([^<]{0,90})/.exec(t)||[])[1]||'',sku:m&&m[1],price:pr&&pr[1],atc:/add to cart/i.test(t),soldout:/sold out|coming soon|unavailable nearby/i.test(t)})})}).catch(function(e){window.__f='ERR '+e});return 'asked'})()"
            raw("Best Buy small page, then its product page as a small request", "https://www.bestbuy.com/robots.txt", "tablet", false, 6_000, FETCH)
            Thread.sleep(9_000)
            // Amazon's quick look: the same question asked from Amazon's small page (as the app does) and from a product's own page
            fun amz(label: String, base: String, n: Int, gapMs: Long) {
                try {
                    var w: android.webkit.WebView? = null
                    main { val v = android.webkit.WebView(ctx); w = v; v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true
                        AmazonWeb.applyFace(v.settings, v.settings.userAgentString, "desktop"); v.layout(0, 0, 1080, 1920); v.loadUrl(base) }
                    Thread.sleep(9_000)
                    val asins = listOf("B0GXC89N66", "B0H6H2VXJB", "B0GWS8DC8C", "B0FP44WBMF", "B0DTRPG4NC", "B09SVPC9BH")
                    val out = StringBuilder(); var ok = 0; var refused = 0; var other = 0; var first = -1
                    for (i in 0 until n) {
                        val a = asins[i % asins.size]
                        val js = "(function(){window.__q='wait';fetch('https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=$a&pc=dp',{credentials:'include',cache:'no-store',referrer:'https://www.amazon.com/dp/$a'}).then(function(r){return r.text().then(function(t){" +
                            "window.__q=r.status+':'+t.length+':'+(/id=\"aod-offer\"|aod-container|all-offers-display|aod-pinned-offer/.test(t)?'list':(/api-services-support@amazon\\.com|Type the characters you see|validateCaptcha|not a robot/i.test(t.slice(0,12000))?'robot':'other'))})}).catch(function(e){window.__q='ERR'});return 1})()"
                        main { try { w!!.evaluateJavascript(js, null) } catch (e: Throwable) { } }
                        Thread.sleep(gapMs)
                        val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                        main { try { w!!.evaluateJavascript("window.__q") { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }
                        l.await(5, java.util.concurrent.TimeUnit.SECONDS)
                        val r = (ref.get() ?: "").trim('"')
                        when { r.endsWith(":list") -> ok++; r.endsWith(":robot") -> { refused++; if (first < 0) first = i + 1 }; else -> other++ }
                        if (i < 6 || r.endsWith(":robot") && refused <= 3 || !r.endsWith(":list") && other <= 3) out.append(" #${i + 1}=$r")
                    }
                    say("AMAZON QUICK LOOK $label: $n asked every ${gapMs / 1000} s - answered with the list $ok, refused (robot check) $refused (the first at #$first), other $other;$out")
                    main { try { w?.destroy() } catch (e: Throwable) { } }
                } catch (e: Throwable) { say("AMAZON QUICK LOOK $label FAILED: $e") }
            }
            amz("from Amazon's small page (the app's way)", "https://www.amazon.com/robots.txt", 60, 4_000)
            amz("from a product's own page", "https://www.amazon.com/dp/B0GXC89N66", 60, 4_000)
        }
        if (only.split(",").contains("deep2")) {
            fun mk(face: String?, url: String, notes: MutableList<String>): android.webkit.WebView {
                var w: android.webkit.WebView? = null
                main {
                    val v = android.webkit.WebView(ctx); w = v
                    v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true; v.settings.databaseEnabled = true
                    if (face != null) AmazonWeb.applyFace(v.settings, v.settings.userAgentString, face)
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
                    v.webViewClient = object : android.webkit.WebViewClient() {
                        override fun onReceivedError(view: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) {
                            if (notes.size < 10 && r.isForMainFrame) notes.add("load error ${e.description}") }
                        override fun onReceivedHttpError(view: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceResponse) {
                            if (notes.size < 10 && (r.isForMainFrame || e.statusCode == 435 || e.statusCode == 403)) notes.add("http ${e.statusCode} " + r.url.toString().take(70)) }
                    }
                    v.layout(0, 0, 1080, 1920); v.loadUrl(url)
                }
                return w!!
            }
            fun ev(w: android.webkit.WebView, js: String): String {
                val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                main { try { w.evaluateJavascript(js) { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }
                l.await(20, java.util.concurrent.TimeUnit.SECONDS); return (ref.get() ?: "(none)")
            }
            val SEE3 = "(function(){try{var vis=function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&r[0].height>2};" +
                "var ins=[].slice.call(document.querySelectorAll('input')).filter(vis).slice(0,10).map(function(e){return (e.type)+':'+(e.name||e.id||'').slice(0,24)});" +
                "var bt=[].slice.call(document.querySelectorAll('button,a')).filter(vis).map(function(e){return (e.innerText||'').trim().slice(0,30)}).filter(function(t){return /sign|account|continue|password|passkey|code/i.test(t)}).slice(0,12);" +
                "return JSON.stringify({u:location.href.slice(0,90),t:document.title.slice(0,60),len:(document.body&&document.body.innerText||'').length,inputs:ins,buttons:bt})}catch(e){return 'ERR '+e}})()"
            fun click(w: android.webkit.WebView, re: String) = ev(w, "(function(){var e=[].slice.call(document.querySelectorAll('button,a')).filter(function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&$re.test((e.innerText||'').trim())})[0];if(!e)return 'no such button';e.click();return 'pressed: '+(e.innerText||'').trim().slice(0,40)})()")
            // Target: from its home page, the way a person goes - "Sign in or create account", then "Sign in" (nothing is typed)
            for (face in listOf<String?>("tablet", "desktop", null)) {
                try {
                    val notes = java.util.Collections.synchronizedList(ArrayList<String>())
                    val w = mk(face, "https://www.target.com/", notes); Thread.sleep(14_000)
                    val a1 = ev(w, SEE3); val c1 = click(w, "/^sign in or create account$/i"); Thread.sleep(5_000)
                    val a2 = ev(w, SEE3); val c2 = click(w, "/^sign in$|^sign in or create account$/i"); Thread.sleep(14_000)
                    val a3 = ev(w, SEE3)
                    say("TARGET BY HAND [face=${face ?: "the phone's own"}]\n  home: $a1\n  $c1 -> $a2\n  $c2 -> $a3\n  NOTES: " + notes.joinToString(" | ").take(900))
                    main { try { w.destroy() } catch (e: Throwable) { } }
                } catch (e: Throwable) { say("TARGET BY HAND FAILED: $e") }
            }
            // Best Buy: its product page asked for as a small request from its own small page
            try {
                val notes = java.util.Collections.synchronizedList(ArrayList<String>())
                val w = mk("tablet", "https://www.bestbuy.com/robots.txt", notes); Thread.sleep(7_000)
                for (u in listOf("https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7",
                                 "https://www.bestbuy.com/site/wizards-of-the-coast-magic-the-gathering-edge-of-eternities-collector-booster-box-12-packs/6620416.p?skuId=6620416")) {
                    ev(w, "(function(){window.__f='wait';fetch('$u',{credentials:'include'}).then(function(r){return r.text().then(function(t){var m=/\"sku(?:Id)?\"\\s*:\\s*\"?(\\d{5,9})/.exec(t);var pr=/\"(?:customerPrice|currentPrice)\"\\s*:\\s*([\\d.]+)/.exec(t);" +
                        "window.__f=JSON.stringify({status:r.status,len:t.length,title:((/<title[^>]*>([^<]{0,90})/.exec(t)||[])[1]||''),sku:m&&m[1],price:pr&&pr[1],atc:/add to cart/i.test(t),soldout:/sold out|coming soon/i.test(t)})})}).catch(function(e){window.__f='ERR '+e});return 1})()")
                    Thread.sleep(12_000)
                    say("BEST BUY PAGE AS A SMALL REQUEST ${u.takeLast(28)}: " + ev(w, "window.__f").take(600))
                }
                main { try { w.destroy() } catch (e: Throwable) { } }
            } catch (e: Throwable) { say("BEST BUY SMALL REQUEST FAILED: $e") }
            // Amazon's quick look, a long run: with this browser's Amazon cookies (the app's way) until Amazon refuses; then the same
            // question WITHOUT cookies, to see whether the refusal belongs to the browser's Amazon session or to the internet address
            try {
                val notes = java.util.Collections.synchronizedList(ArrayList<String>())
                val w = mk("desktop", "https://www.amazon.com/robots.txt", notes); Thread.sleep(8_000)
                val asins = listOf("B0GXC89N66", "B0H6H2VXJB", "B0GWS8DC8C", "B0FP44WBMF", "B0DTRPG4NC", "B09SVPC9BH", "B0GXCKVJ6W", "B0H6H8KS14", "B0BVT771M5", "B0HNTNV94J")
                fun ask(i: Int, cred: String): String {
                    val a = asins[i % asins.size]
                    ev(w, "(function(){window.__q='wait';fetch('https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=$a&pc=dp',{credentials:'$cred',cache:'no-store',referrer:'https://www.amazon.com/dp/$a'}).then(function(r){return r.text().then(function(t){" +
                        "window.__q=r.status+':'+t.length+':'+(/id=\"aod-offer\"|aod-container|all-offers-display|aod-pinned-offer/.test(t)?'list':(/api-services-support@amazon\\.com|Type the characters you see|validateCaptcha|not a robot/i.test(t.slice(0,12000))?'robot':'other'))})}).catch(function(e){window.__q='ERR'});return 1})()")
                    Thread.sleep(2_600)
                    return ev(w, "window.__q").trim('"')
                }
                var ok = 0; var refused = 0; var other = 0; var first = -1; val t0 = System.currentTimeMillis(); val trail = StringBuilder()
                var i = 0
                while (i < 520 && refused < 6) {
                    val r = ask(i, "include"); i++
                    when { r.endsWith(":list") -> ok++; r.endsWith(":robot") -> { refused++; if (first < 0) first = i; trail.append(" #$i=$r") }; else -> { other++; if (other <= 4) trail.append(" #$i=$r") } }
                }
                say("AMAZON LONG RUN with cookies: $i asked every 3 s in ${(System.currentTimeMillis() - t0) / 60_000} min - the list $ok, refused $refused (the first at #$first), other $other;$trail")
                var ok2 = 0; var ref2 = 0; var oth2 = 0; val tr2 = StringBuilder()
                for (k in 0 until 40) { val r = ask(k, "omit"); when { r.endsWith(":list") -> ok2++; r.endsWith(":robot") -> ref2++; else -> oth2++ }; if (k < 4) tr2.append(" #${k + 1}=$r") }
                say("AMAZON WITHOUT cookies right after (40 asked): the list $ok2, refused $ref2, other $oth2;$tr2")
                var ok3 = 0; var ref3 = 0; var oth3 = 0
                for (k in 0 until 12) { val r = ask(k, "include"); when { r.endsWith(":list") -> ok3++; r.endsWith(":robot") -> ref3++; else -> oth3++ } }
                say("AMAZON WITH cookies again (12 asked): the list $ok3, refused $ref3, other $oth3")
                main { try { w.destroy() } catch (e: Throwable) { } }
            } catch (e: Throwable) { say("AMAZON LONG RUN FAILED: $e") }
        }
        if (only.split(",").contains("direct")) {
            // Amazon's own Buy Now address for ONE offer taken from its offers list (not signed in: nothing can be ordered) - where does Amazon send it?
            for (asin in listOf("B00MNV8E0C", "B07FZ8S74R", "B0GXC89N66")) {
                try {
                    var w: android.webkit.WebView? = null
                    val seen = java.util.Collections.synchronizedList(ArrayList<String>())
                    main { val v = android.webkit.WebView(ctx); w = v; v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true
                        AmazonWeb.applyFace(v.settings, v.settings.userAgentString, "desktop")
                        v.webViewClient = object : android.webkit.WebViewClient() {
                            override fun onPageStarted(view: android.webkit.WebView, url: String, f: android.graphics.Bitmap?) { if (seen.size < 12) seen.add(url.substringBefore('?').take(70)) }
                        }
                        v.layout(0, 0, 1080, 1920); v.loadUrl("https://www.amazon.com/robots.txt") }
                    Thread.sleep(7_000)
                    fun ev(js: String): String {
                        val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                        main { try { w!!.evaluateJavascript(js) { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }
                        l.await(20, java.util.concurrent.TimeUnit.SECONDS); return (ref.get() ?: "(none)")
                    }
                    ev("(function(){window.__o='wait';fetch('https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=$asin&pc=dp',{credentials:'omit',cache:'no-store'}).then(function(r){return r.text()}).then(function(t){" +
                        "var d=new DOMParser().parseFromString(t,'text/html');var els=d.querySelectorAll('[id=\"aod-offer\"],[id=\"aod-pinned-offer\"]');var out=[];" +
                        "for(var i=0;i<els.length&&i<8;i++){var el=els[i];var sb=el.querySelector('[id=\"aod-offer-soldBy\"]');var s=(sb&&sb.textContent||'').replace(/\\s+/g,' ').trim().slice(0,40);" +
                        "var names=[].slice.call(el.querySelectorAll('input[type=hidden]')).map(function(x){return x.name}).slice(0,12);" +
                        "var o=el.querySelector('input[name=\"items[0.base][offerListingId]\"],input[name=\"offerListingID\"],input[name=\"offeringID\"]');" +
                        "var at=el.querySelector('[data-aod-atc-action]');var j=at&&at.getAttribute('data-aod-atc-action')||'';var m=/\"oid\":\"([^\"]+)\"/.exec(j);" +
                        "out.push({seller:s,oidInput:o?String(o.value).length:0,oidAtc:m?m[1].length:0,oid:(o&&o.value)||(m&&m[1])||'',names:names})}" +
                        "window.__o=JSON.stringify({len:t.length,n:els.length,offers:out})}).catch(function(e){window.__o='ERR '+e});return 1})()")
                    Thread.sleep(6_000)
                    val raw = ev("window.__o")
                    val txt = try { org.json.JSONTokener(raw).nextValue() as? String } catch (e: Throwable) { null } ?: raw
                    var oid = ""; var who = ""
                    try { val o = org.json.JSONObject(txt).getJSONArray("offers"); for (i in 0 until o.length()) { val x = o.getJSONObject(i)
                        if (oid.isEmpty() && x.getString("oid").isNotEmpty() && Regex("amazon", RegexOption.IGNORE_CASE).containsMatchIn(x.getString("seller"))) { oid = x.getString("oid"); who = x.getString("seller") } }
                        if (oid.isEmpty() && o.length() > 0) { oid = o.getJSONObject(0).getString("oid"); who = o.getJSONObject(0).getString("seller") } } catch (e: Throwable) { }
                    say("DIRECT $asin offers list: " + txt.replace(Regex("\"oid\":\"[^\"]{12,}\""), "\"oid\":\"(there)\"").take(1500))
                    if (oid.isNotEmpty()) {
                        val u = "https://www.amazon.com/checkout/entry/buynow?asin=$asin&offeringID=" + java.net.URLEncoder.encode(java.net.URLDecoder.decode(oid, "UTF-8"), "UTF-8") + "&pipelineType=Chewbacca&d=tempo&quantity=1&buyNow=1"
                        seen.clear(); val t0 = System.currentTimeMillis()
                        main { w!!.loadUrl(u) }
                        Thread.sleep(10_000)
                        say("DIRECT $asin Buy Now address for the offer of '$who' -> pages: ${seen.joinToString(" > ")} | now: " +
                            ev("JSON.stringify({u:location.origin+location.pathname,t:document.title.slice(0,70),len:(document.body&&document.body.innerText||'').length,words:(document.body&&document.body.innerText||'').replace(/\\s+/g,' ').slice(0,160)})").take(700))
                    } else say("DIRECT $asin: no offer number found in the list")
                    main { try { w?.destroy() } catch (e: Throwable) { } }
                } catch (e: Throwable) { say("DIRECT $asin FAILED: $e") }
            }
        }
        if (only.split(",").contains("amzface")) {
            // (1) Amazon's product page read by the app's own page part, shown as a Windows PC (today) and as what the device is
            val SHAPE = "(function(){try{var q=function(s){return document.querySelectorAll(s).length};return JSON.stringify({u:location.pathname.slice(0,40),t:document.title.slice(0,50),w:innerWidth," +
                "buyNow:q('#buy-now-button'),atc:q('#add-to-cart-button'),price:q('#corePrice_feature_div,#corePriceDisplay_desktop_feature_div'),mobilePrice:q('#corePrice_mobile_feature_div,#newAccordionRow'),navDesk:q('#nav-main,#nav-belt'),navMob:q('#nav-gwbar,#nav-hamburger-menu.nav-mobile'),aodLink:q('#aod-ingress-link,[data-action=\"show-all-offers-display\"]'),merchant:q('#merchantInfoFeature_feature_div,#offer-display-features'),ids:q('[id]')})}catch(e){return 'ERR '+e}})()"
            for (face in listOf("desktop", "tablet")) for (asin in listOf("B00MNV8E0C", "B0GXC89N66")) {
                try {
                    val w = AmazonWeb(ctx); w.create(); w.host(); w.face(face); w.images(false)
                    val ok = w.open("https://www.amazon.com/dp/$asin", 35_000)
                    val prod = com.restalker.mobile.core.Product(id = "x$asin", asin = asin, cap = 1000.0, buy = true, watch = true)
                    var r: Map<String, Any?>? = null
                    for (i in 0 until 8) { r = try { w.ask(mapOf("bb" to "eligible", "product" to prod.forPage()), 12_000) } catch (e: Throwable) { mapOf("exception" to e.toString()) }; if (r?.get("ready")?.toString() != "loading") break; Thread.sleep(1_200) }
                    say("AMZFACE page $asin [$face] open=$ok part: " + (r?.let { MiniJson.write(it).take(900) } ?: "(no answer)") + "\n  SHAPE: " + (w.eval(SHAPE, 6_000) ?: "(none)").take(600))
                    val pk = try { w.peek(ListLook.listUrl(asin), 15_000) } catch (e: Throwable) { null }
                    say("AMZFACE list $asin [$face]: " + (pk?.let { MiniJson.write(it).take(500) } ?: "no answer"))
                } catch (e: Throwable) { say("AMZFACE page $asin [$face] FAILED: $e") }
            }
            // (2) a browser profile of its own for the watching (not signed in, its own cookies), thrown away and made anew
            try {
                val sup = androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE)
                say("AMZFACE profiles supported by this phone's browser part: $sup")
                if (sup) {
                    fun round(name: String): String {
                        var w: android.webkit.WebView? = null; var err = ""
                        main { try { androidx.webkit.ProfileStore.getInstance().getOrCreateProfile(name)
                            val v = android.webkit.WebView(ctx); androidx.webkit.WebViewCompat.setProfile(v, name); w = v
                            v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true
                            AmazonWeb.applyFace(v.settings, v.settings.userAgentString, "tablet"); v.layout(0, 0, 1080, 1920); v.loadUrl("https://www.amazon.com/robots.txt") } catch (e: Throwable) { err = e.toString() } }
                        if (w == null) return "could not be made: $err"
                        Thread.sleep(7_000)
                        fun ev(js: String): String { val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                            main { try { w!!.evaluateJavascript(js) { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }; l.await(15, java.util.concurrent.TimeUnit.SECONDS); return ref.get() ?: "(none)" }
                        var ok = 0; var bad = ""
                        for (a2 in listOf("B0GXC89N66", "B0H6H2VXJB", "B00MNV8E0C", "B0FP44WBMF", "B0DTRPG4NC", "B09SVPC9BH")) {
                            ev("(function(){window.__q='wait';fetch('https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=$a2&pc=dp',{credentials:'include',cache:'no-store'}).then(function(r){return r.text().then(function(t){window.__q=r.status+':'+t.length+':'+(/id=\"aod-offer\"|aod-container|aod-pinned-offer/.test(t)?'list':'other')})}).catch(function(e){window.__q='ERR'});return 1})()")
                            Thread.sleep(3_000); val r = ev("window.__q").trim('"'); if (r.endsWith(":list")) ok++ else bad += " $r"
                        }
                        val ck = ev("document.cookie.split(';').map(function(c){return c.trim().split('=')[0]}).join(',')")
                        main { try { (w as android.webkit.WebView).destroy() } catch (e: Throwable) { } }
                        return "lists answered $ok of 6$bad; its own cookies: $ck"
                    }
                    say("AMZFACE profile 'rkwatch1': " + round("rkwatch1"))
                    var del = ""
                    main { del = try { androidx.webkit.ProfileStore.getInstance().deleteProfile("rkwatch1").toString() } catch (e: Throwable) { e.toString() } }
                    say("AMZFACE profile 'rkwatch1' thrown away: $del; all profiles now: " + (try { androidx.webkit.ProfileStore.getInstance().allProfileNames.toString() } catch (e: Throwable) { e.toString() }))
                    say("AMZFACE profile 'rkwatch2' (a new one): " + round("rkwatch2"))
                    say("AMZFACE the app's usual browser keeps its own cookies: " + (android.webkit.CookieManager.getInstance().getCookie("https://www.amazon.com") ?: "(none)").split(";").map { it.trim().substringBefore("=") }.take(12))
                }
            } catch (e: Throwable) { say("AMZFACE profiles FAILED: $e") }
        }
        if (only.split(",").contains("zips")) {
            // does Amazon show a different offer for a different delivery ZIP code? (not signed in; Amazon's own "Deliver to" box)
            try {
                var w: android.webkit.WebView? = null
                main { val v = android.webkit.WebView(ctx); w = v; v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true
                    AmazonWeb.applyFace(v.settings, v.settings.userAgentString, "tablet"); v.webViewClient = android.webkit.WebViewClient(); v.layout(0, 0, 1280, 1920) }
                fun ev(js: String): String { val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                    main { try { w!!.evaluateJavascript(js) { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }; l.await(20, java.util.concurrent.TimeUnit.SECONDS); return ref.get() ?: "(none)" }
                fun go(u: String, ms: Long) { main { w!!.loadUrl(u) }; Thread.sleep(ms) }
                val SEE = "(function(){try{var tx=function(s){var e=document.querySelector(s);return e?(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim().slice(0,70):''};" +
                    "return JSON.stringify({to:tx('#glow-ingress-line2')||tx('#contextualIngressPtLabel_deliveryShortLine'),price:tx('#corePrice_feature_div .a-offscreen')||tx('#corePriceDisplay_desktop_feature_div .a-offscreen'),avail:tx('#availability'),buyNow:document.querySelectorAll('#buy-now-button').length," +
                    "sold:tx('#merchantInfoFeature_feature_div')||tx('[offer-display-feature-name=\"desktop-merchant-info\"]'),ship:tx('#deliveryBlockMessage')||tx('#mir-layout-DELIVERY_BLOCK')})}catch(e){return 'ERR '+e}})()"
                fun list(asin: String): String { ev("(function(){window.__q='wait';fetch('https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=$asin&pc=dp',{credentials:'include',cache:'no-store'}).then(function(r){return r.text()}).then(function(t){var d=new DOMParser().parseFromString(t,'text/html');" +
                    "var o=[].slice.call(d.querySelectorAll('[id=\"aod-offer\"],[id=\"aod-pinned-offer\"]')).slice(0,3).map(function(el){var s=el.querySelector('[id=\"aod-offer-soldBy\"]');var p=el.querySelector('span.a-price span.a-offscreen');return ((s&&s.textContent||'').replace(/\\s+/g,' ').replace(/sold by/i,'').trim().slice(0,22))+' '+(p&&p.textContent||'')});window.__q=o.join(' | ')||('no offers, '+t.length+' letters')}).catch(function(e){window.__q='ERR'});return 1})()")
                    Thread.sleep(4_000); return ev("window.__q") }
                val asins = listOf("B0GXC89N66", "B0H6H2VXJB")
                go("https://www.amazon.com/dp/${asins[0]}", 10_000)
                say("ZIPS as it comes (no ZIP set): " + asins.joinToString(" || ") { a2 -> if (a2 != asins[0]) go("https://www.amazon.com/dp/$a2", 9_000); "$a2 page " + ev(SEE) + " list " + list(a2) })
                for (zip in listOf("10001", "60601", "77001", "90001", "98101", "33101")) {
                    go("https://www.amazon.com/dp/${asins[0]}", 9_000)
                    val c1 = ev("(function(){var e=document.querySelector('#nav-global-location-popover-link,#contextualIngressPtLink');if(!e)return 'no Deliver-to link';e.click();return 'opened'})()"); Thread.sleep(4_500)
                    val c2 = ev("(function(){var i=document.querySelector('#GLUXZipUpdateInput');if(!i)return 'no ZIP box';var set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;set.call(i,'$zip');i.dispatchEvent(new Event('input',{bubbles:true}));i.dispatchEvent(new Event('change',{bubbles:true}));" +
                        "var b=document.querySelector('#GLUXZipUpdate input,#GLUXZipUpdate .a-button-input,[data-action=\"GLUXPostalUpdateAction\"] input');if(!b)return 'no Apply button';b.click();return 'applied'})()"); Thread.sleep(5_000)
                    val out = asins.joinToString(" || ") { a2 -> go("https://www.amazon.com/dp/$a2", 9_500); "$a2 page " + ev(SEE) + " list " + list(a2) }
                    say("ZIPS $zip ($c1, $c2): $out")
                }
                main { try { w?.destroy() } catch (e: Throwable) { } }
            } catch (e: Throwable) { say("ZIPS FAILED: $e") }
        }
        if (only.split(",").contains("tgt")) {
            // Target's sign-in in a page set up EXACTLY like the app's sign-in window: its front page, its own "Sign in or create account"
            // button, an e-mail typed the way a person's keyboard does, Continue - and everything the page says and asks for afterwards.
            val SEE3 = "(function(){try{var vis=function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&r[0].height>2};" +
                "var ins=[].slice.call(document.querySelectorAll('input')).filter(vis).slice(0,8).map(function(e){return (e.type||'')+':'+(e.name||e.id||'').slice(0,24)+'='+String(e.value||'').length+'ch'});" +
                "var bt=[].slice.call(document.querySelectorAll('button,input[type=submit]')).filter(vis).slice(0,10).map(function(e){return (e.innerText||e.value||e.getAttribute('aria-label')||'').trim().slice(0,30)+(e.disabled?'[off]':'')});" +
                "var al=[].slice.call(document.querySelectorAll('[role=alert],[aria-live],[data-test*=error i],[class*=error i]')).filter(vis).map(function(e){return (e.innerText||'').trim().slice(0,120)}).filter(Boolean).slice(0,4);" +
                "var hs=[].slice.call(document.querySelectorAll('h1,h2')).filter(vis).map(function(e){return (e.innerText||'').trim().slice(0,50)}).slice(0,4);" +
                "return JSON.stringify({u:location.href.slice(0,110),w:innerWidth,heads:hs,inputs:ins,buttons:bt,alerts:al,pk:(typeof window.PublicKeyCredential),cred:(typeof (navigator.credentials||{}).get)})}catch(e){return 'ERR '+e}})()"
            val PRESS_SIGN = "(function(){var b=[].slice.call(document.querySelectorAll('button,a')).filter(function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&/^sign in or create account$/i.test((e.innerText||'').trim())})[0];if(b){b.click();return 'pressed'}return 'no button'})()"
            val TYPE = "(function(){var i=[].slice.call(document.querySelectorAll('input')).filter(function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&/text|email|tel/.test(e.type||'text')})[0];if(!i)return 'no field';" +
                "i.focus();var set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;set.call(i,'rk.probe.4471@gmail.com');i.dispatchEvent(new Event('input',{bubbles:true}));i.dispatchEvent(new Event('change',{bubbles:true}));i.blur();return 'typed into '+(i.name||i.id)})()"
            val CONT = "(function(){window.__errs=window.__errs||[];window.addEventListener('error',function(e){window.__errs.push('error: '+String(e.message).slice(0,160))});window.addEventListener('unhandledrejection',function(e){window.__errs.push('rejection: '+String(e.reason&&(e.reason.message||e.reason)).slice(0,160))});" +
                "var b=[].slice.call(document.querySelectorAll('button')).filter(function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&/^continue$/i.test((e.innerText||'').trim())})[0];if(!b)return 'no Continue button';b.click();return 'Continue pressed'+(b.disabled?' (it is switched off)':'')})()"
            val STUB = "(function(){try{if(!window.PublicKeyCredential){var f=function(){return Promise.resolve(false)};var P=function(){};P.isUserVerifyingPlatformAuthenticatorAvailable=f;P.isConditionalMediationAvailable=f;P.isExternalCTAP2SecurityKeySupported=f;" +
                "P.getClientCapabilities=function(){return Promise.resolve({})};window.PublicKeyCredential=P;window.__rkStub=1}}catch(e){}})();"
            fun flow(face: String, webauthn: Boolean, chrome: Boolean, tap: Boolean, stub: String = "", passkeyFirst: Boolean = false) {
                val label = "TGT [shown as $face, passkey support ${if (webauthn) "on" else "off"}, page helper ${if (chrome) "on" else "off"}, ${if (tap) "a real tap" else "a script press"}" + (if (stub.isNotEmpty()) ", stand-in answer ($stub)" else "") + (if (passkeyFirst) ", passkey button pressed first" else "") + "]"
                try {
                    var w: android.webkit.WebView? = null
                    val notes = java.util.Collections.synchronizedList(ArrayList<String>()); val reqs = java.util.Collections.synchronizedList(ArrayList<String>())
                    main {
                        val v = android.webkit.WebView(ctx); w = v
                        v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true
                        v.settings.useWideViewPort = true; v.settings.loadWithOverviewMode = true
                        v.settings.builtInZoomControls = true; v.settings.displayZoomControls = false; v.settings.databaseEnabled = true
                        AmazonWeb.applyFace(v.settings, v.settings.userAgentString, face)
                        if (webauthn) try { androidx.webkit.WebSettingsCompat.setWebAuthenticationSupport(v.settings, androidx.webkit.WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP) } catch (e: Throwable) { notes.add("webauthn: $e") }
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
                        if (chrome) v.webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                if (m.messageLevel() != android.webkit.ConsoleMessage.MessageLevel.LOG && m.messageLevel() != android.webkit.ConsoleMessage.MessageLevel.DEBUG && m.messageLevel() != android.webkit.ConsoleMessage.MessageLevel.TIP && notes.size < 30)
                                    notes.add("console ${m.messageLevel()}: " + m.message().take(170) + " @" + (m.sourceId() ?: "").takeLast(40))
                                return true
                            }
                        }
                        v.webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldInterceptRequest(view: android.webkit.WebView, r: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                                val u = r.url.toString()
                                if ((r.method != "GET" || Regex("gsp\\.target|/login|/auth|oauth|credential|passkey|px-|perimeterx|shape|/api/").containsMatchIn(u)) && reqs.size < 400) reqs.add((System.currentTimeMillis() % 1000000).toString() + " " + r.method + " " + u.substringBefore('?').take(100))
                                return null
                            }
                            override fun onReceivedError(view: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) {
                                if (notes.size < 30) notes.add("load error ${e.errorCode} ${e.description} " + r.url.toString().substringBefore('?').take(80))
                            }
                            override fun onReceivedHttpError(view: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceResponse) {
                                if (notes.size < 30 && e.statusCode >= 400) notes.add("http ${e.statusCode} ${r.method} " + r.url.toString().substringBefore('?').take(90))
                            }
                        }
                        if (stub == "at page start") try {
                            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) androidx.webkit.WebViewCompat.addDocumentStartJavaScript(v, STUB, setOf("https://www.target.com"))
                            else notes.add("this browser part cannot run a script at page start")
                        } catch (e: Throwable) { notes.add("stub: $e") }
                        notes.add("browser part can: passkeys=" + androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_AUTHENTICATION) + ", script at page start=" + androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
                        v.layout(0, 0, 1080, 2200)
                        v.loadUrl("https://www.target.com/")
                    }
                    fun ev(js: String): String {
                        val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                        main { try { w!!.evaluateJavascript(js) { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }
                        l.await(20, java.util.concurrent.TimeUnit.SECONDS); return (ref.get() ?: "(none)")
                    }
                    Thread.sleep(14_000)
                    var pr = ""; for (i in 0 until 16) { pr = ev(PRESS_SIGN); if (pr.contains("pressed")) break; Thread.sleep(1_000) }
                    Thread.sleep(12_000)
                    if (stub == "when the form is there") ev(STUB)
                    var pkNote = ""
                    if (passkeyFirst) {
                        pkNote = ev("(function(){var b=[].slice.call(document.querySelectorAll('button')).filter(function(e){return /sign in with passkey/i.test(e.innerText||'')})[0];if(!b)return 'no passkey button';b.click();return 'passkey button pressed'})()")
                        Thread.sleep(6_000)
                        main { try { w!!.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK)) } catch (e: Throwable) { } }
                        try { androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()).pressBack() } catch (e: Throwable) { pkNote += " (back: $e)" }
                        Thread.sleep(3_000); pkNote += " -> then: " + ev(SEE3).take(300)
                    }
                    val form = ev(SEE3) + (if (pkNote.isNotEmpty()) "\n  passkey button: $pkNote" else "") + " stub=" + ev("String(window.__rkStub||0)")
                    val ty = ev(TYPE); Thread.sleep(1_500)
                    val n0 = reqs.size; val t0 = System.currentTimeMillis() % 1000000
                    var co: String
                    if (tap) {
                        // a real finger: the place of the Continue button on the screen, a touch down and up there
                        val pos = ev("(function(){var b=[].slice.call(document.querySelectorAll('button')).filter(function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&/^continue$/i.test((e.innerText||'').trim())})[0];if(!b)return '';var r=b.getBoundingClientRect();return (r.left+r.width/2)/innerWidth+','+(r.top+r.height/2)/innerHeight})()").trim('"')
                        ev("(function(){window.__errs=[];window.addEventListener('error',function(e){window.__errs.push('error: '+String(e.message).slice(0,160))});window.addEventListener('unhandledrejection',function(e){window.__errs.push('rejection: '+String(e.reason&&(e.reason.message||e.reason)).slice(0,160))});return 1})()")
                        val xy = pos.split(","); co = "no Continue button"
                        if (xy.size == 2) main { val v = w!!; val x = (xy[0].toFloat() * v.width); val y = (xy[1].toFloat() * v.height); val t = android.os.SystemClock.uptimeMillis()
                            val d = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0); val u = android.view.MotionEvent.obtain(t, t + 80, android.view.MotionEvent.ACTION_UP, x, y, 0)
                            v.dispatchTouchEvent(d); v.dispatchTouchEvent(u); d.recycle(); u.recycle(); co = "tapped at ${x.toInt()},${y.toInt()} of ${v.width}x${v.height}" }
                        Thread.sleep(300)
                    } else co = ev(CONT)
                    Thread.sleep(4_000); val s1 = ev(SEE3)
                    Thread.sleep(9_000); val s2 = ev(SEE3)
                    val errs = ev("JSON.stringify(window.__errs||[])")
                    say("$label\n  sign-in button: $pr\n  the form: ${form.take(700)}\n  typing: $ty | $co\n  4 s after Continue: ${s1.take(700)}\n  13 s after Continue: ${s2.take(700)}\n  the page's own errors after Continue: ${errs.take(600)}" +
                        "\n  asked of Target after Continue (since $t0): " + reqs.drop(n0).joinToString(" | ").take(1800) + "\n  NOTES: " + notes.joinToString(" | ").take(2600))
                    main { try { w?.destroy() } catch (e: Throwable) { } }
                } catch (e: Throwable) { say("$label FAILED: $e") }
            }
            if (only.split(",").contains("tgtall")) {
            flow("desktop", false, false, false)      // (exactly the app's window today, as the owner's phone shows Target)
            flow("desktop", false, true, false)
            flow("desktop", false, true, true)
            flow("desktop", true, true, false)
            flow("tablet", false, true, false)
            flow("tablet", true, true, true)
            }
            // the second way (for a phone whose browser part cannot switch passkeys on): a stand-in answer "no passkeys here"
            flow("desktop", false, true, true, stub = "at page start")
            flow("tablet", false, true, false, stub = "at page start")
            flow("desktop", false, true, false, stub = "when the form is there")
            // passkey support on, and the passkey button pressed first: the page must stay usable
            flow("desktop", true, true, true, passkeyFirst = true)
        }
        if (only.split(",").contains("g18")) {
            // ---- 1.1.18's sign-in check, as a visitor who is signed in nowhere: every store must come out "not signed in" or "not known" - never "signed in"
            for (st in com.restalker.mobile.core.Stores.ALL) for (face in (if (st.key == "gamestop") listOf("desktop", "tablet") else listOf("tablet", "desktop"))) {
                try {
                    drawn.face(face); drawn.images(false)
                    val t0 = System.currentTimeMillis(); val ok = drawn.open("https://www.${st.host}/", 35_000)
                    val g = try { drawn.ask(mapOf("bb" to "greet"), 20_000) } catch (e: Throwable) { null }
                    var line = "G18 SIGN ${st.name} [$face] home open=$ok in ${System.currentTimeMillis() - t0} ms: " + (g?.let { MiniJson.write(it) } ?: "(no answer)") + " facts: " + drawn.facts().take(160)
                    com.restalker.mobile.core.Engine.SIGN_ACCOUNT[st.key]?.let { acct ->
                        val ok2 = drawn.open(acct, 35_000)
                        val a = try { drawn.ask(mapOf("bb" to "acct"), 16_000) } catch (e: Throwable) { null }
                        line += " || account open=$ok2 url=${drawn.url().take(90)}: " + (a?.let { MiniJson.write(it) } ?: "(no answer)")
                    }
                    say(line)
                } catch (e: Throwable) { say("G18 SIGN ${st.name} [$face] FAILED: $e") }
            }
            // ---- Best Buy: the add request, Best Buy's own cart data (its shape), the app's cart reading with the new rules, and the taking out
            try {
                drawn.face("tablet"); drawn.images(false)
                val skus = (6620400..6620419).map { it.toString() }
                val pb = try { drawn.fetchText("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/api/3.0/priceBlocks?skus=" + skus.joinToString(","), 20_000) } catch (e: Throwable) { null }
                val read = com.restalker.mobile.core.StoreLight.read("bestbuy", pb?.second)
                val pick = read.entries.filter { it.value.state == "in" && (it.value.price ?: 9999.0) < 400.0 }.minByOrNull { it.value.price ?: 9999.0 }
                if (pick == null) say("G18 Best Buy: nothing in stock among the numbers tried") else {
                    val r = try { drawn.postJson("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/cart/api/v1/addToCart", "{\"items\":[{\"skuId\":\"${pick.key}\"}]}") } catch (e: Throwable) { null }
                    say("G18 Best Buy add ${pick.key}: " + (if (r == null) "no answer" else "HTTP ${r.first}: " + r.second.replace(Regex("\\s+"), " ").take(330)))
                    fun cartJson(tag: String) {
                        val j = try { drawn.fetchText("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/cart/json", 15_000) } catch (e: Throwable) { null }
                        if (j == null) { say("G18 Best Buy cart/json $tag: no answer"); return }
                        val t = j.second.replace(Regex("\\s+"), " ")
                        val keys = Regex("\"([A-Za-z][A-Za-z0-9_]{1,30})\"\\s*:").findAll(t).map { it.groupValues[1] }.distinct().take(160).joinToString(",")
                        val i = t.indexOf("\"lineItems\"")
                        say("G18 Best Buy cart/json $tag: HTTP ${j.first}, ${t.length} letters; has the number ${pick.key}: ${t.contains(pick.key)}; keys: $keys")
                        say("G18 Best Buy cart/json $tag lineItems at $i: " + (if (i < 0) "(none)" else t.substring(i, minOf(t.length, i + 2600))))
                        val k = t.indexOf("\"orderSummary\""); if (k >= 0) say("G18 Best Buy cart/json $tag orderSummary: " + t.substring(k, minOf(t.length, k + 500)))
                    }
                    cartJson("after the add")
                    drawn.images(true)
                    val okc = drawn.open("https://www.bestbuy.com/cart", 30_000); Thread.sleep(9_000)
                    val added = Regex("\"price\"\\s*:\\s*([0-9.]+)").find(r?.second ?: "")?.groupValues?.get(1)?.toDoubleOrNull()
                    val wantBare = mapOf("sku" to pick.key, "skuAlt" to emptyList<String>(), "tokens" to listOf("zzzznotthere"), "forbid" to emptyList<String>())
                    val wantSole = wantBare + mapOf("sole" to true, "solePrice" to added)
                    val c0 = try { drawn.ask(mapOf("bb" to "cart", "want" to wantBare), 25_000) } catch (e: Exception) { null }
                    say("G18 Best Buy cart open=$okc, the app's reading without Best Buy's own answer: " + (c0?.let { MiniJson.write(it).take(700) } ?: "(no answer)"))
                    val c1 = try { drawn.ask(mapOf("bb" to "cart", "want" to wantSole), 25_000) } catch (e: Exception) { null }
                    say("G18 Best Buy the app's reading WITH Best Buy's own one-item answer (price $added): " + (c1?.let { MiniJson.write(it).take(700) } ?: "(no answer)"))
                    val DUMP = "(function(){try{var vis=function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2};var lab=function(e){return ((e.innerText||'')+' | '+(e.getAttribute('aria-label')||'')).replace(/\\s+/g,' ').trim().slice(0,60)};" +
                        "var rm=[].slice.call(document.querySelectorAll('button,a,[role=button]')).filter(function(e){return vis(e)&&/remove/i.test(lab(e))});" +
                        "var out=rm.slice(0,2).map(function(b){var box=b;for(var i=0;i<10&&box&&box!==document.body;i++){box=box.parentElement;if(box&&box.querySelector('a[href*=\"/product/\"], a[href*=\"/site/\"]'))break}" +
                        "return {remove:lab(b),links:box?[].slice.call(box.querySelectorAll('a[href]')).slice(0,6).map(function(a){return {href:String(a.getAttribute('href')).slice(0,120),text:lab(a)}}):[],imgs:box?[].slice.call(box.querySelectorAll('img')).slice(0,2).map(function(i){return String(i.alt||'').slice(0,70)}):[]," +
                        "radios:box?[].slice.call(box.querySelectorAll('input[type=radio]')).slice(0,6).map(function(r){var l=r.closest('label')||document.querySelector('label[for=\"'+r.id+'\"]');return (r.checked?'*':'')+(l?l.innerText:r.id).replace(/\\s+/g,' ').slice(0,50)}):[],text:box?String(box.innerText||'').replace(/\\s+/g,' ').slice(0,300):''}});" +
                        "return JSON.stringify({w:innerWidth,n:rm.length,lines:out,buttons:[].slice.call(document.querySelectorAll('button,a')).filter(vis).map(lab).filter(function(t){return /checkout|paypal/i.test(t)}).slice(0,5)})}catch(e){return 'ERR '+e}})()"
                    say("G18 Best Buy cart as drawn: " + (drawn.eval(DUMP, 8_000) ?: "(none)").take(3000))
                    val rm = try { drawn.askOnce(mapOf("bb" to "remove", "want" to wantSole), 20_000) } catch (e: Exception) { null }
                    Thread.sleep(3_000)
                    val c2 = try { drawn.ask(mapOf("bb" to "cart", "want" to wantSole), 15_000) } catch (e: Exception) { null }
                    say("G18 Best Buy taking it out: " + (rm?.let { MiniJson.write(it) } ?: "(no answer)") + " -> the cart then: " + (c2?.let { MiniJson.write(it).take(300) } ?: "(no answer)"))
                    cartJson("after the taking out")
                }
            } catch (e: Throwable) { say("G18 Best Buy FAILED: $e") }
            // ---- Amazon: does the offers list carry each offer's own number where the app reads it, and where does the offer's own Buy Now address lead a visitor
            try {
                drawn.face("tablet"); drawn.images(false)
                var first: Pair<String, String>? = null
                for (a2 in listOf("B0H6H2VXJB", "B0BVT771M5", "B0GXC89N66", "B0CHX1W1XY")) {
                    val m = try { drawn.peek(com.restalker.mobile.core.ListLook.listUrl(a2), 15_000) } catch (e: Throwable) { null }
                    val rd = com.restalker.mobile.core.ListLook.read(m)
                    say("G18 AMZ list $a2: " + (if (rd == null) "cannot be asked" else if (!rd.ok) "not read (${rd.why})" else rd.offers.take(5).joinToString(" | ") { o -> "${o.seller} \$${o.price} new=${o.isNew} number=" + (o.oid?.let { "yes (${it.length} letters)" } ?: "NONE") }))
                    if (first == null && rd != null && rd.ok) rd.offers.firstOrNull { it.oid != null && Regex("^amazon", RegexOption.IGNORE_CASE).containsMatchIn(it.seller) }?.let { first = a2 to it.oid!! }
                }
                val f = first
                if (f == null) say("G18 AMZ direct: no Amazon offer with a number among the lists tried") else {
                    val u = com.restalker.mobile.core.ListLook.directUrl(f.first, f.second)
                    val ok = drawn.open(u, 30_000); Thread.sleep(5_000)
                    say("G18 AMZ direct ${f.first} open=$ok -> " + drawn.url().take(120) + " | " + drawn.facts().take(200))
                }
            } catch (e: Throwable) { say("G18 AMZ FAILED: $e") }
        }
        if (only.split(",").contains("b18")) {
            // ---- Best Buy: what its cart really carries for a line (so the app can tell "this is the product" from Best Buy's own data)
            try {
                drawn.face("tablet"); drawn.images(false)
                val skus = (6620400..6620419).map { it.toString() }
                val pb = try { drawn.fetchText("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/api/3.0/priceBlocks?skus=" + skus.joinToString(","), 20_000) } catch (e: Throwable) { null }
                val read = com.restalker.mobile.core.StoreLight.read("bestbuy", pb?.second)
                val pick = read.entries.filter { it.value.state == "in" && (it.value.price ?: 9999.0) < 400.0 }.minByOrNull { it.value.price ?: 9999.0 }
                if (pick == null) say("B18 Best Buy: nothing in stock among the numbers tried") else {
                    val r = try { drawn.postJson("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/cart/api/v1/addToCart", "{\"items\":[{\"skuId\":\"${pick.key}\"}]}") } catch (e: Throwable) { null }
                    say("B18 Best Buy add ${pick.key}: " + (if (r == null) "no answer" else "HTTP ${r.first}: " + r.second.replace(Regex("\\s+"), " ").take(1400)))
                    for (u in listOf("https://www.bestbuy.com/cart/json", "https://www.bestbuy.com/cart/api/v1/cart", "https://www.bestbuy.com/basket/v1/basket")) {
                        val j = try { drawn.fetchText("https://www.bestbuy.com/robots.txt", u, 15_000) } catch (e: Throwable) { null }
                        say("B18 Best Buy $u -> " + (if (j == null) "no answer" else "HTTP ${j.first}, ${j.second.length} letters: " + j.second.replace(Regex("\\s+"), " ").take(700)))
                    }
                    drawn.images(true)
                    val okc = drawn.open("https://www.bestbuy.com/cart", 30_000); Thread.sleep(6_000)
                    val DUMP = "(function(){try{var vis=function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2};var lab=function(e){return ((e.innerText||'')+' | '+(e.getAttribute('aria-label')||'')).replace(/\\s+/g,' ').trim().slice(0,60)};" +
                        "var rm=[].slice.call(document.querySelectorAll('button,a,[role=button]')).filter(function(e){return vis(e)&&/remove/i.test(lab(e))});" +
                        "var out=rm.slice(0,3).map(function(b){var box=b,chain=[];for(var i=0;i<9&&box&&box!==document.body;i++){box=box.parentElement;if(!box)break;chain.push(box.tagName+'.'+String(box.className||'').slice(0,30)+'['+(box.getAttribute('data-testid')||'')+']');if(box.querySelectorAll('a[href]').length&&box.querySelectorAll('img').length)break}" +
                        "return {remove:lab(b),rmAttrs:[].slice.call(b.attributes).map(function(a){return a.name+'='+String(a.value).slice(0,40)}).slice(0,8),chain:chain.slice(-3)," +
                        "links:box?[].slice.call(box.querySelectorAll('a[href]')).slice(0,5).map(function(a){return {href:String(a.getAttribute('href')).slice(0,110),text:lab(a)}}):[],imgs:box?[].slice.call(box.querySelectorAll('img')).slice(0,2).map(function(i){return String(i.alt||'').slice(0,70)}):[]," +
                        "skuAttr:box?[].slice.call(box.querySelectorAll('*')).map(function(e){return [].slice.call(e.attributes).filter(function(a){return /\\b${pick.key}\\b/.test(a.value)}).map(function(a){return e.tagName+'@'+a.name+'='+String(a.value).slice(0,50)})}).reduce(function(a,b){return a.concat(b)},[]).slice(0,6):[]," +
                        "text:box?String(box.innerText||'').replace(/\\s+/g,' ').slice(0,260):''}});" +
                        "return JSON.stringify({w:innerWidth,url:location.pathname,n:rm.length,lines:out,checkoutBtns:[].slice.call(document.querySelectorAll('button,a')).filter(vis).map(lab).filter(function(t){return /checkout/i.test(t)}).slice(0,4)})}catch(e){return 'ERR '+e}})()"
                    say("B18 Best Buy cart open=$okc: " + (drawn.eval(DUMP, 8_000) ?: "(none)").take(3800))
                    val c = try { drawn.ask(mapOf("bb" to "cart", "want" to mapOf("sku" to pick.key, "skuAlt" to emptyList<String>(), "tokens" to emptyList<String>(), "forbid" to emptyList<String>())), 25_000) } catch (e: Exception) { null }
                    say("B18 Best Buy the app's cart reading: " + (c?.let { MiniJson.write(it).take(900) } ?: "(no answer)"))
                }
            } catch (e: Throwable) { say("B18 Best Buy FAILED: $e") }
            // ---- Amazon by delivery ZIP (not signed in): each step waited for
            try {
                var w: android.webkit.WebView? = null
                main { val v = android.webkit.WebView(ctx); w = v; v.settings.javaScriptEnabled = true; v.settings.domStorageEnabled = true
                    AmazonWeb.applyFace(v.settings, v.settings.userAgentString, "tablet"); v.webViewClient = android.webkit.WebViewClient(); v.layout(0, 0, 1280, 1920) }
                fun ev(js: String): String { val ref = java.util.concurrent.atomic.AtomicReference<String?>(null); val l = java.util.concurrent.CountDownLatch(1)
                    main { try { w!!.evaluateJavascript(js) { x -> ref.set(x); l.countDown() } } catch (e: Throwable) { l.countDown() } }; l.await(20, java.util.concurrent.TimeUnit.SECONDS); return ref.get() ?: "(none)" }
                fun until(js: String, ms: Long): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (ev(js) == "true") return true; Thread.sleep(700) }; return false }
                fun go(u: String) { main { w!!.loadUrl(u) }; Thread.sleep(2_500); until("document.readyState==='complete'&&!!document.querySelector('#nav-global-location-popover-link,#contextualIngressPtLink,#productTitle')", 25_000); Thread.sleep(1_500) }
                val SEE = "(function(){try{var tx=function(s){var e=document.querySelector(s);return e?(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim().slice(0,60):''};" +
                    "return JSON.stringify({to:tx('#glow-ingress-line2'),price:tx('#corePrice_feature_div .a-offscreen')||tx('#corePriceDisplay_desktop_feature_div .a-offscreen'),avail:tx('#availability span'),buyNow:document.querySelectorAll('#buy-now-button').length,sold:tx('#merchantInfoFeature_feature_div')||tx('[offer-display-feature-name=\"desktop-merchant-info\"]')})}catch(e){return 'ERR '+e}})()"
                fun list(asin: String): String { ev("(function(){window.__q='wait';fetch('https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=$asin&pc=dp',{credentials:'include',cache:'no-store'}).then(function(r){return r.text()}).then(function(t){var d=new DOMParser().parseFromString(t,'text/html');" +
                    "var o=[].slice.call(d.querySelectorAll('[id=\"aod-offer\"],[id=\"aod-pinned-offer\"]')).slice(0,3).map(function(el){var s=el.querySelector('[id=\"aod-offer-soldBy\"] a,[id=\"aod-offer-soldBy\"] .a-size-small.a-color-base');var p=el.querySelector('span.a-price span.a-offscreen');return ((s&&s.textContent||'').replace(/\\s+/g,' ').trim().slice(0,22))+' '+(p&&p.textContent||'')});window.__q=o.join(' | ')||('no offers, '+t.length+' letters')}).catch(function(e){window.__q='ERR'});return 1})()")
                    until("window.__q!=='wait'", 12_000); return ev("window.__q") }
                val asins = listOf("B0H6H2VXJB", "B0GXC89N66", "B0BVT771M5")
                for (zip in listOf("", "10001", "60601", "77001", "90001", "98101", "99501", "96813")) {
                    var how = "as it comes"
                    if (zip.isNotEmpty()) {
                        go("https://www.amazon.com/dp/${asins[0]}")
                        val c1 = ev("(function(){var e=document.querySelector('#nav-global-location-popover-link,#contextualIngressPtLink');if(!e)return 'no Deliver-to link';e.click();return 'opened'})()")
                        val box = until("!!document.querySelector('#GLUXZipUpdateInput')", 12_000)
                        val c2 = if (!box) "no ZIP box" else ev("(function(){var i=document.querySelector('#GLUXZipUpdateInput');var set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;set.call(i,'$zip');i.dispatchEvent(new Event('input',{bubbles:true}));i.dispatchEvent(new Event('change',{bubbles:true}));" +
                            "var b=document.querySelector('#GLUXZipUpdate input,#GLUXZipUpdate .a-button-input,[data-action=\"GLUXPostalUpdateAction\"] input');if(!b)return 'no Apply button';b.click();return 'applied'})()")
                        Thread.sleep(5_000); how = "$c1, $c2"
                    }
                    val out = asins.joinToString(" || ") { a2 -> go("https://www.amazon.com/dp/$a2"); "$a2 " + ev(SEE) + " list: " + list(a2) }
                    say("ZIP2 ${zip.ifEmpty { "none" }} ($how): $out")
                }
                main { try { w?.destroy() } catch (e: Throwable) { } }
            } catch (e: Throwable) { say("ZIP2 FAILED: $e") }
        }
        if (only.split(",").contains("signin")) {
            // what each store's sign-in page shows the app's browser (nothing is typed, nothing is pressed): its fields, its buttons, its first words
            val SEE = "(function(){try{var vis=function(e){var r=e.getClientRects();return r.length>0&&r[0].width>2&&r[0].height>2};" +
                "var ins=[].slice.call(document.querySelectorAll('input,select')).filter(vis).slice(0,12).map(function(e){return (e.type||e.tagName)+':'+(e.name||e.id||'').slice(0,30)});" +
                "var bt=[].slice.call(document.querySelectorAll('button,a[role=button],input[type=submit]')).filter(vis).slice(0,14).map(function(e){return (e.innerText||e.value||e.getAttribute('aria-label')||'').trim().slice(0,40)});" +
                "var fr=[].slice.call(document.querySelectorAll('iframe')).slice(0,6).map(function(e){return String(e.src||'').slice(0,90)});" +
                "return JSON.stringify({u:location.href.slice(0,160),t:document.title.slice(0,80),rs:document.readyState,len:(document.body&&document.body.innerText||'').length,inputs:ins,buttons:bt,frames:fr," +
                "pk:(typeof window.PublicKeyCredential),words:(document.body&&document.body.innerText||'').replace(/\\s+/g,' ').slice(0,500)})}catch(e){return 'ERR '+e}})()"
            for (st in com.restalker.mobile.core.Stores.ALL) for (face in listOf("tablet", "desktop")) {
                try {
                    drawn.face(face); val t0 = System.currentTimeMillis(); val ok = drawn.open(st.signin, 35_000)
                    Thread.sleep(7_000)
                    say("SIGNIN ${st.name} [$face] open=$ok after ${System.currentTimeMillis() - t0} ms: " + (drawn.eval(SEE, 8_000) ?: "(none)").take(2400))
                } catch (e: Throwable) { say("SIGNIN ${st.name} [$face] FAILED: $e") }
            }
            for (face in listOf("tablet", "desktop")) {
                try {
                    drawn.face(face); val ok = drawn.open("https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7", 35_000)
                    Thread.sleep(3_000)
                    say("BESTBUY PAGE [$face] open=$ok: " + (drawn.eval(SEE, 8_000) ?: "(none)").take(1500))
                } catch (e: Throwable) { say("BESTBUY PAGE [$face] FAILED: $e") }
            }
        }
        if (want("walmart")) page(drawn, "Walmart product", "https://www.walmart.com/ip/MTG-THE-HOBBIT-GIFT-BUNDLE/20455667791", "tablet")
        if (want("amazon")) {
            page(drawn, "Amazon product", "https://www.amazon.com/dp/B0GXC89N66", "desktop", ask = false, settle = 4_000)
            page(drawn, "Amazon product with Amazon as the seller", ListLook.pinUrl("B0GXC89N66"), "desktop", ask = false)
            val pk = AmazonWeb(ctx); pk.create(); pk.host()
            val r = try { pk.peek(ListLook.listUrl("B0GXC89N66"), 15_000) } catch (e: Throwable) { null }
            say("AMAZON offers list (quick check): " + (r?.let { MiniJson.write(it).take(1500) } ?: "no answer"))
            page(drawn, "Amazon offers list opened as a page", ListLook.listUrl("B0GXC89N66"), "desktop", ask = false)
        }
        // ---- 3) round 2 (asked for by name): the cart at a real store, Target's and Best Buy's small requests, one Amazon page
        fun named(k: String) = only.split(",").contains(k)
        fun js(w: AmazonWeb, label: String, code: String, ms: Long = 8_000) = say("JS $label: " + (try { w.eval(code, ms) } catch (e: Throwable) { "ERR $e" } ?: "(none)").take(5000))
        fun cartRound(label: String, face: String, url: String, cartUrl: String, sku: String?, alts: List<String>) {
            try {
                drawn.face(face); drawn.images(true)
                val ok = drawn.open(url, 35_000)
                val want = mapOf("sku" to sku, "skuAlt" to alts, "tokens" to emptyList<String>(), "forbid" to emptyList<String>(), "name" to "")
                val p1 = try { drawn.ask(mapOf("bb" to "pdp", "want" to want, "ship" to true, "wait" to 10_000), 25_000) } catch (e: Exception) { null }
                say("CART $label: page open=$ok, product page: " + (p1?.let { MiniJson.write(it).take(700) } ?: "(no answer)"))
                val a = try { drawn.askOnce(mapOf("bb" to "add", "maxQueueMs" to 0), 25_000) } catch (e: Exception) { null }
                say("CART $label: Add to cart pressed once -> " + (a?.let { MiniJson.write(it).take(500) } ?: "(no answer - the page moved on)"))
                Thread.sleep(1_500)
                val okc = drawn.open(cartUrl, 30_000)
                var c = try { drawn.ask(mapOf("bb" to "cart", "want" to want), 20_000) } catch (e: Exception) { null }
                say("CART $label: cart open=$okc -> " + (c?.let { MiniJson.write(it).take(1500) } ?: "(no answer)") + "\n  FACTS: " + (drawn.eval(FACTS, 6_000) ?: "(none)").take(900))
                val items = (c?.get("items") as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
                for (it in items.take(3)) {
                    val lsku = it["sku"]?.toString()?.takeIf { x -> x.isNotBlank() && x != "null" }
                    val words = Regex("[a-z0-9]{3,}").findAll((it["title"]?.toString() ?: "").lowercase()).map { m -> m.value }.distinct().take(8).toList()
                    val w1 = mapOf("sku" to lsku, "skuAlt" to emptyList<String>(), "tokens" to (if (lsku != null) emptyList() else words), "forbid" to emptyList<String>())
                    val r = try { drawn.askOnce(mapOf("bb" to "remove", "want" to w1), 15_000) } catch (e: Exception) { null }
                    say("CART $label: taking out line \"${it["title"].toString().take(50)}\" no. $lsku (known as this product: ${it["mine"]}) -> " + (r?.let { x -> MiniJson.write(x).take(300) } ?: "(no answer)"))
                    Thread.sleep(1_500)
                }
                c = try { drawn.ask(mapOf("bb" to "cart", "want" to want), 15_000) } catch (e: Exception) { null }
                say("CART $label: afterwards -> " + (c?.let { MiniJson.write(it).take(600) } ?: "(no answer)"))
            } catch (e: Throwable) { say("CART $label FAILED: $e") }
        }
        if (named("r2gs")) {
            drawn.face("desktop")
            val tile = "https://www.gamestop.com/on/demandware.store/Sites-gamestop-us-Site/default/Tile-GetProductsJSON?data=20033176%2C446252&useTileImage=false"
            val t = try { drawn.fetchText("https://www.gamestop.com/robots.txt", tile, 20_000) } catch (e: Throwable) { null }
            val alts = com.restalker.mobile.core.StoreLight.alts("gamestop", t?.second)
            say("GAMESTOP numbers from the quick check: $alts ; readings: " + com.restalker.mobile.core.StoreLight.read("gamestop", t?.second).map { (k, v) -> "$k=${v.state}@${v.price}" })
            page(drawn, "GameStop product (short number), its buttons", gsShort, "desktop")
            js(drawn, "GameStop add-to-cart elements", "JSON.stringify([].slice.call(document.querySelectorAll('.js-add-to-cart,[data-gtmdata]')).slice(0,16).map(function(e){return {tag:e.tagName,id:e.id,cls:String(e.className).slice(0,70),pid:e.getAttribute('data-pid'),gtm:(e.getAttribute('data-gtmdata')||'').replace(/&quot;/g,'\"').slice(0,230),shown:e.getClientRects().length}}))")
            js(drawn, "GameStop header cart", "String((document.querySelector('.minicart,[class*=\"minicart\"]')||{}).outerHTML||'').replace(/\\s+/g,' ').slice(0,700)")
            cartRound("GameStop (the link's number 20033176, the cart's is another)", "desktop", gsLong, "https://www.gamestop.com/cart/", "20033176", (alts["20033176"] ?: emptySet()).toList())
        }
        if (named("r2wm")) cartRound("Walmart", "tablet", "https://www.walmart.com/ip/MTG-THE-HOBBIT-GIFT-BUNDLE/20455667791", "https://www.walmart.com/cart", "20455667791", emptyList())
        if (named("r2tg")) {
            page(drawn, "Target product (live link), 20 s", "https://www.target.com/p/magic-the-gathering-star-trek-beam-me-up-bundle/-/A-1012944771", "tablet", settle = 14_000)
            js(drawn, "Target page words around the product", "(function(){var t=(document.body.innerText||'').replace(/\\s+/g,' ');var i=t.indexOf('Beam Me Up');return t.slice(Math.max(0,i-100),i+2600)})()")
            js(drawn, "Target buttons", "JSON.stringify([].slice.call(document.querySelectorAll('button,[role=button]')).map(function(e){return (e.getAttribute('aria-label')||e.innerText||'').replace(/\\s+/g,' ').trim().slice(0,40)}).filter(Boolean).slice(0,60))")
            val ck = try { android.webkit.CookieManager.getInstance().getCookie("https://www.target.com") } catch (e: Throwable) { null } ?: ""
            say("TARGET cookies: " + ck.split(";").map { it.trim().substringBefore("=") }.joinToString(",").take(600))
            fun cv(n: String) = ck.split(";").map { it.trim() }.firstOrNull { it.startsWith("$n=") }?.substringAfter("=") ?: ""
            say("TARGET place: GuestLocation=${cv("GuestLocation")} fiatsCookie=${cv("fiatsCookie").take(80)} visitorId=${cv("visitorId")}")
            val gl = java.net.URLDecoder.decode(cv("GuestLocation"), "UTF-8").split("|")
            val storeId = Regex("DSI_(\\d+)").find(java.net.URLDecoder.decode(cv("fiatsCookie"), "UTF-8"))?.groupValues?.get(1)
            val base = "https://redsky.target.com/redsky_aggregations/v1/web/product_summary_with_fulfillment_v1?key=9f36aeafbe60771e321a7cc95a78140772ab3e96&tcins=1012944771%2C1012055683%2C1008962948%2C1001978056"
            fun u(st: String, zip: String, state: String, lat: String, lon: String, vid: String) = "$base&store_id=$st&zip=$zip&state=$state&latitude=$lat&longitude=$lon&scheduled_delivery_store_id=$st&required_store_id=$st&has_required_store_id=true&channel=WEB&visitor_id=$vid"
            if (gl.size >= 4 && storeId != null) fetch(drawn, "Target quick check with this browser's own place (store $storeId, zip ${gl[0]})", "https://www.target.com/robots.txt", u(storeId, gl[0], gl[3], gl[1], gl[2], cv("visitorId").ifBlank { "0123456789ABCDEF0123456789ABCDEF" }))
            else say("TARGET: this browser has no place of its own yet (GuestLocation / fiatsCookie)")
            fetch(drawn, "Target quick check with a fixed real store (1375 Minneapolis)", "https://www.target.com/robots.txt", u("1375", "55403", "MN", "44.9690", "-93.2730", "0123456789ABCDEF0123456789ABCDEF"))
            page(drawn, "Target product (second live link)", "https://www.target.com/p/-/A-1012055683", "tablet", settle = 8_000)
        }
        if (named("r2bb")) {
            page(drawn, "Best Buy home page", "https://www.bestbuy.com/", "tablet", ask = false, settle = 6_000)
            page(drawn, "Best Buy product after the home page", "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7", "tablet")
            page(drawn, "Best Buy cart", "https://www.bestbuy.com/cart", "tablet", ask = false, settle = 4_000)
            val h = try { drawn.fetchText("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7", 25_000) } catch (e: Throwable) { null }
            say("BESTBUY product page asked for as a small request: " + (if (h == null) "no answer" else "HTTP ${h.first}, ${h.second.length} letters, its number: ${com.restalker.mobile.core.StoreLight.bestbuySku(h.second)}, begins: " + h.second.replace(Regex("\\s+"), " ").take(300)))
            drawn.goto("https://www.bestbuy.com/robots.txt", 20_000)
            js(drawn, "Best Buy add-to-cart request (a sold-out product: only its answer is wanted)", "(function(){window.__bb='';fetch('https://www.bestbuy.com/cart/api/v1/addToCart',{method:'POST',credentials:'include',headers:{'content-type':'application/json; charset=UTF-8','accept':'application/json'},body:JSON.stringify({items:[{skuId:'6620416'}]})}).then(function(r){return r.text().then(function(t){window.__bb=r.status+' '+t.slice(0,700)})}).catch(function(e){window.__bb='ERR '+e});return 'sent'})()")
            Thread.sleep(6_000)
            js(drawn, "Best Buy add-to-cart answer", "String(window.__bb)")
        }
        if (named("r2kami")) {
            val az = AmazonWeb(ctx); az.create()
            for ((asin, nm) in listOf("B09M8WPGK1" to "Kamigawa Neon Dynasty Collector Booster Box", "B0GXC89N66" to "The Hobbit Collector Booster Box")) {
                val okA = az.goto("https://www.amazon.com/dp/$asin", 35_000)
                Thread.sleep(2_500)
                js(az, "Amazon $asin page (open=$okA)", "JSON.stringify({href:location.href.slice(0,120),inputs:[].slice.call(document.querySelectorAll('#ASIN,input[name=\"ASIN\"],input[name=\"asin\"]')).slice(0,6).map(function(e){return e.id+'|'+e.name+'|'+e.value}),canon:((document.querySelector('link[rel=canonical]')||{}).href||'').slice(0,120),title:((document.getElementById('productTitle')||{}).innerText||'').trim().slice(0,90),parent:((document.documentElement.innerHTML.match(/\"parentAsin\"\\s*:\\s*\"([A-Z0-9]{10})\"/)||[])[1]||''),twister:!!document.getElementById('twister')})")
                val pr = com.restalker.mobile.core.Product(id = "probe$asin", asin = asin, cap = 350.0, kind = "other", watch = true, buy = false, name = nm)
                val r = try { az.ask(mapOf("bb" to "eligible", "product" to pr.forPage()), 12_000) } catch (e: Throwable) { null }
                say("AMAZON $asin the page part says: " + (r?.let { MiniJson.write(it).take(700) } ?: "(no answer)"))
            }
            try { az.destroy() } catch (e: Throwable) { }
        }
        // ---- 4) round 3 (asked for by name): the REAL checkout steps (core/StoreRun.kt) against the real stores as a guest - nothing
        //      can be ordered (no account, no card; the last step is refused by the probe itself); a report through the live relay
        if (named("r3gs")) {
            try {
                val gs = com.restalker.mobile.core.Stores.byKey("gamestop")!!
                drawn.face("desktop"); drawn.images(true)
                val tile = "https://www.gamestop.com/on/demandware.store/Sites-gamestop-us-Site/default/Tile-GetProductsJSON?data=446252%2C20033176&useTileImage=false"
                val t = try { drawn.fetchText("https://www.gamestop.com/robots.txt", tile, 20_000) } catch (e: Throwable) { null }
                val alts = (com.restalker.mobile.core.StoreLight.alts("gamestop", t?.second)["446252"] ?: emptySet()).toList()
                val known = com.restalker.mobile.core.StoreLight.read("gamestop", t?.second)["446252"]?.price
                say("R3 GameStop: the quick check says numbers $alts, price $known")
                fun runGs(label: String, cap: Double, left: List<Map<String, String>>): com.restalker.mobile.core.StoreRun.Result {
                    val run = com.restalker.mobile.core.StoreRun(drawn, com.restalker.mobile.core.RealClock, gs) { st -> say("   step: $st") }
                    val res = run.run(com.restalker.mobile.core.StoreRun.Job(gsShort, cap, "Magic: The Gathering The Hobbit Collector Booster Box", { _, _ -> "" }, alts, known, left),
                        stillWanted = { true }, beforePlace = { "the probe never orders" })
                    say("R3 GameStop RUN $label -> ${res.kind}: ${res.reason} | Place order pressed=${res.submitted} | left in the cart=${res.left} | old leftovers taken out=${res.cleared} | cart read=${res.cartRead}")
                    return res
                }
                runGs("A (cap \$100, the price is \$749.99: must stop BEFORE adding)", 100.0, emptyList())
                val b1 = runGs("B (cap \$2000: adds once, goes on, never orders)", 2000.0, emptyList())
                val b2 = runGs("C (again, with what B left written down)", 2000.0, b1.left)
                drawn.open("https://www.gamestop.com/cart/", 30_000)
                var c = try { drawn.ask(mapOf("bb" to "cart", "want" to mapOf("sku" to "446252", "skuAlt" to alts, "tokens" to emptyList<String>(), "forbid" to emptyList<String>())), 20_000) } catch (e: Exception) { null }
                say("R3 GameStop: the cart after the runs -> " + (c?.let { MiniJson.write(it).take(900) } ?: "(no answer)"))
                for (i in 0 until 3) {
                    val items = (c?.get("items") as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
                    if (items.isEmpty()) break
                    val l = items[0]; val lsku = l["sku"]?.toString()?.takeIf { x -> x.isNotBlank() && x != "null" }
                    val r = try { drawn.askOnce(mapOf("bb" to "remove", "want" to mapOf("sku" to lsku, "skuAlt" to emptyList<String>(), "tokens" to emptyList<String>(), "forbid" to emptyList<String>())), 15_000) } catch (e: Exception) { null }
                    say("R3 GameStop: tidying up - line no. $lsku qty ${l["qty"]} taken out -> " + (r?.let { x -> MiniJson.write(x).take(200) } ?: "(no answer)"))
                    Thread.sleep(1_500)
                    c = try { drawn.ask(mapOf("bb" to "cart", "want" to mapOf("sku" to "446252", "skuAlt" to alts, "tokens" to emptyList<String>(), "forbid" to emptyList<String>())), 15_000) } catch (e: Exception) { null }
                }
                say("R3 GameStop: the cart at the end -> " + (c?.let { MiniJson.write(it).take(400) } ?: "(no answer)") + " | C left=${b2.left}")
            } catch (e: Throwable) { say("R3 GameStop FAILED: $e") }
        }
        if (named("r3bb")) {
            try {
                drawn.face("tablet"); drawn.images(false)
                drawn.goto("https://www.bestbuy.com/", 30_000); Thread.sleep(5_000)
                val found = drawn.eval("(function(){var h=document.documentElement.innerHTML;var m=(h.match(/sku[a-z_-]{0,6}[\"'=:\\s\\/]{1,4}(\\d{7})\\b/gi)||[]).concat(h.match(/\\/(\\d{7})\\.p\\b/g)||[]);var o={};m.forEach(function(x){var d=(x.match(/(\\d{7})/)||[])[1];if(d)o[d]=1});return Object.keys(o).slice(0,40).join(',')})()", 8_000)?.trim('"') ?: ""
                say("R3 Best Buy: product numbers on its home page: ${found.take(400)}")
                val skus = (found.split(",").map { it.trim() }.filter { Regex("\\d{7}").matches(it) } + (6620400..6620419).map { it.toString() } + (6678095..6678114).map { it.toString() } +
                    (6535720..6535739).map { it.toString() } + (6447380..6447399).map { it.toString() }).distinct()
                val read = HashMap<String, com.restalker.mobile.core.StoreLight.Seen>(); var pb: Pair<Int, String>? = null
                for (part in skus.chunked(40)) {
                    pb = try { drawn.fetchText("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/api/3.0/priceBlocks?skus=" + part.joinToString(","), 20_000) } catch (e: Throwable) { null }
                    read.putAll(com.restalker.mobile.core.StoreLight.read("bestbuy", pb?.second)); Thread.sleep(1_500)
                }
                say("R3 Best Buy: quick check of ${skus.size} numbers -> HTTP ${pb?.first}, in stock: " + read.filter { it.value.state == "in" }.map { (k, v) -> "$k@${v.price}" }.take(30) + "; states: " + read.values.groupBy { it.state }.mapValues { it.value.size })
                val pick = read.entries.filter { it.value.state == "in" && (it.value.price ?: 9999.0) < 400.0 }.minByOrNull { it.value.price ?: 9999.0 }
                if (pick == null) say("R3 Best Buy: none of them is in stock by the quick check - the add-to-cart request is not tried")
                else {
                    val r = try { drawn.postJson("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/cart/api/v1/addToCart", "{\"items\":[{\"skuId\":\"${pick.key}\"}]}") } catch (e: Throwable) { null }
                    say("R3 Best Buy: its own add-to-cart request for ${pick.key} (\$${pick.value.price}) -> " + (if (r == null) "no answer" else "HTTP ${r.first}: " + r.second.replace(Regex("\\s+"), " ").take(500)))
                    drawn.images(true)
                    val okc = drawn.open("https://www.bestbuy.com/cart", 30_000)
                    val want = mapOf("sku" to pick.key, "skuAlt" to emptyList<String>(), "tokens" to emptyList<String>(), "forbid" to emptyList<String>())
                    var c = try { drawn.ask(mapOf("bb" to "cart", "want" to want), 25_000) } catch (e: Exception) { null }
                    say("R3 Best Buy: cart open=$okc -> " + (c?.let { MiniJson.write(it).take(1200) } ?: "(no answer)") + "\n  FACTS: " + (drawn.eval(FACTS, 6_000) ?: "(none)").take(700))
                    val rm = try { drawn.askOnce(mapOf("bb" to "remove", "want" to want), 20_000) } catch (e: Exception) { null }
                    say("R3 Best Buy: taking it out again -> " + (rm?.let { MiniJson.write(it).take(300) } ?: "(no answer)"))
                    Thread.sleep(2_500)
                    c = try { drawn.ask(mapOf("bb" to "cart", "want" to want), 20_000) } catch (e: Exception) { null }
                    say("R3 Best Buy: the cart at the end -> " + (c?.let { MiniJson.write(it).take(500) } ?: "(no answer)"))
                }
            } catch (e: Throwable) { say("R3 Best Buy FAILED: $e") }
        }
        if (named("r3tg")) {
            try {
                drawn.face("tablet"); drawn.images(false)
                drawn.goto("https://www.target.com/p/-/A-1012055683", 30_000); Thread.sleep(6_000)
                val ck = try { drawn.cookies("https://www.target.com") } catch (e: Throwable) { "" }
                val place = com.restalker.mobile.core.StoreLight.targetPlace(ck)
                say("R3 Target: this browser's own place: " + (place?.let { "store ${it["store_id"]}, zip ${it["zip"]}, ${it["state"]}" } ?: "none (cookies: ${ck.length} letters)"))
                val tg = com.restalker.mobile.core.Stores.byKey("target")!!
                val ids = listOf("1012944771", "1012055683", "1008962948", "1001978056")
                for ((nm, pl) in listOf("its own place" to place, "the fixed store" to com.restalker.mobile.core.StoreLight.TARGET_ANY_PLACE)) {
                    val u = com.restalker.mobile.core.StoreLight.url(tg, ids, pl)
                    val r = if (u == null) null else try { drawn.fetchText(com.restalker.mobile.core.StoreLight.base(tg), u, 20_000) } catch (e: Throwable) { null }
                    say("R3 Target quick check with $nm -> HTTP ${r?.first}: " + com.restalker.mobile.core.StoreLight.read("target", r?.second).map { (k, v) -> "$k=${v.state}@${v.price} \"${v.name.take(40)}\"" })
                }
            } catch (e: Throwable) { say("R3 Target FAILED: $e") }
        }
        if (named("r3kami")) {
            try {
                val az = AmazonWeb(ctx); az.create()
                az.goto("https://www.amazon.com/dp/B09M8WPGK1", 35_000); Thread.sleep(2_000)
                val pr = com.restalker.mobile.core.Product(id = "probeK", asin = "B09M8WPGK1", cap = 350.0, kind = "box", watch = true, buy = false, name = "Kamigawa: Neon Dynasty Collector Booster Box")
                val r1 = try { az.ask(mapOf("bb" to "eligible", "product" to pr.forPage()), 12_000) } catch (e: Throwable) { null }
                say("R3 Amazon B09M8WPGK1: asked under the link's number -> " + (r1?.let { MiniJson.write(it).take(400) } ?: "(no answer)"))
                val pa = r1?.get("pageAsin") as? String
                if (pa != null && pa != "B09M8WPGK1") {
                    val r2 = try { az.ask(mapOf("bb" to "eligible", "product" to pr.copy(asin = pa).forPage()), 12_000) } catch (e: Throwable) { null }
                    say("R3 Amazon B09M8WPGK1: asked under the page's own number $pa -> " + (r2?.let { MiniJson.write(it).take(500) } ?: "(no answer)"))
                }
                try { az.destroy() } catch (e: Throwable) { }
            } catch (e: Throwable) { say("R3 Amazon FAILED: $e") }
        }
        if (named("r3rep")) {
            try {
                Relay.testOn = true
                val stamp = System.currentTimeMillis()
                val id = Relay.reportKept("[probe] delivery check $stamp", "sent from a test phone on GitHub's machines", "REPORT: delivery check $stamp\n\nThis is the probe's own report - it proves the way from the app to the relay and on to the reader.\n" + "line\n".repeat(200))
                say("R3 REPORT through the live relay: stamp $stamp -> receipt " + (id ?: "NONE (${Relay.lastErr})"))
                Relay.testOn = false
            } catch (e: Throwable) { say("R3 REPORT FAILED: $e") }
        }
        say("PROBE DONE")
        try { plain.destroy(); drawn.destroy() } catch (e: Throwable) { }
        main { PageHost.stop() }
    }
}
