package com.restalker.mobile.core

/** 1.1.11 (owner, 2026-11-29: "the phones should have the ability to checkout and see all stores, not just amazon (though it is
 *  primary)"): the other stores the desktop watches and buys at - the same table as the desktop's (multibuy.py STORES), so the same
 *  pages count as the cart, the checkout and the sign-in on a phone. A link to any other site is only shown, never read or bought at.
 *  Pure: CoreTests. */
object Stores {
    class S(val key: String, val name: String, val host: String, val cart: String, val signin: String, val orders: String,
            checkout: String, signinRx: String,
            /** The checkout shows its steps (address, payment) before the Place order button (the desktop's steps_first). */
            val stepsFirst: Boolean,
            /** Which of the desktop's page parts reads and presses on this store's pages (assets/engine). */
            val part: String) {
        val origin: String get() = "https://www.$host"
        private val co = Regex(checkout, RegexOption.IGNORE_CASE)
        private val si = Regex(signinRx, RegexOption.IGNORE_CASE)
        fun isCheckout(u: String?): Boolean = u != null && co.containsMatchIn(u) && !THANKS.containsMatchIn(u)
        fun isSignin(u: String?): Boolean = u != null && si.containsMatchIn(u)
        /** The cart page itself (not the checkout that some stores keep under /cart...). */
        fun onCart(u: String?): Boolean {
            if (u == null) return false
            val path = u.replace(Regex("^https?://[^/]+"), "").replace(Regex("[?#].*"), "")
            return CART.containsMatchIn(path) && !isCheckout(u)
        }
        fun owns(h: String): Boolean = h == host || h.endsWith(".$host")
    }

    private val THANKS = Regex("thank|confirmation", RegexOption.IGNORE_CASE)
    private val CART = Regex("/cart", RegexOption.IGNORE_CASE)

    val ALL: List<S> = listOf(
        S("target", "Target", "target.com", "https://www.target.com/cart", "https://www.target.com/account", "https://www.target.com/orders",
            "target\\.com/(co-review|checkout|co-cart)", "target\\.com/(login|account/sign|co-login|gsp/login)|login\\.target\\.com", false, "store_content.js"),
        S("walmart", "Walmart", "walmart.com", "https://www.walmart.com/cart", "https://www.walmart.com/account/login", "https://www.walmart.com/orders",
            "walmart\\.com/checkout", "walmart\\.com/(account/login|account/signin|identity)", false, "store_content.js"),
        S("bestbuy", "Best Buy", "bestbuy.com", "https://www.bestbuy.com/cart", "https://www.bestbuy.com/identity/global/signin", "https://www.bestbuy.com/profile/ss/orders",
            "bestbuy\\.com/checkout/", "bestbuy\\.com/identity/", false, "bb_content.js"),
        S("gamestop", "GameStop", "gamestop.com", "https://www.gamestop.com/cart/", "https://www.gamestop.com/login/", "https://www.gamestop.com/account/order-history/",
            "gamestop\\.com/(mrt/)?(checkout|spcheckout)", "gamestop\\.com/(login|account/login|signin)", true, "store_content.js"),
    )

    fun byKey(k: String?): S? = ALL.firstOrNull { it.key == k }

    private fun hostOf(u: String?): String? {
        val m = Regex("^https://([^/?#:@\\s]+)(?:[:/?#]|$)").find(u ?: return null) ?: return null
        return m.groupValues[1].lowercase()
    }

    /** The store a link belongs to, by its address (never by the name written next to it). */
    fun ofUrl(u: String?): S? { val h = hostOf(u) ?: return null; return ALL.firstOrNull { it.owns(h) } }

    /** "Best Buy" / "bestbuy" / "BESTBUY" -> the store (for a sighting that names its store). */
    fun ofName(n: String?): S? {
        val k = (n ?: return null).lowercase().filter { it.isLetterOrDigit() }
        return ALL.firstOrNull { it.key == k }
    }

    /** May the app's own browser open this address? Amazon's and these stores' own sites only (their sign-in pages included). */
    fun allowedHost(h0: String?): Boolean {
        val h = (h0 ?: return false).lowercase()
        return h == "amazon.com" || h.endsWith(".amazon.com") || ALL.any { it.owns(h) }
    }

    /** The product's own number in that store's link, when the address carries it (the page says it too, once it is read). */
    fun sku(s: S, url: String?): String? {
        val u = url ?: return null
        val rx = when (s.key) {
            "bestbuy" -> listOf("[?&]skuId=(\\d{5,9})(?:&|#|$)", "/(\\d{6,9})\\.p(?:[?#]|$)")
            "target" -> listOf("/A-(\\d{5,12})(?:[/?#]|$)")
            "walmart" -> listOf("/ip/(?:[^/?#]+/)?(\\d{5,14})(?:[/?#]|$)")
            "gamestop" -> listOf("/(\\d{5,9})\\.html(?:[?#]|$)")
            else -> emptyList()
        }
        for (r in rx) Regex(r).find(u)?.let { return it.groupValues[1] }
        return null
    }

    /** One of a product's other-store links, as this phone uses it: which store, its page, and what was last seen there. */
    data class Link(val store: S, val url: String, val st: String, val price: Double?, val at: Long)

