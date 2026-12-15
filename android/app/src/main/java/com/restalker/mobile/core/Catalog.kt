package com.restalker.mobile.core

/** 2.2 (owner: "The app should have an option for downloading all existing products from the central server, in case the next user wants
 *  to review all magic products as well. These should come in with all information and links, but without any caps. The user should be
 *  prompted to apply caps for any product they wish to purchase. No products should be monitored until manually turned on by the user.")
 *  The list is mobile/catalog.json in the release home (made from the PC's product list: names, Amazon codes, kinds, release year and set,
 *  the published MSRP and the other stores' links - never a cap, a purchase or anyone's switches). Pure: CoreTests. */
object Catalog {
    const val PATH = "mobile/catalog.json"            // (1.1.20: where it is read from - core/Home.kt)
    private val ASIN = Regex("[A-Z0-9]{10}")

    data class Result(val added: Int, val already: Int, val bad: Int)

    /** Adds every product of the list that is not in this phone's list yet: no cap, not watched, not set to Buy. */
    // 1.1.14 (owner, 2026-12-03: "a button (for both PC and the phone) that allows us to provide an optional update push to add new
    // products as they come out. We can host this list on a centralized area and then push it out to people as the links become
    // available"): when the central list has products it did not have the last time this device read it - and that are not in
    // your list - the Watch page offers them ("2 new products - tap to add"). Optional: nothing is added until you tap Add; what
    // you add comes in as every product of the central list does - no cap, not watched, not set to Buy. "Not now" puts the offer
    // away until the list grows again. The first reading only takes note of what is there (nothing is offered for it: those are
    // under Settings, Get all products, as before).
    // 1.1.16: the relay's one answer at startup (Relay.startup)
    const val ADDS_FILE = "relay_adds.json"
    /** What the network last saw for sale at Amazon is kept with each product it has a reading for (never an older one over a
     *  newer one, never a reading from the future); the approved products the central list's file does not have yet are kept
     *  for [withAdds]. -> how many products got a reading. */
    fun takeLatest(store: Store, r: Map<String, Any?>, now: Long): Int {
        var n = 0
        val by = HashMap<String, Pair<Long, Double>>()
        for (row in r["seen"].asList().take(5000)) {
            val l = row.asList(); if (l.size < 4 || l[1].asStr() != "Amazon") continue
            val a = l[0].asStr()?.takeIf { ASIN.matches(it) } ?: continue
            val t = l[2].asLong() ?: continue; val p = l[3].asDouble()?.takeIf { it > 0 && it < 100_000 } ?: continue
            if (t <= 0 || t > now + 300_000L) continue
            if ((by[a]?.first ?: 0L) < t) by[a] = t to p
        }
        for (p in store.products()) { val x = by[p.asin] ?: continue
            if (x.first > p.nAt) { store.update(p.id) { it.copy(nAt = x.first, nPr = x.second) }; n++ } }
        val adds = r["add"].asList().take(200).mapNotNull { it.asMap() }.filter { m -> m["a"].asStr()?.let { ASIN.matches(it) } == true }
            .map { m -> linkedMapOf<String, Any?>("a" to m["a"].asStr(), "n" to (m["n"].asStr() ?: "").take(160), "k" to (m["k"].asStr() ?: "other"), "gy" to "", "gs" to "", "sx" to emptyList<Any>()) }
        try { store.writeFile(ADDS_FILE, MiniJson.write(mapOf("p" to adds))) } catch (e: Exception) { }
        // 1.1.20: ... and the store pages approved for everyone (core/Stores.kt, takeCentral)
        try { if (r.containsKey("links")) Stores.takeCentral(store, r["links"].asList(), now) } catch (e: Exception) { }
        return n
    }
    /** The central list's file with the approved products the relay handed out added to it (the ones the file does not have). */
    fun withAdds(json: String?, store: Store): String? {
        val root = MiniJson.obj(json ?: return null) ?: return json
        val adds = try { (MiniJson.obj(store.readFile(ADDS_FILE) ?: "")?.get("p").asList()).mapNotNull { it.asMap() } } catch (e: Exception) { emptyList() }
        if (adds.isEmpty()) return json
        val list = root["products"].asList()
        val have = list.mapNotNull { it.asMap()?.get("a").asStr() }.toSet()
        val more = adds.filter { it["a"].asStr() !in have }
        if (more.isEmpty()) return json
        return MiniJson.write(LinkedHashMap(root).also { it["products"] = list + more })
    }

