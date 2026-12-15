package com.restalker.mobile.core

import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/** The app's browser, as the engine sees it. The Android side runs it on the main thread; the engine waits for the answers. */
interface Page {
    /** Opens the address and waits until the page has loaded and the Amazon part is in it. */
    fun goto(url: String, timeoutMs: Long = 35_000): Boolean
    /** 1.1.5: opens the address and comes back as soon as the NEW page exists and the Amazon part is in it - while the page is still
     *  arriving. The answers of [ask] then say how far the page is ("ready"). A browser that cannot do this waits for the whole page. */
    fun open(url: String, timeoutMs: Long = 35_000): Boolean = goto(url, timeoutMs)
    /** Asks the Amazon part (amz_part.js) a question; keeps trying while a page is changing. null = no answer in time. */
    fun ask(msg: Map<String, Any?>, timeoutMs: Long = 8_000): Map<String, Any?>?
    fun images(on: Boolean)
    /** 1.1.8: the look has its answer - whatever the page would still download is not needed (see Engine.openAndRead). */
    fun stop() {}
    /** 1.1.9: this page can fetch a small answer from Amazon without opening a page (the light look - core/ListLook.kt). */
    fun canPeek(): Boolean = false
    /** 1.1.9: Amazon's list of all offers at [url], read inside the app's browser -> the page part's answer (ListLook.read), null = cannot. */
    fun peek(url: String, timeoutMs: Long = 12_000): Map<String, Any?>? = null
    /** 1.1.16: the same question, but the answer is received only until an offer over [stopCap] has arrived (0 = until the first
     *  offer after the featured one; < 0 = the whole answer) - core/ListLook.early. A page that cannot do that asks as before. */
    fun peekEarly(url: String, timeoutMs: Long = 12_000, stopCap: Double = -1.0): Map<String, Any?>? = peek(url, timeoutMs)
    /** 1.1.18: the small answers are asked for WITHOUT this browser's own session at the site (a browser that cannot keep a
     *  watching identity of its own carries on this way when Amazon refuses it). A page that cannot do that ignores it. */
    fun sessionless(on: Boolean) {}
    /** The pages opened since the last call (their paths), then forgotten. Used to see that Amazon showed its sign-in page. */
    fun visited(): List<String> = emptyList()
    /** 1.1.11 (the other stores): a request that PRESSES something on the page is put exactly ONCE - never again when no answer
     *  comes (the page may have moved on because of that very press; asked again on the next page it would press there).
     *  null = no answer came. */
    fun askOnce(msg: Map<String, Any?>, timeoutMs: Long = 8_000): Map<String, Any?>? = ask(msg, timeoutMs)
    /** 1.1.11: the address of the page that is open now ("" = not known). */
    fun url(): String = ""
    /** 1.1.14: how this page presents itself to a site from the next page on - "tablet" (what the device is: Chrome on Android, asking
     *  for the wide pages) or "desktop" (a Windows PC, as until 1.1.13). A browser that cannot change it ignores this. */
    fun face(f: String) {}
    /** 1.1.14: a few plain facts of the page that is open, for the report when a read failed (its address without what follows "?",
     *  its title, how much text it has, whether the page part is in it). "" = not known. */
    fun facts(): String = ""
    /** 1.1.14: while [f] says true, a page that is being waited for is given up at once ([open] / [ask] come back without an answer) -
     *  so that a restock alert never waits behind a routine look at another store. null = never. */
    fun yieldIf(f: (() -> Boolean)?) {}
    /** 1.1.14 (core/StoreLight.kt): asks [url] for its text from inside the small page [base] of the same site (the site's own
     *  address and cookies; nothing is drawn) -> (the answer's number, its text); null = this browser cannot, or no answer. */
    fun fetchText(base: String, url: String, timeoutMs: Long = 10_000): Pair<Int, String>? = null
    /** 2.0 (owner: "The app does seem to use the battery fairly quickly"): nothing to look at for a while - the page is closed and its
     *  scripts stop (an Amazon page keeps running its own scripts while it is open). The next goto wakes it. */
    fun rest() {}
    /** 1.1.15: like [fetchText], but the request POSTS [json] (Best Buy's own "add to cart" request - what its Add to Cart button
     *  sends). Put exactly once; null = this browser cannot, or no answer came. */
    fun postJson(base: String, url: String, json: String, timeoutMs: Long = 12_000): Pair<Int, String>? = null
    /** 1.1.15: this browser's own cookies for [url] as one "a=b; c=d" line ("" = none / not known) - only to read the PLACE (store
     *  and zip) Target's own pages use, which Target's quick check must name (StoreLight.targetPlace). Never logged, never sent on. */
    fun cookies(url: String): String = ""
}

/** Messages to you (the Android side shows them as notifications with buttons). */
interface Alerts {
    fun restock(p: Product, price: Double?)
    fun bought(p: Product, price: Double?, order: String?, verified: Boolean)
    fun needYou(title: String, text: String, p: Product? = null)
    /** 1.1.14 (owner, 2026-12-03: "a link should take me directly to the page (not just open the app and force me to navigate
     *  manually)"): a message that needs you AT A PAGE - tapping it opens [url] in the app's browser. */
    fun needYouAt(title: String, text: String, p: Product?, url: String) = needYou(title, text, p)
    fun practice(p: Product, text: String)
    fun status(text: String)
    /** 1.1.11: a restock at another store - its name, the price seen there and that store's page. */
    fun restockAt(p: Product, storeName: String, price: Double?, url: String) = restock(p, price)
    /** 1.1.11: bought at another store ([order] = the number the store's confirmation page showed, null when it showed none). */
    fun boughtAt(p: Product, storeName: String, price: Double?, order: String?, ordersUrl: String) = bought(p, price, order, order != null)
    /** Something went wrong (a checkout that did not finish, a message that needs you): the Android side may send a report. */
    fun problem(what: String) {}
    /** 1.1.3: null = a message of this kind can be shown on this device; else why not, in plain words (the Activity then says so
     *  instead of "you were sent a message"). */
    fun cannotShow(kind: String): String? = null
}

interface Clock { fun now(): Long; fun sleep(ms: Long) }
object RealClock : Clock { override fun now() = System.currentTimeMillis(); override fun sleep(ms: Long) = Thread.sleep(ms) }

/** The phone's Restalker: looks at each product in turn and buys it when it is in stock at or under its cap.
 *  The page work and every money check are the desktop's own Amazon checkout (content.js, unchanged); this is a port of the desktop's
 *  driver for it (multibuy.py _try_amazon / _amz_order_check), with the desktop's purchase rules: one purchase per product (the lock is
 *  written BEFORE "Place your order" is allowed), never a robot check answered, practice mode stops before Place your order, and a
 *  bought message only after the order was looked up in your Amazon orders. */
