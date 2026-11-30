package com.restalker.mobile.core

/**
 * Tells you when your PC's Restalker is down for good - not about a restart.
 * 1.1.9 (the owner's report, 2026-11-28: the PC had not been heard for three days and nothing said so): a message after 30 minutes
 * without the PC's post. That was wrong twice (the owner, 2026-11-29: "the app is saying the pc has gone silent several times but it has
 * been running continuously"): the PC posts only every 30 minutes, so the message fired whenever a post was a moment late - and it had
 * its own clock and its own idea of "heard", apart from the one the rest of the app goes by.
 * 1.1.10: no clock of its own for "is the PC up". It is told what the app itself goes by (Link.pcDown: since when the phones have TAKEN
 * OVER from the PC - the relay said its program stopped and it did not come back, or nothing at all was heard of it for the 45
 * minutes after which a phone buys). The takeover itself needs no message - it is automatic. You are told when it has lasted
 * TELL_AFTER_MS (a restart or an update of the PC is long over by then), once, and once more each day it stays down; and once when the PC
 * is back. A PC you stopped yourself (its last word was a goodbye) is not told.
 */
object PcSilence {
    const val TELL_AFTER_MS = 15 * 60_000L          // (one heartbeat of the PC: a PC that is merely restarting has been heard again by then)
    const val AGAIN_MS = 24 * 3_600_000L

    /** [downSince] = since when the phones have taken over (ms), null = the PC is up. told = when "down" was last told (0 = never, or
     *  the PC was up since). -> "silent" | "back" | null, and the new told. */
    fun decide(linked: Boolean, downSince: Long?, bye: Boolean, told: Long, now: Long): Pair<String?, Long> {
        if (!linked) return null to 0L
        if (downSince == null) return (if (told > 0) "back" else null) to 0L
        if (bye) return null to told                                   // (stopped on purpose at the PC: nothing to tell)
        if (now - downSince < TELL_AFTER_MS) return null to told
        if (told == 0L || now - told >= AGAIN_MS) return "silent" to now
        return null to told
    }

    private fun span(ms: Long): String {
        val h = ms / 3_600_000L
        return if (h >= 48) "${h / 24} days" else if (h >= 2) "$h hours" else "${ms / 60_000L} minutes"
    }

    /** [lineClosed]: the relay said the PC's program stopped (else: nothing at all was heard of it). */
    fun words(downMs: Long, lineClosed: Boolean): String =
        (if (lineClosed) "Your PC's Restalker stopped ${span(downMs)} ago and has not come back (its program is closed, crashed, or the PC is off or restarting)."
         else "Nothing has been heard of your PC's Restalker - it may be off, asleep or offline. That was noticed ${span(downMs)} ago.") +
        " Your phones took over by themselves and watch and buy until it is back."
}
