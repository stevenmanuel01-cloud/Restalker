package com.restalker.mobile

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.webkit.WebViewCompat
import com.restalker.mobile.core.APP_VERSION
import com.restalker.mobile.core.ENGINE_FROM
import com.restalker.mobile.core.Engine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The diagnostics you can send (Send diagnostics): the app's state and log. No password, card or address is ever in it - the app
 *  never has them. Order numbers and product codes are included (they are needed to find a problem). */
object Diag {
    /** 1.1.16: nothing of a store page's own words leaves the phone (Store.noPlace) - also not from lines kept before 1.1.16. */
    fun text(ctx: Context): String = com.restalker.mobile.core.Store.noPlace(text0(ctx))
    private fun text0(ctx: Context): String {
        val s = RkApp.store()
        val st = s.settings()
        val sb = StringBuilder()
        val t = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        sb.append("Restalker Mobile v$APP_VERSION${if (Updater.beta(ctx)) " beta" else ""} (Amazon checkout from desktop $ENGINE_FROM) diagnostics, ${t.format(Date())}\n")
        sb.append("Phone: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n")
        val wv = try { WebViewCompat.getCurrentWebViewPackage(ctx)?.versionName } catch (e: Exception) { null }
        sb.append("Browser part (WebView): ${wv ?: "?"}\n")
        sb.append("Notifications allowed: ${NotificationManagerCompat.from(ctx).areNotificationsEnabled()}\n")
        sb.append("Battery: watching all day allowed: ${(ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)}\n")
        WatchService.battery(ctx).let { (pct, chg) -> val st = RkApp.store().settings()
            sb.append("Battery now: ${pct ?: "?"}%${if (chg) " (charging)" else ""}; save battery when low: ${if (st.batterySave) "on" else "off"}; " +
                "look pace now: ${(WatchService.instance?.engine?.paceMs ?: 0L) / 1000} s (1.1.0: at 50% or less every 5 min, at 25% or less every 15 min, not while charging)\n") }
        sb.append("Network: ${WatchService.netKind(ctx) ?: "none"}\n")
        // 1.1.10: this device, in numbers (reports of many different phones are compared by these). Global facts of the phone only -
        // never anything about another app
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val rt = Runtime.getRuntime()
            val bucket = if (Build.VERSION.SDK_INT >= 28) try { (ctx.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager).appStandbyBucket.toString() } catch (e: Exception) { "?" } else "-"
            sb.append("This device: ${Build.SUPPORTED_ABIS.firstOrNull() ?: "?"}, ${rt.availableProcessors()} processor cores; memory ${mi.totalMem / 1_048_576} MB, free now ${mi.availMem / 1_048_576} MB" +
                (if (mi.lowMemory) " (LOW)" else "") + "; the app itself uses ${(rt.totalMemory() - rt.freeMemory()) / 1_048_576} MB; now: ${WatchService.deviceState(ctx)}; " +
                "Android's standing of this app (10 = in use ... 40 = rarely used, 45 = restricted): $bucket; a small-memory phone: ${am.isLowRamDevice}\n")
        } catch (e: Exception) { sb.append("This device: ?\n") }
        val svc = WatchService.instance
        sb.append("Watching service: ${if (svc != null) "running (${svc.engine.busyWith}; ${svc.notifier.lastStatus})" else "not running"}\n")
        svc?.dataText()?.takeIf { it.isNotEmpty() }?.let { sb.append("$it\n") }
        svc?.let { s -> try { sb.append(s.engine.meter.text(s.rxSinceStart())).append("\n") } catch (e: Exception) { } }
        svc?.let { s -> try { sb.append("When Buy Now is pressed (1.1.7, the ladder): ").append(s.engine.pressLadderText()).append("\n") } catch (e: Exception) { } }
        svc?.let { s -> try { sb.append(s.engine.lightText()).append("\n") } catch (e: Exception) { } }
        try { sb.append(com.restalker.mobile.web.WatchProfile.text()).append("\n") } catch (e: Exception) { }       // 1.1.9: the light look, look times, turns, close watches, checkout times
        sb.append(try { Trackers.status(ctx) } catch (e: Exception) { "Trackers on this phone: ?" }).append("\n")
        // 1.1.19 (the owner's three Kamigawa alerts could not be found in any report): the alerts of this app that are on the phone right now - their one line each
        sb.append("Alerts showing now (1.1.19): " + (try { (ctx.getSystemService(android.app.NotificationManager::class.java)).activeNotifications.filter { it.id != Notifier.ONGOING_ID }
            .mapNotNull { n -> n.notification?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()?.take(60) }.let { l -> if (l.isEmpty()) "none" else "${l.size}: " + l.joinToString(" | ") } } catch (e: Exception) { "?" }) + "\n")
        sb.append("Notice from Restalker (1.1.8): last shown number ${s.readFile("notice_seen.txt")?.trim() ?: "none"}\n")
        sb.append("Who buys on Amazon while linked (1.1.7: the default is all devices together - one order, the first at Place your order): ${st.buyMode}" +
            (if (st.buyModeAt > 0) " (chosen)" else " (the default)") + "\n")
        sb.append("Settings: watching=${st.watching} buying=${st.buying} practice=${st.practice} every=${st.intervalSec}s wifiOnly=${st.wifiOnly}" +
            " snoozed=${st.snoozeUntil > System.currentTimeMillis()} resting=${st.cooldownUntil > System.currentTimeMillis()} (streak ${st.cooldownStreak})" +
            " ordersRead=${if (st.ordersReadAt > 0) t.format(Date(st.ordersReadAt)) else "never"}\n")
        sb.append("Desktop link: ${DeskLink.get().state().second}; desktop buys now: ${DeskLink.get().desktopBuys()}; PC watching now (1.0.9: a Both-buy phone then looks every 10 min): ${DeskLink.get().pcWatchesNow()}; last round: ${DeskLink.lastResult.ifBlank { "-" }}\n")
        sb.append(try { DeskLink.get().linesText() } catch (e: Exception) { "The PC's connection: ?" }).append("\n")
        sb.append(try { CrowdNet.status() } catch (e: Exception) { "Restalker crowd: ?" }).append("\n")
        sb.append("\nProducts (${s.products().size}):\n")
        for (p in s.products()) sb.append("- ${p.asin} cap \$${Engine.money(p.cap)} ${p.kind} watch=${p.watch} buy=${p.buy} qty=${p.qty} pic=${p.image.isNotBlank()} desk=${p.dSt} bought=${p.purchased} attempted=${p.attempted}" +
            " fails=${p.fails} | ${p.status}" + (if (p.lastCheck > 0) " (${t.format(Date(p.lastCheck))})" else "") + " | ${p.label.take(80)}\n")
        // 1.7: the pictures (which one is shown, whether it loads; what the page had when none was found) and the self-check
        sb.append("\nPictures:\n")
        for (p in s.products()) {
            val u = com.restalker.mobile.core.Pics.shown(p)
            sb.append("- ${p.asin} own=${if (p.image.isBlank()) "-" else com.restalker.mobile.core.Pics.short(p.image)} desk=${if (p.dImg.isBlank()) "-" else com.restalker.mobile.core.Pics.short(p.dImg)}" +
                " load=${u.firstOrNull()?.let { PicCache.status[it] ?: "not tried" } ?: "-"} fails=${u.sumOf { PicCache.failures(it) }} page=${Engine.picInfo[p.asin] ?: "-"}\n")
        }
        val hp = try { com.restalker.mobile.core.Health.check(HealthRunner.input(ctx)) } catch (e: Exception) { listOf("?" to "self-check failed: ${e.message}") }
        sb.append("\nSelf-check: ${if (hp.isEmpty()) "nothing wrong found" else hp.joinToString("\n  ", "\n  ") { "${it.first}: ${it.second}" }}\n")
        sb.append(try { NtfyOut.status() } catch (e: Exception) { "ntfy alerts: ?" }).append("\n")
        sb.append(try { com.restalker.mobile.core.ReportBox.text(RkApp.store(), System.currentTimeMillis()) } catch (e: Exception) { "Reports waiting: ?" }).append("\n")
        sb.append(try { RkApp.store().activitySpan() } catch (e: Exception) { "Activity record: ?" }).append("\n")
        sb.append(try { Relay.status() + " · race to checkout: " + (if (DeskLink.get().raceReady()) "on (every linked device knows the shared lock)" else "off (a linked device does not know the shared lock yet)") +
            " · reports go: " + (if (Reporter.direct()) "directly (the owner's device)" else "to the Restalker team") } catch (e: Exception) { "relay: ?" }).append("\n")
        sb.append(try { Quota.status() } catch (e: Exception) { "message service: ?" }).append("\n")
        sb.append(try { DeskLink.get().wayText() + (if (DeskLink.get().onlyNtfy) "; a linked device reads only the message service (an older version)" else "") } catch (e: Exception) { "the link's way: ?" }).append("\n")
        sb.append("Watch hours (1.0.4): ${com.restalker.mobile.core.WatchHours.words(st)}" + (if (!com.restalker.mobile.core.WatchHours.inside(st, System.currentTimeMillis())) " - outside them now" else "") +
            " · watching notice switched off in the phone's settings: ${try { Notifier.noticeOff(ctx) } catch (e: Exception) { "?" }}\n")
        sb.append("Messages (2.12): ${com.restalker.mobile.core.NotifyPrefs.summary(st)} · watching icon=${st.runIcon} notice swiped away=${st.noticeHidden}\n")
        sb.append("Desktop link rounds failed in a row: ${DeskLink.failsInRow}\n")
        sb.append("Updates: mode=${Updater.mode(ctx)} by itself=${st.autoUpdate} allowed=${Updater.allowed(ctx)} state=${Updater.state.ifBlank { "-" }} failed=${Updater.failed ?: "-"}" +
            " installer=${try { if (Build.VERSION.SDK_INT >= 30) ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName) } catch (e: Exception) { "?" }}\n")
        for (f in listOf(HealthRunner.crashFile(ctx), HealthRunner.crashSentFile(ctx))) try {
            if (f.isFile) sb.append("\n${if (f.name.contains("sent")) "Earlier crash (already reported)" else "Crash"}:\n${f.readText().take(3000)}\n")
        } catch (e: Exception) { }
        sb.append("\nPurchases (${s.purchases().size}):\n")
        for (x in s.purchases().take(20)) sb.append("- ${t.format(Date(x.at))} ${x.store} ${x.asin} ${x.price?.let { "\$" + Engine.money(it) } ?: ""} order ${x.order ?: "-"} verified=${x.verified} ${x.note}\n")
        sb.append("\nLog (newest last):\n")
        s.log().takeLast(300).forEach { sb.append(it).append('\n') }
        return sb.toString()
    }
}

