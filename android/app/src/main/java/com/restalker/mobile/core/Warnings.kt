package com.restalker.mobile.core

/** 1.1.13 (owner, 2026-12-02/03: "the little warning icon should appear on the product line with a brief explanation of the issue to be
 *  cleared manually by the user. Additionally, we should have a warning icon displayed somewhere in the top banner which can be clicked
 *  and list the current warnings to be cleared (and ideally clicking them would take the user directly to the specific issue)" - on the
 *  PC since v167, here now). KEPT warnings stay until you clear them. STANDING warnings end by themselves when their cause ends and
 *  cannot be cleared: a store you switched on for buying that needs you (its sign-in, its check).
 *
 *  1.1.19 (owner, 2026-12-14: three warnings for one product, "the error message is too long and confusing ... There is no way to
 *  accept the product and ensure the error doesn't pop up again later"; "Just short list the problem and give a link"): a warning is
 *  ONE short line (Brief.MAX letters at most) and has its own buttons - what kind it is ([kind]) decides them, [arg] says what
 *  about (the new product number, the store). One warning per product and matter, however its words changed. What you answered
 *  is KEPT (warn_done.json): the same matter is never raised again. */
object Warnings {
    data class W(val id: String, val asin: String, val product: String, val text: String, val at: Long, val clear: Boolean = true, val go: String = "product",
                 val kind: String = "", val arg: String = "")

    const val FILE = "warnings.json"
    const val DONE_FILE = "warn_done.json"
    const val MOVED = "moved"; const val GONE = "gone"; const val NOCAP = "nocap"; const val LINK = "link"; const val STORE = "store"
    const val MAX = 100

    /** The one line of a warning. */
    fun words(kind: String, arg: String, detail: String = ""): String = Brief.line(when (kind) {
        MOVED -> "Amazon moved this product's page"
        GONE -> "${Stores.byKey(arg)?.name ?: "Store"}: product page not found"
        NOCAP -> "No price cap - no restock alerts"
        LINK -> "Linking changed: $detail"
        else -> detail
    })

    /** What a warning of 1.1.18 or older was about, from its words (they are not kept: the one line above replaces them). */
    private fun old(text: String): Pair<String, String>? = when {
        text.startsWith("No cap set") -> NOCAP to ""
        text.contains("under another product number (") -> MOVED to (Regex("under another product number \\(([A-Z0-9]{10})").find(text)?.groupValues?.get(1) ?: "")
        text.contains("says its page for this product does not exist") -> GONE to (Stores.ALL.firstOrNull { text.startsWith(it.name + " ") }?.key ?: "")
        text.startsWith("When this device was linked") -> LINK to ""
        else -> null
    }

    fun kept(store: Store): List<W> = try {
        val seen = HashSet<String>()
        (MiniJson.obj(store.readFile(FILE))?.get("items").asList()).mapNotNull { it.asMap() }.mapNotNull { m ->
            val id = m["id"].asStr() ?: return@mapNotNull null
            val x = m["x"].asStr() ?: return@mapNotNull null
            var k = m["k"].asStr() ?: ""; var g = m["g"].asStr() ?: ""; var t = x
            if (k.isBlank()) old(x)?.let { (k0, g0) -> k = k0; g = g0
                t = if (k0 == LINK) words(LINK, "", x.substringAfter("your PC: ").trimEnd('.')) else words(k0, g0) }
            val a = m["a"].asStr() ?: ""
            if (k.isNotBlank() && !seen.add("$k|$a|$g")) return@mapNotNull null         // (one per product and matter)
            W(id, a, m["n"].asStr() ?: "", Brief.line(t), m["t"].asLong() ?: 0L, kind = k, arg = g)
        }
    } catch (e: Exception) { emptyList() }

    private fun save(store: Store, l: List<W>) = store.writeFile(FILE, MiniJson.write(mapOf("items" to l.takeLast(MAX).map {
        mapOf("id" to it.id, "a" to it.asin, "n" to it.product, "x" to it.text, "t" to it.at, "k" to it.kind, "g" to it.arg) })))

