package com.restalker.mobile.core

/** 1.0.0 (owner, 2026-11-19: "We are close enough now to where we can reset the version number on the next release"): the numbering
 *  starts again at 1.0.0 - it comes right after 2.15. Only the NAME starts again: the app's version code (build.gradle.kts) keeps
 *  counting up, and updates go by the code alone (UpdatePlan), so every device still sees 1.0.0 as the newer one.
 *  THREE parts on purpose (1.0.0, 1.0.1, ...): the first versions of 2026-11-16/17 were 1.0 - 1.8 and their releases (mobile-v1.0 ...
 *  mobile-v1.8) are still on GitHub; a two-part 1.x name would meet its old release and never be published. */
const val APP_VERSION = "1.1.16"
const val ENGINE_FROM = "v165"            // the desktop Restalker version the page scripts in assets/engine were copied from (unchanged copies)

/** One product the phone watches (Amazon for now). The purchase fields are the one-per-product lock: once a Place order was pressed
 *  for it (attempted) or it was bought (purchased), it is never bought again until you press Re-arm. */
data class Product(
    val id: String,
    val asin: String,
    val name: String = "",
    val cap: Double = 0.0,
    val kind: String = "other",          // box / bundle / pack / other - the page must show the same kind (desktop rkShape)
    val watch: Boolean = true,
    val buy: Boolean = false,
    val tokens: List<String> = emptyList(),
    // what was last seen
    val status: String = "not checked yet",
    val price: Double? = null,
    val lastCheck: Long = 0,
    val buyable: Boolean = false,
    val episodeStart: Long = 0,         // when the current "buyable" stretch began (one restock = one episode)
    val alertedEpisode: Long = 0,       // the episode a restock message was sent for (one message per restock)
    // the purchase lock
    val inProgress: Boolean = false,
    val attempted: Boolean = false,
    val purchased: Boolean = false,
    val submittedAt: Long = 0,
    val orderNumber: String? = null,
    val fails: Int = 0,
    val failEpisode: Long = 0,
    val lockedUntil: Long = 0,
    val practiceOkAt: Long = 0,
    // 1.4: the desktop's groups for the home screen (release year, then set) - empty until a linked desktop says
    val year: String = "",
    val set: String = "",
    // 1.5: the product's picture (Amazon's own, read from its page), Buy 1 / 2 / 3 (separate orders, counted from qtySince), for sale over
    // the cap (seen here), and what the linked desktop shows now: its stock ("in" / "over" / "out"), price and when it saw it, the MSRP,
    // the TCG price and the product's other stores (each: s = store, st, pr, at)
    val image: String = "",
    val qty: Int = 1,
    val qtySince: Long = 0,
    val overCap: Boolean = false,
    val dSt: String = "",
    val dPr: Double? = null,
    val dAt: Long = 0,
    val msrp: Double? = null,
    val tcg: Double? = null,
    val tcgUrl: String = "",              // 2.4: the TCGplayer page the TCG price is from (the linked PC sends it)
    val others: List<Map<String, Any?>> = emptyList(),
    val picTriedAt: Long = 0,             // 1.6: when its page was last opened only for its picture
    val dImg: String = "",                // 1.7: the linked desktop's picture of the product (its table's)
    val cImg: String = "",                // 2.8: the central list's picture (TCGplayer's catalogue photo of exactly this product)
    val dropRef: Double? = null,          // 2.12: the price a price drop is measured from (PriceDrop) and when it was set
    val dropAt: Long = 0,
    val dropSt: String = "",              // 1.0.4: how it was for sale when that mark was set - "in" (at or under the cap) / "over" / ""
    // 1.1.5 (owner, 2026-11-24: "it is important to distinguish between sellers ... if it is a different seller, then the limit should
    // not apply and checkout should continue"): the sellers Amazon's purchase limit was reached for at this listing - seller key (Amazon's
    // own seller number, or "n:<name>", or "*" when the seller could not be read) -> {"until": ms, "name": text}. The page part does not
    // buy from a seller in this list (the desktop's content.js, sellerLimited); any other seller's offer is bought as always.
    val limits: Map<String, Map<String, Any?>> = emptyMap(),
    // 1.1.16 (owner, 2026-12-06): muted by you - no restock or price-drop message for this product (it is still watched, shared
    // with the others and bought when set to Buy); a small star marks it
    val muted: Boolean = false,
    // 1.1.16: what the NETWORK (the other Restalkers, through the relay) last saw for sale at Amazon: its price and when
    val nPr: Double? = null,
    val nAt: Long = 0,
) {
    val url: String get() = "https://www.amazon.com/dp/$asin"
    /** 1.1.16 (owner, 2026-12-06: "No restock notifications should be given to watchers if they have no cap set ... The only
     *  exception ... an alert sent if an item is restocked at MSRP"): the price a restock is TOLD at or under - your cap; without a
     *  cap the published MSRP; without either nothing is told (0). Buying needs YOUR cap, always (Engine.canAutoBuy). */
    val alertCap: Double get() = if (cap > 0) cap else (msrp?.takeIf { it > 0 } ?: 0.0)
    val label: String get() = name.ifBlank { "Amazon $asin" }

    /** 1.0.8 (owner, 2026-11-21: "I also have been unable to clear the 'bought' message on products. When I rearm something, it
     *  automatically switches back to just watching"): Re-arm = the one-order lock is cleared AND Buy is on (it needs a cap). Until 1.0.7
     *  Re-arm cleared the lock but left Buy off - the product stayed "just watching", and a linked PC heard "Buy off". */
    fun rearmed(): Product = copy(purchased = false, attempted = false, inProgress = false, fails = 0, lockedUntil = 0, orderNumber = null,
        buy = cap > 0, watch = true, limits = emptyMap(), status = if (purchased || attempted) "re-armed - it may be bought again" else status)

    /** Buy switched on or off by you. On a product that was bought (or whose order is unclear) switching Buy on is a re-arm: before 1.0.8
     *  Buy came on but the lock stayed, so it was never bought and the linked PC was told "Buy off". (Not while a checkout is running.) */
    fun withBuy(on: Boolean): Product = if (on && (purchased || attempted) && !inProgress) rearmed()
        else copy(buy = on, watch = watch || on, limits = if (on) emptyMap() else limits)       // (1.1.5: choosing Buy again ends a seller's purchase limit at once)

    /** 1.1.5: the limits that still hold at [now]. */
    fun limitsAt(now: Long): Map<String, Map<String, Any?>> = limits.filterValues { (it["until"].asLong() ?: 0) > now }

    /** 1.1.5: Amazon's checkout said "purchase limit" for this seller ([key] "*" = the seller could not be read). */
    fun withLimit(key: String, name: String, until: Long, now: Long): Product =
        copy(limits = limitsAt(now) + (key.take(80).ifBlank { "*" } to mapOf("until" to until, "name" to name.take(60))))

    /** What the desktop's content.js needs to check the page and buy (a "custom" product: everything comes from here). */
    fun forPage(): Map<String, Any?> = linkedMapOf(
        // 2.15 (owner: "the CAP should not be required to watch, but is required for buying"): no cap = watch only.
        // 1.1.16 (owner, 2026-12-06: in stock "somewhere, at ridiculous prices" is not a restock): without a cap the page counts
        // the product as a restock only at or under its MSRP; with neither cap nor MSRP never (it is still read: for sale at $X)
        "id" to "rkm-$id", "customProduct" to true, "asin" to asin, "url" to url, "cap" to (if (alertCap > 0) alertCap else NEVER_CAP),
        "name" to label, "tokens" to tokens, "forbid" to emptyList<String>(),
    ).also { if (kind in SHAPES) it["rkShape"] = kind; if (limits.isNotEmpty()) it["limitSellers"] = limits }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id, "asin" to asin, "name" to name, "cap" to cap, "kind" to kind, "watch" to watch, "buy" to buy, "tokens" to tokens,
        "status" to status, "price" to price, "lastCheck" to lastCheck, "buyable" to buyable, "episodeStart" to episodeStart,
        "alertedEpisode" to alertedEpisode, "inProgress" to inProgress, "attempted" to attempted, "purchased" to purchased,
        "submittedAt" to submittedAt, "orderNumber" to orderNumber, "fails" to fails, "failEpisode" to failEpisode,
        "lockedUntil" to lockedUntil, "practiceOkAt" to practiceOkAt, "year" to year, "set" to set,
        "image" to image, "qty" to qty, "qtySince" to qtySince, "overCap" to overCap, "dSt" to dSt, "dPr" to dPr, "dAt" to dAt,
        "msrp" to msrp, "tcg" to tcg, "tcgUrl" to tcgUrl, "others" to others, "picTriedAt" to picTriedAt, "dImg" to dImg, "cImg" to cImg,
        "dropRef" to dropRef, "dropAt" to dropAt, "dropSt" to dropSt, "limits" to limits, "muted" to muted, "nPr" to nPr, "nAt" to nAt,
    )

    /** What is known now - this phone's own look or the linked desktop's, whichever is newer: (state "in" / "over" / "out" / "", price, when). */
    fun stock(): Triple<String, Double?, Long> {
        val mine = when { lastCheck == 0L -> ""; buyable -> "in"; overCap -> "over"; else -> "out" }
        // 1.1.16 (owner, 2026-12-06: "the user doesnt care who saw it, they just care about good actionable data"): the newest good
        // reading from anyone - this phone, your PC or the network (the network only ever says "seen for sale at $X")
        val net = if (nAt > 0 && nPr != null) Triple(if (alertCap > 0 && nPr <= alertCap + 0.001) "in" else "over", nPr, nAt) else null
        val own = if (dAt > lastCheck && dSt.isNotEmpty()) Triple(dSt, dPr, dAt) else Triple(mine, price, lastCheck)
        return if (net != null && net.third > own.third) net else own
    }
    val inStock: Boolean get() = stock().first.let { it == "in" || it == "over" }

    /** 1.0.4 (owner, 2026-11-20: "it shows items in stock though they aren't watched ... there should be an indicator of how old the data
     *  is"): for sale NOW - seen for sale (at any price) within the last [HOT_FRESH_MS]. A product that is not watched is looked at only
     *  once when the app starts (Engine.BASELINE_FRESH: the same 6 hours) or by the linked PC - what was seen longer ago than that is
     *  still shown on its card, with its age, but no longer counted as "in stock now". */
    fun hot(now: Long): Boolean = inStock && now - stock().third <= HOT_FRESH_MS

    companion object {
        val SHAPES = setOf("box", "bundle", "pack")
        const val HOT_FRESH_MS = 6 * 3_600_000L
        fun fromMap(m: Map<String, Any?>): Product? {
            val id = m["id"].asStr() ?: return null
            val asin = m["asin"].asStr() ?: return null
            return Product(
                id = id, asin = asin, name = m["name"].asStr() ?: "", cap = m["cap"].asDouble() ?: 0.0, kind = m["kind"].asStr() ?: "other",
                watch = m["watch"] != false, buy = m["buy"].asBool(), tokens = m["tokens"].asList().mapNotNull { it.asStr() },
                status = m["status"].asStr() ?: "not checked yet", price = m["price"].asDouble(), lastCheck = m["lastCheck"].asLong() ?: 0,
                buyable = m["buyable"].asBool(), episodeStart = m["episodeStart"].asLong() ?: 0, alertedEpisode = m["alertedEpisode"].asLong() ?: 0,
                inProgress = m["inProgress"].asBool(), attempted = m["attempted"].asBool(), purchased = m["purchased"].asBool(),
                submittedAt = m["submittedAt"].asLong() ?: 0, orderNumber = m["orderNumber"].asStr(), fails = (m["fails"].asLong() ?: 0).toInt(),
                failEpisode = m["failEpisode"].asLong() ?: 0, lockedUntil = m["lockedUntil"].asLong() ?: 0, practiceOkAt = m["practiceOkAt"].asLong() ?: 0,
                year = m["year"].asStr() ?: "", set = m["set"].asStr() ?: "",
                // 1.7: a kept address that is not a product picture (an Amazon logo / placeholder from 1.5-1.6) is dropped and looked for again
                image = Pics.canon(m["image"].asStr()) ?: "",            // (1.8: kept in its plain form)
                // (2.0: Buy 1/2/3 is read again - 1.8 and 1.9 lost it at every start, and a linked desktop got Buy 1 back from the phone)
                qty = ((m["qty"].asLong() ?: 1).toInt()).coerceIn(1, 3), qtySince = m["qtySince"].asLong() ?: 0,
                overCap = m["overCap"].asBool(), dSt = m["dSt"].asStr() ?: "", dPr = m["dPr"].asDouble(), dAt = m["dAt"].asLong() ?: 0,
                msrp = m["msrp"].asDouble(), tcg = m["tcg"].asDouble(), tcgUrl = m["tcgUrl"].asStr()?.takeIf { Tcg.okUrl(it) } ?: "",
                others = m["others"].asList().mapNotNull { it.asMap() }.take(8),
                picTriedAt = if (Pics.canon(m["image"].asStr()) != null || m["image"].asStr().isNullOrBlank()) m["picTriedAt"].asLong() ?: 0 else 0,
                dImg = Pics.desk(m["dImg"].asStr()) ?: "",
                cImg = m["cImg"].asStr()?.takeIf { Pics.validAny(it) } ?: "",
                dropRef = m["dropRef"].asDouble()?.takeIf { it > 0 && it < 100_000 }, dropAt = m["dropAt"].asLong() ?: 0,
                dropSt = (m["dropSt"].asStr() ?: "").takeIf { it == "in" || it == "over" } ?: "",
                limits = (m["limits"].asMap() ?: emptyMap()).entries.take(20).mapNotNull { (k, v) ->
                    v.asMap()?.let { k.take(80) to mapOf<String, Any?>("until" to (it["until"].asLong() ?: 0L), "name" to (it["name"].asStr() ?: "").take(60)) } }.toMap(),
                muted = m["muted"] == true, nPr = m["nPr"].asDouble()?.takeIf { it > 0 && it < 100_000 }, nAt = m["nAt"].asLong() ?: 0,
            )
        }
    }
}