/** Sends problem reports (see core/Report.kt) from the phone: by the report button, or by itself after a problem. */
object Reporter {
    fun put(url: String, headers: Map<String, String>, body: ByteArray): Int {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.requestMethod = "PUT"; c.doOutput = true; c.connectTimeout = 20_000; c.readTimeout = 60_000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.setFixedLengthStreamingMode(body.size)
        c.outputStream.use { it.write(body) }
        val code = c.responseCode
        c.disconnect()
        return code
    }

    /** 2.15 (owner, 2026-11-19: the option to send reports directly "should be removed from all devices except for my master account (and my
     *  linked devices) ... Instead, all issues should be reported to discord, which can be sorted, compiled, and sent to me/you for
     *  review"): only the owner's devices (the master code, or linked to the owner's PC) send their reports directly (their own private
     *  report channel); everyone else's go to the relay, which compiles them once a day into the private staff channel on Discord.
     *  (Test builds: direct.) 1.0.4 (owner: "a generic message to allow automatic reporting, and sending a manual report"): the app's words
     *  are the same for everyone - "Send problem reports automatically", "Send a report now", "Report sent". */
    fun direct(): Boolean = BuildConfig.DEBUG || DeskLink.master()

    /** In the background; [done] gets true/false on the main thread. [note]: what you wrote (if anything).
     *  1.1.15 (owner, 2026-12-05: a report must ARRIVE - "we cannot continue to try things"): the report is written down on the phone
     *  first (core/ReportBox.kt), then handed to Restalker's relay, which keeps it and answers with a receipt. true = the receipt is
     *  here. false = it is still on this phone and is sent again by itself until the receipt comes (30 s, 2 min, 10 min, then every
     *  30 min for two days) - nothing has to be done by you. The stores' order numbers are never in it. */
    fun send(ctx: android.content.Context, why: String, note: String = "", done: ((Boolean) -> Unit)? = null) {
        val store = RkApp.store()
        val app = ctx.applicationContext
        Thread {
            val ok = try {
                val text = com.restalker.mobile.core.Report.noOrders("REPORT: $why\n\n" + Diag.text(app))
                val item = com.restalker.mobile.core.ReportBox.add(store, (if (direct()) "[owner] " else "") + why, note, text, System.currentTimeMillis())
                deliver(item)
            } catch (e: Exception) { store.log("! The report could not be written (${e.javaClass.simpleName})."); false }
            if (!ok) retrySoon(app)
            if (done != null) android.os.Handler(android.os.Looper.getMainLooper()).post { done(ok) }
        }.start()
    }

