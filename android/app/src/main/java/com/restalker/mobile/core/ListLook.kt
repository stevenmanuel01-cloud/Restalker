package com.restalker.mobile.core

/**
 * 1.1.9 - the LIGHT look (owner, 2026-11-28: "the app should not require a computer ... trackalacker beats us pretty much every single
 * time. I really want to get our program to a point where it can be seriously competitive" - and: "please ensure the checks don't
 * cause too much extra stress on the mobile devices ... the battery life cannot suffer significantly").
 *
 * What was: every look opened the product's whole Amazon page in the phone's browser - about 15 seconds and 600 KB each on the owner's
 * phone, one after the other without a pause, so each of 11 products was seen only every 2.7 minutes (the setting says 90 seconds).
 * And that page shows ONE offer, the "featured" one: on 2026-11-25/26 a reseller's $698 stood there thirteen times while Amazon's own
 * $455.88 offer of the Hobbit box was for sale underneath.
 *
 * What the PC already proved (sweep.py v152, diagnostics 98): Amazon's own list of ALL offers of a product shows Amazon's offer BEFORE
 * the product page does - in 20 of 32 restocks, 46 seconds earlier in the middle. That list is one small answer (no pictures, no
 * scripts, nothing drawn). So the phone now asks for that list, and opens the product's page only when the list shows an offer it
 * could buy (and now and then, as a backstop - Engine.PAGE_EVERY_MS). The page look and the whole checkout are unchanged: the phone
 * still buys only what its own look at the page sees, at or under the cap.
 *
 * Safeguards kept: the pace (never faster than Engine.LIGHT_GAP_MS between two looks; the 90-second setting, battery steps, Wi-Fi
 * only, watch hours, "the PC is watching" and stand-by all apply as before); a robot check is never answered; and the fastest way is
 * used only while it WORKS - answers that cannot be read switch the list off for a while and the page looks go on as before
 * (ListLadder: back by itself, a longer pause each time it fails again).
 */
object ListLook {
    data class Offer(val seller: String, val price: Double?, val isNew: Boolean?, val pinned: Boolean,
                     /** 1.1.18: the offer's own number in Amazon's list (null = the answer did not carry one). */
                     val oid: String? = null)
    /** ok false = not an offers list (nothing is concluded from it). refused = Amazon said "slow down" / showed a robot check. */
    /** [ms] = how long Amazon took to answer (measured inside the page); [baseMs] = how long getting the small page ready took before
     *  the question could be put (0 = it was open already); [wallMs] = the whole look as the app's browser part saw it. */
    data class Read(val ok: Boolean, val offers: List<Offer>, val why: String, val ms: Long, val refused: Boolean, val bytes: Long, val baseMs: Long = 0, val wallMs: Long = 0,
                    /** 1.1.16: the answer was not received whole - reading stopped once what was needed had arrived. */
                    val cut: Boolean = false,
                    /** 1.1.18: Amazon answered "busy" (429 / 503) - not its robot check ([refused]). */
                    val busy: Boolean = false)

    enum class Kind { AMAZON, OTHER, OVER, NONE }
    /** What the list says for a product with this cap: Amazon's own new offer at or under it; another seller's; only dearer ones; none. */
    data class Verdict(val kind: Kind, val price: Double?, val seller: String = "")

    private val AMZ = Regex("^amazon(\\.com)?(\\s+services\\s+llc)?$", RegexOption.IGNORE_CASE)        // (sweep.py _AMZ_SELLER)
    const val AMAZON_SELLER = "ATVPDKIKX0DER"

    fun listUrl(asin: String) = "https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=$asin&pc=dp"   // (sweep.py AOD_URL)
    /** The product's page with Amazon chosen as the seller (sweep.py PIN_URL): it shows Amazon's own offer in the buy box. */
    fun pinUrl(asin: String) = "https://www.amazon.com/dp/$asin?m=$AMAZON_SELLER&psc=1"

