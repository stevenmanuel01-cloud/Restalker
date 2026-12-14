package com.restalker.mobile.core

/**
 * 1.1.19 (owner, 2026-12-14: "you need a dynamic method that can prove successful even when one thing fails ... We can't wait for a
 * potential failure. You need to anticipate the failure mode and proactively account for it now"): the WAYS a store's sign-in
 * window answers the page's passkey question, and which one is used next.
 *   way 1 (0): the browser's own passkey part (where the phone has none: the stand-in answer) - proven on Target, 2026-12-14
 *   way 2 (1): the stand-in answer "no passkeys here", put in before the page's own scripts - proven on Target the same day
 *   way 3 (2): way 1 with the page's other version (tablet <-> desktop)
 * A press on a sign-in page that changes nothing ("stalled") moves that store to the next way; after the last it starts over (a
 * store may have mended its page). The way a sign-in was last MADE with is kept and used first from then on. Pure: CoreTests.
 */
object SignWays {
    const val FILE = "sign_ways.json"
    const val WAYS = 3
    private fun read(store: Store): Map<String, Long> = try { (MiniJson.obj(store.readFile(FILE) ?: "") ?: emptyMap()).mapNotNull { (k, v) -> (v as? Number)?.toLong()?.let { k to it } }.toMap() } catch (e: Exception) { emptyMap() }
    fun wayOf(store: Store, key: String): Int = (read(store)[key] ?: 0L).toInt().coerceIn(0, WAYS - 1)
    /** A press changed nothing while [way] was used. -> the way to open again with now; null when every way was tried since the
     *  last sign-in that worked (the next opening starts with the first again). */
    fun stalled(store: Store, key: String, way: Int): Int? {
        val m = LinkedHashMap(read(store)); val tried = (m["$key.tried"] ?: 0L).toInt() + 1
        val next = (way + 1) % WAYS
        m[key] = next.toLong(); m["$key.tried"] = if (tried >= WAYS) 0L else tried.toLong()
        try { store.writeFile(FILE, MiniJson.write(m)) } catch (e: Exception) { }
        return if (tried >= WAYS) null else next
    }
    /** A sign-in was made with [way]: it is the one used first from now on. */
    fun worked(store: Store, key: String, way: Int) {
        val m = LinkedHashMap(read(store)); m[key] = way.toLong(); m["$key.tried"] = 0L
        try { store.writeFile(FILE, MiniJson.write(m)) } catch (e: Exception) { }
    }
    fun text(store: Store): String = "Store sign-in windows (1.1.19: three ways to answer a page's passkey question; a press that changes nothing moves on to the next): " +
        Stores.ALL.joinToString("; ") { "${it.name}: way ${wayOf(store, it.key) + 1}" }
}