class Engine(private val store: Store, private val page: Page, private val alerts: Alerts, private val clock: Clock = RealClock,
             /** "Wi-Fi" / "mobile" / null (no internet) - the Android side tells; tests give their own. */
             private val network: () -> String? = { "wifi" },
             /** 1.4: linked with the desktop and the desktop is the buyer right now (this phone only stands by). */
             private val desktopBuys: () -> Boolean = { false },
             /** 2.2: another linked phone / tablet is first in line to buy (this one stands by whatever Who buys says). */
             private val otherPhoneBuys: () -> Boolean = { false },
             /** 2.2: who buys on Amazon while linked - "pc" | "phone" | "both" (Settings, Who buys). */
             private val buyerMode: () -> String = { "pc" },
             /** 2.2: the PC's latest checkout news for a product on the fast channel: (started | bought | failed | busy, when ms) or null. */
             private val pcVerdict: (String) -> Pair<String, Long>? = { null },
             /** 2.3 ("pc"): this device takes over when the PC stops. */
             private val failover: () -> Boolean = { true },
             /** 2.3: the PC does not buy on Amazon because another phone / tablet buys there instead. */
             private val pcHanded: () -> Boolean = { false },
             /** 2.6: this phone's own look saw a product come IN STOCK (under or over the cap) - the crowd hears it (asin, price). */
             private val onSighting: (String, Double?) -> Unit = { _, _ -> },
             /** 2.7: the owner's device (no purchase limit) and a product's purchases on every linked device. */
             private val master: () -> Boolean = { true },
             private val boughtOf: (Product) -> Int = { 0 },
             /** 2.14: the bytes this app has received so far (-1 = not known) - for "Data by activity" in the diagnostics. */
             rxBytes: () -> Long = { -1L },
             /** 2.15: every linked device takes part in the shared checkout lock (then they race; the first at Place your order wins). */
             private val raceOn: () -> Boolean = { false },
             /** 2.15: claim the product right before Place your order: true = this device has it, false = another of your devices has it,
              *  null = the lock could not be asked (then the 2.2 rules decide - never two orders). */
             private val raceLock: (String) -> Boolean? = { null },
             /** 2.15: how this device's claimed checkout ended ("bought" keeps the others out for a day; "failed" frees it). */
             private val raceRelease: (String, String) -> Unit = { _, _ -> },
             /** 1.0.4: this device's time zone (the watch hours are times of day on its own clock; the tests give their own). */
             private val zone: () -> java.util.TimeZone = { java.util.TimeZone.getDefault() },
             /** 1.0.9: the linked PC is watching right now (Link.pcWatchesNow). */
             private val pcWatches: () -> Boolean = { false },
             /** 1.1.0: this phone's battery -> (percent or null when unknown, charging). */
             private val battery: () -> Pair<Int?, Boolean> = { null to false },
             /** 1.1.9: this phone's place among your own linked phones that are watching now -> (index, how many) - Turns. */
             private val turn: () -> Pair<Int, Int> = { 0 to 1 },
             /** 1.1.9: this phone saw a product for sale at or under its cap - your own linked devices hear it at once (asin, price). */
             private val onOwn: (String, Double?) -> Unit = { _, _ -> },
             /** 1.1.11: this phone's own look saw a product come IN STOCK at another store - the crowd hears it (asin, store name, price). */
             private val onStoreSighting: (String, String, Double?) -> Unit = { _, _, _ -> },
             /** 1.1.10: the phone's own state for the look times in the report - "screen on" / "screen off" (+ ", phone idle",
              *  ", battery saver on"). Global facts of the device only; "" = not known (the tests). */
             private val deviceState: () -> String = { "" },
             /** 1.1.14 (owner, 2026-12-03: the app had ONE browser page for Amazon, the other stores and your own sign-in - "I can see the
              *  page change and cycle through products"; a store's question landed on an Amazon page, "unknown question"): the other
              *  stores have a page of their own, and so has Amazon's small offers list. null = the one page does it all (the tests). */
             private val storePageIn: Page? = null, private val peekPageIn: Page? = null,
             /** 1.1.15: your linked PC is running and was heard lately - it watches and signals this device within seconds (whoever
              *  buys). Only used to space out this phone's own WHOLE-PAGE looks while Amazon refuses its quick look. */
             private val pcSignals: () -> Boolean = { false },
             /** 1.1.18 (the owner, 2026-12-13: "I expect that you figure out a way to prevent the issue from ever happening. Find another
              *  way"): the WATCHING has a browser identity of its own - not signed in anywhere, its own cookies - as the PC's reader has
              *  always had (the PC: 7,005 questions to Amazon in 110 minutes, not one robot answer). [watchPageIn]: its page for the
              *  routine whole-page looks at Amazon ([storePageIn] and [peekPageIn] live in the same identity); [storeBuyPageIn]: the
              *  SIGNED-IN browser's page for a checkout at another store. null = as before (one browser does it all; the tests).
              *  [renewWatch]: throws the watching identity away and starts a fresh one -> true when that was done. */
             private val watchPageIn: Page? = null, private val storeBuyPageIn: Page? = null,
             private val renewWatch: () -> Boolean = { false }) {
    private val sPage: Page get() = storePageIn ?: page
    private val pPage: Page get() = peekPageIn ?: page
    private val bPage: Page get() = storeBuyPageIn ?: sPage
    /** The page a look at Amazon's product page is made on: the signed-in one, or (a routine look) the watching one. */
    private var lookPg: Page = page
    private var lastPageAny = 0L; private var pageFloorLooks = 0L
    private val stride = HashMap<String, Long>()
    /** 1.1.19: the way Amazon's product page is asked for on a routine look: 0 the watching browser as a tablet, 1 the watching
     *  browser as a desktop, 2 the signed-in browser (as every look until 1.1.17). One step on when Amazon shows its check and no
     *  fresh identity helps; back to the first after AMZ_WAY_BACK_MS. Only the last one's check is told to you. */
    private var amzWay = 0; private var amzWayAt = 0L; private var amzWaySteps = 0L
    // 1.1.18: what happened to the watching identity (for the report)
    private var freshRow = 0; private var freshMade = 0L; private var freshWorked = 0L; private var sessionlessOn = false
    private var robotAnswers = 0L; private var busyAnswers = 0L; private var lastFreshAt = 0L; private var freshPending = false
    fun watchText(): String = "The watching's own identity (1.1.18: not signed in, its own cookies; Amazon refuses it -> a fresh one at once, " +
        "$FRESH_MAX fresh ones refused in a row -> quiet): " + (if (peekPageIn == null) "this device has one browser for everything" else
        "robot answers $robotAnswers, fresh identities made $freshMade, answered again after a fresh one $freshWorked" +
        (if (sessionlessOn) "; asking WITHOUT a session now (this phone's browser part cannot keep a second identity)" else "") +
        "; Amazon said \"busy\" $busyAnswers time(s) (that is what the pace goes by)") +
        "; offers Amazon shows to visitors but not to this account: " + (if (publicOnly.isEmpty()) "none now" else publicOnly.entries.joinToString("; ") { (a, v) ->
            "$a at \$${money(v[0] / 100.0)} since ${stamp(v[1])} (the account's own list asked ${v[3]}x)" }) + "; seen so $publicOnlySeen time(s) in all"
    /** asin -> (price in cents, since, the account's list last asked, how often asked, misses in a row) */
    private val publicOnly = java.util.concurrent.ConcurrentHashMap<String, LongArray>()
    private var publicOnlySeen = 0L
    private fun restAll() { page.rest(); if (storePageIn != null) sPage.rest(); if (peekPageIn != null) pPage.rest()
        if (watchPageIn != null && watchPageIn !== storePageIn) wPage.rest(); if (storeBuyPageIn != null) bPage.rest() }
    private val wPage: Page get() = watchPageIn ?: page
    /** 1.1.14: you have this site open in the app's browser to sign in or to pass its check ("amazon", or a store's key; null = none).
     *  That site's pages are left alone meanwhile - everything else is watched and bought as always. */
    @Volatile var userAt: String? = null
    val meter = DataMeter(rxBytes)
    private val rxNow: () -> Long = rxBytes
    // 1.1.16: the gap this phone keeps between two questions to Amazon (it finds it by itself), and the data limit (core/Pace.kt)
    val pace = AmzPace({ clock.now() }, try { store.readFile("amz_pace.json") } catch (e: Exception) { null })
    private fun paceSave() { try { store.writeFile("amz_pace.json", pace.save()) } catch (e: Exception) { } }
    val budget = DataBudget { clock.now() }
    @Volatile var budgetOn = true                             // (the older tests switch the data limit off)
    private var earlyOffUntil = 0L                            // stopping an answer early is switched off until then (it disagreed with a whole answer)
    private val listN = HashMap<String, Int>()                // each product's quick looks so far (every FULL_EVERY-th takes the whole answer)
    @Volatile private var cutLooks = 0L; @Volatile private var fullLooks = 0L
    sealed class Cmd {
        data class CheckNow(val id: String) : Cmd()
        data class BuyNow(val id: String) : Cmd()          // the "Buy now" button on a restock message: set to buy, then look at once
        data class Practice(val id: String) : Cmd()        // a practice checkout of this product now (stops before Place your order)
        data class PracticeAny(val asin: String) : Cmd()   // 2.0: a practice checkout of ANY Amazon item that is in stock (nothing is bought)
        data class Crowd(val asin: String, val price: Double? = null, /** 1.1.19: a tracker's alert heard by another Restalker - not a sighting */ val tracker: Boolean = false) : Cmd()   // 2.6: another Restalker saw it in stock on Amazon - look now (1.1.9: with the price it saw)
        data class Go(val asin: String) : Cmd()             // 2.2: the PC saw it in stock under the cap (Who buys: phone / both) - look now
        data class Tracker(val asin: String, val name: String, val price: Double? = null, val at: Long = 0) : Cmd()   // 1.1.9: a tracker app on this phone alerted for it - look now
        data class Baseline(val id: String) : Cmd()         // 2.15: the first look when the app starts (prices to set a cap by)
        /** 1.1.11: it was seen in stock at another store (by another Restalker, or by your PC) - this phone looks at that store's page now. */
        data class StoreSeen(val asin: String, val store: String, val price: Double? = null, val by: String = "another Restalker") : Cmd()
        /** 1.1.11: you opened that store in the app's browser (its sign-in, its check): its rest ends - the next look there tells. */
        data class StoreOpened(val key: String) : Cmd()
        object Wake : Cmd()
        object Quit : Cmd()
    }

    private val q = LinkedBlockingDeque<Cmd>()
    @Volatile var pausedFor: String? = null               // e.g. "you are using the browser" - nothing is opened meanwhile
    @Volatile var busyWith: String = "idle"; private set
    /** 1.1.0: the time between two looks at one product right now (the self-check allows for it). */
    @Volatile var paceMs: Long = 0; private set
    /** 1.1.11: true while this device looks at its full pace because it is charging on Wi-Fi (although the PC watches / it stands by). */
    @Volatile var fullPace: Boolean = false; private set
    @Volatile private var quietLook = false              // 2.15: a start-up look at a product that is not watched (nothing said or shared)
    @Volatile private var quit = false
    @Volatile private var overrideDesk: String? = null

    fun send(c: Cmd) { q.offerLast(c) }
    /** Nothing to do and nothing running (the service may close when watching is off). */
    fun idle(): Boolean = q.isEmpty() && busyWith == "idle"

    private fun log(s: String) = store.log(s)
    /** 2.13: a detail for the problem reports only (not shown in Activity). */
    private fun detail(s: String) = store.log(s, quiet = true)
    // 1.1.3 (owner: "every time i get an update, there are several error message indicators on specific products. When i click the
    // product, there is no error visible"): right after the app starts again a page may fail to load once - that is not something that
    // needs you. How many looks in a row could not read each product's page (its red mark shows from the third).
    private val failRun = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun failedInARow(id: String): Int = failRun[id] ?: 0
    // 2.13 (owner: the crowd's "saw it - looking now", "BUYABLE at" and "the linked desktop buys it" lines "seem redundant and could
    // maybe be consolidated"): who tipped this phone off (the crowd / the PC) and whether the look found it newly in stock - so ONE line
    // says it all: "in stock at $89.99 (another Restalker spotted it first) - the linked desktop buys it (this phone stands by)."
    @Volatile private var tipFor: Pair<String, String>? = null
    @Volatile private var freshId: String? = null
    private fun s() = store.settings()
    private fun now() = clock.now()
    /** 1.0.4: inside the watch hours now (always, when none are set). */
    fun inHours(): Boolean = WatchHours.inside(s(), now(), zone())

    /** The engine's own thread runs this until Quit. */
    fun run() {
        detail("Restalker Mobile $APP_VERSION started (Amazon checkout from desktop $ENGINE_FROM).")
        // a checkout that was running when watching last stopped is not running any more (its lock fields stay as they were)
        store.products().filter { it.inProgress }.forEach { p -> store.update(p.id) { it.copy(inProgress = false) } }
        while (!quit) {
            try { step() } catch (e: InterruptedException) { break } catch (e: Exception) { log("! engine problem: ${e.message?.take(160)}"); waitFor(5_000) }
        }
        // (1.1.11: the last lines are written when watching ends - a folder that is gone by then must not end the app with an error.
        //  Seen once on a test phone: the next test had already cleared the folder.)
        try { store.flushLog() } catch (e: Exception) { }
    }

    /** One step: a command, or the next product that is due, or a short wait. Public for the tests. */
    fun step() {
        val c = q.pollFirst()
        if (c != null) { handle(c); return }
        val st = s()
        if (!st.watching) { if (inHours() && firstTurn(network(), true)) return; status("Not watching. Switch Watching on to start."); waitFor(30_000); return }
        // 1.0.4 (owner: "select times of the day to start and stop the watcher automatically"): outside your watch hours nothing is looked
        // at (the page is closed - battery and data); what you start yourself above (Check now, Buy now, a practice) still runs
        if (!inHours()) { restAll(); status("Outside your watch hours - watching starts again at ${WatchHours.label(st.hoursFrom)}"); waitFor(30_000); return }
        pausedFor?.let { status("Paused - $it"); waitFor(2_000); return }
        if (now() < st.cooldownUntil) { status("Amazon asked us to slow down - next look ${secs(st.cooldownUntil - now())}"); waitFor(minOf(st.cooldownUntil - now(), 30_000)); return }
        val net = network()
        if (net == null) { offline(); status("No internet - waiting for it"); waitFor(15_000); return }
        if (st.wifiOnly && net != "wifi") { status("Wi-Fi only is on - waiting for Wi-Fi"); waitFor(30_000); return }
        val watched = store.products().filter { it.watch }
        if (now() - noCapAt >= 60_000L) { noCapAt = now(); try { noCapSigns() } catch (e: Exception) { } }
        // 2.8: pictures are looked for also while no product is switched on (a new phone with the whole central list, nothing watched yet)
        if (watched.isEmpty()) { if (firstTurn(net, false)) return; if (meter.run("pictures") { pictureOnce() }) return; status("Watching, but no product is switched on."); waitFor(30_000); return }
        // 2.2: standing by = the linked PC buys and Who buys is "pc" (with "both" this phone watches at its own pace too)
        val desk = standby()
        if (watched.any { it.buy } && !desk && now() - st.ordersReadAt > ORDERS_EVERY) { val t0 = now(); meter.run("orders") { readOrders() }; sheet.add("reading your orders", now() - t0); return }   // (the desktop reads them while it buys)
        // 1.4: while the linked desktop watches and buys, this phone looks only every 10 minutes (a backup; it saves battery and data)
        // 1.0.9 (owner, 2026-11-21: "I think the app may be making my phone slower"): with "Both buy" this phone opened a full Amazon page
        // about every 16 s all day (9 products every 90 s, ~1.5 MB each) while the PC watched the same products. While the PC is watching
        // NOW, this phone looks by itself only every WITH_PC_MS: the PC's in-stock signal (Cmd.Go - at or under the cap, a product set to
        // Buy) and another Restalker's (Cmd.Crowd) still make it look AT ONCE and race the PC to the checkout. PC not heard lately -> the
        // usual pace again
        val withPc = !desk && buyerMode() == "both" && pcWatches()
        // 1.1.11 (owner, 2026-11-30: "nothing should take turns ... everything should run simultaneously ... no device should be waiting on
        // others"): the two slow paces below exist for the battery and the data plan (a look every 10 minutes while the PC watches, every
        // 30 while this device stands by). Plugged in AND on Wi-Fi neither is a cost - so there this device looks at its full pace
        // whatever the PC or your other devices do: every device looks at the same time, each at its own offset moment (Turns), none
        // waiting for another. Unplugged, or on mobile data, the saving paces are as they were.
        val bat0 = battery()
        val full = bat0.second && net == "wifi"
        fullPace = full && (desk || withPc)
        val usual = if (full) st.intervalSec.coerceAtLeast(Settings.MIN_INTERVAL) * 1000L
            else if (desk) maxOf(STANDBY_MS, st.intervalSec * 1000L)
            else if (withPc) maxOf(WITH_PC_MS, st.intervalSec * 1000L)
            else st.intervalSec.coerceAtLeast(Settings.MIN_INTERVAL) * 1000L
        // 1.1.0 (owner, 2026-11-22: "throttle the system based on battery life. Use 50% and 25% battery life as the steps ... even when
        // the PC is not running"): battery at 50% or less -> at most a look every 5 min per product, 25% or less -> every 15 min (not while
        // charging; Settings, "Save battery when low"). Go / Crowd above still look at once
        val bat = bat0
        val batMs = BatteryPace.minMs(bat.first, bat.second, st.batterySave)
        // 1.1.15 (the owner's phone, 2026-12-03..06: Amazon answered this phone's quick look with its robot check from 12-03 15:44 on;
        // the phone then opened a WHOLE page for every product back to back - 18,000 pages, 8.6 GB, about 190 MB an hour - which is
        // also the kind of traffic that keeps such a check standing). While Amazon refuses the quick look AND your PC is running
        // (it reads Amazon far more often and signals this phone within seconds), this phone's own whole-page looks come every
        // WITH_PC_MS a product. An alert from a tracker, your PC or another Restalker still makes it look AT ONCE. No PC heard:
        // the usual pace, as before.
        val refusedSlow = pPage.canPeek() && listLadder.refusedNow() && (try { pcSignals() } catch (e: Exception) { false })
        val interval = maxOf(usual, batMs, if (refusedSlow) WITH_PC_MS else 0L)
        paceMs = interval
        // 1.1.16 (owner, 2026-12-06: "if you know the phone has been blocked, then the checks should adjust so that they arent blocked
        // anymore ... It's more important to get some good data, than risking zero data for a week"): while Amazon refuses this
        // phone's quick look its block is WAITED OUT - until 1.1.15 every product's whole page was opened instead, back to back
        // (390 MB an hour on a tester's phone, and the kind of traffic that keeps a block standing). Only products set to Buy are
        // still looked at meanwhile (their page, at the pace below); a signal from a tracker, your PC or another Restalker still
        // makes this phone look at once. Then the quick look comes back, STEP_MS slower (AmzPace).
        val refusedWait = pPage.canPeek() && listLadder.refusedNow()
        // 1.1.19 (the owner's phone, 2026-12-14: "watching runs but no product was looked at for 53 min" while Amazon refused the
        // quick look - and a tracker's Hobbit alert at 07:57 found a phone that had not looked for hours): EVERY watched product
        // is still looked at meanwhile - products set to Buy twice as often as the others with a cap, four times as often as
        // the ones without - and at least one whole page goes out every pageFloor (below), whatever else used the data limit.
        val amz = watched
        // 1.1.16: the data limit (Settings). While it is slowing the looks down, products set to Buy come first, then the ones
        // with a cap, then the ones without
        val limitedNow = budget.limited()
        fun weight(p: Product): Long = if (!limitedNow && !refusedWait) 1L else if (p.buy && p.cap > 0) 1L else if (p.cap > 0) 2L else 4L
        // 1.1.9: the light look (core/ListLook.kt). While it works, a product's turn is one small question to Amazon's offers list; its
        // whole page is opened only when the list shows an offer that could be bought, and every PAGE_EVERY_MS as a backstop.
        val light = lightOn()
        if (light) {
            // a restock that was just reported (a tracker, the PC, the crowd) is watched closely: its list every CLOSE_EVERY_MS for a while
            closeTidy()
            val cw = watched.filter { close.containsKey(it.id) }.minByOrNull { it.lastCheck }
            if (cw != null) {
                val w = maxOf(cw.lastCheck + CLOSE_EVERY_MS, lastAny + LIGHT_GAP_MS) - now()
                if (w <= 0) { lightTurn(cw); return }
                if (w <= 3_000) { status("Watching ${cw.label} closely (a restock was just reported) · next look ${secs(w)}"); waitFor(w); return }
            }
        }
        val place = if (light) (try { turn() } catch (e: Exception) { 0 to 1 }) else (0 to 1)
        turnNow = place
        val order = if (light) watched.sortedBy { it.asin } else watched
        fun dueAt(p: Product): Long {
            if (!light) return p.lastCheck + interval * weight(p)
            val round = (if (now() < (hotUntil[p.id] ?: 0L)) maxOf(interval / 2, HOT_MIN_MS) else interval) * weight(p)
            return Turns.due(p.lastCheck, round, Turns.phase(order.indexOf(p), order.size, place.first, place.second, round))
        }
        // (while the data limit is slowing things down, of the products whose turn has come the one that has waited longest FOR
        //  ITS KIND goes first: a product set to Buy is looked at twice as often as one with a cap, four times as often as one without)
        val overdue = if (limitedNow || refusedWait) amz.filter { dueAt(it) <= now() } else emptyList()
        // (1.1.19, while Amazon refuses the quick look: whose page is next goes by turns that COUNT - a product set to Buy gets exactly
        //  twice the pages of one with a cap and four times those of one without; "who waited longest for its kind" came out 1 : 1)
        fun pageNext(c: List<Product>): Product? = c.minWithOrNull(compareBy<Product>({ stride[it.id] ?: 0L }, { weight(it) }, { it.lastCheck }))
        val due = if (refusedWait && overdue.isNotEmpty()) pageNext(overdue) else if (overdue.size > 1) overdue.maxByOrNull { (now() - it.lastCheck).toDouble() / weight(it) } else amz.minByOrNull { dueAt(it) }
        var wait = if (due != null) dueAt(due) - now() else maxOf(1_000L, listLadder.offUntil - now())
        // (the gap this phone keeps between two questions to Amazon - the quick look and the whole page alike)
        if (pPage.canPeek()) wait = maxOf(wait, lastAny + pace.gapMs - now())
        val hold = if (!budgetOn) 0L else try { budget.hold(st.dataTier, rxNow()) } catch (e: Exception) { 0L }
        // 1.1.17 (the owner's phones, 2026-12-08: "Staying inside your data limit ... next look in 15 min", one phone 79 minutes
        // without a single look - "any product that has no recent data checks will obviously miss a restock"): the limit was used
        // up by the big things (reading your orders, the stores' pages, whole Amazon pages) and then held back the small quick look
        // too - the one thing that sees a restock. The quick look (about 18 KB) is no longer held back once a product has waited
        // FLOOR: every watched product is looked at at least that often whatever the limit says. The big things still wait.
        // Only a product whose turn has come at its usual pace counts (the battery's and the stand-by pace are not touched).
        // 1.1.19: the same floor for the WHOLE PAGE while the quick look does not work (Amazon refuses it, or this phone's browser
        // cannot ask it): one page every pageFloor - as many as your data limit pays for (a page is about 360 KB, measured here
        // as the looks go: Low about every 11 min, Normal every 4, High every minute) - of the product that has waited longest
        // for its kind. 1.1.15 opened pages back to back (23 GB in 59 h); 1.1.17 one every 30 min for Buy products only and none
        // for the others; 1.1.18 left them to the data limit alone, which other things had used up. This is the rule that holds
        // all three: never none, never more than the limit you chose.
        val floor = if (light) floorMs(st.dataTier) else pageFloorMs(st.dataTier, meter.of("looks"), meter.count("looks"))
        val floorOk = hold > 0 && (light || now() - lastPageAny >= floor)
        val floorDue = if (!floorOk) null else if (light) amz.filter { dueAt(it) <= now() && now() - it.lastCheck >= floor }.minByOrNull { it.lastCheck }
            else pageNext(amz.filter { dueAt(it) <= now() })
        if (hold > 0 && floorDue == null) {
            val next = if (light) amz.minOfOrNull { maxOf(dueAt(it), it.lastCheck + floor) - now() }
                else amz.minOfOrNull { maxOf(dueAt(it), lastPageAny + floor) - now() }
            wait = maxOf(wait, if (next != null) minOf(hold, maxOf(1_000L, next)) else hold)
        }
        if (floorDue != null) wait = maxOf(0L, lastAny + pace.gapMs - now())
        // (1.1.19: ... and never MORE pages than that while Amazon refuses the quick look - also where the data counter cannot be read)
        if (refusedWait && floorDue == null) wait = maxOf(wait, lastPageAny + pageFloorMs(st.dataTier, meter.of("looks"), meter.count("looks")) - now())
        if (light) close.keys.firstOrNull()?.let { id -> store.product(id)?.let { cw -> wait = minOf(wait, maxOf(1L, maxOf(cw.lastCheck + CLOSE_EVERY_MS, lastAny + LIGHT_GAP_MS) - now())) } }
        offlineSince = 0
        // 1.1.11 (owner, 2026-11-29: "the phones should have the ability to checkout and see all stores, not just amazon (though it is
        // primary)"): Amazon stays first - a page of another store is looked at only while the next Amazon look is at least
        // STORE_SLACK_MS away, and never while a restock at Amazon is being watched closely
        // (with many products the next Amazon look is never that far away: a link nobody has read for twice its usual time is
        //  looked at anyway - one page, a few seconds - so the other stores are never left out altogether)
        if (hold == 0L && close.isEmpty() && storeTurn(watched, net, bat0, batMs, wait >= STORE_SLACK_MS)) return
        // (1.1.15: the first look of a product that has none - while the next look of a watched product is not due at once, and at
        //  the latest every FIRST_MAX_WAIT_MS, so a long list of watched products does not keep it waiting for ever)
        if (hold == 0L && close.isEmpty() && (wait >= FIRST_SLACK_MS || now() - firstAny > FIRST_MAX_WAIT_MS) && !urgentWaiting() && firstTurn(net, false)) return
        // (1.1.16: a picture's page is a question to Amazon like any other - it keeps the gap too)
        if (wait > 0 && !urgentWaiting() && close.isEmpty() && storeSignTurn()) return
        if (hold == 0L && wait > 0 && (!pPage.canPeek() || now() - lastAny >= pace.gapMs)) { val t0 = now(); if (meter.run("pictures") { pictureOnce() }) { if (pPage.canPeek()) lastAny = now(); sheet.add("getting a product's picture", now() - t0); return } }
        // 2.0: the page closed and quiet until the next look (battery). 2.14: between EVERY two looks (was: only for a wait over 20 s) -
        // with 8 products every 90 s the last page stayed open, its scripts and ads still working, between all the looks
        if (wait > 3_000) restAll()
        if (wait > 0) { status(if (hold > 0 && hold >= wait) "Staying inside your data limit (${DataBudget.words(st.dataTier)} - Settings) · ${watched.size} product(s) · next look ${secs(wait)}"
            else if (refusedWait && !refusedSlow) "Watching ${amz.size} product(s) by their pages · next look ${secs(wait)}"
            else if (desk) (when { otherPhoneBuys() -> "Another phone / tablet buys"; desktopBuys() -> "The PC buys"; pcHanded() -> "Another device buys"
            else -> "Not buying here" }) + (if (full) " · this device stands by and watches at full pace (charging on Wi-Fi)" else " · this device stands by (a backup look every 30 min - Settings, Linked devices)") + " · next look ${secs(wait)}"
            else if (batMs > usual) "${BatteryPace.words(bat.first, bat.second, st.batterySave)} (it looks at once when the PC or the crowd sees a restock; Settings) · ${watched.size} product(s) · next look ${secs(wait)}"
            else if (refusedSlow) "Amazon is not answering this phone's quick look · your PC keeps watching and signals this phone · next look ${secs(wait)}"
            else if (withPc && !full) "The PC is watching - this phone looks every ${WITH_PC_MS / 60_000} min, and at once when the PC sees a restock · ${watched.size} product(s) · next look ${secs(wait)}"
            else "Watching ${watched.size} product(s)" + (if (fullPace) " at full pace (charging on Wi-Fi)" else "")
                + (if (place.second > 1) " · at its own moments beside your ${place.second - 1} other phone(s) - none waits for another" else "") + " · next look ${secs(wait)}"); waitFor(minOf(wait, 30_000)); return }
        // 1.1.10: the check-up look at a product's whole page is counted in ITS OWN looks - every PAGE_EVERY_LOOKS-th turn (and never more
        // often than PAGE_EVERY_MS). 1.1.9 went by the clock alone (every 15 minutes): right at the usual pace (a product every 90 s -
        // every 10th look), wrong at the slow pace while the PC watches (a product every 10 minutes - EVERY SECOND look was a whole
        // page: on the owner's phone 266 pages against 254 list looks, 130 of 151 MB).
        fun pageTook(p: Product) { val base = amz.minOfOrNull { stride[it.id] ?: 0L } ?: 0L; stride[p.id] = maxOf(stride[p.id] ?: 0L, base) + weight(p); stride.keys.retainAll(amz.map { it.id }.toSet()) }
        if (floorDue != null && !light) { pageFloorLooks++; pageTook(floorDue); check(floorDue, watch = true); return }
        if (floorDue != null) { turnLooks.merge(floorDue.id, 1, Int::plus); lightTurn(floorDue); return }
        if (due == null) { waitFor(1_000); return }
        // (1.1.16: a product this phone has looked at before does not get a whole page just because the app started again)
        if (light && due.lastCheck > 0L && due.image.isNotBlank()) lastPage.putIfAbsent(due.id, now())
        if (light && lastPage.containsKey(due.id) && ((turnLooks[due.id] ?: 0) < PAGE_EVERY_LOOKS || now() - (lastPage[due.id] ?: 0L) < PAGE_EVERY_MS)) {
            turnLooks.merge(due.id, 1, Int::plus)
            lightTurn(due); return
        }
        if (refusedWait) pageTook(due)
        check(due, watch = true)
    }

    // 1.1.15 (owner, 2026-12-03: "there are still several items that say 'not read yet'. This message is only valid immediately
    // after opening the program, but should then be replaced with the initial price check. This happens for all products once,
    // regardless of it being watched or not"). Until 1.1.14 that first look was asked for ONCE, by the screen, at the moment the
    // app was opened: a product that came in afterwards (the central list's products come in unwatched), and one whose first look
    // could not be made at that moment (no internet, Wi-Fi only, Amazon had asked to slow down, the page did not load), kept "Not
    // checked yet" until the app was opened anew - with the watcher running for days, never. Now the watcher itself makes the
    // first look of every product that has none - watched or not, one at a time, between its other work - and a look that could
    // not be made is made again (after 2 minutes, after 15, then every 2 hours). The other stores' links of a product that is not
    // watched get their first reading the same way (from the store's quick check where there is one, else from its page).
    // Nothing is said, shared or bought for a product that is not watched.
    @Volatile var firstLooksOn: () -> Boolean = { false }
    private val firstTried = HashMap<String, Pair<Int, Long>>()            // "<id>" / "<id>|<store>" -> (tries, not again before)
    private var firstAny = 0L
    private var firstFrom = 0L
    @Volatile private var firstDone = 0
    private fun firstDue(k: String) = now() >= (firstTried[k]?.second ?: 0L)
    private fun firstNote(k: String) { val n = (firstTried[k]?.first ?: 0) + 1; firstTried[k] = n to (now() + (when (n) { 1 -> FIRST_AGAIN_1_MS; 2 -> FIRST_AGAIN_2_MS; else -> FIRST_AGAIN_MS })) }
    fun needsFirst(p: Product): Boolean = (p.lastCheck == 0L && p.nAt == 0L) || (p.price == null && !p.buyable && p.dAt == 0L && (p.status == "the page did not load" || p.status == "the page did not answer"))
    private fun firstTurn(net: String?, watchedToo: Boolean): Boolean {
        if (!(try { firstLooksOn() } catch (e: Exception) { false })) return false
        val st = s()
        if (net == null || now() < st.cooldownUntil || (st.wifiOnly && net != "wifi") || pausedFor != null || userAt == "amazon") return false
        if (firstFrom == 0L) firstFrom = now()
        if (now() - firstAny < FIRST_GAP_MS) return false
        val p = store.products().filter { (watchedToo || !it.watch) && needsFirst(it) && firstDue(it.id) }.minByOrNull { firstTried[it.id]?.first ?: 0 }
        if (p != null) {
            firstNote(p.id); firstAny = now(); firstDone++
            detail("${p.label}: its first look (price and stock - it is not watched, nothing is said or bought for it).")
            quietLook = !p.watch
            // (1.1.16: a product that is not watched gets the small quick look, not its whole page)
            try { if (p.watch) check(p, watch = true) else if (lightOn()) lightTurn(p) else { lookPg = wPage; try { if (watchPageIn != null) wPage.face("tablet"); meter.run("looks") { openAndRead(p) } } finally { lookPg = page } } } finally { quietLook = false; busyWith = "idle" }
            return true
        }
        // the other stores' links without a reading, of products that are not watched (the watched ones have their turns)
        if (!st.storesWatch || !(net == "wifi" || !st.wifiOnly)) return false
        if (try { pcWatches() } catch (e: Exception) { false }) return false                // (your PC reads them and hands its readings on)
        val bat = try { battery() } catch (e: Exception) { null to true }
        if (store.products().none { it.watch } && storeLightTurn(emptyList(), net, bat)) return true
        for (q in store.products()) {
            if (q.watch) continue
            for (l in linksOf(q)) {
                val key = l.store.key; val k = "${q.id}|$key"
                if (l.at > 0L || l.st.isNotEmpty() || !firstDue(k)) continue
                if (now() < (storeRest[key] ?: 0L) || userAt == key) continue
                // (a store with a quick check reads all its products in one small request: its page is opened for a first reading
                //  only when that check has had its time and the row is still empty)
                if (StoreLight.supports(key) && now() - firstFrom < FIRST_QUICK_HEAD_MS) continue
                firstNote(k); firstAny = now(); firstDone++
                storeLook(q, l, null, quiet = true)
                return true
            }
        }
        return false
    }
    fun firstText(): String {
        val ps = store.products()
        val left = ps.count { needsFirst(it) }
        val rows = ps.sumOf { p -> linksOf(p).count { it.at == 0L && it.st.isEmpty() } }
        return "First looks (1.1.15: every product gets one, watched or not - by the watcher itself, again when one could not be made): " +
            (if (try { firstLooksOn() } catch (e: Exception) { false }) "on" else "off") + ", made since the start $firstDone; without a first look now: $left product(s) at Amazon, $rows link(s) at the other stores" +
            (if (firstTried.isEmpty()) "" else "; tried again later: " + firstTried.entries.filter { it.value.first > 1 }.take(6).joinToString(", ") { "${it.key.take(24)} ${it.value.first}x" }.ifEmpty { "none" })
    }

    private fun handle(c: Cmd) {
        when (c) {
            is Cmd.Quit -> quit = true
            is Cmd.Wake -> {}
            is Cmd.StoreOpened -> {
                if (c.key == "amazon") { amazonOpened(); return }
                signCheckAt.remove(c.key)                  // (1.1.18: you had that store open - whether it is signed in is checked now)
                try { store.writeFile("sign_checks.json", MiniJson.write(HashMap(signCheckAt))) } catch (e: Exception) { }
                signWanted.add(c.key)
                if (storeRest.remove(c.key) != null) { storeRestN.remove(c.key); storeAny = 0L; detail("${Stores.byKey(c.key)?.name ?: c.key}: you opened it in the app's browser - its pages are looked at again.") }
                // 1.1.14 (the owner's phone, 2026-12-03 12:34: Walmart's check stopped a checkout, he passed it in the app's browser - and
                // the app did not go back for the bundle that was still in stock): what a check or a sign-in at this store stopped is
                // looked at again NOW, and bought when it is still there.
                val again = storeCheckAt.filter { it.key.endsWith("|${c.key}") && now() - it.value < STORE_CHECK_RETRY_MS }.keys.toList()
                storeCheckAt.keys.removeAll { it.endsWith("|${c.key}") }
                for (k in again) {
                    val p = store.products().firstOrNull { "${it.id}|${c.key}" == k && it.watch } ?: continue
                    val l = linksOf(p).firstOrNull { it.store.key == c.key } ?: continue
                    storeFail.remove(k); storeAgain.remove(k)
                    detail("${p.label}: ${l.store.name} was opened by you - looking there again now.")
                    storeLook(p, l, "after you opened ${l.store.name}")
                }
            }
            is Cmd.CheckNow -> store.product(c.id)?.let { check(it, manual = true) }
            is Cmd.Baseline -> {
                // 2.15 (owner: "When the app starts up, it should do an automatic 1 time check of all products so that the data is included as
                // a base. It is difficult for a user to assess a cap if they have no data showing what the prices are"): a watched product
                // gets its usual look; one that is not watched only gets its price and stock written down - no message, no sharing, no buying
                val p = store.product(c.id) ?: return
                if (now() < s().cooldownUntil || network() == null || (s().wifiOnly && network() != "wifi")) return
                if (now() - p.lastCheck < BASELINE_FRESH) return
                if (p.watch) check(p) else { quietLook = true; try { meter.run("looks") { openAndRead(p) } } finally { quietLook = false; busyWith = "idle" } }
            }
            is Cmd.Go -> {
                // 2.2 (owner: "buy only on app (so the desktop is doing the searching work but pushing purchasing to the app)"): the PC's
                // signal - this phone looks at the product at once and buys it if IT sees it in stock under the cap (the PC's word alone
                // never buys anything)
                val p = store.products().firstOrNull { it.asin == c.asin && it.buy && it.watch } ?: return
                if (!s().watching || !inHours() || !s().buying || buyerMode() == "pc" || otherPhoneBuys() || now() < s().cooldownUntil) return
                detail("${p.label}: the PC saw it in stock - looking now (Who buys: ${buyerMode()}).")
                hinted(p, "your PC spotted it first", amazonHint = false, pageAnyway = true)
            }
            is Cmd.Crowd -> {
                // 2.6: another Restalker saw it in stock on Amazon - this phone looks itself at once (it buys only what IT sees in stock
                // under your cap; the crowd's word alone never buys anything)
                // 1.1.16: what the network saw is kept with the product (its "last seen" - watched or not)
                // 1.1.19: ... but not a tracker's unconfirmed alert (nobody SAW it), and not a price far out of the product's range
                if (!c.tracker) c.price?.let { cp0 -> store.products().filter { it.asin == c.asin && !PriceSense.outFor(it.copy(nPr = null), cp0) }.forEach { q0 -> store.update(q0.id) { it.copy(nPr = cp0, nAt = now()) } } }
                val p = store.products().firstOrNull { it.asin == c.asin && it.watch } ?: return
                if (!s().watching || !inHours() || now() < s().cooldownUntil) return
                // 1.1.9 (the owner's report, 2026-11-28: 61 looks "because another Restalker saw it in stock" - every one found "for sale over
                // your cap"): other people's price limits are not this phone's. A sighting at a price over THIS phone's cap cannot be
                // bought here, so it is not looked at (the phone's own regular look goes on as always). No price in the sighting, or no
                // cap here: looked at, as before.
                val cp = c.price
                if (PriceSense.outFor(p.copy(nPr = null), cp)) return        // (1.1.19: a wrong price tag somewhere is not a restock)
                // 1.1.16: without a cap the price that matters is the MSRP; with neither nothing is told, so nothing is looked at for it
                if (cp != null && (p.alertCap <= 0 || cp > p.alertCap + 0.001)) {
                    val k = p.asin; val last = crowdOver[k] ?: 0L
                    if (now() - last > 3_600_000L) { crowdOver[k] = now(); detail("${p.label}: another Restalker saw it for sale at \$${money(cp)} - " +
                        (if (p.cap > 0) "over your cap (\$${money(p.cap)})" else if (p.alertCap > 0) "over its MSRP (\$${money(p.alertCap)}; no cap set)" else "no cap set") + ", not looked at for that.") }
                    return
                }
                if (c.tracker) { detail("${p.label}: a tracker alerted another Restalker - looking now."); hinted(p, "another Restalker's tracker alerted", amazonHint = true); return }
                detail("${p.label}: another Restalker saw it in stock - looking now.")
                hinted(p, "another Restalker spotted it first", amazonHint = false)
            }
            is Cmd.StoreSeen -> {
                // 1.1.11: seen in stock at another store - this phone looks at that store's page itself, at once (it buys only what
                // IT sees in stock at or under your cap, at a store YOU switched on for buying; somebody else's word never buys)
                val p = store.products().firstOrNull { it.asin == c.asin && it.watch } ?: return
                val link = linksOf(p).firstOrNull { it.store.key == c.store } ?: return
                val nt = network()
                if (!s().watching || !inHours() || !s().storesWatch || nt == null || (s().wifiOnly && nt != "wifi") || now() < (storeRest[link.store.key] ?: 0L)) return
                if (pausedFor != null || userAt == link.store.key) return                                  // (you are using the app's browser - e.g. signing in at a store: it is not taken away from you)
                val cp = c.price
                if (cp != null && (p.alertCap <= 0 || cp > p.alertCap + 0.001)) {
                    val k = "${p.id}|${link.store.key}"; val last = crowdOver[k] ?: 0L
                    if (now() - last > 3_600_000L) { crowdOver[k] = now(); detail("${p.label}: ${c.by} saw it at ${link.store.name} for \$${money(cp)} - ${if (p.cap > 0) "over your cap (\$" + money(p.cap) + ")" else "no cap set / over its MSRP"}, not looked at for that.") }
                    return
                }
                if (now() - (storeLookAt["${p.id}|${link.store.key}"] ?: 0L) < STORE_HINT_GAP_MS) return      // (looked a moment ago)
                detail("${p.label}: ${c.by} saw it in stock at ${link.store.name} - looking there now.")
                storeLook(p, link, "${c.by} spotted it first")
            }
            is Cmd.Tracker -> {
                // 1.1.9 (owner, 2026-11-28: "absolutely we should be using trackalackers alerts ... we want to crowdsource from apps,
                // computers, pages, trackers, everything we can"): a tracker app on this phone alerted for a watched product. The
                // phone looks itself at once, and buys only what IT sees at or under the cap. (Until 1.1.8 this went the PC's way -
                // Cmd.Go - and was dropped unless the product was set to Buy and "Who buys" allowed this phone.)
                val p = store.products().firstOrNull { it.asin == c.asin && (it.watch || it.buy) } ?: return
                if (!s().watching || !inHours() || now() < s().cooldownUntil) return
                val tp = c.price
                if (tp != null && (p.alertCap <= 0 || tp > p.alertCap + 0.001)) {
                    detail("${p.label}: ${c.name} alerted at \$${money(tp)} - " + (if (p.cap > 0) "over your cap (\$${money(p.cap)})" else if (p.alertCap > 0) "over its MSRP (no cap set)" else "no cap set") + ", not looked at for that.")
                    return
                }
                detail("${p.label}: ${c.name} alerted" + (tp?.let { " (\$${money(it)})" } ?: "") + " - looking now.")
                hinted(p, "${c.name} alerted first", amazonHint = true, at = c.at)
            }
            is Cmd.BuyNow -> {
                val p = store.product(c.id) ?: return
                if (p.purchased || p.attempted) { alerts.needYou("Not bought", "${p.label} was already ordered once - press Re-arm in the app to buy it again.", p); return }
                if (p.cap <= 0) { alerts.needYou("Not bought - no cap", "${p.label} is watched without a price cap. Open it in the app and set the most you'll pay, then Buy.", p); return }
                store.update(p.id) { it.copy(buy = true, watch = true) }
                if (!s().buying) store.setSettings { it.copy(buying = true) }
                log("${p.label}: Buy now pressed on the message - set to buy, looking at it now.")
                overrideDesk = p.id                  // (your Buy now: this phone buys it now, even while a linked desktop is the buyer)
                try { store.product(p.id)?.let { check(it, manual = true) } } finally { overrideDesk = null }
            }
            is Cmd.Practice -> {
                val p = store.product(c.id) ?: return
                log("${p.label}: practice checkout started by you (it stops before Place your order).")
                practice(p)
            }
            is Cmd.PracticeAny -> {
                // 2.0 (owner: "the app still hasnt been tested for checkout ... I get an error message stating that the product must be in stock
                // and under my cap. If this were the case, then the PC would have already bought it"): any Amazon item in stock, at any
                // price - the practice stops before "Place your order", so nothing is ever bought. The item is not kept in your list.
                store.products().firstOrNull { it.asin == c.asin }?.let { practice(it); return }
                val tmp = Product(id = PRACTICE_ID + c.asin, asin = c.asin, cap = 1.0, kind = "other", watch = false, buy = false)
                store.add(tmp)
                try { log("Practice checkout with Amazon item ${c.asin} (not added to your list; it stops before Place your order)."); practice(tmp) }
                finally { store.remove(tmp.id) }
            }
        }
    }

    private fun waitFor(ms: Long) {
        if (ms <= 0) return
        sheet.add("waiting for the next look", ms)
        if (clock !== RealClock) { clock.sleep(ms); return }       // (tests: their clock jumps ahead)
        val c = q.pollFirst(ms, TimeUnit.MILLISECONDS) ?: return
        q.offerFirst(c)        // (a command arrived: step() takes it next)
    }

    /** A practice checkout: the product must be in stock - at ANY price (2.0: over the cap too - a practice never orders). */
    private fun practice(p: Product) {
        if (!openAndRead(p)) { alerts.practice(p, "Practice not possible: Amazon's page did not open. Try again in a minute."); return }
        val p2 = store.product(p.id) ?: return
        val pr = p2.price
        val inStock = p2.buyable || (p2.overCap && pr != null) || (p.id.startsWith(PRACTICE_ID) && pr != null && lastReply?.get("reason").asStr() == "price above cap")
        if (!inStock) {
            alerts.practice(p2, "Practice not possible with this one right now: ${p2.status}. A practice needs an item that is in stock (at any price) - " +
                "use Settings -> Practice checkout with any Amazon item that is in stock (nothing is bought).")
            return
        }
        // (over the cap: for this practice only, the cap is set just above the price - the real cap is not changed)
        val run = if (p2.buyable) p2 else p2.copy(cap = (pr ?: p2.cap) + 1.0)
        buy(run, pr, forcePractice = true)
    }

    // ------------------------------------------------------------------ looking at a product
    private var lastReply: Map<String, Any?>? = null
    /** 1.1.7: when Buy Now is pressed - the fastest way first, a slower way only on proof, and back by itself (see PressLadder). */
    private val ladder = PressLadder({ now() }, try { store.readFile("press_ladder.json") } catch (e: Exception) { null })
    private var lastEarly = false
    private fun ladderSave() { try { store.writeFile("press_ladder.json", ladder.save()) } catch (e: Exception) { } }
    fun pressLadderText(): String = ladder.text()

    /** 1.1.14: the page that opened for [p] carries another product number in its own address - Amazon moved the listing. -> the
     *  words for it (and a kept warning, once per new number), null when the page's address does not say so. */
    private fun movedWords(p: Product): String? {
        val f = try { page.facts() } catch (e: Exception) { "" }
        val other = Regex("/(?:dp|gp/product)/([A-Z0-9]{10})").find(f)?.groupValues?.get(1)?.takeIf { !it.equals(p.asin, true) } ?: return null
        val title = Regex("title \"([^\"]*)\"").find(f)?.groupValues?.get(1)?.trim().orEmpty()
        movedAsk(p, other)
        return "Amazon moved this page to another product number ($other) - see Warnings; not bought until you say Use this page"
    }
    /** 1.1.19: Amazon answers [p]'s link under another product number. Asked ONCE (a warning with two buttons); what you answered is
     *  kept for good: "Use this page" -> that number is asked for and bought from, as this product (movedUse); "Keep mine" -> its
     *  price and stock are still read there, nothing is bought, nothing is asked again. Nothing changes without your tap. */
    private fun movedAsk(p: Product, other: String) { try { Warnings.add(store, p.asin, p.label, Warnings.words(Warnings.MOVED, other), now(), Warnings.MOVED, other) } catch (e: Exception) { } }
    private val movedUse: java.util.concurrent.ConcurrentHashMap<String, String> = java.util.concurrent.ConcurrentHashMap<String, String>().also { m ->
        try { Warnings.done(store).forEach { (k, v) -> val q = k.split("|"); if (q.size == 3 && q[0] == Warnings.MOVED && v == "use" && Regex("[A-Z0-9]{10}").matches(q[2])) m[q[1]] = q[2] } } catch (e: Exception) { } }
    /** [p] as Amazon is asked for it: under the number you accepted for it, else its own. Only for what is ASKED of Amazon - the
     *  product itself (its id, its number in your list, what is shared) stays what it is. */
    private fun az(p: Product): Product = movedUse[p.asin]?.let { p.copy(asin = it) } ?: p
    /** You answered a warning with one of its buttons (the screen). */
    fun warnAnswer(id: String, what: String) {
        val w = try { Warnings.decide(store, id, what) } catch (e: Exception) { null } ?: return
        val p = store.products().firstOrNull { it.asin == w.asin }
        when (w.kind) {
            Warnings.MOVED -> if (what == "use" && Regex("[A-Z0-9]{10}").matches(w.arg)) { movedUse[w.asin] = w.arg
                log("${p?.label ?: w.product}: you said Use this page - Amazon's page ${w.arg} counts as this product from now on.")
                p?.let { send(Cmd.CheckNow(it.id)) } } else log("${p?.label ?: w.product}: you said Keep mine - Amazon's other page is read, never bought from, and not asked about again.")
            Warnings.GONE -> if (what == "off") { storeOff(w.asin, w.arg, true); log("${p?.label ?: w.product}: no longer watched at ${Stores.byKey(w.arg)?.name ?: w.arg} on this device.") }
        }
    }
    /** 1.1.19: a product's link at a store that this device does not watch (your answer to "product page not found"). */
    private val offLinks: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().also { m ->
        try { (MiniJson.obj(store.readFile("store_off_links.json") ?: "")?.get("a").asList()).mapNotNull { it.asStr() }.forEach { m.add(it) } } catch (e: Exception) { }
        // (answered while watching was off: the answer itself is the record)
        try { Warnings.done(store).forEach { (k, v) -> val q = k.split("|"); if (q.size == 3 && q[0] == Warnings.GONE && v == "off") m.add(q[1] + "|" + q[2]) } } catch (e: Exception) { } }
    fun storeOffAt(asin: String, key: String): Boolean = "$asin|$key" in offLinks
    fun storeOff(asin: String, key: String, off: Boolean) {
        if (off) offLinks.add("$asin|$key") else offLinks.remove("$asin|$key")
        try { store.writeFile("store_off_links.json", MiniJson.write(mapOf("a" to offLinks.toList()))) } catch (e: Exception) { }
    }
    /** 1.1.19: you gave another page for [asin] at that store ("Change link"). -> false when it is not a page of that store. */
    fun storeLinkSet(asin: String, key: String, url: String): Boolean {
        if (!Stores.setLink(store, asin, key, url, now())) return false
        storeLinkNew(asin, key, "was changed by you on this device")
        return true
    }
    /** A product's link at a store is another page now (you, another of your devices, or a page approved for everyone): its
     *  "page not found" warning is answered, it is watched there again, and the old page's reading is dropped. */
    private fun storeLinkNew(asin: String, key: String, how: String) {
        try { Warnings.kept(store).filter { it.asin == asin && it.kind == Warnings.GONE && it.arg == key }.forEach { Warnings.decide(store, it.id, "link") } } catch (e: Exception) { }
        storeOff(asin, key, false)
        store.products().firstOrNull { it.asin == asin }?.let { p -> goneTold.remove("${p.id}|$key"); store.update(p.id) { Stores.seen(it, key, "", null, 0L) }
            log("${p.label}: its ${Stores.byKey(key)?.name ?: key} link $how.") }
    }
    init {
        Stores.loadLinks(store)
        // 1.1.20: a page approved for everyone, or one set on another of your devices, arrived
        Stores.onChange = { asin, key -> try { storeLinkNew(asin, key, if ("$asin|$key" in Stores.linkOver) "was changed on another of your devices" else "was changed for everyone by Restalker") } catch (e: Exception) { } }
        try { Central.load(store, master()) } catch (e: Exception) { }
    }
    /** The product's store links this device watches. */
    private fun linksOf(p: Product): List<Stores.Link> = Stores.links(p).filter { "${p.asin}|${it.store.key}" !in offLinks && !centralOff("watch_${it.store.key}", "watching at ${it.store.name}") }
    /** 1.1.20: something the central settings switched off for everyone (Central) - said in the activity once a day, never as an alert. */
    private val offSaid = HashMap<String, Long>()
    private fun centralOff(what: String, words: String): Boolean {
        if (!Central.off(what)) return false
        val t = now()
        synchronized(offSaid) { if (t - (offSaid[what] ?: 0L) > 24 * 3_600_000L || (offSaid[what] ?: 0L) > t) { offSaid[what] = t; log("Restalker has paused $words for everyone for now - nothing to do on your side.") } }
        return true
    }

    /** Opens the product's page and reads it (the desktop's REVALIDATE_QUEUED check). Updates the product. false = could not read it. */
    private fun openAndRead(p: Product): Boolean {
        busyWith = "looking at ${p.label}"
        val page = lookPg            // (1.1.18: the signed-in page, or the watching one for a routine look)
        page.images(false)
        val lookT0 = now()
        val pz = az(p)
        val url = lookUrl ?: pz.url; lookUrl = null
        lastPage[p.id] = lookT0; turnLooks.remove(p.id); lastPageAny = lookT0
        if (!page.open(url)) { lastAny = now(); failRun.merge(p.id, 1, Int::plus); setSeen(p, "the page did not load", null, false); loadFailed(); return false }
        loadFails = 0
        page.ask(mapOf("bb" to "reset"), 10_000)
        // 1.1.5 (owner, 2026-11-24: "as soon as the program detects enough information ... it should move on to the next step" - "a dynamic
        // number that is based off of when the actual page is read, not an arbitrary number"): until 1.1.4 the app waited for the WHOLE
        // page (all its pictures and scripts), then a fixed quarter second, then asked once. Now the page is asked while it arrives, again
        // and again: "buyable" ends the look the moment the buy box is complete (the desktop's own check says so); "not buyable" and "over
        // the cap" count only once the page has been read to its end (two more looks after that, for a part that fills in late).
        var r: Map<String, Any?>? = null
        val lookEnd = now() + LOOK_MS; var after = 0
        while (true) {
            r = page.ask(mapOf("bb" to "eligible", "product" to pz.forPage()), 12_000)
            val ready = r?.get("ready").asStr()
            // 1.1.7 (owner, 2026-11-25: the fastest option is the default; a slower one only after being PROVEN, and back by itself):
            // "buyable" ends the look the moment the buy box is complete, while the page is still arriving. 1.1.6 waited for the page
            // to be read on a suspicion (pages without the product on the PC after early presses); now that is measured and decided
            // by the numbers - see PressLadder. It never waits for pictures and scripts, or a fixed pause, as it did until 1.1.4.
            if (r == null || r["limited"] == true || (r["eligible"] == true && (ready != "loading" || ladder.early()))) { lastEarly = r?.get("eligible") == true && ready == "loading"; break }
            // 1.1.9 (data; the owner's report: 606 KB a look where most products were "for sale over your cap", 223 KB on a phone whose
            // products were buyable): a price over the cap is as final as "buyable" the moment the price and the complete buy box are
            // in the page - the rest of the page cannot change it, so the look ends here too (and the page is stopped)
            if (r["reason"] == "price above cap" && r["box"] == true) break
            if (ready == null) break                                   // (a page part that does not say how far the page is: one look, as before)
            val read = ready == "interactive" || ready == "complete"
            if (read && (r["reason"].asStr() ?: "") == "price above cap") break
            if (read && ++after >= 3) break
            if (now() >= lookEnd) break
            clock.sleep(60)
        }
        // 1.1.15 (the owner's list: the Kamigawa box B09M8WPGK1 read "NOT THIS PRODUCT" although the page IS that box - read on a test
        // phone on 2026-12-06: Amazon opens the old link on a NEW product number, B09NBZQ2RG, same product name): the page is read
        // under the number it carries itself, so its price and stock are shown as they are. It is told as what it is (a warning,
        // once), nothing is changed by itself - and nothing is ever BOUGHT from a page whose number is not the link's.
        var movedTo: String? = null
        if (r != null && r["reason"].asStr() == "product identity changed") {
            val pa = r["pageAsin"].asStr()?.takeIf { Regex("[A-Z0-9]{10}").matches(it) && !it.equals(pz.asin, true) }
            if (pa != null) {
                val r2 = try { page.ask(mapOf("bb" to "eligible", "product" to p.copy(asin = pa).forPage()), 12_000) } catch (e: Exception) { null }
                if (r2 != null && r2["reason"].asStr() != "product identity changed" && !Regex("challenge|throttle", RegexOption.IGNORE_CASE).containsMatchIn(r2["reason"].asStr() ?: "")) { r = r2; movedTo = pa }
            }
        }
        lastReply = r
        lastAny = now()
        times.add((if (url == pz.url) "the product's page" else "the page with Amazon as the seller") + stateTag(), now() - lookT0)
        sheet.add("page looks", now() - lookT0)
        if (r == null) { failRun.merge(p.id, 1, Int::plus); setSeen(p, "the page did not answer", null, false); return false }
        failRun.remove(p.id)
        val reason = r["reason"].asStr() ?: ""
        val title = r["title"].asStr() ?: ""
        if (Regex("challenge|throttle", RegexOption.IGNORE_CASE).containsMatchIn(reason)) {
            // (1.1.18: Amazon's check on the WATCHING browser's page is not a matter for you: that identity is thrown away for a fresh one)
            if (lookPg !== this.page) { robotAnswers++
                if (fresh()) detail("${p.label}: Amazon showed its check to the watching browser - it carries on with a fresh identity.")
                else { amzWay = minOf(2, amzWay + 1); amzWayAt = now(); amzWaySteps++; freshRow = FRESH_MAX - 1
                    detail("${p.label}: Amazon showed its check to the watching browser and no fresh identity helped - its pages are asked for " + (if (amzWay == 1) "as a desktop" else "by the signed-in browser") + " now.") }
                return false }
            amazonCheck(p); return false
        }
        if (store.settings().cooldownStreak > 0) store.setSettings { it.copy(cooldownStreak = 0) }
        if (p.tokens.isEmpty() || p.name.isBlank()) {
            val tk = Tokens.fromTitle(title)
            if (title.isNotBlank() && tk.size >= 2 && !Regex("^amazon\\.com", RegexOption.IGNORE_CASE).containsMatchIn(title))
                store.update(p.id) { it.copy(tokens = if (it.tokens.isEmpty()) tk else it.tokens, name = it.name.ifBlank { title.take(160) }) }
        }
        val price = r["price"].asDouble()
        val eligible = r["eligible"] == true && movedTo == null
        val text = when {
            movedTo != null -> {
                movedAsk(p, movedTo)
                "Amazon moved it to product number $movedTo - there: " + (when {
                    r["eligible"] == true -> "in stock" + (price?.let { " at \$${money(it)}" } ?: "")
                    reason == "price above cap" -> "for sale over your cap" + (price?.let { " (\$${money(it)})" } ?: "")
                    reason.contains("purchase control") -> "out of stock" + (price?.let { " (\$${money(it)} shown)" } ?: "")
                    else -> reason.ifBlank { "not for sale" } }) + ". Not bought until you say Use this page (Warnings)"
            }
            eligible -> "BUYABLE" + (price?.let { " at \$${money(it)}" } ?: "")
            // 1.1.5: the seller in the buy box is one Amazon's purchase limit was reached for - looked at, not bought from this seller
            r["limited"] == true -> "seller limit - Amazon's purchase limit holds for " + (r["limitSellerName"].asStr()?.ifBlank { null } ?: "this seller") +
                (price?.let { " (\$${money(it)})" } ?: "") + "; an offer of another seller is bought"
            reason == "price above cap" -> (if (p.cap > 0) "for sale over your cap" else "in stock - no cap set") + (price?.let { " (\$${money(it)})" } ?: "")
            // 1.1.6: Amazon answered with a page that has no product at all (not this listing's fault, not "sold out"): looked at again
            reason.contains("page without the product") -> { ladder.junk(); ladderSave(); reason }
            // 1.1.14 (the owner's list, 2026-12-03: the Kamigawa box read "NOT THIS PRODUCT" although its page is the right one): Amazon
            // had moved the listing to another product number - the page that opens is the product, under a number that is not the
            // one in the list. That is said as what it is, with the new number, and kept as a warning; nothing is changed by itself
            // (a product's link is yours to change) and nothing is bought from a page whose number is not the list's.
            reason == "product identity changed" -> movedWords(p) ?: "NOT THIS PRODUCT - the page shows something else ($reason)"
            Regex("identity|not the product", RegexOption.IGNORE_CASE).containsMatchIn(reason) -> "NOT THIS PRODUCT - the page shows something else ($reason)"
            reason.contains("purchase control") -> "out of stock" + (price?.let { " (\$${money(it)} shown)" } ?: "")
            else -> reason.ifBlank { "not buyable" }
        }
        val before = store.product(p.id) ?: p
        // 1.1.9 (the backstop): the list said "no offer at all" for this product a moment ago (within LIST_CHECK_MS). The page shows one
        // for sale -> the list was wrong about it; three such pages in a row switch the light look off for a while (ListLadder)
        if ((listNone[p.id] ?: 0L) > now() - LIST_CHECK_MS) {
            listNone.remove(p.id)
            if (listLadder.pageChecked(!((eligible || reason == "price above cap") && price != null)))
                log("Light looks: Amazon's offers list disagreed with the product pages - every look is the page look for a while; the list is tried again by itself.")
            listSave()
        }
        setSeen(before, text, price, eligible)
        val over = reason == "price above cap"
        if ((eligible || (over && overNews(p.asin, price))) && !(before.buyable || before.overCap) && !quietLook) try { onSighting(p.asin, price) } catch (e: Exception) { }
        if (eligible && !before.buyable && !quietLook) { ownSaw(p.asin, price) }
        if (over != (store.product(p.id)?.overCap ?: false)) store.update(p.id) { it.copy(overCap = over) }
        // 1.5: the product's picture (Amazon's own, from this page) - once
        if ((store.product(p.id)?.image ?: "").isBlank()) takePicture(p)
        // 1.1.8 (a report from an unlinked phone, 2026-11-25: "Data used while watching: 11166 MB (about 634 MB an hour)" - 15,769 looks at
        // about 723 KB each): a look needs the page only until it has its answer - "buyable" the moment the buy box is in, "not
        // buyable" when the text has been read. Until 1.1.7 the page then went on downloading everything else Amazon puts on a
        // product page (scripts, styles, late requests, video) until the NEXT look opened. Now the page is stopped right here - unless
        // this product is set to Buy and is buyable (then the page is needed whole for the checkout that follows).
        val cur = store.product(p.id)
        if (!(eligible && cur != null && cur.buy)) { try { lookPg.stop() } catch (e: Exception) { } }
        return true
    }

    // ------------------------------------------------------------------ 1.1.9: the light look (core/ListLook.kt)
    val listLadder = ListLadder({ now() }, try { store.readFile("list_ladder.json") } catch (e: Exception) { null })
    val times = LookTimes()
    private fun listSave() { try { store.writeFile("list_ladder.json", listLadder.save()) } catch (e: Exception) { } }
    private var lookUrl: String? = null                       // the next page look opens this address (Amazon chosen as the seller)
    private val lastPage = HashMap<String, Long>()            // when each product's whole page was last opened (since the app started)
    private val turnLooks = HashMap<String, Int>()            // how many of its turns were light looks since then
    val sheet = TimeSheet()
    private fun stateTag(): String = try { deviceState().let { if (it.isBlank()) "" else ", $it" } } catch (e: Exception) { "" }
    private val listNone = HashMap<String, Long>()            // when the list last said "no offer at all" for a product
    private val hotUntil = HashMap<String, Long>()            // a restock was reported / seen lately: looked at twice as often until then
    private val close = HashMap<String, LongArray>()          // watched closely: product -> (since, until, looks, longest look ms, sum of look ms)
    private val closeStarts = ArrayList<Long>()
    private val closeDone = ArrayDeque<String>()
    private var lastAny = 0L                                  // when this phone last asked Amazon anything for a look
    private val ownSaid = HashMap<String, Long>()
    @Volatile private var turnNow: Pair<Int, Int> = 0 to 1
    private fun lightOn(): Boolean {
        val on = pPage.canPeek() && listLadder.on()
        // (1.1.19: the quick look is asked again after a quiet - ONE fresh identity may be tried for it, not none)
        if (on && lightWasOff && freshRow >= FRESH_MAX) freshRow = FRESH_MAX - 1
        lightWasOff = pPage.canPeek() && !on
        return on
    }
    private var lightWasOff = false
    private fun pcHeardNow(): Boolean = try { pcWatches() || desktopBuys() } catch (e: Exception) { false }

    private fun ownSaw(asin: String, price: Double?) {
        val last = ownSaid[asin] ?: 0L
        if (now() - last < OWN_GAP_MS) return
        ownSaid[asin] = now()
        try { onOwn(asin, price) } catch (e: Exception) { }
    }

    private fun closeTidy() {
        val it = close.entries.iterator()
        while (it.hasNext()) {
            val e = it.next(); val p = store.product(e.key)
            val why = when {
                p == null || !p.watch -> "it is not watched any more"
                p.purchased || p.attempted -> "an order was sent"
                now() >= e.value[1] -> "no new sign of the restock"
                else -> null
            } ?: continue
            it.remove()
            val line = "${p?.label ?: e.key}: watched closely for ${(now() - e.value[0]) / 1000} s - ${e.value[2]} looks at Amazon's offers list" +
                (if (e.value[2] > 0) String.format(java.util.Locale.US, " (a look took %.1f s on average, the longest %.1f s)", e.value[4] / 1000.0 / e.value[2], e.value[3] / 1000.0) else "") + ". Ended: $why."
            closeDone.addLast(java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(now())) + " " + line); while (closeDone.size > 20) closeDone.removeFirst()
            detail(line)
        }
    }

    /** A restock of [p] was just reported: for CLOSE_FOR_MS its offers list is asked every CLOSE_EVERY_MS (at most CLOSE_PER_HOUR
     *  such watches an hour - the battery; a new report of the same product only makes its watch longer). */
    private fun closeStart(p: Product) {
        val t = now()
        hotUntil[p.id] = t + HOT_MS
        val c = close[p.id]
        if (c != null) { c[1] = maxOf(c[1], minOf(c[0] + CLOSE_MAX_MS, t + CLOSE_FOR_MS)); return }
        closeStarts.removeAll { t - it > 3_600_000L }
        if (closeStarts.size >= CLOSE_PER_HOUR) return
        closeStarts.add(t)
        close[p.id] = longArrayOf(t, t + CLOSE_FOR_MS, 0L, 0L, 0L)          // (since, until, looks, the longest look, all looks together)
    }

    /** The PC, the crowd or a tracker says [p] restocked: this phone looks itself, the quickest way that works.
     *  [amazonHint]: the report names Amazon's own offer / a price - the page with Amazon as the seller is looked at too. */
    private fun hinted(p: Product, tip: String, amazonHint: Boolean, pageAnyway: Boolean = false, at: Long = 0) {
        // (1.1.18: the same offer Amazon has been showing to visitors and not to this account: the account's own list is asked,
        //  no page, no close watch, no report - unless your PC saw it for sale on its own signed-in page)
        if (!pageAnyway && publicHeld(p.asin, null)) { accountLook(p, null); return }
        tipFor = p.id to tip
        // 1.1.14 (owner, 2026-12-03: "We should be taking action immediately, with latency measured sub 1 second"; the phone's answers
        // came 12-34 s after Trackalacker's alerts): a tracker's alert or your PC's signal for a product this device may BUY goes
        // STRAIGHT to the page the checkout starts from - for a tracker's Amazon alert the page with Amazon as the seller - and buys
        // from it the moment its buy box shows the product at or under the cap. Amazon's small offers list is asked at the same
        // moment on its own page (it answers within a second and is written down). Nothing waits for anything else. The checkout's
        // own checks (the price, the seller, the cap) are what they always were.
        // 1.1.15 (the owner's phone, 2026-12-05 10:27: with the quick look refused by Amazon, a tracker's alert opened the ORDINARY page
        // first - it showed another seller's $679.99 - and the page with Amazon as the seller only after it): the straight way does
        // not depend on the quick look any more. It is asked at the same moment when it works; when Amazon refuses it, the page
        // with Amazon as the seller is opened all the same, first.
        if ((amazonHint || pageAnyway) && (peekPageIn != null || !lightOn())) {
            val t0 = now()
            val side = lightOn() && peekPageIn != null
            if (lightOn()) closeStart(p)
            if (side) sidePeek(p)
            if (amazonHint) lookUrl = ListLook.pinUrl(az(p).asin)
            check(p, manual = false)
            val tPage = now()
            var a = store.product(p.id)
            if (amazonHint && a != null && !a.buyable && !a.purchased && !a.attempted) { tipFor = p.id to tip; check(a, manual = false); a = store.product(p.id) }
            if (side) sideJoin()
            val sr = if (side) sideRes?.takeIf { it.first == p.id } else null; sideRes = null
            // (the list's answer counts for the light looks as every other one does: read, or not readable)
            sr?.third?.let { r -> if (r.ok) { listRead(); if (listLadder.good % 50L == 1L) listSave() } else listUnread(p, r) }
            val listWords = when {
                !side -> "was not asked (Amazon refuses it for this phone right now)"
                sr == null -> "did not answer"
                sr.third == null || sr.third?.ok != true -> "could not be read (${sr.third?.why ?: "no answer"}) after ${tenths(sr.second)}"
                else -> ListLook.verdict(sr.third!!, p.alertCap).let { v -> when (v.kind) {
                    ListLook.Kind.AMAZON -> "showed AMAZON'S OWN offer at \$${money(v.price ?: 0.0)}"
                    ListLook.Kind.OTHER -> "showed another seller's offer at \$${money(v.price ?: 0.0)}"
                    ListLook.Kind.OVER -> "showed only offers over your cap" + (v.price?.let { " (from \$${money(it)})" } ?: "")
                    else -> "showed no offer" } } + " after ${tenths(sr.second)}"
            }
            alertTimes.addLast(stamp(t0) + " ${p.label} ($tip): " + (if (at in 1..t0) "first action ${t0 - at} ms after the alert; " else "") +
                "the page answered after ${tenths(tPage - t0)}; Amazon's offers list, asked at the same moment, $listWords" +
                (a?.let { if (it.purchased || it.attempted) " - ORDERED" else if (it.buyable) " - buyable" else " - not buyable (${it.status.take(60)})" } ?: ""))
            while (alertTimes.size > 12) alertTimes.removeFirst()
            detail("${p.label}: " + alertTimes.last.substringAfter("): "))
            return
        }
        if (!lightOn()) { check(p, manual = false); return }          // (another Restalker's sighting while the quick look is off: the page look)
        closeStart(p)
        val pageWasOld = now() - (lastPage[p.id] ?: 0L) > PAGE_AFTER_HINT_MS
        val bought = lightTurn(p)
        val a = store.product(p.id) ?: return
        // never worse than before 1.1.9: when the list showed nothing to buy and the page was not opened lately, the page is looked
        // at once too (after that the close watch goes on with the list alone)
        // ([pageAnyway]: your PC saw it for sale on the page itself - the page is always looked at, as before)
        if (!bought && (pageWasOld || pageAnyway) && !a.buyable && !a.purchased && !a.attempted) { tipFor = p.id to tip; check(a, manual = false) }
    }

    // ---- 1.1.18 (the owner, 2026-12-13: "Verify that the buying browsers will stay signed in and not be required to sign in right at
    // checkout time which would cause a delay"): until 1.1.17 the phone only ASSUMED a store was signed in (you had closed its
    // sign-in window on another page) and found out otherwise at a checkout. Now it is CHECKED ahead - by the PC's own rule, which
    // the PC came to the hard way (v89 / v90: every store asks for the password again for its ORDER pages now and then while the
    // cart and the checkout stay signed in, so a check by the order page said "not signed in" again and again): the greeting at
    // the top of the store's HOME page. "Hi, <name>" = signed in. "Sign in" offered and nobody greeted = not signed in -> one
    // message (once a day per store, only for a store you switched on for buying). Anything unclear = not known: nothing is
    // said. Where the home page tells nothing (Walmart, GameStop) the account page is asked (v170) - and an account page that
    // asks for the password does NOT count against a browser that was seen signed in there in the last 14 days.
    // For every store you switched on for buying: right after you had the store open, and every SIGN_CHECK_MS. The store's cart
    // page is read at the same visit (can the checkout read it here?) - nothing is added, nothing bought.
    // (when each store was checked last is kept in sign_checks.json: a restart of the app does not check them all again; on mobile
    //  data a store is checked once a day at most, and only when you allowed the other stores there - the check opens two pages)
    private val signCheckAt: java.util.concurrent.ConcurrentHashMap<String, Long> = java.util.concurrent.ConcurrentHashMap<String, Long>().also { m ->
        try { MiniJson.obj(store.readFile("sign_checks.json") ?: "")?.forEach { (k, v) -> v.asLong()?.let { if (it > 0 && it <= now()) m[k] = it } } } catch (e: Exception) { } }
    private val signState = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val signTold = HashMap<String, Long>()
    private val signWanted: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private fun storeSignTurn(): Boolean {
        val st = s()
        val keys = (st.storeBuy + signWanted).distinct()
        if (keys.isEmpty() || (userAt != null && userAt != "amazon")) return false
        val net = network() ?: return false
        if (st.wifiOnly && net != "wifi") return false
        if (!signChecksOn) return false
        if (startedAt0 == 0L) startedAt0 = now()
        if (now() - startedAt0 < SIGN_FIRST_MS) return false
        val every = if (net == "wifi") SIGN_CHECK_MS else SIGN_CHECK_MOBILE_MS
        val key = keys.firstOrNull { k -> Stores.byKey(k) != null && now() - (signCheckAt[k] ?: 0L) > every && userAt != k &&
            (net == "wifi" || !st.wifiOnly || k in signWanted) } ?: return false
        val sx = Stores.byKey(key) ?: return false
        signCheckAt[key] = now(); signWanted.remove(key)
        try { store.writeFile("sign_checks.json", MiniJson.write(HashMap(signCheckAt))) } catch (e: Exception) { }
        busyWith = "checking the sign-in at ${sx.name}"
        try {
            val pg = bPage
            pg.images(false); pg.face(buyFaceFor(key))
            val ok = meter.run("sign-in checks") { pg.open("https://www.${sx.host}/", 30_000) }
            val g = if (ok) try { pg.ask(mapOf("bb" to "greet"), 32_000) } catch (e: Exception) { null } else null
            var signed: Boolean? = when { g == null || g["ok"] != true || g["check"] == true -> null; g["yes"] == true -> true; g["no"] == true -> false; else -> null }
            var how = when (signed) { true -> "greeted by name on its home page"; false -> "its home page offers Sign in and greets nobody"
                else -> if (g == null || g["ok"] != true) "its home page did not answer" else if (g["check"] == true) "its home page showed a check" else "its home page greets nobody and offers no sign-in either" }
            val acct = SIGN_ACCOUNT[key]
            if (signed == null && acct != null && g != null && g["check"] != true) {
                val ok2 = try { meter.run("sign-in checks") { pg.open(acct, 30_000) } } catch (e: Exception) { false }
                val a = if (ok2) try { pg.ask(mapOf("bb" to "acct"), 28_000) } catch (e: Exception) { null } else null
                val u = try { pg.url() } catch (e: Exception) { "" }
                val v = when { a != null && a["ok"] == true -> a["signed"] as? Boolean; sx.isSignin(u) -> false; else -> null }
                how = a?.get("why").asStr() ?: if (v == false) "its account page asks to sign in" else "its account page did not answer"
                val seen = Stores.signedAt(store)[key] ?: 0L
                signed = if (v == false && now() - seen < SIGN_KEEP_MS && seen > 0) { how = "seen signed in here on ${stamp(seen)} (its account page asks for the password again - the cart and the checkout usually stay signed in)"; true } else v
            }
            var cartWords = ""
            if (signed != false) {
                val okc = try { pg.open(sx.cart, 30_000) } catch (e: Exception) { false }
                val c = if (okc) try { pg.ask(mapOf("bb" to "cart", "want" to mapOf("sku" to null, "skuAlt" to emptyList<String>(), "tokens" to emptyList<String>(), "forbid" to emptyList<String>()), "wait" to 6_000), 15_000) } catch (e: Exception) { null } else null
                cartWords = if (c != null && c["ok"] == true) "; its cart page is read here (${(c["count"].asLong() ?: 0L)} item(s) in it)" else "; its cart page could NOT be read here"
            }
            try { pg.stop() } catch (e: Exception) { }
            val words = when (signed) { true -> "signed in"; false -> "NOT signed in"; else -> "not known (the checkout is tried all the same)" } + " - $how"
            signState[key] = "${stamp(now())} $words$cartWords"
            detail("${sx.name}: sign-in checked ahead of any checkout - $words$cartWords.")
            when (signed) {
                true -> if (!how.startsWith("seen signed in here")) Stores.markSigned(store, key, now())
                false -> { Stores.unsign(store, key)
                    if (key in st.storeBuy && now() - (signTold[key] ?: 0L) > 24 * 3_600_000L) { signTold[key] = now()
                        log("! ${sx.name}: you are not signed in there in the app - a restock there could not be bought. Tap the message and sign in.")
                        try { alerts.needYouAt("Sign in to ${sx.name}", "${sx.name} is switched on for buying, but the app is not signed in there - a checkout would stop at its sign-in. Tap here and sign in (tick \"Keep me signed in\"); Restalker checks it again the moment you close the page.", null, sx.signin) } catch (e: Exception) { } } }
                else -> {}
            }
        } catch (e: Exception) { signState[key] = "${stamp(now())} the check stopped: ${e.message?.take(60)}" } finally { busyWith = "idle" }
        return true
    }
    private var startedAt0 = 0L
    fun signText(): String = "Store sign-ins checked ahead of a checkout (1.1.18: the greeting on the store's home page in the signed-in browser - the PC's rule - every ${SIGN_CHECK_MS / 3_600_000} h on Wi-Fi, once a day on mobile data, and after you had the store open): " +
        (if (s().storeBuy.isEmpty()) "no store is switched on for buying" else s().storeBuy.joinToString("; ") { k -> "${Stores.byKey(k)?.name ?: k}: ${signState[k] ?: "not checked yet"}" })

    /** 1.1.18: a fresh watching identity (at most FRESH_MAX in a row without a good answer between them, FRESH_GAP_MS apart).
     *  A browser part that cannot keep a second identity asks without a session instead - once. -> true: carry on asking. */
    private fun fresh(): Boolean {
        if (peekPageIn == null) return false
        if (freshRow >= FRESH_MAX) return false
        if (now() - lastFreshAt < FRESH_GAP_MS) return true      // (a fresh one was made a moment ago: the next is made when FRESH_GAP_MS is over - nothing rests for that)
        val ok = try { renewWatch() } catch (e: Exception) { false }
        if (!ok) {
            if (sessionlessOn) return false
            sessionlessOn = true; try { pPage.sessionless(true) } catch (e: Exception) { }
        }
        freshRow++; freshMade++; lastFreshAt = now(); freshPending = true
        return true
    }
    /** 1.1.18 (a test phone that was not signed in, 2026-12-13: Amazon offered the Hobbit box at $455.88 with Buy Now for about
     *  three hours - while the owner's signed-in tablet looked 27 times and never got it; on 12-11 the same offer answered Buy Now
     *  with Amazon's error page): the watching browser saw Amazon's own offer and the signed-in browser's pages did not have it.
     *  After PUBLIC_MISSES such looks in a row it is said once, and from then on the signed-in browser asks its OWN small list
     *  for that product - no page, no close watch, no report - until the offer changes or is gone. */
    private fun publicMiss(p: Product, price: Double?) {
        if (peekPageIn == null) return
        val cents = Math.round((price ?: 0.0) * 100)
        val v = publicOnly[p.asin]?.takeIf { it[0] == cents } ?: longArrayOf(cents, now(), 0L, 0L, 0L).also { publicOnly[p.asin] = it }
        v[4]++
        if (v[4] == PUBLIC_MISSES.toLong()) {
            publicOnlySeen++
            log("${p.label}: Amazon shows its own offer" + (price?.let { " at \$${money(it)}" } ?: "") + " to visitors who are not signed in, but not to your account (looked $PUBLIC_MISSES times). " +
                "The signed-in browser keeps asking for it every ${PUBLIC_ASK_MS / 1000} s and buys the moment Amazon offers it to you; it is not chased or reported meanwhile.")
            close.remove(p.id)
        }
    }
    private fun publicHeld(asin: String, price: Double?): Boolean {
        val v = publicOnly[asin] ?: return false
        if (price != null && v[0] != Math.round(price * 100)) { publicOnly.remove(asin); return false }     // (another price: a new offer)
        return v[4] >= PUBLIC_MISSES
    }
    private fun publicGone(p: Product) { if (publicOnly.remove(p.asin)?.let { it[4] >= PUBLIC_MISSES } == true) detail("${p.label}: Amazon's offer for visitors is gone from its list.") }
    /** The signed-in browser asks its own offers list for [p] (at most every PUBLIC_ASK_MS). */
    private fun accountLook(p: Product, price: Double?) {
        val v = publicOnly[p.asin] ?: return
        if (now() - v[2] < PUBLIC_ASK_MS || !page.canPeek()) return
        v[2] = now(); v[3]++
        // (the WHOLE answer: Amazon's own offer may stand behind a dearer featured one - this is asked only while an offer is waited for)
        val r = try { meter.run("list looks") { ListLook.read(page.peek(ListLook.listUrl(az(p).asin), 12_000)) } } catch (e: Exception) { null }
        lastAny = now()
        if (r == null || !r.ok) return
        val mine = ListLook.verdict(r, p.alertCap)
        if (mine.kind != ListLook.Kind.AMAZON) return
        publicOnly.remove(p.asin)
        log("${p.label}: Amazon offers it to your account now" + (mine.price?.let { " at \$${money(it)}" } ?: "") + " - looking at the page now.")
        lookUrl = ListLook.pinUrl(az(p).asin); tipFor = p.id to "seen in your account's offers list"
        check(p, manual = false)
        val a = store.product(p.id)
        if (a != null && !a.buyable && !a.purchased && !a.attempted && !a.inProgress) check(a, manual = false)
        // (your account's OWN list carries Amazon's offer and neither page shows it in its buy box - the case of 2026-12-11, a
        //  reseller's $699 there: the offer's own Buy Now address, once per offer. Every check is made on the checkout page.)
        val b = store.product(p.id) ?: return
        val oid = ListLook.amazonOid(r.offers, mine.price) ?: return
        offerIds[p.asin] = Triple(oid, mine.price ?: 0.0, now())
        if (!b.buyable && !b.purchased && !b.attempted && !b.inProgress && canAutoBuy(b) && !s().practice && (mine.price ?: 0.0) <= b.cap + 0.001 && directDone[p.asin] != oid) {
            directDone[p.asin] = oid
            log("${p.label}: your account's offers list has Amazon's offer" + (mine.price?.let { " at \$${money(it)}" } ?: "") + ", its pages do not show it - opening the offer's own Buy Now address.")
            meter.run("checkouts") { buyNow(b, mine.price, false, ListLook.directUrl(az(p).asin, oid)) }
        }
    }
    private val directDone = HashMap<String, String>()

    /** 1.1.15 (owner, 2026-12-05: Amazon had refused this phone's quick look for two days "and the app never told"): Amazon answers
     *  the quick look with its robot check. You are told - at most every REFUSED_TELL_MS - and a tap opens that very page in the
     *  app's browser, where YOU pass it (the app never answers it). Closing the browser asks the quick look again at once. */
    private var refusedTold = 0L
    private fun listRefused(p: Product, r: ListLook.Read) {
        if (!r.refused) return
        // 1.1.17 (the owner, 2026-12-09/12: "No blocks. No checks ... No requirement for human intervention"; his activity log: the
        // same red line six times in one evening, each with a message asking him to pass Amazon's check): nothing is asked of you
        // any more. This phone simply stays quiet at Amazon - for hours, longer each time - while your PC and the other Restalkers
        // keep watching and signal it. One plain line says so.
        val h = listLadder.quietMs().let { if (it >= 3_600_000L) "${it / 3_600_000L} h" else "${it / 60_000L} min" }
        log("Amazon's quick look is refused - asked again in $h. Every product is still watched by its page.")
        if (now() - refusedTold < REFUSED_TELL_MS) return
        refusedTold = now()
        try { alerts.problem("Amazon refuses the quick look for this phone (${r.why}; asked again in $h, refusal ${listLadder.refN})") } catch (e: Exception) { }
    }
    /** You had Amazon open in the app's browser and closed it: its check may be passed - the quick look and Amazon's pages are tried again now. */
    private fun amazonOpened() {
        if (!listLadder.on()) { listLadder.retryNow(); listSave(); detail("Amazon was open in the app's browser - its quick look is asked again now.") }
        if (now() < s().cooldownUntil) { store.setSettings { it.copy(cooldownUntil = 0, cooldownStreak = 0) }; detail("Amazon was open in the app's browser - its pages are looked at again now.") }
        refusedTold = 0L
    }

    // 1.1.14: the offers list asked on its own page, on a thread of its own, while the engine's thread opens the product's page
    @Volatile private var side: Thread? = null
    @Volatile private var sideRes: Triple<String, Long, ListLook.Read?>? = null
    private val alertTimes = java.util.ArrayDeque<String>()
    fun alertTimesText(): String = synchronized(alertTimes) { if (alertTimes.isEmpty()) "none since the app started" else alertTimes.joinToString("\n  ", "\n  ") }
    private fun tenths(ms: Long) = String.format(java.util.Locale.US, "%.1f s", ms.coerceAtLeast(0) / 1000.0)
    private fun stamp(t: Long) = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(t))
    private fun sidePeek(p: Product) {
        sideJoin()
        val t0 = now(); val id = p.id; val url = ListLook.listUrl(az(p).asin)
        val t = Thread({ try { val raw = pPage.peek(url, 12_000); sideRes = Triple(id, now() - t0, ListLook.read(raw)) } catch (e: Exception) { } }, "restalker-side-look")
        t.isDaemon = true; side = t; t.start()
    }
    private fun sideJoin() { val t = side ?: return; try { t.join(14_000) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }; side = null }
    private fun urgentWaiting(): Boolean = q.any { it is Cmd.Tracker || it is Cmd.Go || it is Cmd.StoreSeen || it is Cmd.BuyNow }
    @Volatile private var storeLooking = false
    init { try { storePageIn?.yieldIf { storeLooking && urgentWaiting() } } catch (e: Exception) { } }

    /** One light look at [p]. -> true when it led to a page look (the list showed an offer that could be bought). */
    private fun lightTurn(p: Product): Boolean {
        busyWith = "looking at ${p.label}"
        try {
            close[p.id]?.let { it[2] = it[2] + 1 }
            val t0 = now()
            // 1.1.16: the answer is received only as far as it is needed (ListLook.early); every FULL_EVERY-th look of a product
            // takes it whole and checks that stopping early would have said the same
            val nth = listN.merge(p.id, 1, Int::plus) ?: 1
            val whole0 = now() < earlyOffUntil || nth % ListLook.FULL_EVERY == 1
            val raw = meter.run("list looks") { sideJoin(); if (whole0) pPage.peek(ListLook.listUrl(az(p).asin), 12_000) else pPage.peekEarly(ListLook.listUrl(az(p).asin), 12_000, p.alertCap) }
            lastAny = now()
            val r = ListLook.read(raw)
            if (r == null) { check(p); return true }
            // 1.1.10: the WHOLE look is timed (from deciding to look until the answer is in hand), and its parts apart - 1.1.9 kept only
            // Amazon's own answer time, which said 0.9 s while a look could take far longer on the phone
            val whole = now() - t0
            times.add("Amazon's offers list" + stateTag(), whole, r.bytes)
            times.add("  of it: Amazon's own answer", if (r.ms > 0) r.ms else whole)
            if (r.baseMs > 0) times.add("  of it: getting the small page ready first (only when it was not open)", r.baseMs)
            sheet.add("list looks", whole)
            close[p.id]?.let { if (it.size > 3) { it[3] = maxOf(it[3], whole); it[4] = it[4] + whole } }
            if (!r.ok) {
                // 1.1.18: "busy" (Amazon's 429 / 503) is what the pace goes by - one step slower, as you designed it (the test
                // phone: 41 such answers in 520 questions 3 s apart). Its ROBOT answer is not a matter of pace (your PC asks 63 times
                // a minute from the same internet address and gets none; a fresh browser on the test phone got none in 572): the
                // watching identity is thrown away and a fresh one carries on at once - nothing waits, nothing is asked of you.
                if (listUnread(p, r)) return false               // ("busy", or a fresh watching identity took over: nothing more this turn)
                // (1.1.16: a refusal is waited out - no whole page right behind it, unless this product is set to Buy)
                if (r.refused && !(p.buy && p.cap > 0)) return false
                check(p)                                         // this turn: the page look, as before
                return true
            }
            listRead()
            if (pace.ok()) { paceSave(); log("Amazon accepted this phone's pace for a day - trying a look every ${pace.gapMs / 1000} s now.") }
            if (listLadder.good % 50L == 1L) { listSave(); paceSave() }
            if (r.cut) cutLooks++ else { fullLooks++
                if (now() >= earlyOffUntil && !ListLook.earlyAgrees(r.offers, p.alertCap)) { earlyOffUntil = now() + 24 * 3_600_000L
                    log("Light looks: a whole answer of Amazon's offers list showed an offer that stopping early would have missed - whole answers only for a day.") } }
            val v = ListLook.verdict(r, p.alertCap)
            when (v.kind) {
                ListLook.Kind.AMAZON, ListLook.Kind.OTHER -> {
                    listNone.remove(p.id)
                    hotUntil[p.id] = now() + HOT_MS
                    // 1.1.16 (owner, 2026-12-06: make the checks cheaper): Amazon's OWN offer at or under the price that matters, for
                    // a product that is not set to Buy, needs no whole page - the list IS Amazon's word on it. It is in stock, and
                    // told once (the page is needed only to buy; it is still read once an hour as the check-up).
                    if (v.kind == ListLook.Kind.AMAZON && !p.buy) {
                        val before = store.product(p.id) ?: p
                        if (!before.buyable && !quietLook && listNews(p.asin, v.price)) { try { onSighting(p.asin, v.price) } catch (e: Exception) { }; ownSaw(p.asin, v.price) }
                        failRun.remove(p.id)
                        setSeen(before, "BUYABLE" + (v.price?.let { " at \$${money(it)}" } ?: ""), v.price, true)
                        if (before.overCap) store.update(p.id) { it.copy(overCap = false) }
                        val a = store.product(p.id) ?: return false
                        if (!quietLook) tellRestock(a, "${a.label}: in stock" + (a.price?.let { " at \$${money(it)}" } ?: "") + " (seen in Amazon's offers list)", fresh = !before.buyable)
                        return false
                    }
                    // 1.1.18: an offer Amazon shows to visitors but not to this account (see publicMiss) is not chased again and
                    // again: the ACCOUNT's own list is asked (small, every PUBLIC_ASK_MS) - the moment it carries the offer, it is bought
                    if (v.kind == ListLook.Kind.AMAZON) ListLook.amazonOid(r.offers, v.price)?.let { offerIds[p.asin] = Triple(it, v.price ?: 0.0, now()) }
                    if (v.kind == ListLook.Kind.AMAZON && publicHeld(p.asin, v.price)) { accountLook(p, v.price); return false }
                    detail("${p.label}: Amazon's offers list shows ${v.seller.ifBlank { "a seller" }} at \$${money(v.price ?: 0.0)} (${if (p.cap > 0) "your cap" else "its MSRP"} \$${money(p.alertCap)}) - looking at the page now.")
                    if (v.kind == ListLook.Kind.OTHER) listTold.remove(p.asin)      // (Amazon's own offer is not in the list now)
                    if (v.kind == ListLook.Kind.AMAZON) {
                        // Amazon's own new offer at or under the cap IS a sighting (the PC's rule, v152): the crowd and your own devices
                        // hear it now - the product's page often shows it only later
                        val before = store.product(p.id) ?: p
                        // 1.1.11: told when the offer APPEARS in the list - not again at every look while it stays there and the page
                        // has not caught up (until 1.1.10: every look, several a minute while a restock is watched closely). Gone
                        // from the list and back = a new restock = told again.
                        if (!(before.buyable) && !quietLook && listNews(p.asin, v.price)) { try { onSighting(p.asin, v.price) } catch (e: Exception) { }; ownSaw(p.asin, v.price) }
                        lookUrl = ListLook.pinUrl(az(p).asin)
                    }
                    if (tipFor?.first != p.id) tipFor = p.id to "seen in Amazon's offers list"
                    // (1.1.18: seen by the watching browser - when the signed-in browser's pages do not have it, that is counted as
                    //  "shown to visitors, not to the account" (publicMiss), not reported as a restock this device missed)
                    if (v.kind == ListLook.Kind.AMAZON && p.buy && p.cap > 0 && peekPageIn != null) {
                        val cents = Math.round((v.price ?: 0.0) * 100)
                        if (publicOnly[p.asin]?.get(0) != cents) publicOnly[p.asin] = longArrayOf(cents, now(), 0L, 0L, 0L)
                    }
                    check(p, manual = false)
                    val a = store.product(p.id)
                    if (v.kind == ListLook.Kind.AMAZON && a != null && !a.buyable && !a.purchased && !a.attempted && !a.inProgress) check(a, manual = false)   // (the ordinary page, once)
                    if (v.kind == ListLook.Kind.AMAZON && p.buy && p.cap > 0 && peekPageIn != null) {
                        val a2 = store.product(p.id)
                        if (a2 != null && !a2.buyable && !a2.purchased && !a2.attempted && !a2.inProgress) publicMiss(a2, v.price) else publicOnly.remove(p.asin)
                    }
                    return true
                }
                ListLook.Kind.OVER -> { publicGone(p); listNone.remove(p.id); listTold.remove(p.asin); seenLight(p, (if (p.cap > 0) "for sale over your cap" else "in stock - no cap set") + (v.price?.let { " (\$${money(it)})" } ?: ""), v.price, true) }
                ListLook.Kind.NONE -> { publicGone(p); listNone[p.id] = now(); listTold.remove(p.asin); seenLight(p, "out of stock", null, false) }
            }
            return false
        } finally { busyWith = "idle" }
    }

    /** An answer of Amazon's offers list that could not be read - from the product's own turn AND from the list asked beside the page
     *  when an alert comes in (hinted). 1.1.18 (found by the phone test t8j on the test phones that keep two browsers: a tracker's
     *  alert asked the list beside the page, and a robot answer there still went the old way - quiet for hours - past the fresh
     *  identity): ONE rule for both. -> true when nothing more is to be done for it this turn ("busy", or a fresh identity took over). */
    private fun listUnread(p: Product, r: ListLook.Read): Boolean {
        if (r.busy) { busyAnswers++; pace.refused(); paceSave(); listLadder.fail(r.why, false); listSave(); return true }
        if (r.refused) {
            robotAnswers++
            if (fresh()) { detail("Amazon refused the watching browser's quick look (${r.why}) - it carries on with a fresh identity."); return true }
            // (no fresh identity helped, or this device has one browser only: the pace goes one step slower, as since 1.1.16)
            pace.refused(); paceSave()
        }
        if (listLadder.fail(r.why, r.refused)) {
            if (r.refused) listRefused(p, r)
            else log("Light looks: Amazon's offers list could not be read (${r.why}) - every look is the page look for a while; the list is tried again by itself.")
        }
        listSave()
        return false
    }
    /** ... and one that was read (from either way): the list works; a fresh identity that is answered has done its job. */
    private fun listRead() {
        listLadder.ok()
        if (freshPending) { freshPending = false; freshWorked++ }
        freshRow = 0
    }

    private fun seenLight(p: Product, text: String, price: Double?, over: Boolean) {
        failRun.remove(p.id)
        if (store.settings().cooldownStreak > 0) store.setSettings { it.copy(cooldownStreak = 0) }
        val before = store.product(p.id) ?: p
        setSeen(before, text, price, false)
        if (over && !(before.buyable || before.overCap) && !quietLook && overNews(p.asin, price)) try { onSighting(p.asin, price) } catch (e: Exception) { }
        if (over != (store.product(p.id)?.overCap ?: false)) store.update(p.id) { it.copy(overCap = over) }
    }

    // 1.1.11 (the PC's record, 2026-11-30: 55 crowd messages from 8 devices, 26 of the PC's looks spent on offers OVER every cap - a
    // reseller's standing offer that phones reported again and again: each time one look could not be read, the same offer looked "new"
    // at the next one). An offer over THIS device's cap is told to the crowd once per price: the same price again within OVER_SAME_MS is
    // the same standing offer, not news. An offer AT or UNDER the cap - a restock someone can buy - is told at every change, as before.
    private val listTold = HashMap<String, Pair<Double, Long>>()
    private fun listNews(asin: String, price: Double?): Boolean {
        val pr = price ?: return true
        val was = listTold[asin]
        if (was != null && now() - was.second < LIST_SAME_MS && Math.abs(was.first - pr) < 0.011) { listTold[asin] = pr to was.second; return false }
        listTold[asin] = pr to now()
        return true
    }
    private val overTold = HashMap<String, Pair<Double, Long>>()
    private fun overNews(asin: String, price: Double?): Boolean {
        val pr = price ?: return true
        val was = overTold[asin]
        if (was != null && now() - was.second < OVER_SAME_MS && Math.abs(was.first - pr) < maxOf(0.011, pr * 0.005)) return false
        overTold[asin] = pr to now()
        return true
    }

    /** For the report: the light look, how long looks take, the turns, what was watched closely. */
    fun lightText(): String = listOf(
        listLadder.text() + (if (!pPage.canPeek()) " (this phone's browser cannot ask for it - every look is the page look)" else ""),
        "Amazon's pages while the quick look does not work (1.1.19): one at least every ${pageFloorMs(s().dataTier, meter.of("looks"), meter.count("looks")) / 1000} s (your data limit / what a page costs here); looked at that way $pageFloorLooks time(s); the page's way now: " +
            listOf("the watching browser as a tablet", "the watching browser as a desktop", "the signed-in browser")[amzWay.coerceIn(0, 2)] + " (changed $amzWaySteps time(s))",
        times.text(),
        sheet.text(),
        "Your phones take turns (1.1.9): " + (if (turnNow.second > 1) "this phone is number ${turnNow.first + 1} of ${turnNow.second} watching now - each looks at every product once a round, at its own moment of the round"
            else "no other phone of yours is watching now - this phone looks at every product once a round"),
        "Watched closely after a report (1.1.9: the offers list every ${CLOSE_EVERY_MS / 1000} s for ${CLOSE_FOR_MS / 60_000} min, at most $CLOSE_PER_HOUR an hour): now ${close.size}; " +
            (if (closeDone.isEmpty()) "none finished since the app started" else "the last ones:\n  " + closeDone.toList().takeLast(8).joinToString("\n  ")),
        "From seeing it to the order (1.1.9; the last checkouts on this phone): " + (if (buyTimes.isEmpty()) "none since the app started" else "\n  " + buyTimes.toList().joinToString("\n  ")),
        "From an alert to the first action (1.1.14: a tracker's alert or your PC's signal goes straight to the page; Amazon's offers list is asked at the same moment): " + alertTimesText(),
        "The last checkouts at the other stores, step by step (1.1.15; seconds since the checkout began): " + stepRunsText(),
        "Lines to take out of a store's cart at the next checkout there (1.1.15): " + leftText(),
        storesText(),
        Central.text(now()),
        "Store links (1.1.20): ${Stores.linkOver.size} set by you (shared with your linked devices), ${Stores.central.size} approved for everyone; the project's home: ${Home.SITE}",
        "How each store is shown this device (1.1.14: \"tablet\" = what it is; \"desktop\" = a Windows PC, as until 1.1.13; changed by itself after $FACE_FAILS looks in a row that could not be read): " + facesText(),
        "Quick checks of the other stores (1.1.14: one small request for all of a store's products - the page is opened only when it shows one in stock): " + storeLightText(),
        firstText(),
        pace.text(),
        watchText(),
        signText(),
        SignWays.text(store),
        "Warnings answered (1.1.19: asked once, kept): " + (Warnings.done(store).entries.joinToString("; ") { "${it.key.replace("|", " ")} -> ${it.value}" }.ifBlank { "none" }) + "; warnings open now: " + (Warnings.kept(store).joinToString("; ") { "${it.kind.ifBlank { "note" }} ${it.asin} ${it.arg}".trim() }.ifBlank { "none" }),
        routesText(),
        waysText(),
        budget.text(s().dataTier),
        "Quick looks received only as far as needed (1.1.16): $cutLooks; whole answers: $fullLooks" + (if (now() < earlyOffUntil) " - stopping early is OFF for a day (a whole answer showed an offer it would have missed)" else "")
    ).joinToString("\n")

    private val buyTimes = ArrayDeque<String>()
    private val stepRuns = java.util.ArrayDeque<Pair<String, MutableList<String>>>()
    fun stepRunsText(): String = synchronized(stepRuns) { if (stepRuns.isEmpty()) "none since the app started" else stepRuns.toList().joinToString("") { (h, l) -> "\n  $h:" + l.toList().joinToString("") { "\n    $it" } } }
    private var sawAt = 0L

    // ------------------------------------------------------------------ 1.1.11: the other stores (core/Stores.kt, core/StoreRun.kt)
    // Owner, 2026-11-29: "the phones should have the ability to checkout and see all stores, not just amazon (though it is primary)".
    // A product's other-store links (from the central list, or from your own PC) are READ by this device and BOUGHT at, with the
    // desktop's own page parts and money checks. What keeps it safe and cheap:
    //  - Amazon first (see step()); a store's page only on Wi-Fi unless you allow mobile data; never while a PC of yours is watching
    //    (it reads those stores every few seconds and this device shows its readings);
    //  - nothing is bought at a store until YOU switch that store on (Settings, Other stores) - and never while a linked PC buys
    //    (it does those stores itself; two devices in one store cart would spoil each other's order);
    //  - a human / security check or a sign-in is never answered: that store rests and you are told once.
    private val storeLookAt = HashMap<String, Long>()             // "<product id>|<store>" -> this device's own last look there
    private var storeAny = 0L                                     // this device's last own look at any other store
    @Volatile private var storePageBytes = STORE_PAGE_GUESS.toDouble()   // what a store page costs here: measured, the newer looks weigh more
    @Volatile private var storePagesMeasured = 0
    // (read by the Settings screen and the report while the watcher's own thread writes them: the kind of map that allows it)
    private val storeRest = java.util.concurrent.ConcurrentHashMap<String, Long>()   // store -> none of its pages until then (it showed a check)
    private val storeRestN = HashMap<String, Int>()
    private val unreadTold = HashMap<String, Long>()
    private val storeNeed = HashMap<String, Long>()               // store -> the last "it needs you" message (a check: once a day; a sign-in / payment: once in 6 hours)
    private val storeIn = HashMap<String, Long>()                 // "<id>|<store>" -> in stock at or under the cap there since
    private val storeTold = HashMap<String, Long>()               // "<id>|<store>" -> the restock (its start) you were told about
    private val storeFail = HashMap<String, Pair<Int, Long>>()    // "<id>|<store>" -> (checkouts that failed in a row, none before)
    private val storeOver = HashMap<String, Long>()               // "<id>|<store>" -> a checkout found it over the cap: held until
    private val knownInTried = HashMap<String, Long>()            // 1.1.12: "<id>|<store>" -> the reading (its time) that was already acted on
    private val storeCheckAt = HashMap<String, Long>()            // 1.1.14: "<id>|<store>" -> a check / sign-in there stopped its look or its checkout at
    private val storeAgain = HashMap<String, Long>()              // "<id>|<store>" -> a checkout there failed: looked at again at this time (not at its usual turn)
    private val storeStats = java.util.concurrent.ConcurrentHashMap<String, IntArray>()   // store -> looks, in stock, over the cap, sold out, not read, wrong page, checks, checkouts, bought
    private val storeLast = java.util.concurrent.ConcurrentHashMap<String, String>()      // store -> the last look, in words
    private fun stat(key: String, i: Int) { storeStats.getOrPut(key) { IntArray(9) }[i]++ }

    private fun identityAt(p: Product, link: Stores.Link): (String, String?) -> String = { title, sku -> Stores.identityProblem(p, link.store, link.url, title, sku, store.products()) }

    /** May this device BUY this product at that store now? The Amazon rules (your Buy switch, a cap, the one-order lock, the purchase
     *  limit) and: the store was switched on by you; no linked PC buys; no sign-in is waited for there; no wait after a failure. */
    private fun canBuyAt(p: Product, key: String): Boolean {
        val st = s()
        if (!Limit.mayBuy(boughtOf(p), master())) return false
        if (!(st.buying && p.buy && !p.attempted && !p.purchased && p.cap > 0)) return false
        if (key !in st.storeBuy) return false
        if (centralOff("buy_$key", "buying at ${Stores.byKey(key)?.name ?: key}")) return false      // (1.1.20: you are told of the restock as for a product you buy yourself)
        if (desktopBuys() || !(overrideDesk == p.id || mayBuyHere())) return false
        if (now() < (storeFail["${p.id}|$key"]?.second ?: 0L)) return false
        val si = st.storeSigninAt[key] ?: 0L
        return !(si > 0 && now() - si < STORE_HOLD_MS)
    }

    /** The other stores' turn: the link whose last reading is the oldest, when one is due. -> true when a page was looked at. */
    private fun storeTurn(watched: List<Product>, net: String?, bat: Pair<Int?, Boolean>, batMs: Long, slack: Boolean): Boolean {
        val st = s()
        if (!st.storesWatch) return false
        // 1.1.12 (owner, 2026-12-03: the PC was stopped, a product set to Buy stood "in stock at Walmart" on this phone - and the phone
        // did not go there: "it should not have to wait several minutes before trying to checkout"). A product this device may BUY at
        // a store, that the newest reading here shows IN STOCK there at or under the cap - whoever read it (your PC, another
        // Restalker, this phone earlier) and whenever you set it to Buy - is looked at there NOW: no turn, no gap between store
        // pages, the PC watching or not, on mobile data too. Once per reading: the look itself makes the next reading.
        if (st.buying && net != null) for (p in watched) {
            if (!p.buy || p.cap <= 0 || p.purchased || p.attempted) continue
            for (l in linksOf(p)) {
                val k = "${p.id}|${l.store.key}"
                if (l.st != "in" || l.store.key !in st.storeBuy || now() < (storeRest[l.store.key] ?: 0L) || userAt == l.store.key) continue
                if (l.price != null && l.price > p.cap + 0.001) continue
                if (l.at <= (knownInTried[k] ?: 0L) || now() - (storeLookAt[k] ?: 0L) < STORE_KNOWN_GAP_MS) continue
                knownInTried[k] = l.at
                detail("${p.label}: shown in stock at ${l.store.name} and set to Buy - looking there now.")
                storeLook(p, l, "it was shown in stock")
                return true
            }
        }
        // (1.1.19, owner: the other stores' own "also on mobile data" switch was "redundant or conflicting with the wifi only button" -
        //  ONE switch decides: Wi-Fi only. Off = the stores are looked at on mobile data too, within their 3 MB an hour.)
        if (!(net == "wifi" || !st.wifiOnly)) return false
        if (try { pcWatches() } catch (e: Exception) { false }) return false          // (your PC reads them, far more often)
        // a checkout there just failed while the product was in stock: its page is looked at again as soon as the short wait after
        // the failure is over - a restock does not wait for the link's usual turn (10 minutes) or for the gap between store pages
        val retry = storeAgain.entries.firstOrNull { it.value <= now() }?.key
        if (retry != null) {
            storeAgain.remove(retry)
            for (p in watched) for (l in linksOf(p)) if ("${p.id}|${l.store.key}" == retry && now() >= (storeRest[l.store.key] ?: 0L) && userAt != l.store.key) { storeLook(p, l, null); return true }
        }
        if (storeLightTurn(watched, net, bat)) return true
        val gap = storeGap(net, bat, batMs)
        if (now() - storeAny < gap) return false
        var best: Pair<Product, Stores.Link>? = null; var bestAge = -1.0
        for (p in watched) for (l in linksOf(p)) {
            if (now() < (storeRest[l.store.key] ?: 0L) || userAt == l.store.key) continue
            if (l.st == "gone" && now() - maxOf(storeLookAt["${p.id}|${l.store.key}"] ?: 0L, l.at) < GONE_EVERY_MS) continue
            val last = maxOf(storeLookAt["${p.id}|${l.store.key}"] ?: 0L, l.at)
            val age = now() - last
            if (age < maxOf(STORE_EVERY_MS, batMs) * (if (slack) 1 else 2)) continue
            // within the data budget the pages are few: what this device could BUY there (the product is set to Buy and you switched
            // that store on) comes round STORE_BUY_WEIGHT times as often as what it can only tell you about - a restock it may buy
            // is the one that must not be found late. Nothing is left out: the longer a page waits, the more it counts.
            val w = if (st.buying && p.buy && p.cap > 0 && !p.purchased && !p.attempted && l.store.key in st.storeBuy) STORE_BUY_WEIGHT else 1.0
            if (age * w > bestAge) { bestAge = age * w; best = p to l }
        }
        val b = best ?: return false
        storeLook(b.first, b.second, null)
        return true
    }

    // 1.1.14: the QUICK check (core/StoreLight.kt) - one small request for all of a store's watched products. "Not in stock" / "over
    // your cap" is written down as that store's newest reading (its page then is not due); "in stock" sends the PAGE look there at
    // once, and only the page decides and buys. A store whose quick check could not be read LIGHT_FAILS times in a row keeps the
    // page looks alone for LIGHT_OFF_MS, then it is tried again by itself.
    private val lightAt = HashMap<String, Long>()
    private val lightOff = HashMap<String, Long>()
    private val lightFails = HashMap<String, Int>()
    private val lightIn = HashSet<String>()                      // "<id>|<store>": in stock by the quick check - its page was sent for
    private val lightStats = java.util.concurrent.ConcurrentHashMap<String, IntArray>()   // store -> asked, read, not read, led to a page look
    private val lightLast = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun storeLightText(): String = Stores.ALL.filter { StoreLight.supports(it.key) }.joinToString("; ") { s ->
        val a = lightStats[s.key]
        "${s.name}: " + (if (a == null) "not asked yet" else "${a[0]} asked, ${a[1]} read, ${a[2]} not read, ${a[3]} led to a page look") +
            (lightLast[s.key]?.let { " - last: $it" } ?: "") + (if (now() < (lightOff[s.key] ?: 0L)) " - RESTING (page looks only) for ${(lightOff[s.key]!! - now()) / 60_000} more min" else "") }
    // 1.1.15: what the quick checks taught this device (store_ids.json): Best Buy's number for a link that carries none; the other
    // numbers GameStop knows a product by (its cart shows another one than its link); and the newest price each quick check gave.
    private val storeIds: HashMap<String, String> = HashMap<String, String>().also { m ->
        try { (MiniJson.obj(store.readFile("store_ids.json") ?: "")?.get("ids") as? Map<*, *>)?.forEach { (k, v) -> if (v is String && Regex("[0-9]{4,12}").matches(v)) m[k.toString()] = v } } catch (e: Exception) { } }
    private val storeAlts: HashMap<String, List<String>> = HashMap<String, List<String>>().also { m ->
        try { (MiniJson.obj(store.readFile("store_ids.json") ?: "")?.get("alts") as? Map<*, *>)?.forEach { (k, v) -> (v as? List<*>)?.map { it.toString() }?.filter { Regex("[0-9]{4,12}").matches(it) }?.let { m[k.toString()] = it } } } catch (e: Exception) { } }
    private fun idsSave() { try { store.writeFile("store_ids.json", MiniJson.write(mapOf("ids" to storeIds, "alts" to storeAlts))) } catch (e: Exception) { } }
    private val quickPrice = HashMap<String, Pair<Double, Long>>()          // "<id>|<store>" -> (price, when)
    private val quickInAt = HashMap<String, Long>()                         // "<id>|<store>" -> when its quick check last said "in stock"
    private val idTried = HashMap<String, Long>()                           // a link whose number was asked for (not again for a while)
    private val goneTold = HashSet<String>()
    private fun lightId(s: Stores.S, url: String): String? = StoreLight.id(s, url) ?: storeIds["${s.key}|$url"]
    /** The other numbers [link]'s store knows the product by (GameStop), for the checkout's cart. */
    private fun altsOf(link: Stores.Link): List<String> {
        val id = lightId(link.store, link.url) ?: return emptyList()
        // (GameStop: every number of the product; Best Buy: the number this device learnt for a link that carries none)
        return (storeAlts["${link.store.key}|$id"] ?: emptyList()) + (if (StoreLight.id(link.store, link.url) == null) listOf(id) else emptyList())
    }
    private fun knownPriceOf(p: Product, key: String): Double? = quickPrice["${p.id}|$key"]?.takeIf { now() - it.second < QUICK_PRICE_MS }?.first
    /** The store says the product's page does not exist: written down as that (its own reading), and told once as a warning. */
    private fun storeGone(p: Product, s: Stores.S, by: String) {
        val k = "${p.id}|${s.key}"
        lightIn.remove(k); storeIn.remove(k); storeAgain.remove(k)
        store.update(p.id) { Stores.seen(it, s.key, "gone", null, now()) }
        if (goneTold.add(k)) {
            detail("${p.label} at ${s.name}: ${s.name} says this product page does not exist ($by) - kept as that; looked at again now and then.")
            try { Warnings.add(store, p.asin, p.label, Warnings.words(Warnings.GONE, s.key), now(), Warnings.GONE, s.key) } catch (e: Exception) { }
        }
    }

    private fun storeLightTurn(watched: List<Product>, net: String?, bat: Pair<Int?, Boolean>): Boolean {
        val every = if (net != "wifi") STORE_LIGHT_MOBILE_MS else if (bat.second) STORE_LIGHT_MS else STORE_LIGHT_BATTERY_MS
        for (s in Stores.ALL) {
            val key = s.key
            if (!StoreLight.supports(key) || userAt == key) continue
            if (now() < (storeRest[key] ?: 0L) || now() < (lightOff[key] ?: 0L) || now() - (lightAt[key] ?: 0L) < every) continue
            // (1.1.15: every product with a link there - the watched ones first. It is ONE request for all of them, and a product
            //  that is not watched gets its first price and stock from it: no row stays "not read yet".)
            val all = watched + store.products().filter { p -> !p.watch && watched.none { it.id == p.id } }
            val rows = ArrayList<Triple<Product, Stores.Link, String>>()
            var learn: Pair<Product, Stores.Link>? = null
            for (p in all) for (l in linksOf(p)) if (l.store.key == key) {
                val id = lightId(s, l.url)
                if (id != null) rows.add(Triple(p, l, id))
                else if (key == "bestbuy" && learn == null && p.watch && now() - (idTried[l.url] ?: 0L) > ID_RETRY_MS) learn = p to l
            }
            // Best Buy's newer links carry no number: the product page's own text names it - asked for as a small request (nothing is
            // drawn), one link a turn, and kept
            learn?.let { (p, l) ->
                idTried[l.url] = now(); lightAt[key] = now()
                busyWith = "quick check at ${s.name}"
                val res = try { sPage.images(false); sPage.face(faceOf(key)); storeLooking = true
                    meter.run("store quick checks") { sPage.fetchText(StoreLight.base(s), l.url, 12_000) } } catch (e: Exception) { null } finally { storeLooking = false }
                val num = if (res != null && res.first in 200..299) StoreLight.bestbuySku(res.second) else null
                if (num != null) { storeIds["$key|${l.url}"] = num; idsSave(); lightAt.remove(key); detail("${p.label}: ${s.name}'s number for it is $num (from its page's own text) - its quick check covers it from now on.") }
                else detail("${p.label}: ${s.name}'s number for it could not be read (" + (if (res == null) "no answer" else "the store answered ${res.first}, ${res.second.length} letters") + ") - its page is looked at as before; asked again later.")
                busyWith = "idle"
                return true
            }
            if (rows.isEmpty()) continue
            var place: Map<String, String>? = null
            if (key == "target") {
                place = try { StoreLight.targetPlace(sPage.cookies("https://www.target.com")) } catch (e: Exception) { null }
                // (Target answers for a place - a store and its zip. This browser's own one is used when Target's pages have set it;
                //  until then a fixed real store: "any real store answers for the online stock" - the PC's own rule, and read so on
                //  a test phone on 2026-12-06. The tests' browser has no cookies at all: there Target keeps the page looks.)
                if (place == null && (try { sPage.cookies("https://www.target.com") } catch (e: Exception) { "" }).isNotBlank()) place = StoreLight.TARGET_ANY_PLACE
                if (place == null) { lightLast[key] = "not asked yet - this browser has not been at Target yet; its pages are looked at as before"; continue }
            }
            val ids = rows.map { it.third }.distinct()
            lightAt[key] = now()
            busyWith = "quick check at ${s.name}"
            val t0 = now()
            val st = lightStats.getOrPut(key) { IntArray(4) }; st[0]++
            val got = LinkedHashMap<String, StoreLight.Seen>()
            var res: Pair<Int, String>? = null; var asked = 0; var yielded = false; var refusedBy = 0
            val per = if (key == "gamestop") 20 else if (key == "target") 24 else 40
            try {
                sPage.images(false); sPage.face(faceOf(key)); storeLooking = true
                for (chunk in ids.chunked(per)) {
                    val url = StoreLight.url(s, chunk, place) ?: continue
                    asked++
                    res = meter.run("store quick checks") { sPage.fetchText(StoreLight.base(s), url, 10_000) }
                    val r = res
                    if (r == null) { yielded = urgentWaiting(); break }
                    // (1.1.15: a store that REFUSES its quick check for this browser - read on a test phone: Target answered 435 -
                    //  is not asked again and again: its pages are looked at as before, and the quick check rests for 2 hours)
                    if (r.first in REFUSED_HTTP) { refusedBy = r.first; break }
                    if (r.first !in 200..299 && !(key == "target" && r.second.contains("No product found with tcin"))) break
                    got.putAll(StoreLight.read(key, r.second))
                    if (key == "gamestop") {
                        var changed = false
                        for ((id, set) in StoreLight.alts(key, r.second)) { val l = set.toList(); if (storeAlts["$key|$id"] != l) { storeAlts["$key|$id"] = l; changed = true } }
                        if (changed) idsSave()
                    }
                }
                // Best Buy: the products its price request did not answer for get their button word from its second small request
                val need = StoreLight.unanswered(key, ids, got)
                if (need.isNotEmpty() && got.isNotEmpty() && !yielded) StoreLight.url2(s, need)?.let { u2 ->
                    val r2 = meter.run("store quick checks") { sPage.fetchText(StoreLight.base(s), u2, 10_000) }
                    if (r2 != null && r2.first in 200..299) for ((k2, v2) in StoreLight.read(key, r2.second)) if (k2 in need && v2.state != "none")
                        got[k2] = StoreLight.Seen(v2.state, v2.price ?: got[k2]?.price, v2.name)
                }
            } catch (e: Exception) { res = null } finally { storeLooking = false }
            sheet.add("quick checks of the other stores", now() - t0)
            if (yielded) { st[0]--; lightAt.remove(key); busyWith = "idle"; return true }       // (set aside for a restock alert)
            if (got.isEmpty()) {
                st[2]++
                val r = res
                val why = when { r == null -> "no answer"; r.first !in 200..299 -> "the store answered ${r.first}"; else -> "the answer had no product data (${r.second.length} letters, begins: ${r.second.take(60).replace(Regex("\\s+"), " ")})" }
                lightLast[key] = "${ago(t0)} not read - $why"
                if (refusedBy != 0) { lightFails.remove(key); lightOff[key] = now() + LIGHT_REFUSED_MS; busyWith = "idle"
                    detail("${s.name}: it refuses its quick check for this browser right now (it answered $refusedBy) - its pages are looked at as before; the quick check is tried again in ${LIGHT_REFUSED_MS / 60_000} min.")
                    return true }
                val n = (lightFails[key] ?: 0) + 1; lightFails[key] = n
                if (n >= LIGHT_FAILS) { lightFails.remove(key); lightOff[key] = now() + LIGHT_OFF_MS
                    detail("${s.name}: its quick check could not be read $n times in a row ($why) - its pages are looked at as before; the quick check is tried again in ${LIGHT_OFF_MS / 60_000} min.") }
                busyWith = "idle"; return true
            }
            st[1]++; lightFails.remove(key)
            var ins = 0; var named = 0; var gone = 0
            for ((p0, l, id) in rows) {
                val seen = got[id]; val k = "${p0.id}|$key"
                seen?.price?.let { quickPrice[k] = it to now() }
                when (StoreLight.verdict(seen, lookCap(p0))) {
                    "none" -> {}
                    "gone" -> { named++; gone++; storeGone(p0, s, "its quick check") }
                    "in" -> { named++; ins++
                        if (!p0.watch) { store.update(p0.id) { Stores.seen(it, key, "in", seen?.price, now()) }; continue }      // (not watched: written down, nothing more)
                        quickInAt[k] = now()
                        if (lightIn.add(k)) {
                            st[3]++
                            val unread0 = storeStats[key]?.get(4) ?: 0
                            detail("${p0.label}: ${s.name}'s quick check shows it in stock" + (seen?.price?.let { " at \$${money(it)}" } ?: "") + " - looking at its page now.")
                            storeLook(store.product(p0.id) ?: p0, l, "its quick check showed it in stock")
                            // (the page could not be read - Best Buy cuts the connection of a page now and then: the quick check's
                            //  own reading is written down, so the row says what the store says, and the page is sent for again)
                            if ((storeStats[key]?.get(4) ?: 0) > unread0) { lightIn.remove(k); store.update(p0.id) { Stores.seen(it, key, "in", seen?.price, now()) } }
                        }
                    }
                    else -> { named++
                        val v = if (StoreLight.verdict(seen, lookCap(p0)) == "over") "over" else "out"
                        lightIn.remove(k); storeIn.remove(k); storeAgain.remove(k); goneTold.remove(k)
                        store.update(p0.id) { Stores.seen(it, key, v, seen?.price, now()) }
                    }
                }
            }
            lightLast[key] = "${ago(t0)} read in ${tenths(now() - t0)} ($asked request(s)): $named of ${rows.size} products named, $ins in stock" + (if (gone > 0) ", $gone that ${s.name} says do not exist" else "")
            busyWith = "idle"
            return true
        }
        return false
    }

    /** The least time between two store pages of the usual round: the fixed floors, and what the data budget allows for pages of
     *  the size measured on this device. */
    private fun storeGap(net: String?, bat: Pair<Int?, Boolean>, batMs: Long): Long {
        val mbH0 = if (net != "wifi") STORE_MB_H_MOBILE else if (bat.second) STORE_MB_H_CHARGING else STORE_MB_H_BATTERY
        // 1.1.16: the other stores' pages get at most STORE_SHARE of your data limit (Settings) - Amazon stays first
        val mbH = if (budgetOn) minOf(mbH0, DataBudget.perHour(s().dataTier) / 1_048_576.0 * STORE_SHARE) else mbH0
        val budget = (storePageBytes / (mbH * 1_048_576.0) * 3_600_000.0).toLong()
        return maxOf(if (bat.second) STORE_GAP_MS else STORE_GAP_BATTERY_MS, batMs, budget)
    }

    /** One look at a product's page at another store, and what follows from it: the reading is written down, a restock is told to
     *  you and to the crowd once, and it is bought when you set it to Buy and switched that store on. */
    private fun storeLook(p0: Product, link: Stores.Link, tip: String?, quiet: Boolean = false) {
        val key = link.store.key; val k = "${p0.id}|$key"; val name = link.store.name
        busyWith = "looking at ${p0.label} at $name"
        val t0 = now()
        storeLookAt[k] = t0; storeAny = t0
        knownInTried[k] = maxOf(knownInTried[k] ?: 0L, link.at)        // (1.1.12: this reading is being acted on now, whoever asked for the look)
        var look: StoreRun.Look
        val bytes0 = meter.of("store looks")
        // 1.1.18 (read on the real store from a test phone, 2026-12-13: Best Buy refuses its PRODUCT pages to an app's browser every
        // time - as what the device is, as a PC, and as a small request - while its own quick check read 5,851 of 5,853 times and
        // its add-to-cart request, its cart and its checkout answer): on a phone Best Buy's product page is not asked for at all.
        // What its own quick check says IS the reading (in stock / price), and a checkout starts with Best Buy's own add-to-cart
        // request (StoreRun). A link whose number is not known yet, or a quick check that is resting, keeps the page look.
        if (key == "bestbuy" && lightId(link.store, link.url) != null && now() >= (lightOff[key] ?: 0L)) {
            bbNoPage++
            // (a reading another of your devices or another Restalker made a moment ago counts like the quick check's own)
            if (link.st == "in" && link.price != null && now() - link.at < QUICK_IN_MS && now() - (quickInAt[k] ?: 0L) >= QUICK_IN_MS) { quickInAt[k] = link.at; quickPrice[k] = link.price to link.at }
            val kp = knownPriceOf(p0, key)
            if (now() - (quickInAt[k] ?: 0L) >= QUICK_IN_MS || kp == null) {
                // (no reading of the last minutes: the quick check is asked at the very next turn; it comes back here when it says "in stock")
                lightAt.remove(key); lightIn.remove(k); storeAny = 0L; busyWith = "idle"
                detail("${p0.label} at $name: its quick check is asked now (Best Buy's product pages are not opened on a phone).")
                return
            }
            look = if (kp > lookCap(p0) + 0.001) StoreRun.Look("over", kp, "in stock at \$${money(kp)} - over your cap (Best Buy's own quick check)")
                   else StoreRun.Look("in", kp, "in stock at \$${money(kp)} (Best Buy's own quick check)")
        } else
        try {
            sPage.images(false)
            sPage.face(faceOf(key))
            storeLooking = tip == null                 // (a routine look gives way to a restock alert; a look an alert asked for does not)
            look = try { meter.run("store looks") { StoreRun(sPage, clock, link.store).look(link.url, lookCap(p0), identityAt(p0, link), knownPriceOf(p0, key)) } } finally { storeLooking = false }
            // (1.1.15: Best Buy's number for a link that carries none - the page said it; its quick check covers the product from now on)
            look.sku?.let { n -> if (key == "bestbuy" && StoreLight.id(link.store, link.url) == null && Regex("[0-9]{5,9}").matches(n) && storeIds["$key|${link.url}"] != n) { storeIds["$key|${link.url}"] = n; idsSave() } }
            if (look.state == "unread" && tip == null && urgentWaiting()) {
                // (set aside for the alert - not a failed look: it is looked at again at its next turn)
                storeLookAt.remove(k); storeAny = 0L; busyWith = "idle"
                detail("${p0.label} at $name: the look was set aside for a restock alert.")
                return
            }
            // 1.1.15 (Best Buy cuts the connection of about every second page - on this phone and on the PC's browsers alike: "Webpage
            // not available"): a page the browser could not LOAD is not the store's answer - it is asked for again at once, once
            var cut = false
            if (look.state == "unread" && !(tip == null && urgentWaiting()) && Regex("Webpage not available|chrome-error", RegexOption.IGNORE_CASE).containsMatchIn(try { sPage.facts() } catch (e: Exception) { "" })) {
                detail("${p0.label} at $name: the page did not load (the connection was cut) - asked for again at once.")
                look = try { storeLooking = tip == null; meter.run("store looks") { StoreRun(sPage, clock, link.store).look(link.url, lookCap(p0), identityAt(p0, link), knownPriceOf(p0, key)) } } finally { storeLooking = false }
                cut = look.state == "unread" && Regex("Webpage not available|chrome-error", RegexOption.IGNORE_CASE).containsMatchIn(try { sPage.facts() } catch (e: Exception) { "" })
            }
            // 1.1.15 (read on a test phone against the real store, 2026-12-06: Best Buy cuts the connection of its PRODUCT pages while
            // its cart, its checkout and its own small requests answer): a product this device may buy there, that Best Buy's own
            // quick check showed IN STOCK at or under the cap a moment ago, is not lost to a page that will not load - the checkout
            // goes on without that page (StoreRun: Best Buy's own add-to-cart request; the cart and the checkout then show and
            // check the product, its number, its name and its price exactly as always).
            if (cut && key == "bestbuy" && !quiet) {
                val kp = knownPriceOf(p0, key)
                if (now() - (quickInAt[k] ?: 0L) < QUICK_IN_MS && kp != null && p0.cap > 0 && kp <= p0.cap + 0.001 && lightId(link.store, link.url) != null && canBuyAt(p0, key)) {
                    faceNote(key, false); stat(key, 0); stat(key, 4)
                    if (k !in storeIn) { storeIn[k] = now(); storeFail.remove(k); try { onStoreSighting(p0.asin, name, kp) } catch (e: Exception) { } }
                    log("${p0.label}: in stock at $name at \$${money(kp)} by $name's own quick check - its page cannot be loaded (the connection is cut), so the checkout goes on without it.")
                    storeBuy(store.product(p0.id) ?: p0, link, kp)
                    busyWith = "idle"; return
                }
            }
            if (look.state == "unread") look = StoreRun.Look("unread", null, look.text + (try { sPage.facts() } catch (e: Exception) { "" }).let { if (it.isBlank()) "" else " [$it]" })
            faceNote(key, look.state != "unread" && look.state != "check")       // (a robot check counts against the face it was shown to)
        } catch (e: Exception) { look = StoreRun.Look("unread", null, "the look stopped: ${e.message?.take(80)}") }
        // 1.1.16 (data: a store page cost about 1.7 MB on a tester's phone): a look needs the page only until it has its answer -
        // the page is stopped right here, unless the product is about to be bought there (then the page is needed whole)
        if (!(look.state == "in" && canBuyAt(p0, key)) && !look.text.endsWith("(Best Buy's own quick check)")) try { sPage.stop() } catch (e: Exception) { }
        // what this page cost (the newer looks weigh more: a browser that has a store's scripts in its cache pays less)
        (meter.of("store looks") - bytes0).takeIf { it > 0 }?.let { used ->
            storePageBytes = if (storePagesMeasured == 0) used.toDouble() else storePageBytes * 0.7 + used * 0.3
            storePagesMeasured++
        }
        sheet.add("looking at the other stores", now() - t0)
        stat(key, 0)
        storeLast[key] = "${ago(t0)} ${p0.label}: ${look.text}"
        when (look.state) {
            "check", "signin" -> {
                if (storeBuyPageIn != null) {
                    // 1.1.18: this look was made by the WATCHING browser (not signed in anywhere). A store's check on it is not a
                    // matter for you: the watching identity is thrown away for a fresh one; only when that does not help do the
                    // store's pages rest. Your sign-ins live in the other browser and are checked there (storeSignTurn).
                    stat(key, 6)
                    val made = fresh()
                    val n = (storeRestN[key] ?: 0) + 1; storeRestN[key] = n
                    val rest = minOf(STORE_REST_MAX_MS, STORE_REST_MS * (1L shl minOf(n - 1, 2)))
                    if (!made) storeRest[key] = now() + rest
                    detail("$name: ${look.text} (shown to the watching browser) - " + (if (made) "it carries on with a fresh identity." else "$name's pages rest ${rest / 60_000} min on this device."))
                    busyWith = "idle"; return
                }
                // never answered. That store's pages rest (30 min, doubling to 2 h); you are told at most once a day per store
                stat(key, 6)
                storeCheckAt[k] = now()
                if (look.state == "signin") Stores.unsign(store, key)
                val n = (storeRestN[key] ?: 0) + 1; storeRestN[key] = n
                val rest = minOf(STORE_REST_MAX_MS, STORE_REST_MS * (1L shl minOf(n - 1, 2)))
                storeRest[key] = now() + rest
                // You are told only about a store you switched on for buying here (there it stands between you and an order) - and
                // then once a day: a store that shows its check to every look of this device's browser must not nag you. A store
                // that is only watched rests quietly: Settings, Other stores says so, and the report keeps the line.
                val mine = key in s().storeBuy
                val line = "$name: ${look.text}. Restalker never answers it - $name's pages rest ${rest / 60_000} min on this device."
                // (1.1.17: said once when it starts, not at every try)
                if (mine && n == 1) log(line) else detail(line)
                if (mine && !quiet && now() - (storeNeed[key] ?: 0L) > 24 * 3_600_000L) {
                    storeNeed[key] = now()
                    alerts.needYouAt(if (look.state == "signin") "$name asks you to sign in" else "$name wants to check it's you",
                        "Tap here: $name's page opens in the app's browser - finish it yourself there (Restalker never answers it). When you close the browser, Restalker goes back for ${p0.label} at once.", p0, if (look.state == "signin") link.store.signin else link.url)
                }
                busyWith = "idle"; return
            }
            "unread" -> { stat(key, 4); detail("${p0.label} at $name: not read - ${look.text}"); busyWith = "idle"; return }
            // 1.1.15: the store's own "this page does not exist" - a reading of its own (not a failed look: no other face is tried
            // for it, no report is sent about it); looked at again every GONE_EVERY_MS
            "gone" -> { stat(key, 3); storeRestN.remove(key); storeGone(p0, link.store, "its page"); busyWith = "idle"; return }
        }
        storeRestN.remove(key)
        val st = when (look.state) { "in" -> "in"; "over" -> "over"; "wrong" -> ""; else -> "out" }
        stat(key, when (look.state) { "in" -> 1; "over" -> 2; "wrong" -> 5; else -> 3 })
        store.update(p0.id) { Stores.seen(it, key, st, look.price, now()) }
        knownInTried[k] = now()                                        // (what this look read is the newest reading: not a reason for another look)
        val p = store.product(p0.id) ?: run { busyWith = "idle"; return }
        // (1.1.15: the first reading of a product that is not watched - written down, and nothing else: no message, nothing shared, nothing bought)
        if (quiet) { detail("${p.label} at $name: first reading - ${look.text}."); busyWith = "idle"; return }
        if (look.state == "wrong") { storeIn.remove(k); detail("${p.label} at $name: ${look.text} - not counted."); busyWith = "idle"; return }
        if (look.state != "in") {
            storeIn.remove(k); storeAgain.remove(k)
            if (tip != null) detail("${p.label}: not in stock at $name when this phone looked (${look.text}).")
            busyWith = "idle"; return
        }
        val fresh = k !in storeIn
        if (fresh) {
            storeIn[k] = now()
            storeFail.remove(k)                                       // (a new restock: the wait after failed checkouts there ends)
            try { onStoreSighting(p.asin, name, look.price) } catch (e: Exception) { }
        }
        val seen = "${p.label}: in stock at $name" + (look.price?.let { " at \$${money(it)}" } ?: "") + (tip?.let { " ($it)" } ?: "")
        val held = look.price == null && now() < (storeOver[k] ?: 0L)   // (a page without a price, and a checkout there just found it over the cap)
        if (canBuyAt(p, key) && !held) {
            if (fresh) log("$seen - buying it there now.")
            storeBuy(p, link, look.price)
        } else if (fresh && !p.purchased && !p.attempted && storeTold[k] != storeIn[k] && now() >= s().snoozeUntil && !held && (p.muted || p.alertCap <= 0)) {
            // 1.1.16: muted by you, or watched without a cap and without an MSRP - noted, never told
            storeTold[k] = storeIn[k] ?: now()
            log("$seen - " + (if (p.muted) "muted by you: no message." else "no cap set: no message."))
        } else if (fresh && !p.purchased && !p.attempted && storeTold[k] != storeIn[k] && now() >= s().snoozeUntil && !held) {
            storeTold[k] = storeIn[k] ?: now()
            val whyNot = when {
                !p.buy || p.cap <= 0 || !s().buying -> "you were sent a message."
                key !in s().storeBuy -> "you were sent a message ($name is not switched on for buying on this device - Settings, Other stores)."
                desktopBuys() -> "your PC buys at $name (this device only tells you)."
                else -> "you were sent a message."
            }
            val no = try { alerts.cannotShow("restock") } catch (e: Exception) { null }
            log(if (no == null) "$seen - $whyNot" else "$seen - NO message could be shown: $no")
            alerts.restockAt(p, name, look.price, link.url)
        } else if (fresh) log("$seen.")
        busyWith = "idle"
    }

    /** One checkout at another store (StoreRun) and its bookkeeping - the same one-order rules as at Amazon. */
    private fun storeBuy(p: Product, link: Stores.Link, price: Double?) = meter.run("checkouts") {
        val key = link.store.key; val k = "${p.id}|$key"; val name = link.store.name
        if (centralOff("buy_$key", "buying at $name")) return@run
        var lockHeld = false
        // one of your devices at a time for a product at a store - they share that store's ONE cart - so it is claimed before anything
        // is added (at Amazon every device has its own Buy now, and the claim is made right before Place your order)
        if (raceOn()) {
            val claim = try { raceLock(p.asin) } catch (e: Exception) { null }
            if (claim == false) { detail("${p.label}: another of your devices is checking it out - not started here ($name)."); return@run }
            // (1.1.15, APP-01: the lock could not be asked and another of your phones is first in line - they share that store's ONE cart)
            if (claim == null && otherPhoneBuys() && overrideDesk != p.id) { detail("${p.label}: the shared lock between your devices could not be asked (no answer) and another of your phones is first in line - not started here ($name)."); return@run }
            lockHeld = claim == true
        }
        busyWith = "checking out ${p.label} at $name"
        store.update(p.id) { it.copy(inProgress = true, status = "CHECKOUT at $name - starting") }
        log("${p.label}: CHECKOUT at $name started (" + (price?.let { "\$${money(it)}, " } ?: "") + "cap \$${money(p.cap)})")
        stat(key, 7)
        val t0 = now(); var allowed = false; var res: StoreRun.Result? = null
        try {
            bPage.images(true); bPage.visited()
            bPage.face(buyFaceFor(key))
            // 1.1.15 (the first purchase by the phone - Walmart, 2026-12-04 - took 82 s and the report could not say where they
            // went): every step is kept with its own time since the start (the last STEP_RUNS checkouts, in the report)
            val steps = ArrayList<String>()
            val run = StoreRun(bPage, clock, link.store) { t -> store.update(p.id) { it.copy(status = "checkout at $name: $t") }; detail("  $name checkout step: $t")
                steps.add(String.format(java.util.Locale.US, "%5.1f s  %s", (now() - t0) / 1000.0, t.take(110))) }
            stepRuns.addLast(ago(t0) + " ${p.label} at $name" to steps)
            while (stepRuns.size > STEP_RUNS) stepRuns.removeFirst()
            // 1.1.18 (more than one way to the checkout, and the one that worked is remembered): a store whose Buy now led nowhere
            // WAY_MISSES times in a row here gets Add to cart straight away - Buy now is tried again at every WAY_AGAIN-th checkout
            val wn = wayMiss[key] ?: 0
            val skipBn = wn >= WAY_MISSES && (wn - WAY_MISSES) % WAY_AGAIN != WAY_AGAIN - 1
            runNow = run; waySkipped = skipBn
            res = run.run(StoreRun.Job(link.url, p.cap, p.label, identityAt(p, link), altsOf(link), price ?: knownPriceOf(p, key), leftAt(key), skipBn),
                stillWanted = { store.product(p.id)?.let { canBuyAt(it, key) } == true },
                beforePlace = { shown ->
                    val cur = store.product(p.id)
                    when {
                        s().practice -> "practice mode is on - stopped before Place order (nothing was bought)"
                        cur == null || !canBuyAt(cur, key) -> "switched off or already ordered meanwhile"
                        // 1.1.15 (the review of 2026-12-04, APP-02): the cap as it is NOW (you may have lowered it while the
                        // checkout ran) against the price the checkout page shows - read again at the last moment
                        cur.cap <= 0 || shown > cur.cap + 0.001 -> "the checkout's price \$${money(shown)} is over your cap now (\$${money(cur.cap)})"
                        // the one-per-product lock: written down BEFORE Place order is pressed - and read back from the phone's
                        // storage (APP-10: an order is never placed on a lock that was not really saved)
                        else -> { store.update(p.id) { it.copy(attempted = true, submittedAt = now(), status = "PLACING THE ORDER at $name") }
                            if (!store.savedAs(p.id) { it.attempted }) { store.update(p.id) { it.copy(attempted = false, status = "STOPPED at $name - this phone could not save its one-order lock") }
                                "this phone could not save its one-order lock (its storage did not take it) - nothing was ordered" }
                            else { allowed = true; null } }
                    }
                })
        } catch (e: Exception) {
            res = StoreRun.Result(if (allowed) "unclear" else "page", "the checkout stopped (${e.message?.take(100) ?: "no reason given"})", submitted = allowed)
        } finally {
            val r = res ?: StoreRun.Result(if (allowed) "unclear" else "page", "the checkout stopped", submitted = allowed)
            if (lockHeld) try { raceRelease(p.asin, if (r.bought || r.kind == "unclear") "bought" else "failed") } catch (e: Exception) { }
            leftNote(key, name, r)
            try { wayNote(key, runNow?.buyNowLed, waySkipped) } catch (e: Exception) { }
            runNow = null; waySkipped = false
            storeFinish(p, link, r, allowed)
            sheet.add("checkouts", now() - t0)
            try {
                fun d(a: Long, b: Long) = String.format(java.util.Locale.US, "%.1f s", (b - a).coerceAtLeast(0) / 1000.0)
                val seenAt = (storeIn[k] ?: t0).takeIf { it in 1..t0 && t0 - it < 600_000L } ?: t0
                buyTimes.addLast(java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(t0)) + " ${p.label} at $name: seen -> checkout started ${d(seenAt, t0)}, -> ended ${d(t0, now())} after the start: " +
                    when (r.kind) { "bought" -> "BOUGHT"; "unclear" -> "order sent, $name's answer unclear"; else -> "not bought - " + r.reason.take(90) })
                while (buyTimes.size > 12) buyTimes.removeFirst()
            } catch (e: Exception) { }
            try { bPage.images(false) } catch (e: Exception) { }
            busyWith = "idle"
        }
    }

    // 1.1.15: lines a checkout of this app added to a store's cart and could not take out again (a sign-in or a check came up, the
    // cart did not answer). The next checkout at that store takes them out before it goes on (StoreRun) - they are never left to
    // pile up, and nothing of yours is ever touched. Kept for LEFT_KEEP_MS at most.
    private val storeLeft: HashMap<String, List<Map<String, String>>> = HashMap<String, List<Map<String, String>>>().also { m ->
        try { MiniJson.obj(store.readFile("store_left.json") ?: "")?.forEach { (k, v) -> (v as? List<*>)?.mapNotNull { x -> (x as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value.toString() } }?.let { m[k] = it } } } catch (e: Exception) { } }
    private fun leftAt(key: String): List<Map<String, String>> = (storeLeft[key] ?: emptyList()).filter { now() - (it["at"]?.toLongOrNull() ?: 0L) < LEFT_KEEP_MS }
    private fun leftNote(key: String, name: String, r: StoreRun.Result) {
        val old = leftAt(key)
        // (the cart was read: what was written down before was dealt with there - taken out, or not in the cart any more)
        val next = (if (r.cartRead) emptyList() else old) + r.left.map { it + ("at" to now().toString()) }
        if (r.cleared.isNotEmpty()) detail("$name: ${r.cleared.size} line(s) an earlier checkout had left in the cart were taken out.")
        if (r.left.isNotEmpty()) detail("$name: ${r.left.size} line(s) this checkout added could not be taken out of the cart now (" + r.left.joinToString("; ") { (it["title"] ?: "").take(40) + " no. " + (it["sku"] ?: "?") } + ") - the next checkout there takes them out first.")
        if (next != (storeLeft[key] ?: emptyList<Map<String, String>>())) { if (next.isEmpty()) storeLeft.remove(key) else storeLeft[key] = next.takeLast(8)
            try { store.writeFile("store_left.json", MiniJson.write(storeLeft)) } catch (e: Exception) { } }
    }
    fun leftText(): String = Stores.ALL.mapNotNull { st -> leftAt(st.key).takeIf { it.isNotEmpty() }?.let { "${st.name}: ${it.size} line(s) to take out at the next checkout there" } }.joinToString("; ").ifBlank { "none" }

    // 1.1.14: how the store page presents itself ("tablet" - what this device is - or "desktop", as until 1.1.13). Until now every
    // store was told "a Windows PC" by a browser that is plainly an Android device (touch screen, its processor, its graphics) - the
    // kind of mismatch a store's robot check looks for; Best Buy and Target were never read, Walmart showed its check at every cart.
    // A store starts with "tablet"; after FACE_FAILS looks in a row that could not be read it is shown the other one, and what works
    // is kept (per store, in store_faces.json). The report says which face each store has and how its looks went with each.
    private val faces: HashMap<String, String> = HashMap<String, String>().also { m ->
        try { MiniJson.obj(store.readFile("store_faces.json") ?: "")?.forEach { (k, v) -> if (v == "tablet" || v == "desktop") m[k] = v as String } } catch (e: Exception) { } }
    private val faceFails = HashMap<String, Int>()
    private val faceStats = java.util.concurrent.ConcurrentHashMap<String, IntArray>()     // "<store>|<face>" -> read, not read
    // (the first face: GameStop's pages were read as "desktop" on the owner's phone on 2026-12-03 - it keeps what worked; Best Buy and
    //  Target were never read that way and Walmart showed its check at every cart - they start as what the device is)
    private fun faceOf(key: String): String = faces[key] ?: (if (key == "gamestop") "desktop" else "tablet")
    fun faceFor(key: String): String = faceOf(key)
    // 1.1.18: the BUYING browser (the one you sign in with) keeps ONE identity per store - the one it had when it was first used
    // there. The watching may change how it shows itself to a store (faceNote); a signed-in session that suddenly says it is
    // another device is what makes a store ask for the sign-in again - at the checkout. Kept in store_buy_faces.json.
    private val buyFaces: HashMap<String, String> = HashMap<String, String>().also { m ->
        try { MiniJson.obj(store.readFile("store_buy_faces.json") ?: "")?.forEach { (k, v) -> if (v == "tablet" || v == "desktop") m[k] = v as String } } catch (e: Exception) { } }
    @Synchronized fun buyFaceFor(key: String): String = buyFaces[key] ?: faceOf(key).also { buyFaces[key] = it
        try { store.writeFile("store_buy_faces.json", MiniJson.write(buyFaces)) } catch (e: Exception) { } }
    /** 1.1.19: you signed in at [key] in a window shown as [face] (the sign-in's third way): the buying browser is that from now on. */
    @Synchronized fun buyFaceSet(key: String, face: String) { if (face != "tablet" && face != "desktop") return; buyFaces[key] = face
        try { store.writeFile("store_buy_faces.json", MiniJson.write(buyFaces)) } catch (e: Exception) { } }
    private fun faceNote(key: String, read: Boolean) {
        val f = faceOf(key)
        faceStats.getOrPut("$key|$f") { IntArray(2) }[if (read) 0 else 1]++
        if (read) { faceFails.remove(key); faceFlipped.remove(key); if (faces[key] != f) { faces[key] = f; faceSave() }; return }
        val n = (faceFails[key] ?: 0) + 1; faceFails[key] = n
        if (n >= FACE_FAILS) {
            faceFails.remove(key)
            val other = if (f == "tablet") "desktop" else "tablet"
            // 1.1.15 (the owner's phone, 2026-12-05: Best Buy as "tablet" 19 read / 22 not, as "desktop" 1 read / 22 not - and the
            // app kept going back to "desktop"): a face is not left for one whose own record here is worse
            val mine = faceStats["$key|$f"]; val theirs = faceStats["$key|$other"]
            fun tell() { if (now() - (unreadTold[key] ?: 0L) > 24 * 3_600_000L) { unreadTold[key] = now()
                try { alerts.problem("${Stores.byKey(key)?.name ?: key}: $n looks in a row could not be read (as \"tablet\" and as \"desktop\")") } catch (e: Exception) { } } }
            if (mine != null && theirs != null && theirs[0] + theirs[1] >= 6 && theirs[0] * (mine[0] + mine[1]) < mine[0] * (theirs[0] + theirs[1])) { tell(); return }
            faces[key] = other; faceSave()
            detail("${Stores.byKey(key)?.name ?: key}: $n looks in a row could not be read as \"$f\" - its pages are asked for as \"$other\" now.")
            // 1.1.19 (owner, 2026-12-14: "all stores should be treated the same" - the rule Amazon's pages have: go through the ways,
            // report only when every one failed): the first change of a store's page version is not a fault - the app helped
            // itself. A report goes out when the OTHER version failed too (changed again with no page read in between).
            val both = faceFlipped.contains(key); faceFlipped.add(key)
            if (both) tell()
        }
    }
    private val faceFlipped = HashSet<String>()
    private fun faceSave() { try { store.writeFile("store_faces.json", MiniJson.write(faces)) } catch (e: Exception) { } }
    fun facesText(): String = Stores.ALL.joinToString("; ") { st ->
        "${st.name}: " + faceOf(st.key) + (buyFaces[st.key]?.let { " [the buying browser: $it]" } ?: "") + listOf("tablet", "desktop").mapNotNull { f -> faceStats["${st.key}|$f"]?.let { " ($f: ${it[0]} read, ${it[1]} not)" } }.joinToString("") }

    private fun storeFinish(p0: Product, link: Stores.Link, r: StoreRun.Result, allowed: Boolean) {
        val p = store.product(p0.id) ?: p0
        val key = link.store.key; val k = "${p.id}|$key"; val name = link.store.name
        when {
            r.bought -> {
                stat(key, 8)
                storeFail.remove(k)
                store.update(p.id) { it.copy(inProgress = false, purchased = true, attempted = true, buy = false, orderNumber = r.order,
                    status = "BOUGHT at $name" + (r.order?.let { " - order $it" } ?: " (the order number was not shown - see your $name orders)")) }
                log("${p.label}: BOUGHT at $name for \$${money(r.paid ?: 0.0)}" + (r.order?.let { " - order $it" } ?: " ($name's page confirmed the order; its number was not shown)") + ".")
                store.addPurchase(Purchase(now(), p.asin, p.label, r.paid, r.order, r.order != null,
                    if (r.order != null) "" else "$name confirmed the order - its number was not shown", store = name))
                alerts.boughtAt(store.product(p.id) ?: p, name, r.paid, r.order, link.store.orders)
                // Buy 2 / 3 (separate orders): the next one only when THIS order has its number - an order without one is not counted
                // by the app, and it must never buy one too many
                val q = store.product(p.id)
                if (q != null && q.qty > 1 && r.order != null) {
                    val n = store.purchases().count { it.asin == q.asin && it.at >= q.qtySince && it.order != null }
                    if (n < q.qty) {
                        store.update(p.id) { it.copy(purchased = false, attempted = false, buy = true, orderNumber = null, status = "BOUGHT $n of ${q.qty} - the next one is bought too") }
                        log("${p.label}: $n of ${q.qty} bought - the next order follows (Buy ${q.qty}).")
                    } else log("${p.label}: all ${q.qty} bought.")
                }
            }
            r.kind == "unclear" || (allowed && r.kind != "failed") -> {
                store.update(p.id) { it.copy(inProgress = false, attempted = true, buy = false, status = "ORDER MAY HAVE BEEN PLACED at $name - check your $name orders") }
                log("! ${p.label}: order at $name unclear - ${r.reason}. Not bought again (press Re-arm after checking your $name orders).")
                alerts.problem("${p.label}: order at $name unclear - ${r.reason}")
                store.addPurchase(Purchase(now(), p.asin, p.label, r.paid, null, false, "Unclear - check your $name orders", store = name))
                alerts.needYou("Check your $name orders", "${p.label}: ${r.reason}. Restalker will not buy it again until you press Re-arm.", p)
            }
            else -> {
                // Not bought. The one-order lock is taken back (it was never set, or the store itself said "not placed").
                // What happens next depends on why:
                //  - sold out meanwhile / switched off: nothing - the next look decides;
                //  - over the cap in the cart or at the checkout: left alone for 2 hours (the page showed another price or none);
                //  - the store wants YOU (a check, a sign-in, its payment, tax / fees / shipping over the limits, a security code):
                //    you are told once, and nothing is tried there until you looked into it - never again and again;
                //  - anything else (a page that did not answer, a button that was not there): the page is looked at again after a
                //    short wait (30 s, then 60 s), at most STORE_TRIES times for one restock - then you are told, and the next
                //    restock there starts afresh.
                val payment = r.kind == "failed" && Regex("declin|payment|card|billing|security code|cvv", RegexOption.IGNORE_CASE).containsMatchIn(r.reason)
                val kind = if (payment) "payment" else r.kind
                val n = (storeFail[k]?.first ?: 0) + 1
                var waitWord = ""
                when (kind) {
                    "cancelled", "soldout", "other" -> {}
                    "overcap" -> { storeOver[k] = now() + STORE_OVER_MS; storeFail[k] = n to now() + STORE_OVER_MS }
                    "check", "signin", "payment" -> {}                                  // (the STORE is held, below - until you looked into it; then the next look goes on)
                    "needyou" -> storeFail[k] = n to Long.MAX_VALUE / 4                 // (this restock: not again; a new one starts afresh)
                    else -> if (n >= STORE_TRIES) {
                        storeFail[k] = n to Long.MAX_VALUE / 4
                        waitWord = " ($n tries for this restock did not finish - $name is tried again at the next restock there)"
                    } else {
                        val rest = REST_STEPS[minOf(n - 1, REST_STEPS.size - 1)]
                        storeFail[k] = n to now() + rest
                        storeAgain[k] = now() + rest + 500
                        waitWord = " ($name is looked at again for it in ${rest / 1000} s)"
                    }
                }
                store.update(p.id) { it.copy(inProgress = false, attempted = false, status = (if (r.kind == "failed") "NOT BOUGHT at $name - " else "STOPPED at $name - ") + r.reason.take(150)) }
                log("${p.label}: not bought at $name - ${r.reason}$waitWord")
                fun tellOnce(title: String, text: String) { if (now() - (storeNeed[key] ?: 0L) > STORE_HOLD_MS) { storeNeed[key] = now(); alerts.needYou(title, text, p) } }
                when (kind) {
                    "check" -> {
                        stat(key, 6)
                        storeCheckAt[k] = now()
                        val c = (storeRestN[key] ?: 0) + 1; storeRestN[key] = c
                        val rest = minOf(STORE_REST_MAX_MS, STORE_REST_MS * (1L shl minOf(c - 1, 2)))
                        storeRest[key] = now() + rest
                        if (now() - (storeNeed[key] ?: 0L) > STORE_CHECK_TELL_MS) { storeNeed[key] = now()
                            alerts.needYouAt("$name wants to check it's you", "${p.label} is in stock there. Tap here: $name's page opens in the app's browser - pass its check yourself (Restalker never answers it). When you close the browser, Restalker buys it at once if it is still there.", p, link.url) }
                    }
                    "signin" -> {
                        Stores.unsign(store, key)                                 // (1.1.14: Other stores says "Sign in" again)
                        store.setSettings { it.copy(storeSigninAt = it.storeSigninAt + (key to now())) }
                        storeCheckAt[k] = now()
                        if (now() - (storeNeed[key] ?: 0L) > STORE_CHECK_TELL_MS) { storeNeed[key] = now()
                            alerts.needYouAt("Sign in to $name", "${p.label} is in stock at $name, but $name asks you to sign in before checking out. Tap here: its sign-in opens in the app's browser (tick \"Keep me signed in\"). When you close the browser, Restalker buys it at once if it is still there.", p, link.store.signin) }
                    }
                    "payment" -> {
                        // (the store's own word about the payment: it concerns the account, not this product - nothing is tried at that
                        //  store until you used the app's browser there, or for 6 hours)
                        store.setSettings { it.copy(storeSigninAt = it.storeSigninAt + (key to now())) }
                        alerts.problem("${p.label}: not bought at $name - ${r.reason}")
                        tellOnce("$name did not take the payment", "${p.label}: ${r.reason}. Open $name in the app's browser (Settings, Other stores) and check the card and address there. Nothing is bought at $name until you did.")
                    }
                    "needyou" -> alerts.needYou("$name needs you", "${p.label}: ${r.reason} - not bought. Open $name in the app's browser (Settings, Other stores) if you still want it.", p)
                    "cancelled", "soldout", "overcap", "other" -> {}
                    else -> {
                        alerts.problem("${p.label}: not bought at $name - ${r.reason}")
                        if (n == STORE_TRIES) alerts.needYou("Checkout at $name is not finishing", "${p.label}: $n checkouts at $name did not finish (last: ${r.reason.take(120)}). It is tried again at the next restock there.", p)
                    }
                }
            }
        }
    }

    private fun ago(t: Long): String = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(t))

    /** For the report: what this device did at the other stores. */
    /** For Settings, Other stores: what stands in the way at that store right now, in plain words (null = nothing). */
    fun storeNote(key: String): String? {
        val name = Stores.byKey(key)?.name ?: return null
        val rest = storeRest[key] ?: 0L
        if (rest > now()) return "$name: pass its human check"
        val si = s().storeSigninAt[key] ?: 0L
        if (si > 0 && now() - si < STORE_HOLD_MS) return "$name: sign in again"
        return null
    }

    fun storesText(): String {
        val st = s()
        val head = "Other stores (1.1.11; Target, Walmart, Best Buy, GameStop): this device looks there " + (if (!st.storesWatch) "NOT (switched off)" else if (!st.wifiOnly) "on Wi-Fi and on mobile data" else "on Wi-Fi only") +
            "; it may buy at: " + (st.storeBuy.mapNotNull { Stores.byKey(it)?.name }.joinToString(", ").ifBlank { "none (no store switched on)" }) +
            "; a store page costs about ${(storePageBytes / 1024).toLong()} KB here (" + (if (storePagesMeasured == 0) "not measured yet - a guess" else "measured over $storePagesMeasured looks") +
            ") and the usual round spends at most ${STORE_MB_H_CHARGING.toInt()} / ${STORE_MB_H_BATTERY.toInt()} / ${STORE_MB_H_MOBILE.toInt()} MB an hour on them (charging on Wi-Fi / on battery / on mobile data): a page at most every " +
            "${storeGap("wifi", 100 to true, 0L) / 1000} s / ${storeGap("wifi", 100 to false, 0L) / 1000} s / ${storeGap("mobile", 100 to false, 0L) / 1000} s"
        if (storeStats.isEmpty()) return "$head; no page of another store was looked at since the app started"
        return head + "\n  " + Stores.ALL.mapNotNull { x -> storeStats[x.key]?.let { x.key to it } }.joinToString("\n  ") { (k, a) ->
            val nm = Stores.byKey(k)?.name ?: k
            "$nm: ${a[0]} looks - in stock ${a[1]}, over the cap ${a[2]}, sold out ${a[3]}, not read ${a[4]}, another product's page ${a[5]}, checks ${a[6]}; checkouts ${a[7]}, bought ${a[8]}" +
                ((storeRest[k] ?: 0L).takeIf { it > now() }?.let { "; resting ${(it - now()) / 60_000 + 1} more min (it showed a check)" } ?: "") +
                (storeLast[k]?.let { "; last: $it" } ?: "")
        }
    }

    // ---- pages that don't load / no internet: after 10 failures in a row (or 10 minutes without internet) you are told once
    private var loadFails = 0
    private var offlineSince = 0L
    private var offlineTold = false
    private fun loadFailed() {
        loadFails++
        if (loadFails == 10) alerts.needYou("Amazon is not loading", "The last 10 Amazon pages did not load. Restalker keeps trying; check the phone's internet.")
    }
    private fun offline() {
        if (offlineSince == 0L) { offlineSince = now(); offlineTold = false }
        if (!offlineTold && now() - offlineSince > 10 * 60_000L && s().watching) {
            offlineTold = true
            alerts.needYou("No internet", "The phone has had no internet for 10 minutes - Restalker can't watch until it is back.")
        }
    }

    private val crowdOver = HashMap<String, Long>()
    private var restEnded: String? = null
    private fun setSeen(p: Product, text: String, price: Double?, buyable: Boolean) {
        val t = now()
        store.update(p.id) {
            val newEp = buyable && !it.buyable
            // 1.1.7: new evidence ends the wait after failed checkouts at once - a new restock, or another price on a standing offer
            val newPrice = buyable && it.buyable && price != null && it.price != null && Math.abs(price - (it.price ?: price)) >= 0.01
            val endRest = (newEp || newPrice) && it.lockedUntil > t
            if (endRest) restEnded = if (newEp) "a new restock" else "another price"
            it.copy(status = text, price = price ?: if (buyable) it.price else price, lastCheck = t, buyable = buyable,
                episodeStart = if (newEp) t else it.episodeStart, lockedUntil = if (endRest) 0 else it.lockedUntil)
        }
        restEnded?.let { log("${p.label}: $it - the wait after failed checkouts ends now."); restEnded = null }
        if (buyable && !p.buyable && !quietLook) { detail("${p.label}: $text"); freshId = p.id }
    }

    fun check(p0: Product, manual: Boolean = false, watch: Boolean = false) {
        freshId = null
        val tip = tipFor?.takeIf { it.first == p0.id }?.second; tipFor = null
        // 1.1.18: a ROUTINE look (the round's own page look, a first look) is made by the watching browser; the signed-in one
        // looks only when there is something to buy, when a signal came, or when you ask
        if (amzWay > 0 && now() - amzWayAt > AMZ_WAY_BACK_MS) { amzWay = 0; freshRow = 0; detail("Amazon's pages: the first way (the watching browser) is tried again.") }
        val onWatch = watch && !manual && watchPageIn != null && amzWay < 2
        val read = try { if (onWatch) { lookPg = wPage; try { wPage.face(if (amzWay == 1) "desktop" else "tablet") } catch (e: Exception) { } }; meter.run("looks") { openAndRead(p0) } } finally { lookPg = page }
        if (!read) { busyWith = "idle"; return }
        val p = store.product(p0.id) ?: return
        if (onWatch && p.buyable && canAutoBuy(p)) {
            detail("${p.label}: the watching browser sees it for sale" + (p.price?.let { " at \$${money(it)}" } ?: "") + " - the signed-in browser looks now.")
            store.update(p.id) { it.copy(buyable = false) }                   // (said and bought by what the signed-in browser sees)
            tipFor = p.id to (tip ?: "seen by the watching browser")
            check(store.product(p.id) ?: p, manual = false, watch = false)
            val a = store.product(p.id)
            if (a != null && !a.buyable && !a.purchased && !a.attempted && !a.inProgress) publicMiss(a, p.price) else publicOnly.remove(p.asin)
            return
        }
        if (manual) log("${p.label}: looked at by you - ${p.status}")
        val fresh = freshId == p.id; freshId = null
        // (2.13: one line for a restock, said once - what was seen, who spotted it, and what happens now)
        val seen = "${p.label}: in stock" + (p.price?.let { " at \$${money(it)}" } ?: "") + (tip?.let { " ($it)" } ?: "")
        if (p.buyable) {
            val practicedThisRestock = s().practice && p.episodeStart > 0 && p.practiceOkAt >= p.episodeStart
            if (canAutoBuy(p) && !practicedThisRestock) { if (fresh) log("$seen - buying it now."); buy(p, p.price) }
            else if (p.buy && s().buying && standby() && overrideDesk != p.id) {
                if (p.alertedEpisode != p.episodeStart) { store.update(p.id) { it.copy(alertedEpisode = p.episodeStart) }; log("$seen - " + standbyWhy()) }
            }
            else tellRestock(p, seen, fresh)
        } else if (tip != null) {
            detail("${p.label}: not in stock when this phone looked (${p.status}).")
            // 1.1.19 (owner, 2026-12-14: the feed "should show how many times a product was noticed so the user has confidence that
            // the app is working"): an alert this phone acted on and found gone is an Activity line too (counted per day there)
            log("${p.label}: alerted - gone when this phone looked ($tip).")
            // 1.1.13 (owner, 2026-12-03: Hobbit boxes announced under the cap again and again, never bought - and no report reached
            // anyone, because "gone when we looked" is not a fault of a part): a product set to Buy that a tracker, your PC or another
            // Restalker said was in stock, and that was not buyable when this device looked -> a report by itself (when automatic
            // reports are on; at most one every 2 hours), so the cause can be read without asking you for anything
            if (p.buy && p.cap > 0 && s().buying && !p.purchased && !publicOnly.containsKey(p.asin)) try { alerts.problem("missed restock - ${p.label}: said to be in stock ($tip); when this device looked: ${p.status}") } catch (e: Exception) { }
        }
        busyWith = "idle"
    }

    /** One message per restock (a product in stock at or under the price that matters, not bought by this device): told once for
     *  the stretch it stays in stock. 1.1.16: a product you muted is noted, never told. */
    private fun tellRestock(p: Product, seen: String, fresh: Boolean) {
        if (!canAutoBuy(p) && !p.purchased && !p.attempted && p.alertedEpisode != p.episodeStart && now() >= s().snoozeUntil) {
            store.update(p.id) { it.copy(alertedEpisode = p.episodeStart) }
            if (p.muted) { log("$seen - muted by you: no message."); return }
            // 1.1.3 (owner, 2026-11-24: "lots of activity claiming restocks and delivered messages, but ... the app is not pushing
            // these messages as notifications"): the line says what really happened on this device
            val no = try { alerts.cannotShow("restock") } catch (e: Exception) { null }
            log(if (no == null) "$seen - you were sent a message." else "$seen - NO message could be shown: $no")
            alerts.restock(p, p.price)
        }
        else if (fresh) log("$seen.")
    }

    /** 1.1.16: the price a look at another store judges by - your cap; without one the MSRP; without either nothing is "in stock
     *  at or under" anything (it is read as for sale over it - shown, shared with the others, never told). */
    private fun lookCap(p: Product): Double = if (p.alertCap > 0) p.alertCap else NEVER_CAP

    // 1.1.16 (owner, 2026-12-06: a product watched without a cap gets no restock message - "It should remain a warning sign on
    // that item until the user clears it or adds a cap"): the sign is put up ONCE for a product watched without a cap, stays
    // until you clear it or set a cap, and is not put up again after you cleared it (unless the cap is set and taken away again)
    private var noCapAt = 0L
    private val noCapTold: MutableSet<String> = try { (MiniJson.obj(store.readFile(NOCAP_FILE) ?: "")?.get("a").asList()).mapNotNull { it.asStr() }.toMutableSet() } catch (e: Exception) { HashSet() }
    fun noCapSigns() {
        var changed = false
        for (p in store.products()) {
            if (p.cap > 0 || !p.watch) {
                if (p.cap > 0 && noCapTold.remove(p.asin)) changed = true
                if (p.cap > 0) Warnings.clearKind(store, p.asin, Warnings.NOCAP)
            } else if (noCapTold.add(p.asin)) {
                changed = true
                Warnings.add(store, p.asin, p.label, Warnings.words(Warnings.NOCAP, ""), now(), Warnings.NOCAP, "")
            }
        }
        if (changed) try { store.writeFile(NOCAP_FILE, MiniJson.write(mapOf("a" to noCapTold.toList().takeLast(2000)))) } catch (e: Exception) { }
    }

    private fun canAutoBuy(p: Product): Boolean {
        val st = s()
        if (!Limit.mayBuy(boughtOf(p), master())) return false          // 2.7: at most Limit.MAX purchases of a product (not the owner's)
        return st.buying && p.buy && !p.attempted && !p.purchased && p.cap > 0 && now() >= p.lockedUntil && !signinHold() &&
            (overrideDesk == p.id || mayBuyHere()) && !centralOff("buy_amazon", "buying at Amazon by itself")
    }

    /** 2.3 (each device its own choice): may THIS device buy now? "both" / "phone": yes; "pc": only when the PC has stopped (not when it
     *  handed Amazon to another device) and "takes over" is on; never while another phone / tablet is first in line (one order). */
    private fun mayBuyHere(): Boolean = (!otherPhoneBuys() || (raceOn() && buyerMode() != "pc")) && when (buyerMode()) {
        "pc" -> failover() && !desktopBuys() && !pcHanded()
        else -> true
    }

    /** 2.14: why this device only stands by, for the Activity line (2.13 always said "the linked desktop buys it" - also when the PC
     *  had stopped and another phone / tablet was first in line). */
    private fun standbyWhy(): String = when {
        otherPhoneBuys() -> "another phone / tablet buys it (this one stands by)."
        desktopBuys() -> "the linked desktop buys it (this phone stands by)."
        pcHanded() -> "another device buys it (this one stands by)."
        else -> "this device does not buy it (Settings, Linked devices)."
    }

    /** This device only stands by (a backup look every 30 minutes). */
    private fun standby(): Boolean = !mayBuyHere()

    /** 2.2 (Who buys: both): right before Place your order this phone waits for the PC's OWN try at the same product - it orders only if
     *  that try FAILED (or the PC is not trying it at all); the PC bought it / the PC's word does not come in time -> not ordered here.
     *  One order per product, whichever is faster. -> null = go ahead, else why not. */
    private fun holdForPc(p: Product, startedAt: Long, lockUnasked: Boolean = false): String? {
        if (buyerMode() != "both" || !desktopBuys() || overrideDesk == p.id) return null
        val t0 = now()
        log("${p.label}: at Place your order - waiting for the PC's own try first (Who buys: both; one order only).")
        var saw = false
        while (now() - t0 < HOLD_MS) {
            val v = pcVerdict(p.asin)?.takeIf { it.second >= startedAt - 180_000 }
            if (v != null) {
                saw = true
                when (v.first) {
                    "bought" -> return "PC: the PC bought it (or its order is being checked) - not ordered here"
                    "failed" -> { log("${p.label}: the PC's try did not buy it - this phone orders now."); return null }
                }
            } else if (!saw && now() - t0 >= HOLD_NONE_MS) {
                // 1.1.15 (the review of 2026-12-04, PC-01 / APP-01): the shared lock could not be ASKED and the PC's word does not come
                // either, while the PC itself was heard a moment ago: the two cannot agree right now. Then the PC is the one that
                // orders (it does not wait for the lock when it cannot be asked) and this phone does not - "one order" must not rest
                // on the hope that the other one is not trying. A phone whose PC is not heard orders, as before (never locked out).
                if (lockUnasked && (try { pcSignals() } catch (e: Exception) { false }))
                    return "the shared lock between your devices could not be asked and your PC is running - while the two cannot agree, the PC is the one that orders (never two orders)"
                log("${p.label}: the PC is not checking this one out - this phone orders now."); return null
            }
            clock.sleep(400)
        }
        return "the PC's result did not come in ${HOLD_MS / 1000} s - not ordered here (never two orders)"
    }

    /** Amazon asked to sign in: checkouts wait until you opened the sign-in (the app clears it) or for 1 hour. */
    private fun signinHold() = s().signinNeededAt > 0 && now() - s().signinNeededAt < 60 * 60_000L

    private fun amazonCheck(p: Product) {
        val st = s()
        val streak = st.cooldownStreak + 1
        val rest = minOf(60L * 60_000, 10L * 60_000 * streak)
        store.setSettings { it.copy(cooldownUntil = now() + rest, cooldownStreak = streak) }
        if (pace.refused()) paceSave() else paceSave()
        setSeen(p, "Amazon shows a robot check / asks us to slow down - resting ${rest / 60_000} min", null, false)
        log("! ${p.label}: Amazon showed a robot check or slowed us down. Resting ${rest / 60_000} min (it is never answered by the app).")
        if (now() - st.needYouAt > 60 * 60_000L) {
            store.setSettings { it.copy(needYouAt = now()) }
            alerts.needYouAt("Amazon wants to check it's you", "Tap here: Amazon's page opens in the app - finish its check yourself (Restalker never answers it). It rests ${rest / 60_000} min meanwhile, and goes on the moment you close the page.", p, p.url)
        }
    }

    // ------------------------------------------------------------------ buying (the desktop's _try_amazon)
    private enum class End { BOUGHT, PRACTICE_OK, UNCLEAR, FAILED, STOPPED, PC_BOUGHT, RACE_LOST, LIMIT }
    private var limitSeller = "*"; private var limitName = ""

    /** 1.1.18 (the owner's tablet, 2026-12-11 10:48 - the one checkout a phone ever started: Buy Now was answered with Amazon's error
     *  page; the checkout waited 30 s on it and gave up, ONE try, while Amazon's offer stayed in its list for two more minutes -
     *  the owner: "A missed opportunity is a program failure"): Amazon's error page ends a try at once (the page part says so), and
     *  the next try starts at once, by another way, while the offer is still there: the product's page again, then the offer's own
     *  Buy Now address (taken from Amazon's offers list - the PC's way since v164). At most ROUTE_TRIES in a row; the rule for
     *  failed tries after that is the one of 1.1.7 (waits of 30 s, 1, 2, 5 min; a new restock ends them). */
    fun buy(p: Product, price: Double?, forcePractice: Boolean = false) = meter.run("checkouts") {
        errorPageEnd = false
        buyNow(p, price, forcePractice, null)
        var n = 0
        while (errorPageEnd && !forcePractice && !s().practice && n < ROUTE_TRIES) {
            n++; errorPageEnd = false; routeTries++
            val cur = store.product(p.id) ?: break
            if (!canAutoBuy(cur)) break
            val o = offerIds[p.asin]?.takeIf { now() - it.third < OFFER_FRESH_MS && it.second > 0 && it.second <= cur.cap + 0.001 }
            if (n % 2 == 0 && o != null) {
                log("${p.label}: Amazon answered with its error page - trying again at once by the offer's own Buy Now address (\$${money(o.second)}).")
                buyNow(cur, o.second, false, ListLook.directUrl(az(p).asin, o.first))
            } else {
                log("${p.label}: Amazon stopped this checkout - trying again at once from the product's page.")
                lastReply = null
                val ok = try { meter.run("looks") { openAndRead(cur) } } catch (e: Exception) { false }
                val a = store.product(p.id)
                if (ok && a != null && a.buyable && canAutoBuy(a)) buyNow(a, a.price, false, null)
                else if (o != null) { log("${p.label}: the page does not offer it now - trying the offer's own Buy Now address (\$${money(o.second)})."); buyNow(a ?: cur, o.second, false, ListLook.directUrl(az(p).asin, o.first)) }
                else break
            }
        }
    }
    /** (the tests written before 1.1.18 count every store page that is opened: they switch the sign-in check off; its own tests leave it on) */
    @Volatile var signChecksOn = true
    private var bbNoPage = 0L
    private var runNow: StoreRun? = null; private var waySkipped = false
    /** store -> checkouts in a row in which Buy now led nowhere (or was left out because of that) */
    private val wayMiss: HashMap<String, Int> = HashMap<String, Int>().also { m ->
        try { MiniJson.obj(store.readFile("store_ways.json") ?: "")?.forEach { (k, v) -> v.asLong()?.let { m[k] = it.toInt().coerceIn(0, 1000) } } } catch (e: Exception) { } }
    private fun wayNote(key: String, led: Boolean?, skipped: Boolean) {
        val was = wayMiss[key] ?: 0
        val n = when { led == true -> 0; led == false || skipped -> was + 1; else -> was }
        if (n != was) { wayMiss[key] = n; try { store.writeFile("store_ways.json", MiniJson.write(wayMiss)) } catch (e: Exception) { } }
    }
    fun waysText(): String = "The stores' ways to the checkout (1.1.18: Buy now first; where it led nowhere $WAY_MISSES times in a row, Add to cart straight away, Buy now tried again every ${WAY_AGAIN}th time): " +
        Stores.ALL.joinToString("; ") { "${it.name}: " + ((wayMiss[it.key] ?: 0).let { n -> if (n >= WAY_MISSES) "Add to cart first (Buy now led nowhere $n times)" else if (n > 0) "Buy now first (led nowhere $n time(s))" else "Buy now first" }) }
    private var errorPageEnd = false
    private var routeTries = 0L; private var directTries = 0L; private var directOrders = 0L
    /** asin -> (Amazon's own offer's number, its price, when the list showed it) */
    private val offerIds = java.util.concurrent.ConcurrentHashMap<String, Triple<String, Double, Long>>()
    fun routesText(): String = "Amazon checkout, the next way at once (1.1.18: Amazon's error page ends a try at once; then the page again, then the offer's own Buy Now address): " +
        "tries after an error page $routeTries, by the offer's own address $directTries (ordered that way $directOrders); offers whose number is in hand: ${offerIds.count { now() - it.value.third < OFFER_FRESH_MS }}. Best Buy (1.1.18: its product pages are not opened on a phone - its quick check is the reading, its add-to-cart request starts a checkout): readings taken that way $bbNoPage"

    private fun buyNow(p: Product, price: Double?, forcePractice: Boolean, direct: String?) {
        var lockHeld = false                     // 2.15: this device holds the shared checkout lock for it
        val practice = forcePractice || s().practice
        busyWith = "checking out ${p.label}" + if (practice) " (practice)" else ""
        if (!practice && !canAutoBuy(p)) { busyWith = "idle"; return }
        store.update(p.id) { it.copy(inProgress = true, status = if (practice) "PRACTICE CHECKOUT - starting" else "CHECKOUT - starting") }
        log("${p.label}: ${if (practice) "PRACTICE checkout" else "CHECKOUT"} started" + (price?.let { " (\$${money(it)}, cap \$${money(p.cap)})" } ?: ""))
        page.images(true)
        page.visited()                                  // (forget the pages before this checkout)
        var end = End.STOPPED; var why = ""; var order: String? = null; var paid: Double? = price
        val startedAt = now()
        var allowedAt = 0L
        var practiceFees: Map<String, Any?>? = null
        var submitted = false
        try {
            val b = if (direct != null) {
                // (the offer's own Buy Now address: Amazon's checkout for exactly that offer - every check is made on the checkout page
                //  itself, as after a Buy Now press: the product, quantity one, the price against your cap, the one-order lock)
                directTries++
                if (!page.open(direct, 20_000)) { why = "Amazon's Buy Now address for the offer did not open"; end = End.FAILED; return }
                page.ask(mapOf("bb" to "direct", "product" to az(p).forPage(), "price" to price, "hit" to now()), 10_000)
            } else { ladder.press(lastEarly); ladderSave()
                page.ask(mapOf("bb" to "begin", "product" to az(p).forPage(), "price" to price, "hit" to now()), 10_000) }
            if (b != null && b["ok"] == false && b["reason"] is String) { why = b["reason"] as String; return }
            var seen = 0L
            var until = now() + CHECKOUT_MS
            loop@ while (now() < until) {
                val m = page.ask(mapOf("bb" to "msgs", "since" to seen), 4_000)
                if (m == null || m["ok"] != true) { clock.sleep(150); continue }
                for (x in m["msgs"].asList().mapNotNull { it.asMap() }) {
                    seen = maxOf(seen, x["n"].asLong() ?: 0)
                    val t = x["type"].asStr() ?: ""; val reason = x["reason"].asStr() ?: ""
                    if (t != "CHECKOUT_PRICE_EVIDENCE") log("  checkout step: $t" + (if (reason.isNotBlank()) " - $reason" else "") +
                        listOf("page", "step", "label").mapNotNull { k -> x[k]?.let { v -> " $k=$v" } }.joinToString("") +
                        (x["headings"]?.let { " headings=$it" } ?: "") + (x["notes"]?.let { " notes=$it" } ?: "") +
                        (x["fees"]?.let { " fees=" + MiniJson.write(it) } ?: ""))
                    when (t) {
                        "CHECKOUT_PRICE_EVIDENCE" -> store.update(p.id) { it.copy(status = "checkout: " + reason.lowercase().replace('_', ' ')) }
                        "SUBMITTING" -> {
                            allowedAt = now()
                            if (practice) {
                                practiceFees = x["fees"].asMap()
                                page.ask(mapOf("bb" to "reply", "n" to x["n"], "value" to mapOf("ok" to false, "reason" to "practice run - stopped before Place your order")), 4_000)
                                end = End.PRACTICE_OK
                                continue@loop
                            }
                            // 2.15: the race - the first of your devices at Place your order claims the product; the others stop
                            val claim = if (raceOn()) try { raceLock(p.asin) } catch (e: Exception) { null } else null
                            if (claim == false) {
                                page.ask(mapOf("bb" to "reply", "n" to x["n"], "value" to mapOf("ok" to false, "reason" to "another of your devices is ordering it")), 4_000)
                                end = End.RACE_LOST; why = "another of your devices got to Place your order first - not ordered here"; return
                            }
                            if (claim == true) { lockHeld = true; detail("${p.label}: this device won the race to Place your order (the shared lock).") }
                            // 1.1.15 (the review of 2026-12-04, APP-01): the shared lock could not be ASKED (the relay did not answer) and
                            // another of your phones is the one first in line: this one does not order - "one order" must not rest
                            // on the hope that the other one failed. (A device on its own, or the one that is first in line,
                            // goes on: a phone that buys alone must never lock itself out.)
                            if (claim == null && raceOn() && otherPhoneBuys() && overrideDesk != p.id) {
                                page.ask(mapOf("bb" to "reply", "n" to x["n"], "value" to mapOf("ok" to false, "reason" to "the shared lock could not be asked")), 4_000)
                                end = End.STOPPED; why = "the shared lock between your devices could not be asked (no answer), and another of your phones is first in line - not ordered here"; return
                            }
                            // 2.2: Who buys = both - the PC's own try first (when the shared lock could not be asked)
                            val h0 = now()
                            val held = if (claim == true) null else holdForPc(p, startedAt, lockUnasked = claim == null && raceOn())
                            until += now() - h0                  // (the wait does not count against the checkout's own time)
                            if (held != null) {
                                page.ask(mapOf("bb" to "reply", "n" to x["n"], "value" to mapOf("ok" to false, "reason" to held)), 4_000)
                                if (held.startsWith("PC: ")) { end = End.PC_BOUGHT; why = held.removePrefix("PC: ") } else { end = End.STOPPED; why = held }
                                return
                            }
                            // the one-per-product lock: written down BEFORE the page may press Place your order
                            val cur = store.product(p.id)
                            // 1.1.15 (APP-02): the cap as it is NOW against the item price the checkout shows - you may have lowered
                            // the cap while the checkout ran (the page checked against the cap of its start)
                            val shown = x["fees"].asMap()?.get("base").asDouble()
                            val overNow = cur != null && shown != null && (cur.cap <= 0 || shown > cur.cap + 0.001)
                            var ok = cur != null && canAutoBuy(cur) && !overNow
                            var notWhy = if (overNow) "the checkout's price \$${money(shown ?: 0.0)} is over your cap now (\$${money(cur?.cap ?: 0.0)})" else "switched off or already ordered meanwhile"
                            if (ok) {
                                store.update(p.id) { it.copy(attempted = true, submittedAt = now(), status = "PLACING THE ORDER") }
                                // (APP-10: the lock is read back from the phone's storage - no order on a lock that was not saved)
                                if (store.savedAs(p.id) { it.attempted }) submitted = true
                                else { ok = false; notWhy = "this phone could not save its one-order lock (its storage did not take it) - nothing was ordered"
                                    store.update(p.id) { it.copy(attempted = false, status = "STOPPED - the one-order lock could not be saved") } }
                            }
                            page.ask(mapOf("bb" to "reply", "n" to x["n"], "value" to mapOf("ok" to ok, "reason" to if (ok) "" else notWhy)), 4_000)
                            if (!ok) { why = notWhy; return }
                            log("${p.label}: Place your order allowed (item \$${money(x["fees"].asMap()?.get("base").asDouble() ?: price ?: 0.0)}) - waiting for Amazon's confirmation")
                        }
                        "PURCHASE_SUCCESS" -> { end = End.BOUGHT; order = x["orderNumber"].asStr(); paid = x["price"].asDouble() ?: paid; if (direct != null) directOrders++; return }
                        "SUBMISSION_UNCLEAR" -> {
                            val found = orderCheck(p)
                            if (found != null) { end = End.BOUGHT; order = found; return }
                            end = End.UNCLEAR; why = "Amazon did not confirm the order and it is not (yet) in your Amazon orders" + if (reason.isNotBlank()) ": $reason" else ""; return
                        }
                        "DEFINITE_SUBMISSION_FAILURE" -> { end = End.FAILED; why = "ORDER NOT PLACED - $reason"; return }
                        "ACTION_REQUIRED" -> { end = End.STOPPED; why = reason; actionRequired(p, reason); return }
                        "SHIPPING_APPROVAL_REQUIRED" -> {
                            val f = x["fees"].asMap()
                            end = End.STOPPED; why = "shipping \$${money(f?.get("shipping").asDouble() ?: 0.0)} is over \$20"
                            alerts.needYou("Shipping costs need your OK", "${p.label}: shipping is over \$20 (\$${money(f?.get("shipping").asDouble() ?: 0.0)}) - not bought. Open Amazon to buy it yourself if you still want it.", p)
                            return
                        }
                        "FLOW_BLOCKED" -> {
                            if (practice && end == End.PRACTICE_OK) return
                            if ((x["page"].asStr() ?: "").startsWith("/ap/")) {        // (Amazon's sign-in / verification pages)
                                end = End.STOPPED; why = "Amazon asked to sign in"; actionRequired(p, "sign in required"); return
                            }
                            if (Regex("purchase limit", RegexOption.IGNORE_CASE).containsMatchIn(reason)) {
                                // 1.1.5: Amazon's own limit for this account - for the seller whose offer was in the buy box
                                limitSeller = x["limitSeller"].asStr()?.ifBlank { null } ?: "*"; limitName = x["limitSellerName"].asStr() ?: ""
                                end = End.LIMIT; why = reason; return
                            }
                            // (1.1.18: Amazon's error page, or its checkout not opening for the offer's own address: the next way at once - see buy())
                            if (x["errorPage"] == true || x["routeFailed"] == true || reason.contains("error page")) errorPageEnd = true
                            end = End.FAILED; why = "Amazon checkout: $reason"; return
                        }
                    }
                }
                clock.sleep(120)
            }
            if (end == End.PRACTICE_OK) return
            if (submitted) {
                val found = orderCheck(p)
                if (found != null) { end = End.BOUGHT; order = found } else { end = End.UNCLEAR; why = "Amazon did not answer within ${CHECKOUT_MS / 1000} s after Place your order" }
            } else { end = End.FAILED; why = "the checkout did not finish within ${CHECKOUT_MS / 1000} s" }
        } finally {
            if ((end == End.FAILED || end == End.STOPPED) && !why.contains("sign in", true) &&
                (try { page.visited() } catch (e: Exception) { emptyList() }).any { it.startsWith("/ap/") }) {
                // Amazon showed its sign-in / verification page during this checkout: that is why it did not finish
                why = "Amazon asked to sign in"; end = End.STOPPED; actionRequired(p, "sign in required")
            }
            if (end != End.BOUGHT) try { page.ask(mapOf("bb" to "reset"), 4_000) } catch (e: Exception) { }    // (no unfinished checkout is left in the browser)
            // 2.15: the shared lock - bought (or maybe bought) keeps your other devices out; anything else frees it at once
            if (lockHeld) try { raceRelease(p.asin, if (end == End.BOUGHT || end == End.UNCLEAR) "bought" else "failed") } catch (e: Exception) { }
            finish(p, end, why, order, paid, practiceFees, submitted)
            sheet.add("checkouts", now() - startedAt)
            try {
                // 1.1.9 (owner, 2026-11-28: "the phones are set to buy even without the computer so this needs to be verified to work"):
                // every checkout's times are kept for the report - from the look that saw it to how it ended
                fun d(a: Long, b: Long) = String.format(java.util.Locale.US, "%.1f s", (b - a).coerceAtLeast(0) / 1000.0)
                val seenAt = (store.product(p.id)?.episodeStart ?: 0L).takeIf { it in 1..startedAt && startedAt - it < 600_000L } ?: startedAt
                buyTimes.addLast(java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(startedAt)) + " ${p.label}: seen -> checkout started ${d(seenAt, startedAt)}" +
                    (if (allowedAt > 0) ", -> at Place your order ${d(startedAt, allowedAt)}" else "") + ", -> ended ${d(startedAt, now())} after the start: " +
                    when (end) { End.BOUGHT -> "BOUGHT"; End.PRACTICE_OK -> "practice reached Place your order (nothing bought)"; End.UNCLEAR -> "order sent, Amazon's answer unclear"
                        else -> "not bought - " + why.take(90) } + (if (pcHeardNow()) "" else " (no PC was heard - this phone alone)"))
                while (buyTimes.size > 12) buyTimes.removeFirst()
            } catch (e: Exception) { }
            try { page.images(false) } catch (e: Exception) { }
            busyWith = "idle"
        }
    }

    private fun finish(p0: Product, end: End, why: String, order: String?, paid: Double?, fees: Map<String, Any?>?, submitted: Boolean) {
        val p = store.product(p0.id) ?: p0
        when (end) {
            End.BOUGHT -> {
                store.update(p.id) { it.copy(inProgress = false, purchased = true, attempted = true, buy = false, orderNumber = order, status = "BOUGHT - checking your Amazon orders") }
                log("${p.label}: BOUGHT at \$${money(paid ?: 0.0)}" + (order?.let { " - order $it" } ?: "") + ". Looking it up in your Amazon orders before telling you.")
                val ok = verifyBought(p, order)
                store.update(p.id) { it.copy(status = if (ok != null) "BOUGHT - order ${ok} (in your Amazon orders)" else "BOUGHT - order ${order ?: "?"} (not in your order list yet - check Amazon)", orderNumber = ok ?: order) }
                store.addPurchase(Purchase(now(), p.asin, p.label, paid, ok ?: order, ok != null))
                alerts.bought(store.product(p.id) ?: p, paid, ok ?: order, ok != null)
                // 1.5: Buy 2 / 3 - separate orders: until that many were bought (counted from when you chose it), it is bought again
                val q = store.product(p.id)
                if (q != null && q.qty > 1) {
                    val n = store.purchases().count { it.asin == q.asin && it.at >= q.qtySince && it.order != null }
                    if (n < q.qty) {
                        store.update(p.id) { it.copy(purchased = false, attempted = false, buy = true, orderNumber = null, status = "BOUGHT $n of ${q.qty} - the next one is bought too") }
                        log("${p.label}: $n of ${q.qty} bought - the next order follows (Buy ${q.qty}).")
                    } else log("${p.label}: all ${q.qty} bought.")
                }
            }
            End.PRACTICE_OK -> {
                val f = fees
                val txt = "Practice checkout reached Place your order and stopped (nothing bought)" +
                    (f?.let { " - item \$${money(it["base"].asDouble() ?: 0.0)}, tax \$${money(it["tax"].asDouble() ?: 0.0)}, shipping \$${money(it["shipping"].asDouble() ?: 0.0)}, total \$${money(it["total"].asDouble() ?: 0.0)}" } ?: "")
                store.update(p.id) { it.copy(inProgress = false, practiceOkAt = now(), status = "PRACTICE OK - reached Place your order") }
                log("${p.label}: $txt")
                alerts.practice(store.product(p.id) ?: p, txt)
            }
            End.RACE_LOST -> {
                // (nothing counts against this device; the winner's purchase comes over the link and turns Buy off as usual)
                store.update(p.id) { it.copy(inProgress = false, status = "ANOTHER OF YOUR DEVICES IS ORDERING IT - not ordered here") }
                log("${p.label}: $why.")
            }
            End.PC_BOUGHT -> {
                // (one order per product: Buy goes off here; the PC's purchase comes over the link as usual)
                store.update(p.id) { it.copy(inProgress = false, buy = false, status = "THE PC BOUGHT IT - not ordered here") }
                log("${p.label}: $why (Who buys: both).")
            }
            End.UNCLEAR -> {
                store.update(p.id) { it.copy(inProgress = false, attempted = true, buy = false, status = "ORDER MAY HAVE BEEN PLACED - check Amazon") }
                log("! ${p.label}: order unclear - $why. Not bought again (press Re-arm after checking Amazon).")
                alerts.problem("${p.label}: order unclear - $why")
                store.addPurchase(Purchase(now(), p.asin, p.label, paid, null, false, "unclear - check Amazon"))
                alerts.needYou("Check your Amazon orders", "${p.label}: $why. Restalker will not buy it again until you press Re-arm.", p)
            }
            End.LIMIT -> {
                // 1.1.5 (owner, 2026-11-24): kept for THAT seller only, 6 hours; no failed try is counted, nothing is locked, Buy stays on
                val who = when { limitSeller == "*" -> "a seller that could not be read"; limitName.isNotBlank() -> limitName; limitSeller == "ATVPDKIKX0DER" -> "Amazon.com"; else -> "seller $limitSeller" }
                val already = (p.limitsAt(now())[limitSeller]?.get("until").asLong() ?: 0) > now() + LIMIT_MS - 15 * 60_000L
                store.update(p.id) { it.withLimit(limitSeller, limitName, now() + LIMIT_MS, now()).copy(inProgress = false, buyable = false,
                    status = "SELLER LIMIT - Amazon's purchase limit reached for $who; left alone for 6 hours, another seller's offer is still bought") }
                log("${p.label}: Amazon's purchase limit reached for $who - that seller's offer is left alone for 6 hours" +
                    (if (limitSeller == "*") " (the seller could not be read: the whole listing rests)" else "; an offer of another seller at or under your cap is still bought") + ". Nothing is locked.")
                if (!already) alerts.needYou("Amazon's purchase limit reached", "${p.label}: Amazon's checkout says you have reached its purchase limit for this item" +
                    (if (limitSeller == "*") ". Restalker does not try this listing for 6 hours, then tries again by itself."
                     else " from $who. Restalker leaves $who's offer alone for 6 hours; an offer from another seller at or under your cap is still bought.") +
                    " Buy stays on (nothing is locked) - switch Buy off and on to try sooner.", p)
            }
            End.FAILED, End.STOPPED -> {
                val ep = p.episodeStart
                val fails = if (p.failEpisode == ep) p.fails + 1 else 1
                val lock = fails >= LOCK_AFTER
                // 1.1.7 (owner, 2026-11-25: a 10-minute wait "seems too late"; "what am I sacrificing ... who is being harmed"): the wait
                // spares Amazon the same failing checkout again and again - but while it lasts this device does not buy, so it is as
                // short as it can be: 30 s, then 1, 2 and at most 5 minutes while the failures go on, and a NEW restock or another
                // price ends it at once (setSeen). Until 1.1.6: 10 minutes after 3 tries, whatever happened meanwhile.
                val restMs = if (lock) REST_STEPS[minOf(fails - LOCK_AFTER, REST_STEPS.size - 1)] else 0L
                val restWord = if (restMs < 120_000L) "${restMs / 1000} s" else "${restMs / 60_000} min"
                store.update(p.id) {
                    it.copy(inProgress = false, attempted = it.attempted && !why.startsWith("ORDER NOT PLACED"),     // (Amazon said no order: may be tried again)
                        fails = fails, failEpisode = ep, lockedUntil = if (lock) now() + restMs else it.lockedUntil,
                        status = (if (end == End.FAILED) "NOT BOUGHT - " else "STOPPED - ") + why.take(160))
                }
                log("${p.label}: ${if (end == End.FAILED) "not bought" else "stopped"} - $why" + if (lock) " (the same offer waits $restWord after $fails tries; a new restock or another price ends the wait at once)" else "")
                alerts.problem("${p.label}: ${if (end == End.FAILED) "not bought" else "stopped"} - $why")
                if (fails == LOCK_AFTER) alerts.needYou("Checkout is not finishing", "${p.label}: $fails checkouts in a row did not finish (last: ${why.take(120)}). The same offer is tried again in $restWord (then at longer waits, at most 5 min); a new restock or another price is tried at once.", p)
            }
        }
    }

    private fun actionRequired(p: Product, reason: String) {
        val signin = Regex("sign ?in|password|login", RegexOption.IGNORE_CASE).containsMatchIn(reason)
        val check = Regex("challenge|verification|captcha", RegexOption.IGNORE_CASE).containsMatchIn(reason)
        if (signin) {
            val already = signinHold()
            store.setSettings { it.copy(signinNeededAt = now()) }
            log("! Amazon asked to sign in - no checkout until you sign in (tap Amazon sign-in in the app).")
            if (already) return                         // (told once - not again at every look)
        }
        if (check) {                                    // a robot check during a checkout: rest like on a product page
            val streak = s().cooldownStreak + 1; val rest = minOf(60L * 60_000, 10L * 60_000 * streak)
            store.setSettings { it.copy(cooldownUntil = now() + rest, cooldownStreak = streak) }
        }
        val title = when { signin -> "Sign in to Amazon in the app"; check -> "Amazon wants to check it's you"; else -> "Amazon needs you" }
        val text = when {
            signin -> "${p.label} was buyable but Amazon wants you to sign in. Open the app and press Amazon sign-in."
            check -> "${p.label} was buyable but Amazon showed a security check. Open the app, press Show browser and finish it yourself."
            else -> "${p.label}: $reason"
        }
        alerts.needYou(title, text, p)
    }

    // ------------------------------------------------------------------ your Amazon orders (the desktop's order check)
    /** Reads your Amazon order list for every product set to buy: the orders already there (so a new one can be told apart). */
    /** 1.6 (owner: pictures): a product without its picture (one that is not watched is never looked at) gets ONE look for it when there
     *  is time - Wi-Fi only, at most once a day per product, nothing else is done on that page. -> true when a page was opened. */
    private fun pictureOnce(): Boolean {
        // (1.7) also for a product whose picture was dropped as not a product picture
        // (2.8: not for a product that has the PC's or the central list's picture - no Amazon page is opened for those)
        val p = store.products().firstOrNull { Pics.needsOwn(it) && now() - it.picTriedAt > PIC_RETRY_MS && Asin.parse(it.asin) != null } ?: return false
        if (network() != "wifi") return false
        store.update(p.id) { it.copy(picTriedAt = now()) }
        status("Getting the picture of ${p.label}")
        // (1.1.18: by the watching browser - the signed-in one opens Amazon's pages only to buy and to read your orders)
        val pg = wPage
        if (watchPageIn != null) try { pg.face("tablet") } catch (e: Exception) { }
        pg.images(false)
        if (!pg.goto(p.url)) return true
        takePicture(p, pg)
        return true
    }

    /** 1.7: reads the product's picture from the open page (only a real product picture - Pics.valid). What the page had is kept in
     *  [picInfo] for the diagnostics and the self-check (when none was found). */
    private fun takePicture(p: Product, pg: Page = lookPg) {
        val r = pg.ask(mapOf("bb" to "picture"), 4_000)
        val cands = (r?.get("pictures").asList().map { it.asStr() } + listOf(r?.get("picture").asStr())).filterNotNull()
        picInfo[p.asin] = (r?.get("pinfo").asStr() ?: if (r == null) "no answer from the page" else "-").take(300)
        val bad = (store.readFile(BAD_PICS) ?: "").split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
        val c = Pics.choose(cands, p.asin, store.products(), bad)
        if (c != null) { store.update(p.id) { it.copy(image = c) }; picInfo[p.asin] = "found" }
        else if (cands.isNotEmpty()) picInfo[p.asin] = "only pictures of other products / known bad: " + cands.mapNotNull { Pics.id(it) }.distinct().take(4).joinToString(",")
    }

    fun readOrders() {
        busyWith = "reading your Amazon orders"
        val armed = store.products().filter { it.buy && it.watch }.map { it.asin }.distinct()
        val asked = armed.associateWith { movedUse[it] ?: it }
        store.setSettings { it.copy(ordersReadAt = now()) }
        page.images(false)
        if (!page.goto(ORDERS_URL)) { busyWith = "idle"; return }
        val known = HashMap(s().ordersKnown)
        for (a in armed) {
            val r = page.ask(mapOf("bb" to "orders", "asin" to (asked[a] ?: a)), 15_000) ?: continue
            if (r["signin"] == true) {
                store.setSettings { it.copy(signinNeededAt = now()) }
                log("! Your Amazon order list needs a sign-in - press Amazon sign-in in the app.")
                if (now() - s().needYouAt > 60 * 60_000L) { store.setSettings { it.copy(needYouAt = now()) }; alerts.needYou("Sign in to Amazon in the app", "Restalker can't read your Amazon orders (and can't buy) until you sign in: open the app and press Amazon sign-in.") }
                break
            }
            known[a] = r["ids"].asList().mapNotNull { it.asStr() }
        }
        store.setSettings { it.copy(ordersKnown = known) }
        busyWith = "idle"
    }

    /** Looks at your orders for an order of this product that was not there before. order number / null (not found or not readable). */
    private fun lookForNewOrder(p: Product, hint: String?): String? {
        if (!page.goto(ORDERS_URL)) return null
        val r = page.ask(mapOf("bb" to "orders", "asin" to az(p).asin), 15_000) ?: return null
        if (r["signin"] == true) return null
        val ids = r["ids"].asList().mapNotNull { it.asStr() }
        if (hint != null && hint in ids) return hint
        val before = s().ordersKnown[p.asin] ?: emptyList()
        return ids.firstOrNull { it !in before }
    }

    private fun orderCheck(p: Product): String? {
        for (wait in longArrayOf(12_000, 45_000)) { clock.sleep(wait); lookForNewOrder(p, null)?.let { return it } }
        return null
    }

    private fun verifyBought(p: Product, order: String?): String? {
        for (wait in VERIFY_LOOKS) { clock.sleep(wait); lookForNewOrder(p, order)?.let { return it } }
        return null
    }

    private fun status(t: String) = alerts.status(t)

    companion object {
        /** 1.7: per product code - what its page showed when its picture was looked for ("found", or which picture fields it had). */
        val picInfo = java.util.concurrent.ConcurrentHashMap<String, String>()
        /** 1.8.1: picture ids that are no product picture (one per line). */
        const val BAD_PICS = "badpics.txt"
        const val ORDERS_URL = "https://www.amazon.com/gp/css/order-history"
        const val ORDERS_EVERY = 30 * 60_000L
        const val SIGN_CHECK_MS = 6 * 3_600_000L          // 1.1.18: a store's sign-in is checked ahead this often
        const val SIGN_CHECK_MOBILE_MS = 24 * 3_600_000L  // ... on mobile data once a day at most
        const val SIGN_FIRST_MS = 90_000L
        /** (the PC's _ACCOUNT_PAGE: the stores whose home page greets nobody where it can be read) */
        val SIGN_ACCOUNT = mapOf("walmart" to "https://www.walmart.com/account", "gamestop" to "https://www.gamestop.com/account/")
        const val SIGN_KEEP_MS = 14 * 86_400_000L          // ... "seen signed in" counts this long against an account page that asks for the password
        const val WAY_MISSES = 2                          // 1.1.18: Buy now led nowhere this often in a row at a store -> Add to cart first there ...
        const val WAY_AGAIN = 5                           // ... and Buy now is tried again at every 5th checkout
        const val ROUTE_TRIES = 4                         // 1.1.18: tries in a row after Amazon's error page (the page, the offer's address, in turn)
        const val OFFER_FRESH_MS = 5 * 60_000L            // ... an offer's number from the list counts this long
        const val FRESH_MAX = 3                           // 1.1.18: fresh watching identities in a row without a good answer between them
        const val FRESH_GAP_MS = 20_000L
        const val PUBLIC_MISSES = 3                       // 1.1.18: looks by the signed-in browser that did not have the offer the watching one saw
        const val PUBLIC_ASK_MS = 30_000L
        fun floorMs(tier: String): Long = if (tier == "low") 10 * 60_000L else 5 * 60_000L      // 1.1.17: see step()
        /** 1.1.19: how often a whole page goes out at least while the quick look does not work - what the data limit pays for.
         *  [bytes] / [n]: what this phone's page looks have cost so far (under 3 of them: PAGE_KB). */
        fun pageFloorMs(tier: String, bytes: Long, n: Int): Long {
            val one = if (n >= 3 && bytes > 0) (bytes / n).coerceIn(60L * 1024, 2_000L * 1024) else PAGE_KB * 1024
            return (one * 3_600_000.0 / DataBudget.perHour(tier)).toLong().coerceIn(30_000L, 30 * 60_000L)
        }
        /** (1.1.20: central settings may set both - 60 to 2000 KB; 30 min to 24 h) */
        val PAGE_KB: Long get() = Central.num("page_kb", 360, 60, 2000)
        val AMZ_WAY_BACK_MS: Long get() = Central.num("amz_way_back_min", 360, 30, 1440) * 60_000L
        const val CHECKOUT_MS = 150_000L
        const val LOCK_AFTER = 3
        const val LOCK_MS = 300_000L             // (1.1.7: the longest wait after failed checkouts - see REST_STEPS)
        const val LIMIT_MS = 6 * 3_600_000L       // 1.1.5: how long a seller Amazon's purchase limit was reached for is left alone (as on the desktop)
        /** 1.1.7: the waits after checkouts in a row that did not finish - short first, longer only while they go on (see buy's end). */
        val REST_STEPS = longArrayOf(30_000L, 60_000L, 120_000L, 300_000L)
        // 1.1.9, the light look - the pace is the safeguard (Amazon is never asked faster than this by one phone, whatever is due):
        // 1.1.11: the other stores. A store page is a whole page, so this device's OWN looks there are few: one page of another
        // store at most every STORE_GAP_MS while charging (STORE_GAP_BATTERY_MS on battery), each link at most every
        // STORE_EVERY_MS - and only while the next Amazon look is STORE_SLACK_MS away. A restock somebody reports is looked at at once.
        // What a store's page costs is MEASURED at every look (the bytes this app received while it was open), and the usual
        // round through the stores spends at most STORE_MB_H_* an hour on them: the gap between two store pages follows what the
        // pages really cost on this device, not a guess (a page of 300 KB: every 72 s while charging; one of 1.5 MB: every 6
        // minutes). The numbers: the app's own "high data use" alarm is 60 MB an hour and watching Amazon takes up to about 25 -
        // the stores stay well under the rest while charging, take a good third of that on battery, and a fifth on mobile data
        // (where they are off unless you allow them). A reported restock and the look after a failed checkout are not held back.
        const val STORE_SHARE = 0.4
        const val NOCAP_FILE = "nocap_told.json"
        const val STORE_MB_H_CHARGING = 15.0
        const val STORE_MB_H_BATTERY = 6.0
        const val STORE_MB_H_MOBILE = 3.0
        const val STORE_PAGE_GUESS = 1_000_000L      // a store page before the first one was measured (and where bytes cannot be counted)
        const val STORE_BUY_WEIGHT = 3.0             // a page this device may buy at comes round this many times as often as one it only tells about
        const val STORE_SLACK_MS = 8_000L
        const val STORE_GAP_MS = 30_000L
        const val STORE_GAP_BATTERY_MS = 120_000L
        const val STORE_EVERY_MS = 10 * 60_000L
        const val STORE_HINT_GAP_MS = 20_000L
        /** 1.1.12: a product shown in stock at a store, set to Buy: its page is looked at for that at most this often. */
        const val STORE_KNOWN_GAP_MS = 60_000L
        const val STORE_REST_MS = 30 * 60_000L      // a store showed a human / security check: none of its pages for this long (doubling to 2 h)
        const val STORE_REST_MAX_MS = 2 * 3_600_000L
        const val STORE_OVER_MS = 2 * 3_600_000L    // a checkout there found the price over the cap: not started again for this long
        const val STORE_HOLD_MS = 6 * 3_600_000L    // a store asked for a sign-in / did not take the payment: nothing is tried there until the app's browser was used, or this long
        const val STORE_LIGHT_MS = 45_000L          // 1.1.14: a store's quick check this often while charging on Wi-Fi ...
        const val STORE_LIGHT_BATTERY_MS = 90_000L  // ... on battery on Wi-Fi ...
        const val STORE_LIGHT_MOBILE_MS = 240_000L  // ... and on mobile data (when you allowed the other stores there)
        const val LIGHT_FAILS = 3                   // quick checks in a row that could not be read before the store keeps its page looks alone ...
        const val LIGHT_OFF_MS = 30 * 60_000L       // ... for this long
        const val FACE_FAILS = 3                    // 1.1.14: looks in a row at a store that could not be read before its pages are asked for the other way
        const val STORE_CHECK_RETRY_MS = 30 * 60_000L   // 1.1.14: what a store's check stopped is gone back for when you opened that store within this time
        const val STORE_CHECK_TELL_MS = 10 * 60_000L    // 1.1.14: a check that stands between you and a product in stock is told again after this (was: once in 6 hours)
        const val STORE_TRIES = 3                   // checkouts for ONE restock at a store that may fail for no clear reason before it is left to the next restock
        const val LIGHT_GAP_MS = 6_000L           // at least this long between two looks of this phone (at most 10 a minute; the PC's own rule is 18)
        const val PAGE_EVERY_LOOKS = 10           // each product's whole page is still opened at every 10th of its turns (the check-up: picture, name, a check of the list) ...
        const val PAGE_EVERY_MS = 60 * 60_000L    // ... and never more often than this (1.1.16: an hour - it was 15 minutes; the network covers one phone's wrong look)
        const val PAGE_AFTER_HINT_MS = 120_000L   // a reported restock the list does not show: the page is opened too, unless it was in the last 2 minutes
        const val CLOSE_EVERY_MS = 6_000L         // a restock that was just reported: its offers list this often ...
        const val CLOSE_FOR_MS = 180_000L         // ... for this long after the newest report (the PC watches the same way: 3 minutes)
        const val CLOSE_MAX_MS = 600_000L         // ... at most this long for one restock
        const val CLOSE_PER_HOUR = 8              // at most this many such watches an hour (battery)
        const val HOT_MS = 6 * 3_600_000L         // a product with a sign of a restock in the last 6 hours is looked at twice as often ...
        const val HOT_MIN_MS = 30_000L            // ... but never more often than this
        const val LIST_CHECK_MS = 300_000L        // the page backstop checks the list's "no offer" when that was said within this time
        const val OWN_GAP_MS = 30_000L            // your own devices are told of the same product at most this often
        const val LOOK_MS = 15_000L               // 1.1.5: the longest one look at a page that is still arriving may take
        val VERIFY_LOOKS = longArrayOf(5_000, 15_000, 40_000, 120_000)
        /** 2.0: the id of a practice item (Settings -> Practice checkout with any item): never shared, removed after the practice. */
        const val PRACTICE_ID = "practice-"
        const val HOLD_MS = 85_000L             // 2.2: Who buys = both - the longest wait at Place your order for the PC's result
        const val HOLD_NONE_MS = 10_000L        // 2.2: ... and when the PC says nothing at all about this product in that time, it is not trying it
        const val LIST_SAME_MS = 20 * 60_000L   // 1.1.11: Amazon's own offer that STAYS in the offers list is one restock this long (see listNews)
        const val OVER_SAME_MS = 6 * 3_600_000L // 1.1.11: an offer over this device's cap at the same price is the same offer this long (see overNews)
        val REFUSED_HTTP = setOf(401, 403, 412, 429, 435)
        const val LIGHT_REFUSED_MS = 2 * 3_600_000L     // 1.1.15: a store that refuses its quick check is asked again after this
        const val STEP_RUNS = 4
        const val REFUSED_TELL_MS = 12 * 3_600_000L     // 1.1.15: "Amazon wants to check it's you" (the quick look) is told at most this often
        const val LEFT_KEEP_MS = 3 * 86_400_000L        // 1.1.15: a line a checkout could not take out of a cart is remembered this long
        const val ID_RETRY_MS = 6 * 3_600_000L          // 1.1.15: a store number / Target's place that could not be read is asked for again after this
        const val FIRST_GAP_MS = 20_000L                // 1.1.15: between two first looks
        const val FIRST_SLACK_MS = 8_000L               //   a first look is made while the next look of a watched product is at least this far away ...
        const val FIRST_MAX_WAIT_MS = 3 * 60_000L       //   ... and at the latest this long after the one before
        const val FIRST_AGAIN_1_MS = 2 * 60_000L        //   a first look that could not be made: again after 2 minutes,
        const val FIRST_AGAIN_2_MS = 15 * 60_000L       //   after 15,
        const val FIRST_AGAIN_MS = 2 * 3_600_000L       //   then every 2 hours
        const val FIRST_QUICK_HEAD_MS = 10 * 60_000L    //   a store's quick check has this long before its page is opened for a first reading
        const val QUICK_IN_MS = 3 * 60_000L             // 1.1.15: a quick check's "in stock" counts for a page that cannot be loaded for this long
        const val QUICK_PRICE_MS = 30 * 60_000L         // 1.1.15: a quick check's price counts for a page that shows none for this long
        const val GONE_EVERY_MS = 6 * 3_600_000L        // 1.1.15: a page its store says does not exist is looked at again every 6 hours
        const val WITH_PC_MS = 10 * 60_000L     // 1.0.9: "Both buy" while the PC is watching - this phone's own looks (Go / Crowd still at once)
        const val STANDBY_MS = 30 * 60_000L     // 1.6: was 10 min (about 80 MB an hour on the owner's phone); the desktop's view shows meanwhile
        const val PIC_RETRY_MS = 24 * 3600_000L
        const val BASELINE_FRESH = 6 * 3_600_000L          // 2.15: a product looked at in the last 6 hours is not looked at again on start-up
        fun money(d: Double) = String.format(java.util.Locale.US, "%.2f", d)
        fun secs(ms: Long) = if (ms < 90_000) "in ${(ms + 999) / 1000} s" else "in ${(ms + 59_999) / 60_000} min"
    }
}
