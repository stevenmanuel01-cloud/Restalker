package com.restalker.mobile.core

import java.security.SecureRandom

/** Problem reports of the owner's devices: the app's diagnostics, sent as a file to this phone's own private ntfy channel ("rkr-" + 20
 *  random letters, made once) - read with the report code. No password, card number or address is ever in it (the app never has them).
 *  1.0.4 (owner, 2026-11-20: "it should be a generic message to allow automatic reporting, and sending a manual report"): the
 *  app's own words name no one - "Report sent". */
object Report {
    /** 1.0.7: a report that goes to the Restalker team (every device but the owner's own) carries no Amazon order number - "order
     *  111-2223334-5556667" becomes "order (hidden)". The numbers stay on the device (Bought) and in what the owner's own devices send. */
    private val ORDER = Regex("\\b\\d{3}-\\d{7}-\\d{7}\\b")
    /** 1.1.11: the other stores' order numbers have other shapes ("order 102030000000", "order BBY01-806123456789"): whatever stands
     *  after the word "order" and holds four digits in a row is a number of an order, and is hidden like Amazon's. */
    private val ORDER_WORD = Regex("\\b(orders?[ :#]+)(?=[A-Za-z0-9-]*\\d{4})[A-Za-z0-9][A-Za-z0-9-]{5,}", RegexOption.IGNORE_CASE)
    fun noOrders(text: String): String = ORDER_WORD.replace(ORDER.replace(text, "(hidden)")) { it.groupValues[1] + "(hidden)" }

    const val SERVER = "https://ntfy.sh"
    // 1.0.4: 2 hours (was 30 minutes). Every report is one of the 250 messages a day the free message service gives a home for ALL its
    // devices; four devices reporting a lasting problem every 30 minutes used most of them - and then the link itself was refused.
    const val AUTO_GAP = 2 * 3_600_000L
    private const val ABC = "abcdefghijkmnpqrstuvwxyz23456789"

    fun newTopic(rnd: SecureRandom = SecureRandom()): String = "rkr-" + (1..20).map { ABC[rnd.nextInt(ABC.length)] }.joinToString("")
    fun valid(topic: String) = Regex("^rkr-[a-z0-9]{20}$").matches(topic)

    /** The report code (the channel's name). Made the first time it is needed. */
    fun code(store: Store): String {
        val t = store.settings().reportTopic
        if (valid(t)) return t
        val n = newTopic()
        store.setSettings { it.copy(reportTopic = n) }
        return n
    }

    /** Sends [text] as a file. [put] = (url, headers, body) -> HTTP status (the Android side / the tests give it). true = delivered. */
    /** (the report server can refuse for a moment: 3 tries, [retryMs] apart. A report YOU send does not hold back the automatic ones -
     *  only an automatic report starts their 30 minutes, set by the caller) */
    fun send(store: Store, title: String, text: String, why: String, retryMs: Long = 5_000, put: (String, Map<String, String>, ByteArray) -> Int): Boolean {
        val topic = code(store)
        val body = text.toByteArray(Charsets.UTF_8)
        var ok = false
        for (attempt in 0 until 3) {
            if (attempt > 0) try { Thread.sleep(retryMs) } catch (e: InterruptedException) { break }
            val st = try {
                // (1.1.14: plain characters only in the request's head - a sign outside them can make the phone refuse to send it at all)
                put("$SERVER/$topic", mapOf("Title" to plain(title).take(120), "Filename" to "restalker-mobile-report.txt",
                    "Tags" to "restalker-report", "Message" to plain(why).take(300)), body)
            } catch (e: Exception) { lastWhy = "${e.javaClass.simpleName}: ${e.message?.take(90) ?: ""}"; -1 }
            if (st != -1) lastWhy = "the message service answered $st"
            ok = st in 200..299
            if (ok) break
        }
        // 1.1.14 (the owner's phone, 2026-12-03: "could not be sent (no internet?)" with internet, and with the day's allowance
        // untouched): the REAL reason is written down, so it can be seen and mended
        store.log(if (ok) "Report sent (code $topic): $why" else "! Report not taken by the message service ($lastWhy).")
        return ok
    }

    @Volatile var lastWhy = ""
    fun plain(s: String): String = s.replace(Regex("[\\r\\n]+"), " ").replace(Regex("[^\\x20-\\x7e]"), "?")

    /** A report by itself after a problem - only when switched on, and at most one every 2 hours. */
    fun autoDue(s: Settings, now: Long): Boolean = s.autoReport && now - s.reportAt > AUTO_GAP
}
