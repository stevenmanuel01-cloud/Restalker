package com.restalker.mobile

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.restalker.mobile.core.Engine
import com.restalker.mobile.core.MiniJson
import com.restalker.mobile.core.TrackerMatch

/** 1.1.8: hears the notifications of the tracker apps the user chose (Android asks the user once: Settings, Notification access).
 *  Everything it does is in Trackers.heard. */
class TrackerListener : NotificationListenerService() {
    // 1.1.15 (owner, 2026-12-05: "I don't understand why we are all of a sudden having tracker notification issues"): Android decides
    // when this listening is connected, and can drop it (after an update, when memory is short) without telling anyone. Every
    // connect and every drop is written down now, a drop is asked to be mended at once, and the watching service checks every
    // minute that the connection is there (Trackers.check).
    override fun onListenerConnected() { try { Trackers.linkState(applicationContext, true) } catch (e: Throwable) { } }
    override fun onListenerDisconnected() {
        try { Trackers.linkState(applicationContext, false) } catch (e: Throwable) { }
        try { requestRebind(ComponentName(applicationContext, TrackerListener::class.java)) } catch (e: Throwable) { }
    }
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try {
            val s = sbn ?: return
            if (s.packageName == packageName) return
            // 1.1.19 (owner, 2026-12-14: reading every app's notifications "is concerning from a privacy perspective"): ONLY a tracker
            // app's notification is opened - an app of the built-in list (TrackerApps) or one you added yourself. Every other
            // app's notification is dropped here, unread: not its title, not its words. Only that it came is counted.
            if (!Trackers.reads(s.packageName)) { Trackers.other(s.packageName); if (!Trackers.reads(s.packageName)) return }
            val ex = s.notification?.extras ?: return
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
            val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n") ?: ""
            val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(s.packageName, 0)).toString() } catch (e: Exception) { s.packageName }
            Trackers.heard(applicationContext, s.packageName, label, "$title\n$text\n$lines")
        } catch (e: Exception) { }
    }
}

/** The tracker apps on this phone, and what happens when one of them alerts.
 *  1.1.9 (owner, 2026-11-28: "the app should start with all of the trackers activated by default. A settings option should be
 *  available to turn each one off" - "pooling as many resources as possible is the entire point of this program"): once you allow
 *  Restalker to hear notifications (Android's own switch, asked for in Getting started), the tracker apps' restock alerts are
 *  heard - no choosing first. 1.1.19: TRACKER APPS ONLY - the built-in list (core TrackerApps: every one on by default, each
 *  with a switch) and any app you add yourself (Settings: "Add an app" lists the apps that showed a notification - by name
 *  only, nothing of theirs was read). Nothing of an alert's words is kept or sent anywhere: they are looked at once, in
 *  memory, for a watched product, and dropped. */
object Trackers {
    private const val FILE = "tracker_apps.json"          // the apps you named as trackers (package -> name)
    private const val OFF_FILE = "tracker_off.json"       // 1.1.9: the apps you switched off
    private const val SKIP_FILE = "trackers_skip.txt"     // 1.1.9: "Not now" in Getting started
    private val lock = Any()
    private var chosen: LinkedHashMap<String, String>? = null
    private var off: LinkedHashMap<String, String>? = null
    private val seenApps = LinkedHashMap<String, String>()             // tracker apps that have alerted since the start
    private val otherApps = LinkedHashMap<String, String>()            // 1.1.19: other apps that showed a notification (their names only - to add one as a tracker)
    @Volatile var otherN = 0L; private set
    /** Is that app's notification opened at all? Only a built-in tracker app you did not switch off, or an app you added. */
    fun reads(pkg: String): Boolean { if (com.restalker.mobile.core.Central.off("trackers")) return false; val o = offApps(); if (pkg in o) return false; return pkg in chosenApps() || com.restalker.mobile.core.TrackerApps.known(pkg) || synchronized(lock) { pkg in autoApps } }
    private val autoApps = LinkedHashMap<String, String>()             // apps whose own name says "restock tracker" (TrackerApps.byName)
    /** Another app showed a notification: nothing of it is read - its name is kept (in memory) so you can add it as a tracker. */
    fun other(pkg: String) {
        otherN++
        synchronized(lock) {
            if (pkg in otherApps || pkg in autoApps) return
            val label = try { RkApp.app.packageManager.let { pm -> pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } } catch (e: Throwable) { pkg }
            if (com.restalker.mobile.core.TrackerApps.byName(label)) autoApps[pkg] = label.take(60) else if (otherApps.size < 60) otherApps[pkg] = label.take(60)
        }
    }
    /** The apps you could add as a tracker: (package, name), by name. */
    fun addable(): List<Pair<String, String>> = synchronized(lock) { val c = load(); otherApps.filter { it.key !in c && !com.restalker.mobile.core.TrackerApps.known(it.key) }.map { it.key to it.value }.sortedBy { it.second.lowercase() } }
    /** The built-in tracker apps that are installed on this phone: (package, name). */
    fun installed(ctx: Context): List<Pair<String, String>> = com.restalker.mobile.core.TrackerApps.ALL.mapNotNull { (pkg, name) ->
        try { ctx.packageManager.getApplicationInfo(pkg, 0); pkg to name } catch (e: Exception) { null } }
    private val lastLook = HashMap<String, Long>()
    @Volatile var heardN = 0; private set
    @Volatile var allN = 0; private set          // 1.1.19: every notification of a tracker app
    @Volatile var plainN = 0; private set        // ... of them: did not read like a restock alert
    @Volatile var matchedN = 0; private set
    @Volatile var last = ""; private set
    const val LOOK_GAP_MS = 20_000L