    /** The links of a product this phone can read and buy at: one per store (the first), https only, the store told by the address. */
    fun links(p: Product): List<Link> {
        val out = LinkedHashMap<String, Link>()
        for (o in p.others) {
            val u = o["u"].asStr()?.takeIf { it.startsWith("https://") && it.length <= 400 } ?: continue
            val s = ofUrl(u) ?: continue
            if (s.key in out) continue
            val a0 = o["at"].asDouble() ?: 0.0
            out[s.key] = Link(s, u, o["st"].asStr() ?: "", o["pr"].asDouble(), if (a0 in 1.0..1e11) (a0 * 1000).toLong() else a0.toLong())   // (the PC sends seconds)
        }
        return out.values.toList()
    }

    /** The product's row for that store with a new reading (the row keeps its link and its place; no row for that store -> unchanged). */
    fun seen(p: Product, key: String, st: String, price: Double?, at: Long): Product {
        var done = false
        val rows = p.others.map { o ->
            val s = ofUrl(o["u"].asStr())
            if (done || s == null || s.key != key) o
            else { done = true; LinkedHashMap(o).also { it["st"] = st; it["pr"] = price; it["at"] = at; if ((it["s"].asStr() ?: "").isBlank()) it["s"] = s.name } }
        }
        return if (done) p.copy(others = rows) else p
    }

    private fun flat(t: String) = t.lowercase().replace("'", "").replace("\u2019", "").replace(Regex("booster display"), "booster box")
        .replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()
    private val BOX = Regex("\\b(box|boxes|display|case)\\b|\\b(12|24|30|36)\\s*(ct\\s*)?(collector\\s*|play\\s*|set\\s*|draft\\s*)?(booster\\s*)?(packs|boosters)\\b")

    private val BOOSTERS = listOf("collector", "play", "set", "draft", "jumpstart")

    /** The product's KIND against a page's product name - the Amazon checkout's own rule (content.js rkShapeProblem): a box must say
     *  it is a box (and not a bundle / deck), a single pack must not be a box or a bundle, a bundle must say bundle. "" = fits. */
    fun shapeProblem(kind: String, title: String): String {
        val t = flat(title)
        if (t.isEmpty()) return "the product name on the page could not be read"
        when (kind) {
            "box" -> { if (!BOX.containsMatchIn(t)) return "the page does not say it is a box (\"${title.take(60)}\")"
                       if (Regex("\\b(commander deck|bundle)\\b").containsMatchIn(t)) return "the page shows a bundle / deck, not a box" }
            "pack" -> if (BOX.containsMatchIn(t) || Regex("\\b(bundle|deck)\\b").containsMatchIn(t)) return "the page shows a box / bundle, not a single pack"
            "bundle" -> if (!Regex("\\bbundle\\b").containsMatchIn(t)) return "the page does not say it is a bundle"
        }
        return ""
    }

    /** Why a store's page is NOT this product ("" = it is). The link is the anchor: it comes from the central list or from your own
     *  PC, and it carries the store's own number for the product - a page that shows ANOTHER number is another product. When the
     *  page shows the link's number, its name only has to be plausible (a third of the product's name words, and the right kind);
     *  when the numbers cannot be compared, the name must carry most of the product's name words (or the whole set name). */
    fun identityProblem(p: Product, s: S, url: String, title: String, pageSku: String?): String {
        val t = flat(title)
        if (t.isEmpty()) return "the product name on the page could not be read"
        val linkSku = sku(s, url)
        if (linkSku != null && pageSku != null && linkSku != pageSku) return "the page shows another product (its number $pageSku is not the link's $linkSku)"
        shapeProblem(p.kind, title).takeIf { it.isNotEmpty() }?.let { return it }
        // the KIND OF BOOSTER: a Collector Booster box and a Play Booster box of one set are different products at very different
        // prices - when the product's name says which booster it is, the page must say the same, and no other
        val nameFlat = flat(p.name)
        val mine = BOOSTERS.filter { Regex("\\b${it}s? boosters?\\b").containsMatchIn(nameFlat) }
        if (mine.isNotEmpty()) {
            for (b in mine) if (!Regex("\\b${b}s? boosters?\\b").containsMatchIn(t)) return "the page does not say ${b.replaceFirstChar { it.uppercase() }} Booster: \"${title.take(70)}\""
            BOOSTERS.firstOrNull { it !in mine && Regex("\\b${it}s? boosters?\\b").containsMatchIn(t) }?.let {
                return "the page shows a ${it.replaceFirstChar { c -> c.uppercase() }} Booster product, not this one: \"${title.take(70)}\"" }
        }
        // the set (when the product's row knows it): at least half of its name's words - a store may shorten a long set name, but a
        // page that names none of them is another set's product, whatever its number
        val setWords = Tokens.fromTitle(p.set).map { flat(it) }.filter { it.length >= 3 }.distinct()
        val setHave = setWords.count { it in t }
        if (setWords.isNotEmpty() && (setHave < 1 || setHave * 2 < setWords.size)) return "the page does not name this set (${p.set}): \"${title.take(70)}\""
        val toks = p.tokens.ifEmpty { Tokens.fromTitle(p.name) }.map { flat(it) }.filter { it.length >= 3 }.distinct()
        if (toks.isEmpty()) return ""
        val have = toks.count { it in t }
        val same = linkSku != null && pageSku != null
        val need = if (same) maxOf(1, (toks.size + 2) / 3) else minOf(toks.size, maxOf(2, (toks.size * 6 + 9) / 10))
        return if (have >= need) "" else "the page is \"${title.take(70)}\" - not this product's name"
    }
}
