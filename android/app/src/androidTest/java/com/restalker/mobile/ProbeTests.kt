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
        if (want("walmart")) page(drawn, "Walmart product", "https://www.walmart.com/ip/MTG-THE-HOBBIT-GIFT-BUNDLE/20455667791", "tablet")
        if (want("amazon")) {
            page(drawn, "Amazon product", "https://www.amazon.com/dp/B0GXC89N66", "desktop", ask = false, settle = 4_000)
            page(drawn, "Amazon product with Amazon as the seller", ListLook.pinUrl("B0GXC89N66"), "desktop", ask = false)
            val pk = AmazonWeb(ctx); pk.create(); pk.host()
            val r = try { pk.peek(ListLook.listUrl("B0GXC89N66"), 15_000) } catch (e: Throwable) { null }
            say("AMAZON offers list (quick check): " + (r?.let { MiniJson.write(it).take(1500) } ?: "no answer"))
            page(drawn, "Amazon offers list opened as a page", ListLook.listUrl("B0GXC89N66"), "desktop", ask = false)
        }
        say("PROBE DONE")
        try { plain.destroy(); drawn.destroy() } catch (e: Throwable) { }
        main { PageHost.stop() }
    }
}
