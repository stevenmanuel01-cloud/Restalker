package com.restalker.mobile.core

/**
 * 1.1.9 (the owner's report, 2026-11-28: "desktop silent since 4441 min ago" - the PC's Restalker had not been heard for three days and
 * nothing said so). A linked PC that stops being heard WITHOUT having said goodbye (it is off, asleep, offline or stuck - not stopped
 * by its own Stop) is told once: after SILENT_MS, and once more each day it stays silent. When it is heard again: once.
 * Pure: the last time the PC was heard, whether its last word was a goodbye, and what was already told.
 */
object PcSilence {
    const val SILENT_MS = 30 * 60_000L
    const val AGAIN_MS = 24 * 3_600_000L

    /** told = when "silent" was last told (0 = never, or the PC was heard since). -> "silent" | "back" | null, and the new told. */
    fun decide(linked: Boolean, heardAt: Long?, bye: Boolean, told: Long, now: Long): Pair<String?, Long> {
        if (!linked || heardAt == null) return null to 0L
        val quiet = now - heardAt
        if (quiet < SILENT_MS) return (if (told > 0) "back" else null) to 0L
        if (bye) return null to told                                   // (stopped on purpose at the PC: nothing to tell)
        if (told == 0L || now - told >= AGAIN_MS) return "silent" to now
        return null to told
    }

    fun words(quietMs: Long): String {
        val h = quietMs / 3_600_000L
        val since = if (h >= 48) "${h / 24} days" else if (h >= 2) "$h hours" else "${quietMs / 60_000L} minutes"
        return "Your PC's Restalker has not been heard for $since - it may be off, asleep, offline or stuck. Until it is back only your phones watch and buy."
    }
}
