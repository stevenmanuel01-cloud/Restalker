package com.restalker.mobile.core

/**
 * 1.1.16 - how fast this phone may ask Amazon, and how much data the app may use (the owner, 2026-12-06).
 *
 * AmzPace ("We previously had a tiered system where the checks automatically slowed down when rejected by amazon, and then throttle
 * back up when accepted again ... if rejected at 30 seconds, then increase to 35 ... The program should be able to find the sweet
 * spot and live there (and adapt again later if amazon changes something)"; "It's more important to get some good data, than
 * risking zero data for a week"): the gap between two questions this phone puts to Amazon. It starts at START_MS. Amazon refuses
 * (its robot check) -> the gap grows by STEP_MS for good. Accepted for a whole day without a refusal -> ONE try at STEP_MS less;
 * that try refused within a day -> back, and no faster try for a week. The gap is kept across restarts and updates.
 * A tracker's, your PC's or another Restalker's signal is never held back by it. Pure: CoreTests.
 */
class AmzPace(private val now: () -> Long, saved: String? = null) {
    var gapMs = START_MS; private set
    var okSince = 0L; private set          // no refusal since then (0 = not started)
    var triedAt = 0L; private set          // when the gap was last made SHORTER (0 = never)
    var holdUntil = 0L; private set        // no shorter gap is tried before this
    var refusals = 0L; private set
    var steps = ArrayDeque<String>(); private set

    init {
        MiniJson.obj(saved ?: "")?.let { m ->
            gapMs = (m["gap"].asLong() ?: START_MS).coerceIn(MIN_MS, MAX_MS); okSince = m["ok"].asLong() ?: 0L; triedAt = m["tried"].asLong() ?: 0L
            holdUntil = m["hold"].asLong() ?: 0L; refusals = m["n"].asLong() ?: 0L
            m["steps"].asList().mapNotNull { it.asStr() }.takeLast(KEEP).forEach { steps.addLast(it) }
            // 1.1.18 (the owner's phones stood at 180 s: 1.1.16 made the gap longer at every ROBOT answer, which had nothing to do
            // with the pace - refused at every gap from 10 to 180 s alike): a gap that grew that way starts again, once
            // 1.1.19 (the owner's phone, 2026-12-13: after that one-time reset the OLD "accepted since" clock still stood, so the very
            // next good answer counted as "a day without a refusal" and the phone tried 5 s - refused a minute later): a gap that
            // is changed by the app itself starts its day anew; a try that was running then is taken back, once
            if ((m["v"].asLong() ?: 0L) < 19L) {
                if (triedAt > 0 && now() - triedAt < DAY_MS && gapMs < START_MS) { note("1.1.19: the try at ${gapMs / 1000} s came from a wrong clock - back to ${START_MS / 1000} s"); gapMs = START_MS }
                okSince = now(); triedAt = 0L
            }
            if ((m["v"].asLong() ?: 0L) < 18L && gapMs > START_MS) { note("1.1.18: the gap had grown to ${gapMs / 1000} s by robot answers - back to ${START_MS / 1000} s (from now on only Amazon's \"busy\" makes it longer)"); gapMs = START_MS; holdUntil = 0L; triedAt = 0L; okSince = now() }
        }
    }
    private fun note(what: String) { steps.addLast(java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(now())) + " " + what); while (steps.size > KEEP) steps.removeFirst() }

    /** Amazon refused a question (robot check / "slow down"). -> true when the gap changed. */
    fun refused(): Boolean {
        val t = now(); refusals++
        val afterTry = triedAt > 0 && t - triedAt < DAY_MS
        val was = gapMs
        gapMs = (gapMs + STEP_MS).coerceAtMost(MAX_MS)
        if (afterTry) { holdUntil = t + WEEK_MS; note("refused ${(t - triedAt) / 60_000} min after trying ${was / 1000} s - back to ${gapMs / 1000} s, no faster try for a week") }
        else note("refused at ${was / 1000} s - now ${gapMs / 1000} s")
        okSince = t; triedAt = 0L
        return gapMs != was
    }
    /** Amazon answered a question properly. -> true when the gap was made shorter now (a try). */
    fun ok(): Boolean {
        val t = now()
        if (okSince == 0L) { okSince = t; return false }
        if (t - okSince < DAY_MS || t < holdUntil || gapMs <= MIN_MS) return false
        val was = gapMs
        gapMs = (gapMs - STEP_MS).coerceAtLeast(MIN_MS); triedAt = t; okSince = t
        note("accepted for a day at ${was / 1000} s - trying ${gapMs / 1000} s")
        return true
    }
    fun save(): String = MiniJson.write(linkedMapOf<String, Any?>("gap" to gapMs, "ok" to okSince, "tried" to triedAt, "hold" to holdUntil, "n" to refusals, "v" to 19L, "steps" to steps.toList()))
    fun text(): String = "Amazon's pace (1.1.16) - one step slower when Amazon says \"busy\", or shows its robot check and no fresh watching identity helps (1.1.18): this phone asks Amazon at most once every ${gapMs / 1000} s (it starts at ${START_MS / 1000} s; " +
        "${STEP_MS / 1000} s slower each time Amazon says busy, one try ${STEP_MS / 1000} s faster after a day without one); slowed $refusals time(s)" +
        (if (now() < holdUntil) "; no faster try before " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(holdUntil)) else "") +
        (if (steps.isEmpty()) "; no step yet" else "; steps: " + steps.toList().takeLast(8).joinToString(" | "))

    companion object {
        const val START_MS = 10_000L
        const val STEP_MS = 5_000L
        const val MIN_MS = 5_000L
        const val MAX_MS = 180_000L
        const val DAY_MS = 24 * 3_600_000L
        const val WEEK_MS = 7 * DAY_MS
        const val KEEP = 30
    }
}