/** One purchase by this device. [verified]: at Amazon = found in your Amazon orders; at another store (1.1.11) = that store's own
 *  page confirmed the order and showed its number. [store]: the store's name as shown ("Amazon" for everything saved before 1.1.11). */
data class Purchase(val at: Long, val asin: String, val name: String, val price: Double?, val order: String?, val verified: Boolean, val note: String = "",
                    val store: String = "Amazon") {
    fun toMap(): Map<String, Any?> = linkedMapOf("at" to at, "asin" to asin, "name" to name, "price" to price, "order" to order, "verified" to verified, "note" to note,
        "store" to store)
    companion object {
        fun fromMap(m: Map<String, Any?>) = Purchase(m["at"].asLong() ?: 0, m["asin"].asStr() ?: "", m["name"].asStr() ?: "", m["price"].asDouble(),
            m["order"].asStr(), m["verified"].asBool(), m["note"].asStr() ?: "", (m["store"].asStr() ?: "").take(20).ifBlank { "Amazon" })
    }
}

data class Settings(
    val watching: Boolean = false,
    // 2.2 (owner: "The app should automatically install and load up with the option to be buying (i shouldnt have to turn off test mode
    // and turn on buying mode manually)"): a new install buys for real - still only products YOU set to Buy, at or under YOUR cap
    val buying: Boolean = true,           // master switch: nothing is bought while off
    val practice: Boolean = false,        // ON = every checkout stops right before "Place your order" (nothing is bought)
    val intervalSec: Int = 90,            // each product is looked at once every this many seconds
    val snoozeUntil: Long = 0,            // restock messages silenced until then
    val wifiOnly: Boolean = false,        // look only while on Wi-Fi (saves mobile data)
    val signinNeededAt: Long = 0,         // Amazon asked to sign in: no checkout until you opened the sign-in (or 1 hour passed)
    val reportTopic: String = "",         // this phone's private report channel (made once): the owner's devices send their problem reports through it
    val autoReport: Boolean = true,       // send a problem report by itself when something goes wrong (at most one every 30 minutes)
    val reportAt: Long = 0,
    val cooldownUntil: Long = 0,          // Amazon showed a robot check / slowed us down: no page until then
    val cooldownStreak: Int = 0,
    val needYouAt: Long = 0,              // last "Amazon needs you" message (at most one an hour)
    val ordersReadAt: Long = 0,
    val ordersKnown: Map<String, List<String>> = emptyMap(),   // ASIN -> order numbers already in your Amazon orders (before a checkout)
    // 1.5: the "watching" notice shows its icon in the status bar (off = tucked away, no icon). 2.12 (owner: "Notifications should only pop
    // up when the user needs to see something. We do not need a constant notification that the app is running and watching"): off by
    // default, and switched off once on every device that had it on (noticeV) - it can be switched back on in Settings
    val runIcon: Boolean = false,
    val autoUpdate: Boolean = true,       // 1.7: new versions install by themselves
    // 1.1.7 (owner, 2026-11-25, a hard rule: "Every source available should be immediately working to actively checkout, not waiting in
    // succession ... This includes the PC and mobile versions that are linked"): the default is "both" - this device checks out at the
    // same moment as the PC and the other devices; one order only (the shared lock right before Place your order). Until 1.1.6 the
    // default was "pc" (this device only watched). A device on which "pc" or "phone" was CHOSEN keeps its choice.
    val buyMode: String = "both",         // linked - who buys on Amazon here: "both" (all together) | "pc" (this device only watches) | "phone" (instead of the PC)
    val buyModeAt: Long = 0,              //   (2.3: each device its own choice - changed here or from another linked device; the newest change wins)
    val failover: Boolean = true,         // 2.3: "pc": this device takes over when the PC stops
    val deviceName: String = "",          // 2.3: the name the other linked devices show (empty = the phone's model)
    val crowd: Boolean = true,            // 2.6: share in-stock sightings with the Restalker crowd (and look when the crowd sees one)
    val masterCode: String = "",          // 2.7: the owner's master code typed here (Settings, About) - no purchase limit
    val alertTopic: String = "",          // 2.9: this phone's own ntfy alerts channel (made when you set it up; NtfyAlerts.channel picks the one used)
    val alertsOn: Boolean = false,        // 2.9: send alerts to that channel too (Settings, "Alerts on any device")
    // 2.12: which messages this device shows (NotifyPrefs): restocks, price drops, purchases (and practice runs), "Restalker needs you"
    val nRestock: Boolean = true,
    val nDrop: Boolean = false,
    val nBuy: Boolean = true,
    val nNeed: Boolean = true,
    val noticeHidden: Boolean = false,    // 2.12: the watching notice was swiped away - it stays away (kept across restarts)
    val modeV: Int = 0,                   // 2.15: 1 = the "race to checkout" default was applied once (Who buys: both)
    // 2.15 (owner: "anything that requires user input should be flagged with a small red triangle ... Once clicked, the icon should go
    // away. Icons should refresh for anything left outstanding ... each day unless the user manually disables the option")
    val attnDaily: Boolean = true,
    val attnSeen: Map<String, String> = emptyMap(),      // what was tapped -> on which day (yyyy-MM-dd)
    // 1.0.4 (owner, 2026-11-20: "allow the user to select times of the day to start and stop the watcher automatically ... look hard
    // overnight when it's not otherwise in use"): watch only between two times of day (minutes after midnight, this device's own clock);
    // off = all day. From later than To = over midnight (10:00 PM - 7:00 AM).
    val hoursOn: Boolean = false,
    val hoursFrom: Int = 22 * 60,
    val hoursTo: Int = 7 * 60,
    // 1.0.7 (the Google Play edition): you were asked whether problem reports may be sent by themselves, and answered. Until then
    // none is sent by itself there (Google Play's rule: say what is sent and ask first).
    val reportAsked: Boolean = false,
    // 1.1.0 (owner, 2026-11-22: "throttle the system based on battery life. Use 50% and 25% battery life as the steps to reduce battery
    // usage, even when the PC is not running. This should be a default setting but allowed to be changed by the user manually"):
    // on = this phone looks less often by itself when its battery is low (BatteryPace) - not while charging
    val batterySave: Boolean = true,
    // 1.1.3 (owner, 2026-11-24: "The 'getting started' area should be a collapsible menu so that the user can minimize it if they dont
    // intend to complete one of the steps"): folded = one line
    val setupFolded: Boolean = false,
    // 1.1.3 (owner: "When the app is updated, it does not launch automatically. This should be a default setting and changeable in the
    // app settings"): after an update that started while the app's screen was open, the screen is opened again
    val reopenAfterUpdate: Boolean = true,
    // 1.1.11 (owner, 2026-11-29: "the phones should have the ability to checkout and see all stores, not just amazon (though it is
    // primary)"): the other stores (Target, Walmart, Best Buy, GameStop - core/Stores.kt).
    //  storesWatch: this device looks at your watched products' pages at those stores too - when no PC of yours is watching them
    //    (a linked PC that watches reads them far more often and tells this device), on Wi-Fi unless storesOnData is on.
    //  storeBuy: the stores this device may BUY at - none until YOU switch one on (after signing in there in the app's browser).
    //  storeSigninAt: a store that asked to sign in at its checkout, or did not take the payment - no checkout there until you used
    //    the app's browser (or 6 hours).
    val storesWatch: Boolean = true,
    val storesOnData: Boolean = false,
    val storeBuy: List<String> = emptyList(),
    val storeSigninAt: Map<String, Long> = emptyMap(),
    // 1.1.11: a thank-you code typed here (Settings, About) - a star beside the app's name, nothing else (core/Extras.kt)
    val supporterCode: String = "",
    // 1.1.16 (owner, 2026-12-06: "be realistic with mobile data and set our program limits to that"): how much data this app may
    // use an hour - "low" 2 MB, "normal" 5 MB, "high" 20 MB (core/Pace.kt DataBudget), on every kind of connection
    val dataTier: String = "normal",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf("watching" to watching, "buying" to buying, "practice" to practice, "intervalSec" to intervalSec,
        "snoozeUntil" to snoozeUntil, "wifiOnly" to wifiOnly, "signinNeededAt" to signinNeededAt, "reportTopic" to reportTopic, "autoReport" to autoReport, "reportAt" to reportAt, "cooldownUntil" to cooldownUntil, "cooldownStreak" to cooldownStreak, "needYouAt" to needYouAt,
        "ordersReadAt" to ordersReadAt, "ordersKnown" to ordersKnown, "runIcon" to runIcon, "autoUpdate" to autoUpdate,
        "buyMode" to buyMode, "buyModeAt" to buyModeAt, "failover" to failover, "deviceName" to deviceName, "crowd" to crowd, "masterCode" to masterCode,
        "alertTopic" to alertTopic, "alertsOn" to alertsOn, "nRestock" to nRestock, "nDrop" to nDrop, "nBuy" to nBuy, "nNeed" to nNeed,
        "noticeHidden" to noticeHidden, "noticeV" to 1, "modeV" to modeV, "attnDaily" to attnDaily, "attnSeen" to attnSeen,
        "hoursOn" to hoursOn, "hoursFrom" to hoursFrom, "hoursTo" to hoursTo, "reportAsked" to reportAsked, "batterySave" to batterySave,
        "setupFolded" to setupFolded, "reopenAfterUpdate" to reopenAfterUpdate,
        "storesWatch" to storesWatch, "storesOnData" to storesOnData, "storeBuy" to storeBuy, "storeSigninAt" to storeSigninAt, "supporterCode" to supporterCode, "dataTier" to dataTier)
    companion object {
        const val MIN_INTERVAL = 60
        val BUY_MODES = listOf("pc", "phone", "both")
        fun fromMap(m: Map<String, Any?>?): Settings {
            if (m == null) return Settings()
            return Settings(m["watching"].asBool(), if (m.containsKey("buying")) m["buying"].asBool() else true, m["practice"] == true,
                ((m["intervalSec"].asLong() ?: 90).toInt()).coerceAtLeast(MIN_INTERVAL), m["snoozeUntil"].asLong() ?: 0, m["wifiOnly"].asBool(), m["signinNeededAt"].asLong() ?: 0, m["reportTopic"].asStr() ?: "", m["autoReport"] != false, m["reportAt"].asLong() ?: 0, m["cooldownUntil"].asLong() ?: 0,
                (m["cooldownStreak"].asLong() ?: 0).toInt(), m["needYouAt"].asLong() ?: 0, m["ordersReadAt"].asLong() ?: 0,
                (m["ordersKnown"].asMap() ?: emptyMap()).mapValues { (_, v) -> v.asList().mapNotNull { it.asStr() } }, (m["noticeV"].asLong() ?: 0) >= 1 && m["runIcon"] == true, m["autoUpdate"] != false,
                // (1.1.7: "pc" that was never chosen - no time of a choice - was only the old default: it becomes "both")
                (m["buyMode"].asStr() ?: "both").takeIf { it in BUY_MODES }?.let { bm -> if (bm == "pc" && (m["buyModeAt"].asLong() ?: 0) == 0L) "both" else bm } ?: "both",
                m["buyModeAt"].asLong() ?: 0, m["failover"] != false,
                (m["deviceName"].asStr() ?: "").take(40), m["crowd"] != false, (m["masterCode"].asStr() ?: "").take(40),
                (m["alertTopic"].asStr() ?: "").takeIf { NtfyAlerts.ok(it) } ?: "", m["alertsOn"] == true,
                nRestock = m["nRestock"] != false, nDrop = m["nDrop"] == true, nBuy = m["nBuy"] != false, nNeed = m["nNeed"] != false,
                noticeHidden = m["noticeHidden"] == true, modeV = (m["modeV"].asLong() ?: 0).toInt(), attnDaily = m["attnDaily"] != false,
                attnSeen = (m["attnSeen"].asMap() ?: emptyMap()).entries.take(50).mapNotNull { (k, v) -> v.asStr()?.let { k.take(60) to it.take(10) } }.toMap(),
                hoursOn = m["hoursOn"] == true, hoursFrom = ((m["hoursFrom"].asLong() ?: (22 * 60L)).toInt()).coerceIn(0, 1439),
                hoursTo = ((m["hoursTo"].asLong() ?: (7 * 60L)).toInt()).coerceIn(0, 1439), reportAsked = m["reportAsked"] == true,
                batterySave = m["batterySave"] != false, setupFolded = m["setupFolded"] == true, reopenAfterUpdate = m["reopenAfterUpdate"] != false,
                storesWatch = m["storesWatch"] != false, storesOnData = m["storesOnData"] == true,
                storeBuy = m["storeBuy"].asList().mapNotNull { it.asStr() }.filter { Stores.byKey(it) != null }.distinct(),
                storeSigninAt = (m["storeSigninAt"].asMap() ?: emptyMap()).mapNotNull { (k, v) -> v.asLong()?.takeIf { Stores.byKey(k) != null }?.let { k to it } }.toMap(),
                supporterCode = (m["supporterCode"].asStr() ?: "").take(40),
                dataTier = (m["dataTier"].asStr() ?: "normal").takeIf { it in DataBudget.TIERS } ?: "normal")
        }
    }
}