    const val SEEN_FILE = "catalog_seen.json"
    const val NEW_FILE = "catalog_new.json"
    const val LAST_FILE = "catalog_last.json"
    data class New(val asin: String, val name: String, val year: String, val set: String)
    /** The central list was read: -> the products now on offer (kept in NEW_FILE; the list itself in LAST_FILE for the Add). */
    fun news(json: String?, store: Store): List<New> {
        val root = MiniJson.obj(json ?: return offered(store)) ?: return offered(store)
        val all = root["products"].asList().take(1000).mapNotNull { it.asMap() }.mapNotNull { m ->
            val a = m["a"].asStr()?.takeIf { ASIN.matches(it) } ?: return@mapNotNull null
            New(a, (m["n"].asStr() ?: "").take(160), (m["gy"].asStr() ?: "").take(40), (m["gs"].asStr() ?: "").take(80)) }
        if (all.isEmpty()) return offered(store)
        val seenRaw = store.readFile(SEEN_FILE)
        val seen = (MiniJson.obj(seenRaw ?: "")?.get("a").asList()).mapNotNull { it as? String }.toSet()
        store.writeFile(SEEN_FILE, MiniJson.write(mapOf("a" to (seen + all.map { it.asin }).toList())))
        if (seenRaw == null) return emptyList()                              // (the first reading: noted, nothing offered)
        val have = store.products().map { it.asin }.toSet()
        val fresh = all.filter { it.asin !in seen && it.asin !in have }
        val kept = offered(store).filter { o -> o.asin !in have && all.any { it.asin == o.asin } }
        val now = (kept + fresh.filter { f -> kept.none { it.asin == f.asin } }).take(60)
        store.writeFile(NEW_FILE, MiniJson.write(mapOf("p" to now.map { mapOf("a" to it.asin, "n" to it.name, "y" to it.year, "s" to it.set) })))
        if (now.isNotEmpty()) store.writeFile(LAST_FILE, json)
        return now
    }
    fun offered(store: Store): List<New> = try {
        val have = store.products().map { it.asin }.toSet()
        (MiniJson.obj(store.readFile(NEW_FILE) ?: "")?.get("p").asList()).mapNotNull { it.asMap() }.mapNotNull { m ->
            val a = m["a"].asStr()?.takeIf { ASIN.matches(it) } ?: return@mapNotNull null
            New(a, m["n"].asStr() ?: "", m["y"].asStr() ?: "", m["s"].asStr() ?: "") }.filter { it.asin !in have }
    } catch (e: Exception) { emptyList() }
    /** Adds the offered products you chose ([asins]; null = all of them) -> how many were added. The offer is put away. */
    fun addOffered(store: Store, asins: Set<String>?, now: Long = System.currentTimeMillis()): Int {
        val want = offered(store).map { it.asin }.filter { asins == null || it in asins }.toSet()
        val r = if (want.isEmpty()) null else import(store.readFile(LAST_FILE), store, now, only = want)
        dismiss(store)
        return r?.added ?: 0
    }
    fun dismiss(store: Store) { try { store.writeFile(NEW_FILE, MiniJson.write(mapOf("p" to emptyList<Any>()))) } catch (e: Exception) { } }

    /** 1.1.15 (owner, 2026-12-05: 'a second button ... "add newest mtg products" ... a particular user can add all of the newest stuff
     *  with a single click'): the NEWEST of the central list that are not in your list yet - what the list gained since this device
     *  last read it, what the list itself marks as new, and the products of the newest sets (released in the year it was half
     *  a year ago, or later - so there is no gap on the first of January). They come in as every
     *  product of the central list does: no cap, not watched, not set to Buy. */
    fun newestOf(json: String?, store: Store, yearNow: Int): Set<String> {
        val root = MiniJson.obj(json ?: return emptySet()) ?: return emptySet()
        val gained = try { news(json, store).map { it.asin }.toSet() } catch (e: Exception) { emptySet() }
        return root["products"].asList().take(1000).mapNotNull { it.asMap() }.mapNotNull { m ->
            val a = m["a"].asStr()?.takeIf { ASIN.matches(it) } ?: return@mapNotNull null
            val year = Regex("(19|20)\\d{2}").find(m["gy"].asStr() ?: "")?.value?.toIntOrNull() ?: 0
            if (a in gained || m["new"] == true || year >= yearNow) a else null }.toSet()
    }
    /** The year the "newest" sets start with: the year it was half a year ago (in March 2027 last autumn's sets still count). */
    fun newestFrom(now: Long): Int = java.util.Calendar.getInstance().apply { timeInMillis = now - 183L * 86_400_000L }.get(java.util.Calendar.YEAR)
    fun importNewest(json: String?, store: Store, now: Long = System.currentTimeMillis(), yearNow: Int = newestFrom(now)): Result? {
        if (MiniJson.obj(json ?: return null)?.get("products").asList().isEmpty()) return null
        val want = newestOf(json, store, yearNow)
        val have = store.products().map { it.asin }.toSet()
        val r = if (want.any { it !in have }) import(json, store, now, only = want) else Result(0, want.count { it in have }, 0)
        dismiss(store)
        return r?.let { Result(it.added, want.count { a -> a in have }, it.bad) }
    }

