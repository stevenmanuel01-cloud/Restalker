package com.restalker.mobile.web

import android.os.Handler
import android.os.Looper
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 1.1.18 - the WATCHING has a browser identity of its own (the owner, 2026-12-13: "I expect that you figure out a way to prevent the
 * issue from ever happening. Find another way if you have to").
 *
 * Until 1.1.17 one browser did everything: it watched (hundreds of small questions a day) AND held your sign-ins and bought. Amazon
 * answered its questions with a robot check about twenty times a day on the owner's phones - at every pace from 10 to 180 seconds.
 * The PC never had that: its reader is a browser of its own that is signed in nowhere (7,005 questions in 110 minutes, no robot
 * answer, from the same internet address). The phone does the same now. The pages that WATCH live in a second identity inside the
 * app's browser - its own cookies, signed in nowhere. When a store refuses it, that identity is thrown away and a fresh one is made
 * at once (a fresh one on a test phone: 572 questions to Amazon 3-4 s apart, none refused). The browser you signed in with is not
 * touched by any of this - it looks only when there is something to buy.
 * A phone whose browser part cannot keep a second identity (older than about 2023) keeps one browser, as before; its quick look
 * then asks without its session once Amazon refuses it.
 */
object WatchProfile {
    private val pages = CopyOnWriteArrayList<AmazonWeb>()
    @Volatile var name: String? = null; private set
    @Volatile var made = 0; private set
    @Volatile private var lastAt = 0L
    private val recent = ArrayDeque<Long>()
    private var n = 0

    fun supported(): Boolean = try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (e: Throwable) { false }

    /** The watching identity's name for a page that is about to be made (null = this phone keeps one browser). [counter]: the
     *  last number used (kept by the caller across restarts), so a new start never reuses an identity a store may have marked. */
    @Synchronized fun start(counter: Int): String? {
        if (!supported()) { name = null; return null }
        if (name == null) { n = counter + 1; name = "rkwatch$n" }
        return name
    }
    fun counter(): Int = n
    fun add(p: AmazonWeb) { if (!pages.contains(p)) pages.add(p) }
    fun clear() { pages.clear(); name = null }

    /** A fresh identity for every watching page; the old one is deleted. At most RENEW_PER_HOUR an hour. -> true when done. */
    @Synchronized fun renew(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!supported() || name == null || pages.isEmpty()) return false
        while (recent.isNotEmpty() && nowMs - recent.first() > 3_600_000L) recent.removeFirst()
        if (recent.size >= RENEW_PER_HOUR) return false
        val old = name
        n++; val fresh = "rkwatch$n"
        return try {
            for (p in pages) p.renew(fresh)
            name = fresh; made++; lastAt = nowMs; recent.addLast(nowMs)
            sweep(keep = fresh, also = old)
            true
        } catch (e: Throwable) { false }
    }

    /** Old watching identities are deleted (never the app's usual browser, never the one in use). Main thread work, waited for briefly. */
    fun sweep(keep: String? = name, also: String? = null) {
        val l = CountDownLatch(1)
        val run = Runnable {
            try {
                val ps = ProfileStore.getInstance()
                for (x in ps.allProfileNames) if (x.startsWith("rkwatch") && x != keep) try { ps.deleteProfile(x) } catch (e: Throwable) { }
            } catch (e: Throwable) { }
            l.countDown()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else { Handler(Looper.getMainLooper()).post(run); try { l.await(3, TimeUnit.SECONDS) } catch (e: Throwable) { } }
    }

    fun text(): String = "Watching identity (1.1.18): " + (if (!supported()) "this phone's browser part cannot keep a second one - one browser does everything, as before"
        else "its own (\"$name\"), ${pages.size} page(s) in it, made anew $made time(s) since the app started" +
            (if (lastAt > 0) ", the last time " + java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(lastAt)) else "") +
            "; in it for real: " + pages.count { it.ownIdentity })

    const val RENEW_PER_HOUR = 6
}