    fun allowed(ctx: Context): Boolean = try { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) } catch (e: Exception) { false }
    fun askRebind(ctx: Context) { try { NotificationListenerService.requestRebind(ComponentName(ctx, TrackerListener::class.java)) } catch (e: Exception) { } }

    // ---- 1.1.15: is the listening really CONNECTED (allowed is only Android's switch), and its own short record
    @Volatile var connected = false; private set
    @Volatile var connectedAt = 0L; private set
    @Volatile private var droppedAt = 0L
    @Volatile private var connects = 0
    @Volatile private var drops = 0
    @Volatile private var asks = 0
    @Volatile private var kicks = 0
    @Volatile private var lastAsk = 0L
    @Volatile private var toldDeaf = 0L
    @Volatile var unmatchedN = 0; private set
    private const val JOURNAL = "tracker_log.txt"
    private const val JOURNAL_MAX = 60
    private val journal = java.util.ArrayDeque<String>()
    private var journalRead = false
    private fun stamp(t: Long) = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(t))
    /** One line of the listening's own record (connects, drops, alerts - never an alert's words). Kept on the phone, newest 60. */
    private fun note(line: String, now: Long = System.currentTimeMillis()) = synchronized(journal) {
        try {
            if (!journalRead) { journalRead = true; RkApp.store().readFile(JOURNAL)?.lines()?.filter { it.isNotBlank() }?.takeLast(JOURNAL_MAX)?.forEach { journal.addLast(it) } }
            journal.addLast(stamp(now) + "  " + line.take(160)); while (journal.size > JOURNAL_MAX) journal.removeFirst()
            RkApp.store().writeFile(JOURNAL, journal.joinToString("\n"))
        } catch (e: Exception) { }
    }
    fun journalText(): String = synchronized(journal) {
        try { if (!journalRead) { journalRead = true; RkApp.store().readFile(JOURNAL)?.lines()?.filter { it.isNotBlank() }?.takeLast(JOURNAL_MAX)?.forEach { journal.addLast(it) } } } catch (e: Exception) { }
        if (journal.isEmpty()) "  (nothing yet)" else journal.toList().takeLast(30).joinToString("\n") { "  $it" }
    }
    fun linkState(ctx: Context, on: Boolean) {
        val now = System.currentTimeMillis()
        if (on) { connected = true; connectedAt = now; connects++; note("CONNECTED - Android started the listening" + (if (droppedAt > 0) " (it had been off for ${(now - droppedAt) / 1000} s)" else ""), now)
            if (toldDeaf > 0) { toldDeaf = 0L; try { RkApp.store().log("Tracker alerts are heard again on this phone (the listening is connected).") } catch (e: Exception) { } } }
        else { connected = false; droppedAt = now; drops++; note("DROPPED - Android ended the listening; asked to start it again", now) }
        try { RkApp.changed() } catch (e: Exception) { }
    }
    /** Every minute while watching, and when the app opens: allowed but not connected -> Android is asked to start it again; still
     *  not connected two minutes later -> the listening part is switched off and on (the known way to make Android start it); not
     *  connected for [DEAF_TELL_MS] -> you are told once, and told again when it is back. */
    fun check(ctx: Context, now: Long = System.currentTimeMillis()) {
        if (!allowed(ctx)) return
        if (connected) return
        if (droppedAt == 0L) droppedAt = now
        if (now - lastAsk >= 60_000L) {
            lastAsk = now; asks++
            askRebind(ctx)
            if (asks % 2 == 0) try {
                val pm = ctx.packageManager; val cn = ComponentName(ctx, TrackerListener::class.java)
                pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
                pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
                kicks++
                note("not connected for ${(now - droppedAt) / 1000} s - the listening part was switched off and on so that Android starts it", now)
            } catch (e: Exception) { }
            else note("not connected for ${(now - droppedAt) / 1000} s - Android was asked to start it again", now)
        }
        if (toldDeaf == 0L && now - droppedAt >= DEAF_TELL_MS) {
            toldDeaf = now
            try { RkApp.store().log("! Tracker alerts are NOT being heard on this phone right now: Android has not connected the listening for ${(now - droppedAt) / 60_000} min (it is allowed). Restalker keeps asking for it; if it stays, switch \"Restalker\" off and on in Android's Notification access (Settings, Trackers on this phone).") } catch (e: Exception) { }
            try { Notifier(ctx).needYou("Tracker alerts are not being heard", "Android has not connected Restalker's listening for ${(now - droppedAt) / 60_000} min. Restalker keeps asking for it. If this stays: Settings, Trackers on this phone - switch Restalker off and on in Android's list.", null) } catch (e: Exception) { }
        }
    }
    const val DEAF_TELL_MS = 5 * 60_000L
    /** Getting started: the step is done (allowed) or was put off by you. */
    fun skipped(): Boolean = try { RkApp.store().readFile(SKIP_FILE) != null } catch (e: Exception) { false }
    fun skip() { try { RkApp.store().writeFile(SKIP_FILE, System.currentTimeMillis().toString()) } catch (e: Exception) { }; try { RkApp.changed() } catch (e: Exception) { } }

    private fun readMap(f: String) = LinkedHashMap<String, String>().also { m ->
        try { MiniJson.obj(RkApp.store().readFile(f))?.forEach { (k, v) -> if (v is String) m[k] = v } } catch (e: Exception) { } }
    private fun load(): LinkedHashMap<String, String> = synchronized(lock) { chosen ?: readMap(FILE).also { chosen = it } }
    private fun loadOff(): LinkedHashMap<String, String> = synchronized(lock) { off ?: readMap(OFF_FILE).also { off = it } }
    /** Tests: forget what was read from the files (after the store was reset). */
    fun reset() = synchronized(lock) { chosen = null; off = null; seenApps.clear(); lastLook.clear(); otherApps.clear(); autoApps.clear(); perApp.clear() }
    fun chosenApps(): Map<String, String> = synchronized(lock) { LinkedHashMap(load()) }
    fun offApps(): Map<String, String> = synchronized(lock) { LinkedHashMap(loadOff()) }
    /** The apps to show: the ones you named or switched off, then every app that has shown a notification since Restalker started.
     *  The third value: is it heard (everything is, unless you switched it off). */
    fun apps(ctx: Context? = null): List<Triple<String, String, Boolean>> = synchronized(lock) {
        val c = load(); val o = loadOff()
        val built = if (ctx != null) installed(ctx).toMap() else emptyMap()
        (LinkedHashMap<String, String>().also { it.putAll(built); it.putAll(autoApps); it.putAll(seenApps); it.putAll(c); it.putAll(o.filterKeys { k -> k in built || k in c || k in seenApps || !com.restalker.mobile.core.TrackerApps.known(k) }) })
            .map { Triple(it.key, it.value, it.key !in o) }.sortedBy { it.second.lowercase() }
    }
    /** How many alerts each tracker app sent since the start, and how many were about a watched product: package -> (heard, matched). */
    private val perApp = HashMap<String, IntArray>()
    fun counts(pkg: String): Pair<Int, Int> = synchronized(lock) { perApp[pkg]?.let { it[0] to it[1] } ?: (0 to 0) }
    /** The switch of one app: on = heard, and named as a tracker of yours; off = never read. */
    fun choose(pkg: String, label: String, on: Boolean) {
        synchronized(lock) {
            val c = load(); val o = loadOff()
            if (on) { c[pkg] = label.take(60); o.remove(pkg) } else { c.remove(pkg); o[pkg] = label.take(60) }
            try { RkApp.store().writeFile(FILE, MiniJson.write(c)); RkApp.store().writeFile(OFF_FILE, MiniJson.write(o)) } catch (e: Exception) { }
        }
        try { RkApp.store().log("Trackers: ${label.take(60)} ${if (on) "is heard for restock alerts" else "is no longer read"}.") } catch (e: Exception) { }
        try { RkApp.changed() } catch (e: Exception) { }
    }

    /** One notification of another app. -> the watched products it was about (for the tests). */
    fun heard(ctx: Context, pkg: String, label: String, text: String, now: Long = System.currentTimeMillis()): List<String> {
        if (!reads(pkg)) return emptyList()                            // (not a tracker app, or switched off by you: its words are not looked at)
        // (1.1.19: every notification of a tracker app is COUNTED - "I get way more trackalacker alerts than restalker looks at" could
        //  not be answered from the numbers before: what did not read like a restock alert was dropped without a trace)
        allN++; synchronized(lock) { perApp.getOrPut(pkg) { IntArray(2) }[0]++ }
        if (!TrackerMatch.looksLikeAlert(text) && pkg !in chosenApps()) { plainN++; return emptyList() }
        // 1.1.12 (owner, 2026-12-03: the trackers part of Settings "has a ton of information that can be toggled, but a majority of it
        // does not make sense to the user"): only an app that has sent something that READS like a restock alert is listed with a
        // switch - until 1.1.11 every app that showed any notification was (mail, messages, the phone itself ...)
        val isNew = synchronized(lock) { val n = pkg !in seenApps; if (seenApps.size < 80) seenApps[pkg] = label.take(60); n }
        if (isNew) try { RkApp.changed() } catch (e: Exception) { }
        heardN++
        if (!connected) linkState(ctx, true)                         // (an alert arrived: the listening IS connected)
        val store = RkApp.store()
        val hits = TrackerMatch.match(text, store.products().filter { it.watch || it.buy })
        // (1.1.15: every alert is written down - which app, and whether it was about a watched product. Never its words.)
        if (hits.isEmpty()) { unmatchedN++; note("alert from ${TrackerMatch.cleanName(label).take(30)}: about no product you watch", now); return emptyList() }
        val name = TrackerMatch.cleanName(label)
        val price = com.restalker.mobile.core.ListLook.priceIn(text)
        val out = ArrayList<String>()
        for (h in hits) {
            val p = h.product
            val due = synchronized(lock) { val l = lastLook[p.asin] ?: 0L; if (now - l >= LOOK_GAP_MS) { lastLook[p.asin] = now; true } else false }
            if (!due) continue
            matchedN++; out += p.asin; synchronized(lock) { perApp.getOrPut(pkg) { IntArray(2) }[1]++ }
            last = "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(now))} $name: ${p.label}"
            store.log("Tracker alert ($name): ${p.label} (told by ${h.how}) - looking now.")
            note("alert from ${name.take(30)}: ${p.label.take(60)}" + (price?.let { " at $" + String.format(java.util.Locale.US, "%.2f", it) } ?: "") + " - handed to the watcher", now)
            // 1.1.9: its own command - the phone looks whatever "Who buys" says (until 1.1.8 it went the PC's way and was dropped
            // unless the product was set to Buy on this phone)
            try { WatchService.instance?.engine?.send(Engine.Cmd.Tracker(p.asin, name.ifBlank { "A tracker" }, price, at = now)) ?: store.log("Watching is off - switch it on so a tracker's alert is looked at.", quiet = true) } catch (e: Exception) { }
            // 1.1.19 (owner, 2026-12-14: "I also want that information to be sent back to the pool ... More is better"): also an
            // alert that names no store at all (this phone looks at Amazon for it, so the others may too) - until 1.1.18 only one
            // that said "Amazon". An alert that names only ANOTHER store never gets here (TrackerMatch).
            run {
                // pooled (1.1.9): your own linked devices hear it at once on the sealed line between them; and - only when you share
                // with the crowd - the relay hands it on to every Restalker watching the product (the product, the tracker's name
                // and the price; nothing else of the alert)
                try { WatchService.ownGo(p.asin, price) } catch (e: Exception) { }
                if (name.length >= 2) try { if (store.settings().crowd) Relay.tracker(p.asin, name, price) } catch (e: Exception) { }
            }
        }
        return out
    }

    fun status(ctx: Context): String = "Trackers on this phone (1.1.9): hearing other apps' alerts " + (if (allowed(ctx)) "allowed" else "NOT allowed (Getting started, or Settings, Trackers on this phone)") +
        (if (!allowed(ctx)) "" else if (connected) " and CONNECTED since ${stamp(connectedAt)}" else " but NOT CONNECTED right now" + (if (droppedAt > 0) " (since ${stamp(droppedAt)})" else "")) +
        " (1.1.15: connected $connects time(s), dropped $drops, asked again $asks, switched off and on $kicks)" +
        "; 1.1.19: ONLY tracker apps are read (built-in and on this phone: " + installed(ctx).joinToString(", ") { it.second }.ifBlank { "none" } + ")" +
        (offApps().values.joinToString(", ").ifBlank { null }?.let { "; switched off: $it" } ?: "") +
        (chosenApps().values.joinToString(", ").ifBlank { null }?.let { "; added by you: $it" } ?: "") +
        "; notifications of tracker apps $allN (not a restock alert $plainN), restock alerts $heardN, about a watched product $matchedN, about none $unmatchedN" +
        "; notifications of other apps (never read) $otherN" + (if (last.isNotEmpty()) "; last: $last" else "") +
        "\n The listening's own record (newest last; never an alert's words):\n" + journalText()
}
