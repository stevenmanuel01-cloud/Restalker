package com.restalker.mobile.core

/** 2.2 (owner: "a slider option for the bar to change the cap - this would be limited to $5 increments"): the cap's $5 steps and the
 *  bar's scale while the cap mark is dragged (pure: CoreTests). */
object CapStep {
    const val STEP = 5.0

    /** A dragged value -> the nearest $5 (at least $5). */
    fun snap(v: Double): Double = maxOf(STEP, Math.round(v / STEP) * STEP)

    /** + : the next $5 mark above (449.99 -> 450, 450 -> 455). */
    fun up(c: Double): Double = (Math.floor(c / STEP + 1e-9) + 1) * STEP

    /** - : the next $5 mark below, never under $5 (450.01 -> 450, 450 -> 445, 7 -> 5). */
    fun down(c: Double): Double = maxOf(STEP, (Math.ceil(c / STEP - 1e-9) - 1) * STEP)

    /** 2.8 (owner: "what value is used as the far right side of the gradient bar? it seems arbitrary, but should be related somehow to maybe
     *  the highest price available"): the bar ends at the HIGHEST price known for the product - the price now, every store's price, the
     *  TCG price and TCG's highest of the last 3 months [high], the cap and the MSRP - plus 10% room for the labels, on a $5 mark (at
     *  least $50). (2.2-2.7: 1.6 x the highest of the price now, the cap, the MSRP and the TCG price - room to drag the cap.) */
    const val ROOM = 1.10
    fun scale(now: Double?, cap: Double, msrp: Double?, tcg: Double?, high: Double? = null): Double {
        val m = top(now, cap, msrp, tcg, high)
        return maxOf(50.0, Math.ceil(m * ROOM / STEP) * STEP)
    }
    /** 2.10 (owner, 2026-11-18 12:22 PM: "The app slider bar still has overlapping information. Let's make the left side start around
     *  50% of whatever msrp price is for a product. Similarly, let's make the right side effectively double whatever the msrp price is
     *  (these numbers can be rounded to easier readability). This should zoom us in on the bar and help prevent overlap"): the bar runs
     *  from half the MSRP to twice the MSRP, rounded to an easy step ($5 / 10 / 25 / 50 / 100 by size). No MSRP: the same around the TCG
     *  price, else the cap, else the price now. A price outside it sits at that end (its label still says the real price).
     *  (2.8-2.9: $0 to the highest price seen + 10%.) */
    /** 1.0.2 (owner, 2026-11-19: "We should have some other way of showing the bar limit rather than just twice the msrp. Maybe instead
     *  it's approximately 25% more than the current highest listing?"): the bar runs from 75% of the lowest to 125% of the highest of the
     *  price now, the cap, the MSRP, the TCG price and the other stores' current listings [listings] - so the marks spread over the bar
     *  instead of bunching in a corner. Rounded to an easy step ($5 / 10 / 25 / 50 / 100 by how wide it is). */
    fun range(now: Double?, cap: Double, msrp: Double?, tcg: Double?, listings: List<Double> = emptyList()): Pair<Double, Double> {
        // 1.1.19 (the owner's Kamigawa box, 2026-12-14: a wrong $9,999 at one store made the bar run to $12,500 and bunched every
        // other mark in a corner): a price that is far out of the product's own range does not stretch the bar (PriceSense)
        val sane = PriceSense.sane(listOfNotNull(now) + listings, listOfNotNull(msrp, tcg))
        val vals = (listOf(cap, msrp, tcg) + sane).mapNotNull { v -> v?.takeIf { it.isFinite() && it > 0 && it < 100000 } }
        if (vals.isEmpty()) return 0.0 to 50.0
        val lo0 = vals.min() * 0.75; val hi0 = vals.max() * 1.25
        val w = hi0 - lo0
        val step = when { w < 60 -> 5.0; w < 150 -> 10.0; w < 400 -> 25.0; w < 1000 -> 50.0; else -> 100.0 }
        val lo = Math.floor(lo0 / step) * step
        val hi = maxOf(Math.ceil(hi0 / step) * step, lo + step)
        return lo to hi
    }