/** 1.1.0 (owner, 2026-11-22: "throttle the system based on battery life. Use 50% and 25% battery life as the steps to reduce battery
 *  usage, even when the PC is not running"): the slowest this phone's OWN looks may be while its battery is low. What another device
 *  sees (the PC's in-stock signal, the crowd) is still looked at at once, and a checkout always runs - only the routine looks slow down. */
object BatteryPace {
    const val HALF_MS = 5 * 60_000L        // battery at 50% or less
    const val QUARTER_MS = 15 * 60_000L    // battery at 25% or less

    /** -> the least time between two looks at one product (0 = no limit): off, charging, or the level unknown -> no limit. */
    fun minMs(level: Int?, charging: Boolean, on: Boolean): Long = when {
        !on || charging || level == null || level < 0 -> 0L
        level <= 25 -> QUARTER_MS
        level <= 50 -> HALF_MS
        else -> 0L
    }

    /** The words for the Watch page / Settings while it slows the looks, else null. */
    fun words(level: Int?, charging: Boolean, on: Boolean): String? {
        val ms = minMs(level, charging, on)
        return if (ms == 0L) null else "Battery $level% - this phone looks every ${ms / 60_000} min to save battery"
    }
}

/** Reads an Amazon link or a bare ASIN (the 10-letter product code). Short links (amzn.to) are refused: they hide the product. */
object Asin {
    private val PATH = Regex("""/(?:dp|gp/product|gp/aw/d|exec/obidos/asin|o/ASIN|product)/([A-Z0-9]{10})(?:[/?#]|$)""", RegexOption.IGNORE_CASE)
    private val BARE = Regex("""^[A-Z0-9]{10}$""", RegexOption.IGNORE_CASE)
    /** Amazon's short share links (a.co/d/..., amzn.to/..., amzn.com/...): they hide the product - [follow] opens them. */
    val SHORT = Regex("""^(?:https?://)?(?:www\.)?(a\.co|amzn\.to|amzn\.com|amzn\.eu)/\S+""", RegexOption.IGNORE_CASE)