    /** The page part's answer (web/AmazonWeb.peek) -> a Read. null = the list cannot be asked on this device at all. */
    fun read(m: Map<String, Any?>?): Read? {
        if (m == null) return null
        val ms = m["ms"].asLong() ?: 0L
        val bytes = m["len"].asLong() ?: 0L
        val baseMs = m["base"].asLong() ?: 0L; val wallMs = m["wall"].asLong() ?: 0L
        val status = (m["status"].asLong() ?: 0L).toInt()
        val out = m["out"].asMap()
        val why0 = out?.get("why").asStr() ?: m["err"].asStr()
        // (1.1.18: Amazon's "busy" - 429 / 503 - is told apart from its robot check: the pace goes by the first, a fresh identity answers the second)
        val robot = (why0 ?: "").contains("robot check")
        val busy = !robot && (status == 429 || status == 503)
        if (out == null || out["ok"] != true)
            return Read(false, emptyList(), (why0 ?: if (status != 0 && status != 200) "Amazon answered $status" else "no answer").take(80), ms, robot, bytes, baseMs, wallMs, busy = busy)
        val offers = out["offers"].asList().mapNotNull { it.asMap() }.take(30).map { o ->
            Offer((o["seller"].asStr() ?: "").trim().take(60), o["price"].asDouble()?.takeIf { it > 0 && it < 100000 }, o["new"] as? Boolean, o["pinned"] == true,
                o["oid"].asStr()?.takeIf { it.length in 21..599 && !it.contains(' ') && !it.contains('"') && !it.contains('<') })
        }
        return Read(true, offers, "", ms, false, bytes, baseMs, wallMs, m["cut"] == true)
    }

    /** 1.1.16 (owner, 2026-12-06: "you are not working to optimize checks further to reduce usage ... looking for ways to make our
     *  checks use less data"): Amazon's list comes with the featured offer first and the others from the cheapest up - so the
     *  answer needs to be received only until an offer OVER the price that matters has arrived ([cap] > 0), or the first offer
     *  after the featured one ([cap] <= 0: only "for sale from $X" is wanted). -> the offers such a reading ends with.
     *  The page part (rk_peek.js) stops by the same rule; every FULL_EVERY-th look of a product still takes the whole answer, and
     *  [earlyAgrees] checks on it that stopping early would have said the same (if not, early stopping is switched off). */
    fun early(offers: List<Offer>, cap: Double): List<Offer> {
        val out = ArrayList<Offer>()
        for (o in offers) {
            out.add(o)
            if (o.pinned || !usable(o)) continue
            if (cap <= 0 || o.price!! > cap + 0.001) break
        }
        return out
    }
    fun earlyAgrees(offers: List<Offer>, cap: Double): Boolean {
        val full = verdict(Read(true, offers, "", 0, false, 0), cap); val cut = verdict(Read(true, early(offers, cap), "", 0, false, 0), cap)
        if (full.kind != cut.kind) return false
        return full.kind == Kind.NONE || full.kind == Kind.OVER || Math.abs((full.price ?: 0.0) - (cut.price ?: 0.0)) < 0.011
    }
    const val FULL_EVERY = 10

    private fun usable(o: Offer) = o.price != null && o.isNew != false
    fun amazonPrice(offers: List<Offer>): Double? = offers.filter { usable(it) && AMZ.matches(it.seller) }.mapNotNull { it.price }.minOrNull()
    fun lowestOther(offers: List<Offer>): Offer? = offers.filter { usable(it) && !AMZ.matches(it.seller) }.minByOrNull { it.price!! }

    /** [cap] <= 0: no cap set (nothing is ever "at or under" it - the list can only say for sale / not for sale). */
    fun verdict(r: Read, cap: Double): Verdict {
        val amz = amazonPrice(r.offers)
        val other = lowestOther(r.offers)
        if (cap > 0 && amz != null && amz <= cap + 0.001) return Verdict(Kind.AMAZON, amz, "Amazon")
        if (cap > 0 && other != null && other.price!! <= cap + 0.001) return Verdict(Kind.OTHER, other.price, other.seller)
        val low = listOfNotNull(amz, other?.price).minOrNull()
        return if (low != null) Verdict(Kind.OVER, low) else Verdict(Kind.NONE, null)
    }

    /** 1.1.18: the number of Amazon's OWN new offer at [price] in the list (the PC's sweep._aod_amazon_oid), or null. */
    fun amazonOid(offers: List<Offer>, price: Double?): String? = if (price == null) null else
        offers.firstOrNull { AMZ.matches(it.seller.trim()) && it.isNew != false && it.price != null && Math.abs(it.price - price) < 0.005 && it.oid != null }?.oid
    /** Amazon's own Buy Now address for one offer (the PC's amazon_buy.direct_url): quantity one, no cart. */
    fun directUrl(asin: String, oid: String): String = "https://www.amazon.com/checkout/entry/buynow?asin=" + asin.uppercase().filter { it.isLetterOrDigit() }.take(10) +
        "&offeringID=" + java.net.URLEncoder.encode(try { java.net.URLDecoder.decode(oid, "UTF-8") } catch (e: Exception) { oid }, "UTF-8") + "&pipelineType=Chewbacca&d=tempo&quantity=1&buyNow=1"

