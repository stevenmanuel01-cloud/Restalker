package com.restalker.mobile.core

/**
 * 1.1.20 (owner, 2026-12-14: "we need to use this remaining compute power for the final switchover to the new github address"):
 * the project's home - the ONE place its address is written. Every file the app reads from the home (the central list, the
 * price history, the release notes, the central settings) is asked for there first and, when that address does not answer, by
 * Restalker's own permanent address, which forwards to wherever the home is now. So the home can move again without a new
 * version, and neither address is a single point of failure. Pure: CoreTests.
 */
object Home {
    const val SITE = "https://github.com/Restalker-app/app"
    const val RAW = "https://raw.githubusercontent.com/Restalker-app/app/main/"
    /** Restalker's own permanent address for the same files (the relay forwards; see its dataTarget). */
    const val FORWARD = "https://restalker-relay.restalker.workers.dev/dl/data/"
    /** The PC program's download, by the permanent address. */
    const val PC = "https://restalker-relay.restalker.workers.dev/dl/pc"

    /** The addresses [path] is read from, in order. */
    fun ways(path: String): List<String> = listOf(RAW + path, FORWARD + path)

    /** [path] from the first address that answers with something [ok]. All failed: the last failure is thrown (as one read did). */
    fun fetch(path: String, get: (String) -> String, ok: (String) -> Boolean = ::isJson): String {
        var last: Exception? = null
        for (u in ways(path)) {
            try { val b = get(u); if (ok(b)) return b; last = java.io.IOException("not the file that was asked for") } catch (e: Exception) { last = e }
        }
        throw last ?: java.io.IOException("no address")
    }
    /** A JSON object (an error page, a sign-in page or an empty answer is not the file). */
    fun isJson(body: String): Boolean = body.trimStart().startsWith("{") && MiniJson.obj(body) != null

    // A new version's file: only a release of the project itself - under Restalker's own organisation, whatever the project there is
    // named (its sha256 and the app's signature are checked on top of this).
    private val APK = Regex("^https://github\\.com/Restalker-app/[A-Za-z0-9._-]{1,40}/releases/download/mobile-v([0-9]{1,3}(?:\\.[0-9]{1,3}){0,2})/restalker-mobile-\\1\\.apk$")
    fun apkOk(url: String): Boolean = url.length <= 300 && !url.contains("..") && APK.matches(url)
}