    /** The highest of them (what the bar's right end stands for). */
    fun top(now: Double?, cap: Double, msrp: Double?, tcg: Double?, high: Double? = null): Double =
        listOfNotNull(now, cap, msrp, tcg, high).filter { it.isFinite() && it > 0 && it < 100000 }.maxOrNull() ?: 0.0
    /** The highest price seen for [p] apart from its own listing: every store's last price and TCG's market prices of the last 3 months. */
    fun high(p: Product, tcgHist: List<Pair<Long, Double>>): Double? =
        PriceSense.sane(p.others.mapNotNull { it["pr"].asDouble() } + listOfNotNull(p.dPr), PriceSense.anchors(p) + tcgHist.map { it.second }).plus(tcgHist.map { it.second }).filter { it > 0 && it < 100000 }.maxOrNull()
}

/**
 * 1.1.19 (owner, 2026-12-14: "There is an incorrect price tag of $9,999 at walmart which has already been reported as wrong and should
 * not be affecting our metrics ... You have enough data points with other stores and restock events to know that a $10k price is
 * well out of the range ... devise a way to make sure this doesn't happen again"): ONE rule for every store, every product and
 * every price that comes in from another device. A price is OUT OF RANGE when it is more than TIMES the MIDDLE of everything else
 * that is known for that product - its MSRP, its TCG market price, the other stores' prices, the price your PC or the network
 * last saw (with only ONE other figure known: more than ALONE_TIMES that). Such a price is still shown where it was read (it IS what that store says), but it does not stretch the price
 * bar, is not shared with the other Restalkers, is not kept as "what the network saw", and nobody looks because of it.
 * With nothing else known for a product there is nothing to judge by: the price counts. Pure: CoreTests.
 */
object PriceSense {
    /** (1.1.20: central settings may set both - in tenths: 1.5 to 10 times, and 3 to 50 times) */
    val TIMES: Double get() = Central.num("price_out_x10", 30, 15, 100) / 10.0
    private fun ok(v: Double?) = v != null && v.isFinite() && v > 0 && v < 100000
    fun middle(v: List<Double>): Double? { val s = v.filter { ok(it) }.sorted(); return if (s.isEmpty()) null else if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }
    /** [price] against everything [else_] known for the product. */
    fun out(price: Double?, else_: List<Double>): Boolean {
        val m = middle(else_) ?: return false
        // (one other figure alone is thin ground - a low cap, an old price: then only a price ALONE_TIMES over it is out of range)
        return ok(price) && price!! > m * (if (else_.count { ok(it) } >= 2) TIMES else ALONE_TIMES)
    }
    val ALONE_TIMES: Double get() = Central.num("price_alone_x10", 100, 30, 500) / 10.0
    /** Of [prices], the ones in range - each judged against [anchors] and the other prices. */
    fun sane(prices: List<Double>, anchors: List<Double>): List<Double> =
        prices.filterIndexed { i, x -> ok(x) && !out(x, anchors + prices.filterIndexed { j, _ -> j != i }) }
    /** What is known for [p] apart from any one store's price. */
    fun anchors(p: Product): List<Double> = listOfNotNull(p.msrp, p.tcg).filter { ok(it) }      // (not your cap: that is your wish, not a price anybody asked)
    /** Everything known for [p] ([besides]: that store's own row is left out). */
    fun known(p: Product, besides: String? = null): List<Double> = anchors(p) + listOfNotNull(p.price, p.dPr, p.nPr).filter { ok(it) } +
        p.others.filter { besides == null || Stores.ofUrl(it["u"].asStr())?.key != besides }.mapNotNull { it["pr"].asDouble() }.filter { ok(it) }
    fun outFor(p: Product, price: Double?, besides: String? = null): Boolean = out(price, known(p, besides))
}
