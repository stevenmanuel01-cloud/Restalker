package com.restalker.mobile.core

/** 1.1.11: one checkout at Target, Walmart, Best Buy or GameStop in the app's own browser - a port of the desktop's driver for those
 *  stores (multibuy.py Worker._try, itself a mirror of buyer_engine/store_engine.js campaign()). The page work (reading a page,
 *  pressing ONE named button) is the desktop's own page part, unchanged (assets/engine/store_content.js and bb_content.js); every money
 *  check below is the desktop's, line for line:
 *   - the product page must be this product, in stock, at or under the cap;
 *   - the cart must hold this product only, once, at or under the cap, and be shipped (store pickup is never chosen);
 *   - the checkout must show this product once, an item price at or under the cap, tax of at most 12 % of item + shipping, extra
 *     fees of at most $6, shipping of at most $20, and a Place order button whose amount is the total;
 *   - a human / security check or a sign-in is never answered: the checkout stops and you are told.
 *  What a phone does differently: it has ONE browser (no shared-cart turns between browsers); it never keeps or types a card
 *  security code (a store that asks for it gets you, not the app); it does not wait at a sign-in (it stops and tells you); and when
 *  Place order was pressed and no answer came back, the order counts as "may have been placed" (never as "not placed").
 *  Pure: CoreTests. */
class StoreRun(private val page: Page, private val clock: Clock, private val s: Stores.S, private val step: (String) -> Unit = {}) {
    class Job(val url: String, val cap: Double, val name: String,
              /** Why the page's product name is not this product ("" = it is) - the engine's check (Stores / the product's kind and set). */
              val identity: (title: String, sku: String?) -> String)

    /** kind: bought | unclear | failed (the store said the order was not placed) | check | signin | needyou | soldout | overcap |
     *  identity | cart | page | other | cancelled. submitted = Place order was pressed (or may have been). */
    class Result(val kind: String, val reason: String, val order: String? = null, val paid: Double? = null, val submitted: Boolean = false,
                 val fees: Map<String, Any?>? = null) {
        val bought: Boolean get() = kind == "bought"
    }

    private class Stop(val kind: String, val reason: String) : Exception(reason)

    private fun now() = clock.now()
    private fun truthy(v: Any?): Boolean = when (v) {
        null -> false; is Boolean -> v; is Number -> v.toDouble() != 0.0; is String -> v.isNotEmpty(); is Collection<*> -> v.isNotEmpty(); is Map<*, *> -> v.isNotEmpty(); else -> true }
    private val none = mapOf<String, Any?>("ok" to false, "error" to "the page did not answer in time")
    private val lost = mapOf<String, Any?>("ok" to false, "lost" to true, "error" to "the page moved on")
    /** A question that only READS: asked again until an answer comes (a page that is still arriving answers late). */
    private fun ask(msg: Map<String, Any?>, secs: Int): Map<String, Any?> = try { page.ask(msg, secs * 1000L) } catch (e: Exception) { null } ?: none
    /** A request that PRESSES something: sent exactly once. No answer = the page moved on (the press may have happened). */
    private fun press(msg: Map<String, Any?>, secs: Int): Map<String, Any?> = try { page.askOnce(msg, secs * 1000L) } catch (e: Exception) { null } ?: lost
    private fun url(): String = (try { page.ask(mapOf("bb" to "ping"), 2_000) } catch (e: Exception) { null })?.get("url").asStr() ?: page.url()
    private fun kindOf(check: String) = if (check.contains("sign in", true)) "signin" else "check"
    private fun check(m: Map<String, Any?>) { m["check"].asStr()?.takeIf { it.isNotBlank() }?.let { throw Stop(kindOf(it), it) } }
    private fun money(v: Double) = String.format(java.util.Locale.US, "%.2f", v)

    /** Waits until the page's address fits; with startMs, gives up early when the page does not move at all. */
    private fun waitUrl(pred: (String) -> Boolean, ms: Long, startMs: Long = 0): String? {
        val u0 = url(); val t0 = now(); var moved = false
        while (now() - t0 < ms) {
            val u = url()
            if (u != u0) moved = true
            if (pred(u)) return u
            if (startMs > 0 && !moved && now() - t0 > startMs) return null
            clock.sleep(150)
        }
        return null
    }