    /** A tracker's alert names a price ("in stock for $455.88 (MSRP)") -> that price, or null. */
    private val MONEY = Regex("\\$\\s*([0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{2})?|[0-9]{1,6}(?:\\.[0-9]{2})?)")
    fun priceIn(text: String): Double? = MONEY.find(text.take(600))?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()?.takeIf { it > 0 && it < 100000 }
}

/** The fastest way first, a slower way only on proof, and back by itself (the owner's rule of 2026-11-25): the light look is used
 *  while its answers can be read. OFF_AFTER answers in a row that are not an offers list (or one refusal) -> the list is not asked for
 *  OFF_MS, then tried again; each time it fails again the pause doubles (at most OFF_MAX_MS); one good answer and it starts small
 *  again. Meanwhile every look is the page look, as before 1.1.9. */
class ListLadder(private val now: () -> Long, saved: String? = null) {
    var offUntil = 0L; private set
    var offN = 0; private set
    var badRow = 0; private set
    var good = 0L; private set
    var bad = 0L; private set
    var refused = 0L; private set
    var lastWhy = ""; private set
    /** 1.1.15: the list is off because AMAZON REFUSED it (its robot check) - not because an answer was unreadable. */
    var refusedOff = false; private set
    /** 1.1.17 (the owner, 2026-12-12: "it's brute force that triggers it ... back our speed off"; his phones: about 20 refusals a day
     *  each). Until 1.1.16 a refusal switched the quick look off for 10 to 120 minutes and ONE good answer afterwards forgot how
     *  often it had happened - so the phone asked a refusing Amazon again every half hour to two hours, all day. Now a refusal
     *  means a real quiet that GROWS: REF_MS, twice that the next time, ... up to REF_MAX_MS; a good answer in between does not
     *  shorten it. Only REF_FORGET_MS without any refusal starts the count anew. */
    var refN = 0; private set
    var refAt = 0L; private set

    init {
        MiniJson.obj(saved ?: "")?.let { m ->
            offUntil = m["offUntil"].asLong() ?: 0L; offN = (m["offN"].asLong() ?: 0L).toInt(); refusedOff = m["refusedOff"] == true
            refN = (m["refN"].asLong() ?: 0L).toInt(); refAt = m["refAt"].asLong() ?: 0L
            baseMs = (m["base"].asLong() ?: 0L).coerceIn(0L, REF_MAX_MS); backAt = m["backAt"].asLong() ?: 0L
            // (a file of 1.1.17 / 1.1.18: its hours-long quiet is over - the quick look is asked once, and the quiet finds its length anew)
            if (m["base"] == null && refusedOff && offUntil > now()) { offUntil = now(); backAt = offUntil; refN = 0 }
            good = m["good"].asLong() ?: 0L; bad = m["bad"].asLong() ?: 0L; refused = m["refused"].asLong() ?: 0L; lastWhy = m["why"].asStr() ?: ""
        }
    }

