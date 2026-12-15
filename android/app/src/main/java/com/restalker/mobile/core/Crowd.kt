package com.restalker.mobile.core

/** 2.6 (owner, 2026-11-17: "XXX total contributors and counting" ... "the importance of crowdsourcing the information for everyone to
 *  share" - chose "Build real sharing"): the Restalker crowd, the same channel the PC program uses (its crowd.py v137).
 *  Every Restalker that shares tells the others when it sees a product of the central list (mobile/catalog.json) come in stock: the
 *  product's Amazon code, the store, the price and the time - nothing else (no name, account, order, address, no products of your own).
 *  Each device has a random contributor number (made here, tied to nothing) so the devices can be counted.
 *  A sighting from the crowd makes this phone LOOK at that product itself at once; it never buys on the crowd's word - only what its
 *  own look sees in stock under YOUR cap. A false or old sighting costs one extra look at most (once per product every 2 minutes,
 *  40 an hour in all). Pure (the network is outside): CoreTests. */
object Crowd {
    const val SERVER = "https://ntfy.sh"
    const val TOPIC = "restalker-crowd-5e1f0c7a92b4"
    val STORES = setOf("Amazon", "Target", "Walmart", "Best Buy", "GameStop", "TCGplayer", "Barnes & Noble", "Costco", "Sam's Club", "Pokemon Center")
    const val HELLO_EVERY_MS = 6 * 3_600_000L
    /** 1.0.5 (owner, 2026-11-20: "3 stalkers active ... wordplay on the program's name, calling all participants stalkers (since they
     *  are hunting for information on products)"): the live count's words - the same on the Watch page and in Settings. */
    fun activeWords(n: Int): String = "$n stalker${if (n == 1) "" else "s"} active now"
    // 1.0.3: every 3 minutes (was 2) - ntfy.sh allows each home internet address about one request every 10 seconds for all its
    // Restalker devices together; the PC now listens over one open connection and signals the phones at once (the fast channel)
    const val POLL_EVERY_MS = 3 * 60_000L
    const val LOOK_GAP_MS = 120_000L
    const val LOOKS_PER_HOUR = 40
    const val SEEN_MAX = 20000
    /** 2.8: the first read of the channel goes back 12 hours (the channel keeps 12 hours; everyone says hello every 6): the count is right
     *  at once, not after the others' next hello. */
    const val FIRST_SINCE = "12h"
    private val ASIN = Regex("^B[0-9A-Z]{9}$")
    private val ID = Regex("^[0-9a-f]{12}$")

    data class Msg(val k: String, val c: String, val a: String = "", val s: String = "", val st: String = "", val p: Double? = null, val t: Double = 0.0,
                   /** 1.1.19: not a sighting - a tracker app on another Restalker's phone alerted for it (the relay marks it "src":"t"). An
                    *  app or PC older than that reads it as a sighting, as it did since 1.1.9: both make the device look for itself. */
                   val hint: Boolean = false)

    /** One message from the channel -> clean, or null (anything odd is dropped). Sightings must be fresh (within the hour). */
    fun clean(m: Map<String, Any?>?, nowS: Double): Msg? {
        if (m == null || m["v"].asDouble() != 1.0) return null
        val c = m["c"].asStr() ?: return null
        if (!ID.matches(c)) return null
        when (m["k"].asStr()) {
            "h" -> return Msg("h", c)
            "s" -> {
                val a = m["a"].asStr() ?: return null
                val s = m["s"].asStr() ?: return null
                val st = m["st"].asStr() ?: return null
                val t = m["t"].asDouble() ?: return null
                if (!ASIN.matches(a) || s !in STORES || st !in setOf("in", "out") || Math.abs(nowS - t) > 3600) return null
                return Msg("s", c, a, s, st, m["p"].asDouble()?.takeIf { it > 0 && it < 100000 }, t, hint = m["src"].asStr() == "t")
            }
        }
        return null
    }

    /** [store]: the store's name as the crowd writes it ("Amazon", "Target", "Walmart", "Best Buy", "GameStop" - 1.1.11: this phone
     *  sees the other stores too). */
    fun sighting(id: String, asin: String, price: Double?, nowS: Double, store: String = "Amazon"): Map<String, Any?> = linkedMapOf<String, Any?>(
        "v" to 1, "c" to id, "k" to "s", "a" to asin, "s" to (store.takeIf { it in STORES } ?: "Amazon"), "st" to "in", "t" to Math.round(nowS * 10) / 10.0).also {
        if (price != null && price > 0 && price < 100000) it["p"] = Math.round(price * 100) / 100.0
    }

    fun hello(id: String): Map<String, Any?> = linkedMapOf("v" to 1, "c" to id, "k" to "h")
    fun okAsin(a: String) = ASIN.matches(a)
}

/** The crowd's memory on this phone (crowd.json): this device's contributor number, every contributor heard so far, where reading
 *  goes on, when it last said hello, and the looks it took because of the crowd. */
