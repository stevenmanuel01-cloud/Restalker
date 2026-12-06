package com.restalker.mobile.core

/** 1.1.15 (owner, 2026-12-05: 'simply giving something a "not delivered" message option is unacceptable. The expectation is that
 *  you will find a way to guarantee that it works'): a report is first WRITTEN DOWN on the phone, then handed to Restalker's own
 *  relay, which keeps it and answers with a receipt. Only the receipt takes it out of this box. Without one it stays here and is
 *  sent again by itself - after 30 s, 2 min, 10 min, then every 30 min, for two days - whether the app is open or not, across
 *  restarts. The free message service is not in the way any more (it refused this home's reports: one daily allowance per
 *  internet address); it is only the reserve route after three tries the relay did not take.
 *  Pure: CoreTests. */
object ReportBox {
    const val FILE = "report_out.json"
    const val KEEP_MS = 48 * 3_600_000L
    const val MAX = 6
    const val RESERVE_AFTER = 3
    private val WAITS = longArrayOf(0L, 30_000L, 120_000L, 600_000L)
    const val WAIT_MAX = 1_800_000L

    data class Item(val id: String, val at: Long, val title: String, val note: String, val text: String, val tries: Int = 0, val lastTry: Long = 0, val lastWhy: String = "") {
        fun toMap(): Map<String, Any?> = linkedMapOf("id" to id, "at" to at, "title" to title, "note" to note, "text" to text, "tries" to tries, "lastTry" to lastTry, "why" to lastWhy)
        /** When the next try is due. */
        fun dueAt(): Long = if (tries == 0) 0L else lastTry + (if (tries < WAITS.size) WAITS[tries] else WAIT_MAX)
    }

    fun list(store: Store): List<Item> = try {
        (MiniJson.obj(store.readFile(FILE) ?: "")?.get("items").asList()).mapNotNull { it.asMap() }.mapNotNull { m ->
            Item(m["id"].asStr() ?: return@mapNotNull null, m["at"].asLong() ?: 0L, m["title"].asStr() ?: "", m["note"].asStr() ?: "", m["text"].asStr() ?: return@mapNotNull null,
                (m["tries"].asLong() ?: 0L).toInt(), m["lastTry"].asLong() ?: 0L, m["why"].asStr() ?: "")
        }
    } catch (e: Exception) { emptyList() }
    private fun save(store: Store, items: List<Item>) { try { store.writeFile(FILE, MiniJson.write(mapOf("items" to items.map { it.toMap() }))) } catch (e: Exception) { } }

    /** Written down before anything is sent. The newest [MAX] are kept (an older one that never got through gives way). */
    fun add(store: Store, title: String, note: String, text: String, now: Long): Item {
        val it = Item("r" + now.toString(36) + (Math.abs(text.hashCode()) % 1296).toString(36), now, title.take(200), note.take(1000), text.take(250_000))
        save(store, (list(store).filter { x -> now - x.at < KEEP_MS } + it).takeLast(MAX))
        return it
    }
    fun done(store: Store, id: String) = save(store, list(store).filter { it.id != id })
    fun tried(store: Store, id: String, now: Long, why: String): Item? {
        var out: Item? = null
        save(store, list(store).map { if (it.id == id) it.copy(tries = it.tries + 1, lastTry = now, lastWhy = why.take(120)).also { n -> out = n } else it })
        return out
    }
    /** The reports whose next try is due now (the oldest first); what is older than two days is dropped. */
    fun due(store: Store, now: Long): List<Item> {
        val all = list(store)
        val live = all.filter { now - it.at < KEEP_MS }
        if (live.size != all.size) save(store, live)
        return live.filter { now >= it.dueAt() }.sortedBy { it.at }
    }
    fun waiting(store: Store): Int = list(store).size
    /** For the report and the screen: what waits, and why. */
    fun text(store: Store, now: Long): String {
        val l = list(store)
        if (l.isEmpty()) return "Reports waiting to be delivered: none (every report sent from this phone has its receipt)"
        return "Reports waiting to be delivered: ${l.size} - " + l.joinToString("; ") { "\"${it.title.take(50)}\" written ${Ago.words(now - it.at)}, tried ${it.tries}x" +
            (if (it.lastWhy.isBlank()) "" else " (last: ${it.lastWhy})") + ", next try " + (if (now >= it.dueAt()) "now" else "in ${(it.dueAt() - now) / 1000} s") }
    }
}