    fun on(): Boolean = now() >= offUntil
    fun ok() { good++; badRow = 0; if (offN != 0) offN = 0; refusedOff = false }
    /** -> true when this answer switched the list off for a while. */
    fun fail(why: String, wasRefused: Boolean): Boolean {
        bad++; lastWhy = why.take(80)
        if (wasRefused) refused++
        badRow++
        if (!wasRefused && badRow < OFF_AFTER) return false
        badRow = 0; offN++
        if (wasRefused) {
            // 1.1.19 (the owner, 2026-12-14: "How do you just decide ... a dynamic method that can prove successful even when one
            // thing fails"): the quiet FINDS its own length. 1.1.16 asked a refusing Amazon again every half hour to two hours for
            // good (20 refusals a day); 1.1.17 started at two hours and only ever grew - a phone Amazon would have answered again
            // after a short while stayed away for a day. Now: the first quiet is REF_START_MS. Asked again and refused before the
            // quick look had worked for as long as that quiet -> twice as long (up to REF_MAX_MS). It worked for at least that
            // long -> the next quiet is half (never under REF_START_MS). What it found is kept across restarts.
            val t = now()
            if (refAt > 0 && t - refAt > REF_FORGET_MS) { refN = 0; baseMs = 0L }
            val worked = if (backAt in 1..t) t - backAt else 0L
            baseMs = when {
                baseMs <= 0L -> REF_START_MS
                worked >= baseMs -> maxOf(REF_START_MS, baseMs / 2)
                else -> minOf(REF_MAX_MS, baseMs * 2)
            }
            refN++; refAt = t
            offUntil = t + baseMs; backAt = offUntil
        } else offUntil = now() + minOf(OFF_MAX_MS, OFF_MS shl (offN - 1).coerceIn(0, 6))
        refusedOff = wasRefused
        return true
    }
    /** How long the quiet after the newest refusal is. */
    fun quietMs(): Long = if (baseMs > 0) baseMs else REF_START_MS
    /** The length of the quiet after a refusal, as this phone found it (0 = none yet), and when the newest quiet ends / ended. */
    var baseMs = 0L; private set
    var backAt = 0L; private set
    /** 1.1.15: you looked into it yourself (Amazon's check was open in the app's browser) - the list is asked again at once. */
    fun retryNow() { offUntil = 0L; badRow = 0; refusedOff = false; backAt = now() }
    /** Amazon refuses the list right now (its robot check stands between this phone and its quick look). */
    fun refusedNow(): Boolean = !on() && refusedOff
    /** The backstop: a product's page was opened right after the list said "no offer at all" for it. The page shows it for sale ->
     *  the list was wrong ([agrees] false); WRONG_AFTER such pages in a row switch the list off for a while, like unreadable answers.
     *  -> true when that happened now. */
    var wrong = 0L; private set
    var wrongRow = 0; private set
    fun pageChecked(agrees: Boolean): Boolean {
        if (agrees) { wrongRow = 0; return false }
        wrong++; wrongRow++; lastWhy = "the list showed no offer while the page showed one"
        if (wrongRow < WRONG_AFTER) return false
        wrongRow = 0; offN++
        offUntil = now() + minOf(OFF_MAX_MS, OFF_MS shl (offN - 1).coerceIn(0, 6))
        return true
    }
    fun save(): String = MiniJson.write(linkedMapOf<String, Any?>("offUntil" to offUntil, "offN" to offN, "good" to good, "bad" to bad, "refused" to refused, "why" to lastWhy, "refusedOff" to refusedOff, "refN" to refN, "refAt" to refAt, "base" to baseMs, "backAt" to backAt))
    fun text(): String = "Light looks (1.1.9: Amazon's list of all offers is asked first - small and quick; the product's page only when the list shows an offer you could buy): " +
        (if (on()) "ON" else if (refusedOff) "OFF for another ${(offUntil - now()) / 60_000 + 1} min - AMAZON REFUSES IT for this phone (its robot check: $lastWhy). 1.1.19: asked again when that is over (refusal $refN; this quiet ${baseMs / 60_000} min - twice as long when the next try is refused at once, half when the quick look then works that long; ${REF_START_MS / 60_000} min to ${REF_MAX_MS / 3_600_000L} h); every watched product's page is looked at meanwhile, as often as the data limit pays for"
            else "OFF for another ${(offUntil - now()) / 60_000 + 1} min (its answers could not be read: $lastWhy) - every look is the page look meanwhile") +
        "; answers read $good, not readable $bad" + (if (refused > 0) ", refused by Amazon $refused" else "") +
        (if (wrong > 0) ", the page showed an offer the list did not $wrong time(s)" else "") + (if (offN > 0) "; switched off ${offN}x in a row" else "")

    companion object {
        const val OFF_AFTER = 6
        const val WRONG_AFTER = 3
        const val OFF_MS = 10 * 60_000L
        const val OFF_MAX_MS = 2 * 3_600_000L
        // 1.1.19: the first quiet after a refusal; it finds its own length from there (1.1.20: central settings may set it, 5 min to 4 h)
        val REF_START_MS: Long get() = Central.num("list_quiet_min", 30, 5, 240) * 60_000L
        const val REF_MAX_MS = 24 * 3_600_000L     // ... up to a day
        const val REF_FORGET_MS = 48 * 3_600_000L  // no refusal for this long: the count starts anew
    }
}

/** 1.1.10 (the owner's phone, 2026-11-29: after two reports of a Hobbit restock the phone looked 5 times in 4 minutes instead of 30 - and
 *  the report could not say where the time went: it had Amazon's answer time, 0.9 s, and nothing else). What the app's OWN watching
 *  spends its time on, since it started: every step the engine takes is counted under one plain name. Only the app's own steps -
 *  nothing about any other app or what the phone does besides. */
