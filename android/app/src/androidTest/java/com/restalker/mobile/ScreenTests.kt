package com.restalker.mobile

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.restalker.mobile.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The app's screen: the version in the title, adding a product from an Amazon link. */
@RunWith(AndroidJUnit4::class)
class ScreenTests {
    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun p(asin: String) = RkApp.store().products().first { it.asin == asin }
    private val tag: String get() = InstrumentationRegistry.getArguments().getString("shotTag") ?: ""
    private fun shot(name0: String) {
        val name = name0 + tag
        try {
            val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
            val d = File(ctx.filesDir, "shots").also { it.mkdirs() }
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        } catch (e: Exception) { }
    }

    /** 2.7: every screen test starts with all product groups open - groups stay folded on purpose (folded.json), and the random taps
     *  run before the big-text pass fold some, which hid the products those tests look for */
    @get:Rule(order = 0) val openGroups = object : org.junit.rules.ExternalResource() {
        override fun before() { try { RkApp.store().writeFile("folded.json", "[]") } catch (e: Exception) { } }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    /** 2.7: scroll the home list to [m]; if it is not there, look once more after a moment (a slow test phone may still be drawing),
     *  and if it is still not there say what the list DID hold (what is in the app's list of products, and the list's rows) */
    private fun toList(m: androidx.compose.ui.test.SemanticsMatcher) {
        try { compose.onNodeWithTag("list").performScrollToNode(m); return } catch (e: AssertionError) { }
        compose.waitForIdle(); Thread.sleep(1_500); compose.waitForIdle()
        try { compose.onNodeWithTag("list").performScrollToNode(m) } catch (e: AssertionError) {
            shot("fail_list")
            val rows = try { compose.onNodeWithTag("list").printToString(maxDepth = 2) } catch (x: Throwable) { "(not readable: $x)" }
            val ps = RkApp.store().products().joinToString { it.asin + (if (it.watch) "" else "/nowatch") }
            throw AssertionError("not in the list: ${m.description} | products in the app: [$ps] | folded: ${RkApp.store().readFile("folded.json")} | the list:\n" +
                rows.lines().filter { "Tag:" in it || "Text =" in it }.joinToString("\n").take(4000), e)
        }
    }

    @Test fun t5_screen_titleAndAddProduct() {
        RkApp.store().products().forEach { RkApp.store().remove(it.id) }
        compose.onNodeWithTag("title").assertIsDisplayed()
        compose.onNodeWithTag("logo").assertIsDisplayed()                                          // 2.11: the logo in the header
        compose.waitForIdle(); toList(hasTestTag("mascot-note"))                                   // 2.11: the mascot, no products yet
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("title"))
        // the whole title, version included, is shown (not cut off) - with normal and with big text
        val lay = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("title").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(lay) }
        val l0 = lay.first(); val full = l0.layoutInput.text.text
        assertEquals("the whole title is visible: $full", full.length, l0.getLineEnd(l0.lineCount - 1, visibleEnd = true))
        assertEquals("no line is cut with ...", false, (0 until l0.lineCount).any { l0.isLineEllipsized(it) })
        assertTrue("the title starts with the name and the version: $full", full.startsWith("Restalker Mobile v${com.restalker.mobile.core.APP_VERSION}"))
        compose.onAllNodesWithText("Restalker Mobile v${com.restalker.mobile.core.APP_VERSION}", substring = true).onFirst().assertIsDisplayed()
        compose.onNodeWithTag("add").performClick()
        compose.onNodeWithTag("f-link").performTextInput("https://www.amazon.com/Magic-Hobbit/dp/B0TEST0001/ref=sr_1_1")
        compose.onNodeWithTag("f-cap").performTextInput("120")
        for (k in 0 until 3) {           // (2.1: once missed with big text on API 35 - the keyboard took the tap; as for a person, tap again)
            if (RkApp.store().products().any { it.asin == "B0TEST0001" }) break
            compose.waitForIdle(); compose.onNodeWithTag("f-save").performClick()
            try { compose.waitUntil(5_000) { RkApp.store().products().any { it.asin == "B0TEST0001" } }; break } catch (e: Throwable) { if (k == 2) throw e }
        }
        compose.waitForIdle()
        shot("t5_screen")
        assertEquals(120.0, p("B0TEST0001").cap, 0.001)
        toList(hasTestTag("product-B0TEST0001"))
        compose.onNodeWithTag("product-B0TEST0001").assertIsDisplayed()
    }
    /** 2.12: Settings parts are folded - open one (its line is tapped). */
    /** 2.15: the keyboard away, only if it is showing (the Back key then closes only the keyboard, not the sheet). */
    private fun hideKeyboard() {
        val dev = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val shown = { dev.executeShellCommand("dumpsys input_method").contains("mInputShown=true") }
        if (shown()) { dev.pressBack(); Thread.sleep(600) }
        compose.waitForIdle()
    }

    /** Opens a part of Settings (left open when it already is). 1.0.2: 13 parts became 6 - an old part's name opens the part it is in now. */
    private fun sec(key0: String) {
        val key = mapOf("devices" to "desk", "phone" to "amazon", "practice" to "amazon", "ntfy" to "notes", "discord" to "community",
            "crowd" to "community", "share" to "community", "problems" to "about")[key0] ?: key0
        compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("sech-$key").fetchSemanticsNodes().isNotEmpty() }
        if (compose.onAllNodesWithTag("secb-$key").fetchSemanticsNodes().isNotEmpty()) return
        compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-$key"))
        compose.onNodeWithTag("sech-$key").performClick(); compose.waitForIdle()
    }
    private fun secClose(key: String) {
        compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-$key"))
        compose.onNodeWithTag("sech-$key").performClick(); compose.waitForIdle()
    }

    @Test fun t6_firstRun_setupCard_andRealPurchasesNeedYes() {
        RkApp.store().products().forEach { RkApp.store().remove(it.id) }
        RkApp.store().setSettings { com.restalker.mobile.core.Settings() }
        compose.waitForIdle()
        compose.onNodeWithTag("setup").assertIsDisplayed()
        shot("t6_first_run")
        // 2.2 (owner: "load up with the option to be buying"): a new install buys for real (only products set to Buy, under the cap)
        assertEquals("a new install buys for real", false, RkApp.store().settings().practice)
        assertEquals("a new install has buying on", true, RkApp.store().settings().buying)
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("amazon")
        // 1.1.19 (owner, 2026-12-14: no practice in the app any more): no "Real purchases" switch, no practice box - buying has ONE switch
        compose.onNodeWithTag("buying").performScrollTo().assertIsDisplayed()
        assertTrue("no practice switch, no practice box", compose.onAllNodesWithTag("practice").fetchSemanticsNodes().isEmpty() && compose.onAllNodesWithTag("practice-any").fetchSemanticsNodes().isEmpty() &&
            compose.onAllNodesWithText("Practice", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // ... and the Watching line is one short status
        compose.onNodeWithTag("status", useUnmergedTree = true).performScrollTo().assertTextContains("Status: ", substring = true)
        shot("t6_amazon_settings")
    }

    @Test fun t7_addProduct_userMistakes() {
        compose.onNodeWithTag("add").performClick()
        compose.onNodeWithTag("f-link").performTextInput("https://www.ebay.com/itm/12345")
        compose.onNodeWithTag("f-cap").performTextInput("120")
        // (the keyboard is still sliding in: a tap during that can miss - as for a person, tap again)
        for (k in 0 until 3) {
            compose.waitForIdle(); compose.onNodeWithTag("f-save").performClick()
            try { compose.waitUntil(4_000) { compose.onAllNodesWithTag("f-err").fetchSemanticsNodes().isNotEmpty() }; break } catch (e: Throwable) { if (k == 2) throw e }
        }
        shot("t7_bad_link")
        compose.onNodeWithTag("f-link").performTextClearance()
        compose.onNodeWithTag("f-link").performTextInput("B0TEST0009")
        compose.onNodeWithTag("f-cap").performTextClearance()
        compose.onNodeWithTag("f-cap").performTextInput("4500")
        for (k in 0 until 3) {                                          // a big cap is asked about once (tap again if the keyboard took the tap)
            compose.waitForIdle(); compose.onNodeWithTag("f-save").performClick()
            try { compose.waitUntil(4_000) { compose.onAllNodesWithText("is that right?", substring = true).fetchSemanticsNodes().isNotEmpty() }; break } catch (e: Throwable) { if (k == 2) throw e }
        }
        assertEquals(false, RkApp.store().products().any { it.asin == "B0TEST0009" })
        for (k in 0 until 3) {
            compose.waitForIdle(); compose.onNodeWithTag("f-save").performClick()
            try { compose.waitUntil(5_000) { RkApp.store().products().any { it.asin == "B0TEST0009" } }; break } catch (e: Throwable) { if (k == 2) throw e }
        }
        assertEquals(4500.0, p("B0TEST0009").cap, 0.001)
    }

    @Test fun t9_reportButton_showsCodeToCopy() {
        // (the big-text run is a second run on the same phone: a report of the first run may still wait there)
        com.restalker.mobile.core.ReportBox.list(RkApp.store()).forEach { com.restalker.mobile.core.ReportBox.done(RkApp.store(), it.id) }
        // (the screen may still be drawing on a slow test phone: wait for it, and scroll a second time if the first try is too early)
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("tab3").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        shot("t9_settings")
        sec("problems")
        compose.onNodeWithTag("report").performScrollTo().performClick()
        compose.onNodeWithTag("report-note").performTextInput("test note: pictures missing")      // 1.6: your words go with it
        compose.onNodeWithTag("report-send").performClick()
        // 1.1.15 (owner: "there should be an animated circle when the user is waiting to send the manual report"; a report must ARRIVE):
        // a turning circle while it is sent; "delivered" only with the relay's receipt - else it is kept and sent again by itself
        compose.waitUntil(90_000) { compose.onAllNodesWithTag("report-msg").fetchSemanticsNodes().isNotEmpty() &&
            RkApp.store().log().any { it.contains("Report delivered") || it.contains("Report not delivered yet") } }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("report-wait").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle(); Thread.sleep(1_000)
        shot("t9_report")
        val delivered = RkApp.store().log().any { it.contains("Report delivered") }
        compose.onNodeWithText(if (delivered) "Receipt" else "Not delivered yet", substring = true).assertIsDisplayed()
        if (!delivered) assertEquals("kept on the phone until it arrives", 1, com.restalker.mobile.core.ReportBox.waiting(RkApp.store()))
    }

    private fun prod(asin: String, name: String, year: String = "", set: String = "", buyable: Boolean = false, buy: Boolean = false, price: Double? = null) =
        com.restalker.mobile.core.Product(id = "id$asin", asin = asin, name = name, cap = 400.0, kind = "box", watch = true, buy = buy, year = year, set = set,
            buyable = buyable, price = price, lastCheck = if (price != null) System.currentTimeMillis() - 30_000 else 0,
            status = if (buyable) "BUYABLE at \$${price}" else if (price != null) "out of stock" else "not checked yet")

    /** 1.4 (owner: "The desktop version had several collapsible groups"): years, then sets, each folds and stays folded; In stock now on top;
     *  the filters. */
    @Test fun t10_home_groups_fold_and_filters() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }; s.writeFile("folded.json", "[]")
        s.add(prod("B0TEST0101", "MTG Star Trek Collector Booster Box", "2025", "Star Trek", price = 455.0))
        s.add(prod("B0TEST0102", "MTG Star Trek Bundle", "2025", "Star Trek", price = 99.0))
        s.add(prod("B0TEST0103", "The Hobbit Collector Booster Box", "2026", "The Hobbit", buyable = true, buy = true, price = 350.0))
        s.add(prod("B0TEST0104", "Magic: The Gathering Nauctis: The Sunken Realm Collector Booster Display"))
        compose.waitForIdle(); Thread.sleep(500)
        shot("t10_groups")
        toList(hasTestTag("grp-hot")); compose.onNodeWithTag("grp-hot").assertIsDisplayed()
        toList(hasTestTag("top-B0TEST0103")); compose.onNodeWithTag("top-B0TEST0103").assertIsDisplayed()
        // 1.0 (owner: '"Instock now" should be a collapsible field like the others'): it folds, is remembered, and opens again
        compose.onNodeWithTag("grp-hot").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("top-B0TEST0103").assertDoesNotExist()
        compose.onNodeWithTag("grp-hot").assertIsDisplayed()                                        // (the bar and its count stay)
        assertEquals(true, s.readFile("folded.json")!!.contains("\"hot\""))
        Thread.sleep(300); shot("t10_hot_folded")
        toList(hasTestTag("product-B0TEST0103"))                                                    // (still in its year, with the green chip on the year's bar)
        toList(hasTestTag("grp-hot"))
        compose.onNodeWithTag("grp-hot").performClick(); compose.waitForIdle()
        assertEquals(false, s.readFile("folded.json")!!.contains("\"hot\""))
        toList(hasTestTag("top-B0TEST0103")); compose.onNodeWithTag("top-B0TEST0103").assertIsDisplayed()
        toList(hasTestTag("product-B0TEST0101"))
        toList(hasTestTag("grp-2025"))
        shot("t10_groups_amber")                                                                    // 2.11: amber fold buttons in view
        compose.onNodeWithTag("grp-2025").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("product-B0TEST0101").assertDoesNotExist()                          // folded
        assertEquals(true, s.readFile("folded.json")!!.contains("y:2025"))                         // remembered
        toList(hasTestTag("grp-Your products"))
        toList(hasTestTag("set-Nauctis: The Sunken Realm"))
        compose.onNodeWithTag("set-Nauctis: The Sunken Realm").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("product-B0TEST0104").assertDoesNotExist()
        compose.onNodeWithTag("set-Nauctis: The Sunken Realm").performClick(); compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0104"))
        toList(hasTestTag("grp-2025"))
        compose.onNodeWithTag("grp-2025").performClick(); compose.waitForIdle()                    // open again
        toList(hasTestTag("product-B0TEST0102"))
        toList(hasTestTag("filter1"))
        compose.onNodeWithTag("filter1").performClick(); compose.waitForIdle()                     // In stock
        shot("t10_in_stock")
        compose.onNodeWithTag("product-B0TEST0101").assertDoesNotExist()
        toList(hasTestTag("product-B0TEST0103"))
        toList(hasTestTag("filter2"))
        compose.onNodeWithTag("filter2").performClick(); compose.waitForIdle()                     // Set to buy
        compose.onNodeWithTag("product-B0TEST0104").assertDoesNotExist()
        toList(hasTestTag("filter0"))
        compose.onNodeWithTag("filter0").performClick(); compose.waitForIdle()
        // 1.5: In stock = for sale at ANY price (also over the cap); Watched = watched, set to buy or not
        s.add(prod("B0TEST0105", "MTG Star Trek Collector Booster Box (over)", "2025", "Star Trek", price = 499.0).copy(overCap = true, cap = 460.0, status = "for sale over your cap"))
        s.update("idB0TEST0102") { it.copy(watch = false) }
        compose.waitForIdle()
        toList(hasTestTag("filter1"))
        compose.onNodeWithTag("filter1").performClick(); compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0105"))         // over the cap: in stock
        toList(hasTestTag("filter3"))
        compose.onNodeWithTag("filter3").performClick(); compose.waitForIdle()                     // Watched
        compose.onNodeWithTag("product-B0TEST0102").assertDoesNotExist()
        toList(hasTestTag("product-B0TEST0104"))
        toList(hasTestTag("filter0"))
        compose.onNodeWithTag("filter0").performClick(); compose.waitForIdle()
    }

    /** 1.5: Buy 1 / 2 / 3 on the product screen; the desktop's view (other stores, MSRP, TCG) shown; a picture shown. */
    @Test fun t13_productScreen_quantity_desktopView_picture() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        val f = File(ctx.cacheDir, "pic.png"); val bm = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888); bm.eraseColor(android.graphics.Color.rgb(200, 30, 30))
        f.outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // 1.7: the app downloads the picture itself (here: given by the test instead of Amazon's picture server)
        PicCache.clear(); val png = f.readBytes(); PicCache.fetch = { u -> if (u.contains("/images/I/T13pic")) png else throw java.io.IOException("unexpected $u") }
        s.add(prod("B0TEST0301", "The Hobbit Collector Booster Box", "2026", "The Hobbit", price = 520.0).copy(image = "https://m.media-amazon.com/images/I/T13pic.jpg",
            dSt = "over", dPr = 529.99, dAt = System.currentTimeMillis(), msrp = 455.88, tcg = 610.25,
            others = listOf(mapOf("s" to "Best Buy", "st" to "in", "pr" to 449.99, "at" to System.currentTimeMillis(), "u" to "https://www.bestbuy.com/product/x/JJ1"),
                mapOf("s" to "Target", "st" to "out", "pr" to null, "at" to 0L, "u" to "https://www.target.com/p/x/-/A-1"))))
        compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0301"))
        compose.onAllNodesWithText("In stock, over cap · \$529.99", substring = true).onFirst().assertIsDisplayed()   // the desktop's newer look (also on top: in stock)
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("pic-B0TEST0301", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }   // the picture is shown
        compose.onNodeWithTag("product-B0TEST0301").performClick(); compose.waitForIdle(); Thread.sleep(800)
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("bigpic-img-B0TEST0301", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("t13_product_desktop_view")
        compose.onNodeWithTag("bigpic-img-B0TEST0301", useUnmergedTree = true).assertIsDisplayed()      // 2.0: the large picture, the title under it
        compose.onNodeWithTag("ptitle-B0TEST0301").assertIsDisplayed()
        // 2.0: the price bar - $529.99 (the desktop's) is over the $400 cap: red; every tick there
        compose.onNodeWithTag("pricebar-B0TEST0301").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pricebar-red", useUnmergedTree = true).assertExists()
        for (k in listOf("zero", "msrp", "tcg", "cap", "now")) compose.onNodeWithTag("tick-$k", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ref-B0TEST0301").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("others-B0TEST0301").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Best Buy").assertIsDisplayed()
        // 2.11: every store with a page -> Open (in stock or not)
        compose.onNodeWithTag("open-Best Buy").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("open-Target").performScrollTo().assertIsDisplayed()
        // 2.11: the lowest price anywhere is the headline - Best Buy $449.99* (Amazon $529.99), with the note to buy it there yourself
        compose.onNodeWithTag("lowest-note-B0TEST0301").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("capfield-B0TEST0301").performScrollTo(); compose.waitForIdle(); shot("t13_lowest_and_cap")
        compose.onNodeWithText("\$449.99*", substring = true).assertExists()
        compose.onNodeWithTag("latest-B0TEST0301").performScrollTo().assertIsDisplayed()        // 2.11: Latest, a fixed-size box
        shot("t13_other_stores_bottom")
        compose.onNodeWithTag("qty-B0TEST0301-2").performScrollTo().performClick()
        compose.waitUntil(3_000) { p("B0TEST0301").qty == 2 && p("B0TEST0301").qtySince > 0 }
        compose.onNodeWithTag("qty-B0TEST0301-1").performClick()
        compose.waitUntil(3_000) { p("B0TEST0301").qty == 1 }
        PicCache.fetch = PicCache::realFetch
    }

    /** 1.7: a picture that does not load - the initials stay (no blank box, no crash); the reason is in the diagnostics and the self-check
     *  finds it (it sends a report by itself). A grey placeholder pixel is never shown as the picture. The desktop's picture is used when
     *  this phone has none. */
    @Test fun t14_picture_failure_selfcheck_desktop_picture() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.setSettings { it.copy(autoReport = false) }
        PicCache.clear(); PicCache.retryMs = 0
        try {
            PicCache.fetch = { throw java.io.IOException("the picture server answered 403") }
            s.add(prod("B0TEST0401", "Star Trek Collector Booster Box", "2026", "Star Trek", price = 399.99).copy(image = "https://m.media-amazon.com/images/I/T14bad.jpg"))
            compose.waitForIdle()
            toList(hasTestTag("product-B0TEST0401"))
            compose.waitUntil(5_000) { PicCache.failures("https://m.media-amazon.com/images/I/T14bad.jpg") >= 1 }
            compose.onNodeWithText("ST", useUnmergedTree = true).assertIsDisplayed()                 // the initials
            PicCache.get("https://m.media-amazon.com/images/I/T14bad.jpg")              // (a second failure)
            val hp = com.restalker.mobile.core.Health.check(HealthRunner.input(ctx))
            assertTrue("self-check finds it: $hp", hp.any { it.first == "pics-load" && it.second.contains("403") })
            val d = Diag.text(ctx)
            assertTrue("diagnostics tell why", d.contains("T14bad") && d.contains("failed: the picture server answered 403") && d.contains("pics-load"))
            // a 1x1 grey pixel served as the picture is refused (it was the blank box of 1.5/1.6)
            val px = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            PicCache.fetch = { px }
            assertEquals(null, PicCache.get("https://m.media-amazon.com/images/I/T14px.jpg"))
            assertTrue(PicCache.status["https://m.media-amazon.com/images/I/T14px.jpg"]!!.contains("placeholder"))
            // a web page instead of a picture
            PicCache.fetch = { "<html>Robot check</html>".toByteArray() }
            assertEquals(null, PicCache.get("https://m.media-amazon.com/images/I/T14html.jpg"))
            assertTrue(PicCache.status["https://m.media-amazon.com/images/I/T14html.jpg"]!!.contains("web page"))
            // the desktop's picture when this phone has none
            val good = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
                .compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            PicCache.fetch = { u -> if (u.contains("bbystatic")) good else throw java.io.IOException("no") }
            s.add(prod("B0TEST0402", "Star Trek Beam Me Up Bundle", "2026", "Star Trek", price = 99.99).copy(dImg = "https://pisces.bbystatic.com/image2/BestBuy_US/images/products/6686/6686924_sd.jpg"))
            compose.waitForIdle()
            toList(hasTestTag("product-B0TEST0402"))
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("pic-B0TEST0402", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            shot("t14_pictures")
            // 1.9: one picture kept for two different products is no product picture: dropped for both, never taken again
            val shared = "https://m.media-amazon.com/images/I/31uI7WnC0LL.jpg"
            s.add(prod("B0TEST0403", "Nauctis Collector Booster Box", "2026", "Nauctis").copy(image = shared))
            s.add(prod("B0TEST0404", "Nauctis Secret Lair Bundle", "2026", "Nauctis").copy(image = shared))
            HealthRunner.repairPictures()
            assertEquals("", p("B0TEST0403").image); assertEquals("", p("B0TEST0404").image)
            assertTrue((s.readFile(com.restalker.mobile.core.Engine.BAD_PICS) ?: "").contains("31uI7WnC0LL"))
        } finally { PicCache.retryMs = 10 * 60_000L; PicCache.fetch = PicCache::realFetch }
    }

    /** 2.0: under the cap the price bar is green; Settings has the practice with any Amazon item and the share code (download page). */
    @Test fun t15_greenBar_practiceAny_share() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0TEST0501", "Star Trek Collector Booster Box", "2026", "Star Trek", buyable = true, price = 369.99).copy(msrp = 455.88, tcg = 410.0))
        compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0501"))
        compose.onNodeWithTag("product-B0TEST0501").performClick(); compose.waitForIdle(); Thread.sleep(600)
        compose.onNodeWithTag("pricebar-green", useUnmergedTree = true).assertExists()
        shot("t15_green_bar")
        compose.onNodeWithTag("back").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("share")
        compose.onNodeWithTag("share-qr").performScrollTo().assertIsDisplayed()
        // 1.0.1: what to do when the other phone (a newer Samsung) blocks the install stands under the code
        // (1.0.7: that is about installing from outside the store - the Google Play edition does not say it)
        if (BuildConfig.PLAY) compose.onNodeWithTag("share-blocked").assertDoesNotExist() else {
            compose.onNodeWithTag("share-blocked").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("share-blocked").assert(androidx.compose.ui.test.hasText("Auto Blocker", substring = true))
        }
        shot("t15_settings_share")
    }

    /** 2.2: the cap right at the price bar - - / + in $5 steps, dragging the cap mark (only from the mark itself); a product without a
     *  cap asks for one before Buy goes on; Get all products brings the central list in without caps. */
    @Test fun t16_cap_at_the_bar() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0TEST0601", "Reality Fracture Collector Booster Box", "2026", "Reality Fracture", price = 420.0).copy(msrp = 323.88))
        compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0601"))
        compose.onNodeWithTag("product-B0TEST0601").performClick(); compose.waitForIdle(); Thread.sleep(600)
        // (1.0.2: - / + and the bar are held 30 s from the first change - "Save now" saves at once)
        compose.onNodeWithTag("capup-B0TEST0601").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithTag("capsave-B0TEST0601").performScrollTo().performClick()
        compose.waitUntil(3_000) { p("B0TEST0601").cap == 405.0 }
        compose.onNodeWithTag("capdown-B0TEST0601").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("capdown-B0TEST0601").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("capsave-B0TEST0601").performScrollTo().performClick()
        compose.waitUntil(3_000) { p("B0TEST0601").cap == 395.0 }
        compose.onNodeWithTag("cap-B0TEST0601").assertIsDisplayed()
        shot("t16_cap_buttons")
        // 2.3: an exact cap typed in the box next to the buttons (saved with Done), then back to 395 with the box
        compose.onNodeWithTag("capfield-B0TEST0601").performTextReplacement("412.34")
        compose.onNodeWithTag("capfield-B0TEST0601").performImeAction()
        compose.waitUntil(3_000) { Math.abs(p("B0TEST0601").cap - 412.34) < 0.001 }
        compose.onNodeWithTag("capfield-B0TEST0601").performTextReplacement("395")
        compose.onNodeWithTag("capfield-B0TEST0601").performImeAction()
        compose.waitUntil(3_000) { p("B0TEST0601").cap == 395.0 }
        shot("t16_cap_typed")
        // a swipe that does not start on the cap mark changes nothing
        compose.onNodeWithTag("capdrag-B0TEST0601", useUnmergedTree = true).performTouchInput { swipe(Offset(width * 0.02f, height * 0.4f), Offset(width * 0.1f, height * 0.4f), 300) }
        compose.waitForIdle(); Thread.sleep(300)
        assertEquals(395.0, p("B0TEST0601").cap, 0.001)
        assertTrue("nothing held", compose.onAllNodesWithTag("capheld-B0TEST0601", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // dragging the cap mark to the right raises it (on a $5 mark)
        compose.onNodeWithTag("capknob-B0TEST0601", useUnmergedTree = true).performTouchInput { swipe(center, Offset(center.x + 120f, center.y), 500) }
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("capsave-B0TEST0601").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("capsave-B0TEST0601").performScrollTo().performClick()
        compose.waitUntil(3_000) { p("B0TEST0601").cap > 395.0 }
        val c = p("B0TEST0601").cap
        assertTrue("on a \$5 mark: $c", Math.abs(c / 5.0 - Math.round(c / 5.0)) < 1e-9)
        shot("t16_cap_dragged")
        // 2.3: pulling the product page down looks at it now (and nothing breaks)
        compose.onNodeWithTag("prefresh-B0TEST0601").performTouchInput { swipeDown(startY = height * 0.15f, endY = height * 0.7f) }
        compose.waitForIdle(); Thread.sleep(500)
        compose.onNodeWithTag("product-screen").assertExists()
        // (the pull started the watching service for that one look - stopped again, as the other screen tests run without it)
        Thread.sleep(1_500)
        InstrumentationRegistry.getInstrumentation().targetContext.let { it.stopService(android.content.Intent(it, WatchService::class.java)) }
        // no cap -> Buy asks for one first
        s.update("idB0TEST0601") { it.copy(cap = 0.0, buy = false) }; compose.waitForIdle(); Thread.sleep(400)
        compose.onNodeWithTag("buy-B0TEST0601").performScrollTo().performClick()
        compose.onNodeWithTag("e-cap").assertIsDisplayed()
        assertEquals("not set to Buy without a cap", false, p("B0TEST0601").buy)
        compose.onNodeWithTag("e-cap").performTextClearance(); compose.onNodeWithTag("e-cap").performTextInput("350")
        compose.onNodeWithTag("e-save").performClick()
        compose.waitUntil(3_000) { p("B0TEST0601").cap == 350.0 }
    }

    /** 2.2: Get all products (the central list on the release home): added without caps, nothing watched or set to Buy; a product of
     *  your own is kept as it is. */
    @Test fun t17_get_all_products() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0GXC89N66", "The Hobbit Collector Booster Box", "2026", "The Hobbit", price = 520.0))
        compose.waitForIdle()
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("catalog")
        compose.onNodeWithTag("catalog-go").performScrollTo().performClick()
        // (the products come in one by one: wait for the end of it - the message says how many)
        compose.waitUntil(45_000) { compose.onAllNodesWithText("products added", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val added = s.products().filter { it.asin != "B0GXC89N66" }
        shot("t17_all_products")
        assertTrue("products came in (${added.size})", added.size >= 10)
        assertTrue("no caps, not watched, not Buy", added.all { it.cap == 0.0 && !it.watch && !it.buy })
        assertEquals("the own product kept", 400.0, p("B0GXC89N66").cap, 0.001)
        assertTrue("the own product is not doubled", s.products().count { it.asin == "B0GXC89N66" } == 1)
    }

    /** 1.1.15 (owner, 2026-12-05: "remove the brief description under the header, and add a second button ... add newest mtg products"):
     *  the second button brings in the newest sets only (no cap, not watched); pressed again, nothing comes twice. */
    @Test fun t17b_add_newest_products() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        compose.waitForIdle()
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("catalog")
        compose.onNodeWithTag("catalog-go").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Add all MTG products").assertExists()
        compose.onNodeWithText("Add newest MTG products").assertExists()
        // (a device's FIRST reading of the central list only takes note of what is there; what the list "gained" is counted from
        //  then on. Earlier tests of this run have read parts of it - so the list is read once here, and then the button is judged.)
        compose.onNodeWithTag("catalog-new").performScrollTo().performClick(); compose.waitForIdle()
        compose.waitUntil(45_000) { compose.onAllNodesWithText("products added", substring = true).fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodesWithText("Nothing new", substring = true).fetchSemanticsNodes().isNotEmpty() }
        s.products().forEach { s.remove(it.id) }; compose.waitForIdle()
        compose.onNodeWithTag("catalog-new").performScrollTo().performClick(); compose.waitForIdle()
        compose.waitUntil(45_000) { compose.onAllNodesWithText("products added", substring = true).fetchSemanticsNodes().isNotEmpty() && s.products().isNotEmpty() }
        compose.waitForIdle()
        val from = com.restalker.mobile.core.Catalog.newestFrom(System.currentTimeMillis())
        val added = s.products()
        shot("t17b_newest_products")
        assertTrue("the newest came in (${added.size})", added.isNotEmpty())
        assertTrue("only the newest sets ($from and later)", added.all { (Regex("(19|20)\\d{2}").find(it.year)?.value?.toIntOrNull() ?: 0) >= from })
        assertTrue("no caps, not watched, not Buy", added.all { it.cap == 0.0 && !it.watch && !it.buy })
        compose.onNodeWithTag("catalog-new").performScrollTo().performClick()
        compose.waitUntil(45_000) { compose.onAllNodesWithText("Nothing new", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("nothing came twice", added.size, s.products().size)
    }

    /** 1.4: a product's own screen - Buy, Watch, the cap, Remove (asks once), Back. */
    @Test fun t11_productScreen() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0TEST0201", "The Hobbit Collector Booster Box", "2026", "The Hobbit", price = 420.0))
        compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0201"))
        compose.onNodeWithTag("product-B0TEST0201").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("product-screen").assertIsDisplayed()
        compose.waitForIdle(); Thread.sleep(800)
        shot("t11_product")
        compose.onNodeWithTag("buy-B0TEST0201").performScrollTo().performClick()
        compose.waitUntil(3_000) { p("B0TEST0201").buy }
        // 1.0.2: no Change cap / Practice checkout buttons; the cap is typed in its box (saved at once with Done) ...
        assertTrue("no Change cap / Practice buttons", compose.onAllNodesWithTag("edit-B0TEST0201").fetchSemanticsNodes().isEmpty() &&
            compose.onAllNodesWithTag("practice-B0TEST0201").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("capfield-B0TEST0201").performScrollTo().performTextReplacement("399.5")
        compose.onNodeWithTag("capfield-B0TEST0201").performImeAction()
        compose.waitUntil(3_000) { p("B0TEST0201").cap == 399.5 }
        // ... and - / + are held 30 s from the first tap, then saved and noted once (not one line per \$5)
        RkApp.store().log("t11 cap marker")
        // (1.0.4: Done closes the keyboard, and while it slides away the page is laid out again and again - taps sent in that
        // moment were lost on slow virtual phones, which needed a second try; a person taps after it has gone)
        compose.waitForIdle(); Thread.sleep(1_200); compose.waitForIdle()
        compose.onNodeWithTag("capup-B0TEST0201").performScrollTo()
        repeat(3) { compose.onNodeWithTag("capup-B0TEST0201").performClick(); compose.waitForIdle() }
        // (1.0.4: the "held" line is drawn a moment after the third tap - within 2 seconds; it needed a second try on slow virtual phones)
        compose.waitUntil(2_000) { compose.onAllNodesWithTag("capheld-B0TEST0201", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("not saved yet", 399.5, p("B0TEST0201").cap, 0.001)
        Thread.sleep(300); shot("t11_cap_held")
        compose.onNodeWithTag("capsave-B0TEST0201").performScrollTo().performClick(); compose.waitForIdle()
        compose.waitUntil(3_000) { p("B0TEST0201").cap == 410.0 }                    // (399.50 -> 400 -> 405 -> 410)
        val capLines = RkApp.store().log().let { l -> l.drop(l.indexOfLast { it.endsWith("t11 cap marker") } + 1) }.filter { it.contains("The Hobbit Collector Booster Box: cap") }      // (this try's lines only)
        assertTrue("one line for the change: ${capLines.takeLast(3)}", capLines.last().contains("\$399.50 → \$410.00") &&
            capLines.none { it.endsWith("\$400.00.") || it.endsWith("\$405.00.") })      // (no line for the steps in between)
        compose.onNodeWithTag("remove-B0TEST0201").performScrollTo().performClick()
        assertEquals("asks once before removing", true, RkApp.store().products().any { it.asin == "B0TEST0201" })
        compose.onNodeWithTag("remove-B0TEST0201").performClick()
        compose.waitUntil(3_000) { RkApp.store().products().none { it.asin == "B0TEST0201" } }
        compose.onNodeWithTag("list").assertIsDisplayed()                                          // back on the home screen
    }

    /** 1.4: linking by typing the code (the camera's fallback): a wrong code is explained; a right one links; Unlink asks first. */
    @Test fun t12_settings_linkByCode() {
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("desk")
        compose.onNodeWithTag("pastecode").performScrollTo().performClick()
        compose.onNodeWithTag("link-code").performTextInput("hello")
        compose.onNodeWithTag("link-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("link-msg").fetchSemanticsNodes().isNotEmpty() && !DeskLink.get().linked() }
        compose.onNodeWithText("That is not a Restalker link code", substring = true).assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithTag("pastecode").performScrollTo().performClick()
        compose.onNodeWithTag("link-code").performTextInput(com.restalker.mobile.core.LinkCrypto.make())
        compose.onNodeWithTag("link-save").performClick()
        compose.waitUntil(10_000) { DeskLink.get().linked() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Your products are shared within a minute", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("OK").performClick(); compose.waitForIdle()
        // (scroll the Settings list itself - with big text the nearest scroll could be the tab swiper)
        compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-desk"))
        compose.onNodeWithTag("link-title", useUnmergedTree = true).assertIsDisplayed()
        // 2.12: the watching icon is off by default (it is switched on and off again here)
        sec("notes")
        val icon0 = RkApp.store().settings().runIcon
        compose.onNodeWithTag("runicon").performScrollTo().performClick()
        compose.waitUntil(3_000) { RkApp.store().settings().runIcon != icon0 }
        compose.onNodeWithTag("runicon").performClick()
        compose.waitUntil(3_000) { RkApp.store().settings().runIcon == icon0 }
        Thread.sleep(500); shot("t12_linked")
        sec("desk")                                                       // (2.15: one part open at a time - notes closed it)
        // 1.1.17 (the owner, 2026-12-09): the line says how many devices; Unlink stands beside THIS device's name
        compose.onNodeWithTag("link-state", useUnmergedTree = true).assertTextEquals("1 device: 0 desktop, 1 mobile")
        compose.onNodeWithTag("unlink").performScrollTo().performClick()
        compose.onNodeWithTag("unlink-yes").performClick()
        compose.waitUntil(30_000) { !DeskLink.get().linked() }
        // 1.1.17: a phone starts a link by itself (no PC); its code is a QR picture that folds away separately
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("startown").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("startown").performScrollTo().performClick()
        compose.waitUntil(15_000) { DeskLink.get().linked() && compose.onAllNodesWithTag("link-qr").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("the link's code is a real one", com.restalker.mobile.core.LinkCrypto.parse(DeskLink.get().myCode()) != null)
        compose.onNodeWithTag("link-qr").performScrollTo()
        Thread.sleep(500); shot("t12_link_qr")
        compose.onNodeWithTag("showqr").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("link-qr").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("dev-me").assertExists()                    // (the list stays open while the code is folded)
        DeskLink.get().unlink()
    }

    /** 2.3: swiping left / right moves between Watch, Bought, Activity and Settings; pulling down refreshes; Settings, Linked devices:
     *  this device's own buying choice, "Buy if the PC stops" and its name. */
    @Test fun t18_swipe_pull_linked_devices() {
        compose.onNodeWithTag("list").assertExists()
        compose.onNodeWithTag("pager").performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("bought").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("pager").performTouchInput { swipeLeft() }; compose.waitForIdle()
        compose.onNodeWithTag("pager").performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("pager").performTouchInput { swipeRight() }; compose.waitForIdle()
        compose.onNodeWithTag("pager").performTouchInput { swipeRight() }; compose.waitForIdle()
        compose.onNodeWithTag("pager").performTouchInput { swipeRight() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("list").fetchSemanticsNodes().isNotEmpty() }
        // pull down on the home screen: refreshes, no crash
        compose.onNodeWithTag("refresh-0").performTouchInput { swipeDown(startY = height * 0.2f, endY = height * 0.7f) }
        // 2.12 (owner: the arrow froze and stayed until another tab): the refresh is seen running, then ends by itself
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("busy-refresh-0", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("busy-refresh-0", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle(); Thread.sleep(700)
        shot("t18_after_refresh")
        compose.onNodeWithTag("title").assertIsDisplayed()
        // linked: this device's own row in Linked devices
        assertEquals(null, DeskLink.get().connect(com.restalker.mobile.core.LinkCrypto.make()))
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("devices")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("dev-me").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("bm-both").performScrollTo().performClick()
        compose.waitUntil(3_000) { RkApp.store().settings().buyMode == "both" }
        compose.onNodeWithTag("bm-pc").performScrollTo().performClick()
        compose.waitUntil(3_000) { RkApp.store().settings().buyMode == "pc" }
        compose.onNodeWithTag("fo-me").performScrollTo().performClick()
        compose.waitUntil(3_000) { !RkApp.store().settings().failover }
        // (1.1.17, the owner: no lines of explanation under a device - version and status stay)
        compose.onAllNodesWithText("Watches only, does not buy", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Each phone or tablet has its own buying choice", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("dev-heard-me", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("fo-me").performClick()
        compose.waitUntil(3_000) { RkApp.store().settings().failover }
        compose.onNodeWithTag("dev-rename").performScrollTo().performClick()
        compose.onNodeWithTag("dev-name").performTextReplacement("Test tablet")
        compose.onNodeWithTag("dev-name-ok").performClick()
        compose.waitUntil(3_000) { RkApp.store().settings().deviceName == "Test tablet" }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Test tablet (this device)").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("devices").performScrollTo()
        Thread.sleep(500); shot("t18_linked_devices")
        DeskLink.get().unlink()
        RkApp.store().setSettings { it.copy(deviceName = "", buyMode = "pc", failover = true) }
    }

    /** 2.4: Bought lists this device's purchases (with price, store, device, browser); the product's page has its own Bought section above
     *  Latest; the TCG price is a link. */
    @Test fun t19_bought_and_tcg_link() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        android.util.Log.i("RkTest", "t19 step 1")
        s.add(prod("B0TEST0701", "The Hobbit Collector Booster Box", "2026", "The Hobbit", price = 520.0).copy(msrp = 455.88, tcg = 542.98))
        android.util.Log.i("RkTest", "t19 step 2")
        s.addPurchase(com.restalker.mobile.core.Purchase(System.currentTimeMillis() - 60_000, "B0TEST0701", "The Hobbit Collector Booster Box", 455.88, null, true))
        // 2.8: TCGplayer's history from the central file (no PC linked) - the chart, and the bar's right end = the highest price seen
        val today = System.currentTimeMillis() / 86_400_000L
        s.writeFile(com.restalker.mobile.core.TcgHist.FILE, com.restalker.mobile.core.MiniJson.write(mapOf("v" to 2, "h" to mapOf("B0TEST0701" to
            ((0 until 30).map { listOf(today - 87 + it * 3, 520.0 + (it % 5) * 9.5, 20 + it * 3) } + listOf(listOf(today - 40, 612.0, 90)))),
            "y" to mapOf("B0TEST0701" to (0 until 52).map { listOf(today - 364 + it * 7, 700.0 - it * 3, 50) }))))
        android.util.Log.i("RkTest", "t19 step 3")
        compose.waitForIdle()
        android.util.Log.i("RkTest", "t19 step 4")
        compose.onNodeWithTag("tab1").performClick(); compose.waitForIdle()
        android.util.Log.i("RkTest", "t19 step 5")
        try {
            android.util.Log.i("RkTest", "t19 step 6")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("buy-row").fetchSemanticsNodes().isNotEmpty() }
            android.util.Log.i("RkTest", "t19 step 7")
            compose.onAllNodesWithText("Amazon  ·  ", substring = true).onFirst().assertExists()      // (one per purchase - a second try adds one)
            android.util.Log.i("RkTest", "t19 step 8")
            compose.onNodeWithTag("bought-total").assertExists()
            // 1.1.13: each purchase leads straight to its order (or that store's list of your orders)
            assertTrue("every purchase has its order link", compose.onAllNodesWithTag("order-link", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            assertTrue("... worded for its store", (compose.onAllNodesWithText("Your Amazon orders", substring = true, useUnmergedTree = true).fetchSemanticsNodes() + compose.onAllNodesWithText("Open this order at Amazon", substring = true, useUnmergedTree = true).fetchSemanticsNodes()).isNotEmpty())
            shot("t19_bought")
            // 1.0 (owner: '"Bought" should be sortable by all, product, store, etc.'): All = a navy bar per month; Product / Store / Device
            compose.onNodeWithTag("bgrp-0").assertIsDisplayed()
            compose.onNodeWithTag("bgrp-0").assert(androidx.compose.ui.test.hasText(java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.US).format(java.util.Date())))
            compose.onNodeWithTag("bsort2").performClick(); compose.waitForIdle()                 // Store
            compose.onNodeWithTag("bgrp-0").assert(androidx.compose.ui.test.hasText("Amazon"))
            Thread.sleep(300); shot("t19_bought_by_store")
            compose.onNodeWithTag("bsort3").performClick(); compose.waitForIdle()                 // Device
            compose.onNodeWithTag("bgrp-0").assert(androidx.compose.ui.test.hasText("(this device)", substring = true))
            Thread.sleep(300); shot("t19_bought_by_device")
            compose.onNodeWithTag("bsort1").performClick(); compose.waitForIdle()                 // Product
            // (earlier tests' purchases of other products come first, A to Z: scroll to this one's bar - in this view only the bar has the name)
            val name = androidx.compose.ui.test.hasText("The Hobbit Collector Booster Box")
            val hobbit = name and androidx.compose.ui.test.hasAnyAncestor(hasTestTag("bought"))
            compose.onNodeWithTag("bought").performScrollToNode(name)
            Thread.sleep(300); shot("t19_bought_by_product")
            // a group folds with a tap on its bar (remembered) and opens again
            compose.onNode(hobbit).performClick(); compose.waitForIdle()
            assertEquals(true, s.readFile("folded.json")!!.contains("\"b:p:the hobbit collector booster box\""))
            Thread.sleep(300); shot("t19_bought_folded")
            compose.onNode(hobbit).performClick(); compose.waitForIdle()
            assertEquals(false, s.readFile("folded.json")!!.contains("\"b:p:"))
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("buy-row").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("bought").performScrollToNode(hasTestTag("bsort0"))
            compose.onNodeWithTag("bsort0").performClick(); compose.waitForIdle()                 // All again
        android.util.Log.i("RkTest", "t19 step 9")
        } finally { compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle() }           // (back on Watch even when it failed)
        android.util.Log.i("RkTest", "t19 step 10")
        toList(hasTestTag("product-B0TEST0701"))
        android.util.Log.i("RkTest", "t19 step 11")
        compose.onNodeWithTag("boughtn-product-B0TEST0701", useUnmergedTree = true).assertExists()            // 2.9: "Bought 1x" by the picture
        // (the count includes earlier tests' purchases of the same product, matched by name - so: a count is shown, not which one)
        compose.onNodeWithTag("boughtn-product-B0TEST0701", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Bought ", substring = true))
        compose.onNodeWithTag("product-B0TEST0701").performClick(); compose.waitForIdle(); Thread.sleep(500)
        compose.onNodeWithTag("pboughtn-B0TEST0701", useUnmergedTree = true).assertExists()
        android.util.Log.i("RkTest", "t19 step 12")
        compose.onNodeWithTag("tcglink-B0TEST0701").performScrollTo().assertIsDisplayed()
        android.util.Log.i("RkTest", "t19 step 13")
        compose.onNodeWithText("TCG market \$542.98", substring = true).assertExists()
        android.util.Log.i("RkTest", "t19 step 14")
        compose.onNodeWithTag("best-B0TEST0701").assertExists()                                      // 2.5: Best price line
        android.util.Log.i("RkTest", "t19 step 15")
        compose.onNodeWithTag("pricebar-gradient", useUnmergedTree = true).assertExists()             // 2.5: the gradient bar
        android.util.Log.i("RkTest", "t19 step 16")
        // 1.1.15 (owner: "we don't need the explanation at all ... The upper limit of the bar should be listed")
        compose.onNodeWithTag("tick-top", useUnmergedTree = true).assertExists()
        assertTrue("no line of words under the bar", compose.onAllNodesWithText("a bit under the lowest", substring = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("tcgchart-B0TEST0701").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("TCGplayer, last 3 months", substring = true).assertExists()
        compose.onNodeWithTag("tcgchange-B0TEST0701", useUnmergedTree = true).assertExists()
        shot("t19_tcg_chart")
        compose.onNodeWithTag("tcgrange-1Y").performScrollTo().performClick(); compose.waitForIdle()             // 1 year
        compose.onNodeWithText("TCGplayer, last year", substring = true).assertExists()
        shot("t19_tcg_chart_year")
        compose.onNodeWithTag("pbought-B0TEST0701").performScrollTo().assertIsDisplayed()
        shot("t19_product_bought")
        android.util.Log.i("RkTest", "t19 step 17")
        compose.onNodeWithTag("back").performClick()
    }

    /** 2.9: Settings - ntfy alerts: set up once, the code shown (the same on linked devices), switch kept. */
    @Test fun t21_ntfy_alerts_setup() {
        RkApp.store().setSettings { it.copy(alertTopic = "", alertsOn = false) }
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("tab3").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        try {
            sec("ntfy")
            compose.onNodeWithTag("alerts-setup").performScrollTo().performClick(); compose.waitForIdle(); Thread.sleep(600)
            val st = RkApp.store().settings()
            assertTrue("a channel was made and switched on", com.restalker.mobile.core.NtfyAlerts.ok(st.alertTopic) && st.alertsOn)
            compose.onNodeWithTag("alerts-code").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(st.alertTopic).assertExists()
            compose.onNodeWithTag("alerts-qr").assertExists()
            shot("t21_alerts")
            compose.onNodeWithTag("alerts-on").performScrollTo().performClick(); compose.waitForIdle()
            compose.waitUntil(3_000) { !RkApp.store().settings().alertsOn }
        } finally { RkApp.store().setSettings { it.copy(alertsOn = false) }; compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle() }
    }

    /** 2.6: the contributors line under the title; Settings: the crowd switch and About at the bottom. */
    @Test fun t20_crowd_contributors_about() {
        android.util.Log.i("RkTest", "t19 step 18")
        compose.onNodeWithTag("contributors", useUnmergedTree = true).assertExists()
        android.util.Log.i("RkTest", "t19 step 19")
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        android.util.Log.i("RkTest", "t19 step 20")
        sec("about")
        compose.onNodeWithTag("about-text").performScrollTo().assertIsDisplayed()
        android.util.Log.i("RkTest", "t19 step 21")
        compose.onNodeWithText("Restocks of sought-after Magic products", substring = true).assertExists()
        shot("t20_about")
        android.util.Log.i("RkTest", "t19 step 22")
        sec("crowd")
        compose.onNodeWithTag("crowd-on").performScrollTo().performClick()
        android.util.Log.i("RkTest", "t19 step 23")
        compose.waitUntil(3_000) { !RkApp.store().settings().crowd }
        android.util.Log.i("RkTest", "t19 step 24")
        compose.onNodeWithTag("crowd-on").performClick()
        android.util.Log.i("RkTest", "t19 step 25")
        compose.waitUntil(3_000) { RkApp.store().settings().crowd }
        android.util.Log.i("RkTest", "t19 step 26")
        compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
    }

    /** 2.12: Settings is folded (one line per part); Notifications: the quick choices and the switches, kept; the summary line follows. */
    @Test fun t22_settings_folded_notification_choices() {
        RkApp.store().setSettings { it.copy(nRestock = true, nDrop = false, nBuy = true, nNeed = true) }
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("tab3").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        assertTrue("folded: no switch shown before a part is opened", compose.onAllNodesWithTag("buying").fetchSemanticsNodes().isEmpty() &&
            compose.onAllNodesWithTag("n-drop").fetchSemanticsNodes().isEmpty())
        Thread.sleep(500); shot("t22_settings_folded")
        try {
            sec("notes")
            compose.onNodeWithTag("np-restocks").performScrollTo().performClick()
            compose.waitUntil(3_000) { RkApp.store().settings().let { it.nRestock && !it.nBuy && it.nNeed && !it.nDrop } }
            compose.onNodeWithText("Restocks only (and when it needs you)").assertExists()
            compose.onNodeWithTag("np-all").performScrollTo().performClick()
            compose.waitUntil(3_000) { RkApp.store().settings().let { it.nRestock && it.nBuy && it.nNeed && it.nDrop } }
            compose.onNodeWithTag("n-drop").performScrollTo().performClick()
            compose.waitUntil(3_000) { !RkApp.store().settings().nDrop }
            compose.onNodeWithTag("np-usual").assertExists()                 // (all but price drops: the Recommended choice)
            assertTrue("no row for the running notice (1.1.19)", compose.onAllNodesWithTag("notice-off").fetchSemanticsNodes().isEmpty())
            compose.onNodeWithTag("n-restock").performScrollTo(); Thread.sleep(500); shot("t22_notifications")
            secClose("notes")                                              // closes again
            compose.waitUntil(3_000) { compose.onAllNodesWithTag("n-drop").fetchSemanticsNodes().isEmpty() }
        } finally { RkApp.store().setSettings { it.copy(nRestock = true, nDrop = false, nBuy = true, nNeed = true) }; compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle() }
    }

    /** 2.15: Settings - navy parts, one open at a time; red marks on what needs you (go away when tapped); Activity in days, only
     *  restocks / checkouts / problems; Check now shows a turning circle. */
    @Test fun t23_navy_settings_marks_activity_days_spinner() {
        val s = RkApp.store()
        s.setSettings { it.copy(attnSeen = emptyMap(), attnDaily = true) }
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0TEST0701", "The Hobbit Collector Booster Box", "2026", "The Hobbit", price = 520.0).copy(status = "NOT BOUGHT - Amazon checkout: sold out"))
        s.log("Watching switched ON.")
        s.log("The Hobbit Collector Booster Box: cap \$485.00.")
        s.log("The Hobbit Collector Booster Box: in stock at \$350.00 - buying it now.")
        s.log("The Hobbit Collector Booster Box: CHECKOUT started (\$350.00, cap \$400.00)")
        compose.waitForIdle()
        // the product that needs you: a red mark on the card and on the Watch tab; opening it takes the card's mark away
        toList(hasTestTag("product-B0TEST0701"))
        compose.onNodeWithTag("attn-B0TEST0701", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("tabattn0", useUnmergedTree = true).assertExists()
        shot("t23_watch_marks")
        compose.onNodeWithTag("product-B0TEST0701").performClick(); compose.waitForIdle()
        // Check now: a turning circle until the look is done
        compose.onNodeWithTag("check-B0TEST0701").performScrollTo().performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("busy-check-B0TEST0701", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("t23_check_spinner")
        compose.onNodeWithTag("back").performScrollTo().performClick(); compose.waitForIdle()
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("attn-B0TEST0701", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        // Settings: navy parts; not signed in to Amazon on the test phone -> the red mark; opening the part takes it away
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("attn-amazon", useUnmergedTree = true).assertExists()
        Thread.sleep(400); shot("t23_settings_navy_marks")
        sec("amazon")
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("attn-amazon", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("buying").assertExists()
        sec("notes")                                                      // one part open at a time
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("buying").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("attn-daily").performScrollTo()
        sec("discord")
        compose.onNodeWithTag("discord-join").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("discord-sharing", useUnmergedTree = true).assertExists()
        Thread.sleep(400); shot("t23_discord")
        // Activity: a navy bar per day; restocks and checkouts shown, settings changes not
        compose.onNodeWithTag("tab2").performClick(); compose.waitForIdle()
        // 1.0.2: one entry for the restock - what was seen, what was done (and how it ended, once it has)
        // (the big-text pass runs after the normal one on the same day: its entry is there too - so: the joined entry, no separate lines)
        // (1.1.14: that joined entry keeps the time of its first restock, so entries of other tests can stand above it - the list is moved to it)
        try { compose.onNodeWithTag("log").performScrollToNode(androidx.compose.ui.test.hasText("In stock \$350.00 → checkout", substring = true)); compose.waitForIdle() } catch (e: AssertionError) { }
        assertTrue("one entry: restock + checkout - Activity has: " + com.restalker.mobile.core.ActivityLog.events(s.log().filter { com.restalker.mobile.core.ActivityLog.important(it) }).take(4).joinToString(" || ") { it.time + " " + it.text },
            compose.onAllNodesWithText("In stock \$350.00 → checkout", substring = true).fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodesWithText("CHECKOUT started", substring = true).fetchSemanticsNodes().isEmpty() &&
            compose.onAllNodesWithText("buying it now", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue("settings changes are not in Activity", compose.onAllNodesWithText("Watching switched ON", substring = true).fetchSemanticsNodes().isEmpty() &&
            compose.onAllNodesWithText("cap \$485.00.", substring = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Today").assertExists()
        Thread.sleep(400); shot("t23_activity_days")
        // 1.0 (owner: "Activities ... should also be collapsible"): a day folds with a tap on its bar (remembered) and opens again
        compose.onNodeWithText("Today").performClick(); compose.waitForIdle()
        assertTrue("today is folded", compose.onAllNodesWithText("→ checkout", substring = true).fetchSemanticsNodes().isEmpty())
        assertEquals(true, s.readFile("folded.json")!!.contains("\"day:"))
        compose.onNodeWithText("Today").assertExists()                                             // (the bar stays)
        Thread.sleep(300); shot("t23_activity_folded")
        compose.onNodeWithText("Today").performClick(); compose.waitForIdle()
        assertTrue("today is open again", compose.onAllNodesWithText("→ checkout", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(false, s.readFile("folded.json")!!.contains("\"day:"))
        compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
    }

    /** 2.15 (owner: "the CAP should not be required to watch, but is required for buying"). */
    @Test fun t24_watch_without_a_cap_buy_asks_for_one() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0TEST0801", "Lorwyn Eclipsed Collector Booster Box", "2026", "Lorwyn Eclipsed").copy(cap = 0.0, watch = false))
        compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0801"))
        compose.onNodeWithTag("product-B0TEST0801").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("watch-B0TEST0801").performScrollTo().performClick(); compose.waitForIdle()
        compose.waitUntil(3_000) { s.products().first { it.asin == "B0TEST0801" }.watch }
        assertEquals("no cap asked to watch", 0.0, s.products().first { it.asin == "B0TEST0801" }.cap, 0.001)
        Thread.sleep(300); shot("t24_watch_no_cap")
        compose.onNodeWithTag("back").performScrollTo().performClick(); compose.waitForIdle()
        // the add form: no cap and Buy off -> added, watched only; Buy on without a cap -> asks for the cap
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("title"))
        compose.onNodeWithTag("add").performClick()
        // (Buy switched on first, the keyboard put away after typing: with big text on a small screen it covers the switch and Add)
        switchOn("f-buy")
        compose.onNodeWithTag("f-link").performTextInput("B0TEST0802")
        hideKeyboard(); compose.waitForIdle()
        compose.onNodeWithTag("f-buy").assertIsOn()
        for (k in 0 until 3) {           // (as in t5: the keyboard can take the first tap - tap again, as a person would)
            compose.waitForIdle(); compose.onNodeWithTag("f-save").performClick()
            try { compose.waitUntil(5_000) { compose.onAllNodesWithText("To buy it, enter the price cap", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }; break }
            catch (e: Throwable) { if (k == 2) throw e }
        }
        assertTrue("not added without a cap while Buy is on", s.products().none { it.asin == "B0TEST0802" })
        hideKeyboard(); compose.waitForIdle()
        compose.onNodeWithTag("f-buy").performScrollTo().performClick(); compose.waitForIdle()      // Buy off: just watch
        compose.onNodeWithTag("f-buy").assertIsOff()
        for (k in 0 until 3) {
            if (s.products().any { it.asin == "B0TEST0802" }) break
            compose.waitForIdle(); compose.onNodeWithTag("f-save").performClick()
            try { compose.waitUntil(5_000) { s.products().any { it.asin == "B0TEST0802" } }; break } catch (e: Throwable) { if (k == 2) throw e }
        }
        val q = s.products().first { it.asin == "B0TEST0802" }
        assertTrue("watched, no cap, not set to buy", q.watch && q.cap == 0.0 && !q.buy)
        compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0802"))
        Thread.sleep(300); shot("t24_added_no_cap")
    }

    /** 1.0.2 (owner: "For beta versions, let's use a "b" at the end of the version number"): a copy newer than the one everyone has
     *  shows "v1.0.2b" (title and Help and about); the standard copy shows "v1.0.2". */
    @Test fun t25_beta_mark_only_on_a_beta() {
        val v = com.restalker.mobile.core.APP_VERSION
        try {
            MainActivity.betaForTests = true; RkApp.store().log("t25 marker a", quiet = true)
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Restalker Mobile v${v}b").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("list").performScrollToNode(hasTestTag("title"))
            val lay = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithTag("title").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(lay) }
            val l0 = lay.first(); val full = l0.layoutInput.text.text
            assertEquals("Restalker Mobile v${v}b", full)
            assertEquals("the whole title is visible: $full", full.length, l0.getLineEnd(l0.lineCount - 1, visibleEnd = true))
            Thread.sleep(300); shot("t25_beta")
            compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
            compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-about"))
            compose.onAllNodesWithText("Restalker Mobile v${v}b", substring = true, useUnmergedTree = true).onFirst().assertExists()
            Thread.sleep(300); shot("t25_beta_about")
            compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
            // the standard copy (the one everyone has): only the version, no b
            MainActivity.betaForTests = false; RkApp.store().log("t25 marker b", quiet = true)
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Restalker Mobile v$v").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(compose.onAllNodesWithText("Restalker Mobile v${v}b").fetchSemanticsNodes().isEmpty())
            Thread.sleep(300); shot("t25_standard")
        } finally { MainActivity.betaForTests = null }
    }

    /** 1.0.2 (owner, 2026-11-19 11:40 PM): Watch / Buy right on the card; what each year holds in words; Settings in 6 parts (with the
     *  words used); Activity without the report button. */
    @Test fun t26_card_buttons_year_words_six_settings() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0TEST0901", "Foundations Collector Booster Box", "2024", "Foundations").copy(watch = false, buy = false))
        s.add(prod("B0TEST0902", "Duskmourn Collector Booster Box", "2024", "Duskmourn").copy(cap = 0.0, watch = false, buy = false))
        compose.waitForIdle()
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("grp-2024"))
        compose.onNodeWithTag("grp-2024-sub", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("2 products · none watched", useUnmergedTree = true).assertExists()
        toList(hasTestTag("product-B0TEST0901"))
        compose.onNodeWithTag("qwatch-B0TEST0901").performClick(); compose.waitUntil(3_000) { p("B0TEST0901").watch }
        compose.onNodeWithTag("qbuy-B0TEST0901").performClick(); compose.waitUntil(3_000) { p("B0TEST0901").buy }
        // (1.0.4: within 2 seconds, and if not: what the bar says instead - on a slow small phone the bar is redrawn a moment after the tap)
        val want = "2 products · 1 watched · 1 set to buy"
        // (the first Watch and Buy put "Check all now" and the sign-in note above the list, which pushes the year's bar down - off a
        // small screen with big text since 1.0.4's taller top card)
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("grp-2024"))
        try { compose.waitUntil(2_000) { compose.onAllNodesWithText(want, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } }
        catch (e: Throwable) {
            shot("fail_t26_bar")
            val says = try { compose.onAllNodesWithTag("grp-2024-sub", useUnmergedTree = true).fetchSemanticsNodes().map { n ->
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { it.text } } } catch (x: Throwable) { listOf("(not readable: $x)") }
            val rows = try { compose.onNodeWithTag("list").printToString(maxDepth = 2).lines().filter { "Tag:" in it || "Text =" in it }.joinToString("\n").take(3000) } catch (x: Throwable) { "(list not readable: $x)" }
            throw AssertionError("the 2024 bar does not say '$want' within 2 s - it says $says | in the app: ${s.products().joinToString { it.asin + "/w=" + it.watch + "/b=" + it.buy }} | the list:\n$rows")
        }
        Thread.sleep(300); shot("t26_card_buttons")
        toList(hasTestTag("product-B0TEST0901"))
        compose.onNodeWithTag("qwatch-B0TEST0901").performClick()                         // Watch off: Buy goes off with it
        compose.waitUntil(3_000) { !p("B0TEST0901").watch && !p("B0TEST0901").buy }
        // Buy on a product without a cap: its page opens (the cap is set there first)
        toList(hasTestTag("product-B0TEST0902"))
        compose.onNodeWithTag("qbuy-B0TEST0902").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("product-screen").assertExists()
        assertTrue("not set to buy without a cap", !p("B0TEST0902").buy)
        compose.onNodeWithTag("back").performScrollTo().performClick(); compose.waitForIdle()
        // Settings: 7 parts (1.1.11: the other stores have their own - every message about them says "Settings, Other stores")
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        val parts = listOf("desk", "amazon", "stores", "notes", "catalog", "community", "about")
        for (k in parts) { compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-$k")) }
        val old = listOf("devices", "phone", "practice", "ntfy", "discord", "crowd", "share", "problems")
        assertTrue("7 parts, the old ones joined in", old.all { compose.onAllNodesWithTag("sech-$it").fetchSemanticsNodes().isEmpty() })
        compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-desk")); Thread.sleep(300); shot("t26_settings")
        // 1.1.11: the other stores - looked at, but nothing is bought at any of them until its own switch is on; each can be switched
        // off again, and looking there too
        val st0 = RkApp.store().settings()
        try {
            RkApp.store().setSettings { it.copy(storesWatch = true, storeBuy = emptyList()) }
            compose.waitForIdle()
            compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-stores"))
            compose.onNodeWithTag("stores-summary", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Alerts only", substring = true))
            sec("stores")
            for (k in listOf("target", "walmart", "bestbuy", "gamestop")) {
                compose.onNodeWithTag("store-buy-$k").performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("store-signin-$k").assertExists()
                compose.onNodeWithTag("store-open-$k", useUnmergedTree = true).assertExists()             // 1.1.19: the store's name opens the store
            }
            assertTrue("one switch for mobile data (Wi-Fi only) - none here (1.1.19)", compose.onAllNodesWithTag("stores-data").fetchSemanticsNodes().isEmpty() && compose.onAllNodesWithTag("stores-note").fetchSemanticsNodes().isEmpty())
            compose.onNodeWithTag("store-buy-target").performScrollTo().performClick()
            compose.waitUntil(3_000) { RkApp.store().settings().storeBuy == listOf("target") }
            compose.onNodeWithTag("stores-summary", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Buys at Target", substring = true))
            compose.onNodeWithTag("store-buy-bestbuy").performScrollTo().performClick()
            compose.waitUntil(3_000) { RkApp.store().settings().storeBuy == listOf("target", "bestbuy") }
            compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-stores")); Thread.sleep(300); shot("t26_other_stores")
            compose.onNodeWithTag("store-buy-target").performScrollTo().performClick()
            compose.waitUntil(3_000) { RkApp.store().settings().storeBuy == listOf("bestbuy") }
            compose.onNodeWithTag("store-buy-bestbuy").performScrollTo().performClick()
            compose.waitUntil(3_000) { RkApp.store().settings().storeBuy.isEmpty() }
            compose.onNodeWithTag("stores-watch").performScrollTo().performClick()
            compose.waitUntil(3_000) { !RkApp.store().settings().storesWatch }
            compose.onNodeWithTag("stores-summary", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Not looked at", substring = true))
            compose.onNodeWithTag("stores-watch").performScrollTo().performClick()
            compose.waitUntil(3_000) { RkApp.store().settings().storesWatch }
            assertTrue("the switches are written to the log", RkApp.store().log().any { it.contains("Buying at Target switched ON on this device") } &&
                RkApp.store().log().any { it.contains("Buying at Target switched OFF on this device") })
        } finally { RkApp.store().setSettings { it.copy(storesWatch = st0.storesWatch, storesOnData = st0.storesOnData, storeBuy = st0.storeBuy) } }
        sec("about")
        compose.onNodeWithTag("glossary-head").performScrollTo().performClick()        // (1.1.12: the Glossary is folded until you open it)
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("glossary").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("glossary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("diag").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("report").performScrollTo().assertIsDisplayed()
        Thread.sleep(300); shot("t26_help")
        sec("community")
        compose.onNodeWithTag("discord-join").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("crowd-on").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("share-qr").performScrollTo().assertIsDisplayed()
        sec("amazon")
        assertTrue("no practice box (1.1.19)", compose.onAllNodesWithTag("practice-any").fetchSemanticsNodes().isEmpty())
        if (BuildConfig.PLAY) assertTrue("no Updates row in the Google Play edition (1.1.19)", compose.onAllNodesWithTag("autoupdate").fetchSemanticsNodes().isEmpty())
        else compose.onNodeWithTag("autoupdate").performScrollTo().assertIsDisplayed()
        // Activity: no report button there any more
        compose.onNodeWithTag("tab2").performClick(); compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("report-log").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
    }

    /** 1.0.4 (owner, 2026-11-20, notes 7 and 8: "Make the restalker icon slightly bigger, maybe 30%-50% ... It should also occur on all
     *  tabs" / "an option to start/stop the app from running on the watch page. Right now it's unclear if I swipe the app away if it
     *  continues to watch in the background"): the bigger logo and the version on every tab; a Stop / Start button with its words. */
    @Test fun t40_logo_on_every_tab_and_a_stop_start_button() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }                        // (nothing to look at: watching may be switched on for a moment)
        s.setSettings { it.copy(watching = false) }
        compose.waitForIdle()
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("title"))
        compose.onNodeWithTag("logo").assertIsDisplayed()
        val sz = compose.onNodeWithTag("logo").fetchSemanticsNode().size
        val dp = sz.width / compose.density.density
        assertTrue("the logo is bigger than 1.0.3's 48 dp and square: $dp dp", dp >= 55.5f && sz.width == sz.height)
        // the whole title beside the bigger logo is still shown, nothing cut
        val lay = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("title").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(lay) }
        assertEquals("no line of the title is cut", false, (0 until lay.first().lineCount).any { lay.first().isLineEllipsized(it) })
        // ... no word is broken in two, and on an ordinary phone with ordinary text it is at most the name and the version under it
        val tl = lay.first(); val words = tl.layoutInput.text.text
        assertTrue("no word of the title is split over two lines: '$words' in ${tl.lineCount} lines",
            (0 until tl.lineCount - 1).all { val e = tl.getLineEnd(it); e >= words.length || words[e - 1].isWhitespace() || words[e].isWhitespace() })
        val cfg = ctx.resources.configuration
        if (cfg.screenWidthDp >= 400 && cfg.fontScale <= 1.01f) assertTrue("the title takes at most 2 lines beside the logo: ${tl.lineCount}", tl.lineCount <= 2)
        // Stop / Start says what it does, and what happens when the app is closed
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("watching"))
        // 1.1.4: the banner holds only how many products are watched and the button, which says what it stops; no explanations there
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Start watching").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("watching").performClick()
        compose.waitUntil(5_000) { s.settings().watching }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Stop watching").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("watch-title", useUnmergedTree = true).assertExists()
        assertEquals("no explanation in the banner", 0, compose.onAllNodesWithText("Runs in the background", substring = true).fetchSemanticsNodes().size)
        assertEquals("no status line in the banner", 0, compose.onAllNodesWithTag("status", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals("no hint in the banner", 0, compose.onAllNodesWithTag("watch-hint", useUnmergedTree = true).fetchSemanticsNodes().size)
        Thread.sleep(400); shot("t40_watch")
        compose.onNodeWithTag("watching").performClick()
        // 1.1.9: stopping is asked once more - "Keep watching" keeps it on, "Stop watching" stops it
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("watching-stop-no").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("watching-stop-no").performClick()
        Thread.sleep(400); assertTrue("Keep watching keeps it on", s.settings().watching)
        compose.onNodeWithTag("watching").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("watching-stop-yes").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(300); shot("t40_stop_ask")
        compose.onNodeWithTag("watching-stop-yes").performClick()
        compose.waitUntil(5_000) { !s.settings().watching }
        assertTrue("it is in Activity", s.log().any { it.contains("Watching STOPPED on this phone") })
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Start watching").fetchSemanticsNodes().isNotEmpty() }
        // the same bar - logo, the tab's name, the version - on Bought, Activity and Settings
        for ((i, name) in listOf(1 to "Bought", 2 to "Activity", 3 to "Settings")) {
            compose.onNodeWithTag("tab$i").performClick(); compose.waitForIdle()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("logo-$name").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("logo-$name").assertIsDisplayed()
            compose.onNodeWithTag("brand-$name").assertIsDisplayed()
            assertTrue("the version on $name", compose.onAllNodesWithText("Restalker Mobile v${com.restalker.mobile.core.APP_VERSION}", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            Thread.sleep(300); shot("t40_brand_$name")
        }
        compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
    }

    /** 1.0.4 (owner, note 1: "it shows items in stock though they aren't watched ... there should be an indicator of how old the data
     *  is. "6 hours ago" or something might be fine"): "In stock now" holds only what was seen for sale in the last 6 hours; every card
     *  of a product that is not watched says how old its data is. */
    @Test fun t41_in_stock_now_is_fresh_and_cards_say_how_old() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        val h = 3_600_000L; val now = System.currentTimeMillis()
        // watched, seen over the cap half a minute ago: in stock now
        s.add(prod("B0TEST0801", "Fresh Collector Booster Box", "2026", "Fresh", price = 499.0).copy(overCap = true, status = "for sale over your cap"))
        // NOT watched, seen over the cap 7 hours ago (the one look when the app was opened): not "now" - its age is on the card
        s.add(prod("B0TEST0802", "Old Collector Booster", "2026", "Old", price = 72.10).copy(watch = false, overCap = true, cap = 45.0, lastCheck = now - 7 * h,
            status = "for sale over your cap"))
        // NOT watched, the linked PC saw it 20 minutes ago: in stock now
        s.add(prod("B0TEST0803", "Pc Collector Booster Box", "2026", "Pc").copy(watch = false, dSt = "over", dPr = 399.99, dAt = now - 20 * 60_000L))
        // NOT watched, never looked at
        s.add(prod("B0TEST0804", "New Collector Booster Box", "2026", "New").copy(watch = false))
        compose.waitForIdle()
        toList(hasTestTag("grp-hot"))
        toList(hasTestTag("top-B0TEST0801")); toList(hasTestTag("top-B0TEST0803"))
        Thread.sleep(300); shot("t41_in_stock_now")
        toList(hasTestTag("product-B0TEST0802"))
        assertTrue("seen 7 hours ago is not in stock NOW", compose.onAllNodesWithTag("top-B0TEST0802").fetchSemanticsNodes().isEmpty())
        assertTrue("said as the past", compose.onAllNodesWithText("Was over cap · \$72.10", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue("its age", compose.onAllNodesWithText("Off (not watched) · last seen 7 h ago", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        Thread.sleep(300); shot("t41_old_card")
        toList(hasTestTag("product-B0TEST0803"))
        assertTrue("the PC's look and its age", compose.onAllNodesWithText("Off (not watched) · last seen 2", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        toList(hasTestTag("product-B0TEST0804"))
        assertTrue("never looked at", compose.onAllNodesWithText("Off (not watched) · not looked at yet", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // the In stock filter goes by the same rule
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("filter1"))
        compose.onNodeWithTag("filter1").performClick(); compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0803"))
        assertTrue(compose.onAllNodesWithTag("product-B0TEST0802").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("filter0"))
        compose.onNodeWithTag("filter0").performClick(); compose.waitForIdle()
        s.products().forEach { s.remove(it.id) }
    }

    /** 1.0.4 (owner, note 3: "Is it possible to allow the user to select times of the day to start and stop the watcher
     *  automatically?"): Settings, Amazon, buying and this phone - Watch hours: All day / Set hours, each time half an hour earlier / later. */
    @Test fun t42_watch_hours() {
        val s = RkApp.store()
        s.setSettings { it.copy(hoursOn = false, hoursFrom = 22 * 60, hoursTo = 7 * 60) }
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("amazon")
        compose.onNodeWithTag("hours-set").performScrollTo().performClick()
        compose.waitUntil(5_000) { s.settings().hoursOn }
        // 1.1.19 (owner: "just make it a user input"): the time is typed, in any usual way, and Set takes it
        compose.onNodeWithTag("hours-from-field").performScrollTo().performTextReplacement("10:30 pm")
        compose.onNodeWithTag("hours-from-set").performScrollTo().performClick()
        compose.waitUntil(5_000) { s.settings().hoursFrom == 22 * 60 + 30 }
        compose.onNodeWithTag("hours-to-field").performScrollTo().performTextReplacement("25:00")           // not a time: nothing changes
        compose.onNodeWithTag("hours-to-set").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals("a wrong time changes nothing", 7 * 60, s.settings().hoursTo)
        compose.onNodeWithTag("hours-to-field").performScrollTo().performTextReplacement("6.30")
        compose.onNodeWithTag("hours-to-set").performScrollTo().performClick()
        compose.waitUntil(5_000) { s.settings().hoursTo == 6 * 60 + 30 }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("10:30 PM - 6:30 AM", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("hours").performScrollTo()
        Thread.sleep(300); shot("t42_watch_hours")
        // the battery line says what it is, in plain words
        assertTrue(compose.onAllNodesWithText("keep running", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithTag("hours-all").performScrollTo().performClick()
        compose.waitUntil(5_000) { !s.settings().hoursOn }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("hours-from-set").fetchSemanticsNodes().isEmpty() }
        s.setSettings { it.copy(hoursOn = false, hoursFrom = 22 * 60, hoursTo = 7 * 60) }
    }

    /** 1.0.4 (owner, notes 2, 5, 6 and 10): not linked - how to get the PC program, with a link to send yourself; linked - a PC and a
     *  tablet the relay heard show as running although nothing came over the link channel, and a used-up message limit is said in words;
     *  the watching notice has its own row with the way to switch it off for good; the report words name no one. */
    @Test fun t43_devices_heard_pc_steps_notice_row_and_plain_report_words() {
        val s = RkApp.store()
        if (DeskLink.get().linked()) DeskLink.get().unlink()
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("devices")
        compose.onNodeWithTag("getpc-send").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("getpc-url", useUnmergedTree = true).assertExists()
        Thread.sleep(300); shot("t43_get_the_pc")
        // 1.1.15 (owner, 2026-12-05: "prompt the user for an email address ... it should still require manual device linking"): the
        // address is typed on the page; the button opens the phone's own mail app only once an address is there; nothing is linked by it
        compose.onNodeWithTag("getpc-mail").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("getpc-send").performScrollTo().assert(androidx.compose.ui.test.isNotEnabled())
        compose.onNodeWithTag("getpc-mail").performScrollTo().performTextInput("not an address"); compose.waitForIdle()
        compose.onNodeWithTag("getpc-send").performScrollTo().assert(androidx.compose.ui.test.isNotEnabled())
        compose.onNodeWithTag("getpc-mail").performScrollTo().performTextReplacement("me@example.com"); compose.waitForIdle()
        compose.onNodeWithTag("getpc-send").performScrollTo().assert(androidx.compose.ui.test.isEnabled())
        Thread.sleep(300); shot("t43_get_the_pc_mail")
        assertTrue("typing the address links nothing", !DeskLink.get().linked())
        val code = com.restalker.mobile.core.LinkCrypto.make(); val sec0 = com.restalker.mobile.core.LinkCrypto.parse(code)!!.second
        assertEquals(null, DeskLink.get().connect(code))
        val t = System.currentTimeMillis() / 1000.0
        fun w(d: String, r: String, nm: String, vn: String) = com.restalker.mobile.core.LinkCrypto.seal(sec0,
            com.restalker.mobile.core.MiniJson.write(mapOf("d" to d, "r" to r, "nm" to nm, "vn" to vn)))
        assertEquals(2, DeskLink.get().takePresence(listOf(w("d-pc1", "desktop", "PC", "v145") to t - 180, w("p-tab1", "phone", "My tablet", "1.0.4") to t - 50 * 60)))
        RkApp.changed(); compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("dev-pc").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("dev-pc").performScrollTo()
        assertTrue("the PC runs: heard by the relay 3 minutes ago", compose.onAllNodesWithText("Version v145 · running · heard 3 min ago", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithTag("dev-p-tab1").performScrollTo()
        assertTrue("the tablet: its name, version and age", compose.onAllNodesWithText("My tablet", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodesWithText("Version 1.0.4 · heard 50 min ago", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // the day's free messages used up: said in words, with the time they start again
        val now = System.currentTimeMillis()
        Quota.set(com.restalker.mobile.core.NtfyQuota.Q(250, 0, now + 3 * 3_600_000L, now)); RkApp.changed(); compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("link-health").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("link-health").performScrollTo()
        assertTrue(compose.onAllNodesWithText("used up (250 of 250)", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        Thread.sleep(300); shot("t43_devices")
        Quota.set(null); RkApp.changed(); compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("link-health").fetchSemanticsNodes().isEmpty() }
        // 1.1.17 (the owner, 2026-12-09): the line counts the devices; this device stands first, above the PC; a removed device
        // is gone and STAYS gone when it is heard again (it came back and could not be removed)
        compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-desk"))
        compose.onNodeWithTag("link-state", useUnmergedTree = true).assertTextEquals("3 devices: 1 desktop, 2 mobile")
        compose.onNodeWithTag("dev-pc").performScrollTo()
        assertTrue("this device stands above the PC", compose.onNodeWithTag("dev-me").fetchSemanticsNode().positionInRoot.y < compose.onNodeWithTag("dev-pc").fetchSemanticsNode().positionInRoot.y)
        compose.onAllNodesWithText("Buys on Amazon, and watches every store.", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("dev-remove-p-tab1").performScrollTo().performClick()
        compose.onNodeWithTag("dev-remove-yes").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("dev-p-tab1").fetchSemanticsNodes().isEmpty() }
        DeskLink.get().takePresence(listOf(w("p-tab1", "phone", "My tablet", "1.0.4") to System.currentTimeMillis() / 1000.0 - 5))
        RkApp.changed(); compose.waitForIdle(); Thread.sleep(500)
        compose.onAllNodesWithTag("dev-p-tab1").assertCountEquals(0)
        compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("sech-desk"))
        compose.onNodeWithTag("link-state", useUnmergedTree = true).assertTextEquals("2 devices: 1 desktop, 1 mobile")
        Thread.sleep(300); shot("t43_devices_after_remove")
        DeskLink.get().unlink()
        // the watching notice: its own row, with the way to switch it off for good
        sec("notes")
        assertTrue("no row for the running notice (1.1.19)", compose.onAllNodesWithTag("notice-off").fetchSemanticsNodes().isEmpty() && compose.onAllNodesWithTag("notice-state", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // reports: plain words, no names
        sec("problems")
        compose.onNodeWithTag("autoreport").performScrollTo()
        assertTrue(compose.onAllNodesWithText("Send problem reports automatically", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithTag("report").performScrollTo()
        assertTrue(compose.onAllNodesWithText("Send a report now", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue("no name of a helper in the report words", listOf("Send problems to", "Send a report to", "Send to ").all { compose.onAllNodesWithText(it, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() })
        Thread.sleep(300); shot("t43_help")
        compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
    }

    @Test fun t8_turnPhoneSideways_noCrash() {
        val dev = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        dev.setOrientationLeft(); Thread.sleep(2_000); compose.waitForIdle()
        shot("t8_sideways")
        compose.onNodeWithTag("title").assertIsDisplayed()
        dev.setOrientationNatural(); Thread.sleep(1_500)
        compose.onNodeWithTag("title").assertIsDisplayed()
    }

    /** 1.1.1: what the app keeps, as it is now - the store pictures and the film (z98, z99) put it back when they are done. They use the
     *  same product name as t23 ("The Hobbit Collector Booster Box"), and a restock of the same product within 30 minutes is one
     *  entry in Activity: left in the log, they made the big-text pass of t23 on the Google Play edition fail its first try. */
    private fun kept(s: com.restalker.mobile.core.Store): Map<String, String?> {
        s.flushLog()
        return listOf("products.json", "settings.json", "purchases.json", "log.txt", "folded.json").associateWith { s.readFile(it) }
    }

    /** 1.0.7: the pictures for the store page (Google Play edition, only with "-e demo 1"; android/ci/phone.sh): the app as someone who
     *  has set it up sees it - real product names, the tests' stand-in Amazon (no real store is reached), no product pictures (the
     *  app's own initials stand in: box art belongs to its makers). Every picture is taken on its own; one that fails loses only itself. */
    /** 1.1.13: a product's real picture, as the central list (mobile/catalog.json) names it. */
    private fun PIC(n: String) = "https://tcgplayer-cdn.tcgplayer.com/product/${n}_in_200x200.jpg"

    @Test fun z98_store_shots() {
        org.junit.Assume.assumeTrue("only for the store pictures", InstrumentationRegistry.getArguments().getString("demo") == "1")
        val site = FakeAmazonSite()
        site.loadMs = 300
        site.items["B0GXC89N66"] = FakeAmazonSite.Item(true, 455.88, "The Hobbit Collector Booster Box")
        site.items["B0GXCKVJ6W"] = FakeAmazonSite.Item(false, 107.99, "Reality Fracture Secret Lair Bundle")
        site.items["B0GXC667JV"] = FakeAmazonSite.Item(true, 323.88, "Reality Fracture Collector Booster Box")
        site.items["B0GWS8DC8C"] = FakeAmazonSite.Item(false, 105.88, "The Hobbit Gift Bundle")
        com.restalker.mobile.web.AmazonWeb.testSite = { url, method -> site.handle(url, method) }
        val cm = android.webkit.CookieManager.getInstance()
        val s = RkApp.store()
        val now = System.currentTimeMillis()
        val before = kept(s)
        try {
            // (1.1.11: nothing of the tests before it is in the pictures - their purchases and their lines in a product's "Latest")
            s.restore(mapOf("products.json" to null, "purchases.json" to null, "log.txt" to null, "folded.json" to "[]"))
            // (1.1.16: the store pictures show an ordinary name for this device - not the test phone's own model name)
            s.setSettings { com.restalker.mobile.core.Settings().copy(watching = false, buying = false, reportAsked = true, autoReport = false, deviceName = "My phone") }
            cm.setCookie("https://www.amazon.com", "x-main=storepicture"); cm.flush()
            // (1.1.11: each product is shown with what was last seen of it - the pictures do not depend on how far the first looks got)
            s.add(prod("B0GXC89N66", "The Hobbit Collector Booster Box", "2026", "The Hobbit", buyable = true, price = 455.88).copy(cap = 460.0, msrp = 455.88, practiceOkAt = now - 86_400_000L, cImg = PIC("692963"),
                // (1.1.11: the other stores of the product, as this device last saw them - for the store picture "store_7_stores")
                others = listOf(
                    linkedMapOf<String, Any?>("s" to "Target", "st" to "in", "pr" to 455.99, "at" to now - 40_000L, "u" to "https://www.target.com/p/the-hobbit-collector-booster-box/-/A-1001234567"),
                    linkedMapOf<String, Any?>("s" to "Walmart", "st" to "over", "pr" to 529.0, "at" to now - 95_000L, "u" to "https://www.walmart.com/ip/The-Hobbit-Collector-Booster-Box/20238910984"),
                    linkedMapOf<String, Any?>("s" to "Best Buy", "st" to "out", "pr" to null, "at" to now - 130_000L, "u" to "https://www.bestbuy.com/site/the-hobbit-collector-booster-box/6686925.p?skuId=6686925"),
                    linkedMapOf<String, Any?>("s" to "GameStop", "st" to "out", "pr" to null, "at" to now - 170_000L, "u" to "https://www.gamestop.com/toys-games/trading-cards/products/the-hobbit-collector-booster-box/20036547.html"))))
            // (no store page is opened for the pictures: the rows above were "seen" a moment ago, and a link is looked at again only
            //  after 10 minutes)
            s.add(prod("B0GXC667JV", "Reality Fracture Collector Booster Box", "2026", "Reality Fracture", buyable = true, price = 323.88).copy(cap = 330.0, msrp = 323.88, cImg = PIC("692983")))
            s.add(prod("B0GXCKVJ6W", "Reality Fracture Secret Lair Bundle", "2026", "Reality Fracture", price = 107.99).copy(cap = 110.0, msrp = 89.99, cImg = PIC("692991")))
            s.add(prod("B0GWS8DC8C", "The Hobbit Gift Bundle", "2026", "The Hobbit", price = 105.88).copy(cap = 90.0, msrp = 89.99, kind = "bundle", cImg = PIC("692971")))
            s.add(prod("B0DTRPG4NC", "Edge of Eternities Collector Booster Box", "2025", "Edge of Eternities", price = 847.97).copy(cap = 400.0, msrp = 299.88, watch = false, cImg = PIC("619672")))
            s.add(prod("B0H6H8KS14", "Star Trek Beam Me Up Bundle", "2026", "Star Trek", price = 99.99).copy(cap = 100.0, msrp = 99.99, watch = false, kind = "bundle", cImg = PIC("706154")))
            s.addPurchase(com.restalker.mobile.core.Purchase(now - 3 * 86_400_000L, "B0H6H8KS14", "Star Trek Beam Me Up Bundle", 99.99, null, true))
            // (1.1.11: one of the two was bought at another store - the Bought page lists it under that store)
            s.addPurchase(com.restalker.mobile.core.Purchase(now - 9 * 86_400_000L, "B0GXC667JV", "Reality Fracture Collector Booster Box", 323.88, null, true, store = "Target"))
            compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle(); Thread.sleep(1_500)
            toList(hasTestTag("watching")); Thread.sleep(500)
            compose.onNodeWithTag("watching").performClick()                 // Start
            // 1.1.13 (owner, 2026-12-02: "The screenshots show blank pictures which should all be replaced with actual picture icons to
            // reflect the real look of the app"): each product carries its real picture (the central list's own address for it); the
            // pictures are fetched before the screen is photographed - and the test says so when one did not arrive
            run {
                val want = s.products().flatMap { com.restalker.mobile.core.Pics.shown(it) }.distinct()
                val t = Thread { want.forEach { u -> runCatching { PicCache.get(u) }; runCatching { PicCache.get(u, 480) } } }; t.start(); t.join(60_000)
                android.util.Log.i("RkTest", "store pictures: " + want.joinToString { u -> u.substringAfterLast('/') + "=" + (PicCache.status[u] ?: "not fetched") })
                org.junit.Assert.assertTrue("the product pictures for the store pictures did not arrive: " + want.joinToString { u -> u.substringAfterLast('/') + "=" + (PicCache.status[u] ?: "not fetched") },
                    want.size >= 6 && want.count { PicCache.status[it] == "ok" } >= want.size - 1)
            }
            Thread.sleep(40_000)                                              // every product is looked at (a look at most every 6 s); the alerts' pop-ups are gone again
            compose.waitForIdle()
            runCatching { toList(hasTestTag("watching")); Thread.sleep(800); shot("store_1_watch") }
            runCatching { toList(hasTestTag("product-B0GXC667JV")); Thread.sleep(800); shot("store_2_list") }
            runCatching {
                toList(hasTestTag("product-B0GXC89N66")); compose.onNodeWithTag("product-B0GXC89N66").performClick(); compose.waitForIdle()
                compose.waitUntil(5_000) { compose.onAllNodesWithTag("product-screen").fetchSemanticsNodes().isNotEmpty() }
                Thread.sleep(1_200); shot("store_3_product")
                runCatching { compose.onNodeWithTag("others-B0GXC89N66").performScrollTo(); compose.waitForIdle(); Thread.sleep(900); shot("store_7_stores") }
            }
            runCatching { androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack(); compose.waitForIdle(); Thread.sleep(700) }
            runCatching { compose.onNodeWithTag("tab1").performClick(); compose.waitForIdle(); Thread.sleep(1_200); shot("store_4_bought") }
            runCatching { compose.onNodeWithTag("tab2").performClick(); compose.waitForIdle(); Thread.sleep(1_200); shot("store_5_activity") }
            runCatching { compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle(); sec("notes"); Thread.sleep(1_000); shot("store_6_alerts") }
            runCatching { compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle() }
        } finally {
            com.restalker.mobile.web.AmazonWeb.testSite = null
            s.setSettings { it.copy(watching = false) }; WatchService.stop(ctx)
            cm.removeAllCookies(null); cm.flush()
            Thread.sleep(1_500); s.restore(before)                   // (nothing of the pictures stays: the tests after them start as before)
        }
    }

    /** 1.0.7: the short film Google Play asks for with the background-watching declaration (android/ci/phone.sh records the screen
     *  while this runs, Google Play edition, only with "-e demo 1"): watching starts with the user's own tap, the notice says it is
     *  running, it goes on with the app left, and Stop ends it. No real store is reached - the tests' stand-in Amazon. */
    @Test fun z99_store_demo() {
        org.junit.Assume.assumeTrue("only for the store film", InstrumentationRegistry.getArguments().getString("demo") == "1")
        val dev = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val site = FakeAmazonSite()
        com.restalker.mobile.web.AmazonWeb.testSite = { url, method -> site.handle(url, method) }
        val s = RkApp.store()
        // (a test's screen is only drawn anew when the test lets it: waiting in small steps keeps the picture live for the film)
        fun live(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { runCatching { compose.waitForIdle() }; Thread.sleep(200) } }
        val before = kept(s)
        try {
            s.products().forEach { s.remove(it.id) }; s.writeFile("folded.json", "[]")
            s.setSettings { it.copy(watching = false, buying = false, reportAsked = true) }
            s.add(prod("B0TEST0001", "The Hobbit Collector Booster Box", "2026", "The Hobbit").copy(cap = 120.0, cImg = PIC("692963")))
            s.add(prod("B0TEST0002", "The Hobbit Gift Bundle", "2026", "The Hobbit").copy(kind = "bundle", cImg = PIC("692971")))
            run { val t = Thread { s.products().flatMap { com.restalker.mobile.core.Pics.shown(it) }.distinct().forEach { u -> runCatching { PicCache.get(u) } } }; t.start(); t.join(40_000) }
            compose.onNodeWithTag("tab0").performClick(); live(3_000)
            toList(hasTestTag("watching")); live(2_000)
            compose.onNodeWithTag("watching").performClick()                 // Start: the user's own tap
            live(9_000)                                                       // "Watching 2 products"; it looks at them; the restock alert arrives
            dev.openNotification(); Thread.sleep(5_000)                      // "Restalker is watching" and the alert
            dev.pressBack(); live(1_500)
            dev.pressHome(); Thread.sleep(4_000)                             // the app is left: watching goes on
            dev.openNotification(); Thread.sleep(4_000); dev.pressBack(); Thread.sleep(1_000)
            ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            live(4_000)
            toList(hasTestTag("watching")); live(2_500)
            compose.onNodeWithTag("watching").performClick()                 // Stop: asked once more (1.1.9), then watching ends, the notice goes
            live(1_500)
            runCatching { compose.onNodeWithTag("watching-stop-yes").performClick() }
            live(4_000)
            dev.openNotification(); Thread.sleep(3_500); dev.pressBack(); live(1_500)
        } finally {
            com.restalker.mobile.web.AmazonWeb.testSite = null
            s.setSettings { it.copy(watching = false) }; WatchService.stop(ctx)
            Thread.sleep(1_500); s.restore(before)                   // (nothing of the film stays)
        }
    }

    /** 1.0.7: in the Google Play edition the one question about problem reports is answered for these tests (it has its own, t44) -
     *  the screens are then the same in both editions. */
    @org.junit.Before fun reportsAnswered() { RkApp.store().setSettings { it.copy(reportAsked = true) } }

    /** 1.0.7 (both editions): Settings, Help and about has the privacy policy; the update row says what this edition does. */
    /** 1.1.13 (owner, 2026-12-02: "a warning icon displayed somewhere in the top banner which can be clicked and list the current
     *  warnings to be cleared"): no warning - no sign; a kept warning shows the sign next to Watching, the list opens, Clear takes
     *  one away, and the sign goes with the last one. */
    @Test fun t50_warnings_sign_list_and_clear() {
        val s = RkApp.store()
        val before = com.restalker.mobile.core.Warnings.kept(s)
        try {
            com.restalker.mobile.core.Warnings.clear(s, "all"); s.setSettings { it.copy(storeBuy = emptyList()) }; RkApp.changed()
            compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
            assertTrue("nothing to warn of: no sign", compose.onAllNodesWithTag("warn-chip").fetchSemanticsNodes().isEmpty())
            s.add(prod("B0TEST5001", "The Hobbit Gift Bundle", "2026", "The Hobbit"))
            val id1 = com.restalker.mobile.core.Warnings.add(s, "B0TEST5001", "The Hobbit Gift Bundle", "Buy was switched off when this device was linked with your PC (only one of the two had it on).", System.currentTimeMillis())
            val id2 = com.restalker.mobile.core.Warnings.add(s, "B0TEST5001", "The Hobbit Gift Bundle", "Its price cap was lowered to \$90.00 - the lower of this device's and your PC's.", System.currentTimeMillis() + 1)
            RkApp.changed()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("warn-chip").fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(300); shot("t50_warn_sign")
            compose.onNodeWithTag("warn-chip").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("warn-list").fetchSemanticsNodes().isNotEmpty() }
            assertTrue("both warnings are listed in plain words", compose.onAllNodesWithText("Buy was switched off", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("price cap was lowered", substring = true).fetchSemanticsNodes().isNotEmpty())
            Thread.sleep(300); shot("t50_warn_list")
            compose.onNodeWithTag("warn-clear-$id1").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("warn-clear-$id1").fetchSemanticsNodes().isEmpty() }
            assertEquals("one cleared, one kept", listOf(id2), com.restalker.mobile.core.Warnings.kept(s).map { it.id })
            compose.onNodeWithTag("warn-clear-all").performClick()
            compose.waitUntil(5_000) { com.restalker.mobile.core.Warnings.kept(s).isEmpty() }
            // 1.1.19: a warning is one short line with its OWN buttons - a moved Amazon page is answered once (and that is kept);
            // a store's missing page can be left ("Stop watching here") or given a new link
            val W = com.restalker.mobile.core.Warnings
            val m1 = W.add(s, "B0TEST5001", "The Hobbit Gift Bundle", W.words(W.MOVED, "B0NEWPAGE1"), System.currentTimeMillis() + 2, W.MOVED, "B0NEWPAGE1")
            val g1 = W.add(s, "B0TEST5001", "The Hobbit Gift Bundle", W.words(W.GONE, "target"), System.currentTimeMillis() + 3, W.GONE, "target")
            RkApp.changed()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("warn-use-$m1").fetchSemanticsNodes().isNotEmpty() }
            assertTrue("each line is short", W.kept(s).all { com.restalker.mobile.core.Brief.ok(it.text) })
            compose.onNodeWithTag("warn-keep-$m1").assertExists(); compose.onNodeWithTag("warn-off-$g1").assertExists()
            Thread.sleep(300); shot("t50_warn_buttons")
            compose.onNodeWithTag("warn-link-$g1").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("link-box").fetchSemanticsNodes().isNotEmpty() }
            // (nothing is typed here: the phone's keyboard would stay up for the tests that follow - the link rule itself is core test 314)
            compose.onNodeWithTag("link-save").performClick()                                   // an empty field is not a store page: said, nothing saved
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("link-bad", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Cancel").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("link-box").fetchSemanticsNodes().isEmpty() }
            assertTrue("a wrong link is refused, the store's own page is taken", !com.restalker.mobile.core.Stores.setLink(s, "B0TEST5001", "target", "https://www.walmart.com/ip/not-target/1") &&
                com.restalker.mobile.core.Stores.setLink(s, "B0TEST5001", "target", "https://www.target.com/p/the-hobbit-gift-bundle/-/A-1001112223"))
            compose.onNodeWithTag("warn-off-$g1").performClick()
            compose.waitUntil(5_000) { W.kept(s).none { it.id == g1 } && W.answer(s, W.GONE, "B0TEST5001", "target") == "off" }
            compose.onNodeWithTag("warn-keep-$m1").performClick()
            compose.waitUntil(5_000) { W.kept(s).isEmpty() }
            assertEquals("the answer is kept: the same matter is not raised again", "", W.add(s, "B0TEST5001", "The Hobbit Gift Bundle", W.words(W.MOVED, "B0NEWPAGE1"), System.currentTimeMillis() + 9, W.MOVED, "B0NEWPAGE1"))
            com.restalker.mobile.core.Stores.linkOver = emptyMap(); s.writeFile(com.restalker.mobile.core.Stores.LINKS_FILE, "{}"); s.writeFile(W.DONE_FILE, "{}")
            runCatching { compose.onNodeWithTag("warn-close").performClick() }
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("warn-chip").fetchSemanticsNodes().isEmpty() }
        } finally {
            com.restalker.mobile.core.Warnings.clear(s, "all")
            before.forEach { com.restalker.mobile.core.Warnings.add(s, it.asin, it.product, it.text, it.at) }
            s.products().filter { it.asin == "B0TEST5001" }.forEach { s.remove(it.id) }; RkApp.changed()
        }
    }

    /** 1.1.14 (owner, 2026-12-03: "a search bar ... a drop down list as the user is typing. Selecting an item would take you directly
     *  to the product page"). */
    @Test fun t51_search_drops_down_and_opens_the_product() {
        val s = RkApp.store()
        try {
            listOf("B0TEST5101" to "The Hobbit Collector Booster Box", "B0TEST5102" to "The Hobbit Gift Bundle", "B0TEST5103" to "Star Trek Beam Me Up Bundle",
                "B0TEST5104" to "Reality Fracture Collector Booster Box", "B0TEST5105" to "Edge of Eternities Collector Booster Box").forEach { (a, n) -> s.add(prod(a, n, "2026", n.substringBefore(" Collector").substringBefore(" Gift").substringBefore(" Beam"))) }
            RkApp.changed()
            compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
            compose.onNodeWithTag("list").performScrollToNode(hasTestTag("search"))
            assertTrue("nothing typed: no list", compose.onAllNodesWithTag("search-list").fetchSemanticsNodes().isEmpty())
            compose.onNodeWithTag("search").performTextInput("hob")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("search-list").fetchSemanticsNodes().isNotEmpty() }
            assertTrue("both Hobbit products drop down", compose.onAllNodesWithTag("search-hit-B0TEST5101").fetchSemanticsNodes().size == 1 && compose.onAllNodesWithTag("search-hit-B0TEST5102").fetchSemanticsNodes().size == 1)
            assertTrue("... and nothing else", compose.onAllNodesWithTag("search-hit-B0TEST5103").fetchSemanticsNodes().isEmpty())
            Thread.sleep(300); shot("t51_search")
            compose.onNodeWithTag("search").performTextInput(" gift")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("search-hit-B0TEST5101").fetchSemanticsNodes().isEmpty() }
            Thread.sleep(600); compose.waitForIdle()
            runCatching { compose.onNodeWithTag("list").performScrollToNode(hasTestTag("search-hit-B0TEST5102")) }; compose.waitForIdle()
            compose.onNodeWithTag("search-hit-B0TEST5102").assertIsDisplayed()                      // (1.1.19: what was found is in sight - not under the keyboard or below the edge)
            compose.onNodeWithTag("search-hit-B0TEST5102").performClick()
            try { compose.waitUntil(8_000) { compose.onAllNodesWithText("The Hobbit Gift Bundle", substring = true).fetchSemanticsNodes().isNotEmpty() && compose.onAllNodesWithTag("search").fetchSemanticsNodes().isEmpty() } }
            catch (e: Throwable) {
                throw AssertionError("t51: the product's name shown ${compose.onAllNodesWithText("The Hobbit Gift Bundle", substring = true).fetchSemanticsNodes().size}, search field ${compose.onAllNodesWithTag("search").fetchSemanticsNodes().size}, " +
                    "product screen ${compose.onAllNodesWithTag("product-screen").fetchSemanticsNodes().size}, hits ${compose.onAllNodesWithTag("search-hit-B0TEST5102").fetchSemanticsNodes().size}, list ${compose.onAllNodesWithTag("list").fetchSemanticsNodes().size}, " +
                    "warnings window ${compose.onAllNodesWithTag("warn-list").fetchSemanticsNodes().size}, link window ${compose.onAllNodesWithTag("link-box").fetchSemanticsNodes().size}", e)
            }
            androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack(); compose.waitForIdle()
            compose.onNodeWithTag("list").performScrollToNode(hasTestTag("search"))
            compose.onNodeWithTag("search").performTextInput("zzzz")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("search-none").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("search-clear").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("search-list").fetchSemanticsNodes().isEmpty() }
        } finally { s.products().filter { it.asin.startsWith("B0TEST51") }.forEach { s.remove(it.id) }; RkApp.changed() }
    }

    /** 1.1.14 (owner: "an optional update push to add new products as they come out"): the central list grew - the Watch page offers
     *  the new ones; Add brings them in without a cap, not watched; nothing is offered twice. */
    @Test fun t52_new_products_are_offered_and_added() {
        val s = RkApp.store()
        fun list(vararg a: Pair<String, String>) = com.restalker.mobile.core.MiniJson.write(mapOf("products" to a.map { mapOf("a" to it.first, "n" to it.second, "k" to "box", "gy" to "2027", "gs" to "New Set") }))
        try {
            s.writeFile(com.restalker.mobile.core.Catalog.SEEN_FILE, com.restalker.mobile.core.MiniJson.write(mapOf("a" to listOf("B0TEST5200"))))
            com.restalker.mobile.core.Catalog.dismiss(s); RkApp.changed()
            compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
            assertTrue("nothing new: no offer", compose.onAllNodesWithTag("new-chip").fetchSemanticsNodes().isEmpty())
            com.restalker.mobile.core.Catalog.news(list("B0TEST5200" to "Old Box", "B0TEST5201" to "New Set Collector Booster Box", "B0TEST5202" to "New Set Gift Bundle"), s); RkApp.changed()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("new-chip").fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(300); shot("t52_new_chip")
            compose.onNodeWithTag("new-chip").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("new-list").fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(300); shot("t52_new_list")
            compose.onNodeWithTag("new-item-B0TEST5202").performClick()                     // (unticked: only the box is wanted)
            compose.onNodeWithTag("new-add").performClick()
            compose.waitUntil(5_000) { s.products().any { it.asin == "B0TEST5201" } }
            val p = s.products().first { it.asin == "B0TEST5201" }
            assertTrue("added without a cap, not watched, not set to Buy", p.cap == 0.0 && !p.watch && !p.buy)
            assertTrue("the one that was unticked is not added", s.products().none { it.asin == "B0TEST5202" })
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("new-chip").fetchSemanticsNodes().isEmpty() }
        } finally {
            s.products().filter { it.asin.startsWith("B0TEST52") }.forEach { s.remove(it.id) }
            com.restalker.mobile.core.Catalog.dismiss(s); RkApp.changed()
        }
    }

    @Test fun t44_privacy_and_updates_row() {
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("about")
        compose.onNodeWithTag("privacy").performScrollTo().assertIsDisplayed()
        assertTrue("the privacy policy row", compose.onAllNodesWithText("Privacy policy").fetchSemanticsNodes().isNotEmpty())
        Thread.sleep(300); shot("t44_privacy")
        sec("amazon")
        if (BuildConfig.PLAY) assertTrue("no Updates row in the Google Play edition (1.1.19)", compose.onAllNodesWithTag("autoupdate").fetchSemanticsNodes().isEmpty())
        else compose.onNodeWithTag("autoupdate").performScrollTo().assertIsDisplayed()
        assertTrue("the update row says what this edition does", BuildConfig.PLAY || compose.onAllNodesWithText("Update by itself", substring = true)
            .fetchSemanticsNodes().isNotEmpty())
        Thread.sleep(300); shot("t44_updates")
    }

    /** 1.1.1 (owner, 2026-11-23: "i want to be able to save and reload all my data when i download the new app from the play store"):
     *  Settings, Help and about, Your data. Save writes one file; a wrong file is refused in plain words and changes nothing; the saved
     *  file comes back after a question (Cancel loads nothing), and the app restarts. (Android's file chooser is another app's screen:
     *  the test hands the file over itself, and tries Android's own file access apart.) */
    @Test fun t48_save_my_data_and_load_it_back() {
        val dm = com.restalker.mobile.ui.DataMove
        val s = RkApp.store(); val f = java.io.File(ctx.cacheDir, "rk-data-test.json"); f.delete()
        val f2 = java.io.File(ctx.cacheDir, "rk-data-test2.json"); f2.delete()
        var restarts = 0
        dm.testFile = f; dm.testRestart = { restarts++ }
        fun shown(tag: String) = compose.waitUntil(8_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        try {
            s.products().forEach { s.remove(it.id) }
            s.setSettings { it.copy(watching = false, intervalSec = 120) }
            s.add(prod("B0TEST0946", "Saved Collector Booster Box", "2026", "Saved Set").copy(cap = 123.0))
            compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
            sec("about")
            compose.onNodeWithTag("data-load").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("data-save").performScrollTo().assertIsDisplayed()
            Thread.sleep(300); shot("t48_your_data")
            compose.onNodeWithTag("data-save").performClick(); compose.waitForIdle(); shown("data-msg")
            assertTrue("the file was written", f.length() > 50 && f.readText().contains("B0TEST0946"))
            assertTrue("it says what the file holds", compose.onAllNodesWithText("keep it to yourself", substring = true).fetchSemanticsNodes().isNotEmpty())
            Thread.sleep(300); shot("t48_saved")
            compose.onNodeWithTag("data-ok").performClick(); compose.waitForIdle()
            // what is on the device changes ...
            s.products().forEach { s.remove(it.id) }
            s.add(prod("B0TEST0947", "Another Bundle")); s.setSettings { it.copy(intervalSec = 300) }
            // ... a wrong file is refused, and nothing changes
            val good = f.readText(); f.writeText("hello")
            compose.onNodeWithTag("data-load").performScrollTo().performClick(); compose.waitForIdle(); shown("data-msg")
            assertTrue("a wrong file is refused in plain words", compose.onAllNodesWithText("not a file saved by Restalker", substring = true).fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithTag("data-ok").performClick(); compose.waitForIdle()
            assertTrue("a refused file changes nothing", s.products().single().asin == "B0TEST0947" && s.settings().intervalSec == 300 && restarts == 0)
            // ... the saved file asks first; Cancel loads nothing
            f.writeText(good)
            compose.onNodeWithTag("data-load").performScrollTo().performClick(); compose.waitForIdle(); shown("data-summary")
            assertTrue("the question says what is in the file", compose.onAllNodesWithText("1 product, ", substring = true).fetchSemanticsNodes().isNotEmpty())
            Thread.sleep(300); shot("t48_load_question")
            compose.onNodeWithTag("data-cancel").performClick(); compose.waitForIdle()
            assertTrue("Cancel loads nothing", s.products().single().asin == "B0TEST0947" && restarts == 0)
            // ... "Load it" brings everything back and restarts the app
            compose.onNodeWithTag("data-load").performScrollTo().performClick(); compose.waitForIdle(); shown("data-confirm")
            compose.onNodeWithTag("data-confirm").performClick(); compose.waitForIdle()
            compose.waitUntil(8_000) { restarts == 1 }
            val p = s.products().single()
            assertTrue("the product and its cap are back", p.asin == "B0TEST0946" && p.cap == 123.0 && p.name == "Saved Collector Booster Box")
            assertTrue("the settings are back, watching is off", s.settings().intervalSec == 120 && !s.settings().watching)
            assertTrue("Activity says it", s.log().any { it.contains("Saved data loaded (1 product") })
            // Android's own file access (what its file chooser hands the app)
            val said = dm.saveTo(ctx, android.net.Uri.fromFile(f2))
            assertTrue("written through Android's file access: $said", said.startsWith("Saved") && f2.length() > 50)
            val info = dm.readFrom(ctx, android.net.Uri.fromFile(f2))
            assertTrue("read back through it: ${info.why}", info.ok && info.sameDevice && info.products == 1)
            assertTrue("a file that is not there is told, not a crash", !dm.readFrom(ctx, android.net.Uri.fromFile(java.io.File(ctx.cacheDir, "rk-none.json"))).ok)
            // Activity goes on as before after a load: the next restock is its own entry
            s.log("Saved Collector Booster Box: in stock at \$111.00 - buying it now."); s.log("Saved Collector Booster Box: CHECKOUT started (\$111.00, cap \$123.00)")
            compose.onNodeWithTag("tab2").performClick(); compose.waitForIdle()
            assertTrue("Activity after a load - it has: " + com.restalker.mobile.core.ActivityLog.events(s.log().filter { com.restalker.mobile.core.ActivityLog.important(it) }).take(4).joinToString(" || ") { it.time + " " + it.text },
                compose.onAllNodesWithText("In stock \$111.00 → checkout", substring = true).fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
        } finally { dm.testFile = null; dm.testRestart = null; f.delete(); f2.delete() }
    }

    /** 1.1.0 (owner, 2026-11-22: "throttle the system based on battery life ... This should be a default setting but allowed to be
     *  changed by the user manually"): "Save battery when low" is on by default and can be switched off and on in Settings. */
    @Test fun t47_save_battery_switch_on_by_default_and_switchable() {
        val s = RkApp.store()
        s.setSettings { it.copy(batterySave = true) }
        assertTrue("on by default", com.restalker.mobile.core.Settings().batterySave)
        compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
        sec("amazon")
        compose.onNodeWithTag("battsave").performScrollTo().assertIsDisplayed()
        Thread.sleep(300); shot("t47_battery_switch")
        compose.onNodeWithTag("battsave").performScrollTo().performClick()
        compose.waitUntil(3_000) { !s.settings().batterySave }
        compose.onNodeWithTag("battsave").performScrollTo().performClick()
        compose.waitUntil(3_000) { s.settings().batterySave }
        compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
    }

    /** 1.0.8 (owner: "I also have been unable to clear the 'bought' message on products. When I rearm something, it automatically
     *  switches back to just watching"): Re-arm clears the Bought note AND turns Buy on; Buy switched on for a bought product re-arms it. */
    @Test fun t46_rearm_turns_buy_on_and_clears_bought() {
        val s = RkApp.store()
        s.products().forEach { s.remove(it.id) }
        s.add(prod("B0TEST0901", "Rearm Collector Booster Box", "2026", "Rearm").copy(purchased = true, attempted = true, buy = false,
            orderNumber = "111-0000000-0000000", status = "BOUGHT"))
        compose.waitForIdle()
        toList(hasTestTag("product-B0TEST0901"))
        compose.onNodeWithTag("product-B0TEST0901").performClick(); compose.waitForIdle(); Thread.sleep(600)
        compose.onNodeWithTag("rearm-B0TEST0901").performScrollTo().assertIsDisplayed()
        Thread.sleep(300); shot("t46_bought")
        compose.onNodeWithTag("rearm-B0TEST0901").performClick()
        compose.waitUntil(5_000) { p("B0TEST0901").let { !it.purchased && it.buy } }
        p("B0TEST0901").let { assertTrue("re-armed: not bought, Buy on, watched", !it.attempted && it.orderNumber == null && it.watch) }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("rearm-B0TEST0901").fetchSemanticsNodes().isEmpty() }
        Thread.sleep(300); shot("t46_rearmed")
        // bought again, then the Buy switch (not Re-arm) is turned on: re-armed too
        s.update("idB0TEST0901") { it.copy(purchased = true, attempted = true, buy = false, orderNumber = "111-0000000-0000001") }
        compose.waitForIdle(); Thread.sleep(400)
        compose.onNodeWithTag("buy-B0TEST0901").performScrollTo().performClick()
        compose.waitUntil(5_000) { p("B0TEST0901").let { !it.purchased && !it.attempted && it.buy } }
        compose.onNodeWithTag("back").performClick(); compose.waitForIdle()
        s.products().forEach { s.remove(it.id) }
    }

    /** 1.0.7, the Google Play edition only (the store's rule: say what is sent and ask first): the Watch page asks once whether problem
     *  reports may be sent by themselves; nothing is sent by itself before the answer; the answer is kept and the question is gone. */
    @Test fun t45_play_asks_before_sending_reports() {
        org.junit.Assume.assumeTrue("the Google Play edition only", BuildConfig.PLAY)
        val s = RkApp.store()
        s.setSettings { it.copy(reportAsked = false, autoReport = true, reportAt = 0) }
        compose.onNodeWithTag("tab0").performClick(); compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("report-ask").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("report-ask"))
        assertTrue("it says what a report holds", compose.onAllNodesWithText("no name, address, password or card", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals("nothing is sent by itself before the answer", false, Reporter.auto(ctx, "t45 before the answer"))
        Thread.sleep(300); shot("t45_report_question")
        compose.onNodeWithTag("report-no").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("report-ask").fetchSemanticsNodes().isEmpty() }
        assertEquals(true, s.settings().reportAsked); assertEquals(false, s.settings().autoReport)
        // asked again (a new install): Yes switches them on
        s.setSettings { it.copy(reportAsked = false, autoReport = false) }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("report-ask").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("report-ask"))
        compose.onNodeWithTag("report-yes").performClick()
        compose.waitUntil(5_000) { !s.settings().let { !it.reportAsked || !it.autoReport } }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("report-ask").fetchSemanticsNodes().isEmpty() }
    }

    /** 1.1.3 (owner, 2026-11-24): Getting started folds to one line and stays folded, says what each step is for and links the guide;
     *  Watch all / Buy all for a group - Buy asks for the caps of the products that have none; stopping to watch all asks first. */
    /** Scrolls the list to [tag] and taps it - again when the list moved meanwhile (a row above it grew or shrank while it settled). */
    // (1.1.14: with big text on a small screen "scroll to" stops as soon as a row's first pixels show - a tap in its middle then
    //  lands under the bottom bar and does nothing: the list is moved on until the whole row is inside the list)
    private fun clear(tag: String) {
        try {
            val list = compose.onNodeWithTag("list").fetchSemanticsNode().boundsInRoot
            val n = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            val full = n.positionInRoot.y + n.size.height
            val over = full - (list.bottom - 24f)
            if (over > 0f) {
                compose.onNodeWithTag("list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, over) }
                compose.waitForIdle()
            }
        } catch (e: Throwable) { }
    }

    // (a switch in a form: tapped until it is on - the keyboard coming up can move the form under the tap)
    private fun switchOn(tag: String) {
        repeat(4) {
            compose.onNodeWithTag(tag).performScrollTo(); compose.waitForIdle()
            compose.onNodeWithTag(tag).performClick(); compose.waitForIdle()
            val on = try { compose.onNodeWithTag(tag).assertIsOn(); true } catch (e: AssertionError) { false }
            if (on) return
            Thread.sleep(600); compose.waitForIdle()
        }
        compose.onNodeWithTag(tag).assertIsOn()
    }

    private fun tapInList(tag: String) {
        var last: AssertionError? = null
        repeat(4) {
            try {
                toList(hasTestTag(tag)); compose.waitForIdle()
                clear(tag)
                compose.onNodeWithTag(tag, useUnmergedTree = true).performClick(); compose.waitForIdle(); return
            } catch (e: AssertionError) { last = e; Thread.sleep(800); compose.waitForIdle() }
        }
        throw last!!
    }

    @Test fun t49_setup_folds_and_watch_all_buy_all() {
        val s = RkApp.store()
        val before = kept(s)
        try {
            s.products().forEach { s.remove(it.id) }
            s.setSettings { com.restalker.mobile.core.Settings() }
            com.restalker.mobile.Trackers.skip()                  // (1.1.9: the sixth step put away - "Not now" - so the card is as tall as it was for the rows below)
            compose.waitForIdle()
            compose.onNodeWithTag("setup").assertIsDisplayed()
            compose.onNodeWithTag("setup-how", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("setup-guide", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("setup-count", useUnmergedTree = true).assertTextContains("of 5 done", substring = true)
            compose.onNodeWithTag("setup-fold", useUnmergedTree = true).performClick()
            compose.waitUntil(3_000) { compose.onAllNodesWithTag("setup-how", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
            assertEquals("the folded card is remembered", true, s.settings().setupFolded)
            compose.onNodeWithTag("setup").assertIsDisplayed()
            shot("t49_setup_folded")
            compose.onNodeWithTag("setup-fold", useUnmergedTree = true).performClick()
            compose.waitUntil(3_000) { compose.onAllNodesWithTag("setup-how", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(false, s.settings().setupFolded)
            // one group of three products, none watched; one has a cap (a year no other test uses: a group an earlier test folded stays folded)
            s.add(prod("B0TEST4901", "Alpha Collector Booster Box", "2031", "Alpha", price = 100.0).copy(watch = false, cap = 120.0))
            s.add(prod("B0TEST4902", "Alpha Bundle", "2031", "Alpha", price = 50.0).copy(watch = false, cap = 0.0))
            s.add(prod("B0TEST4903", "Beta Bundle", "2031", "Beta", price = 50.0).copy(watch = false, cap = 0.0))
            compose.waitForIdle()
            tapInList("all-2031-watch")
            compose.waitUntil(3_000) { s.products().all { it.watch } }
            shot("t49_watch_all")
            // Buy all: the one with a cap is set at once, the caps of the other two are asked for
            tapInList("all-2031-buy")
            compose.waitUntil(3_000) { s.product("idB0TEST4901")?.buy == true }
            compose.waitUntil(3_000) { compose.onAllNodesWithTag("allcap-B0TEST4902", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals("no cap, no Buy", false, s.product("idB0TEST4902")?.buy)
            shot("t49_buy_all_caps")
            compose.onNodeWithTag("allcap-B0TEST4902", useUnmergedTree = true).performTextInput("64.50")
            compose.onNodeWithTag("allcap-save", useUnmergedTree = true).performClick()
            compose.waitUntil(3_000) { s.product("idB0TEST4902")?.buy == true }
            assertEquals(64.5, s.product("idB0TEST4902")!!.cap, 0.001)
            assertEquals("left empty: stays on Watch only", false, s.product("idB0TEST4903")?.buy)
            assertEquals(0.0, s.product("idB0TEST4903")!!.cap, 0.001)
            // Watch all again (all are watched): it asks before it stops watching them
            tapInList("all-2031-watch")
            compose.waitUntil(3_000) { compose.onAllNodesWithTag("all-unwatch-yes", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals("nothing changes before the answer", true, s.products().all { it.watch })
            compose.onNodeWithTag("all-unwatch-yes", useUnmergedTree = true).performClick()
            compose.waitUntil(3_000) { s.products().none { it.watch } }
            assertEquals("Buy goes off with Watch", true, s.products().none { it.buy })
            assertEquals("the caps are kept", 64.5, s.product("idB0TEST4902")!!.cap, 0.001)
        } finally { s.restore(before) }
    }

    /** 1.1.16 (owed from 1.1.15, owner 2026-12-04: "phone alerts are still not sending the user directly to the needed area of the
     *  app"): each kind of message is really shown, its OWN tap target is fired (what a finger on the message does), and the app must
     *  then be showing that message's place - the product, Bought, Activity, Linked devices, the trackers' part of Settings. */
    @Test fun t53_a_tapped_message_opens_its_place() {
        val s = RkApp.store(); val before = kept(s)
        val firstIntent = compose.activity.intent
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) try { InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(ctx.packageName, android.Manifest.permission.POST_NOTIFICATIONS) } catch (e: Throwable) { }
            s.products().forEach { s.remove(it.id) }
            s.setSettings { it.copy(nBuy = true, nNeed = true, nRestock = true) }
            s.add(com.restalker.mobile.core.Product(id = "tap1", asin = "B0TAPTEST1", name = "Tap Test Collector Booster Box", cap = 100.0, watch = true, buy = false))
            val pr = s.product("tap1")!!
            fun tap(what: String, find: (android.service.notification.StatusBarNotification) -> Boolean) {
                var n: android.service.notification.StatusBarNotification? = null
                val end = System.currentTimeMillis() + 10_000
                while (n == null && System.currentTimeMillis() < end) { n = nm.activeNotifications.firstOrNull(find); if (n == null) Thread.sleep(200) }
                assertTrue("the message is shown: $what (shown now: ${nm.activeNotifications.map { it.notification?.extras?.getCharSequence("android.title") }})", n != null)
                val pi = n!!.notification.contentIntent
                assertTrue("the message has a tap target: $what", pi != null)
                val o = android.app.ActivityOptions.makeBasic()
                if (android.os.Build.VERSION.SDK_INT >= 34) o.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(ctx, 0, null, null, null, null, o.toBundle())
                nm.cancel(n.id)
                compose.waitForIdle()
            }
            fun title(n: android.service.notification.StatusBarNotification) = n.notification?.extras?.getCharSequence("android.title")?.toString() ?: ""
            fun shown(tagName: String, what: String) {
                try { compose.waitUntil(10_000) { try { compose.onNodeWithTag(tagName).assertIsDisplayed(); true } catch (e: AssertionError) { false } } }
                catch (e: Throwable) { shot("fail_t53_$tagName"); throw AssertionError("after the tap on \"$what\" the app is not showing its place ($tagName)", e) }
            }
            val no = Notifier(ctx)
            // a restock: the product's own page
            no.restock(pr, 99.0); tap("restock") { it.id == Notifier.idFor("r", pr.id) }
            shown("product-screen", "restock"); shot("t53_product")
            compose.onNodeWithTag("back").performClick(); compose.waitForIdle()
            // a purchase: Bought
            no.bought(pr, 99.0, "111-0000000-0000001", true); tap("bought") { it.id == Notifier.idFor("b", pr.id) }
            shown("bought", "bought")
            // a notice from Restalker: Activity
            Notifier.notice(ctx, 777L, "Tap test", "A notice."); tap("notice") { it.id == Notifier.idFor("n", "777") }
            shown("log", "notice")
            // "your PC went silent": Linked devices, opened
            Notifier.pcSilent(ctx, "Your PC went silent", "Tap test."); tap("pc silent") { it.id == Notifier.idFor("pc", "silent") }
            shown("secb-desk", "pc silent"); shot("t53_devices")
            // the trackers: their part of Settings, opened
            no.needYou("Tracker alerts are not being heard", "Tap test.", null); tap("trackers") { title(it) == "Tracker alerts are not being heard" }
            shown("secb-about", "trackers")
            // a product that needs you (no page of its own): the product
            no.needYou("Not bought - no cap", "Tap test.", pr); tap("needs you, a product") { title(it) == "Not bought - no cap" }
            shown("product-screen", "needs you, a product")
            compose.onNodeWithTag("back").performClick(); compose.waitForIdle()
            // ... and every tap led into the ONE screen of the app that was open - no second copy of it on top
            Thread.sleep(1_000); InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val copies = ArrayList<String>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                for (stg in androidx.test.runner.lifecycle.Stage.values()) for (a in androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stg))
                    if (stg != androidx.test.runner.lifecycle.Stage.DESTROYED) copies.add("${a.javaClass.simpleName}@${Integer.toHexString(System.identityHashCode(a))}:$stg")
            }
            assertTrue("one copy of the app's screen, in front: $copies", copies.size == 1 && copies[0].startsWith("MainActivity") && copies[0].endsWith("RESUMED"))
        } finally {
            s.restore(before)
            try { nm.activeNotifications.filter { it.id != Notifier.ONGOING_ID }.forEach { nm.cancel(it.id) } } catch (e: Throwable) { }
            // (found by this test's first two runs: a tapped message hands the app's screen a new "intent", and the app keeps it as
            //  Android asks - after that the test library no longer recognises the screen as the one it opened and waits in vain for
            //  it to close ("never becomes DESTROYED, last = PAUSED"). The screen itself closes normally; the test puts the first
            //  intent back so that the library sees it.)
            try { InstrumentationRegistry.getInstrumentation().runOnMainSync { compose.activity.intent = firstIntent } } catch (e: Throwable) { }
            // (whatever else was opened is closed again, so that the test's own screen can be put away)
            try { InstrumentationRegistry.getInstrumentation().runOnMainSync {
                for (stg in androidx.test.runner.lifecycle.Stage.values()) for (a in androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stg))
                    if (a !== compose.activity && stg != androidx.test.runner.lifecycle.Stage.DESTROYED) a.finish() } } catch (e: Throwable) { }
        }
    }

    /** 1.1.16 (owner, 2026-12-06): a muted product carries a small star; a product watched without a cap carries the "no cap - no
     *  alerts" sign until it is cleared; for sale over the cap is shown as IN STOCK, over the cap; Mute is a switch on the product's
     *  page; the data limit has its three choices in Settings. */
    @Test fun t54_mute_the_no_cap_sign_over_cap_is_in_stock_and_the_data_limit() {
        val s = RkApp.store(); val before = kept(s)
        fun has(t: String) = compose.onAllNodesWithText(t, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        try {
            s.products().forEach { s.remove(it.id) }
            val now = System.currentTimeMillis()
            s.add(com.restalker.mobile.core.Product(id = "m1", asin = "B0MUTE0001", name = "Muted Collector Booster Box", cap = 100.0, watch = true, muted = true, lastCheck = now, status = "out of stock"))
            s.add(com.restalker.mobile.core.Product(id = "n1", asin = "B0NOCAP101", name = "No Cap Collector Booster Box", cap = 0.0, watch = true, lastCheck = now, overCap = true, price = 499.0, status = "in stock - no cap set (\$499.00)"))
            s.add(com.restalker.mobile.core.Product(id = "o1", asin = "B0OVER0001", name = "Over Cap Collector Booster Box", cap = 100.0, watch = true, lastCheck = now, overCap = true, price = 150.0, status = "for sale over your cap (\$150.00)"))
            com.restalker.mobile.core.Warnings.add(s, "B0NOCAP101", "No Cap Collector Booster Box", com.restalker.mobile.core.Warnings.words(com.restalker.mobile.core.Warnings.NOCAP, ""), now, com.restalker.mobile.core.Warnings.NOCAP, "")
            RkApp.changed(); compose.waitForIdle()
            toList(hasTestTag("product-B0MUTE0001"))
            compose.onNodeWithTag("muted-B0MUTE0001", useUnmergedTree = true).assertIsDisplayed()
            assertTrue("a muted product says so", has("Muted - no alerts"))
            toList(hasTestTag("product-B0NOCAP101"))
            assertTrue("the no-cap sign is on the card", has("⚠ no cap"))
            assertTrue("without a cap: in stock, with its price", has("In stock · \$499.00"))
            assertTrue("... and it says no alerts", has("No alerts (no cap)"))
            toList(hasTestTag("product-B0OVER0001"))
            assertTrue("over the cap is IN STOCK, over the cap", has("In stock, over cap · \$150.00"))
            shot("t54_cards")
            // the sign is cleared: gone from the card (the product is still watched without a cap)
            com.restalker.mobile.core.Warnings.clear(s, "all"); RkApp.changed(); compose.waitForIdle()
            toList(hasTestTag("product-B0NOCAP101"))
            compose.waitUntil(5_000) { !has("⚠ no cap") }
            // Mute is a switch on the product's page
            compose.onNodeWithTag("product-B0NOCAP101").performClick(); compose.waitForIdle()
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("product-screen").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("mute-B0NOCAP101").performScrollTo().performClick(); compose.waitForIdle()
            compose.waitUntil(5_000) { s.product("n1")?.muted == true }
            shot("t54_mute")
            // 1.1.17 (the owner, 2026-12-09): the rows' own names, no lines of explanation under them
            for (words in listOf("Set to buy", "Watch this product", "Mute this product", "How many", "(separate orders)"))
                assertTrue("the product page says: $words", compose.onAllNodesWithText(words, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            for (words in listOf("One order, at or under your cap", "Looked at all day", "No restock or price-drop message for this product", "What was last seen there"))
                assertTrue("no longer on the product page: $words", compose.onAllNodesWithText(words, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
            compose.onNodeWithTag("mute-B0NOCAP101").performScrollTo().performClick(); compose.waitForIdle()
            compose.waitUntil(5_000) { s.product("n1")?.muted == false }
            compose.onNodeWithTag("back").performScrollTo().performClick(); compose.waitForIdle()      // (with big text the page's top is scrolled away by now)
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("tab3").fetchSemanticsNodes().isNotEmpty() }
            // the data limit: three choices, Normal to begin with
            assertEquals("normal", s.settings().dataTier)
            compose.onNodeWithTag("tab3").performClick(); compose.waitForIdle()
            sec("phone")
            compose.onNodeWithTag("data-low").performScrollTo().performClick(); compose.waitForIdle()
            compose.waitUntil(5_000) { s.settings().dataTier == "low" }
            compose.onNodeWithTag("data-high").performScrollTo().performClick(); compose.waitForIdle()
            compose.waitUntil(5_000) { s.settings().dataTier == "high" }
            compose.onNodeWithTag("data-used").performScrollTo().assertIsDisplayed()
            shot("t54_data_limit")
            compose.onNodeWithTag("data-normal").performScrollTo().performClick(); compose.waitForIdle()
            compose.waitUntil(5_000) { s.settings().dataTier == "normal" }
        } finally { s.restore(before) }
    }
}