    /** The first web address in a shared text ("Check out this item on Amazon https://a.co/d/xyz"). */
    fun firstLink(text: String): String? = Regex("""https?://[^\s<>"']+""").find(text)?.value?.trimEnd('.', ',', ')')

    /** Reads a link or code, following Amazon's short links. [follow] = the address a link sends to (null = could not open it).
     *  At most 5 hops, and only through Amazon's own addresses. */
    fun resolve(input: String, follow: (String) -> String?): String? {
        parse(input)?.let { return it }
        var url = (firstLink(input) ?: input.trim()).let { if (it.startsWith("http", true)) it else "https://$it" }
        repeat(5) {
            parse(url)?.let { return it }
            val h = Regex("^https?://([^/?#]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase() ?: return null
            val amazonish = h == "a.co" || h == "amzn.to" || h == "amzn.com" || h == "www.amzn.com" || h == "amzn.eu" || h == "amazon.com" || h.endsWith(".amazon.com")
            if (!amazonish) return null
            url = follow(url) ?: return null
        }
        return parse(url)
    }

    fun parse(input: String): String? {
        val s = input.trim()
        if (BARE.matches(s)) return s.uppercase().takeIf { it.any(Char::isDigit) || it.startsWith("B0") }
        val host = Regex("""^(?:https?://)?([^/?#]+)""", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)?.lowercase() ?: return null
        if (!(host == "amazon.com" || host.endsWith(".amazon.com"))) return null
        return PATH.find(s)?.groupValues?.get(1)?.uppercase()
    }
}

/** The product's words, taken from its Amazon title - the same rule as the desktop's content.js titleTokens(). */
/** 1.4: the home screen's groups - (year, set). The linked desktop's when it gave them; otherwise the set from the product's title
 *  ("Magic: The Gathering Nauctis: The Sunken Realm Collector Booster Display" -> "Nauctis: The Sunken Realm") under "Your products". */
object Groups {
    const val MINE = "Your products"
    private val CUT = Regex("(?i)\\b(collector|play|draft|set|jumpstart|prerelease|commander|starter|gift|bundle|booster|display|box|pack|case|deck|kit|edition|secret lair|sld)\\b")
    fun setOf(name: String): String {
        var s = name.replace(Regex("(?i)magic\\s*:?\\s*the\\s+gathering|\\bmtg\\b|trading card game|\\btcg\\b"), " ")
        s = s.split('|', '(', '[', ',').firstOrNull { it.trim().trim('-', ':', '–').isNotBlank() } ?: ""
        CUT.find(s)?.let { s = s.substring(0, it.range.first) }
        s = s.replace(Regex("\\s+"), " ").trim().trim('-', ':', '–', ' ').trim()
        return s.ifBlank { "Other" }
    }
    fun of(p: Product): Pair<String, String> = (p.year.ifBlank { MINE }) to (p.set.ifBlank { setOf(p.label) })
    /** Years newest first; "Other products" and "Your products" last. */
    fun yearRank(y: String): Int = y.toIntOrNull()?.let { -it } ?: if (y == MINE) 100_000 else 50_000
}

object Tokens {
    private val STOP = setOf("the", "and", "for", "with", "from", "this", "that", "pack", "packs", "box", "magic", "gathering")
    fun fromTitle(title: String): List<String> =
        title.replace(Regex("\\s+"), " ").trim().lowercase().replace(Regex("[^a-z0-9' -]"), " ").split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in STOP }.take(12)
}

