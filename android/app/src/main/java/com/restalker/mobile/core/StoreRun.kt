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
              val identity: (title: String, sku: String?) -> String,
              /** 1.1.15: other numbers this store knows the product by (GameStop: its cart shows another number than its link). */
              val skuAlt: List<String> = emptyList(),
              /** 1.1.15: the price the store's quick check gave (a page that shows none is then still checked BEFORE adding). */
              val knownPrice: Double? = null,
              /** 1.1.15: cart lines ("sku" / "title") an earlier checkout of THIS app added and could not take out again. */
              val left: List<Map<String, String>> = emptyList(),
              /** 1.1.18: this store's Buy now led nowhere the last times here - Add to cart is pressed straight away. */
              val skipBuyNow: Boolean = false)
    /** 1.1.18: what Buy now did in this run: true = it opened the checkout, false = it was pressed and led nowhere, null = not pressed. */
    @Volatile var buyNowLed: Boolean? = null

    /** kind: bought | unclear | failed (the store said the order was not placed) | check | signin | needyou | soldout | overcap |
     *  identity | cart | page | other | cancelled. submitted = Place order was pressed (or may have been). */
    class Result(val kind: String, val reason: String, val order: String? = null, val paid: Double? = null, val submitted: Boolean = false,
                 val fees: Map<String, Any?>? = null,
                 /** 1.1.15: lines this checkout added and could NOT take out again (the next checkout at this store does), and the
                  *  earlier leftovers it did take out; [cartRead] = the cart was read at all (the leftover list may be trusted). */
                 val left: List<Map<String, String>> = emptyList(), val cleared: List<String> = emptyList(), val cartRead: Boolean = false) {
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

    // ---- 1.1.15: the cart's lines
    private fun lineKey(l: Map<String, Any?>): String = (l["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }?.let { "#$it" }
        ?: ("t:" + (l["title"].asStr() ?: "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()))
    private fun lineName(l: Map<String, Any?>): String = "\"" + (l["title"].asStr() ?: "?").take(50) + "\"" +
        (l["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }?.let { " no. $it" } ?: "")
    /** What the page part needs to find exactly THIS line again (its own number; without one, the words of its own name). */
    private fun wantOf(l: Map<String, Any?>): Map<String, Any?> {
        val sku = l["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
        val words = Regex("[a-z0-9]{3,}").findAll((l["title"].asStr() ?: "").lowercase()).map { it.value }.distinct().take(8).toList()
        return mapOf("sku" to sku, "skuAlt" to emptyList<String>(), "tokens" to (if (sku != null) emptyList() else words), "forbid" to emptyList<String>())
    }
    private fun leftOf(l: Map<String, Any?>): Map<String, String> = mapOf("sku" to (l["sku"]?.toString()?.takeIf { it != "null" } ?: ""), "title" to (l["title"].asStr() ?: "").take(120))
    private fun isLeft(l: Map<String, Any?>, left: List<Map<String, String>>): Boolean {
        val sku = l["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }; val t = (l["title"].asStr() ?: "").take(120)
        fun words(x: String) = Regex("[a-z0-9]{3,}").findAll(x.lowercase().replace(Regex("[\u2122\u00ae\u00a9]"), "")).map { it.value }.filter { it !in NOISE }.distinct().take(5).toList()
        return left.any { x ->
            val nums = (x["sku"] ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            when {
                sku != null && sku in nums -> true
                // (written down without having seen the cart: the line that carries the product's own name)
                x["maybe"] == "1" -> words(x["title"] ?: "").let { w -> w.size >= 3 && w.all { it in t.lowercase() } }
                else -> nums.isEmpty() && sku == null && t.isNotBlank() && x["title"] == t
            }
        }
    }
    private fun lines(c: Map<String, Any?>): List<Map<String, Any?>> = c["items"].asList().mapNotNull { it.asMap() }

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
        if (job.skuAlt.isNotEmpty()) want["skuAlt"] = job.skuAlt.distinct()
        val cap = job.cap
        var cartMine = false; var submitted = false
        var base: Double? = null; var fees: Map<String, Any?>? = null
        // 1.1.15 - cart safety (owner, 2026-12-04: "the gamestop checkout had 3 hobbit bundles and 5 star trek bundles in it"; each try
        // had added one more, and none was taken out again because GameStop's cart shows another number than its link):
        //  a) Add to cart is pressed ONCE, and only when the page does not show the product in the cart already;
        //  b) a line an earlier checkout of this app added and could not take out again (job.left) is taken out first;
        //  c) the product's line is known by every number the store uses for it - and a cart with ONE line that carries this
        //     product's own name IS this product (its number is learnt);
        //  d) another item of YOURS in the cart: nothing is ordered (the checkout would order it too) and nothing of yours is ever
        //     touched - you are told;
        //  e) afterwards only what THIS checkout added is taken out again. What cannot be taken out now (a sign-in, a check, a cart
        //     that does not answer) is written down, and the next checkout at this store takes it out before it goes on.
        var wasThere = false                                 // the product was in the cart before this checkout (not ours to take out)
        var addPressed = false
        var soleOther: String? = null                        // the one line that stood in the cart after our Add to cart and is another product
        var pageTitle = job.name
        var cartRead = false
        val cleared = ArrayList<String>()
        val leftNow = ArrayList<Map<String, String>>()
        try {
            if (!stillWanted()) throw Stop("cancelled", "not set to buy any more")
            // 1) the product page
            // 1.1.18 (read on the real store from a test phone, 2026-12-13: Best Buy refuses its product pages to an app's browser
            // every time - as what the device is, as a PC, and as a small request; its own add-to-cart request answered 200 with
            // the product in the cart): at Best Buy the checkout starts with that request - the three page tries before it cost
            // up to 75 s. The product page is still the way when the request cannot be made or is not answered.
            val reqNum = (listOfNotNull(want["sku"]?.toString()) + job.skuAlt).firstOrNull { Regex("[0-9]{5,9}").matches(it) }
            val reqFirst = s.key == "bestbuy" && reqNum != null && job.knownPrice != null && job.knownPrice <= cap + 0.001
            var info: Map<String, Any?> = emptyMap()
            if (!reqFirst) {
            step("opening the product page")
            if (!page.open(job.url, 25_000)) throw Stop("page", "the product page did not open")
            info = ask(mapOf("bb" to "pdp", "want" to want, "ship" to true, "wait" to 10_000), 25)
            // 1.1.15: a page the browser could not LOAD ("Webpage not available" - Best Buy cuts about every second connection) is not
            // the store's answer: it is opened again at once, twice at most (the PC's driver does the same)
            for (i in 0 until (if (reqFirst) 0 else 2)) {
                if (info["ok"] == true || truthy(info["check"])) break
                if (!Regex("Webpage not available|chrome-error", RegexOption.IGNORE_CASE).containsMatchIn(try { page.facts() } catch (e: Exception) { "" })) break
                step("the page did not load (the connection was cut) - opening it again")
                if (!page.open(job.url, 25_000)) break
                info = ask(mapOf("bb" to "pdp", "want" to want, "ship" to true, "wait" to 10_000), 25)
            }
            }
            // 1.1.15 (read on a test phone against the real store, 2026-12-06: Best Buy cuts the connection of its PRODUCT pages
            // ("Webpage not available" - on this phone about every second one, and on the PC's browsers too) while its cart page
            // and its own small requests answer). When the product page cannot be loaded at all, the product is put into the
            // cart with Best Buy's own add-to-cart request - what its Add to Cart button sends - once; only for the link's own
            // number, and only when Best Buy's quick check gave a price at or under the cap. Everything after it is the same
            // checkout: the cart must show this product (its number AND its name), once, at or under the cap.
            var byRequest = false
            if (info["ok"] != true && !truthy(info["check"]) && s.key == "bestbuy") {
                val num = (listOfNotNull(want["sku"]?.toString()) + job.skuAlt).firstOrNull { Regex("[0-9]{5,9}").matches(it) }
                val kp = job.knownPrice
                if (num != null && kp != null && kp <= cap + 0.001) {
                    step(if (reqFirst) "adding it with Best Buy's own add-to-cart request" else "the product page does not load (the connection is cut) - adding it with Best Buy's own add-to-cart request")
                    val r0 = try { page.postJson("https://www.bestbuy.com/robots.txt", "https://www.bestbuy.com/cart/api/v1/addToCart", "{\"items\":[{\"skuId\":\"$num\"}]}") } catch (e: Exception) { null }
                    if (r0 == null && reqFirst) {
                        // (the request was not answered: the product's page, as until 1.1.17)
                        step("Best Buy's add-to-cart request got no answer - opening the product page instead")
                        if (!page.open(job.url, 25_000)) throw Stop("page", "Best Buy's add-to-cart request got no answer and the product page did not open")
                        info = ask(mapOf("bb" to "pdp", "want" to want, "ship" to true, "wait" to 10_000), 25)
                    }
                    val r = r0 ?: if (info["ok"] == true || truthy(info["check"])) null else throw Stop("page", "the product page did not load, and Best Buy's add-to-cart request got no answer")
                    if (r != null) {
                    if (r.first !in 200..299) {
                        val msg = Regex("\"message\"\\s*:\\s*\"([^\"]{0,140})").find(r.second)?.groupValues?.get(1) ?: "it answered ${r.first}"
                        throw Stop(if (Regex("unavailable|not sellable|sold out|out of stock", RegexOption.IGNORE_CASE).containsMatchIn(r.second)) "soldout" else "page", "Best Buy did not add it: $msg")
                    }
                    byRequest = true; addPressed = true
                    want["sku"] = num
                    want["tokens"] = Regex("[a-z0-9]{3,}").findAll(job.name.lowercase().replace(Regex("[\u2122\u00ae\u00a9]"), "")).map { it.value }.filter { it !in NOISE }.distinct().take(4).toList()
                    // 1.1.18: what Best Buy itself says it put into the cart (its answer names the product number, how many, the
                    // price) is read: it must be THIS number, and its price must not be over the cap - before any page is opened
                    if (r.first in 200..299) {
                        val line = Regex("\\{[^{}]*\"skuId\"\\s*:\\s*\"$num\"[^{}]*").find(r.second)?.value
                        val added = line?.let { Regex("\"price\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)").find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
                        if (added != null && added > cap + 0.001) { cartMine = true; throw Stop("overcap", "Best Buy put it into the cart at \$${money(added)} - over the cap \$${money(cap)}") }
                        if (line != null) step("Best Buy's own answer: product $num is in the cart" + (added?.let { " at \$${money(it)}" } ?: ""))
                        // (one item in the cart, and it is this product, one piece: the one line the cart page shows is it - also when
                        //  the page shows that line without a name or a number, as read on the real store on 2026-12-13)
                        val inCart = Regex("\"cartCount\"\\s*:\\s*([0-9]+)").find(r.second)?.groupValues?.get(1)?.toIntOrNull()
                        val qty = line?.let { Regex("\"quantity\"\\s*:\\s*([0-9]+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                        if (line != null && inCart == 1 && qty == 1) { want["sole"] = true; if (added != null) want["solePrice"] = added }
                    }
                    }
                }
            }
            if (!byRequest) {
                check(info)
                if (info["ok"] != true) throw Stop("page", "product page: " + (info["error"].asStr() ?: "unreadable"))
                val title = (info["title"].asStr() ?: "").trim()
                if (title.isNotEmpty()) pageTitle = title
                if (title.isEmpty() && !truthy(info["inStock"])) throw Stop("page", "the product page was not drawn yet")
                val price = info["price"].asDouble()
                step("product page read (${title.take(60)} - " + (price?.let { "\$${money(it)}" } ?: "its price is not shown; the cart and the checkout must show it at or under the cap, or nothing is ordered") + ")")
                val pageSku = info["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                job.identity(title, pageSku).takeIf { it.isNotEmpty() }?.let { throw Stop("identity", it) }
                // 1.1.16: the version selected on the page must be the product's own (new) - never a pre-owned / open-box one
                info["version"].asStr()?.takeIf { it.isNotBlank() }?.let { throw Stop("identity", "the page has another version of the product selected ($it) - not bought") }
                if (pageSku != null) want["sku"] = pageSku
                info["skuAlt"].asList().takeIf { it.isNotEmpty() }?.let { want["skuAlt"] = it }
                // (the desktop's rule for a link that is trusted: the cart and the checkout are matched by the page's own number, and by
                //  the first words of the page's own product name where a line shows no number)
                want["tokens"] = Regex("[a-z0-9]{3,}").findAll(title.lowercase().replace(Regex("[™®©]"), "")).map { it.value }
                    .filter { it !in NOISE }.distinct().take(4).toList()
                if (truthy(info["soldOut"])) throw Stop("soldout", "the store shows " + (info["button"].asStr() ?: "sold out"))
                if (price != null && price > cap + 0.001) throw Stop("overcap", "price \$${money(price)} is over the cap \$${money(cap)}")
                // 1.1.15 (owner, 2026-12-04: "gamestop was adding items to the cart that exceeded the cap"): a page that shows no price
                // is held to the price the store's own quick check gave - over the cap, nothing is added
                if (price == null && job.knownPrice != null && job.knownPrice > cap + 0.001)
                    throw Stop("overcap", "the store's price \$${money(job.knownPrice)} is over the cap \$${money(cap)} (the page shows none; nothing was added)")
                if (!truthy(info["inStock"]) && !truthy(info["inCart"])) throw Stop("soldout", "no Add to cart button (" + (info["button"].asStr() ?: "none") + ")")
            }
            // 2) the cart
            cartMine = true
            var viaBuyNow = false
            if (!byRequest && truthy(info["buyNow"]) && s.key != "target" && !job.skipBuyNow) {            // (Target's Buy now is a pop-up, not a way to the checkout)
                step("pressing Buy now (straight to the checkout)")
                val bn = press(mapOf("bb" to "buynow"), 8)
                check(bn)
                // 1.1.16 (the owner's phone, 2026-12-03: 3 to 13 s went by before Buy now was given up): a Buy now that works opens
                // the checkout within a few seconds - it gets BUY_NOW_MS, not 15 s. When it led nowhere, what stands on the page
                // is written down (its kind and the button's label - never a pop-up's own words), so the record says why.
                val u = if (bn["ok"] == true || bn["lost"] == true) waitUrl({ s.isCheckout(it) || s.isSignin(it) || s.onCart(it) }, BUY_NOW_MS, 3_000) else null
                if (u != null && s.isSignin(u)) throw Stop("signin", "${s.name} wants you to sign in again before checking out")
                buyNowLed = u != null && s.isCheckout(u)
                if (u != null && s.isCheckout(u)) viaBuyNow = true
                else if (u == null || !s.onCart(u)) {
                    val why = try { ask(mapOf("bb" to "why"), 4) } catch (e: Exception) { emptyMap<String, Any?>() }
                    step("Buy now did not open the checkout" + (if (bn["ok"] != true && bn["lost"] != true) " (${(bn["error"].asStr() ?: "it could not be pressed").take(60)})"
                        else if (why["ok"] == true) " (the page shows ${why["kind"].asStr() ?: "?"}; its button: \"${why["button"].asStr() ?: ""}\"${if (why["greyed"] == true) ", greyed out" else ""})" else "") + " - using Add to cart")
                }
            }
            if (!viaBuyNow) {
                val inCartNow = !byRequest && truthy(info["inCart"]) && !truthy(info["inStock"])
                if (inCartNow) wasThere = true
                if (byRequest || !s.onCart(url())) {
                    if (!inCartNow && !byRequest) {
                        addPressed = true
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
                if (c["ok"] == true) cartRead = true
                var tgt = c["target"].asMap()
                // b) what an earlier checkout of this app left in the cart goes first (never the product's own line)
                val old = lines(c).filter { it["mine"] != true && isLeft(it, job.left) }.take(6)
                for (l in old) {
                    val r = press(mapOf("bb" to "remove", "want" to wantOf(l)), 12)
                    if (r["ok"] == true) cleared.add(lineKey(l))
                    clock.sleep(800)
                }
                if (old.isNotEmpty()) {
                    step("took ${cleared.size} of ${old.size} line(s) out of the cart that an earlier checkout had left there")
                    c = ask(mapOf("bb" to "cart", "want" to want), 10); check(c); tgt = c["target"].asMap()
                    leftNow.addAll(lines(c).filter { it["mine"] != true && isLeft(it, job.left) }.map { leftOf(it) })      // (still there: kept for the next time)
                }
                // c) ONE line in the cart that the page part does not know as this product (the cart shows another number than the
                // link): its own name decides. This product: it is used, and its number is learnt. Another product: after our own
                // Add to cart it is what was added - it is taken out again (below) and nothing is ordered.
                if (tgt == null && c["ok"] == true && lines(c).size == 1 && lines(c)[0]["mine"] != true) {
                    val f = lines(c)[0]; val fSku = f["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                    val fTitle = (f["title"].asStr() ?: "").trim()
                    val why = if (fTitle.isBlank()) "its name is not shown" else job.identity(fTitle, null)
                    if (why.isNotEmpty()) { if (addPressed) soleOther = lineKey(f); throw Stop("identity", "the cart shows ${lineName(f)} - not this product ($why)") }
                    if (fSku != null) want["skuAlt"] = ((want["skuAlt"] as? List<*>)?.map { it.toString() } ?: emptyList()) + fSku
                    else { want["sku"] = null; want["tokens"] = wantOf(f)["tokens"] }
                    step("the cart shows it as ${lineName(f)}")
                    c = ask(mapOf("bb" to "cart", "want" to want), 10); check(c); tgt = c["target"].asMap()
                }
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
                // (added by request, without its page: the cart line's own NAME must be this product's too)
                if (byRequest) job.identity((tgt["title"].asStr() ?: "").trim(), null).takeIf { it.isNotEmpty() }?.let { throw Stop("identity", "the cart shows \"${(tgt["title"].asStr() ?: "").take(60)}\" - $it") }
                if (count != 1L) {
                    // d) your own items: nothing is ordered, nothing of yours is touched (this product's line is taken out again)
                    val other = lines(c).filter { it["mine"] != true }
                    throw Stop("needyou", "your ${s.name} cart holds ${other.size} other item(s) (" + other.take(2).joinToString("; ") { lineName(it) } +
                        ") - a checkout would order them too, so nothing was ordered. Take them out of the cart at ${s.name} (or buy them)")
                }
                var t: Map<String, Any?> = tgt
                // (more than one of it right after ONE press: it was in the cart before - unless an earlier checkout of this app left it)
                if (truthy(t["qty"]) && (t["qty"].asLong() ?: 1L) > 1L && !isLeft(t, job.left)) wasThere = true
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
            // 1.1.15 (the review of 2026-12-04, APP-05): an amount the page does not show is NOT zero. What is paid is the order's
            // TOTAL: it must fit the item price plus the most shipping, tax and fees that are allowed - and when the page shows
            // no total, tax and shipping must both be there to be checked one by one. Otherwise you are asked.
            if (total != null && total > (b + SHIP_MAX) * (1 + TAX_SHARE) + FEES_MAX + 0.01)
                throw Stop("needyou", "the order total \$${money(total)} is more than the item (\$${money(b)}) with the most shipping, tax and fees allowed")
            if (total == null && (tax == null || ship == null))
                throw Stop("needyou", "the checkout shows no order total and no " + (if (tax == null) "tax" else "shipping") + " amount - what would be paid cannot be checked")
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
            if (cf != null && cf["placed"] == true) return Result("bought", "", cf["order"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }, b, true, fees, emptyList(), cleared, cartRead)
            return Result("unclear", cf?.get("unclear").asStr() ?: "${s.name} did not confirm the order within ${CONFIRM_WAIT_MS / 1000} s after Place order", null, b, true, fees, emptyList(), cleared, cartRead)
        } catch (st: Stop) {
            // nothing was ordered: this item leaves the cart again (a line left there would stop every later checkout at this store:
            // "only this product may be in the cart"). Not at a sign-in or a check - the page is not the cart's then.
            // e) ONLY what this checkout added: the product's own line (unless it was in the cart before), and the one line that
            // stood alone in the cart right after our own Add to cart. Nothing else is ever taken out.
            if (cartMine && !submitted && st.kind != "unclear" && st.kind != "cancelled" && (addPressed || !wasThere)) try {
                var mayTouch = st.kind !in KEEP_CART
                val sole = soleOther
                fun ours(c: Map<String, Any?>): List<Map<String, Any?>> = lines(c).filter { l -> (l["mine"] == true && !wasThere) || (sole != null && lineKey(l) == sole && lines(c).size == 1) }
                var last: List<Map<String, Any?>>? = null
                if (mayTouch) {
                    if (!s.onCart(url())) page.open(s.cart, 25_000)
                    for (i in 0 until 4) {
                        val c = ask(mapOf("bb" to "cart", "want" to want), 8)
                        if (c["ok"] != true || truthy(c["check"])) { last = null; break }
                        cartRead = true
                        val o = ours(c); last = o
                        if (o.isEmpty()) break
                        press(mapOf("bb" to "remove", "want" to wantOf(o[0])), 12)
                        clock.sleep(1_000)
                        if (i == 3) { val c2 = ask(mapOf("bb" to "cart", "want" to want), 8); last = if (c2["ok"] == true) ours(c2) else null }
                    }
                }
                val still = last
                if (still != null) leftNow.addAll(still.map { leftOf(it) })
                // (not known - a sign-in, a check, a cart that did not answer: every number of the product, and its name, for the next time)
                else if (addPressed) leftNow.add(mapOf("sku" to (listOfNotNull(want["sku"]?.toString()) + ((want["skuAlt"] as? List<*>)?.map { it.toString() } ?: emptyList())).filter { it.isNotBlank() && it != "null" }.distinct().joinToString(","),
                    "title" to pageTitle.take(120), "maybe" to "1"))
            } catch (e: Exception) { }
            return Result(st.kind, st.reason, null, base, submitted, fees, leftNow, cleared, cartRead)
        }
    }

    /** A LOOK at the product's page at this store (no button is pressed, nothing is added): what it shows. */
    class Look(val state: String,            // "in" | "over" | "out" | "check" | "signin" | "wrong" | "unread" | "gone" (1.1.15: the store says the page does not exist)
               val price: Double?, val text: String, val title: String = "",
               /** 1.1.15: the store's own number for the product as its page gives it (Best Buy's newer links carry none). */
               val sku: String? = null)

    /** [knownPrice] (1.1.15): the price the store's quick check gave - used when the page shows none (GameStop draws its price late:
     *  a page "in stock" without a price started checkouts of products that were over the cap). */
    fun look(url: String, cap: Double, identity: (title: String, sku: String?) -> String, knownPrice: Double? = null): Look {
        // 1.1.12 (the owner's phone, 2026-12-03: Best Buy "not read" on 14 of 19 looks and Target on 10 of 17 - "the page did not
        // answer in time" - while Walmart and GameStop were read; a phone with the screen off and the battery saver on needs 10-20 s
        // for a page, and each page that is given up costs its 1-2 MB for nothing): the page gets up to 20 s to exist and the part up
        // to 14 s for the product to be drawn. Neither is a fixed wait - each ends the moment the page has what is asked for.
        if (!page.open(url, 20_000)) return Look("unread", null, "the page did not open")
        // (no "ship": choosing Shipping is a press - a look only reads)
        val info = ask(mapOf("bb" to "pdp", "want" to mapOf("sku" to Stores.sku(s, url), "tokens" to emptyList<String>(), "forbid" to emptyList<String>()), "wait" to 14_000, "settle" to 2_500), 20)
        info["check"].asStr()?.takeIf { it.isNotBlank() }?.let { return Look(kindOf(it), null, it) }
        // 1.1.15 (the owner's phone, 2026-12-04/05: 111 looks at two Target links read "the page did not answer in time" - Target's own
        // page for them says "Product not found"): the STORE's own word that the page does not exist is its own reading - not a
        // failed look (the dead-link rule: only when the store itself says so)
        if (truthy(info["gone"]) || ((info["ok"] != true || (info["title"].asStr() ?: "").isBlank() || !truthy(info["button"])) && goneTitle(try { page.facts() } catch (e: Exception) { "" }))) return Look("gone", null, "${s.name} says this product page does not exist (\"Product not found\")")
        if (info["ok"] != true) return Look("unread", null, "product page: " + (info["error"].asStr() ?: "unreadable"))
        val title = (info["title"].asStr() ?: "").trim()
        if (title.isEmpty()) return Look("unread", null, "the product page was not drawn yet")
        val sku = info["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
        identity(title, sku).takeIf { it.isNotEmpty() }?.let { return Look("wrong", null, it, title, sku) }
        // 1.1.16: what the page shows belongs to the version that is selected on it - another one (pre-owned, open-box) is not this product
        info["version"].asStr()?.takeIf { it.isNotBlank() }?.let { return Look("wrong", null, "the page has another version of the product selected ($it)", title, sku) }
        val price = info["price"].asDouble() ?: knownPrice
        val words = info["button"].asStr() ?: ""
        if (truthy(info["storeOnly"]) && !truthy(info["ships"])) return Look("out", price, "in store only - it cannot be shipped (never bought for pickup)", title, sku)
        if (truthy(info["soldOut"]) || !truthy(info["inStock"])) return Look("out", price, if (words.isBlank()) "no Add to cart button" else "the store shows \"$words\"", title, sku)
        if (price != null && cap > 0 && price > cap + 0.001) return Look("over", price, "for sale at \$${money(price)} - over your cap (\$${money(cap)})", title, sku)
        return Look("in", price, "in stock" + (price?.let { " at \$${money(it)}" } ?: " (the price is not shown)"), title, sku)
    }

    /** The page's own title is the store's "this product does not exist" (Target: "Product not found") - from the page facts line. */
    private fun goneTitle(facts: String): Boolean = s.key == "target" && Regex("title \"Product not found\"", RegexOption.IGNORE_CASE).containsMatchIn(facts)

    companion object {
        const val BUY_NOW_MS = 7_000L
        const val TAX_SHARE = 0.12
        const val FEES_MAX = 6.0
        const val SHIP_MAX = 20.0
        const val CONFIRM_WAIT_MS = 90_000L
        private val NOISE = setOf("the", "and", "for", "with", "new", "pack", "black", "white", "size", "count")
        private val KEEP_CART = setOf("signin", "check", "unclear", "cancelled")
    }
}