    @Volatile var lastReceipt: String = ""
    private val sending = java.util.concurrent.atomic.AtomicBoolean(false)
    /** One try for one report. -> true when the relay's receipt is here (or, after three tries the relay did not take, when the
     *  reserve route - this device's own private channel at the free message service - took it). */
    private fun deliver(item: com.restalker.mobile.core.ReportBox.Item): Boolean {
        val store = RkApp.store()
        val receipt = try { Relay.reportKept(item.title, item.note, item.text) } catch (e: Exception) { null }
        if (receipt != null) {
            com.restalker.mobile.core.ReportBox.done(store, item.id)
            lastReceipt = receipt
            store.log("Report delivered - the relay keeps it (receipt $receipt): " + item.title.removePrefix("[owner] ").take(120))
            return true
        }
        val why = Relay.lastErr.ifBlank { "the relay was not reached" }
        val now = com.restalker.mobile.core.ReportBox.tried(store, item.id, System.currentTimeMillis(), why) ?: item
        if (now.tries >= com.restalker.mobile.core.ReportBox.RESERVE_AFTER && now.tries % com.restalker.mobile.core.ReportBox.RESERVE_AFTER == 0) {
            val viaReserve = try { com.restalker.mobile.core.Report.send(store, "Restalker Mobile report", item.text, item.title, retryMs = 2_000, put = ::put) } catch (e: Exception) { false }
            if (viaReserve) { com.restalker.mobile.core.ReportBox.done(store, item.id); lastReceipt = "reserve route"; return true }
        }
        store.log("! Report not delivered yet ($why) - it is kept on this phone and sent again by itself (try ${now.tries}; the next " +
            (if (now.dueAt() <= System.currentTimeMillis()) "now" else "in ${(now.dueAt() - System.currentTimeMillis()) / 1000} s") + ").")
        return false
    }
    /** Sends what is still waiting and due (the watching service every minute, the app when it opens, and the timers below). */
    fun retry(ctx: android.content.Context) {
        val store = RkApp.store()
        if (com.restalker.mobile.core.ReportBox.waiting(store) == 0 || !sending.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        Thread {
            try { for (it in com.restalker.mobile.core.ReportBox.due(store, System.currentTimeMillis())) { if (!deliver(it)) break } }
            catch (e: Exception) { } finally { sending.set(false) }
            if (com.restalker.mobile.core.ReportBox.waiting(store) > 0) retrySoon(app)
            RkApp.changed()
        }.start()
    }
    private val timer = android.os.Handler(android.os.Looper.getMainLooper())
    private fun retrySoon(app: android.content.Context) {
        val store = RkApp.store()
        val next = com.restalker.mobile.core.ReportBox.list(store).minOfOrNull { it.dueAt() } ?: return
        timer.removeCallbacksAndMessages(null)
        timer.postDelayed({ retry(app) }, (next - System.currentTimeMillis()).coerceIn(5_000L, 30 * 60_000L))
    }

    /** -> true when a report is being sent (automatic reports: switched on, at most one every 2 hours).
     *  1.0.4: a direct report is one of the day's 250 free messages - it waits while no more than 100 of them are left (the link, the
     *  alerts and what you send yourself come first). */
    // (1.1.17: one at a time - two problems in the same second, on two threads, each found "none sent lately" and both sent:
    //  the "missed restock" reports that arrived two and three at once)
    @Synchronized fun auto(ctx: android.content.Context, why: String): Boolean {
        val s = RkApp.store().settings()
        if (BuildConfig.PLAY && !s.reportAsked) return false          // (1.0.7, Google Play edition: not before you said yes - the Watch page asks once)
        if (!com.restalker.mobile.core.Report.autoDue(s, System.currentTimeMillis())) return false
        // (1.1.15: a report goes to Restalker's relay - not to the free message service - so its daily allowance is not in the way)
        RkApp.store().setSettings { it.copy(reportAt = System.currentTimeMillis()) }     // (one at a time)
        send(ctx, "automatic: $why")
        return true
    }
}