/** 2.4 (owner: "include a hyperlink for the TCG price to the actual page so the user can view that"): the TCGplayer page of a product -
 *  the one the linked PC reads its price from, else TCGplayer's own search for the product's name. */
object Tcg {
    fun okUrl(u: String): Boolean = u.length <= 300 && Regex("^https://(www\\.)?tcgplayer\\.com/[^\\s\"<>]*$").matches(u)
    fun link(p: Product): String = p.tcgUrl.takeIf { okUrl(it) }
        ?: ("https://www.tcgplayer.com/search/magic/product?q=" + java.net.URLEncoder.encode(query(p.label), "UTF-8"))
    /** The product's name without "Magic: The Gathering" and the shop's extras after a "|". */
    fun query(name: String): String = name.replace(Regex("(?i)magic\\s*:?\\s*the\\s+gathering|\\bmtg\\b"), " ").split('|').firstOrNull { it.isNotBlank() }
        ?.replace(Regex("\\s+"), " ")?.trim()?.trim('-', ':', ' ')?.take(100) ?: name.take(100)
}

/** 2.5 (owner: 'another line of text below the MSRP which shows "Best Price: [$$$] @ [store]" with a hyperlink to the store'): the
 *  cheapest place that has the product in stock right now - this device's or the PC's look at Amazon, or one of the other stores the
 *  linked PC watches. (price, store, that store's page) or null when nowhere has it. Pure: CoreTests. */