    private fun doneKey(kind: String, asin: String, arg: String) = "$kind|$asin|$arg"
    fun done(store: Store): Map<String, String> = try {
        (MiniJson.obj(store.readFile(DONE_FILE) ?: "") ?: emptyMap()).mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap() } catch (e: Exception) { emptyMap() }
    /** What you answered for that matter: "use" / "keep" (a moved page), "off" / "keep" (a store's missing page), null = not asked or not answered. */
    fun answer(store: Store, kind: String, asin: String, arg: String): String? = done(store)[doneKey(kind, asin, arg)]
    private fun setDone(store: Store, kind: String, asin: String, arg: String, what: String) {
        val m = LinkedHashMap(done(store)); m[doneKey(kind, asin, arg)] = what
        while (m.size > 500) m.remove(m.keys.first())
        store.writeFile(DONE_FILE, MiniJson.write(m))
    }
    /** The matters that are asked once and whose answer is kept for good. */
    private fun asked(kind: String) = kind == MOVED || kind == GONE

    /** A kept warning for a product: one per product and matter ([kind] + [arg]); without a kind, the same words once.
     *  -> its id; "" when you answered that matter before (it is not raised again). */
    fun add(store: Store, asin: String, product: String, text: String, now: Long, kind: String = "", arg: String = ""): String = synchronized(this) {
        if (asked(kind) && answer(store, kind, asin, arg) != null) return ""
        val l = kept(store)
        l.firstOrNull { it.asin == asin && (if (kind.isNotBlank()) it.kind == kind && it.arg == arg else it.text == Brief.line(text)) }?.let { return it.id }
        val id = "w" + now.toString(36) + (l.size + 1)
        save(store, l + W(id, asin, product.take(120), Brief.line(text), now, kind = kind, arg = arg))
        id
    }

    /** You cleared one kept warning ("all": every kept one). A matter that is asked once counts as answered "keep". -> how many went. */
    fun clear(store: Store, id: String): Int = synchronized(this) {
        val l = kept(store)
        val gone = if (id == "all") l else l.filter { it.id == id }
        if (gone.isEmpty()) return 0
        gone.filter { asked(it.kind) }.forEach { setDone(store, it.kind, it.asin, it.arg, "keep") }
        save(store, l - gone.toSet())
        gone.size
    }

    /** You answered a warning with one of its buttons ([what]: "use", "keep", "off"). -> the warning (gone now), null when it was not there. */
    fun decide(store: Store, id: String, what: String): W? = synchronized(this) {
        val l = kept(store)
        val w = l.firstOrNull { it.id == id } ?: return null
        if (asked(w.kind)) setDone(store, w.kind, w.asin, w.arg, what)
        save(store, l - w)
        w
    }

    /** The no-cap sign of a product is there. */
    fun noCap(store: Store, asin: String): Boolean = kept(store).any { it.asin == asin && it.kind == NOCAP }
    fun clearKind(store: Store, asin: String, kind: String) { kept(store).filter { it.asin == asin && it.kind == kind }.forEach { clear(store, it.id) } }

    /** Every open warning, newest first: the kept ones, then the stores (switched on for buying) that need you - [held]: store key -> its words, or null. */
    fun all(store: Store, held: (String) -> String?): List<W> {
        val st = store.settings()
        val standing = Stores.ALL.filter { it.key in st.storeBuy }.mapNotNull { s ->
            val h = try { held(s.key) } catch (e: Exception) { null } ?: return@mapNotNull null
            W("store:" + s.key, "", s.name, Brief.line(h), 0L, clear = false, go = "stores", kind = STORE, arg = s.key)
        }
        return kept(store).sortedByDescending { it.at } + standing
    }
}

/** 1.1.19 (owner, 2026-12-14: "What is 'too long'? You need to be able to define this so that it can be universally applied" - then
 *  "100 is still potentially too long. Just short list the problem and give a link"): ONE rule for every alert and warning of the
 *  app. The PROBLEM is one line of at most MAX letters; a product's NAME, when the alert is about one, stands on its own line (a
 *  name is not wording); and there is one button that opens the place to fix it. No history, no version, no explanation. */
object Brief {
    /** (1.1.20: central settings may set it, 30 to 80) */
    val MAX: Int get() = Central.num("alert_len", 40, 30, 80).toInt()
    /** [t] as one line of at most MAX letters (cut at a word where it can be). */
    fun line(t: String): String {
        val s = t.replace(Regex("\\s+"), " ").trim().trimEnd('.')
        if (s.length <= MAX) return s
        val cut = s.take(MAX - 1)
        val k = cut.lastIndexOf(' ')
        return (if (k >= MAX * 2 / 3) cut.take(k) else cut).trimEnd(' ', ',', ';', ':', '-') + "…"
    }
    fun ok(t: String): Boolean = t.length <= MAX && !t.contains('\n')
}