/**
 * DataBudget ("Low 2 / Normal 5 / High 20 MB an hour", on every connection): the app counts what it really receives (the phone's own
 * counter for this app) and its own looks wait while the last hour's allowance is used up. Never held back: a look that a tracker,
 * your PC or another Restalker called for, a checkout, anything you start yourself. The allowance fills steadily; at most
 * BURST_MIN minutes of it can be saved up. Pure: CoreTests.
 */
class DataBudget(private val now: () -> Long) {
    private var last = 0L
    private var lastRx = -1L
    private var tokens = 0.0               // bytes that may be used now (negative = over)
    private val used = ArrayDeque<Pair<Long, Long>>()      // (when, bytes) of the last hour
    var limitedAt = 0L; private set
    var holds = 0L; private set

    /** [rx]: the app's received-bytes counter now (< 0 = not known: nothing is limited). -> how long the app's own looks wait (0 = go). */
    fun hold(tier: String, rx: Long): Long {
        val t = now(); val rate = perHour(tier) / 3_600_000.0
        if (rx < 0) return 0
        if (lastRx < 0 || rx < lastRx) { lastRx = rx; last = t; tokens = perHour(tier) * BURST_MIN / 60.0; return 0 }
        val spent = rx - lastRx; lastRx = rx
        tokens = minOf(perHour(tier) * BURST_MIN / 60.0, tokens + (t - last) * rate) - spent
        last = t
        if (spent > 0) used.addLast(t to spent)
        while (used.isNotEmpty() && t - used.first().first > 3_600_000L) used.removeFirst()
        if (tokens >= 0) return 0
        limitedAt = t; holds++
        return ((-tokens) / rate).toLong().coerceIn(1_000L, 15 * 60_000L)
    }
    /** The limit slowed the looks down within the last [ms]. */
    fun limited(ms: Long = 5 * 60_000L): Boolean = limitedAt > 0 && now() - limitedAt < ms
    fun usedLastHour(): Long = used.sumOf { it.second }
    fun text(tier: String): String = "Data limit (1.1.16): ${words(tier)}; received in the last hour: ${usedLastHour() / 1024} KB" +
        (if (holds > 0) "; the app's own looks waited for the limit $holds time(s)" + (if (limited()) " - it is slowing them now" else "") else "; the limit has not slowed anything")

    companion object {
        val TIERS = listOf("low", "normal", "high")
        fun perHour(tier: String): Long = when (tier) { "low" -> 2L; "high" -> 20L; else -> 5L } * 1024 * 1024
        fun words(tier: String): String = when (tier) { "low" -> "Low - 2 MB an hour"; "high" -> "High - 20 MB an hour"; else -> "Normal - 5 MB an hour" }
        const val BURST_MIN = 10
    }
}