    fun import(json: String?, store: Store, now: Long = System.currentTimeMillis(), only: Set<String>? = null): Result? {
        val root = MiniJson.obj(json ?: return null) ?: return null
        val list = root["products"].asList()
        if (list.isEmpty()) return null
        var added = 0; var already = 0; var bad = 0
        val have = store.products().map { it.asin }.toMutableSet()
        for (x in list.take(1000)) {
            val m = x.asMap()
            if (m == null) { bad++; continue }
            val a = m["a"].asStr()
            if (a == null || !ASIN.matches(a)) { bad++; continue }
            if (a in have) { already++; continue }
            if (only != null && a !in only) continue
            val name = (m["n"].asStr() ?: "").take(160)
            val kind = (m["k"].asStr() ?: "other").let { if (it in Product.SHAPES) it else "other" }
            val others = m["sx"].asList().mapNotNull { it.asMap() }.mapNotNull { o ->
                val u = o["u"].asStr()?.takeIf { it.startsWith("https://") && it.length <= 400 } ?: return@mapNotNull null
                linkedMapOf<String, Any?>("s" to (o["s"].asStr() ?: "").take(20), "st" to "", "pr" to null, "at" to 0L, "u" to u)
            }.take(8)
            val ms = m["ms"].asDouble()?.takeIf { it > 0 && it < 100000 }
            val pic = m["i"].asStr()?.takeIf { Pics.validAny(it) } ?: ""
            val tp = m["tp"].asStr()?.takeIf { Regex("^[0-9]{1,9}$").matches(it) }?.let { "https://www.tcgplayer.com/product/$it" } ?: ""
            store.add(Product(id = store.newId(), asin = a, name = name, cap = 0.0, kind = kind, watch = false, buy = false, cImg = pic, tcgUrl = tp,
                tokens = Tokens.fromTitle(name), year = (m["gy"].asStr() ?: "").take(40), set = (m["gs"].asStr() ?: "").take(80),
                msrp = ms, others = others, qtySince = now))
            have += a
            added++
        }
        store.log((if (only != null) "New products: " else "Got all products: ") + "$added added (no cap, not watched)" + (if (already > 0 && only == null) ", $already already in your list" else "") +
            ". Set a cap and switch Watch / Buy on for the ones you want.")
        return Result(added, already, bad)
    }

    /** 2.8: the central list's pictures ("i": TCGplayer's catalogue photo of exactly that product, the one the PC shows too) for every
     *  product of this phone with that Amazon code - also products added before, and your own ones. -> how many changed. */
    fun pictures(json: String?, store: Store): Int {
        val root = MiniJson.obj(json ?: return 0) ?: return 0
        val pics = HashMap<String, String>(); val tps = HashMap<String, String>()
        for (x in root["products"].asList().take(1000)) {
            val m = x.asMap() ?: continue
            val a = m["a"].asStr() ?: continue
            if (!ASIN.matches(a)) continue
            m["i"].asStr()?.takeIf { Pics.validAny(it) }?.let { pics[a] = it }
            m["tp"].asStr()?.takeIf { Regex("^[0-9]{1,9}$").matches(it) }?.let { tps[a] = "https://www.tcgplayer.com/product/$it" }
        }
        var n = 0
        for (p in store.products()) {
            val i = pics[p.asin] ?: p.cImg
            val u = if (p.tcgUrl.isBlank()) tps[p.asin] ?: "" else p.tcgUrl            // (the PC's TCG link, when linked, stays)
            if (p.cImg != i || p.tcgUrl != u) { store.update(p.id) { it.copy(cImg = i, tcgUrl = u) }; if (p.cImg != i) n++ }
        }
        return n
    }
}