class CrowdState(private val store: Store, private val clock: () -> Long = { System.currentTimeMillis() }) {
    private val lock = Any()
    private var id = ""
    private val seen = LinkedHashMap<String, Long>()
    var since = ""; private set
    /** 1.0.6: where reading the crowd's line on the Restalker relay goes on ("" = from the start). */
    var rsince = ""; private set
    var helloAt = 0L
    private val looked = HashMap<String, Long>()
    private val hour = ArrayList<Long>()

    init {
        val m = MiniJson.obj(store.readFile(FILE) ?: "") ?: emptyMap()
        id = m["id"].asStr()?.takeIf { Regex("^[0-9a-f]{12}$").matches(it) } ?: newId()
        m["seen"].asMap()?.forEach { (k, v) -> if (Regex("^[0-9a-f]{12}$").matches(k)) seen[k] = v.asLong() ?: 0L }
        since = m["since"].asStr() ?: ""
        rsince = m["rsince"].asStr() ?: ""
        helloAt = m["hello"].asLong() ?: 0L
        save()
    }

    private fun newId(): String { val r = java.security.SecureRandom(); return (1..12).map { "0123456789abcdef"[r.nextInt(16)] }.joinToString("") }
    fun myId(): String = id
    /** Every contributor heard so far (this one included). */
    fun count(): Int = synchronized(lock) { (seen.keys + id).size }

    fun save() = synchronized(lock) {
        store.writeFile(FILE, MiniJson.write(linkedMapOf("id" to id, "seen" to LinkedHashMap(seen), "since" to since, "rsince" to rsince, "hello" to helloAt)))
    }

    /** ntfy's json lines -> contributors counted; a fresh in-stock sighting on Amazon by another contributor, of a product in [mine],
     *  makes [look](asin) run (once per product in LOOK_GAP_MS, LOOKS_PER_HOUR in all). -> the products looked at. */
    val lastPrice = HashMap<String, Double?>()
    /** 1.1.19: the newest line about that product was a tracker's alert heard by another Restalker - not a sighting. */
    val lastHint = HashMap<String, Boolean>()
    fun take(lines: List<String>, mine: Set<String>, storeLook: ((String, String, Double?) -> Boolean)? = null, look: (String) -> Boolean): List<String> =
        takeEvents(lines.mapNotNull { MiniJson.obj(it) }, mine, false, look, storeLook)

    /** 1.0.6: the crowd's new lines from the Restalker relay (the same messages, read there with the device's round) - taken the same
     *  way; a sighting that came both ways makes one look (LOOK_GAP). */
    fun takeRelay(events: List<Map<String, Any?>>, mine: Set<String>, storeLook: ((String, String, Double?) -> Boolean)? = null, look: (String) -> Boolean): List<String> =
        takeEvents(events, mine, true, look, storeLook)

    /** [storeLook] (1.1.11): a sighting at ANOTHER store of a product this phone watches - (asin, the store's key, the price seen) ->
     *  true when this phone looks there for it. The same limits as for Amazon: once per product and store every 2 minutes, and the
     *  40 looks an hour in all. Without it (before 1.1.11) such sightings were dropped. */
    private fun takeEvents(events: List<Map<String, Any?>>, mine: Set<String>, relay: Boolean, look: (String) -> Boolean,
                           storeLook: ((String, String, Double?) -> Boolean)? = null): List<String> {
        val now = clock()
        val out = ArrayList<String>()
        for (ev in events) {
            ev["id"].asStr()?.let { id -> synchronized(lock) { if (!relay) since = id.take(40) else if (id.isNotEmpty() && id.all(Char::isDigit)) rsince = id.take(15) } }
            if (ev["event"].asStr() != "message") continue
            val m = Crowd.clean(MiniJson.obj(ev["message"].asStr() ?: ""), now / 1000.0) ?: continue
            synchronized(lock) {
                seen[m.c] = now / 1000
                if (seen.size > Crowd.SEEN_MAX) seen.entries.sortedBy { it.value }.take(seen.size - Crowd.SEEN_MAX).forEach { seen.remove(it.key) }
            }
            if (m.k != "s" || m.st != "in" || m.c == id || m.a !in mine) continue
            if (m.s != "Amazon") {
                val sk = Stores.ofName(m.s)?.key ?: continue            // (a store this phone does not read: dropped, as before)
                val f = storeLook ?: continue
                val key = m.a + "|" + sk
                hour.removeAll { now - it > 3_600_000L }
                if (now - (looked[key] ?: 0L) < Crowd.LOOK_GAP_MS || hour.size >= Crowd.LOOKS_PER_HOUR) continue
                if (f(m.a, sk, m.p)) { looked[key] = now; hour += now; out += key }
                continue
            }
            hour.removeAll { now - it > 3_600_000L }
            if (now - (looked[m.a] ?: 0L) < Crowd.LOOK_GAP_MS || hour.size >= Crowd.LOOKS_PER_HOUR) continue
            looked[m.a] = now; hour += now
            lastPrice[m.a] = m.p                                  // (1.1.9: the price the other Restalker saw - CrowdNet hands it on)
            lastHint[m.a] = m.hint
            if (look(m.a)) out += m.a
        }
        save()
        return out
    }

    companion object { const val FILE = "crowd.json" }
}
