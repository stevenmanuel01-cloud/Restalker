package com.restalker.mobile

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.restalker.mobile.core.Engine
import com.restalker.mobile.core.Product
import com.restalker.mobile.core.Stores
import com.restalker.mobile.core.Tokens
import com.restalker.mobile.ui.MainActivity
import com.restalker.mobile.web.AmazonWeb
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** Restalker Mobile on a (virtual) phone: the real app, its real browser and the desktop's Amazon checkout, against the stand-in
 *  Amazon. Each test watches in the BACKGROUND (the home screen is shown), the way it runs on your phone. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PhoneTests {
    @get:Rule val perms: GrantPermissionRule = if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else GrantPermissionRule.grant()

    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var site: FakeAmazonSite
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before fun setUp() {
        WatchService.stop(ctx); waitFor(10_000) { WatchService.instance == null }
        site = FakeAmazonSite()
        AmazonWeb.testSite = { url, method -> site.handle(url, method) }
        RkApp.resetForTests(File(ctx.filesDir, "rk-test"))
        RkApp.store().setSettings { it.copy(reportAsked = true) }     // (1.0.7: the Google Play edition's one question is answered; ScreenTests t45 tests it)
    }

    @After fun tearDown() {
        WatchService.stop(ctx); waitFor(10_000) { WatchService.instance == null }
        AmazonWeb.testSite = null
    }

    /** For checks that read the real channel: one round every 4 s (the free channel refuses a flood of reads), up to [ms]. */
    private fun waitCycle(ms: Long, f: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (f()) return true; Thread.sleep(4_000) }
        return f()
    }

    private fun waitFor(ms: Long, f: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (f()) return true; Thread.sleep(250) }
        return f()
    }

    private fun shot(name: String) {
        try {
            val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
            val d = File(ctx.filesDir, "shots").also { it.mkdirs() }
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        } catch (e: Exception) { }
    }

    private fun dumpLog(name: String) {
        try {
            val d = File(ctx.filesDir, "shots").also { it.mkdirs() }
            File(d, "$name.log.txt").writeText(RkApp.store().log().joinToString("\n") + "\n\n--- requests ---\n" + site.requests.joinToString("\n"))
        } catch (e: Exception) { }
    }

    private fun start(practice: Boolean, buying: Boolean = true, vararg ps: Product) {
        val s = RkApp.store()
        ps.forEach { s.add(it) }
        s.setSettings { it.copy(watching = true, buying = buying, practice = practice, intervalSec = 60, autoReport = autoReports) }
        device.pressHome()                      // (the app is in the background, as on your phone)
        WatchService.start(ctx)
        assertTrue("watching started", waitFor(15_000) { WatchService.instance != null })
    }

    private fun p(asin: String) = RkApp.store().products().first { it.asin == asin }
    private var autoReports = false          // (tests send no reports, except t14 which checks them)

    /** Reads this phone's report channel back from outside, with its report code: the newest report file's text. */
    private fun get(url: String): String {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Restalker test)"); c.connectTimeout = 20_000; c.readTimeout = 30_000
        return c.inputStream.bufferedReader().use { it.readText() }
    }
    /** (the report server can answer a moment late or briefly refuse a busy test machine: 6 tries, 5 s apart) */
    private fun readBack(code: String): String {
        repeat(6) {
            try {
                val url = get("https://ntfy.sh/$code/json?poll=1").lines().filter { it.isNotBlank() }
                    .mapNotNull { com.restalker.mobile.core.MiniJson.obj(it)?.get("attachment") as? Map<*, *> }.lastOrNull()?.get("url") as? String
                if (url != null) return get(url)
            } catch (e: Exception) { }
            Thread.sleep(5_000)
        }
        return ""
    }

    @Test fun t1_realPurchase_inBackground_lockedAndVerified() {
        start(false, true, Product(id = "a1", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        val ok = waitFor(180_000) { RkApp.store().purchases().isNotEmpty() }
        shot("t1_after_purchase"); dumpLog("t1")
        assertTrue("a purchase was recorded", ok)
        val pu = RkApp.store().purchases().first()
        assertEquals(1, site.places)
        assertTrue("the purchase was found in the order list: $pu", pu.verified)
        assertEquals(site.orders.first().first, pu.order)
        val pr = p("B0TEST0001")
        assertTrue(pr.purchased && pr.attempted && !pr.buy)
        // still in stock: a look now must NOT buy again (one purchase per product)
        WatchService.cmd(ctx, "check", pr.id)
        waitFor(40_000) { p("B0TEST0001").lastCheck > pr.lastCheck }
        Thread.sleep(3_000)
        assertEquals("never a second order", 1, site.places)
    }

    @Test fun t2_practice_stopsBeforePlaceOrder() {
        start(true, true, Product(id = "a2", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        val ok = waitFor(150_000) { p("B0TEST0001").practiceOkAt > 0 }
        shot("t2_practice"); dumpLog("t2")
        assertTrue("the practice checkout reached Place your order", ok)
        assertEquals("nothing was ordered", 0, site.places)
        assertTrue(!p("B0TEST0001").attempted)
    }

    @Test fun t3_outOfStock_overCap_robotCheck() {
        start(false, true,
            Product(id = "a3", asin = "B0TEST0002", cap = 120.0, buy = true, watch = true),
            Product(id = "a4", asin = "B0TEST0003", cap = 120.0, buy = true, watch = true))
        val ok = waitFor(120_000) { p("B0TEST0002").lastCheck > 0 && p("B0TEST0003").lastCheck > 0 }
        dumpLog("t3a")
        assertTrue("both looked at", ok)
        assertTrue(p("B0TEST0002").status, p("B0TEST0002").status.startsWith("out of stock"))
        assertTrue(p("B0TEST0003").status, p("B0TEST0003").status.contains("over your cap"))
        assertEquals(0, site.places)
        RkApp.store().add(Product(id = "a5", asin = "B0TEST0004", cap = 120.0, buy = true, watch = true))
        WatchService.cmd(ctx, "check", "a5")
        val c = waitFor(60_000) { RkApp.store().settings().cooldownUntil > System.currentTimeMillis() }
        shot("t3_robot_check"); dumpLog("t3")
        assertTrue("robot check: resting, never answered", c)
        assertEquals(0, site.places)
    }

    @Test fun t4_timersRunWhileHidden() {
        // the checkout page waits with timers; a hidden browser may slow them down. Measured here, in the background.
        start(true, false, Product(id = "a6", asin = "B0TEST0002", cap = 120.0, buy = false, watch = true))
        assertTrue(waitFor(60_000) { p("B0TEST0002").lastCheck > 0 })
        val web = WatchService.instance!!.web
        // 2.0: between looks the page rests (scripts paused); a look or a checkout wakes it first. 2.1 (a race seen once on API 34):
        // wait for the engine's own rest after its look, then switch the product off so no new look / rest comes during the measurement.
        assertTrue("the page rests after the look", waitFor(45_000) { web.resting })
        RkApp.store().update("a6") { it.copy(watch = false) }
        Thread.sleep(300)
        web.wake()
        Thread.sleep(500)
        val res = java.util.concurrent.atomic.AtomicReference<String>()
        val l = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            web.web.evaluateJavascript("(function(){window.__t0=performance.now();window.__n=0;window.__iv=setInterval(function(){window.__n++;if(window.__n>=40){clearInterval(window.__iv);window.__t1=performance.now()}},25);return 1})()") { l.countDown() }
        }
        l.await()
        Thread.sleep(6_000)
        val l2 = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            web.web.evaluateJavascript("(function(){return window.__t1?Math.round(window.__t1-window.__t0):-1})()") { v -> res.set(v); l2.countDown() }
        }
        l2.await()
        val ms = res.get()?.trim('"')?.toDoubleOrNull() ?: -1.0
        File(File(ctx.filesDir, "shots").also { it.mkdirs() }, "t4_timers.txt").writeText("40 x 25 ms timers took $ms ms in the hidden browser\n")
        assertTrue("40 timers of 25 ms finished within 6 s while hidden (took $ms ms)", ms in 900.0..6000.0)
    }

    @Test fun t6_browserShownWhileWatching_thenWatchingGoesOn() {
        start(false, false, Product(id = "a7", asin = "B0TEST0002", cap = 120.0, buy = false, watch = true))
        assertTrue(waitFor(60_000) { p("B0TEST0002").lastCheck > 0 })
        val sc = androidx.test.core.app.ActivityScenario.launch<com.restalker.mobile.ui.BrowserActivity>(
            android.content.Intent(ctx, com.restalker.mobile.ui.BrowserActivity::class.java).putExtra(com.restalker.mobile.ui.BrowserActivity.EXTRA_URL, "https://www.amazon.com/dp/B0TEST0001"))
        Thread.sleep(4_000)
        val paused = WatchService.instance?.engine?.pausedFor
        // (1.1.14: the watcher's own pages stay with the watcher - not one of them is put on this screen)
        val ownPageKept = run { var ok = false; val l0 = java.util.concurrent.CountDownLatch(1)
            android.os.Handler(android.os.Looper.getMainLooper()).post { val sv = WatchService.instance!!; ok = sv.web.web.parent == null && sv.storeWeb.web.parent == null && sv.peekWeb.web.parent == null; l0.countDown() }
            l0.await(); ok }
        shot("t6_browser")
        // 1.0.7: the Done button is clear of the status bar (from Android 15 on an app is drawn under it - the button sat under the clock)
        run {
            val dev = androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
            val done = dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("(?i)done"))), 5_000)
            org.junit.Assert.assertNotNull("the browser's Done button is on screen", done)
            val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
            val bar = if (id > 0) ctx.resources.getDimensionPixelSize(id) else 0
            assertTrue("Done sits below the status bar (top ${done.visibleBounds.top}, bar $bar)", done.visibleBounds.top >= bar - 2)
        }
        // a page outside Amazon is refused (the app's browser stays on amazon.com)
        val l = java.util.concurrent.CountDownLatch(1)
        // (1.1.14: in the browser screen's OWN page - the one you would be tapping in)
        sc.onActivity { a -> a.ownPage!!.evaluateJavascript("location.href='https://evil.example.com/x'") { l.countDown() } }
        l.await(); Thread.sleep(2_000)
        var urlAfter = ""
        sc.onActivity { a -> urlAfter = a.ownPage!!.url ?: "" }
        sc.close()
        Thread.sleep(1_000)
        val t0 = p("B0TEST0002").lastCheck
        WatchService.cmd(ctx, "check", "a7")
        val again = waitFor(40_000) { p("B0TEST0002").lastCheck > t0 }
        dumpLog("t6")
        // 1.1.14: the browser screen has a page of its OWN; Amazon's routine looks pause while Amazon is open in it
        assertEquals("Amazon's looks pause while you have Amazon open in the browser", "Amazon is open in the app's browser", paused)
        assertTrue("the browser screen never took the watcher's page", ownPageKept)
        assertTrue("stayed on Amazon: $urlAfter", urlAfter.startsWith("https://www.amazon.com/"))
        assertTrue("no request to another site", site.requests.none { it.contains("evil.example.com") })
        assertTrue("watching works again after the browser was closed", again)
        assertEquals(null, WatchService.instance?.engine?.pausedFor)
    }

    @Test fun t7_buyNowButtonOnMessage() {
        start(false, false, Product(id = "a8", asin = "B0TEST0001", cap = 120.0, buy = false, watch = true))
        assertTrue("restock seen", waitFor(60_000) { p("B0TEST0001").buyable })
        assertEquals(0, site.places)
        ctx.sendBroadcast(android.content.Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.BUY_NOW).putExtra("id", "a8"))
        val ok = waitFor(150_000) { RkApp.store().purchases().isNotEmpty() }
        dumpLog("t7")
        assertTrue("bought after Buy now", ok)
        assertEquals(1, site.places)
        assertTrue(p("B0TEST0001").purchased)
    }
    /** A checkout trap: must end with NO order, and you are told. */
    private fun trap(name: String, set: (FakeAmazonSite) -> Unit, told: (Product) -> Boolean) {
        set(site)
        start(false, true, Product(id = "tr", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        val ended = waitFor(200_000) { val x = p("B0TEST0001"); !x.inProgress && (x.fails > 0 || x.status.startsWith("STOPPED") || x.status.startsWith("NOT BOUGHT")) }
        Thread.sleep(2_000)
        dumpLog("t8_$name")
        val x = p("B0TEST0001")
        assertTrue("$name: the checkout ended (${x.status})", ended)
        assertEquals("$name: never an order", 0, site.places)
        assertTrue("$name: not marked bought", !x.purchased && !x.attempted)
        assertTrue("$name: you are told (${x.status})", told(x))
    }

    /** 1.1.5: Amazon's checkout says "purchase limit" - kept for the seller of that offer; that seller's offer is then looked at, not bought. */
    /** 1.1.8: an alert of a tracker app the user chose is matched to a watched product (an app that was not chosen is not read); a
     *  notice from Restalker is shown once. */
    @Test fun t8g_trackerAlert_and_notice() {
        val s = RkApp.store()
        val crowd = s.settings().crowd
        s.setSettings { it.copy(crowd = false) }                       // (nothing of this test goes to the real relay)
        s.add(Product(id = "trk1", asin = "B0TRACK001", name = "Final Fantasy Collector Booster Box", cap = 50.0, watch = true, buy = false))
        val words = "Amazon restock https://www.amazon.com/dp/B0TRACK001 in stock"
        Trackers.reset()
        // 1.1.19 (owner, 2026-12-14: reading every app's notifications "is concerning from a privacy perspective"): ONLY tracker apps are
        // read - the ones Restalker names, any app whose own name says restock tracker, and the ones you add. Every other app's
        // notification is dropped unread, whatever it says.
        assertTrue("an app that is no tracker app is not read - not even its restock words", Trackers.heard(ctx, "com.example.chat", "Chat", words).isEmpty() && !Trackers.reads("com.example.chat"))
        assertTrue("the tracker apps Restalker names are read; mail, chat and bank apps are not", Trackers.reads("com.trackalacker.app") && Trackers.reads("com.pricklyfish.hotstock") &&
            listOf("com.google.android.gm", "com.whatsapp", "com.discord", "com.chase.sig.android", "com.samsung.android.messaging").none { Trackers.reads(it) })
        Trackers.other("com.example.chat")
        assertTrue("... it can be added by you (by its name alone)", Trackers.addable().any { it.first == "com.example.chat" } && Trackers.otherN >= 1)
        assertTrue("a tracker app's chat that only names the product is not an alert", Trackers.heard(ctx, "com.example.restocktracker", "Example Tracker", "did you get the Final Fantasy Collector Booster Box?").isEmpty())
        assertEquals("a tracker app (told by its own name): its restock alert is heard", listOf("B0TRACK001"), Trackers.heard(ctx, "com.example.restocktracker", "Example Tracker", words))
        assertEquals("every notification of a tracker app is counted, and what was about a watched product", 2 to 1, Trackers.counts("com.example.restocktracker"))
        assertTrue("the same product is not looked at twice within 20 s", Trackers.heard(ctx, "com.example.restocktracker", "Example Tracker", words).isEmpty())
        assertTrue("another store's alert is not an Amazon restock", Trackers.heard(ctx, "com.example.restocktracker", "Example Tracker", "IN STOCK at Walmart! Final Fantasy Collector Booster Box in stock", System.currentTimeMillis() + 60_000).isEmpty())
        assertTrue("it is in Activity", s.log().any { it.contains("Tracker alert (Example Tracker)") })
        assertTrue("the app is listed with its switch on", Trackers.apps().any { it.first == "com.example.restocktracker" && it.third })
        Trackers.choose("com.example.restocktracker", "Example Tracker", false)
        assertTrue("switched off by you: not read", Trackers.heard(ctx, "com.example.restocktracker", "Example Tracker", words, System.currentTimeMillis() + 120_000).isEmpty())
        assertTrue("the switch stays off", Trackers.apps().any { it.first == "com.example.restocktracker" && !it.third } && Trackers.offApps().containsKey("com.example.restocktracker"))
        Trackers.choose("com.example.restocktracker", "Example Tracker", true)
        assertEquals("named as your tracker: an alert without the word 'in stock' counts too", listOf("B0TRACK001"),
            Trackers.heard(ctx, "com.example.restocktracker", "Example Tracker", "Final Fantasy Collector Booster Box at Amazon", System.currentTimeMillis() + 180_000))
        assertTrue("the named app is kept", Trackers.chosenApps().containsKey("com.example.restocktracker"))
        assertTrue("the report says it", Trackers.status(ctx).contains("ONLY tracker apps are read") && Trackers.status(ctx).contains("notifications of other apps (never read)"))
        Trackers.choose("com.example.chat", "Chat", true)
        assertEquals("an app you added yourself is read from then on", listOf("B0TRACK001"), Trackers.heard(ctx, "com.example.chat", "Chat", words, System.currentTimeMillis() + 240_000))
        Trackers.choose("com.example.chat", "Chat", false)
        Trackers.choose("com.example.restocktracker", "Example Tracker", false); Trackers.reset(); s.remove("trk1")
        val id = System.currentTimeMillis()
        Relay.takeNotice(mapOf("id" to id, "title" to "Test notice", "text" to "Shown once."))
        val n = s.log().count { it.contains("Notice from Restalker: Test notice") }
        assertEquals("the notice is in Activity", 1, n)
        Relay.takeNotice(mapOf("id" to id, "title" to "Test notice", "text" to "Shown once."))
        Relay.takeNotice(mapOf("id" to id - 5, "title" to "Older notice", "text" to "Never shown."))
        assertEquals("the same notice is not shown twice, an older one never", 1, s.log().count { it.contains("Notice from Restalker:") && (it.contains("Test notice") || it.contains("Older notice")) })
        s.setSettings { it.copy(crowd = crowd) }
    }

    /** 1.1.9 (owner, 2026-11-28: "the phones are set to buy even without the computer so this needs to be verified to work"): a phone
     *  that is NOT linked to any PC. The product's page shows a reseller over the cap (the Hobbit box on 2026-11-25/26: $698); Amazon's
     *  own offer under the cap stands only in Amazon's list of all offers. A tracker app alerts. The phone asks for the list (the
     *  light look, in the real browser part), sees Amazon's offer, opens the page with Amazon as the seller and buys - and the
     *  report says how long each step took. */
    @Test fun t8h_phoneAlone_trackerAlert_lightLook_buysAmazonsOwnOffer() {
        site.items["B0TEST0001"] = FakeAmazonSite.Item(true, 698.0, FakeAmazonSite.TITLE)
        site.pinItems["B0TEST0001"] = FakeAmazonSite.Item(false, 99.99, FakeAmazonSite.TITLE)      // (Amazon's own offer is not there yet)
        site.checkoutPrice = 99.99
        start(false, true, Product(id = "a1", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        assertTrue("the first look (the product's page) is done", waitFor(60_000) { p("B0TEST0001").lastCheck > 0 })
        assertTrue("the page shows only the reseller: over the cap, nothing bought (${p("B0TEST0001").status})", p("B0TEST0001").status.startsWith("for sale over your cap") && site.places == 0)
        val eng = WatchService.instance!!.engine
        // the list is asked and read in the phone's real browser part: a used offer and a reseller over the cap -> nothing to buy
        site.lists["B0TEST0001"] = site.aod(Triple("NNU Store", 698.0, true), Triple("Amazon Resale", 60.0, false))
        eng.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 99.99))
        assertTrue("the list was asked for", waitFor(30_000) { site.requests.any { it.contains("/gp/product/ajax/aodAjaxMain/?asin=B0TEST0001") } })
        assertTrue("the list was read (its answers count as read): ${eng.listLadder.text()}", waitFor(20_000) { eng.listLadder.good >= 1 })
        Thread.sleep(2_000)
        assertEquals("a used offer under the cap and a reseller over it: nothing is bought", 0, site.places)
        // 1.1.14: the alert went STRAIGHT to the page with Amazon as the seller (the list was asked alongside, on its own page), and
        // the report says how long the first action took
        assertTrue("the page with Amazon as the seller was opened at the alert", site.requests.any { it.contains("/dp/B0TEST0001?m=ATVPDKIKX0DER") })
        assertTrue("the report times the alert: ${eng.alertTimesText()}", waitFor(20_000) { eng.alertTimesText().contains("Amazon's offers list, asked at the same moment") })
        site.pinItems["B0TEST0001"] = FakeAmazonSite.Item(true, 99.99, FakeAmazonSite.TITLE)       // Amazon's own offer comes
        // Amazon's own new offer appears in the list (not on the product's page)
        val t0 = System.currentTimeMillis()
        site.lists["B0TEST0001"] = site.aod(Triple("NNU Store", 698.0, true), Triple("Amazon.com", 99.99, true))
        val ok = waitFor(120_000) { RkApp.store().purchases().isNotEmpty() }
        shot("t8h_after_purchase"); dumpLog("t8h")
        assertTrue("bought (${p("B0TEST0001").status}; ${eng.listLadder.text()})", ok)
        val took = RkApp.store().purchases().first().at - t0
        assertTrue("within the close watch - the list is asked every few seconds after an alert, not at the next 60-s turn (took $took ms)", took < 45_000)
        assertEquals("one order", 1, site.places)
        assertTrue("the page with Amazon as the seller was opened", site.requests.any { it.contains("/dp/B0TEST0001?m=ATVPDKIKX0DER") })
        assertTrue("Activity says where it was seen", RkApp.store().log().any { it.contains("Amazon's offers list shows Amazon at \$99.99") })
        val tx = eng.lightText()
        assertTrue("the report has the times of this checkout, and that no PC took part: $tx", tx.contains("BOUGHT") && tx.contains("no PC was heard - this phone alone") && tx.contains("Amazon's offers list") && tx.contains("of it: Amazon's own answer") && tx.contains("What the app's watching spent its time on"))
        assertTrue("never linked to a PC in this test", !DeskLink.get().linked())
    }

    /** 1.1.18 (the owner, 2026-12-13: "figure out a way to prevent the issue from ever happening. Find another way"): the watching
     *  has a browser identity of its own - not signed in anywhere, its own cookies - and when Amazon refuses it, a fresh one takes
     *  over at once. The browser you signed in with keeps its sign-in through all of it. (On a phone whose browser part cannot
     *  keep a second identity there is one browser, as before - the test says which kind this phone is.) */
    @Test fun t8j_theWatching_hasItsOwnIdentity_andAFreshOneWhenAmazonRefusesIt() {
        val cm = android.webkit.CookieManager.getInstance()
        cm.setAcceptCookie(true); cm.setCookie("https://www.amazon.com", "x-rk-test=signed-in-here; Path=/; Secure"); cm.flush()
        site.items["B0TEST0001"] = FakeAmazonSite.Item(true, 698.0, FakeAmazonSite.TITLE)
        site.lists["B0TEST0001"] = site.aod(Triple("NNU Store", 698.0, true))
        start(false, true, Product(id = "a1", asin = "B0TEST0001", cap = 120.0, buy = false, watch = true))
        assertTrue("the first look is done", waitFor(60_000) { p("B0TEST0001").lastCheck > 0 })
        val svc = WatchService.instance!!; val eng = svc.engine
        val wp = com.restalker.mobile.web.WatchProfile
        val own = wp.supported()
        println("=== t8j: this phone's browser part " + (if (own) "KEEPS" else "CANNOT keep") + " a second identity. " + wp.text())
        fun asked() = site.requests.count { it.contains("/gp/product/ajax/aodAjaxMain/?asin=B0TEST0001") }
        eng.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 99.99))                 // (a tracker's alert: the list is asked now, not at the product's next turn)
        assertTrue("the list is asked (${eng.listLadder.text()} | ${wp.text()})", waitFor(120_000) { asked() >= 1 })
        if (!own) {
            assertTrue("one browser for everything, as before", svc.watchWeb == null && !svc.peekWeb.ownIdentity)
            return
        }
        assertTrue("the watching pages live in their own identity (${wp.text()})", svc.watchWeb != null && svc.peekWeb.ownIdentity && svc.watchWeb!!.ownIdentity)
        assertTrue("the watching browser does not carry your sign-in", !svc.peekWeb.cookies("https://www.amazon.com").contains("signed-in-here"))
        assertTrue("the browser you signed in with has it", svc.web.cookies("https://www.amazon.com").contains("signed-in-here"))
        // Amazon shows the watching browser its robot page: a fresh identity, and the next look is answered
        val name0 = wp.name
        site.lists["B0TEST0001"] = "<!doctype html><html><body><p>To discuss automated access to Amazon data please contact api-services-support@amazon.com.</p></body></html>"
        eng.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 99.99))
        val renewed = waitFor(120_000) { wp.name != name0 }
        site.lists["B0TEST0001"] = site.aod(Triple("NNU Store", 698.0, true))
        dumpLog("t8j")
        assertTrue("a fresh watching identity was made when Amazon refused the old one (${eng.watchText()} | ${wp.text()} | ${eng.listLadder.text().takeLast(260)})", renewed)
        val n0 = asked()
        eng.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 99.99))
        val again = waitFor(150_000) { asked() > n0 && Regex("answered again after a fresh one [1-9]").containsMatchIn(eng.watchText()) }
        println("=== t8j: " + eng.watchText().take(400) + " || " + wp.text())
        assertTrue("the fresh identity is answered again (${eng.watchText()} | ${eng.listLadder.text()})", again && eng.listLadder.on() && !eng.listLadder.refusedNow())
        assertTrue("the fresh pages are in the new identity", svc.peekWeb.ownIdentity && svc.watchWeb!!.ownIdentity && wp.name != name0)
        assertTrue("your sign-in is untouched", svc.web.cookies("https://www.amazon.com").contains("signed-in-here") && !svc.peekWeb.cookies("https://www.amazon.com").contains("signed-in-here"))
        assertTrue("nothing was asked of you", RkApp.store().log().none { it.contains("Amazon is not answering") || it.contains("prove it's a person") })
    }

    /** 1.1.10 (the owner's phone, 2026-11-29: after a reported Hobbit restock the phone looked 5 times in 4 minutes - it should be
     *  about 30; both times the phone lay unused, its screen off). The same with the screen OFF here: a tracker alerts, and the list
     *  must be asked every few seconds all the same. The times of every look are printed for the record. */
    @Test fun t8i_screenOff_theCloseWatch_keepsItsPace() {
        site.items["B0TEST0001"] = FakeAmazonSite.Item(true, 698.0, FakeAmazonSite.TITLE)
        site.lists["B0TEST0001"] = site.aod(Triple("NNU Store", 698.0, true))
        start(false, true, Product(id = "a1", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        assertTrue("the first look is done", waitFor(60_000) { p("B0TEST0001").lastCheck > 0 })
        val ui = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        fun sh(c: String) { try { ui.executeShellCommand(c).close() } catch (e: Exception) { } }
        val eng = WatchService.instance!!.engine
        try {
            sh("input keyevent KEYCODE_SLEEP"); Thread.sleep(6_000)
            val state = WatchService.deviceState(ctx)
            fun asked() = site.requests.count { it.contains("/gp/product/ajax/aodAjaxMain/?asin=B0TEST0001") }
            val n0 = asked()
            eng.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 99.99))
            Thread.sleep(60_000)
            val n = asked() - n0
            println("=== t8i: device state '$state'; the list was asked $n times in 60 s with the screen off")
            println("=== t8i: " + eng.lightText().lines().filter { it.contains("How long a look") || it.contains("spent its time") }.joinToString(" || "))
            assertTrue("the screen is off ($state)", state.contains("screen off"))
            assertTrue("a look every few seconds also with the screen off: asked $n times in 60 s (${eng.lightText().lines().firstOrNull { it.contains("How long a look") }})", n >= 5)      // (1.1.17: the close watch keeps Amazon's pace - 10 s to begin with; it was every 6 s)
        } finally {
            sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard"); Thread.sleep(1_500)
        }
    }

    @Test fun t8f_purchaseLimit_isKeptForTheSeller() {
        site.limitAtCheckout = true
        start(false, true, Product(id = "tr", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        val ended = waitFor(200_000) { val x = p("B0TEST0001"); !x.inProgress && x.limits.isNotEmpty() }
        Thread.sleep(2_000)
        var x = p("B0TEST0001")
        val checkouts = { site.requests.count { it.contains("/checkout/p/") } }
        val n0 = checkouts()
        assertTrue("the checkout ended with the limit kept (${x.status})", ended)
        assertEquals("never an order", 0, site.places)
        assertTrue("kept for the seller of that offer (${x.limits})", x.limits["ATVPDKIKX0DER"]?.get("name") == "Amazon.com")
        assertTrue("no failed try is counted, Buy stays on, nothing is locked (${x.fails} ${x.buy} ${x.lockedUntil})", x.fails == 0 && x.buy && x.lockedUntil == 0L && !x.purchased && !x.attempted)
        // the next look at the same seller's offer: said so, no second checkout
        val looked = waitFor(150_000) { p("B0TEST0001").status.startsWith("seller limit") }
        dumpLog("t8_limit")
        x = p("B0TEST0001")
        assertTrue("the next look says the seller is limited (${x.status})", looked && x.status.contains("Amazon.com"))
        assertEquals("no second checkout for that seller", n0, checkouts())
        assertEquals("still no order", 0, site.places)
    }

    @Test fun t8a_trap_priceHigherAtCheckout() = trap("price", { it.checkoutPrice = 149.99 }) { it.status.startsWith("NOT BOUGHT") }
    @Test fun t8b_trap_shippingOver20() = trap("shipping", { it.shipping = 25.0 }) { it.status.contains("shipping") }
    @Test fun t8c_trap_soldOutAtCheckout() = trap("soldout", { it.soldOutAtCheckout = true }) { it.status.contains("unavailable", true) || it.status.contains("out of stock", true) }
    @Test fun t8d_trap_otherItemInOrder() = trap("extra", { it.extraItem = true }) { it.status.startsWith("NOT BOUGHT") }
    @Test fun t8e_trap_signInAtCheckout() = trap("signin", { it.signinAtCheckout = true }) { it.status.contains("sign in", true) }

    /** 1.1.19 (the owner, 2026-12-14: Amazon's "cannot be shipped to your address" words are "a bot detection tactic ... any normal
     *  human user would refresh the page" - the PC alerted him about his address six times for a product that ships to him): the
     *  REAL page part meets those words at the checkout, ends that try at once, the next way starts, and the product is bought.
     *  No message about an address, nothing asked of the user. */
    @Test fun t8k_cannotBeShippedWords_atTheCheckout_theNextWayAtOnce_bought() {
        site.shipWords = 1
        ctx.getSystemService(android.app.NotificationManager::class.java).let { nm0 -> nm0.activeNotifications.filter { it.id != Notifier.ONGOING_ID }.forEach { nm0.cancel(it.tag, it.id) } }      // (the alerts of the tests before this one)
        start(false, true, Product(id = "sw", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        val ok = waitFor(240_000) { p("B0TEST0001").purchased }
        dumpLog("t8k")
        assertTrue("bought on the next way (${p("B0TEST0001").status}): ${tail()}", ok)
        assertEquals("one order", 1, site.places)
        assertEquals("the words were met once", 0, site.shipWords)
        val log = RkApp.store().log()
        assertTrue("the try ended at once and the next started: ${tail()}", log.any { it.contains("Amazon stopped this checkout - trying again at once") })
        assertTrue("nothing about an address is said to you", log.none { it.contains("your address", true) || it.contains("delivery address", true) })
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        val titles = nm.activeNotifications.filter { it.id != Notifier.ONGOING_ID }.mapNotNull { it.notification?.extras?.getCharSequence("android.title")?.toString() }
        assertTrue("no alert asks you anything: $titles", titles.none { it.contains("address", true) || it.contains("needs you", true) })
        assertTrue("every alert is one short line: $titles", titles.all { it.length <= com.restalker.mobile.core.Brief.MAX })
    }

    /** 1.1.19 (the owner since 2026-12-04: at Target's sign-in "nothing happens when I click continue" - Target's page asks the
     *  browser a passkey question before Continue goes on, and the app's window could not answer; proven on the real store on
     *  2026-12-14). Here with a stand-in store page that does the same: (1) the window ANSWERS, and Continue goes on to the
     *  password step - with a password, no passkey; (2) a page whose Continue does nothing at all: the window notices it, opens
     *  again by the next way by itself, and the way is kept. Nothing is typed by the app. */
    @Test fun t24t_storeSignIn_answersThePasskeyQuestion_andTakesTheNextWayWhenAPressChangesNothing() {
        val wm = com.restalker.mobile.core.Stores.byKey("walmart")!!
        val S = com.restalker.mobile.core.SignWays
        RkApp.store().writeFile(S.FILE, "{}")
        var dead = false
        fun html() = "<!doctype html><html><head><meta charset=\"utf-8\"><title>Sign in</title></head><body><h1 id=\"h\">Sign in or create account</h1>" +
            "<input id=\"u\" type=\"text\" name=\"username\"><button id=\"c\" onclick=\"go()\">Continue</button><script>function go(){" +
            (if (dead) "" else "PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable().then(function(){document.body.innerHTML='<h1 id=\\'h\\'>Enter your password</h1><input type=\\'password\\' id=\\'pw\\'>'})") +
            "}</script></body></html>"
        AmazonWeb.testSite = { url, method -> if (android.net.Uri.parse(url).host?.endsWith("walmart.com") == true) "text/html" to html() else site.handle(url, method) }
        fun open() = androidx.test.core.app.ActivityScenario.launch<com.restalker.mobile.ui.BrowserActivity>(
            android.content.Intent(ctx, com.restalker.mobile.ui.BrowserActivity::class.java).putExtra(com.restalker.mobile.ui.BrowserActivity.EXTRA_URL, wm.signin))
        fun ev(sc: androidx.test.core.app.ActivityScenario<com.restalker.mobile.ui.BrowserActivity>, js: String): String {
            val ref = java.util.concurrent.atomic.AtomicReference(""); val l = java.util.concurrent.CountDownLatch(1)
            sc.onActivity { a -> val w = a.ownPage; if (w == null) l.countDown() else w.evaluateJavascript(js) { v -> ref.set(v ?: ""); l.countDown() } }
            l.await(5, java.util.concurrent.TimeUnit.SECONDS); return ref.get()
        }
        fun press(sc: androidx.test.core.app.ActivityScenario<com.restalker.mobile.ui.BrowserActivity>): Boolean {
            if (!waitFor(20_000) { ev(sc, "(document.getElementById('c')&&window.__rkStall)?'yes':'no'").contains("yes") }) return false
            ev(sc, "(function(){document.getElementById('u').value='someone@example.com';document.getElementById('c').click();return 'ok'})()")
            return true
        }
        try {
            // (1) the page asks its passkey question: the window answers, Continue goes on
            val sc = open()
            assertTrue("the sign-in page is there: ${tail()}", press(sc))
            var on = waitFor(8_000) { ev(sc, "document.getElementById('h').innerText").contains("Enter your password") }
            val how = RkApp.store().log().lastOrNull { it.contains("its sign-in window answers passkey questions by") } ?: ""
            println("=== t24t: $how | first way went on: $on | page: " + ev(sc, "document.getElementById('h').innerText") + " | passkey part: " + ev(sc, "typeof window.PublicKeyCredential") + " stand-in: " + ev(sc, "String(window.__rkStub||0)"))
            if (on) {
                Thread.sleep(11_000)
                assertEquals("no way was changed for a press that worked", 0, S.wayOf(RkApp.store(), "walmart"))
                assertTrue("nothing was said about a press that changed nothing", RkApp.store().log().none { it.contains("Walmart: a press on its sign-in page changed nothing") })
            } else {
                // (this phone's own passkey part did not answer the page: exactly the case the next way is there for - by itself)
                assertTrue("the window took the next way by itself: ${tail()}", waitFor(25_000) { S.wayOf(RkApp.store(), "walmart") == 1 })
                assertTrue("the page is there anew", waitFor(20_000) { ev(sc, "(document.getElementById('u')&&document.getElementById('u').value==='')?'yes':'no'").contains("yes") })
                assertTrue("pressed again", press(sc))
                on = waitFor(8_000) { ev(sc, "document.getElementById('h').innerText").contains("Enter your password") }
                println("=== t24t: by the second way: $on | " + (RkApp.store().log().lastOrNull { it.contains("its sign-in window answers passkey questions by") } ?: ""))
            }
            assertTrue("Continue went on to the password step ($how)", on)
            try { File(File(ctx.filesDir, "shots").also { it.mkdirs() }, "t24t_how.txt").writeText("first way: $how\nnow: " + (RkApp.store().log().lastOrNull { it.contains("its sign-in window answers passkey questions by") } ?: "") +
                "\npasskey part: " + ev(sc, "typeof window.PublicKeyCredential") + ", stand-in: " + ev(sc, "String(window.__rkStub||0)") + ", Android " + Build.VERSION.SDK_INT + "\n") } catch (e: Exception) { }
            sc.close()
            RkApp.store().writeFile(S.FILE, "{}")
            // (2) a page whose Continue does nothing: noticed, and the window opens again by the next way - twice
            dead = true
            val sd = open()
            assertTrue("the sign-in page is there", press(sd))
            val first = waitFor(25_000) { S.wayOf(RkApp.store(), "walmart") == 1 }
            assertTrue("a press that changed nothing moved it to the second way: ${tail()}", first && RkApp.store().log().any { it.contains("Walmart: a press on its sign-in page changed nothing (way 1 of 3") })
            assertTrue("the window opened again by itself (the page is there anew, empty)", waitFor(20_000) { ev(sd, "(document.getElementById('u')&&document.getElementById('u').value==='')?'yes':'no'").contains("yes") })
            assertTrue("pressed again", press(sd))
            val second = waitFor(25_000) { S.wayOf(RkApp.store(), "walmart") == 2 }
            assertTrue("... and to the third: ${tail()}", second)
            shot("t24t_signin_next_way")
            sd.close()
            assertEquals("the way is kept for the next opening", 2, S.wayOf(RkApp.store(), "walmart"))
        } finally {
            RkApp.store().writeFile(S.FILE, "{}")
            AmazonWeb.testSite = { url, method -> site.handle(url, method) }
        }
    }

    @Test fun t9_noOrderNumber_stillFoundInOrders() {
        site.noOrderNumber = true
        start(false, true, Product(id = "nn", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        val ok = waitFor(200_000) { RkApp.store().purchases().isNotEmpty() }
        dumpLog("t9")
        assertTrue(ok)
        assertEquals(1, site.places)
        assertTrue("found in the order list", RkApp.store().purchases().first().verified)
    }

    @Test fun t10_browserCrash_recovers() {
        start(false, false, Product(id = "cr", asin = "B0TEST0002", cap = 120.0, buy = false, watch = true))
        assertTrue(waitFor(60_000) { p("B0TEST0002").lastCheck > 0 })
        val before = WatchService.instance!!.web.web
        val l = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(android.os.Looper.getMainLooper()).post { before.loadUrl("chrome://crash"); l.countDown() }
        l.await()
        val replaced = waitFor(20_000) { WatchService.instance?.web?.web !== before }
        val t0 = p("B0TEST0002").lastCheck
        WatchService.cmd(ctx, "check", "cr")
        val again = waitFor(60_000) { p("B0TEST0002").lastCheck > t0 }
        dumpLog("t10")
        assertTrue("a new browser was made after the crash", replaced)
        assertTrue("watching works after the crash", again && p("B0TEST0002").status.startsWith("out of stock"))
    }

    @Test fun t11_appKilledDuringCheckout_neverBuysTwice() {
        site.loadMs = 6000
        start(false, true, Product(id = "kl", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
        assertTrue("the order was being placed", waitFor(120_000) { p("B0TEST0001").attempted })
        WatchService.stop(ctx)                      // the app is closed right then (like the phone killing it)
        assertTrue(waitFor(15_000) { WatchService.instance == null })
        val placedBefore = site.places
        val checkouts = site.requests.count { it.contains("/itemselect") }
        site.loadMs = 1500
        WatchService.start(ctx)
        WatchService.cmd(ctx, "check", "kl")
        Thread.sleep(45_000)
        dumpLog("t11")
        val x = p("B0TEST0001")
        assertTrue("at most one order ($placedBefore, now ${site.places})", site.places <= 1)
        assertEquals("no new checkout after the restart", checkouts, site.requests.count { it.contains("/itemselect") })
        assertTrue("still locked: ${x.status}", x.attempted)
        assertTrue("not running any more", !x.inProgress)
    }

    @Test fun t12_afterRestartOrUpdate_watchingStartsAgain() {
        val s = RkApp.store()
        s.setSettings { it.copy(watching = true) }
        BootReceiver().onReceive(ctx, android.content.Intent(android.content.Intent.ACTION_MY_PACKAGE_REPLACED))
        assertTrue("watching restarted", waitFor(15_000) { WatchService.instance != null })
    }

    @Test fun t14_reports_arrive_byButtonAndByThemselves() {
        // 1.1.15 (owner, 2026-12-05: "simply giving something a 'not delivered' message option is unacceptable ... guarantee that it
        // works"): a report is written down on the phone, handed to Restalker's relay, and "delivered" only with the relay's receipt;
        // until then it stays on the phone and is sent again by itself. The test build never talks to the real relay (its reports must
        // not land with the team): a stand-in answers in its place, as the real one does (the real one took a report from a test
        // phone, kept it and gave it back when read from outside - 2026-12-06, runs 47638826767 and 47640414907).
        val got = java.util.Collections.synchronizedList(ArrayList<Map<String, Any?>>())
        val refuse = java.util.concurrent.atomic.AtomicInteger(0); val asked = java.util.concurrent.atomic.AtomicInteger(0)
        Relay.standIn = { _, path, body ->
            if (path != "/v1/report") null
            else { asked.incrementAndGet()
                if (refuse.getAndDecrement() > 0) null
                else { got.add(com.restalker.mobile.core.MiniJson.obj(body) ?: emptyMap()); "{\"ok\":true,\"id\":${40 + got.size},\"kept\":true}" } } }
        Relay.testOn = true
        val notes = StringBuilder()
        try {
            // 1) the button (Reporter.send = what Report problem does)
            val done = java.util.concurrent.CountDownLatch(1); var ok = false
            RkApp.store().log("t14 marker 1")
            Reporter.send(ctx, "sent by you") { ok = it; done.countDown() }
            done.await(90, java.util.concurrent.TimeUnit.SECONDS)
            val first = got.firstOrNull(); val text1 = first?.get("text")?.toString() ?: ""
            assertTrue("the button's report was delivered (the relay's receipt): $ok '${Reporter.lastReceipt}'", ok && Reporter.lastReceipt == "41")
            assertTrue("its receipt is in the log", RkApp.store().log().any { it.contains("Report delivered - the relay keeps it (receipt 41)") && it.contains("sent by you") })
            assertEquals("nothing is left waiting on the phone", 0, com.restalker.mobile.core.ReportBox.waiting(RkApp.store()))
            assertTrue("it can be read: its title, the app's version, the log", first?.get("title").toString().contains("sent by you") && text1.contains("Restalker Mobile v") && text1.contains("t14 marker 1"))
            notes.append("button: delivered (receipt ${Reporter.lastReceipt})\n")
            // 2) by itself: a checkout that does not buy (Amazon asks to sign in) sends one - and the relay does not answer at first:
            //    the report stays on the phone and is sent again by itself (30 seconds later)
            refuse.set(1)
            autoReports = true; site.signinAtCheckout = true
            start(false, true, Product(id = "rp", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true))
            val kept = waitFor(200_000) { RkApp.store().log().any { it.contains("Report not delivered yet") && it.contains("kept on this phone") } }
            val waitedOnPhone = kept && (com.restalker.mobile.core.ReportBox.waiting(RkApp.store()) == 1 || got.size == 2)
            val again = waitFor(200_000) { RkApp.store().log().any { it.contains("Report delivered") && it.contains("automatic: Sign in to Amazon") } }
            Thread.sleep(1_000)
            val second = got.getOrNull(1); val text2 = second?.get("text")?.toString() ?: ""
            notes.append(if (kept && again) "automatic: kept, then delivered (receipt ${Reporter.lastReceipt}; the relay was asked ${asked.get()} times)\n" else "automatic: NOT delivered (kept $kept, delivered $again)\n")
            assertTrue("the automatic report waited on the phone while the relay did not answer", waitedOnPhone)
            assertTrue("... and was delivered by itself, with its receipt", again && Reporter.lastReceipt == "42" && asked.get() >= 3)
            assertEquals("nothing is left waiting on the phone", 0, com.restalker.mobile.core.ReportBox.waiting(RkApp.store()))
            assertTrue("the automatic report says why", second?.get("title").toString().contains("automatic: Sign in to Amazon") && text2.contains("Amazon asked to sign in"))
            // 1.0.4 (owner: "a generic message to allow automatic reporting, and sending a manual report"): the log names no one
            assertTrue("the log names no one", RkApp.store().log().none { it.contains("Report sent to") && !it.contains("the Restalker team") })
        } finally {
            Relay.standIn = null; Relay.testOn = false
            File(File(ctx.filesDir, "shots").also { it.mkdirs() }, "t14_report.txt").writeText(notes.toString() + "--- app log ---\n" + RkApp.store().log().takeLast(40).joinToString("\n"))
        }
    }

    /** 1.4: the desktop link on the real phone, through the real ntfy.sh: a desktop's post (made here with the desktop's rules) adds its
     *  product here with its groups; while the desktop is the buyer the phone stands by and does not check out; a desktop that says
     *  "stopped" hands buying back at once; the phone's own product reaches the channel (read back from outside, like the desktop). */
    @Test fun t15_desktopLink_realChannel() {
        val code = com.restalker.mobile.core.LinkCrypto.make()
        val (ch, sec) = com.restalker.mobile.core.LinkCrypto.parse(code)!!
        RkApp.store().add(Product(id = "mine", asin = "B0TEST0002", name = "Phone Product", cap = 50.0, watch = true, buy = false))
        assertEquals(null, DeskLink.get().connect(code))
        // 1.1.7: the default is that every linked device buys together - this test is about a device on which "PC only" was CHOSEN
        RkApp.store().setSettings { it.copy(buyMode = "pc", buyModeAt = System.currentTimeMillis()) }
        fun desk(amz: Boolean, bye: Boolean = false) {
            val now = System.currentTimeMillis() / 1000.0
            val o = linkedMapOf<String, Any?>("v" to 1, "d" to "d-test", "r" to "desktop", "at" to now, "amz" to amz, "bye" to bye, "items" to listOf(
                linkedMapOf("a" to "B0TEST0001", "n" to "Magic: The Gathering Hobbit Collector Booster Box", "c" to 120.0, "b" to true, "w" to true, "k" to "box",
                    "t" to 2.0, "g" to false, "ba" to 0.0, "gy" to "2026", "gs" to "The Hobbit")))
            val c = java.net.URL("https://ntfy.sh/$ch").openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("User-Agent", "Restalker-CI")
            c.outputStream.use { it.write(com.restalker.mobile.core.LinkCrypto.seal(sec, com.restalker.mobile.core.MiniJson.write(o)).toByteArray()) }
            assertTrue("posted", c.responseCode in 200..299); c.disconnect()
        }
        desk(amz = true)
        var r = ""
        val got = waitCycle(90_000) { r = DeskLink.get().cycle(); RkApp.store().products().any { it.asin == "B0TEST0001" } }
        val p1 = RkApp.store().products().firstOrNull { it.asin == "B0TEST0001" }
        File(File(ctx.filesDir, "shots").also { it.mkdirs() }, "t15_link.txt").writeText("cycle: $r\nstate: ${DeskLink.get().state()}\n" + RkApp.store().log().joinToString("\n"))
        assertTrue("the desktop's product arrived ($r)", got)
        assertEquals("2026", p1!!.year); assertEquals("The Hobbit", p1.set); assertEquals(true, p1.buy); assertEquals(120.0, p1.cap, 0.001)
        assertTrue("the desktop is the buyer", DeskLink.get().desktopBuys())
        // the phone stands by: the product is in stock and set to buy, but no checkout starts here
        start(false, true)
        waitFor(40_000) { RkApp.store().products().first { it.asin == "B0TEST0001" }.lastCheck > 0 }
        Thread.sleep(5_000)
        assertEquals("no checkout while the desktop buys", 0, site.requests.count { it.contains("/checkout") })
        // 2.1: standby - no wake lock, an alarm every 15 minutes instead
        WatchService.instance?.standbyCheck()
        assertTrue("standby alarm set", StandbyAlarm.isSet(ctx))
        // the desktop stops -> this phone buys again
        desk(amz = true, bye = true)
        assertTrue("stopped heard", waitCycle(90_000) { DeskLink.get().cycle(); !DeskLink.get().desktopBuys() })
        WatchService.instance?.standbyCheck()
        assertTrue("this phone is the buyer again: no standby alarm", !StandbyAlarm.isSet(ctx))
        // our product reached the channel (read from outside, as the desktop does)
        val lines = java.net.URL("https://ntfy.sh/$ch/json?poll=1&since=all").readText().lines().mapNotNull { com.restalker.mobile.core.MiniJson.obj(it) }
        val mine = lines.mapNotNull { com.restalker.mobile.core.LinkCrypto.unseal(sec, it["message"] as? String) }.map { com.restalker.mobile.core.MiniJson.obj(it)!! }
            .filter { it["r"] == "phone" }
        assertTrue("the phone posted its product", mine.any { m -> (m["items"] as List<*>).any { (it as Map<*, *>)["a"] == "B0TEST0002" } })
        DeskLink.get().unlink()
        assertTrue("unlinked", !DeskLink.get().linked())
    }

    /** 2.2 (Who buys = phone): the PC's fast signal on the REAL channel makes this phone look at the product at once and buy it (the
     *  product is not due for its own look); the phone says it is listening (heartbeat with its choice); the PC's checkout news is kept. */
    @Test fun t20_whoBuys_phone_pcSignal_realChannel() {
        val code = com.restalker.mobile.core.LinkCrypto.make()
        val (ch, sec) = com.restalker.mobile.core.LinkCrypto.parse(code)!!
        assertEquals(null, DeskLink.get().connect(code))
        fun post(to: String, o: Map<String, Any?>) {
            val c = java.net.URL("https://ntfy.sh/$to").openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("User-Agent", "Restalker-CI")
            c.outputStream.use { it.write(com.restalker.mobile.core.LinkCrypto.seal(sec, com.restalker.mobile.core.MiniJson.write(o)).toByteArray()) }
            assertTrue("posted", c.responseCode in 200..299); c.disconnect()
        }
        val now0 = System.currentTimeMillis()
        // 2.3: THIS device chose "Instead of PC" itself (each device its own choice); the PC hands Amazon over (amz = false, hand = true)
        RkApp.store().setSettings { it.copy(buyMode = "phone", buyModeAt = now0) }
        post(ch, linkedMapOf("v" to 1, "d" to "d-test", "r" to "desktop", "at" to now0 / 1000.0, "amz" to false, "hand" to true,
            "bm" to "pc", "bmAt" to now0 / 1000.0 + 60, "items" to emptyList<Any>()))
        assertTrue("the PC's word arrived", waitCycle(90_000) { DeskLink.get().cycle(); DeskLink.get().pcHanded() })
        assertEquals("a choice from the PC does not change this device", "phone", RkApp.store().settings().buyMode)
        assertTrue("the PC does not buy on Amazon", !DeskLink.get().desktopBuys())
        assertTrue("says so", DeskLink.get().state().second.contains("signals this device"))
        val pr = Product(id = "go1", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true, lastCheck = System.currentTimeMillis())
        start(false, true, pr)
        RkApp.store().update("go1") { it.copy(lastCheck = System.currentTimeMillis()) }          // (not due for its own look for a minute)
        GoListener.check()
        assertTrue("listening", waitFor(30_000) { GoListener.state == "listening" })
        Thread.sleep(1_500)
        post("$ch-go", linkedMapOf("v" to 1, "d" to "d-test", "r" to "desktop", "at" to System.currentTimeMillis() / 1000.0, "go" to mapOf("a" to "B0TEST0001", "pr" to 99.99)))
        val bought = waitFor(45_000) { site.places >= 1 }
        dumpLog("t20")
        assertTrue("bought at once after the PC's signal", bought)
        assertTrue("the log says why", RkApp.store().log().any { it.contains("the PC saw it in stock") })
        assertEquals("one order", 1, site.places)
        // the PC's checkout news is kept for Who buys = both
        post("$ch-go", linkedMapOf("v" to 1, "d" to "d-test", "r" to "desktop", "at" to System.currentTimeMillis() / 1000.0, "res" to mapOf("a" to "B0TEST0009", "k" to "failed")))
        assertTrue("PC news kept", waitFor(30_000) { GoListener.verdict("B0TEST0009")?.first == "failed" })
        // the heartbeat with this phone's choice reached the go channel (read from outside, as the PC does)
        val hb = java.net.URL("https://ntfy.sh/$ch-go/json?poll=1&since=all").readText().lines().mapNotNull { com.restalker.mobile.core.MiniJson.obj(it) }
            .mapNotNull { com.restalker.mobile.core.LinkCrypto.unseal(sec, it["message"] as? String) }.map { com.restalker.mobile.core.MiniJson.obj(it)!! }
            .filter { it["r"] == "phone" && it["hb"] != null }
        assertTrue("heartbeat with the choice", hb.any { it["bm"] == "phone" })
        GoListener.stop()
        DeskLink.get().unlink()
    }

    /** 1.5: the product's picture is read from its page (Amazon's own image address); Buy 2 buys twice in separate orders; the running
     *  notice goes to the no-icon channel when "Running icon" is off (and back). */
    @Test fun t16_picture_buy2_runningIcon() {
        val pr = Product(id = "q2", asin = "B0TEST0001", cap = 120.0, buy = true, watch = true, qty = 2, qtySince = System.currentTimeMillis() - 1000)
        RkApp.store().setSettings { it.copy(runIcon = false) }
        start(false, true, pr)
        val two = waitFor(240_000) { RkApp.store().purchases().count { it.asin == "B0TEST0001" } >= 2 }
        dumpLog("t16")
        assertEquals("the picture was read from the page", "https://m.media-amazon.com/images/I/B0TEST0001.jpg", p("B0TEST0001").image)
        assertTrue("Buy 2: two separate orders", two)
        Thread.sleep(20_000)
        assertEquals("no third order", 2, RkApp.store().purchases().count { it.asin == "B0TEST0001" })
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        val ch = nm.activeNotifications.firstOrNull { it.id == Notifier.ONGOING_ID }?.notification?.channelId
        assertEquals("no icon: the quiet channel", Notifier.CH_QUIET, ch)
        // 2.12: the engine's status no longer rewrites the notice (it never changes by itself); only the icon switch / standby redraw it
        val before = nm.activeNotifications.firstOrNull { it.id == Notifier.ONGOING_ID }?.notification?.extras?.getCharSequence("android.text")?.toString()
        WatchService.instance?.notifier?.status("check " + System.currentTimeMillis()); Thread.sleep(2_000)
        val after = nm.activeNotifications.firstOrNull { it.id == Notifier.ONGOING_ID }?.notification?.extras?.getCharSequence("android.text")?.toString()
        assertEquals("the notice's words do not change with the status", before, after)
        // 1.1.19 (owner, 2026-12-14: "Hide" led to the phone's settings and read as if it switched every alert off - "let it be simply
        // that ... the message simply says restalker is running"): the notice says that and nothing else - no text, no button
        val note = nm.activeNotifications.firstOrNull { it.id == Notifier.ONGOING_ID }?.notification
        val acts = note?.actions?.map { it.title.toString() } ?: emptyList()
        assertEquals("the notice says Restalker is running", "Restalker is running", note?.extras?.getCharSequence("android.title")?.toString())
        assertTrue("no text under it and no button on it: ${note?.extras?.getCharSequence("android.text")} $acts", acts.isEmpty() && note?.extras?.getCharSequence("android.text").isNullOrEmpty())
        RkApp.store().setSettings { it.copy(runIcon = true, noticeHidden = false) }
        assertTrue("icon back", waitFor(45_000) { WatchService.instance?.notifier?.refreshNotice(); nm.activeNotifications.firstOrNull { it.id == Notifier.ONGOING_ID }?.notification?.channelId == Notifier.CH_WATCH })
        RkApp.store().setSettings { it.copy(runIcon = false) }
    }

    /** 1.7 (owner: "The pictures aren't populating still"): on Amazon's PHONE page the picture is somewhere else and the page also has a
     *  grey placeholder pixel and Amazon's logo - 1.5/1.6 kept the grey pixel. The real picture must be taken, and the self-check must
     *  have nothing to say about it. */
    @Test fun t17_picture_from_amazons_phone_page() {
        site.phoneLayout = true
        start(true, false, Product(id = "pp", asin = "B0TEST0001", cap = 120.0, buy = false, watch = true))
        val ok = waitFor(90_000) { p("B0TEST0001").image.isNotBlank() }
        dumpLog("t17")
        assertTrue("a picture was taken", ok)
        assertEquals("the real picture, not the grey pixel / logo", "https://m.media-amazon.com/images/I/B0TEST0001P.jpg", p("B0TEST0001").image)
        assertEquals("found", com.restalker.mobile.core.Engine.picInfo["B0TEST0001"])
        // a picture kept by 1.5/1.6 that is not a product picture is dropped when the app reads its products
        WatchService.stop(ctx); waitFor(10_000) { WatchService.instance == null }
        val s = RkApp.store()
        s.add(Product(id = "old", asin = "B0TEST0002", cap = 99.0, watch = false, image = "https://images-na.ssl-images-amazon.com/images/G/01/x-locale/common/grey-pixel.gif"))
        RkApp.resetStoreKeepFiles()
        assertEquals("placeholder dropped", "", RkApp.store().products().first { it.asin == "B0TEST0002" }.image)
    }

    /** 1.7: Amazon's real picture server, from this phone, the way the app downloads (internet needed - CI has it). Which addresses
     *  answer and how is written to the log for the report; at least one real Amazon product picture must load. */
    @Test fun t18_real_amazon_picture_server() {
        PicCache.clear(); PicCache.fetch = PicCache::realFetch
        val urls = listOf("https://m.media-amazon.com/images/I/41FYkVPzrIL.jpg", "https://m.media-amazon.com/images/I/51CjYz4iQHL.jpg",
            "https://m.media-amazon.com/images/I/41FYkVPzrIL._SL160_.jpg")
        val got = urls.map { u -> u to (PicCache.get(u)?.let { "${it.width}x${it.height}" } ?: PicCache.status[u]) }
        File(File(ctx.filesDir, "shots").also { it.mkdirs() }, "t18_amazon_pictures.txt").writeText(got.joinToString("\n") { "${it.first} -> ${it.second}" })
        android.util.Log.i("RK-T18", got.toString())
        assertTrue("a real Amazon picture loads: $got", got.any { it.second?.contains("x") == true && !it.second!!.startsWith("failed") })
        // kept: the second time comes from the phone (no download)
        PicCache.fetch = { throw java.io.IOException("no network in this check") }
        val again = urls.firstNotNullOfOrNull { u -> if (got.first { it.first == u }.second?.startsWith("failed") == false) u else null }!!
        PicCache.evictMemory()
        assertTrue("kept on the phone", PicCache.get(again) != null)
        PicCache.fetch = PicCache::realFetch
    }

    /** 2.0 (owner: "the app still hasnt been tested for checkout. We need a way to verify this will work independently from a PC"):
     *  a practice with ANY Amazon item in stock, at any price - the whole checkout, stopped before Place your order: never an order, the
     *  item is not left in the list, and "Real purchases" on changes nothing about that. */
    @Test fun t19_practice_with_any_item() {
        RkApp.store().setSettings { it.copy(practice = false, buying = true) }
        start(false, true)
        WatchService.cmd(ctx, "practiceany", "B0TEST0001")
        val done = waitFor(120_000) { RkApp.store().log().any { it.contains("Practice checkout reached Place your order") } }
        dumpLog("t19")
        assertTrue("the practice reached Place your order", done)
        assertEquals("nothing was ordered", 0, site.places)
        // (the item is taken out right after the practice ends - just after its log line; seen once on API 33 before that moment)
        assertTrue("the item is not left in the list", waitFor(10_000) { RkApp.store().products().none { it.asin == "B0TEST0001" } })
    }

    @Test fun t13_testMessage_andDiagnostics() {
        Notifier.test(ctx)
        Thread.sleep(1_500)
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        val shown = nm.activeNotifications.any { it.id == 42 }
        RkApp.store().add(Product(id = "dg", asin = "B0TEST0003", cap = 120.0))
        val d = Diag.text(ctx)
        File(File(ctx.filesDir, "shots").also { it.mkdirs() }, "t13_diagnostics.txt").writeText(d)
        assertTrue("test message shown", shown)
        assertTrue(d.contains("Restalker Mobile v") && d.contains("B0TEST0003") && d.contains("Log (newest last)"))
        assertTrue("no password or card text", !d.contains("password", true) && !d.contains("card number", true))
        assertTrue("the report says how the link travels (1.0.6)", d.contains("the link's way") || d.contains("the link's way: ?"))
    }

    /** 1.0.6 (owner, 2026-11-20: "The ntfy messages arent really needed anymore since the app can handle notifications"): a message of
     *  the linked PC (it comes sealed with the device's round, on the fast channel) is shown as this app's own notification - by its
     *  kind, and not when that kind is switched off in Settings. */
    @Test fun t20_the_pcs_alerts_are_shown_by_the_app() {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        fun titles() = nm.activeNotifications.mapNotNull { it.notification?.extras?.getCharSequence("android.title")?.toString() }
        RkApp.store().setSettings { it.copy(nBuy = true, nNeed = true, nRestock = true) }
        GoListener.take(mapOf("v" to 1, "r" to "desktop", "al" to mapOf("ti" to "BOUGHT: PC test box", "tx" to "\$99.99 - order 111-1", "k" to "purchase bought",
            "u" to "https://www.amazon.com/gp/css/order-history")))
        GoListener.take(mapOf("v" to 1, "r" to "desktop", "al" to mapOf("ti" to "Card code needed at Best Buy", "tx" to "Type it on the PC.", "k" to "purchase cvv")))
        assertTrue("the PC's purchase and its needs-you message are shown: ${titles()}", waitFor(8_000) { titles().containsAll(listOf("PC: BOUGHT: PC test box", "PC: Card code needed at Best Buy")) })
        val bought = nm.activeNotifications.first { it.notification?.extras?.getCharSequence("android.title")?.toString() == "PC: BOUGHT: PC test box" }.notification
        assertEquals("a purchase: the purchases channel", Notifier.CH_BUY, bought.channelId)
        assertEquals("with Open (the address the PC gave)", listOf("Open"), bought.actions?.map { it.title.toString() } ?: emptyList<String>())
        assertTrue("noted in Activity's log", RkApp.store().log().any { it.contains("From your PC: BOUGHT: PC test box") })
        // purchases switched off in Settings: the PC's purchase is not shown either; an empty title is nothing
        RkApp.store().setSettings { it.copy(nBuy = false) }
        GoListener.take(mapOf("v" to 1, "r" to "desktop", "al" to mapOf("ti" to "BOUGHT: second box", "tx" to "x", "k" to "purchase bought")))
        GoListener.take(mapOf("v" to 1, "r" to "desktop", "al" to mapOf("ti" to " ", "tx" to "x")))
        Thread.sleep(1_500)
        assertTrue("not shown when that kind is off: ${titles()}", titles().none { it.contains("second box") || it == "PC:  " })
        RkApp.store().setSettings { it.copy(nBuy = true) }
        nm.activeNotifications.filter { it.notification?.extras?.getCharSequence("android.title")?.toString()?.startsWith("PC: ") == true }.forEach { nm.cancel(it.id) }
    }

    // ------------------------------------------------------------------ 1.1.11: the other stores, on a phone
    // The real app, its real browser and the desktop's own store page part (assets/engine/store_content.js), against a stand-in store
    // at Target's address (FakeStoreSite; the same pages are read by that part in a computer's browser in tools/phone_store_test.mjs).
    private fun withStore(storeOn: Boolean, f: (FakeStoreSite) -> Unit = {}): FakeStoreSite {
        val shop = FakeStoreSite(); f(shop)
        AmazonWeb.testSite = { url, method -> shop.handle(url, method) ?: site.handle(url, method) }
        // (the virtual phone may count as on mobile data: the store pages are allowed there for the test)
        RkApp.store().setSettings { it.copy(storesOnData = true, storeBuy = if (storeOn) listOf("target") else emptyList()) }
        return shop
    }
    /** A watched product whose Amazon page is sold out (the stand-in Amazon's B0TEST0002) and that has a link to the stand-in store. */
    private fun atTarget(shop: FakeStoreSite, buy: Boolean) = Product(id = "s1", asin = "B0TEST0002", name = "The Hobbit Collector Booster Box", kind = "box", set = "The Hobbit",
        tokens = Tokens.fromTitle("The Hobbit Collector Booster Box"), cap = 100.0, watch = true, buy = buy,
        others = listOf(linkedMapOf<String, Any?>("s" to "Target", "st" to "", "pr" to null, "at" to 0L, "u" to shop.url)))
    private fun tail() = RkApp.store().log().takeLast(14).joinToString(" | ")

    /** 1.1.20 (the project's new home; the central settings): on a real phone - the home's files are reached by one of their two
     *  addresses, and by Restalker's own permanent address alone; the settings file the home serves carries Restalker's signature
     *  as THIS Android checks it; a changed copy of it is refused. */
    @Test fun t25_theHome_isReached_andItsSignedSettings_areTakenOnThisPhone() {
        fun get(u: String): String {
            val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 15_000; c.readTimeout = 25_000
            try { if (c.responseCode != 200) throw java.io.IOException("answer ${c.responseCode}"); return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
        }
        val home = com.restalker.mobile.core.Home; val central = com.restalker.mobile.core.Central
        var cat: String? = null; var signed: String? = null; var fwd: String? = null; var why = ""
        for (i in 1..4) {
            try {
                cat = home.fetch("mobile/catalog.json", ::get); signed = home.fetch(central.PATH, ::get)
                fwd = get(home.FORWARD + "mobile/catalog.json"); break
            } catch (e: Exception) { why = "${e.javaClass.simpleName}: ${e.message}"; Thread.sleep(6_000) }
        }
        assertTrue("the central list is reached ($why)", cat != null && home.isJson(cat!!) && cat!!.contains("\"products\""))
        assertTrue("Restalker's own permanent address alone reaches it too ($why)", fwd != null && home.isJson(fwd!!) && fwd!!.contains("\"products\""))
        assertTrue("the settings file is reached ($why)", signed != null)
        central.reset()
        try {
            assertTrue("its signature is Restalker's, as this Android checks it", central.open(signed) != null)
            assertTrue("a changed copy is refused", !central.take(RkApp.store(), signed!!.replace("\\\"n\\\"", "\\\"n\\\" "), false, System.currentTimeMillis()) && central.serial == 0L)
            assertTrue("a copy signed by another key is refused", central.open(signed, "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEYWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDVhYmNkZWZnaGlqa2xtbm9wcXJzdHV2d3h5ejAxMjM0NQ==") == null)
            assertTrue("the real file is taken", central.take(RkApp.store(), signed, false, System.currentTimeMillis()) && central.serial >= 1L)
        } finally { central.reset() }
    }

    /** 1.1.18 (the owner, 2026-12-13: "Verify that the buying browsers will stay signed in and not be required to sign in right at
     *  checkout time"): a store that is switched on for buying is checked AHEAD - the greeting on its home page, read in the
     *  browser you signed in with. Not signed in: said once, before any restock. Signed in again: seen at the next check. */
    @Test fun t20s_otherStore_theSignIn_isCheckedAhead_notAtTheCheckout() {
        val shop = withStore(storeOn = true) { it.stock = false; it.signedIn = false }
        start(false, true, atTarget(shop, buy = true))
        val eng = WatchService.instance!!.engine
        val told = waitFor(300_000) { RkApp.store().log().any { it.contains("Target: you are not signed in there in the app") } }
        println("=== t20s: " + eng.signText())
        assertTrue("said ahead of any checkout that Target is not signed in (${eng.signText()}) - ${tail()}", told)
        assertTrue("its home page was read: ${shop.requests.takeLast(6)}", shop.requests.any { it == "GET https://www.target.com/" })
        assertTrue("the report says so: ${eng.signText()}", eng.signText().contains("NOT signed in"))
        assertEquals("nothing was ordered", 0, shop.places)
        shop.signedIn = true
        eng.send(Engine.Cmd.StoreOpened("target"))                      // (you had Target open in the app's browser and closed it)
        val seen = waitFor(180_000) { eng.signText().contains("signed in - greeted by name") }
        println("=== t20s: " + eng.signText())
        assertTrue("signed in again: seen at once (${eng.signText()})", seen)
    }

    @Test fun t21_otherStore_boughtAtTheStore_withTheDesktopsOwnPagePart() {
        val shop = withStore(storeOn = true)
        start(false, true, atTarget(shop, buy = true))
        val ok = waitFor(240_000) { shop.places >= 1 && p("B0TEST0002").purchased }
        shot("t21_after_store_purchase"); dumpLog("t21")
        try { java.io.File(java.io.File(ctx.filesDir, "shots"), "t21.store.txt").writeText(shop.requests.joinToString("\n")) } catch (e: Exception) { }
        assertTrue("ordered at the stand-in store: places=${shop.places} - ${tail()}", ok)
        Thread.sleep(3_000)
        val q = p("B0TEST0002")
        assertEquals("ONE order at the store", 1, shop.places)
        assertEquals("none at Amazon", 0, site.places)
        assertTrue("bought, Buy is off, the store's order number is kept: $q", q.purchased && q.attempted && !q.buy && q.orderNumber == shop.orders[0])
        val pu = RkApp.store().purchases()
        assertTrue("the purchase is written down as bought at Target: $pu", pu.size == 1 && pu[0].store == "Target" && pu[0].verified && pu[0].order == shop.orders[0] && pu[0].price == 89.99)
        // (the Bought screen and the linked devices get the store's own name - never "Amazon" for a purchase made elsewhere)
        val mine = com.restalker.mobile.core.Buys.mine(pu, "this phone")
        assertTrue("the Bought screen names Target: $mine", mine.size == 1 && mine[0].store == "Target" &&
            com.restalker.mobile.core.Buys.mark(mine[0]) == ("Order confirmed by Target" to true))
        assertEquals("the linked devices hear Target", "Target", com.restalker.mobile.core.Buys.post(pu)[0]["s"])
        assertEquals("the store's cart is empty after the order", 0, shop.cartSize())
        assertTrue("Activity says so: ${tail()}", RkApp.store().log().any { it.contains("BOUGHT at Target") })
        assertEquals("the row shows what was seen there", "in", Stores.links(q).first().st)
        // still in stock at the store: it is never bought a second time
        Thread.sleep(20_000)
        assertEquals("never a second order", 1, shop.places)
    }

    @Test fun t22_otherStore_notSwitchedOn_onlyTellsYou() {
        val shop = withStore(storeOn = false)
        start(false, true, atTarget(shop, buy = true))
        val seen = waitFor(180_000) { Stores.links(p("B0TEST0002")).firstOrNull()?.st == "in" }
        dumpLog("t22")
        assertTrue("the product's row shows it in stock at the store: ${p("B0TEST0002").others} - ${tail()}", seen)
        assertEquals(89.99, Stores.links(p("B0TEST0002")).first().price ?: 0.0, 0.001)
        Thread.sleep(8_000)
        assertEquals("nothing ordered", 0, shop.places)
        assertEquals("nothing put into the cart", 0, shop.cartSize())
        assertTrue("you were told, and why it was not bought: ${tail()}", RkApp.store().log().any { it.contains("in stock at Target") && it.contains("not switched on for buying") })
        assertTrue(!p("B0TEST0002").purchased && !p("B0TEST0002").attempted)
    }

    // 1.1.12 (the owner's phone, 2026-12-03: every look at another store came back "unknown question" - the answer of the Amazon part:
    // the question had gone to the Amazon page that was open BEFORE the store's page). A store page that arrives slowly, right after
    // Amazon pages were open: it is read as the store's page - never answered by the page before it.
    @Test fun t24s_otherStore_aSlowPage_isNeverAnsweredByThePageBefore() {
        val shop = withStore(storeOn = false) { it.slowMs = 4_000 }
        start(false, true, atTarget(shop, buy = false))
        val seen = waitFor(240_000) { Stores.links(p("B0TEST0002")).firstOrNull()?.st == "in" }
        dumpLog("t24s")
        assertTrue("the slow store page was read as in stock: ${p("B0TEST0002").others} - ${tail()}", seen)
        assertTrue("no question was answered by the wrong page: ${tail()}", RkApp.store().log().none { it.contains("unknown question") })
        assertEquals(89.99, Stores.links(p("B0TEST0002")).first().price ?: 0.0, 0.001)
    }

    @Test fun t23_otherStore_aRobotCheckIsNeverAnswered_theStoreRests() {
        val shop = withStore(storeOn = true) { it.check = true }
        start(false, true, atTarget(shop, buy = true))
        val told = waitFor(180_000) { RkApp.store().log().any { it.contains("Target shows a human / security check") } }
        dumpLog("t23")
        assertTrue("the check is seen and said: ${tail()}", told)
        Thread.sleep(6_000)                       // (the page's own late requests, e.g. its icon)
        val n = shop.requests.size
        Thread.sleep(45_000)
        assertEquals("the store is left alone while it rests: ${shop.requests.takeLast(4)}", n, shop.requests.size)
        assertEquals("nothing ordered", 0, shop.places)
        assertEquals("nothing put into the cart", 0, shop.cartSize())
    }
}
