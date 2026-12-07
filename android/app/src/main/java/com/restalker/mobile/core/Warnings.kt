package com.restalker.mobile.core

/** 1.1.13 (owner, 2026-12-02/03: "the little warning icon should appear on the product line with a brief explanation of the issue to be
 *  cleared manually by the user. Additionally, we should have a warning icon displayed somewhere in the top banner which can be clicked
 *  and list the current warnings to be cleared (and ideally clicking them would take the user directly to the specific issue)" - on the
 *  PC since v167, here now). KEPT warnings stay until you clear them: what linking with your PC changed for a product (its price cap
 *  lowered to the lower of the two, Buy switched off because only one side had it on). STANDING warnings end by themselves when their
 *  cause ends and cannot be cleared: a store you switched on for buying that needs you (its sign-in, its check). */
object Warnings {
    data class W(val id: String, val asin: String, val product: String, val text: String, val at: Long, val clear: Boolean = true, val go: String = "product")

    const val FILE = "warnings.json"
    /** 1.1.16: the first words of the sign on a product that is watched without a price cap. */
    const val NO_CAP = "No cap set: no restock message for this product"
    const val MAX = 100

    fun kept(store: Store): List<W> = try {
        (MiniJson.obj(store.readFile(FILE))?.get("items").asList()).mapNotNull { it.asMap() }.mapNotNull { m ->
            val id = m["id"].asStr() ?: return@mapNotNull null
            W(id, m["a"].asStr() ?: "", m["n"].asStr() ?: "", m["x"].asStr() ?: return@mapNotNull null, m["t"].asLong() ?: 0L)
        }
    } catch (e: Exception) { emptyList() }

    private fun save(store: Store, l: List<W>) = store.writeFile(FILE, MiniJson.write(mapOf("items" to l.takeLast(MAX).map { mapOf("id" to it.id, "a" to it.asin, "n" to it.product, "x" to it.text, "t" to it.at) })))

    /** A kept warning for a product (the same words for the same product are kept once). -> its id. */
    fun add(store: Store, asin: String, product: String, text: String, now: Long): String = synchronized(this) {
        val l = kept(store)
        l.firstOrNull { it.asin == asin && it.text == text }?.let { return it.id }
        val id = "w" + now.toString(36) + (l.size + 1)
        save(store, l + W(id, asin, product.take(120), text.take(300), now))
        id
    }

    /** You cleared one kept warning ("all": every kept one). -> how many went. */
    fun clear(store: Store, id: String): Int = synchronized(this) {
        val l = kept(store)
        val left = if (id == "all") emptyList() else l.filter { it.id != id }
        if (left.size != l.size) save(store, left)
        l.size - left.size
    }

    /** Every open warning, newest first: the kept ones, then the stores (switched on for buying) that need you - [held]: store key -> its words, or null. */
    fun all(store: Store, held: (String) -> String?): List<W> {
        val st = store.settings()
        val standing = Stores.ALL.filter { it.key in st.storeBuy }.mapNotNull { s ->
            val h = try { held(s.key) } catch (e: Exception) { null } ?: return@mapNotNull null
            W("store:" + s.key, "", s.name, "${s.name} needs you before anything can be bought there: $h", 0L, clear = false, go = "stores")
        }
        return kept(store).sortedByDescending { it.at } + standing
    }
}