    /** [stillWanted]: the product is still set to buy and not ordered. [beforePlace] is called once, right before Place order would be
     *  pressed, with the item price the checkout shows: null = press it (the engine has written its one-order lock down), else why not
     *  (nothing is pressed). */
    fun run(job: Job, stillWanted: () -> Boolean, beforePlace: (Double) -> String?): Result {
        val want = LinkedHashMap<String, Any?>()
        want["sku"] = Stores.sku(s, job.url); want["tokens"] = emptyList<String>(); want["forbid"] = emptyList<String>(); want["name"] = job.name
        val cap = job.cap
        var cartMine = false; var submitted = false
        var base: Double? = null; var fees: Map<String, Any?>? = null
        try {
            if (!stillWanted()) throw Stop("cancelled", "not set to buy any more")
            // 1) the product page
            step("opening the product page")
            if (!page.open(job.url, 25_000)) throw Stop("page", "the product page did not open")
            val info = ask(mapOf("bb" to "pdp", "want" to want, "ship" to true, "wait" to 10_000), 25)
            check(info)
            if (info["ok"] != true) throw Stop("page", "product page: " + (info["error"].asStr() ?: "unreadable"))
            val title = (info["title"].asStr() ?: "").trim()
            if (title.isEmpty() && !truthy(info["inStock"])) throw Stop("page", "the product page was not drawn yet")
            val price = info["price"].asDouble()
            step("product page read (${title.take(60)} - " + (price?.let { "\$${money(it)}" } ?: "its price is not shown; the cart and the checkout must show it at or under the cap, or nothing is ordered") + ")")
            val pageSku = info["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            job.identity(title, pageSku).takeIf { it.isNotEmpty() }?.let { throw Stop("identity", it) }
            if (pageSku != null) want["sku"] = pageSku
            info["skuAlt"].asList().takeIf { it.isNotEmpty() }?.let { want["skuAlt"] = it }
            // (the desktop's rule for a link that is trusted: the cart and the checkout are matched by the page's own number, and by
            //  the first words of the page's own product name where a line shows no number)
            want["tokens"] = Regex("[a-z0-9]{3,}").findAll(title.lowercase().replace(Regex("[™®©]"), "")).map { it.value }
                .filter { it !in NOISE }.distinct().take(4).toList()
            if (truthy(info["soldOut"])) throw Stop("soldout", "the store shows " + (info["button"].asStr() ?: "sold out"))
            if (price != null && price > cap + 0.001) throw Stop("overcap", "price \$${money(price)} is over the cap \$${money(cap)}")
            if (!truthy(info["inStock"]) && !truthy(info["inCart"])) throw Stop("soldout", "no Add to cart button (" + (info["button"].asStr() ?: "none") + ")")
            // 2) the cart
            cartMine = true
            var viaBuyNow = false
            if (truthy(info["buyNow"]) && s.key != "target") {            // (Target's Buy now is a pop-up, not a way to the checkout)
                step("pressing Buy now (straight to the checkout)")
                val bn = press(mapOf("bb" to "buynow"), 8)
                check(bn)
                val u = if (bn["ok"] == true || bn["lost"] == true) waitUrl({ s.isCheckout(it) || s.isSignin(it) || s.onCart(it) }, 15_000, 3_000) else null
                if (u != null && s.isSignin(u)) throw Stop("signin", "${s.name} wants you to sign in again before checking out")
                if (u != null && s.isCheckout(u)) viaBuyNow = true
                else if (u == null || !s.onCart(u)) step("Buy now did not open the checkout - using Add to cart")
            }
            if (!viaBuyNow) {
                if (!s.onCart(url())) {
                    if (!(truthy(info["inCart"]) && !truthy(info["inStock"]))) {
                        step("pressing Add to Cart")
                        // 1.1.14 (the owner's phone, 2026-12-03: GameStop's Add to Cart was waited for 90 s, twice): the long wait is for
                        // a store that puts buyers in a QUEUE (Target, Walmart); elsewhere the cart is looked at after 20 s at most
                        val queue = s.key == "target" || s.key == "walmart"
                        val a = press(mapOf("bb" to "add", "maxQueueMs" to (if (queue) 60_000 else 0)), if (queue) 90 else 20)
                        check(a)
                        if (truthy(a["soldOut"])) throw Stop("soldout", "sold out while adding to the cart")
                        if (a["ok"] != true && a["lost"] != true && !Regex("did not answer|in time|no confirmation").containsMatchIn(a["error"].asStr() ?: ""))
                            throw Stop("page", "Add to Cart: " + (a["error"].asStr() ?: "no confirmation"))
                        clock.sleep(500)
                    }
                    step("cart")
                    page.open(s.cart, 25_000)
                }
                var c = ask(mapOf("bb" to "cart", "want" to want), 15)
                check(c)
                var tgt = c["target"].asMap()
                val mine = c["items"].asList().mapNotNull { it.asMap() }.count { it["mine"] == true }
                if (tgt == null && mine > 1) {
                    // the product is in the cart once per seller (Walmart): the lines over the cap go, the cheapest within it stays - the
                    // page part does it only when every line has this item's number and a price that was read (nothing is touched otherwise)
                    val r = press(mapOf("bb" to "removeover", "want" to want, "cap" to cap), 30)
                    if (r["ok"] != true) throw Stop("cart", "the product is in the cart $mine times and could not be made one (" +
                        (r["reason"].asStr() ?: r["error"].asStr() ?: "no answer") + ")")
                    step("the product was in the cart from $mine sellers - kept the one within the cap")
                    clock.sleep(1_500)
                    c = ask(mapOf("bb" to "cart", "want" to want), 10); tgt = c["target"].asMap()
                }
                val count = c["count"].asLong() ?: 0L
                step("cart read ($count item(s))")
                if (tgt == null) {
                    // 1.1.14: with what WAS there, so the report shows why it did not count as this product (its name / number as the
                    // cart shows it, against what was looked for)
                    val there = c["items"].asList().mapNotNull { it.asMap() }.take(2).joinToString("; ") { i ->
                        "\"" + (i["name"].asStr() ?: i["title"].asStr() ?: "?").take(50) + "\"" + (i["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }?.let { " no. $it" } ?: "") }
                    throw Stop("page", "the product is not in the cart ($count item(s) there" + (if (there.isBlank()) "" else ": $there") +
                        "; looked for no. ${want["sku"] ?: "?"}, words ${(want["tokens"] as? List<*>)?.joinToString("/") ?: ""})")
                }
                if (count != 1L) throw Stop("cart", "the cart has $count different items - only this product may be in it")
                var t: Map<String, Any?> = tgt
                for (i in 0 until 3) {
                    if (!truthy(t["qty"]) || t["qty"].asLong() == 1L) break
                    press(mapOf("bb" to "qty1", "want" to want), 12)
                    clock.sleep(1_500)
                    c = ask(mapOf("bb" to "cart", "want" to want), 10)
                    t = c["target"].asMap() ?: emptyMap()
                }
                if (truthy(t["qty"]) && t["qty"].asLong() != 1L) throw Stop("cart", "the quantity in the cart is not 1")
                t["price"].asDouble()?.let { if (it > cap + 0.001) throw Stop("overcap", "the cart price \$${money(it)} is over the cap \$${money(cap)}") }
                val sh = press(mapOf("bb" to "ship", "want" to want, "allowPickup" to false), 10)
                if (sh["ok"] != true) throw Stop("cart", sh["error"].asStr() ?: "could not choose shipping")
                step("going to the checkout")
                val tc = press(mapOf("bb" to "tocheckout"), 12)
                check(tc)
                if (tc["ok"] != true && tc["lost"] != true) throw Stop("page", tc["error"].asStr() ?: "no Checkout button")
                var u: String? = null
                val tEnd = now() + 25_000
                while (now() < tEnd) {
                    val pz = try { page.ask(mapOf("bb" to "ping", "check" to true), 2_000) } catch (e: Exception) { null }
                    val cur = pz?.get("url").asStr() ?: page.url()
                    if (s.isCheckout(cur)) { u = cur; break }
                    if (s.isSignin(cur)) throw Stop("signin", "${s.name} wants you to sign in again before checking out")
                    if (pz != null) check(pz)
                    clock.sleep(300)
                }
                if (u == null) {
                    check(ask(mapOf("bb" to "cart", "want" to want), 5))
                    throw Stop("page", "the checkout page did not open")
                }
            }
            // 3) the checkout
            step("checkout page" + if (viaBuyNow) " (Buy now)" else "")
            if (s.key != "bestbuy") press(mapOf("bb" to "dismiss"), 15)
            var k = ask(mapOf("bb" to "checkout", "want" to want), 25)
            check(k)
            for (i in 0 until 4) {
                if (!(k["ok"] == true && (!truthy(k["place"]) || s.stepsFirst)) || s.key == "bestbuy") break
                val adv = press(mapOf("bb" to "advance"), 15)             // (a "Continue" / "Review order" step: never places an order)
                if (adv["ok"] != true || truthy(adv["ready"])) break
                clock.sleep(3_000)
                k = ask(mapOf("bb" to "checkout", "want" to want), 25)
                check(k)
            }
            if (truthy(k["pickup"])) {
                press(mapOf("bb" to "ship", "want" to want, "allowPickup" to false), 10)
                clock.sleep(2_000)
                k = ask(mapOf("bb" to "checkout", "want" to want), 25)
                check(k)
                if (truthy(k["pickup"])) throw Stop("page", "the checkout stays on store pickup (never allowed)")
            }
            val placeAmount = k["placeAmount"].asDouble()
            val total = k["total"].asDouble() ?: placeAmount
            base = k["base"].asDouble()
            val tax = k["tax"].asDouble(); val ship = k["shipping"].asDouble(); val extra = k["fees"].asDouble()
            fees = linkedMapOf("base" to base, "tax" to tax, "shipping" to ship, "fees" to extra, "total" to total)
            step("checkout read (item \$${base ?: "?"}, tax \$${tax ?: "?"}, shipping \$${ship ?: "?"}, total \$${total ?: "?"})")
            if (placeAmount != null && total != null && Math.abs(placeAmount - total) > 0.011) throw Stop("page", "the Place order button and the total differ")
            val problems = k["problems"].asList().mapNotNull { it?.toString() }.filter { it.isNotBlank() }
            if (problems.isNotEmpty()) throw Stop("needyou", problems.joinToString("; "))
            if (!truthy(k["identity"])) throw Stop("identity", "the checkout page does not show this product")
            if (!truthy(k["qtyOne"])) throw Stop("cart", "the checkout does not show exactly one item")
            val b = base ?: throw Stop("page", "the item price is not readable on the checkout page")
            if (b > cap + 0.001) throw Stop("overcap", "checkout item price \$${money(b)} is over the cap \$${money(cap)}")
            if (tax != null && tax > (b + (ship ?: 0.0)) * TAX_SHARE + 0.01) throw Stop("needyou", "tax \$${money(tax)} is more than ${(TAX_SHARE * 100).toInt()} % of item + shipping")
            if (extra != null && extra > FEES_MAX) throw Stop("needyou", "extra fees (\$${money(extra)})")
            if ((ship ?: 0.0) > SHIP_MAX) throw Stop("needyou", "shipping \$${money(ship ?: 0.0)} is over \$${SHIP_MAX.toInt()}")
            if (truthy(k["cvv"]) && !truthy(k["cvvFilled"]))
                throw Stop("needyou", "${s.name} asks for the card's security code - the app never keeps or types it. Finish this order yourself in the app's browser")
            if (!truthy(k["place"])) throw Stop("page", "no Place order button on the checkout page")
            // 4) Place order - the engine's one-order lock is written down first
            beforePlace(b)?.let { throw Stop("other", it) }
            submitted = true
            step("Place order pressed - waiting for the store's confirmation")
            val pl = press(mapOf("bb" to "place"), 8)
            if (pl["ok"] != true && pl["lost"] != true) {
                submitted = false                        // (the page part said the button was missing or greyed out: nothing was pressed)
                throw Stop("failed", "ORDER NOT PLACED - " + (pl["error"].asStr() ?: "Place order could not be pressed"))
            }
            val end = now() + CONFIRM_WAIT_MS
            var conf: Map<String, Any?>? = null
            while (now() < end) {
                clock.sleep(250)
                val r = try { page.ask(mapOf("bb" to "confirm"), 4_000) } catch (e: Exception) { null }
                if (r == null || r["ok"] != true) continue
                if (truthy(r["failed"])) { conf = r; break }
                if (r["cvv"] == true) { conf = mapOf("unclear" to "${s.name} asked for the card's security code after Place order"); break }
                if (r["placed"] == true && truthy(r["order"])) { conf = r; break }
                if (r["placed"] == true) conf = r
            }
            val cf = conf
            if (cf != null && truthy(cf["failed"])) { submitted = false; throw Stop("failed", "ORDER NOT PLACED - " + cf["failed"].toString().take(160)) }
            if (cf != null && cf["placed"] == true) return Result("bought", "", cf["order"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }, b, true, fees)
            return Result("unclear", cf?.get("unclear").asStr() ?: "${s.name} did not confirm the order within ${CONFIRM_WAIT_MS / 1000} s after Place order", null, b, true, fees)
        } catch (st: Stop) {
            // nothing was ordered: this item leaves the cart again (a line left there would stop every later checkout at this store:
            // "only this product may be in the cart"). Not at a sign-in or a check - the page is not the cart's then.
            if (cartMine && !submitted && st.kind !in KEEP_CART) try {
                if (!s.onCart(url())) page.open(s.cart, 25_000)
                for (i in 0 until 3) {
                    val c = ask(mapOf("bb" to "cart", "want" to want), 8)
                    if (c["ok"] != true || c["items"].asList().mapNotNull { it.asMap() }.none { it["mine"] == true }) break
                    press(mapOf("bb" to "remove", "want" to want), 12)
                    clock.sleep(1_000)
                }
            } catch (e: Exception) { }
            return Result(st.kind, st.reason, null, base, submitted, fees)
        }
    }

    /** A LOOK at the product's page at this store (no button is pressed, nothing is added): what it shows. */
    class Look(val state: String,            // "in" | "over" | "out" | "check" | "signin" | "wrong" | "unread"
               val price: Double?, val text: String, val title: String = "")

    fun look(url: String, cap: Double, identity: (title: String, sku: String?) -> String): Look {
        // 1.1.12 (the owner's phone, 2026-12-03: Best Buy "not read" on 14 of 19 looks and Target on 10 of 17 - "the page did not
        // answer in time" - while Walmart and GameStop were read; a phone with the screen off and the battery saver on needs 10-20 s
        // for a page, and each page that is given up costs its 1-2 MB for nothing): the page gets up to 20 s to exist and the part up
        // to 14 s for the product to be drawn. Neither is a fixed wait - each ends the moment the page has what is asked for.
        if (!page.open(url, 20_000)) return Look("unread", null, "the page did not open")
        // (no "ship": choosing Shipping is a press - a look only reads)
        val info = ask(mapOf("bb" to "pdp", "want" to mapOf("sku" to Stores.sku(s, url), "tokens" to emptyList<String>(), "forbid" to emptyList<String>()), "wait" to 14_000, "settle" to 2_500), 20)
        info["check"].asStr()?.takeIf { it.isNotBlank() }?.let { return Look(kindOf(it), null, it) }
        if (info["ok"] != true) return Look("unread", null, "product page: " + (info["error"].asStr() ?: "unreadable"))
        val title = (info["title"].asStr() ?: "").trim()
        if (title.isEmpty()) return Look("unread", null, "the product page was not drawn yet")
        val sku = info["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
        identity(title, sku).takeIf { it.isNotEmpty() }?.let { return Look("wrong", null, it, title) }
        val price = info["price"].asDouble()
        val words = info["button"].asStr() ?: ""
        if (truthy(info["storeOnly"]) && !truthy(info["ships"])) return Look("out", price, "in store only - it cannot be shipped (never bought for pickup)", title)
        if (truthy(info["soldOut"]) || !truthy(info["inStock"])) return Look("out", price, if (words.isBlank()) "no Add to cart button" else "the store shows \"$words\"", title)
        if (price != null && cap > 0 && price > cap + 0.001) return Look("over", price, "for sale at \$${money(price)} - over your cap (\$${money(cap)})", title)
        return Look("in", price, "in stock" + (price?.let { " at \$${money(it)}" } ?: " (the price is not shown)"), title)
    }

    companion object {
        const val TAX_SHARE = 0.12
        const val FEES_MAX = 6.0
        const val SHIP_MAX = 20.0
        const val CONFIRM_WAIT_MS = 90_000L
        private val NOISE = setOf("the", "and", "for", "with", "new", "pack", "black", "white", "size", "count")
        private val KEEP_CART = setOf("signin", "check", "unclear", "cancelled")
    }
}