class TimeSheet {
    private val ms = LinkedHashMap<String, Long>()
    private val n = LinkedHashMap<String, Long>()
    private val slow = LinkedHashMap<String, Long>()
    @Synchronized fun add(kind: String, took: Long) {
        val t = took.coerceIn(0, 6 * 3_600_000L)
        ms[kind] = (ms[kind] ?: 0L) + t; n[kind] = (n[kind] ?: 0L) + 1; if (t > (slow[kind] ?: 0L)) slow[kind] = t
    }
    @Synchronized fun total(kind: String) = ms[kind] ?: 0L
    @Synchronized fun text(): String {
        val all = ms.values.sum()
        if (all <= 0) return "What the app's watching spent its time on (1.1.10): nothing counted yet"
        fun d(v: Long) = if (v >= 120_000) "${v / 60_000} min" else String.format(java.util.Locale.US, "%.1f s", v / 1000.0)
        return "What the app's watching spent its time on since it started (1.1.10; only the app's own steps): " +
            ms.entries.sortedByDescending { it.value }.joinToString("; ") { (k, v) -> "$k ${v * 100 / all} % (${n[k]}x, ${d(v)} in all, the longest ${d(slow[k] ?: 0L)})" }
    }
}

/** How long the looks really take (the owner, 2026-11-28: "with look time measured in the diagnostics"). The newest KEEP of each kind. */
class LookTimes {
    private val by = LinkedHashMap<String, ArrayDeque<Pair<Long, Long>>>()
    @Synchronized fun add(kind: String, ms: Long, bytes: Long = 0) {
        val d = by.getOrPut(kind) { ArrayDeque() }
        d.addLast(ms.coerceIn(0, 600_000) to bytes.coerceAtLeast(0)); while (d.size > KEEP) d.removeFirst()
    }
    @Synchronized fun count(kind: String) = by[kind]?.size ?: 0
    @Synchronized fun middle(kind: String): Long? = by[kind]?.map { it.first }?.sorted()?.let { if (it.isEmpty()) null else it[it.size / 2] }
    @Synchronized fun text(): String {
        if (by.values.all { it.isEmpty() }) return "How long a look takes (1.1.9): none measured since the app started"
        fun sec(v: Long) = String.format(java.util.Locale.US, "%.1f s", v / 1000.0)
        return "How long a look takes (1.1.9; the newest $KEEP of each kind since the app started): " + by.filter { it.value.isNotEmpty() }.map { (k, d) ->
            val v = d.map { it.first }.sorted(); val b = d.map { it.second }.filter { it > 0 }
            "$k: ${v.size} looks, middle ${sec(v[v.size / 2])}, 9 of 10 under ${sec(v[minOf(v.size - 1, (v.size * 9) / 10)])}" +
                (if (b.isNotEmpty()) ", about ${b.sum() / b.size / 1024} KB of text each (before it is unpacked - less on the air)" else "")
        }.joinToString("; ")
    }
    companion object { const val KEEP = 200 }
}

/**
 * Your own linked phones take turns (owner, 2026-11-28: "the phones should share the load too ... maybe only for linked devices from
 * the same account? So my two mobile devices could share information since they would watch the same things, but not share with
 * other accounts"). Nothing is sent for this: each phone already knows which of your phones were heard lately (the link). Every
 * phone looks at each product once per round, as before - but at its OWN moment of the round: with two phones half a round apart,
 * with three a third. So a product is seen twice (three times) as often by your phones together, for the same work on each.
 * What one phone sees reaches the others at once on the sealed line between your devices.
 */
object Turns {
    /** This phone's place among the phones that are watching now: (index, how many). [others] = the other phones' device ids. */
    fun place(me: String, others: Collection<String>): Pair<Int, Int> {
        val all = (others.filter { it.isNotBlank() && it != me } + me).distinct().sorted()
        return all.indexOf(me).coerceAtLeast(0) to all.size
    }

    /** The moment of the round (0 until [roundMs]) at which THIS phone looks at product number [j] of [m]. */
    fun phase(j: Int, m: Int, index: Int, n: Int, roundMs: Long): Long {
        if (roundMs <= 0 || m <= 0) return 0
        val own = roundMs * j / m
        val shift = if (n > 1) roundMs * index / n else 0
        return (own + shift) % roundMs
    }

    /** When the product is due next: the first moment at its phase that is at least 0.6 of a round after its last look
     *  (a look out of turn - a tip, a tracker's alert - does not bring the next one right behind it). */
    fun due(lastLook: Long, roundMs: Long, phase: Long): Long {
        if (roundMs <= 0) return lastLook
        val from = lastLook + roundMs * 6 / 10
        val k = Math.floorDiv(from - phase + roundMs - 1, roundMs)
        return k * roundMs + phase
    }
}