object BestPrice {
    data class Offer(val price: Double, val store: String, val url: String)
    /** 2.10 (owner: "The low price still doesn't match the store price listed. Confirm where you are getting the low price information and
     *  make sure these are consistent"): only a price SEEN in stock within the last [FRESH_MS] counts. 2.5-2.9 also took a store's last
     *  price after that store was no longer looked at - e.g. Walmart's $369.99 for the Star Trek box the PC had bought there (the PC stops
     *  watching a store after it bought there, so its last "in stock at $369.99" stayed). */
    const val FRESH_MS = 2 * 3_600_000L
    fun of(p: Product, now: Long = System.currentTimeMillis()): Offer? {
        val out = ArrayList<Offer>()
        val (st, pr, at) = p.stock()
        if ((st == "in" || st == "over") && pr != null && pr > 0 && now - at <= FRESH_MS) out += Offer(pr, "Amazon", p.url)
        for (o in p.others) {
            val s = o["st"].asStr() ?: continue
            val v = o["pr"].asDouble() ?: continue
            val u = o["u"].asStr()?.takeIf { it.startsWith("https://") } ?: continue
            val a0 = o["at"].asDouble() ?: 0.0
            val aMs = if (a0 < 1e11) (a0 * 1000).toLong() else a0.toLong()        // (the PC sends seconds)
            if ((s == "in" || s == "over") && v > 0 && now - aMs <= FRESH_MS) out += Offer(v, (o["s"].asStr() ?: "").ifBlank { "store" }, u)
        }
        return out.minByOrNull { it.price }
    }
}

/** 2.15: the page's cap for a product watched without a cap (any price counts as in stock; never used to buy). */
const val NO_CAP = 1_000_000.0
/** 1.1.16: "no price is at or under this" - a product without a cap and without an MSRP is read, never told as a restock. */
const val NEVER_CAP = 0.01
