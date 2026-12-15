package com.restalker.mobile.core

import java.io.File

/** The app's rules, tested on a computer with a stand-in Amazon that answers like the desktop's content.js / amz_part.js do.
 *  Run by Gradle (CoreTestsJUnit) and directly (main) where no Android tools exist. */
object CoreTests {
    class FakeClock(var t: Long = 1_800_000_000_000L) : Clock { override fun now() = t; override fun sleep(ms: Long) { t += ms } }

    /** A stand-in Amazon: per-product stock/price/robot check, your order list, and the checkout messages content.js sends. */
    class FakeAmazon(val clock: FakeClock) : Page {
        data class Item(var stock: Boolean, var price: Double, var title: String, var captcha: Boolean = false, var wrongPage: Boolean = false)
        val items = HashMap<String, Item>()
        val orders = ArrayList<Pair<String, String>>()      // order number -> ASIN
        var url = ""; var places = 0; var placeFail = 0; var noConfirm = false; var signinOrders = false; var silent = false; var signinCheckout = false; var loadFails = false
        var gotoCount = 0; var begins = 0; var pictureUrl: String? = null
        // 1.1.5: who sells the offer in the buy box (Amazon's seller number, name), and the sellers Amazon's checkout refuses with "purchase limit"
        var seller: Pair<String, String> = "ATVPDKIKX0DER" to "Amazon.com"; val refused = HashSet<String>(); var eligibleAsks = 0
        // 1.1.5: answers of a page that is still arriving, given before the real answer (each: ready, eligible?)
        val arriving = ArrayList<Map<String, Any?>>()
        var rests = 0
        override fun rest() { rests++ }
        var shipBlocks = 0                                            // 1.1.19: Amazon's "cannot be shipped" words at the checkout (what the page part says for them)
        var errorPages = 0; var onErrorPage: () -> Unit = {}; var directs = 0; val directItems = HashMap<String, Item>()
        val sessionlessSet = ArrayList<Boolean>()
        override fun sessionless(on: Boolean) { sessionlessSet.add(on) }
        var lockSeenAtReply: Boolean? = null; var store: Store? = null; var replyOk: Boolean? = null
        private val msgs = ArrayList<Map<String, Any?>>(); private var n = 0L; private var waitingAsin: String? = null
        private fun push(m: Map<String, Any?>): Long { n++; msgs.add(m + ("n" to n)); return n }
        val storeOpens = ArrayList<Pair<String, Long>>()        // 1.1.11: every page of another store that was opened, and when
        /** 1.1.11: the bytes "received" so far - a store page costs [storePageBytes] (what the engine's data budget goes by). */
        var rx = 0L; var storePageBytes = 100_000L
        var amzPageBytes = 0L; var peekBytes = 0L; var cutBytes = 0L; val early = ArrayList<Pair<String, Double>>()   // 1.1.16: what an Amazon page / a quick look costs here; the quick looks asked to stop early
        override fun goto(url: String, timeoutMs: Long): Boolean {
            this.url = url; gotoCount++; gone.add(url)
            if (Stores.ofUrl(url) != null) { storeOpens.add(url to clock.t); rx += storePageBytes } else { asks.add(clock.t); rx += amzPageBytes }
            clock.sleep(800); return !loadFails && !(loadFailFor != null && url.contains(loadFailFor!!)) }
        // 1.1.9: the light look - Amazon's offers list per product (null = an empty list), when each question was asked, the page with Amazon as the seller
        var peekOn = false; var peeks = 0; val peeked = ArrayList<Pair<String, Long>>(); val lists = HashMap<String, Map<String, Any?>>(); val gone = ArrayList<String>(); val asks = ArrayList<Long>()
        val pinItems = HashMap<String, Item>()
        override fun canPeek() = peekOn
        override fun peek(url: String, timeoutMs: Long): Map<String, Any?>? {
            val a = Regex("asin=([A-Z0-9]{10})").find(url)?.groupValues?.get(1) ?: return null
            peeks++; peeked.add(a to clock.t); asks.add(clock.t); clock.sleep(400); rx += peekBytes
            return lists[a] ?: offers()
        }
        /** 1.1.16: the answer cut the way the page part cuts it (ListLook.early), and marked as cut. */
        override fun peekEarly(url: String, timeoutMs: Long, stopCap: Double): Map<String, Any?>? {
            val a = Regex("asin=([A-Z0-9]{10})").find(url)?.groupValues?.get(1) ?: return null
            if (stopCap < 0) return peek(url, timeoutMs)
            peeks++; peeked.add(a to clock.t); asks.add(clock.t); clock.sleep(400); rx += cutBytes; early.add(a to stopCap)
            val m = lists[a] ?: offers()
            val r = ListLook.read(m) ?: return m
            if (!r.ok) return m
            val cut = ListLook.early(r.offers, stopCap)
            return LinkedHashMap(m).also { it["cut"] = true; it["out"] = mapOf("ok" to true, "offers" to cut.map { o -> mapOf("seller" to o.seller, "price" to o.price, "new" to o.isNew, "pinned" to o.pinned, "oid" to o.oid) }) }
        }
        private fun itemAt(a: String?) = (if (url.contains("m=ATVPDKIKX0DER")) pinItems[a] else null) ?: items[a]
        override fun images(on: Boolean) {}
        // 1.1.14: a store's quick check (null = this browser cannot - the page looks stay in charge, as in every older test)
        var fetch: ((base: String, url: String) -> Pair<Int, String>?)? = null; val fetched = ArrayList<Pair<String, Long>>(); val faces = ArrayList<String>()
        override fun fetchText(base: String, url: String, timeoutMs: Long): Pair<Int, String>? { val f = fetch ?: return null; fetched.add(url to clock.t); clock.sleep(300); rx += 8_000; return f(base, url) }
        override fun face(f: String) { faces.add(f) }
        val moved = HashMap<String, String>()
        var loadFailFor: String? = null                                 // 1.1.15: this product's page does not load
        var cookieJar = ""; var post: ((url: String, json: String) -> Pair<Int, String>?)? = null; val posted = ArrayList<String>()
        override fun cookies(url: String): String = cookieJar
        override fun postJson(base: String, url: String, json: String, timeoutMs: Long): Pair<Int, String>? { val f = post ?: return null; posted.add("$url $json"); clock.sleep(300); return f(url, json) }
        var factsText = ""
        override fun facts(): String = factsText
        var stops = 0
        override fun stop() { stops++ }
        val seen = ArrayList<String>()
        override fun visited(): List<String> { val l = seen.toList(); seen.clear(); return l }
        private fun asinHere() = Regex("/dp/([A-Z0-9]{10})").find(url)?.groupValues?.get(1)
        // 1.1.11: the other stores' pages in the same browser (FakeShop answers what the desktop's page part answers)
        var shop: FakeShop? = null
        val pressed = ArrayList<String>()            // every request put ONCE (the pressing ones), in order
        val asked = ArrayList<String>()              // every request put the asking way at a store's page
        override fun url(): String = url
        override fun askOnce(msg: Map<String, Any?>, timeoutMs: Long): Map<String, Any?>? {
            val sh = shop
            if (sh == null || Stores.ofUrl(url) == null) return ask(msg, timeoutMs)
            pressed.add(msg["bb"].toString()); clock.sleep(30)
            return sh.answer(this, msg)
        }
        override fun ask(msg: Map<String, Any?>, timeoutMs: Long): Map<String, Any?>? {
            if (silent) { clock.sleep(timeoutMs); return null }
            clock.sleep(20)
            val sh = shop
            if (sh != null && Stores.ofUrl(url) != null) { asked.add(msg["bb"].toString()); return sh.answer(this, msg) }
            when (msg["bb"]) {
                "reset" -> { msgs.clear(); waitingAsin = null; return mapOf("ok" to true) }
                "picture" -> return mapOf("picture" to (pictureUrl ?: "https://m.media-amazon.com/images/I/${asinHere()}._AC_SL1500_.jpg"))
                "eligible" -> {
                    eligibleAsks++
                    if (arriving.isNotEmpty()) return arriving.removeAt(0)
                    val p = msg["product"].asMap()!!; var a = asinHere(); val it = itemAt(a) ?: return mapOf("ok" to true, "eligible" to false, "reason" to "product identity changed", "title" to "Amazon.com")
                    // (1.1.15: Amazon moved the listing - the old link opens a page that carries the NEW number)
                    moved[a]?.let { nw -> if (p["asin"] != nw) return mapOf("ok" to true, "eligible" to false, "reason" to "product identity changed", "pageAsin" to nw, "title" to it.title); a = nw }
                    if (it.captcha) return mapOf("ok" to true, "eligible" to false, "reason" to "Amazon challenge/throttle", "title" to "Amazon.com")
                    if (it.wrongPage || p["asin"] != a) return mapOf("ok" to true, "eligible" to false, "reason" to "product identity changed", "title" to it.title)
                    if (!it.stock) return mapOf("ok" to true, "eligible" to false, "price" to null, "reason" to "purchase control no longer available", "title" to it.title)
                    val cap = p["cap"].asDouble() ?: 0.0
                    if (it.price > cap + 0.001) return mapOf("ok" to true, "eligible" to false, "price" to it.price, "reason" to "price above cap", "kind" to "buy_now", "title" to it.title)
                    // (the desktop's content.js sellerLimited: a seller in the product's own list is not bought from)
                    val lim = p["limitSellers"].asMap()
                    val hit = lim?.entries?.firstOrNull { (k, v) -> (k == "*" || k == seller.first) && (v.asMap()?.get("until").asLong() ?: 0) > clock.t }
                    if (hit != null) return mapOf("ok" to true, "eligible" to false, "limited" to true, "limitSeller" to hit.key, "limitSellerName" to seller.second,
                        "price" to it.price, "reason" to "purchase limit for this seller (${seller.second})", "title" to it.title)
                    return mapOf("ok" to true, "eligible" to true, "price" to it.price, "reason" to null, "kind" to "buy_now", "title" to it.title)
                }
                "direct" -> {
                    // 1.1.18: the offer's own Buy Now address - Amazon's checkout for exactly that offer (or its error page)
                    directs++; val a = Regex("[?&]asin=([A-Z0-9]{10})").find(url)?.groupValues?.get(1) ?: return mapOf("ok" to false, "reason" to "not a checkout address")
                    val it = directItems[a]
                    if (it == null || !url.contains("offeringID=")) { push(mapOf("type" to "FLOW_BLOCKED", "reason" to "Amazon's checkout did not open for the offer's own address (page /errors/500)", "routeFailed" to true)); return mapOf("ok" to true, "started" to true) }
                    push(mapOf("type" to "CHECKOUT_PRICE_EVIDENCE", "reason" to "MATCHED_EXACT_ITEM"))
                    push(mapOf("type" to "SUBMITTING", "fees" to mapOf("base" to it.price, "tax" to it.price * 0.0775, "shipping" to 0.0, "total" to it.price * 1.0775)))
                    waitingAsin = a
                    return mapOf("ok" to true, "started" to true)
                }
                "begin" -> {
                    begins++; val a = asinHere()!!; val it = itemAt(a)!!
                    // 1.1.18: Amazon answers Buy Now with its error page (the owner's tablet, 2026-12-11) - said at once by the page part
                    if (shipBlocks > 0) { shipBlocks--; push(mapOf("type" to "FLOW_BLOCKED", "reason" to "Amazon held this checkout back (its \"cannot be shipped\" words) - the next way is tried", "errorPage" to true, "shipWords" to true)); return mapOf("ok" to true, "started" to true) }
                    if (errorPages > 0) { errorPages--; onErrorPage(); push(mapOf("type" to "FLOW_BLOCKED", "reason" to "Amazon answered with its error page (page /errors/500)", "page" to "/errors/500", "errorPage" to true)); return mapOf("ok" to true, "started" to true) }
                    if (signinCheckout) { seen.add("/ap/signin"); seen.add("/gp/cart/view.html"); push(mapOf("type" to "FLOW_BLOCKED", "reason" to "Proceed to checkout unavailable", "page" to "/gp/cart/view.html")); return mapOf("ok" to true, "started" to true) }
                    push(mapOf("type" to "CHECKOUT_PRICE_EVIDENCE", "reason" to "MATCHED_EXACT_ITEM"))
                    if (seller.first in refused || "*" in refused) {
                        push(mapOf("type" to "FLOW_BLOCKED", "reason" to "Amazon says you have reached its purchase limit for this item" + (if ("*" in refused) "" else " (seller: ${seller.second})"),
                            "limitSeller" to (if ("*" in refused) "*" else seller.first), "limitSellerName" to (if ("*" in refused) "" else seller.second)))
                        return mapOf("ok" to true, "started" to true)
                    }
                    push(mapOf("type" to "SUBMITTING", "fees" to mapOf("base" to it.price, "tax" to it.price * 0.0775, "shipping" to 0.0, "total" to it.price * 1.0775)))
                    waitingAsin = a
                    return mapOf("ok" to true, "started" to true)
                }
                "msgs" -> { val since = msg["since"].asLong() ?: 0; return mapOf("ok" to true, "msgs" to msgs.filter { (it["n"].asLong() ?: 0) > since }) }
                "reply" -> {
                    val v = msg["value"].asMap()!!; val ok = v["ok"] == true; replyOk = ok
                    val a = waitingAsin ?: return mapOf("ok" to true)
                    lockSeenAtReply = store?.products()?.firstOrNull { it.asin == a }?.attempted
                    if (!ok) { push(mapOf("type" to "FLOW_BLOCKED", "reason" to "Purchase latch was not confirmed")); return mapOf("ok" to true) }
                    places++
                    if (placeFail > 0) { placeFail--; push(mapOf("type" to "DEFINITE_SUBMISSION_FAILURE", "reason" to "Amazon says the product is unavailable")); return mapOf("ok" to true) }
                    val o = "111-${1000000 + orders.size}-${2000000 + places}"; orders.add(o to a)
                    if (noConfirm) push(mapOf("type" to "SUBMISSION_UNCLEAR", "price" to items[a]!!.price))
                    else push(mapOf("type" to "PURCHASE_SUCCESS", "price" to items[a]!!.price, "orderNumber" to o))
                    return mapOf("ok" to true)
                }
                "orders" -> {
                    if (signinOrders) return mapOf("ok" to true, "found" to false, "ids" to emptyList<String>(), "signin" to true)
                    val a = msg["asin"]; val ids = orders.filter { it.second == a }.map { it.first }.reversed()
                    return mapOf("ok" to true, "found" to ids.isNotEmpty(), "ids" to ids, "signin" to false)
                }
            }
            return mapOf("ok" to false)
        }
    }

    /** 1.1.11: a stand-in for Target / Walmart / Best Buy / GameStop - it answers the requests of the desktop's page parts
     *  (store_content.js / bb_content.js: pdp, add, cart, ship, tocheckout, checkout, place, confirm ...) the way those parts do, from
     *  a small shop of its own: product pages by address, ONE cart, a checkout with its sums, and an order when Place order is pressed. */
    class FakeShop(val st: Stores.S) {
        class Item(var title: String, var sku: String, var price: Double?, var stock: Boolean = true, var buyNow: Boolean = false, var storeOnly: Boolean = false,
                   var version: String? = null)                       // 1.1.16: another version of the product is selected on the page ("pre-owned")
        val items = HashMap<String, Item>()                         // product page address -> what it shows
        val cart = ArrayList<MutableMap<String, Any?>>()            // lines: title, sku, qty, price
        var check: String? = null                                   // a human / security check on every page
        var checkAtCheckout: String? = null
        var signinAtCheckout = false
        var taxRate = 0.08; var shipping: Double? = 0.0; var fees: Double? = null; var cvv = false; var pickup = false; var pickupStuck = false
        var problems: List<String> = emptyList(); var totalOff = 0.0; var identityAtCheckout = true; var qtyAtCheckout: Int? = null
        var placeRefused: String? = null                            // the store says the order was NOT placed
        var noConfirm = false                                       // Place order pressed, then nothing
        var placeLost = false                                       // the press gets no answer (the page moved on)
        var placeMissing = false                                    // the Place order button is greyed out: nothing is pressed
        var noPlaceButton = false                                   // the checkout page has no Place order button at all
        var removeFails = false                                     // 1.1.15: the cart's Remove does not answer
        var noTotals = false                                        // 1.1.15: the checkout shows no total, tax or shipping at all
        var pageCut = false                                         // 1.1.15: the product pages cannot be loaded (the connection is cut)
        var orderShown = true; var addQty = 1; var cartPrice: Double? = null; var addFails: String? = null
        var places = 0; val orders = ArrayList<String>(); var cvvTyped = 0; var adds = 0
        var signedIn: Boolean? = true; var acctSigned: Boolean? = null; var greets = 0; var accts = 0; var buyNowDead = false
        var lockAtPlace: Boolean? = null; var store: Store? = null; var asinAtPlace = ""
        private var want: Map<String, Any?> = emptyMap()
        /** 1.1.15: the cart shows the product under this number / this name (GameStop: another number than the page's link). */
        var cartSku: String? = null; var cartTitle: String? = null
        private fun mine(l: Map<String, Any?>): Boolean {
            val ls = l["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            val ws = want["sku"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            if (ws != null && ls != null) return ls == ws || (want["skuAlt"] as? List<*>)?.any { it.toString() == ls } == true
            val toks = (want["tokens"] as? List<*>)?.map { it.toString().lowercase() } ?: emptyList()
            return toks.isNotEmpty() && toks.all { (l["title"]?.toString() ?: "").lowercase().contains(it) }
        }
        private fun item(u: String) = items[u.replace(Regex("[?#].*"), "")]
        private fun onConfirm(u: String) = u.contains("thankyou")
        /** Where the store sends a browser that must sign in (its own sign-in address). */
        private fun signinPage() = st.origin + when (st.key) { "target" -> "/login?client_id=ecom-web"; "walmart" -> "/account/login"; "bestbuy" -> "/identity/signin?token=x"; else -> "/login/" }
        fun answer(pg: FakeAmazon, msg: Map<String, Any?>): Map<String, Any?>? {
            msg["want"].asMap()?.let { want = it }
            val u = pg.url
            val chk = check ?: (if (st.isCheckout(u)) checkAtCheckout else null)
            when (msg["bb"]) {
                "ping" -> return mapOf("ok" to true, "url" to u, "ready" to "complete", "check" to chk)
                // 1.1.18: the sign-in check - the home page's greeting (yes / no / neither), then the account page
                "greet" -> { greets++; return mapOf("ok" to true, "yes" to (signedIn == true), "no" to (signedIn == false), "len" to 900, "check" to (chk != null)) }
                "acct" -> { accts++; return mapOf("ok" to true, "signed" to acctSigned, "why" to (if (acctSigned == false) "its account page asks to sign in" else if (acctSigned == true) "its account page opened without asking to sign in" else "its account page gave no clear sign")) }
                "pdp" -> {
                    if (pageCut) { pg.clock.sleep(2_000); return null }                 // (1.1.15: "Webpage not available" - no page, no answer)
                    if (chk != null) return mapOf("ok" to true, "check" to chk, "title" to "")
                    val it = item(u) ?: return mapOf("ok" to true, "title" to "", "inStock" to false, "soldOut" to false, "button" to null, "check" to null)
                    return mapOf("ok" to true, "page" to "product", "url" to u, "title" to it.title, "sku" to it.sku, "price" to it.price, "buyNow" to (it.buyNow && it.stock),
                        "button" to (if (it.stock) "add to cart" else "sold out"), "inStock" to it.stock, "soldOut" to !it.stock, "inCart" to false, "check" to null,
                        "storeOnly" to it.storeOnly, "ships" to !it.storeOnly, "version" to it.version)
                }
                "buynow" -> { val it = item(u) ?: return mapOf("ok" to false, "error" to "no Buy now button")
                    if (buyNowDead) return mapOf("ok" to true, "pressed" to true)             // (1.1.18: pressed - and the page stays where it is)
                    cart.clear(); cart.add(mutableMapOf("title" to it.title, "sku" to it.sku, "qty" to 1, "price" to it.price))
                    pg.url = if (signinAtCheckout) signinPage() else st.origin + "/checkout/review"; return mapOf("ok" to true, "pressed" to true) }
                "add" -> {
                    addFails?.let { return mapOf("ok" to false, "error" to it) }
                    val it = item(u) ?: return mapOf("ok" to false, "error" to "no Add to cart button")
                    if (!it.stock) return mapOf("ok" to false, "soldOut" to true)
                    adds++
                    cart.add(mutableMapOf("title" to (cartTitle ?: it.title), "sku" to (cartSku ?: it.sku), "qty" to addQty, "price" to (cartPrice ?: it.price)))
                    return mapOf("ok" to true)
                }
                "cart" -> {
                    if (chk != null) return mapOf("ok" to true, "check" to chk, "count" to 0, "items" to emptyList<Any?>())
                    val m = cart.filter { mine(it) }
                    return mapOf("ok" to true, "page" to "cart", "count" to cart.size.toLong(), "items" to cart.map { it + ("mine" to mine(it)) },
                        "target" to (if (m.size == 1) m[0].toMap() else null), "check" to null)
                }
                "removeover" -> { val cap = msg["cap"].asDouble() ?: 0.0; val m = cart.filter { mine(it) }.sortedBy { it["price"].asDouble() ?: 1e9 }
                    val keep = m.firstOrNull { (it["price"].asDouble() ?: 1e9) <= cap } ?: return mapOf("ok" to false, "reason" to "no line within the cap")
                    cart.removeAll { mine(it) && it !== keep }; return mapOf("ok" to true) }
                "qty1" -> { cart.filter { mine(it) }.forEach { it["qty"] = 1 }; return mapOf("ok" to true) }
                "ship" -> { if (pickupStuck) return mapOf("ok" to true, "chosen" to "pickup"); pickup = false; return mapOf("ok" to true) }
                "remove" -> { if (removeFails) return mapOf("ok" to false); cart.removeAll { mine(it) }; return mapOf("ok" to true) }
                "tocheckout" -> { if (chk != null) return mapOf("ok" to false, "check" to chk, "error" to chk)
                    pg.url = if (signinAtCheckout) signinPage() else st.origin + "/checkout/review"; return mapOf("ok" to true) }
                "dismiss" -> return mapOf("ok" to true)
                "advance" -> return mapOf("ok" to true, "ready" to true)
                "checkout" -> {
                    if (chk != null) return mapOf("ok" to true, "check" to chk)
                    val l = cart.firstOrNull { mine(it) }
                    val base = l?.get("price").asDouble(); val ship = shipping
                    if (noTotals) return mapOf("ok" to true, "page" to "checkout", "identity" to (l != null), "qtyOne" to true, "pickup" to false, "base" to base, "tax" to null, "shipping" to null,
                        "total" to null, "placeAmount" to null, "fees" to null, "cvv" to false, "cvvFilled" to false, "place" to true, "problems" to emptyList<String>(), "check" to null)
                    val tax = base?.let { Math.round((it + (ship ?: 0.0)) * taxRate * 100) / 100.0 }
                    val total = base?.let { Math.round((it + (tax ?: 0.0) + (ship ?: 0.0) + (fees ?: 0.0)) * 100) / 100.0 }
                    return mapOf("ok" to true, "page" to "checkout", "identity" to (l != null && identityAtCheckout),
                        "qtyOne" to ((qtyAtCheckout ?: (l?.get("qty") as? Int ?: 1)) == 1 && cart.size == 1), "pickup" to pickup, "base" to base, "tax" to tax, "shipping" to ship,
                        "total" to total, "placeAmount" to total?.let { it + totalOff }, "fees" to fees, "cvv" to cvv, "cvvFilled" to false, "place" to !noPlaceButton,
                        "problems" to problems, "check" to null)
                }
                "cvv", "cvvsubmit" -> { cvvTyped++; return mapOf("ok" to true) }
                "place" -> {
                    if (placeMissing) return mapOf("ok" to false, "error" to "the Place Your Order button is missing or greyed out")
                    places++
                    lockAtPlace = store?.products()?.firstOrNull { it.asin == asinAtPlace }?.attempted
                    if (placeRefused == null && !noConfirm) { orders.add("ORD-${1000 + orders.size}"); cart.clear(); pg.url = st.origin + "/co-thankyou" }
                    else if (noConfirm) { orders.add("ORD-${1000 + orders.size}"); cart.clear() }      // (ordered, but the page never says so)
                    return if (placeLost) null else mapOf("ok" to true)
                }
                "confirm" -> {
                    if (placeRefused != null && places > 0) return mapOf("ok" to true, "placed" to false, "order" to null, "failed" to placeRefused)
                    if (onConfirm(u)) return mapOf("ok" to true, "placed" to true, "order" to (if (orderShown) orders.lastOrNull() else null), "failed" to null)
                    return mapOf("ok" to true, "placed" to false, "order" to null, "failed" to null)
                }
            }
            return mapOf("ok" to false, "error" to "unknown request")
        }
    }

    /** 1.1.9: Amazon's offers list as the page part hands it over (web/AmazonWeb.peek): (seller, price, new?) each; the first may be the featured one. */
    fun offers(vararg o: Triple<String, Double?, Boolean?>, pinnedFirst: Boolean = false): Map<String, Any?> = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 400L, "len" to 31000L,
        "out" to mapOf("ok" to true, "offers" to o.mapIndexed { i, x -> mapOf("seller" to x.first, "price" to x.second, "new" to x.third, "pinned" to (pinnedFirst && i == 0)) }))
    fun noList(why: String, status: Long = 200L): Map<String, Any?> = mapOf("id" to "x", "done" to true, "status" to status, "ms" to 300L, "len" to 900L, "out" to mapOf("ok" to false, "why" to why))

    /** 1.1.18: an offers list whose offers carry their own numbers (seller, price, the offer's number). */
    fun offersO(vararg o: Triple<String, Double?, String?>): Map<String, Any?> = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 400L, "len" to 31000L,
        "out" to mapOf("ok" to true, "offers" to o.map { x -> mapOf("seller" to x.first, "price" to x.second, "new" to true, "pinned" to false, "oid" to x.third) }))
    fun robot(): Map<String, Any?> = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 300L, "len" to 6000L, "out" to mapOf("ok" to false, "why" to "robot check", "refused" to true))
    const val OID = "AbCdEfGh1234567890%2BxYz%2FqwertyuiopASDFGHJKL"

    /** 1.1.18: the app as it runs on a phone that keeps two browsers apart: [pub] watches (not signed in anywhere, its own identity),
     *  w.amz is the browser you signed in with - it only buys. [renewOk] false = a phone whose browser part cannot do that. */
    class Dual(mode: String = "solo", val renewOk: Boolean = true) {
        val w = World(); val pub = FakeAmazon(w.clock).also { it.store = w.store; it.peekOn = true }
        var renews = 0; var onRenew: () -> Unit = {}
        val e = Engine(w.store, w.amz, w.said, w.clock, { "wifi" }, { false }, { false }, { mode }, { null }, battery = { 80 to true }, rxBytes = { w.amz.rx + pub.rx },
            peekPageIn = pub, watchPageIn = pub, storePageIn = pub, storeBuyPageIn = w.amz, renewWatch = { if (renewOk) { renews++; onRenew(); true } else false })
        init { e.budgetOn = false; e.signChecksOn = false; w.amz.peekOn = true }
        fun add(asin: String, cap: Double, buy: Boolean, stock: Boolean = false, price: Double = 99.99) { w.add(asin, cap, buy, stock, price); pub.items[asin] = FakeAmazon.Item(stock, price, w.amz.items[asin]!!.title) }
        fun run(ms: Long) { val end = w.clock.t + ms; var g = 0; while (w.clock.t < end && g++ < 200_000) e.step() }
        fun logs(what: String) = w.store.log().count { it.contains(what) }
    }

    val allTitles: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    class Said : Alerts {
        val restocks = ArrayList<String>(); val bought = ArrayList<String>(); val needYou = ArrayList<String>(); val practice = ArrayList<String>(); var last = ""
        override fun restock(p: Product, price: Double?) { restocks.add(p.asin) }
        override fun bought(p: Product, price: Double?, order: String?, verified: Boolean) { bought.add("${p.asin}|$order|$verified") }
        override fun needYou(title: String, text: String, p: Product?) { needYou.add("$title: $text"); allTitles.add(title) }
        val needAt = ArrayList<String>()             // 1.1.14: the messages that open a page - "title -> address"
        override fun needYouAt(title: String, text: String, p: Product?, url: String) { needAt.add("$title -> $url"); needYou.add("$title: $text"); allTitles.add(title) }
        override fun practice(p: Product, text: String) { practice.add(text) }
        override fun status(text: String) { last = text }
        val problems = ArrayList<String>()
        override fun problem(what: String) { problems.add(what) }
        var noShow: String? = null
        override fun cannotShow(kind: String): String? = noShow
        val storeRestocks = ArrayList<String>(); val storeBought = ArrayList<String>()
        override fun restockAt(p: Product, storeName: String, price: Double?, url: String) { storeRestocks.add("${p.asin}|$storeName|$price") }
        override fun boughtAt(p: Product, storeName: String, price: Double?, order: String?, ordersUrl: String) { storeBought.add("${p.asin}|$storeName|$order") }
    }

    class World(practice: Boolean = false, buying: Boolean = true, var net: String? = "wifi", var desk: Boolean = false, dir0: File? = null) {
        val dir: File = dir0 ?: kotlin.io.path.createTempDirectory("rkm").toFile()      // ([dir0]: the files of another World - "the app started again")
        val clock = FakeClock()
        val store = Store(dir) { clock.t }
        val amz = FakeAmazon(clock).also { it.store = store }
        val said = Said()
        var mode = "pc"; var other = false; var fo = true; var handed = false; var pcw = false; var batt: Pair<Int?, Boolean> = null to false
        val verdicts = HashMap<String, Pair<String, Long>>()
        var verdictFn: ((String) -> Pair<String, Long>?)? = null
        var pcSig = false                                              // 1.1.15: the linked PC is running and was heard a moment ago
        var place = 0 to 1; val sightings = ArrayList<Pair<String, Double?>>(); val own = ArrayList<Pair<String, Double?>>()
        val storeSightings = ArrayList<String>(); var race = false; var raceAnswer: Boolean? = null; val raceLog = ArrayList<String>()
        // (1.1.16: the tests written before the pace finder and the data limit keep the gap they were written for - 6 s - and no
        //  data limit; the tests of those two switch them on themselves)
        init { store.writeFile("amz_pace.json", "{\"gap\":6000}") }
        val engine = Engine(store, amz, said, clock, { net }, { desk }, { other }, { mode }, { a -> verdictFn?.invoke(a) ?: verdicts[a] },
            failover = { fo }, pcHanded = { handed }, pcWatches = { pcw }, battery = { batt }, onSighting = { a, p -> sightings.add(a to p) },
            turn = { place }, onOwn = { a, p -> own.add(a to p) }, onStoreSighting = { a, st, p -> storeSightings.add("$a|$st|$p") },
            raceOn = { race }, raceLock = { a -> raceLog.add("claim $a"); raceAnswer }, raceRelease = { a, how -> raceLog.add("release $a $how") },
            rxBytes = { amz.rx }, pcSignals = { pcSig })
        // (1.1.18: the tests written before the sign-in check count every store page that is opened - they keep it off; test 308 is its own)
        init { engine.signChecksOn = false }
        /** 1.1.11: a watched product with a link to another store (the central list's kind of row), and that store's stand-in page. */
        fun atStore(asin: String, key: String, cap: Double, buy: Boolean, price: Double? = 89.99, stock: Boolean = true, storeOn: Boolean = true,
                    name: String = "The Hobbit Collector Booster Box", kind: String = "box", sku: String = "1001234567"): FakeShop {
            val st = Stores.byKey(key)!!
            val u = when (key) { "target" -> "https://www.target.com/p/the-hobbit-collector-booster-box/-/A-$sku"; "walmart" -> "https://www.walmart.com/ip/The-Hobbit-Collector-Booster-Box/$sku"
                "bestbuy" -> "https://www.bestbuy.com/site/the-hobbit-collector-booster-box/$sku.p?skuId=$sku"; else -> "https://www.gamestop.com/toys-games/trading-cards/products/the-hobbit-collector-booster-box/$sku.html" }
            if (store.products().none { it.asin == asin }) add(asin, cap, buy, stock = false)
            store.update(p(asin).id) { it.copy(name = name, kind = kind, set = "The Hobbit", tokens = Tokens.fromTitle(name), cap = cap, buy = buy,
                others = it.others + linkedMapOf<String, Any?>("s" to st.name, "st" to "", "pr" to null, "at" to 0L, "u" to u)) }
            val shop = amz.shop?.takeIf { it.st.key == key } ?: FakeShop(st).also { amz.shop = it }
            shop.items[u.replace(Regex("[?#].*"), "")] = FakeShop.Item("Magic: The Gathering $name (12 Packs)", sku, price, stock)
            shop.store = store; shop.asinAtPlace = asin
            if (storeOn) store.setSettings { it.copy(storeBuy = (it.storeBuy + key).distinct()) }
            return shop
        }
        fun row(asin: String, key: String) = Stores.links(p(asin)).first { it.store.key == key }
        /** Lets the engine run for [ms] of its own clock. */
        fun runFor(ms: Long) { val end = clock.t + ms; var g = 0; while (clock.t < end && g++ < 200_000) engine.step() }
        init { store.setSettings { it.copy(watching = true, buying = buying, practice = practice) }; engine.budgetOn = false }
        fun add(asin: String, cap: Double, buy: Boolean, stock: Boolean = true, price: Double = 99.99): Product {
            amz.items[asin] = FakeAmazon.Item(stock, price, "Magic: The Gathering Test Product $asin Collector Booster Box")
            val p = Product(id = "id$asin", asin = asin, cap = cap, buy = buy, watch = true)
            store.add(p); return p
        }
        fun p(asin: String) = store.products().first { it.asin == asin }
        fun check(asin: String) = engine.check(p(asin))
    }

    private val results = LinkedHashMap<String, Boolean>()
    /** 2.4: no two labels on one row of the price bar touch (their real widths and a small gap). */
    private fun clear(pm: PriceMarks): Boolean = pm.items.filter { it.above }.groupBy { it.row }.values.all { r ->
        r.sortedBy { pm.centre(it) }.zipWithNext().all { (a, b) -> pm.centre(a) + pm.width(a) / 2 + PriceMarks.GAP <= pm.centre(b) - pm.width(b) / 2 + 1e-9 } }
    private fun t(name: String, f: () -> Boolean) {
        val ok = try { f() } catch (e: Throwable) { println("  $name crashed: $e"); e.printStackTrace(); false }
        results[name] = ok; println((if (ok) "PASS " else "FAIL ") + name)
    }

    fun run(): Map<String, Boolean> {
        results.clear()
        t("01 links and product codes are read") {
            Asin.parse("https://www.amazon.com/Magic-Gathering-Hobbit/dp/B0GWSDDFFJ/ref=sr_1_1?crid=x") == "B0GWSDDFFJ" &&
            Asin.parse("amazon.com/gp/product/B0GXC89N66") == "B0GXC89N66" && Asin.parse("b0gxc89n66") == "B0GXC89N66" &&
            Asin.parse("https://smile.amazon.com/dp/B0GXC89N66?th=1") == "B0GXC89N66" && Asin.parse("https://www.amazon.com/gp/aw/d/B0GXC89N66") == "B0GXC89N66" &&
            Asin.parse("https://www.evil.com/dp/B0GXC89N66") == null && Asin.parse("https://amzn.to/3xYz") == null && Asin.parse("HELLOWORLD") == null &&
            Asin.parse("https://www.amazon.com.evil.com/dp/B0GXC89N66") == null
        }
        t("02 product words match the desktop's titleTokens()") {
            Tokens.fromTitle("Magic: The Gathering | The Hobbit Collector Booster Box | 12 Packs + 1 Foil Box Topper Card | Collectible Trading Card Game") ==
                listOf("hobbit", "collector", "booster", "foil", "topper", "card", "collectible", "trading", "card", "game") &&
            Tokens.fromTitle("  Magic: The Gathering Bloomburrow Bundle – 9 Play Boosters, 30 Lands  ") == listOf("bloomburrow", "bundle", "play", "boosters", "lands") &&
            Tokens.fromTitle("Wizards’ Duskmourn: House of Horror Collector's Booster Display (12 packs)") == listOf("wizards", "duskmourn", "house", "horror", "collector's", "booster", "display")
        }
        t("03 JSON written and read back") {
            val m = mapOf("a" to 1L, "b" to 2.5, "c" to "x\"y\\z\né ", "d" to listOf(true, null, mapOf("e" to -3L)), "f" to emptyMap<String, Any?>())
            MiniJson.read(MiniJson.write(m)) == m && MiniJson.obj("{bad") == null && MiniJson.read("[1e3, -0.5]") == listOf(1000.0, -0.5)
        }
        t("04 products and settings survive a restart; a checkout left running is not running after it") {
            val w = World(); w.add("B0TEST0001", 120.0, true)
            w.store.update("idB0TEST0001") { it.copy(inProgress = true, attempted = true, status = "x") }
            val s2 = Store(w.dir)
            val p = s2.products().single()
            p.asin == "B0TEST0001" && p.cap == 120.0 && p.buy && !p.inProgress && p.attempted && s2.settings().watching
        }
        t("05 out of stock: noted, no message, no checkout") {
            val w = World(); w.add("B0TEST0002", 120.0, true, stock = false); w.check("B0TEST0002")
            w.p("B0TEST0002").status.startsWith("out of stock") && w.said.restocks.isEmpty() && w.amz.begins == 0
        }
        t("06 restock (not set to buy): ONE message per restock; snooze silences") {
            val w = World(); w.add("B0TEST0001", 120.0, false)
            w.check("B0TEST0001"); w.check("B0TEST0001")
            val one = w.said.restocks.size == 1
            w.amz.items["B0TEST0001"]!!.stock = false; w.check("B0TEST0001"); w.amz.items["B0TEST0001"]!!.stock = true; w.check("B0TEST0001")
            val two = w.said.restocks.size == 2
            w.store.setSettings { it.copy(snoozeUntil = w.clock.t + 3 * 3600_000) }
            w.amz.items["B0TEST0001"]!!.stock = false; w.check("B0TEST0001"); w.amz.items["B0TEST0001"]!!.stock = true; w.check("B0TEST0001")
            one && two && w.said.restocks.size == 2 && w.amz.begins == 0
        }
        t("07 over the cap: not bought, no message") {
            val w = World(); w.add("B0TEST0003", 120.0, true, price = 199.99); w.check("B0TEST0003")
            w.amz.begins == 0 && w.said.restocks.isEmpty() && w.p("B0TEST0003").status.contains("over your cap")
        }
        t("08 practice mode: the checkout stops before Place your order; once per restock") {
            val w = World(practice = true); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            val p = w.p("B0TEST0001")
            val first = w.amz.places == 0 && w.amz.replyOk == false && w.said.practice.size == 1 && w.said.practice[0].contains("total \$107.74") && !p.attempted && p.practiceOkAt > 0
            w.check("B0TEST0001")
            first && w.amz.begins == 1 && w.amz.places == 0
        }
        t("09 real buy: lock written BEFORE Place your order, confirmed, found in your orders, then told") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            val p = w.p("B0TEST0001")
            w.amz.lockSeenAtReply == true && w.amz.places == 1 && p.purchased && p.attempted && !p.buy && !p.inProgress &&
                w.said.bought == listOf("B0TEST0001|111-1000000-2000001|true") && w.store.purchases().single().verified
        }
        t("10 one purchase per product: still in stock after the purchase -> no second order") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001"); w.check("B0TEST0001"); w.check("B0TEST0001")
            w.store.update("idB0TEST0001") { it.copy(buy = true) }        // even switched back to Buy without Re-arm
            w.check("B0TEST0001")
            w.amz.places == 1 && w.amz.begins == 1
        }
        t("11 buying switched off: nothing bought, a restock message instead") {
            val w = World(buying = false); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            w.amz.begins == 0 && w.said.restocks.size == 1
        }
        t("12 robot check: never answered; rests; one message; no page opened while resting") {
            val w = World(); w.add("B0TEST0004", 120.0, true); w.amz.items["B0TEST0004"]!!.captcha = true
            w.check("B0TEST0004")
            val g = w.amz.gotoCount
            w.engine.step(); w.engine.step()
            w.store.settings().cooldownUntil > w.clock.t && w.said.needYou.size == 1 && w.amz.gotoCount == g && w.amz.begins == 0
        }
        t("13 Amazon says no order: not placed, may be tried again") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.placeFail = 1; w.check("B0TEST0001")
            val p = w.p("B0TEST0001")
            !p.purchased && !p.attempted && p.fails == 1 && p.status.startsWith("NOT BOUGHT") && w.said.bought.isEmpty()
        }
        t("14 three failed checkouts in one restock: the same offer waits 30 s (1.1.7; until 1.1.6: 10 min) and tells you once") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.placeFail = 3
            w.check("B0TEST0001"); w.check("B0TEST0001"); w.check("B0TEST0001"); w.check("B0TEST0001")
            val p = w.p("B0TEST0001")
            w.amz.begins == 3 && p.lockedUntil > w.clock.t && p.lockedUntil - w.clock.t <= 30_000 && w.said.needYou.count { it.startsWith("Checkout is not finishing") } == 1
        }
        t("15 no confirmation, but the order is in your orders: counted as bought") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.noConfirm = true; w.check("B0TEST0001")
            val p = w.p("B0TEST0001")
            p.purchased && w.said.bought.size == 1 && w.said.bought[0].endsWith("|true")
        }
        t("16 no confirmation and not in your orders: not bought again, you are told to check") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.noConfirm = true
            val orig = w.amz.orders
            w.check("B0TEST0001".also { })
            // (make the order invisible: an order list that does not show it)
            val p0 = w.p("B0TEST0001")
            val w2 = World(); w2.add("B0TEST0001", 120.0, true); w2.amz.noConfirm = true; w2.amz.signinOrders = true; w2.check("B0TEST0001")
            val p = w2.p("B0TEST0001"); w2.store.update(p.id) { it.copy(buy = true) }; w2.check("B0TEST0001")
            orig.size == 1 && p0.purchased && p.attempted && !p.purchased && w2.amz.places == 1 && w2.said.needYou.any { it.startsWith("Check your Amazon orders") }
        }
        t("17 an older order of the same product is not taken for the new one") {
            val w = World(); w.add("B0TEST0001", 120.0, true)
            w.amz.orders.add("111-0000001-0000001" to "B0TEST0001")
            w.engine.readOrders()
            w.amz.noConfirm = true; w.check("B0TEST0001")
            w.said.bought.size == 1 && w.said.bought[0].contains("111-1000001-") && w.store.settings().ordersKnown["B0TEST0001"] == listOf("111-0000001-0000001")
        }
        t("18 order list needs a sign-in: you are told to sign in") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.signinOrders = true; w.engine.readOrders()
            w.said.needYou.any { it.startsWith("Sign in to Amazon") }
        }
        t("19 a page that shows another product: never bought") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.items["B0TEST0001"]!!.wrongPage = true; w.check("B0TEST0001")
            w.amz.begins == 0 && w.p("B0TEST0001").status.startsWith("NOT THIS PRODUCT")
        }
        t("20 Buy now on a restock message: set to buy and bought at once") {
            val w = World(buying = false); w.add("B0TEST0001", 120.0, false); w.check("B0TEST0001")
            w.engine.send(Engine.Cmd.BuyNow("idB0TEST0001")); w.engine.step()
            w.said.restocks.size == 1 && w.amz.places == 1 && w.p("B0TEST0001").purchased
        }
        t("21 a page that never answers: no crash, noted") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.silent = true; w.check("B0TEST0001")
            w.p("B0TEST0001").status == "the page did not answer" && w.amz.begins == 0
        }
        t("22 the product name and words are taken from Amazon's title the first time") {
            val w = World(); w.add("B0TEST0002", 120.0, false, stock = false); w.check("B0TEST0002")
            val p = w.p("B0TEST0002")
            p.name.contains("Test Product B0TEST0002") && p.tokens.contains("collector") && p.forPage()["tokens"] == p.tokens
        }
        t("23 the schedule: each product once per interval, the most overdue first; nothing while watching is off") {
            val w = World(); w.add("B0TEST0001", 120.0, false, stock = false); w.add("B0TEST0002", 120.0, false, stock = false)
            w.engine.step(); w.engine.step()      // (first step reads nothing: no product set to buy -> no order list)
            val a = w.p("B0TEST0001").lastCheck; val b = w.p("B0TEST0002").lastCheck
            val g = w.amz.gotoCount
            w.engine.step()          // both were just looked at: it waits (the test clock jumps)
            val waited = w.amz.gotoCount == g
            w.store.setSettings { it.copy(watching = false) }; val g2 = w.amz.gotoCount; repeat(3) { w.engine.step() }
            a > 0 && b > 0 && waited && w.amz.gotoCount == g2
        }
        t("24 the page gets the product's kind (box / bundle / pack) to check, like the desktop's table row") {
            val p = Product(id = "x", asin = "B0TEST0001", cap = 10.0, kind = "box")
            p.forPage()["rkShape"] == "box" && Product(id = "y", asin = "B0TEST0001", kind = "other").forPage()["rkShape"] == null
        }

        t("25 damaged data files: the app still starts, they are set aside and told") {
            val d = kotlin.io.path.createTempDirectory("rkbad").toFile()
            java.io.File(d, "products.json").writeText("[{\"id\":\"x\", broken")
            java.io.File(d, "settings.json").writeText("{nope")
            java.io.File(d, "purchases.json").writeText("{\"not\":\"a list\"}")
            val st = Store(d)
            st.products().isEmpty() && !st.settings().watching && st.purchases().isEmpty() && java.io.File(d, "products.json.bad").exists() &&
                st.damaged.size == 3 && st.log().last().contains("damaged") && st.add(Product(id = "n", asin = "B0TEST0001", cap = 1.0))
        }
        t("26 Amazon short links (a.co / amzn.to) and shared text are followed to the product; other sites are not") {
            val hops = mapOf("https://a.co/d/abc123" to "https://www.amazon.com/dp/B0GXC89N66?ref=share", "https://amzn.to/3xYz" to "https://a.co/d/abc123",
                "https://a.co/d/evil" to "https://evil.com/dp/B0GXC89N66", "https://a.co/d/loop" to "https://a.co/d/loop")
            val f: (String) -> String? = { hops[it] }
            Asin.resolve("Check out this item on Amazon https://a.co/d/abc123", f) == "B0GXC89N66" && Asin.resolve("amzn.to/3xYz", f) == "B0GXC89N66" &&
                Asin.resolve("https://a.co/d/evil", f) == null && Asin.resolve("https://a.co/d/loop", f) == null && Asin.resolve("https://a.co/d/none", f) == null &&
                Asin.resolve("https://bit.ly/x", f) == null && Asin.resolve("B0GXC89N66", f) == "B0GXC89N66"
        }
        t("27 no internet: no page opened; told once after 10 minutes") {
            val w = World(net = null); w.add("B0TEST0001", 120.0, true)
            repeat(60) { w.engine.step() }       // (each waits 15 s on the test clock = 15 minutes)
            w.amz.gotoCount == 0 && w.said.needYou.count { it.startsWith("No internet") } == 1
        }
        t("28 Wi-Fi only on mobile data: no page opened; on Wi-Fi it looks again") {
            val w = World(net = "mobile"); w.add("B0TEST0002", 120.0, false, stock = false); w.store.setSettings { it.copy(wifiOnly = true) }
            repeat(5) { w.engine.step() }
            val none = w.amz.gotoCount == 0
            w.net = "wifi"; repeat(3) { w.engine.step() }
            none && w.amz.gotoCount > 0
        }
        t("29 Amazon not loading 10 times in a row: you are told once") {
            val w = World(); w.add("B0TEST0002", 120.0, false, stock = false); w.amz.loadFails = true
            repeat(15) { w.check("B0TEST0002") }
            w.said.needYou.count { it.startsWith("Amazon is not loading") } == 1 && w.p("B0TEST0002").status == "the page did not load"
        }
        t("30 Amazon asks to sign in at the checkout: you are told to sign in; nothing ordered") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.signinCheckout = true; w.check("B0TEST0001")
            w.amz.places == 0 && w.said.needYou.any { it.startsWith("Sign in to Amazon") } && !w.p("B0TEST0001").attempted
        }
        t("31 the product is removed while it is being bought: no crash, the purchase is still recorded") {
            val w = World(); w.add("B0TEST0001", 120.0, true)
            val s0 = w.store
            w.amz.store = null
            val p = w.p("B0TEST0001")
            // remove it at the moment Place your order is allowed
            val amz2 = object : Page by w.amz {
                override fun ask(msg: Map<String, Any?>, timeoutMs: Long): Map<String, Any?>? {
                    if (msg["bb"] == "reply") s0.remove(p.id)
                    return w.amz.ask(msg, timeoutMs)
                }
            }
            val e2 = Engine(w.store, amz2, w.said, w.clock)
            e2.check(p)
            w.amz.places == 1 && w.store.purchases().size == 1 && w.said.bought.size == 1
        }
        t("32 Re-arm after a purchase: it may be bought again (a new order)") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            w.store.update("idB0TEST0001") { it.copy(purchased = false, attempted = false, buy = true, orderNumber = null) }
            w.amz.items["B0TEST0001"]!!.stock = false; w.check("B0TEST0001"); w.amz.items["B0TEST0001"]!!.stock = true; w.check("B0TEST0001")
            w.amz.places == 2 && w.store.purchases().size == 2 && w.said.bought.all { it.endsWith("|true") }
        }
        t("33 the price cap is never raised by the app, and a cap of 0 never buys") {
            val w = World(); w.add("B0TEST0001", 0.0, true, price = 0.0); w.check("B0TEST0001")
            w.amz.begins == 0 && w.p("B0TEST0001").cap == 0.0
        }
        t("34 Amazon wants a sign-in: told ONCE, no checkout tries until the sign-in browser was used (or 1 hour)") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.signinCheckout = true
            w.check("B0TEST0001"); w.check("B0TEST0001"); w.check("B0TEST0001")
            val once = w.said.needYou.count { it.startsWith("Sign in to Amazon") } == 1 && w.amz.begins == 1
            w.store.setSettings { it.copy(signinNeededAt = 0) }; w.amz.signinCheckout = false      // (you signed in)
            w.check("B0TEST0001")
            once && w.amz.places == 1
        }
        t("35 the sign-in hold ends by itself after 1 hour") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.signinCheckout = true; w.check("B0TEST0001")
            w.amz.signinCheckout = false; w.clock.t += 61 * 60_000L; w.check("B0TEST0001")
            w.amz.places == 1
        }
        t("36 report: a private code made once and kept; the whole log sent as a file") {
            val w = World(); val c1 = Report.code(w.store); val c2 = Report.code(Store(w.dir))
            val sent = ArrayList<Triple<String, Map<String, String>, ByteArray>>()
            val ok = Report.send(w.store, "Restalker Mobile report", "LOG " + "x".repeat(200_000) + " END", "sent by you") { u, h, b -> sent.add(Triple(u, h, b)); 200 }
            Report.valid(c1) && c1 == c2 && ok && sent.single().first == "https://ntfy.sh/$c1" && sent.single().second["Filename"] == "restalker-mobile-report.txt" &&
                String(sent.single().third).endsWith(" END") && w.store.log().last().contains("Report sent")
        }
        t("37 report: no internet -> told, no crash; automatic reports at most every 2 hours and only when on") {
            val w = World()
            var tries = 0
            val bad = Report.send(w.store, "t", "x", "y", retryMs = 1) { _, _, _ -> tries++; throw java.io.IOException("no internet") }
            val s0 = w.store.settings().copy(reportAt = 1_000_000L)
            !bad && tries == 3 && w.store.log().last().let { it.contains("not taken by the message service") && it.contains("IOException: no internet") } && Report.autoDue(s0, 1_000_000L + 121 * 60_000L) &&
                !Report.autoDue(s0, 1_000_000L + 100 * 60_000L) && !Report.autoDue(s0.copy(autoReport = false), 9_000_000_000L)
        }
        t("38 a checkout that does not buy is a problem (a report may go); its Amazon messages are in the log") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.placeFail = 1; w.check("B0TEST0001")
            w.said.problems.size == 1 && w.said.problems[0].contains("not bought") && w.store.log().any { it.contains("checkout step: DEFINITE_SUBMISSION_FAILURE") }
        }
        t("39 report: a report you send does not hold back the automatic one; a refusal for a moment is tried again") {
            val w = World(); var n = 0
            val ok = Report.send(w.store, "t", "x", "sent by you", retryMs = 1) { _, _, _ -> n++; if (n < 3) 503 else 200 }
            ok && n == 3 && Report.autoDue(w.store.settings(), System.currentTimeMillis())
        }
        t("40 link code: read, refused when wrong; sealed posts open only with the secret") {
            val c = LinkCrypto.make(); val (ch, sec) = LinkCrypto.parse(c)!!
            val w = LinkCrypto.seal(sec, "{\"a\":\"B0TEST0001\",\"x\":\"é ✓\"}")
            ch.startsWith("rkl-") && LinkCrypto.parse("RK1.abc") == null && LinkCrypto.parse(c + "x") == null && LinkCrypto.parse(null) == null &&
                LinkCrypto.unseal(sec, w) == "{\"a\":\"B0TEST0001\",\"x\":\"é ✓\"}" && LinkCrypto.unseal(ByteArray(32), w) == null &&
                LinkCrypto.unseal(sec, w.substring(0, 12) + (if (w[12] == 'A') 'B' else 'A') + w.substring(13)) == null && LinkCrypto.unseal(sec, "hello") == null && !w.contains("B0TEST0001")
        }
        t("41 a wrong link code is explained, nothing changes") {
            val w = World(); val l = Link(w.store, object : LinkNet { override fun post(url: String, body: String, asFile: Boolean) = 200; override fun get(url: String) = "" })
            l.connect("https://example.com/not-a-code") != null && !l.linked() && l.cycle() == "not linked" && !l.desktopBuys()
        }
        t("42 linked desktop buys: this phone does not check out, stands by every 10 min, no restock message for a Buy product") {
            val w = World(desk = true); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            w.amz.begins == 0 && w.said.restocks.isEmpty() && w.store.log().any { it.contains("the linked desktop buys it") } &&
                run { w.clock.t += 2 * 60_000; w.amz.gotoCount = 0; w.engine.step(); w.amz.gotoCount == 0 && w.said.last.contains("stands by") }
        }
        t("43 desktop stopped / silent: this phone buys again") {
            val w = World(desk = true); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            w.desk = false; w.clock.t += 120_000; w.check("B0TEST0001")
            w.amz.places == 1
        }
        t("44 Buy now on the phone's message buys at once even while the desktop buys") {
            val w = World(desk = true); w.add("B0TEST0001", 120.0, false); w.check("B0TEST0001")
            w.engine.send(Engine.Cmd.BuyNow(w.p("B0TEST0001").id)); w.engine.step()
            w.amz.places == 1
        }
        t("45 home screen groups: the set from the title; the desktop's year / set when given") {
            Groups.setOf("Magic: The Gathering Nauctis: The Sunken Realm Collector Booster Display") == "Nauctis: The Sunken Realm" &&
            Groups.setOf("Magic: The Gathering | The Hobbit Collector Booster Box | 12 Packs") == "The Hobbit" &&
            Groups.setOf("MTG Star Trek Collector Booster Box") == "Star Trek" && Groups.setOf("Dragon Shield Sleeves") == "Dragon Shield Sleeves" &&
            Groups.setOf("Collector Booster Box") == "Other" &&
            Groups.of(Product(id = "x", asin = "B0TEST0001", name = "MTG Star Trek Collector Booster Box")) == (Groups.MINE to "Star Trek") &&
            Groups.of(Product(id = "x", asin = "B0TEST0001", name = "n", year = "2026", set = "Star Trek")) == ("2026" to "Star Trek") &&
            listOf("2025", Groups.MINE, "2026", "Other products").sortedBy { Groups.yearRank(it) } == listOf("2026", "2025", "Other products", Groups.MINE)
        }
        t("46 the product's picture is taken from its page once (Amazon's own image server only)") {
            val w = World(); w.add("B0TEST0001", 120.0, false); w.check("B0TEST0001")
            val ok1 = w.p("B0TEST0001").image == "https://m.media-amazon.com/images/I/B0TEST0001.jpg"      // (1.8: kept in its plain form)
            val w2 = World(); w2.amz.pictureUrl = "https://evil.example/x.jpg"; w2.add("B0TEST0002", 120.0, false); w2.check("B0TEST0002")
            ok1 && w2.p("B0TEST0002").image.isEmpty()
        }
        t("47 Buy 2: bought twice in separate orders, then stops; Buy 1 stays one order") {
            val w = World(); w.add("B0TEST0001", 120.0, true)
            w.store.update("idB0TEST0001") { it.copy(qty = 2, qtySince = w.clock.t - 1) }
            w.check("B0TEST0001"); val after1 = w.p("B0TEST0001")
            w.clock.t += 60_000; w.check("B0TEST0001")
            w.clock.t += 60_000; w.check("B0TEST0001")
            after1.buy && !after1.purchased && w.amz.places == 2 && w.p("B0TEST0001").purchased && !w.p("B0TEST0001").buy
        }
        t("48 in stock over the cap counts as in stock; the linked desktop's newer look wins") {
            val w = World(); w.add("B0TEST0001", 50.0, false, price = 99.99); w.check("B0TEST0001")
            val p = w.p("B0TEST0001")
            val over = p.overCap && p.inStock && p.stock().first == "over"
            val d = p.copy(dSt = "out", dPr = null, dAt = p.lastCheck + 1000)
            val older = p.copy(dSt = "in", dAt = p.lastCheck - 1000)
            over && d.stock().first == "out" && !d.inStock && older.stock().first == "over"
        }
        t("49 a picture for a product that is not watched: one look, Wi-Fi only, not again for a day") {
            val w = World(net = "mobile"); w.add("B0TEST0002", 50.0, false); w.store.update("idB0TEST0002") { it.copy(watch = false) }
            w.add("B0TEST0001", 120.0, false); w.check("B0TEST0001")
            w.clock.t += 5_000; w.amz.gotoCount = 0; w.engine.step()
            val noMobile = w.amz.gotoCount == 0 && w.p("B0TEST0002").image.isEmpty()
            w.net = "wifi"; w.clock.t += 5_000; w.engine.step()
            val got = w.p("B0TEST0002").image.contains("B0TEST0002")
            w.store.update("idB0TEST0002") { it.copy(image = "") }; w.amz.gotoCount = 0; w.clock.t += 5_000; w.engine.step()
            noMobile && got && w.amz.gotoCount == 0
        }
        t("50 linked: the desktop's purchase from BEFORE the link does not mark the product bought here; one after the link turns Buy off") {
            val w = World()
            var posts = ArrayList<String>()
            val code = LinkCrypto.make(); val (ch, sec) = LinkCrypto.parse(code)!!
            val inbox = ArrayList<String>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = inbox.joinToString("\n")
            }
            val l = Link(w.store, net) { w.clock.t }
            l.connect(code)
            val linkedAt = w.clock.t / 1000.0
            fun desk(ba: Double, t: Double) {
                val o = mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to t, "amz" to true, "items" to listOf(mapOf("a" to "B0TEST0005", "n" to "Old Buy",
                    "c" to 80.0, "b" to true, "w" to true, "k" to "bundle", "t" to t, "g" to false, "ba" to ba)))
                inbox.add(MiniJson.write(mapOf("event" to "message", "id" to "m${inbox.size + 1}", "time" to t, "message" to LinkCrypto.seal(sec, MiniJson.write(o)))))
            }
            desk(linkedAt - 30 * 86400, 2.0); l.cycle()
            val p1 = w.p("B0TEST0005")
            w.clock.t += 60_000; desk(w.clock.t / 1000.0, w.clock.t / 1000.0); l.cycle()
            val p2 = w.p("B0TEST0005")
            !p1.purchased && p1.buy && !p2.purchased && !p2.buy
        }
        // ---------------- 1.7: pictures (owner: "The pictures aren't populating still") and the self-check (owner: "The error report didn't automatically send")
        val RAW = "https://m.media-amazon.com/images/I/81Xk2+abcL._AC_SL1500_.jpg"
        val I = "https://m.media-amazon.com/images/I/81Xk2+abcL.jpg"           // (1.8: the plain form a picture is kept in)
        val GREY = "https://images-na.ssl-images-amazon.com/images/G/01/x-locale/common/grey-pixel.gif"
        val LOGO = "https://m.media-amazon.com/images/G/01/social_share/amazon_logo._CB633267191_.png"
        t("70_pics_every_form_of_a_product_picture_becomes_its_plain_form") { listOf(RAW, I, "http://m.media-amazon.com/images/I/81Xk2+abcL._AC_SX679_.jpg",
            "//m.media-amazon.com/images/I/81Xk2+abcL._AC_UL495_SR495,495_.jpg", "https://images-na.ssl-images-amazon.com/images/I/81Xk2+abcL.png",
            "https://ecx.images-amazon.com/images/I/81Xk2+abcL._SL500_.webp", "https://m.media-amazon.com/images/I/81Xk2+abcL._AC_SX300_SY300_QL70_FMwebp_.avif",
            "https://m.media-amazon.com/images/I/81Xk2+abcL._AC_SL1500_.jpg?crop=1", " $RAW ", "https://m.media-amazon.com/images/I/81Xk2+abcL._AC_SL1500_.JPG").all { Pics.canon(it) == I } &&
            Pics.valid(I) && !Pics.valid(RAW) }
        t("71_pics_grey_pixel_logo_css_js_never") { listOf(GREY, LOGO, "https://m.media-amazon.com/images/I/61+btpCHNOL.css?AUIClients/VSEComponentAssets",
            "https://m.media-amazon.com/images/I/61xJcNKKLXL.js?AUIClients/AmazonUIjQuery", "https://m.media-amazon.com/images/I/21-lHLRbUgL._RC|51fSDNsfwdL.css_.css?AUIClients/AmazonUI")
            .none { Pics.canon(it) != null || Pics.valid(it) || Pics.validAny(it) } }
        t("72_pics_lookalike_hosts_refused") { listOf("https://m.media-amazon.com.evil.example/images/I/81Xk2abc.jpg", "https://evil.example/images/I/81Xk2abc.jpg",
            "https://evil.example/x?u=https://m.media-amazon.com/images/I/81Xk2abc.jpg", "https://m.media-amazon.com/images/I/" + "x".repeat(450) + ".jpg",
            "https://m.media-amazon.com/images/I/ab.jpg", "", "javascript:alert(1)", "ftp://m.media-amazon.com/images/I/81Xk2abc.jpg").none { Pics.canon(it) != null } && Pics.canon(null) == null }
        t("73_pics_small_version") { Pics.small(I) == "https://m.media-amazon.com/images/I/81Xk2+abcL._AC_SL240_.jpg" && Pics.small(RAW) == Pics.small(I) &&
            Pics.tries(I) == listOf("https://m.media-amazon.com/images/I/81Xk2+abcL._AC_SL240_.jpg", I) &&
            Pics.small("https://target.scene7.com/is/image/Target/x") == "https://target.scene7.com/is/image/Target/x" }
        t("74_pics_other_stores_only_from_desktop") { Pics.validAny("https://target.scene7.com/is/image/Target/GUEST_1?wid=200") && !Pics.valid("https://target.scene7.com/is/image/Target/GUEST_1")
            && Pics.validAny("https://pisces.bbystatic.com/image2/BestBuy_US/images/products/6686/6686924_sd.jpg") && !Pics.validAny("https://evil.example/x.jpg")
            && Pics.desk(RAW) == I && Pics.desk("https://evil.example/x.jpg") == null
            && Pics.validAny("https://tcgplayer-cdn.tcgplayer.com/product/12345_200w.jpg") && Pics.validAny("https://i5.walmartimages.com/seo/x.jpeg?odnHeight=192")
            && !Pics.validAny("https://tcgplayer.com.evil.example/x.jpg") && !Pics.validAny("http://tcgplayer-cdn.tcgplayer.com/x.jpg") }
        t("75_kept_pictures_put_in_plain_form_placeholder_dropped") {
            val p = Product.fromMap(Product("a", "B0TEST0070", image = GREY, picTriedAt = 99).toMap())!!
            val q = Product.fromMap(Product("a", "B0TEST0070", image = "https://m.media-amazon.com/images/I/810ZB7WLddL._AC_UL495_SR495,495_.jpg", picTriedAt = 99).toMap())!!
            val r = Product.fromMap(Product("a", "B0TEST0070", dImg = "https://evil.example/x.jpg").toMap())!!
            val d = Product.fromMap(Product("a", "B0TEST0070", dImg = RAW).toMap())!!
            p.image == "" && p.picTriedAt == 0L && q.image == "https://m.media-amazon.com/images/I/810ZB7WLddL.jpg" && q.picTriedAt == 99L && r.dImg == "" && d.dImg == I }
        t("76_shown_own_first_then_desktop") {
            val d = "https://target.scene7.com/is/image/Target/GUEST_1"
            Pics.shown(Product("a", "B0TEST0071", image = I, dImg = d)) == listOf(d, I) && Pics.shown(Product("a", "B0TEST0071", dImg = d)) == listOf(d) &&
                Pics.shown(Product("a", "B0TEST0071", image = GREY)).isEmpty() && Pics.shown(Product("a", "B0TEST0071", image = I, dImg = I)) == listOf(I) }
        t("77_short_name_for_diagnostics") { Pics.short(I) == "81Xk2+abcL.jpg" && Pics.short("https://target.scene7.com/is/x") == "target.scene7.com" }
        val now0 = 1_800_000_000_000L
        fun hin(vararg ps: Product, f: (HealthIn) -> HealthIn = { it }) = f(HealthIn(now = now0, products = ps.toList(), purchases = emptyList(), settings = Settings()))
        t("78_health_nothing_wrong") { Health.check(hin(Product("a", "B0TEST0072", image = I))).isEmpty() }
        t("79_health_pictures_do_not_load") {
            val r = Health.check(hin(Product("a", "B0TEST0072", image = I)) { it.copy(picFails = { 2 }, picStatus = { "failed: the picture server answered 403" }) })
            r.size == 1 && r[0].first == "pics-load" && r[0].second.contains("403") && r[0].second.contains("B0TEST0072") }
        t("80_health_one_failure_is_not_a_problem_yet") { Health.check(hin(Product("a", "B0TEST0072", image = I)) { it.copy(picFails = { 1 }) }).isEmpty() }
        t("81_health_desktop_picture_that_loads_is_fine") {
            val d = "https://target.scene7.com/is/image/Target/GUEST_1"
            Health.check(hin(Product("a", "B0TEST0072", image = I, dImg = d)) { it.copy(picFails = { u -> if (u == I) 3 else 0 }) }).isEmpty() }
        t("82_health_no_picture_on_page") {
            val r = Health.check(hin(Product("a", "B0TEST0073", lastCheck = 5)) { it.copy(picInfo = { "els=1 src-,meta- url=/dp/B0TEST0073" }) })
            r.map { it.first } == listOf("pics-missing") && r[0].second.contains("src-") }
        t("83_health_not_looked_yet_or_found_is_fine") { Health.check(hin(Product("a", "B0TEST0073"))).isEmpty() &&
            Health.check(hin(Product("a", "B0TEST0073", image = I)) { it.copy(picInfo = { "found" }) }).isEmpty() }
        val wOn = Settings(watching = true, intervalSec = 90)
        t("84_health_service_stopped") { Health.check(hin(Product("a", "B0TEST0074", image = I)) { it.copy(settings = wOn) }).map { it.first } == listOf("service") }
        t("85_health_stalled_and_its_exceptions") {
            val p = Product("a", "B0TEST0074", image = I, lastCheck = now0 - 20 * 60_000)
            val base = { x: HealthIn -> x.copy(settings = wOn, serviceRunning = true, serviceSince = now0 - 3_600_000) }
            Health.check(hin(p, f = base)).map { it.first } == listOf("stalled") &&
                Health.check(hin(p) { base(it).copy(deskBuys = true) }).isEmpty() &&            // (the desktop buys: a look every 30 min)
                Health.check(hin(p) { base(it).copy(net = null) }).isEmpty() &&
                Health.check(hin(p) { base(it).copy(net = "mobile", settings = wOn.copy(wifiOnly = true)) }).isEmpty() &&
                Health.check(hin(p) { base(it).copy(busy = true) }).isEmpty() &&
                Health.check(hin(p) { base(it).copy(settings = wOn.copy(cooldownUntil = now0 + 1)) }).isEmpty() &&
                Health.check(hin(p) { base(it).copy(serviceSince = now0 - 60_000) }).isEmpty() &&      // (just started)
                Health.check(hin(p.copy(lastCheck = now0 - 60_000), f = base)).isEmpty() &&
                Health.check(hin(p.copy(watch = false), f = base)).isEmpty() }
        t("86_health_link_data_latch_crash") {
            val r = Health.check(hin(Product("a", "B0TEST0075", image = I, purchased = true)) {
                it.copy(linked = true, linkFailsInRow = 12, linkLast = "read failed: timeout", mbPerHour = 79.0, hoursWatching = 2.0, crash = "java.lang.IllegalStateException: x\n at y") })
            r.map { it.first } == listOf("crash", "link", "data", "latch") && r[0].second.contains("IllegalStateException") }
        t("87_health_bought_with_record_and_low_data_fine") {
            Health.check(hin(Product("a", "B0TEST0075", image = I, purchased = true)) {
                it.copy(purchases = listOf(Purchase(1, "B0TEST0075", "x", 1.0, "111-1", true)), mbPerHour = 79.0, hoursWatching = 0.5, linked = true, linkFailsInRow = 9) }).isEmpty() }
        t("88_due_waits_10_min_then_once_a_day_crash_at_once") {
            val seen = HashMap<String, Long>(); val rep = HashMap<String, Long>()
            val pr = listOf("stalled" to "x", "crash" to "c")
            val a = Health.due(pr, seen, rep, now0)                                   // crash at once, stalled not yet
            val b = Health.due(pr, seen, rep, now0 + 9 * 60_000)
            val c = Health.due(pr, seen, rep, now0 + 10 * 60_000)
            rep["stalled"] = now0 + 10 * 60_000; rep["crash"] = now0
            val d = Health.due(pr, seen, rep, now0 + 3_600_000)                       // reported: not again within a day
            val e = Health.due(listOf(), seen, rep, now0 + 3_700_000)                 // gone: forgotten
            val forgot = seen.isEmpty()
            val f = Health.due(listOf("stalled" to "x"), seen, rep, now0 + 25 * 3_600_000)   // back a day later: waits 10 min again
            val g = Health.due(listOf("stalled" to "x"), seen, rep, now0 + 25 * 3_600_000 + 10 * 60_000)
            a.map { it.first } == listOf("crash") && b.map { it.first } == listOf("crash") && c.map { it.first } == listOf("stalled", "crash") &&
                d.isEmpty() && e.isEmpty() && forgot && f.isEmpty() && g.map { it.first } == listOf("stalled") }
        t("89_link_takes_the_desktop_picture") {
            val w = World()
            w.store.add(Product("p1", "B0TEST0076", name = "Pic Test", cap = 50.0))
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val inbox = ArrayList<String>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int = 200
                override fun get(url: String): String = inbox.joinToString("\n")
            }
            val l = Link(w.store, net) { w.clock.t }
            l.connect(code)
            fun desk(im: String?, t: Double) {
                val it = linkedMapOf<String, Any?>("a" to "B0TEST0076", "n" to "Pic Test", "c" to 50.0, "b" to false, "w" to true, "k" to "box", "t" to 1.0, "g" to false, "ba" to 0,
                    "st" to "out", "pr" to null, "ss" to t)
                if (im != null) it["im"] = im
                val o = mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to t, "amz" to true, "items" to listOf(it))
                inbox.add(MiniJson.write(mapOf("event" to "message", "id" to "m${inbox.size + 1}", "time" to t, "message" to LinkCrypto.seal(sec, MiniJson.write(o)))))
            }
            val d = "https://pisces.bbystatic.com/image2/BestBuy_US/images/products/6686/6686924_sd.jpg"
            desk(d, w.clock.t / 1000.0); l.cycle(); val a = w.p("B0TEST0076").dImg
            w.clock.t += 60_000; desk("https://evil.example/x.jpg", w.clock.t / 1000.0); l.cycle(); val b = w.p("B0TEST0076").dImg
            w.clock.t += 60_000; desk(d, w.clock.t / 1000.0); l.cycle()
            w.clock.t += 60_000; desk(null, w.clock.t / 1000.0); l.cycle(); val c = w.p("B0TEST0076").dImg      // (an older desktop: kept)
            a == d && b == "" && c == d }
        // ---------------- 1.7: the app updates itself (owner: "Why do i have to manually download everything still?")
        val SHA = "a".repeat(64)
        fun note(code: Any?, apk: String = "https://github.com/Restalker-app/app/releases/download/mobile-v1.8/restalker-mobile-1.8.apk", sha: String? = SHA, v: String? = "1.8") =
            MiniJson.write(linkedMapOf("version" to v, "code" to code, "apk" to apk, "sha256" to sha))
        t("90_update_newer_taken") { UpdatePlan.parse(note(9), 8)?.let { it.code == 9L && it.version == "1.8" && it.sha256 == SHA } == true }
        t("91_update_same_or_older_ignored") { UpdatePlan.parse(note(8), 8) == null && UpdatePlan.parse(note(6), 8) == null }
        t("92_update_only_from_the_programs_own_releases") { listOf("https://evil.example/restalker.apk", "http://github.com/Restalker-app/app/releases/download/mobile-v1.8/restalker-mobile-1.8.apk",
            "https://github.com/someoneelse/app/releases/download/mobile-v1.8/restalker-mobile-1.8.apk", "https://github.com/Restalker-app/app/releases/download/mobile-v1.8/../../restalker-mobile-1.8.apk",
            "https://github.com/Restalker-app/app/releases/download/mobile-v1.8/restalker-mobile-1.8.apk?u=1", "https://github.com/Restalker-app/app/releases/download/mobile-v1.8/restalker-mobile-1.8.zip",
            "https://github.com/Restalker-app/app/releases/download/mobile-v1.8.evil.example/restalker-mobile-1.8.apk", "https://github.com/Restalker-app/app/releases/download/mobile-v1.8/x.apk",
            "https://github.com/Restalker-app.evil.example/app/releases/download/mobile-v1.8/restalker-mobile-1.8.apk", "https://github.com/Restalker-app/a/b/releases/download/mobile-v1.8/restalker-mobile-1.8.apk",
            "https://github.com/Restalker-app/app/releases/download/mobile-v1.8/restalker-mobile-1.9.apk",
            "https://github.com/stevenmanuel01-cloud/Restalker/releases/download/mobile-v1.8/restalker-mobile-1.8.apk"
        ).all { UpdatePlan.parse(note(9, apk = it), 8) == null } &&
            // (the project may be renamed inside Restalker's own organisation: its releases are still the program's own)
            UpdatePlan.parse(note(9, apk = "https://github.com/Restalker-app/Restalker/releases/download/mobile-v1.8/restalker-mobile-1.8.apk"), 8) != null }
        t("93_update_needs_a_real_fingerprint") { listOf(null, "", "abc", "g".repeat(64), "a".repeat(63)).all { UpdatePlan.parse(note(9, sha = it), 8) == null } &&
            UpdatePlan.parse(note(9, sha = "A".repeat(64)), 8)?.sha256 == SHA }
        t("94_update_odd_notes_ignored") { listOf(null, "", "not json", "[]", note(null), note("9x"), note(9, v = null), note(9, v = "1.8; rm"), note(5000), note(9, apk = "")).all { UpdatePlan.parse(it, 8) == null } }
        t("95_update_never_during_a_purchase") { UpdatePlan.canInstallNow(listOf(Product("a", "B0TEST0090")), "idle") && UpdatePlan.canInstallNow(emptyList(), null) &&
            !UpdatePlan.canInstallNow(listOf(Product("a", "B0TEST0090", inProgress = true)), "idle") && !UpdatePlan.canInstallNow(emptyList(), "buying Star Trek") &&
            !UpdatePlan.canInstallNow(emptyList(), "at the checkout") && !UpdatePlan.canInstallNow(emptyList(), "checking out Star Trek (practice)") && UpdatePlan.canInstallNow(emptyList(), "looking at Star Trek Buy Box") }
        t("96_update_failure_goes_into_the_selfcheck") { Health.check(hin(Product("a", "B0TEST0091", image = I)) { it.copy(updateFail = "update download failed: answer 404") })
            .map { it.first } == listOf("update") }
        t("97_settings_update_by_itself_on_by_default_and_kept") { Settings.fromMap(null).autoUpdate && Settings.fromMap(emptyMap()).autoUpdate &&
            !Settings.fromMap(Settings(autoUpdate = false).toMap()).autoUpdate }
        // ---------------- 1.9 (the 1.8 report: one picture id - a 404 on Amazon's picture server - was taken for 7 different products)
        val B = "https://m.media-amazon.com/images/I/31uI7WnC0LL.jpg"
        t("98_picture_of_another_product_or_bad_never_taken") {
            val ps = listOf(Product("a", "B0TEST0098", image = B), Product("b", "B0TEST0099"))
            Pics.choose(listOf(B, RAW), "B0TEST0099", ps, emptySet()) == I && Pics.choose(listOf(B), "B0TEST0099", ps, emptySet()) == null &&
                Pics.choose(listOf(B), "B0TEST0098", ps, emptySet()) == B && Pics.choose(listOf(RAW, B), "B0TEST0099", ps, setOf("81Xk2+abcL")) == null &&
                Pics.choose(listOf(null, "junk", RAW), "B0TEST0099", ps, emptySet()) == I && Pics.id(RAW) == "81Xk2+abcL" }
        t("99_repair_drops_shared_and_404_pictures") {
            val ps = listOf(Product("a", "B0TEST0101", image = B), Product("b", "B0TEST0102", image = B), Product("c", "B0TEST0103", image = I),
                Product("d", "B0TEST0104", image = "https://m.media-amazon.com/images/I/41goodPicL.jpg"))
            val (bad, ids) = Pics.repair(ps, { u -> if (u == I) "failed: the picture server answered 404" else "ok" }, { u -> if (u == I) 2 else 0 })
            val (bad2, ids2) = Pics.repair(ps.drop(2), { u -> if (u == I) "failed: no internet" else "ok" }, { 5 })
            bad == setOf("31uI7WnC0LL", "81Xk2+abcL") && ids.toSet() == setOf("a", "b", "c") && bad2.isEmpty() && ids2.isEmpty() }
        // ---------------- 2.0 (owner's notes of Nov 17)
        t("100_price_bar_ticks_and_rows") {
            val pm = PriceMarks.of(399.99, 380.0, 455.88, 410.0)
            val k = pm.items.map { it.kind }
            val near = clear(pm)
            k.containsAll(listOf("zero", "msrp", "tcg", "cap", "now")) && pm.items.first { it.kind == "now" }.label == "Now \$400" && pm.frac(0.0) == 0f &&
                pm.frac(455.88) < 1f && near && PriceMarks.of(null, 90.0, null, null).items.map { it.kind } == listOf("zero", "cap") &&
                PriceMarks.of(1299.0, 1200.0, null, null).items.first { it.kind == "cap" }.label == "Cap \$1,200" }
        t("101_practice_over_the_cap_runs_and_never_orders") {
            val w = World(practice = false); w.add("B0TEST0201", 50.0, buy = false, price = 99.99)
            w.engine.send(Engine.Cmd.Practice("idB0TEST0201")); w.engine.step()
            w.amz.begins == 1 && w.amz.places == 0 && w.amz.replyOk == false && w.said.practice.any { it.contains("stopped") } && w.p("B0TEST0201").cap == 50.0 &&
                !w.p("B0TEST0201").attempted && !w.p("B0TEST0201").purchased }
        t("102_practice_out_of_stock_explains") {
            val w = World(); w.add("B0TEST0202", 50.0, buy = false, stock = false)
            w.engine.send(Engine.Cmd.Practice("idB0TEST0202")); w.engine.step()
            w.amz.begins == 0 && w.said.practice.any { it.contains("in stock (at any price)") } }
        t("103_practice_with_any_item_not_kept_not_bought") {
            val w = World(practice = false)
            w.amz.items["B0TEST0203"] = FakeAmazon.Item(true, 12.99, "Dragon Shield Matte Sleeves Black 100 count")
            w.engine.send(Engine.Cmd.PracticeAny("B0TEST0203")); w.engine.step()
            w.amz.begins == 1 && w.amz.places == 0 && w.store.products().none { it.asin == "B0TEST0203" } && w.said.practice.any { it.contains("stopped") } }
        t("104_practice_with_any_item_already_in_the_list_uses_it") {
            val w = World(practice = false); w.add("B0TEST0204", 500.0, buy = true, price = 99.99)
            w.engine.send(Engine.Cmd.PracticeAny("B0TEST0204")); w.engine.step()
            w.amz.begins == 1 && w.amz.places == 0 && w.store.products().count { it.asin == "B0TEST0204" } == 1 && !w.p("B0TEST0204").attempted }
        t("105_two_phones_one_buyer_and_a_phone_is_never_taken_for_the_desktop") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val posts = ArrayList<String>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = posts.mapIndexed { i, b -> MiniJson.write(mapOf("event" to "message", "id" to "m$i", "time" to 1.8e9 + i, "message" to b)) }.joinToString("\n")
            }
            val wa = World(); val wb = World()
            var aBuys = true
            val la = Link(wa.store, net, { mapOf("amz" to aBuys, "av" to 10L) }) { wa.clock.t }
            val lb = Link(wb.store, net, { mapOf("amz" to true, "av" to 10L) }) { wb.clock.t }
            la.connect(code); lb.connect(code)
            la.cycle(); lb.cycle(); la.cycle(); lb.cycle()
            val one = la.otherPhoneBuys() != lb.otherPhoneBuys()
            val noDesk = !la.desktopBuys() && !lb.desktopBuys() && la.state().second.contains("waiting for the desktop") && la.otherPhones() == 1
            // the desktop buys: both stand by
            val o = mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0, "amz" to true, "items" to emptyList<Any>())
            posts.add(LinkCrypto.seal(sec, MiniJson.write(o)))
            la.cycle(); lb.cycle()
            val bothStand = la.othersBuy() && lb.othersBuy()
            // the first phone does not buy (Buy off there): the other one is the buyer when the desktop stops
            val bye = mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0, "amz" to true, "bye" to true, "items" to emptyList<Any>())
            posts.add(LinkCrypto.seal(sec, MiniJson.write(bye)))
            aBuys = false; la.touched(); la.cycle(); lb.cycle(); la.cycle()
            one && noDesk && bothStand && !lb.othersBuy() }
        t("106_every_product_field_kept_over_a_restart") {
            // (a regression guard: 1.8 / 1.9 lost Buy 1/2/3 at every start - a line of the reading code had become a comment)
            val p = Product(id = "x1", asin = "B0TEST0106", name = "N", cap = 12.5, kind = "box", watch = false, buy = true, tokens = listOf("a", "b"),
                status = "s", price = 9.5, lastCheck = 11, buyable = true, episodeStart = 12, alertedEpisode = 13, inProgress = true, attempted = true,
                purchased = true, submittedAt = 14, orderNumber = "111-1", fails = 2, failEpisode = 15, lockedUntil = 16, practiceOkAt = 17, year = "2026",
                set = "S", image = "https://m.media-amazon.com/images/I/81Xk2abcL.jpg", qty = 3, qtySince = 18, overCap = true, dSt = "over", dPr = 7.5,
                dAt = 19, msrp = 20.0, tcg = 21.0, others = listOf(mapOf("s" to "Target", "st" to "in", "pr" to 1.5, "at" to 22L)), picTriedAt = 23,
                dImg = "https://tcgplayer-cdn.tcgplayer.com/product/1_200w.jpg")
            val q = Product.fromMap(MiniJson.obj(MiniJson.write(p.toMap()))!!)!!
            q.copy(others = emptyList()) == p.copy(others = emptyList()) && q.others.size == 1 && q.qty == 3 && q.qtySince == 18L &&
                Settings.fromMap(MiniJson.obj(MiniJson.write(Settings(watching = true, buying = true, practice = false, intervalSec = 120, wifiOnly = true, autoReport = false,
                    runIcon = false, autoUpdate = false).toMap()))) == Settings(watching = true, buying = true, practice = false, intervalSec = 120, wifiOnly = true,
                    autoReport = false, runIcon = false, autoUpdate = false) }
        // ---- 2.2 (owner, 2026-11-17): who buys on Amazon (pc / phone / both), the PC's fast signal, the $5 cap steps, all products
        t("107_both_pc_failed_then_the_phone_orders") {
            val w = World(desk = true); w.mode = "both"; w.add("B0TEST0301", 120.0, true)
            w.verdicts["B0TEST0301"] = "failed" to w.clock.t
            w.check("B0TEST0301")
            w.amz.places == 1 && w.p("B0TEST0301").purchased }
        t("108_both_pc_bought_the_phone_does_not_order") {
            val w = World(desk = true); w.mode = "both"; w.add("B0TEST0302", 120.0, true)
            w.verdicts["B0TEST0302"] = "bought" to w.clock.t
            w.check("B0TEST0302")
            val p = w.p("B0TEST0302")
            w.amz.begins == 1 && w.amz.places == 0 && w.amz.replyOk == false && !p.buy && !p.attempted && !p.purchased && p.status.contains("PC BOUGHT") &&
                w.said.problems.isEmpty() }
        t("109_both_pc_silent_about_it_the_phone_orders_after_10s") {
            val w = World(desk = true); w.mode = "both"; w.add("B0TEST0303", 120.0, true)
            val t0 = w.clock.t
            w.check("B0TEST0303")
            w.amz.places == 1 && w.clock.t - t0 >= Engine.HOLD_NONE_MS }
        t("110_both_pc_started_and_never_said_how_it_ended_no_order") {
            val w = World(desk = true); w.mode = "both"; w.add("B0TEST0304", 120.0, true)
            w.verdicts["B0TEST0304"] = "started" to w.clock.t
            w.check("B0TEST0304")
            val p = w.p("B0TEST0304")
            w.amz.places == 0 && !p.attempted && p.status.contains("never two orders") }
        t("111_both_the_pc_word_arrives_while_waiting") {
            val w = World(desk = true); w.mode = "both"; w.add("B0TEST0305", 120.0, true)
            val t0 = w.clock.t
            w.verdictFn = { _ -> if (w.clock.t - t0 < 30_000) "started" to t0 else "failed" to w.clock.t }
            w.check("B0TEST0305")
            w.amz.places == 1 && w.clock.t - t0 >= 30_000 && w.clock.t - t0 < Engine.HOLD_MS }
        t("112_pc_mode_linked_pc_buys_the_phone_stands_by_and_status_says_why") {
            val w = World(desk = true); w.add("B0TEST0306", 120.0, true)
            w.check("B0TEST0306"); w.engine.step()
            w.amz.begins == 0 && w.said.last.contains("stands by") && w.said.last.contains("Linked devices") }
        t("113_both_another_phone_first_in_line_this_one_does_not_buy") {
            val w = World(desk = true); w.mode = "both"; w.other = true; w.add("B0TEST0307", 120.0, true)
            w.check("B0TEST0307")
            w.amz.begins == 0 && w.amz.places == 0 }
        t("114_phone_mode_the_pc_signal_looks_at_once_and_buys") {
            val w = World(desk = false); w.mode = "phone"; w.add("B0TEST0308", 120.0, true)
            w.store.update("idB0TEST0308") { it.copy(lastCheck = w.clock.t) }          // (just looked: not due for a while)
            w.engine.send(Engine.Cmd.Go("B0TEST0308")); w.engine.step()
            w.amz.places == 1 && w.p("B0TEST0308").purchased }
        t("115_the_pc_signal_never_buys_by_itself") {
            // pc mode: ignored; phone mode: out of stock on this phone's own look -> nothing; over the cap -> nothing; not set to Buy -> nothing
            val w = World(desk = true); w.add("B0TEST0309", 120.0, true)
            w.engine.send(Engine.Cmd.Go("B0TEST0309")); w.engine.step()
            val pcIgnored = w.amz.begins == 0
            val w2 = World(desk = false); w2.mode = "phone"
            w2.add("B0TEST0310", 120.0, true, stock = false); w2.add("B0TEST0311", 120.0, true, price = 199.0); w2.add("B0TEST0312", 120.0, false)
            for (a in listOf("B0TEST0310", "B0TEST0311", "B0TEST0312")) { w2.engine.send(Engine.Cmd.Go(a)); w2.engine.step() }
            pcIgnored && w2.amz.begins == 0 && w2.amz.places == 0 }
        t("116_cap_steps_of_5") {
            CapStep.up(449.99) == 450.0 && CapStep.up(450.0) == 455.0 && CapStep.down(450.01) == 450.0 && CapStep.down(450.0) == 445.0 &&
                CapStep.down(7.0) == 5.0 && CapStep.down(5.0) == 5.0 && CapStep.up(0.0) == 5.0 && CapStep.snap(452.4) == 450.0 && CapStep.snap(452.6) == 455.0 &&
                CapStep.snap(0.3) == 5.0 && CapStep.scale(455.88, 550.0, 455.88, null) == 605.0 && CapStep.scale(null, 0.0, null, null) == 50.0 }
        t("117_price_bar_fixed_scale_and_no_cap_mark_without_a_cap") {
            val a = PriceMarks.of(500.0, 550.0, 455.88, null, 880.0)
            val b = PriceMarks.of(500.0, 0.0, 455.88, null)
            Math.abs(a.frac(440.0) - 0.5f) < 0.001f && b.items.none { it.kind == PriceMarks.CAP } && a.items.any { it.kind == PriceMarks.CAP } }
        t("118_all_products_come_without_a_cap_not_watched_never_bought") {
            val w = World(); w.add("B0TEST0313", 120.0, true)
            val json = MiniJson.write(mapOf("v" to 1, "products" to listOf(
                mapOf("a" to "B0TEST0313", "n" to "Already here", "k" to "box"),
                mapOf("a" to "B0TEST0314", "n" to "Magic: The Gathering Test Collector Booster Box", "k" to "box", "gy" to "2026", "gs" to "Test", "ms" to 455.88,
                    "sx" to listOf(mapOf("s" to "Target", "u" to "https://www.target.com/p/x/-/A-1"), mapOf("s" to "Bad", "u" to "http://x"))),
                mapOf("a" to "bad code", "n" to "x"))))
            val r = Catalog.import(json, w.store)!!
            val p = w.p("B0TEST0314")
            w.amz.items["B0TEST0314"] = FakeAmazon.Item(true, 99.0, "Magic: The Gathering Test Product B0TEST0314 Collector Booster Box")
            w.check("B0TEST0314")
            r.added == 1 && r.already == 1 && r.bad == 1 && p.cap == 0.0 && !p.watch && !p.buy && p.year == "2026" && p.msrp == 455.88 &&
                p.others.size == 1 && p.others[0]["u"] == "https://www.target.com/p/x/-/A-1" && w.amz.begins == 0 && w.p("B0TEST0313").cap == 120.0 &&
                Catalog.import("{}", w.store) == null && Catalog.import("not json", w.store) == null }
        t("119_new_install_buys_for_real_an_old_setting_is_kept") {
            val d = Settings()
            val old = Settings.fromMap(mapOf("watching" to true, "buying" to false, "practice" to true))
            val missing = Settings.fromMap(mapOf("watching" to true))
            d.buying && !d.practice && d.buyMode == "both" && !old.buying && old.practice && missing.buying && !missing.practice &&
                Settings.fromMap(mapOf("buyMode" to "everyone")).buyMode == "both" &&
                Settings.fromMap(MiniJson.obj(MiniJson.write(Settings(buyMode = "both", buyModeAt = 5).toMap()))).let { it.buyMode == "both" && it.buyModeAt == 5L } }
        // ---- 2.3 (owner, 2026-11-17): each device its own buying choice; Settings, Linked devices; the price bar's labels
        fun hub(): Pair<LinkNet, ArrayList<String>> {
            val posts = ArrayList<String>()
            return object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = posts.mapIndexed { i, b -> MiniJson.write(mapOf("event" to "message", "id" to "m$i", "time" to 1.8e9 + i, "message" to b)) }.joinToString("\n")
            } to posts
        }
        t("120_a_choice_stays_on_its_own_device_the_pc_echo_changes_nothing") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val (net, posts) = hub()
            val wa = World(); val wb = World()
            val la = Link(wa.store, net, { mapOf("amz" to true, "nm" to "Phone") }) { wa.clock.t }
            val lb = Link(wb.store, net, { mapOf("amz" to true, "nm" to "Tablet") }) { wb.clock.t }
            la.connect(code); lb.connect(code)
            wb.store.setSettings { it.copy(buyMode = "both", buyModeAt = wb.clock.t) }; lb.touched()
            la.cycle(); lb.cycle()
            wa.store.setSettings { it.copy(buyMode = "pc", buyModeAt = wa.clock.t + 5_000) }; la.touched(); la.cycle(); lb.cycle(); la.cycle()
            val sent = posts.mapNotNull { MiniJson.obj(LinkCrypto.unseal(sec, it)) }.last { it["nm"] == "Phone" }
            // the PC tells its own (newest) view - a "bm" from the PC is not taken by anyone
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0 + 100,
                "amz" to true, "items" to emptyList<Any>(), "bm" to "phone", "bmAt" to wa.clock.t / 1000.0 + 100))))
            la.cycle(); lb.cycle()
            sent["bm"] == "pc" && sent["nm"] == "Phone" && wa.store.settings().buyMode == "pc" && wb.store.settings().buyMode == "both" &&
                la.goTarget()!!.first.endsWith("-go") }
        t("121_pc_only_watches_and_buys_only_when_the_pc_stopped_and_it_takes_over") {
            val w = World(desk = true); w.add("B0TEST0321", 120.0, true)                 // PC buys -> watch only
            w.check("B0TEST0321"); val watched = w.amz.begins == 0
            val w2 = World(desk = false); w2.add("B0TEST0322", 120.0, true)               // the PC stopped, takes over on -> buys
            w2.check("B0TEST0322"); val tookOver = w2.amz.places == 1
            val w3 = World(desk = false); w3.fo = false; w3.add("B0TEST0323", 120.0, true)  // takes over off -> never buys
            w3.check("B0TEST0323"); val never = w3.amz.begins == 0
            val w4 = World(desk = false); w4.handed = true; w4.add("B0TEST0324", 120.0, true)   // the PC handed Amazon to another device -> not this one
            w4.check("B0TEST0324"); val handed = w4.amz.begins == 0
            val w5 = World(desk = true); w5.mode = "phone"; w5.add("B0TEST0325", 120.0, true)  // "Instead of PC" -> buys
            w5.check("B0TEST0325")
            watched && tookOver && never && handed && w5.amz.places == 1 }
        t("122_a_remote_change_reaches_only_that_device_and_an_older_one_is_not_taken") {
            val code = LinkCrypto.make()
            val (net, _) = hub()
            val wa = World(); val wb = World()
            val la = Link(wa.store, net, { mapOf("amz" to true, "nm" to "Phone") }) { wa.clock.t }
            val lb = Link(wb.store, net, { mapOf("amz" to true, "nm" to "Tablet") }) { wb.clock.t }
            la.connect(code); lb.connect(code)
            wa.store.setSettings { it.copy(buyMode = "both", buyModeAt = wa.clock.t) }; la.touched()
            la.cycle(); lb.cycle(); la.cycle()
            val devs = lb.devices("Tablet")
            val phone = devs.firstOrNull { !it.me && !it.pc }
            // the tablet sets the phone to "PC only", takes over off
            wb.clock.t += 10_000
            val ok = lb.setFor(phone!!.id, "pc", false)
            la.cycle()
            val took = wa.store.settings().buyMode == "pc" && !wa.store.settings().failover && wb.store.settings().buyMode == "both" &&
                wa.store.log().any { it.contains("changed on Tablet") }
            // an older change (made before the phone's own newest one) is not taken
            wa.store.setSettings { it.copy(buyMode = "both", buyModeAt = wb.clock.t + 60_000) }; la.touched(); la.cycle()
            lb.setFor(phone.id, "phone", true); la.cycle()
            val kept = wa.store.settings().buyMode == "both"
            val shown = devs.any { it.me && it.name == "Tablet" } && phone.name == "Phone" && phone.mode == "both"
            ok && took && kept && shown }
        t("123_the_pc_hand_flag_and_the_devices_list") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val (net, posts) = hub()
            val wa = World(); val la = Link(wa.store, net, { mapOf("amz" to true, "nm" to "Phone", "vn" to "2.3") }) { wa.clock.t }
            la.connect(code); la.cycle()
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0,
                "amz" to false, "hand" to true, "items" to emptyList<Any>()))))
            la.cycle()
            val handed = la.pcHanded() && !la.desktopBuys()
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0 + 1,
                "amz" to true, "items" to emptyList<Any>()))))
            la.cycle()
            val d = la.devices("Phone")
            handed && !la.pcHanded() && la.desktopBuys() && d.size == 2 && d[0].pc && d[1].me && d[1].mode == "both" }
        t("124_price_bar_fixed_prices_above_the_cap_alone_below") {
            val all = listOf(PriceMarks.of(399.99, 380.0, 455.88, 410.0), PriceMarks.of(400.0, 405.0, 400.0, 401.0), PriceMarks.of(5.0, 600.0, 4.0, 6.0),
                PriceMarks.of(1299.0, 1200.0, 323.88, 1250.0, 2000.0))
            all.all { pm ->
                val below = pm.items.filter { !it.above }
                val noOverlap = clear(pm)
                below.map { it.kind } == listOf("cap") && noOverlap && pm.rows in 1..PriceMarks.MAX_ROWS &&
                    (pm.items.filter { it.above }.map { it.kind }.toSet() - "top") == setOf("zero", "msrp", "tcg", "now") } &&
                // 1.1.15 (owner: "The upper limit of the bar should be listed"): a bar with a fixed end names that end's price, at the end
                all[3].items.single { it.kind == "top" }.let { it.label == "\$2,000" && it.value == 2000.0 && it.above && all[3].frac(it.value) == 1f } &&
                all[0].items.none { it.kind == "top" }
        }
        // ---- 2.4 (owner, 2026-11-17 5:55 PM): the update question not in a loop; Bought with every device's purchases; labels by real width
        t("125_labels_of_any_width_never_overlap") {
            // big text: every label as wide as 30-60 % of the bar - rows are added so that none touch (four at most, one per label)
            val cases = listOf(PriceMarks.of(399.99, 380.0, 455.88, 410.0, null, mapOf("zero" to 0.3, "msrp" to 0.45, "tcg" to 0.4, "now" to 0.5, "cap" to 0.4)),
                PriceMarks.of(400.0, 405.0, 400.0, 401.0, null, mapOf("zero" to 0.6, "msrp" to 0.6, "tcg" to 0.6, "now" to 0.6)),
                PriceMarks.of(5.0, 600.0, 4.0, 6.0, null, mapOf("zero" to 0.1, "msrp" to 0.12, "tcg" to 0.11, "now" to 0.13)),
                PriceMarks.of(1299.0, 1200.0, 323.88, 1250.0, 2000.0, mapOf("zero" to 0.08, "msrp" to 0.16, "tcg" to 0.16, "now" to 0.18)))
            val small = cases[3]                                        // (narrow labels far apart: one row)
            cases.all { clear(it) && it.items.filter { m -> m.above }.all { m -> it.centre(m) - it.width(m) / 2 >= -1e-9 && it.centre(m) + it.width(m) / 2 <= 1 + 1e-9 } } &&
                cases[1].rows == 4 && small.rows <= 2 }
        t("126_bought_shows_every_device_once_newest_first") {
            val now = 1_800_000_000_000L
            val own = listOf(Purchase(now - 60_000, "B0TEST0401", "Hobbit Collector Booster Box", 455.88, "111-1", true))
            val pc = Buys.fromLink(Buys.clean(listOf(
                mapOf("t" to (now - 30_000) / 1000.0, "s" to "Target", "n" to "Hobbit Collector Booster Box", "p" to 539.99, "by" to "Firefox", "a" to "target_hobbit"),
                mapOf("t" to (now - 61_000) / 1000.0, "s" to "Amazon", "n" to "Hobbit Collector Booster Box", "p" to 455.88, "by" to "the buying browser", "a" to "B0TEST0401"),
                mapOf("t" to "bad", "s" to "Walmart"), mapOf("t" to 5.0, "s" to "Walmart"))), "PC")
            val all = Buys.all(listOf(Buys.mine(own, "Pixel"), pc))
            val sent = Buys.post(own)
            all.size == 2 && all[0].store == "Target" && all[0].device == "PC" && all[0].by == "Firefox" && all[1].mine && all[1].device == "Pixel" &&
                pc.size == 2 && sent.single()["by"] == "the app" && sent.single()["s"] == "Amazon" &&
                Buys.of(all, "B0TEST0401", "Hobbit Collector Booster Box").size == 2 && Buys.of(all, "B0XXXXXXXX", "Other").isEmpty() }
        t("127_purchases_travel_over_the_link_pc_and_phones") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val (net, posts) = hub()
            val wa = World(); val wb = World()
            val la = Link(wa.store, net, { mapOf("amz" to true, "nm" to "Phone") }) { wa.clock.t }
            val lb = Link(wb.store, net, { mapOf("amz" to true, "nm" to "Tablet") }) { wb.clock.t }
            la.connect(code); lb.connect(code)
            wb.store.addPurchase(Purchase(wb.clock.t, "B0TEST0402", "Star Trek Bundle", 59.99, null, false))
            lb.touched(); lb.cycle()
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0, "amz" to true, "items" to emptyList<Any>(),
                "buys" to listOf(mapOf("t" to wa.clock.t / 1000.0 - 3600, "s" to "Walmart", "n" to "Edge of Eternities Bundle", "p" to 49.97, "by" to "Edge", "a" to "walmart_eoe"))))))
            la.cycle()
            val b = la.buys("Phone")
            b.size == 2 && b.any { it.device == "PC" && it.store == "Walmart" && it.by == "Edge" } && b.any { it.device == "Tablet" && it.name == "Star Trek Bundle" && it.by == "the app" } }
        t("128_tcg_link_the_pcs_page_or_a_search") {
            val p = Product(id = "x", asin = "B0TEST0403", name = "Magic: The Gathering | The Hobbit Collector Booster Box | 12 Packs", cap = 1.0)
            Tcg.link(p) == "https://www.tcgplayer.com/search/magic/product?q=The+Hobbit+Collector+Booster+Box" &&
                Tcg.link(p.copy(tcgUrl = "https://www.tcgplayer.com/product/601234")) == "https://www.tcgplayer.com/product/601234" &&
                Tcg.link(p.copy(tcgUrl = "https://evil.com/product/1")).startsWith("https://www.tcgplayer.com/search/") &&
                !Tcg.okUrl("https://www.tcgplayer.com.evil.com/x") && Tcg.okUrl("https://tcgplayer.com/product/1")
        }
        // ---- 2.5 (owner, 2026-11-17 6:50 PM): the A+ colors, the gradient bar, Best price
        t("129_gradient_green_to_msrp_red_past_tcg_always_increasing") {
            val (a, b, c) = PriceMarks.gradient(600.0, 520.0, 455.88, 542.98)
            val noRef = PriceMarks.gradient(100.0, 80.0, null, null)
            val odd = PriceMarks.gradient(100.0, 0.0, 99.0, 20.0)          // (TCG under the MSRP: still increasing, inside the bar)
            // (2.8: green and red at least SPREAD apart - the light green is at or before the MSRP, the light red at or after the TCG price)
            a <= 455.88 / 600 + 1e-9 && c >= 542.98 / 600 - 1e-9 && c - a >= PriceMarks.SPREAD - 1e-9 && b > a && b < c &&
                listOf(noRef, odd).all { (x, y, z) -> x >= 0.1 && x < y && y < z && z <= 0.95 } }
        t("130_best_price_cheapest_in_stock_anywhere") {
            val p = Product(id = "x", asin = "B0TEST0501", cap = 520.0, lastCheck = 1, buyable = true, price = 499.99, others = listOf(
                mapOf("s" to "Target", "st" to "in", "pr" to 489.99, "u" to "https://www.target.com/p/x"),
                mapOf("s" to "Walmart", "st" to "out", "pr" to 400.0, "u" to "https://www.walmart.com/ip/x"),
                mapOf("s" to "GameStop", "st" to "in", "pr" to 450.0)))                                // (no page: not offered)
            // (2.10: "now" = just after the looks - every price here is fresh; the PC sends its stores' times in seconds)
            val now = 1_000L
            val fresh = p.copy(others = p.others.map { it + ("at" to 0.5) })
            val b = BestPrice.of(fresh, now)!!
            val amazonOnly = BestPrice.of(p.copy(others = emptyList()), now)!!
            b.store == "Target" && b.price == 489.99 && b.url == "https://www.target.com/p/x" && amazonOnly.store == "Amazon" &&
                amazonOnly.url == "https://www.amazon.com/dp/B0TEST0501" && BestPrice.of(p.copy(buyable = false, others = emptyList()), now) == null }
        // ---- 2.10 (owner, 2026-11-18 12:22 PM)
        t("147_best_price_only_from_prices_seen_lately") {
            val t0 = 1_800_000_000_000L
            val p = Product(id = "x", asin = "B0H6H2VXJB", cap = 380.0, lastCheck = t0 - 60_000, buyable = false, overCap = true, price = 399.99, others = listOf(
                mapOf("s" to "Walmart", "st" to "in", "pr" to 369.99, "at" to (t0 - 26 * 3_600_000L) / 1000.0, "u" to "https://www.walmart.com/ip/x"),   // (bought there a day ago: not looked at since)
                mapOf("s" to "Target", "st" to "in", "pr" to 389.99, "at" to (t0 - 30 * 60_000L) / 1000.0, "u" to "https://www.target.com/p/x")))
            val b = BestPrice.of(p, t0)!!
            val noneFresh = BestPrice.of(p.copy(lastCheck = t0 - 5 * 3_600_000L, others = p.others.take(1)), t0)
            b.store == "Target" && b.price == 389.99 && noneFresh == null }
        t("148_bar_75pct_of_lowest_to_125pct_of_highest_listing") {
            val (a, b) = CapStep.range(399.99, 380.0, 455.88, 388.40)                 // (the Star Trek box: was $200 - $950)
            val (a2, b2) = CapStep.range(399.99, 380.0, 455.88, 388.40, listOf(639.20))   // (+ Walmart's listing)
            val (c, d) = CapStep.range(null, 0.0, 39.99, null)
            val (g, h) = CapStep.range(null, 0.0, null, null)
            val pm = PriceMarks.of(399.99, 380.0, 455.88, 388.40, b, emptyMap(), a)
            println("    bar $a - $b; with Walmart $a2 - $b2; $c - $d")
            a == 275.0 && b == 575.0 && a2 == 250.0 && b2 == 800.0 && c == 25.0 && d == 50.0 && g == 0.0 && h == 50.0 &&
                Math.abs(pm.frac(455.88) - ((455.88 - 275) / 300).toFloat()) < 1e-6 && pm.frac(100.0) == 0f && pm.frac(2000.0) == 1f &&
                pm.items.first { it.kind == PriceMarks.ZERO }.label == "\$275" && clear(pm) &&
                (pm.frac(455.88) - pm.frac(380.0)) > 0.2f }                            // (the marks spread over a fifth of the bar - was a tenth)
        t("149_chart_time_axis_in_quarters") {
            val d0 = java.time.LocalDate.of(2026, 8, 21).toEpochDay(); val d1 = java.time.LocalDate.of(2026, 11, 18).toEpochDay()
            val q = Quarters.of(d0, d1)
            val y = Quarters.of(java.time.LocalDate.of(2025, 11, 20).toEpochDay(), d1)
            q.map { it.third } == listOf("Q3 '26", "Q4 '26") && q.first().first == d0 && q.last().second == d1 + 1 &&
                q[0].second == java.time.LocalDate.of(2026, 10, 1).toEpochDay() && y.map { it.third } == listOf("Q4 '25", "Q1 '26", "Q2 '26", "Q3 '26", "Q4 '26") }
        // ---- 2.6 (owner, 2026-11-17 6:50 PM: real crowd sharing): what is sent and taken, the count, the look limits
        t("131_crowd_sends_only_product_store_price_time") {
            val m = Crowd.sighting("0123456789ab", "B0GXC89N66", 455.881, 1.8e9)
            m.keys == setOf("v", "c", "k", "a", "s", "st", "t", "p") && m["p"] == 455.88 && m["s"] == "Amazon" && m["st"] == "in" &&
                Crowd.hello("0123456789ab") == mapOf("v" to 1, "c" to "0123456789ab", "k" to "h") }
        t("132_crowd_takes_fresh_clean_sightings_of_others_once") {
            val w = World()
            var t = 1_800_000_000_000L
            val cs = CrowdState(w.store) { t }
            val nowS = t / 1000.0
            fun line(m: Map<String, Any?>, i: Int) = MiniJson.write(mapOf("id" to "m$i", "event" to "message", "message" to MiniJson.write(m)))
            val msgs = listOf(
                mapOf("v" to 1, "c" to "aaaaaaaaaaaa", "k" to "s", "a" to "B0GXC89N66", "s" to "Amazon", "st" to "in", "t" to nowS - 5, "p" to 455.88),
                mapOf("v" to 1, "c" to "aaaaaaaaaaaa", "k" to "s", "a" to "B0GXC89N66", "s" to "Amazon", "st" to "in", "t" to nowS - 4),      // again: 2 min gap
                mapOf("v" to 1, "c" to cs.myId(), "k" to "s", "a" to "B0HNTNV94J", "s" to "Amazon", "st" to "in", "t" to nowS),            // my own
                mapOf("v" to 1, "c" to "bbbbbbbbbbbb", "k" to "s", "a" to "B0HNTNV94J", "s" to "Target", "st" to "in", "t" to nowS),       // not Amazon
                mapOf("v" to 1, "c" to "cccccccccccc", "k" to "s", "a" to "B0HNTNV94J", "s" to "Amazon", "st" to "in", "t" to nowS - 7200), // old
                mapOf("v" to 1, "c" to "dddddddddddd", "k" to "s", "a" to "B0NOTMINE0", "s" to "Amazon", "st" to "in", "t" to nowS),       // not mine
                mapOf("v" to 1, "c" to "eeeeeeeeeeee", "k" to "h"), mapOf("v" to 2, "c" to "ffffffffffff", "k" to "h"),
                mapOf("v" to 1, "c" to "BAD", "k" to "h"))
            val looks = ArrayList<String>()
            val got = cs.take(msgs.mapIndexed { i, m -> line(m, i) } + "junk", setOf("B0GXC89N66", "B0HNTNV94J")) { looks += it; true }
            val counted = cs.count()                      // me, aaaa, bbbb, dddd, eeee (cccc's sighting is old: dropped, not counted)
            t += 30 * 60_000L
            val many = (0 until 60).map { line(mapOf("v" to 1, "c" to "aaaaaaaaaaaa", "k" to "s", "a" to "B0TEST${"%04d".format(it)}", "s" to "Amazon", "st" to "in", "t" to t / 1000.0), 100 + it) }
            val cs2 = CrowdState(w.store) { t }            // (read back from the file: the same contributor number and count)
            val lim = cs2.take(many, (0 until 60).map { "B0TEST${"%04d".format(it)}" }.toSet()) { true }
            got == listOf("B0GXC89N66") && looks == listOf("B0GXC89N66") && counted == 5 && cs2.myId() == cs.myId() && cs2.count() == 5 &&
                lim.size == Crowd.LOOKS_PER_HOUR && cs2.since == "m159" }
        t("133_crowd_switch_kept_and_on_by_default") {
            Settings().crowd && !Settings.fromMap(MiniJson.obj(MiniJson.write(Settings(crowd = false).toMap()))).crowd && Settings.fromMap(mapOf("watching" to true)).crowd }
        // ---- 2.7 (owner, 2026-11-17 8:35 PM): at most 3 purchases of a product ever, the owner excepted; the TCG price history
        t("134_limit_three_purchases_master_excepted") {
            val w = World(); w.add("B0TEST0801", 120.0, true)
            var bought = 3; var master = false
            val e = Engine(w.store, w.amz, w.said, w.clock, { "wifi" }, master = { master }, boughtOf = { bought })
            e.check(w.p("B0TEST0801")); val blocked = w.amz.begins == 0
            master = true
            w.store.update("idB0TEST0801") { it.copy(buyable = false) }
            e.check(w.p("B0TEST0801")); val masterBuys = w.amz.places == 1
            blocked && masterBuys && Limit.mayBuy(2, false) && !Limit.mayBuy(3, false) && Limit.mayBuy(9, true) }
        t("135_master_by_fingerprint_only") {
            // (no real code is written here - this file is public; only fingerprints are in the app)
            Limit.fp("abc") == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" && !Limit.codeOk("RKM-AAAA-BBBB-CCCC") && !Limit.codeOk("") &&
                !Limit.isMaster(Settings(masterCode = "RKM-AAAA-BBBB-CCCC", reportTopic = "rkr-aaaaaaaaaaaaaaaaaaaa"), false) && Limit.isMaster(Settings(), true) }
        t("136_tcg_history_and_master_flag_over_the_link") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val (net, posts) = hub()
            val wa = World(); val la = Link(wa.store, net, { mapOf("amz" to true) }) { wa.clock.t }
            la.connect(code); la.cycle()
            fun desk(extra: Map<String, Any?>) = posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop",
                "at" to wa.clock.t / 1000.0, "amz" to true, "items" to emptyList<Any>()) + extra)))
            desk(mapOf("mst" to true, "th" to mapOf("B0GXC89N66" to listOf(listOf(20400, 530.0), listOf(20401, 535.0), listOf(99, 1.0)), "bad" to listOf(listOf(20400, 1.0)))))
            la.cycle()
            val h1 = la.tcgHistory("B0GXC89N66")
            desk(emptyMap()); la.cycle()                      // (a post without the history keeps the last one; the master flag comes with every post)
            val h2 = la.tcgHistory("B0GXC89N66")
            h1 == listOf(20400L to 530.0, 20401L to 535.0) && h2 == h1 && !la.pcIsMaster() && la.tcgHistory("bad").isEmpty() }
        // ---- 2.8 (owner, 2026-11-17 11 PM): the newest phone (not linked to a PC) had no pictures; the device count
        t("137_central_list_pictures_for_new_and_existing_products") {
            val w = World(); w.add("B0TEST0901", 120.0, false)                     // (already on the phone - e.g. added by hand)
            val T1 = "https://tcgplayer-cdn.tcgplayer.com/product/692963_in_200x200.jpg"
            val T2 = "https://tcgplayer-cdn.tcgplayer.com/product/692971_in_200x200.jpg"
            val json = MiniJson.write(mapOf("v" to 1, "products" to listOf(
                mapOf("a" to "B0TEST0901", "n" to "Here already", "k" to "box", "i" to T1),
                mapOf("a" to "B0TEST0902", "n" to "New one", "k" to "bundle", "i" to T2),
                mapOf("a" to "B0TEST0903", "n" to "Bad picture host", "k" to "box", "i" to "https://evil.example/x.jpg"),
                mapOf("a" to "B0TEST0904", "n" to "No picture", "k" to "box"))))
            Catalog.import(json, w.store)
            val newOk = w.p("B0TEST0902").cImg == T2 && w.p("B0TEST0903").cImg == "" && w.p("B0TEST0904").cImg == "" && w.p("B0TEST0901").cImg == ""
            val n1 = Catalog.pictures(json, w.store); val n2 = Catalog.pictures(json, w.store)
            val kept = Product.fromMap(MiniJson.obj(MiniJson.write(w.p("B0TEST0901").toMap()))!!)!!.cImg == T1
            newOk && n1 == 1 && n2 == 0 && w.p("B0TEST0901").cImg == T1 && kept && Catalog.pictures("not json", w.store) == 0 &&
                Product.fromMap(Product("a", "B0TEST0905", cImg = "https://evil.example/x.jpg").toMap())!!.cImg == "" }
        t("138_picture_order_pc_then_central_list_then_own_and_fallback") {
            val D = "https://target.scene7.com/is/image/Target/GUEST_1?wid=200"; val C = "https://tcgplayer-cdn.tcgplayer.com/product/1_in_200x200.jpg"
            val all = Pics.shown(Product("a", "B0TEST0906", image = I, dImg = D, cImg = C))
            val noPc = Pics.shown(Product("a", "B0TEST0906", image = I, cImg = C))
            val needNot = !Pics.needsOwn(Product("a", "B0TEST0906", cImg = C))
            Pics.broken = { it == C }
            val needBroken = Pics.needsOwn(Product("a", "B0TEST0906", cImg = C))
            Pics.broken = { false }
            all == listOf(D, C, I) && noPc == listOf(C, I) && needNot && needBroken && Pics.needsOwn(Product("a", "B0TEST0906")) &&
                !Pics.needsOwn(Product("a", "B0TEST0906", image = I)) }
        t("139_pictures_looked_for_while_nothing_is_watched_not_for_central_list_ones") {
            val w = World()
            w.add("B0TEST0907", 0.0, false); w.store.update("idB0TEST0907") { it.copy(watch = false) }
            w.add("B0TEST0908", 0.0, false); w.store.update("idB0TEST0908") { it.copy(watch = false, cImg = "https://tcgplayer-cdn.tcgplayer.com/product/2_in_200x200.jpg") }
            repeat(3) { w.engine.step() }
            Pics.valid(w.p("B0TEST0907").image) && w.p("B0TEST0907").picTriedAt > 0 && w.p("B0TEST0908").image == "" && w.p("B0TEST0908").picTriedAt == 0L &&
                w.amz.begins == 0 }
        t("140_first_read_of_the_crowd_goes_back_12_hours") {
            val w = World(); Crowd.FIRST_SINCE == "12h" && CrowdState(w.store).since == "" }
        t("141_tcg_history_from_the_central_file_for_every_phone") {
            val w = World(); w.add("B0TEST0911", 120.0, false); w.add("B0TEST0912", 120.0, false)
            val json = MiniJson.write(mapOf("v" to 1, "h" to mapOf(
                "B0TEST0911" to listOf(listOf(20410, 530.0), listOf(20400, 520.5), listOf(20410, 999.0), listOf(5, 1.0), listOf(20420, -3.0)),
                "B0TEST0912" to listOf(listOf(20400, 99.0)), "bad code" to listOf(listOf(20400, 1.0), listOf(20401, 2.0)))))
            val m = TcgHist.parse(json)
            w.store.writeFile(TcgHist.FILE, json)
            val of = TcgHist.of(w.store, "B0TEST0911")
            val unlinked = TcgHist.apply(w.store, m, false); val linked = TcgHist.apply(w.store, mapOf("B0TEST0912" to listOf(1L to 1.0, 2L to 7.0)), true)
            val (pts, fromTcg) = TcgHist.pick(of, listOf(20000L to 1.0, 20001L to 2.0))
            val (pts2, fromTcg2) = TcgHist.pick(emptyList(), listOf(20000L to 1.0, 20001L to 2.0))
            m.keys == setOf("B0TEST0911") && of == listOf(20400L to 520.5, 20410L to 530.0) && unlinked == 1 && linked == 0 &&
                w.p("B0TEST0911").tcg == 530.0 && w.p("B0TEST0912").tcg == null && fromTcg && pts == of && !fromTcg2 && pts2.size == 2 &&
                !TcgHist.ok("{}") && !TcgHist.ok("not json") && TcgHist.ok(json) && TcgHist.of(w.store, "B0NOTHERE1").isEmpty() }
        t("141b_tcg_series_sold_bars_one_year_and_change") {
            val w = World()
            val json = MiniJson.write(mapOf("v" to 2, "h" to mapOf("B0TEST0931" to listOf(listOf(20700, 800.0, 40), listOf(20703, 520.0, -5), listOf(20706, 516.0, 12))),
                "y" to mapOf("B0TEST0931" to listOf(listOf(20400, 900.0, 300), listOf(20407, 516.0, 20)))))
            w.store.writeFile(TcgHist.FILE, json)
            val q = TcgHist.series(w.store, "B0TEST0931")!!; val y = TcgHist.series(w.store, "B0TEST0931", year = true)!!
            val v1 = TcgHist.parseSeries(MiniJson.write(mapOf("h" to mapOf("B0TEST0932" to listOf(listOf(20700, 1.0), listOf(20701, 2.0))))))["B0TEST0932"]!!
            q.sold == listOf(20700L to 40, 20703L to 0, 20706L to 12) && y.pts.first() == (20400L to 900.0) && Math.abs(q.changePct!! - (-35.5)) < 1e-9 &&
                v1.sold.all { it.second == 0 } && v1.pts.size == 2 && TcgHist.of(w.store, "B0TEST0931").size == 3 && TcgHist.series(w.store, "B0NONE0000") == null }
        t("142_tcg_page_link_from_the_central_list_the_pcs_link_stays") {
            val w = World(); w.add("B0TEST0913", 120.0, false); w.add("B0TEST0914", 120.0, false)
            w.store.update("idB0TEST0914") { it.copy(tcgUrl = "https://www.tcgplayer.com/product/1/the-pcs-own") }
            val json = MiniJson.write(mapOf("v" to 1, "products" to listOf(
                mapOf("a" to "B0TEST0913", "n" to "x", "tp" to "692963"), mapOf("a" to "B0TEST0914", "n" to "y", "tp" to "692971"),
                mapOf("a" to "B0TEST0915", "n" to "z", "tp" to "12; evil"))))
            Catalog.pictures(json, w.store)
            Catalog.import(MiniJson.write(mapOf("v" to 1, "products" to listOf(mapOf("a" to "B0TEST0916", "n" to "new", "tp" to "706142")))), w.store)
            w.p("B0TEST0913").tcgUrl == "https://www.tcgplayer.com/product/692963" && w.p("B0TEST0914").tcgUrl == "https://www.tcgplayer.com/product/1/the-pcs-own" &&
                w.p("B0TEST0916").tcgUrl == "https://www.tcgplayer.com/product/706142" && Tcg.link(w.p("B0TEST0913")) == "https://www.tcgplayer.com/product/692963" }
        t("143_bar_ends_at_the_highest_price_seen_blend_is_gradual") {
            val p = Product(id = "x", asin = "B0TEST0921", cap = 520.0, others = listOf(mapOf("s" to "Target", "pr" to 589.99), mapOf("s" to "Walmart", "pr" to null)))
            val hist = listOf(20700L to 610.0, 20730L to 575.0)
            val high = CapStep.high(p, hist)
            val sc = CapStep.scale(540.0, 520.0, 455.88, 560.0, high)            // highest seen 610 (TCG 3 months) -> 671 -> $675
            val noHigh = CapStep.scale(540.0, 520.0, 455.88, 560.0, CapStep.high(Product(id = "y", asin = "B0TEST0922"), emptyList()))
            val (a, _, c) = PriceMarks.gradient(sc, 520.0, 455.88, 470.0)        // (MSRP and TCG close together: still a gradual blend)
            val (a2, _, c2) = PriceMarks.gradient(1000.0, 0.0, 100.0, 900.0)     // (far apart: kept where they are)
            high == 610.0 && sc == 675.0 && noHigh == 620.0 && CapStep.top(540.0, 520.0, 455.88, 560.0, high) == 610.0 &&
                c - a >= PriceMarks.SPREAD - 1e-9 && a >= 0.08 && c <= 0.95 && Math.abs(a2 - 0.1) < 1e-9 && Math.abs(c2 - 0.9) < 1e-9 }
        // ---- 2.9 (owner, 2026-11-18 8:09 AM)
        t("144_ntfy_alerts_one_channel_per_person_same_on_linked_devices") {
            val mine = NtfyAlerts.make(java.util.Random(1)); val other = NtfyAlerts.make(java.util.Random(2))
            val pcT = "phone-abcdef123456"
            NtfyAlerts.ok(mine) && mine.startsWith("rka-") && mine.length == 24 && mine != other &&
                NtfyAlerts.channel(mine, pcT, listOf(other)) == pcT &&                       // the PC's wins
                NtfyAlerts.channel(mine, null, listOf(other)) == listOf(mine, other).min() &&  // phones agree on the smallest
                NtfyAlerts.channel(other, null, listOf(mine)) == listOf(mine, other).min() &&
                NtfyAlerts.channel("", null, emptyList()) == null && NtfyAlerts.channel("", "bad topic!", listOf("x")) == null &&
                !NtfyAlerts.shouldSend(true, pcT, "restock", true) && NtfyAlerts.shouldSend(true, pcT, "bought", true) &&
                NtfyAlerts.shouldSend(true, mine, "restock", false) && !NtfyAlerts.shouldSend(false, mine, "need", false) && !NtfyAlerts.shouldSend(true, null, "need", false) &&
                NtfyAlerts.appLink(mine) == "ntfy://ntfy.sh/$mine" && NtfyAlerts.webLink(mine) == "https://ntfy.sh/$mine" }
        t("145_alert_channel_kept_and_odd_one_dropped") {
            val a = Settings.fromMap(MiniJson.obj(MiniJson.write(Settings(alertTopic = "rka-abcdefghijkmnpqrstu", alertsOn = true).toMap())))
            val b = Settings.fromMap(mapOf("alertTopic" to "has space", "alertsOn" to true))
            a.alertTopic == "rka-abcdefghijkmnpqrstu" && a.alertsOn && b.alertTopic == "" && !Settings().alertsOn }
        t("146_alert_channel_travels_over_the_link") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val (net, posts) = hub()
            val wa = World(); val la = Link(wa.store, net, { mapOf("amz" to true, "nt" to "rka-phoneaaaaaaaaaaaaaaa") }) { wa.clock.t }
            la.connect(code); la.cycle()
            val sentByPhone = posts.mapNotNull { LinkCrypto.unseal(sec, it)?.let { j -> MiniJson.obj(j) } }.any { it["nt"] == "rka-phoneaaaaaaaaaaaaaaa" }
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-pc", "r" to "desktop", "at" to wa.clock.t / 1000.0, "amz" to true,
                "items" to emptyList<Any>(), "nt" to "phone-pcchannel123"))))
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "p-other", "r" to "phone", "at" to wa.clock.t / 1000.0, "amz" to true,
                "items" to emptyList<Any>(), "nt" to "rka-otherbbbbbbbbbbbbbbb"))))
            la.cycle()
            val (pc, ph) = la.alertChannels()
            sentByPhone && pc == "phone-pcchannel123" && ph == listOf("rka-otherbbbbbbbbbbbbbbb") }
        // ---- 2.12 (owner, 2026-11-18): notification choices, price drops, the quiet watching notice
        t("147_notification_choices_presets_and_kinds") {
            val NP = NotifyPrefs; val d = Settings(); val a0 = { x: Settings -> x.copy(nRestock = false, nDrop = true, nBuy = false, nNeed = false) }
            val r = NP.apply(d, NP.RESTOCKS); val b = NP.apply(d, NP.BUYS); val a = NP.apply(d, NP.ALL)
            NP.preset(d) == NP.USUAL && NP.preset(d.copy(nNeed = false)) == NP.CUSTOM && NP.apply(a0(d), NP.USUAL) == d && d.nRestock && !d.nDrop && d.nBuy && d.nNeed &&                  // (new: all but price drops)
                NP.preset(r) == NP.RESTOCKS && NP.allowed(r, "restock") && !NP.allowed(r, "bought") && !NP.allowed(r, "practice") && !NP.allowed(r, "drop") && NP.allowed(r, "need") &&
                NP.preset(b) == NP.BUYS && !NP.allowed(b, "restock") && NP.allowed(b, "bought") && NP.allowed(b, "practice") &&
                NP.preset(a) == NP.ALL && NP.allowed(a, "drop") && NP.allowed(d.copy(nRestock = false, nBuy = false, nNeed = false), "test") &&
                NP.preset(d.copy(nRestock = false, nBuy = false, nNeed = false)) == NP.NONE &&
                NP.summary(a) == "All alerts" && NP.summary(d) == "Recommended: restocks, purchases, needs you" &&
                NP.summary(d.copy(nNeed = false)) == "Restocks, purchases" && NP.apply(d, "nonsense") == d }
        t("148_notification_choices_kept") {
            val s0 = Settings(nRestock = false, nDrop = true, nBuy = false, nNeed = false, noticeHidden = true)
            val back = Settings.fromMap(MiniJson.obj(MiniJson.write(s0.toMap())))
            val old = Settings.fromMap(mapOf("watching" to true))
            back.nRestock == false && back.nDrop && !back.nBuy && !back.nNeed && back.noticeHidden &&
                old.nRestock && !old.nDrop && old.nBuy && old.nNeed && !old.noticeHidden }
        t("149_watching_icon_off_once_for_everyone_then_kept") {
            val before = Settings.fromMap(mapOf("runIcon" to true))                     // (2.11 and older: the icon was on by default)
            val chosen = Settings.fromMap(MiniJson.obj(MiniJson.write(Settings(runIcon = true).toMap())))    // (switched on again in 2.12)
            val off = Settings.fromMap(MiniJson.obj(MiniJson.write(Settings(runIcon = false).toMap())))
            !Settings().runIcon && !before.runIcon && chosen.runIcon && !off.runIcon }
        t("150_price_drop_rule") {
            val PD = PriceDrop; val h = 3_600_000L
            val first = PD.check(null, 0, 700.0, 1000)                     // the first price: the mark, no alert
            val small = PD.check(700.0, 1000, 680.0, 2000)                 // $20 = 2.9%: not enough
            val big = PD.check(700.0, 1000, 650.0, 3000)                   // $50 = 7%: alert, new mark
            val back = PD.check(650.0, 3000, 700.0, 3000 + h)              // back up within a day: mark kept
            val again = PD.check(back.second, back.third, 650.0, 3000 + 2 * h)   // down to the same price: no second alert
            val dayLater = PD.check(650.0, 3000, 700.0, 3000 + 25 * h)     // up for over a day: measured from there
            val cheap = PD.check(60.0, 0, 56.0, 10)                        // $4 (6.7%) on a cheap item: under $5, no alert
            val none = PD.check(700.0, 1000, null, 5000)
            !first.first && first.second == 700.0 && !small.first && small.second == 700.0 && big.first && big.second == 650.0 &&
                !back.first && back.second == 650.0 && !again.first && !dayLater.first && dayLater.second == 700.0 && !cheap.first &&
                !none.first && none.second == 700.0 }
        t("151_price_drop_scan_over_cap_watched_only") {
            val w = World(); val now = w.clock.t
            w.store.add(Product("a", "B0DROP0001", "Over", cap = 400.0, watch = true, overCap = true, price = 700.0, lastCheck = now))
            w.store.add(Product("b", "B0DROP0002", "Not watched", cap = 400.0, watch = false, overCap = true, price = 700.0, lastCheck = now))
            // (1.0.4: under the cap and set to Buy - bought by itself, never a drop alert)
            w.store.add(Product("c", "B0DROP0003", "Under cap, Buy on", cap = 400.0, watch = true, buy = true, buyable = true, price = 350.0, lastCheck = now))
            val got = ArrayList<Triple<String, Double, Double>>()
            val n1 = PriceDrop.scan(w.store, now) { p, was, pr -> got += Triple(p.id, was, pr) }
            w.store.update("a") { it.copy(price = 640.0, lastCheck = now + 60_000) }
            w.store.update("b") { it.copy(price = 600.0, lastCheck = now + 60_000) }
            w.store.update("c") { it.copy(price = 300.0, lastCheck = now + 60_000) }
            val n2 = PriceDrop.scan(w.store, now + 60_000) { p, was, pr -> got += Triple(p.id, was, pr) }
            val n3 = PriceDrop.scan(w.store, now + 120_000) { p, was, pr -> got += Triple(p.id, was, pr) }
            // the linked PC's newer reading counts too
            w.store.update("a") { it.copy(dSt = "over", dPr = 590.0, dAt = now + 180_000) }
            val n4 = PriceDrop.scan(w.store, now + 180_000) { p, was, pr -> got += Triple(p.id, was, pr) }
            n1 == 0 && n2 == 1 && n3 == 0 && n4 == 1 && got == listOf(Triple("a", 700.0, 640.0), Triple("a", 640.0, 590.0)) &&
                w.store.product("a")!!.dropRef == 590.0 && w.store.product("b")!!.dropRef == null &&
                Product.fromMap(MiniJson.obj(MiniJson.write(w.store.product("a")!!.toMap()))!!)!!.dropRef == 590.0 }
        // ---- 1.0.4 (owner, 2026-11-20: "the alert option should include things that are under our cap as well ... watched but not armed")
        t("174_price_drop_under_the_cap_when_watched_but_not_set_to_buy") {
            val w = World(); val t0 = w.clock.t; val m = 60_000L
            val got = ArrayList<Triple<String, Double, Double>>()
            val scan = { at: Long -> PriceDrop.scan(w.store, at) { p, was, pr -> got += Triple(p.id, was, pr) } }
            // u: watched, NOT set to Buy, in stock under its cap
            w.store.add(Product("u", "B0DROP0011", "Under cap, watch only", cap = 400.0, watch = true, buyable = true, price = 350.0, lastCheck = t0))
            // n: watched without a cap (in stock at any price)
            w.store.add(Product("n", "B0DROP0012", "No cap", cap = 0.0, watch = true, buyable = true, price = 90.0, lastCheck = t0))
            val first = scan(t0)                                   // the first sight under the cap: the mark, no alert (a restock message said it)
            w.store.update("u") { it.copy(price = 340.0, lastCheck = t0 + m) }      // $10 = 2.9%: not enough
            val small = scan(t0 + m)
            w.store.update("u") { it.copy(price = 310.0, lastCheck = t0 + 2 * m) }  // $40 from the mark: alert
            w.store.update("n") { it.copy(price = 80.0, lastCheck = t0 + 2 * m) }   // $10 = 11%: alert
            val big = scan(t0 + 2 * m)
            val again = scan(t0 + 3 * m)                           // nothing new: no second alert
            val marks = w.store.product("u")!!.let { it.dropRef == 310.0 && it.dropSt == "in" }
            val kept = Product.fromMap(MiniJson.obj(MiniJson.write(w.store.product("u")!!.toMap()))!!)!!.dropSt == "in"
            first == 0 && small == 0 && big == 2 && again == 0 && got == listOf(Triple("u", 350.0, 310.0), Triple("n", 90.0, 80.0)) && marks && kept }
        t("175_price_drop_coming_under_the_cap_or_back_in_stock_is_a_restock_not_a_drop") {
            val w = World(); val t0 = w.clock.t; val m = 60_000L
            val got = ArrayList<Triple<String, Double, Double>>()
            val scan = { at: Long -> PriceDrop.scan(w.store, at) { p, was, pr -> got += Triple(p.id, was, pr) } }
            w.store.add(Product("x", "B0DROP0021", "Comes under the cap", cap = 400.0, watch = true, overCap = true, price = 450.0, lastCheck = t0))
            scan(t0)
            // over the cap -> under it ($450 -> $390): the restock message says it; no drop alert on top
            w.store.update("x") { it.copy(overCap = false, buyable = true, price = 390.0, lastCheck = t0 + m) }
            val under = scan(t0 + m)
            // a further drop under the cap: alert
            w.store.update("x") { it.copy(price = 360.0, lastCheck = t0 + 2 * m) }
            val further = scan(t0 + 2 * m)
            // sold out, then back in stock even cheaper: a new restock (its own message), not a drop
            w.store.update("x") { it.copy(buyable = false, price = null, lastCheck = t0 + 3 * m) }
            val out = scan(t0 + 3 * m)
            val cleared = w.store.product("x")!!.dropSt == ""
            w.store.update("x") { it.copy(buyable = true, price = 300.0, lastCheck = t0 + 4 * m) }
            val back = scan(t0 + 4 * m)
            // and from there a further drop alerts again
            w.store.update("x") { it.copy(price = 270.0, lastCheck = t0 + 5 * m) }
            val later = scan(t0 + 5 * m)
            // back over the cap at a higher price: no alert, the mark stays (as over the cap before)
            w.store.update("x") { it.copy(buyable = false, overCap = true, price = 450.0, lastCheck = t0 + 6 * m) }
            val up = scan(t0 + 6 * m)
            under == 0 && further == 1 && out == 0 && cleared && back == 0 && later == 1 && up == 0 &&
                got == listOf(Triple("x", 390.0, 360.0), Triple("x", 300.0, 270.0)) && w.store.product("x")!!.dropSt == "over" }
        t("176_price_drop_set_to_buy_under_the_cap_never_alerts_and_switching_buy_off_starts_fresh") {
            val w = World(); val t0 = w.clock.t; val m = 60_000L
            var n = 0
            w.store.add(Product("b", "B0DROP0031", "Buy on", cap = 400.0, watch = true, buy = true, buyable = true, price = 350.0, lastCheck = t0))
            n += PriceDrop.scan(w.store, t0) { _, _, _ -> }
            w.store.update("b") { it.copy(price = 250.0, lastCheck = t0 + m) }
            n += PriceDrop.scan(w.store, t0 + m) { _, _, _ -> }               // Buy on: bought by itself - no drop alert
            w.store.update("b") { it.copy(buy = false) }
            n += PriceDrop.scan(w.store, t0 + 2 * m) { _, _, _ -> }           // Buy switched off: measured from the price now ($250), no alert
            w.store.update("b") { it.copy(price = 230.0, lastCheck = t0 + 3 * m) }
            val after = PriceDrop.scan(w.store, t0 + 3 * m) { _, _, _ -> }    // a further $20 (8%): alert
            n == 0 && after == 1 && w.store.product("b")!!.dropRef == 230.0 }
        t("152_price_drop_alerts_skip_ntfy_when_pc_has_channel") {
            val pcT = "phone-pcchannel123"
            !NtfyAlerts.shouldSend(true, pcT, "drop", true) && NtfyAlerts.shouldSend(true, pcT, "drop", false) &&
                RefreshTiming.MIN_MS in 500..1500 && RefreshTiming.MAX_MS >= 10_000 }
        // ---- 2.13 (owner, 2026-11-18 5:41 PM): useless Activity lines hidden (kept for reports), a restock said in ONE line
        t("153_report_only_lines_hidden_from_activity_kept_for_reports") {
            val w = World()
            w.store.log("Updated to v2.12.")
            w.store.log("Installing the update to v2.12 (the app restarts by itself; watching continues).", quiet = true)
            w.store.log("The watching notice was swiped away - watching goes on, and the notice stays away.", quiet = true)
            val all = w.store.log(); val shown = Store.shown(all)
            all.any { it.contains("Installing the update") } && all.any { it.contains("swiped away") } &&
                shown.none { it.contains("Installing the update") || it.contains("swiped away") || it.contains("started (Amazon") } &&
                shown.any { it.contains("Updated to v2.12.") } }
        t("154_crowd_tip_restock_said_in_one_line") {
            val w = World(desk = true); w.add("B0TEST0001", 120.0, true, price = 89.99)
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001")); w.engine.step()
            val shown = Store.shown(w.store.log())
            val ours = shown.filter { it.contains("B0TEST0001") || it.contains("Test Product") }
            ours.size == 1 && ours[0].contains("in stock at \$89.99 (another Restalker spotted it first) - the linked desktop buys it (this phone stands by).") &&
                w.store.log().any { it.contains("another Restalker saw it in stock - looking now") } && w.amz.begins == 0 }
        t("155_crowd_tip_not_in_stock_no_activity_line") {
            val w = World(desk = true); w.add("B0TEST0001", 120.0, true, stock = false)
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001")); w.engine.step()
            // 1.1.19 (owner, 2026-12-14: the feed "should show how many times a product was noticed"): one line - counted per day on the Activity tab
            Store.shown(w.store.log()).count { it.contains("B0TEST0001") || it.contains("Test Product") } == 1 &&
                Store.shown(w.store.log()).any { it.contains("alerted - gone when this phone looked (another Restalker spotted it first)") && ActivityLog.important(it) } &&
                w.store.log().any { it.contains("not in stock when this phone looked") } }
        t("156_own_restock_one_line_then_buying") {
            val w = World(); w.add("B0TEST0002", 120.0, true, price = 99.99); w.check("B0TEST0002")
            val shown = Store.shown(w.store.log())
            shown.count { it.contains("in stock at \$99.99 - buying it now.") } == 1 && shown.none { it.contains("BUYABLE") } }
        // ---- 2.14 (phone report 2026-11-19: high data use on mobile data while covering for a stopped PC)
        t("157_data_meter_by_activity_outermost_only") {
            var rx = 1000L; val m = DataMeter { rx }
            m.run("looks") { rx += 200 * 1024 }; m.run("looks") { rx += 300 * 1024 }
            m.run("checkouts") { rx += 1024 * 1024; m.run("looks") { rx += 100 * 1024 } }      // (a look inside a checkout is the checkout's)
            val t = m.text(5L * 1024 * 1024)
            val none = DataMeter { -1L }.also { d -> d.run("looks") { } }
            m.of("looks") == 500L * 1024 && m.count("looks") == 2 && m.of("checkouts") == 1124L * 1024 && m.count("checkouts") == 1 &&
                t.contains("looks 0.5 MB (2, about 250 KB each)") && t.contains("checkouts 1.1 MB (1,") && t.contains("other (between looks") &&
                none.of("looks") == 0L && DataMeter { 0L }.text(-1).contains("nothing measured yet") }
        t("158_engine_meters_looks_and_rests_the_page_between_looks") {
            var rx = 0L
            val w = World(); w.add("B0TEST0003", 50.0, false, price = 99.99)
            val e = Engine(w.store, w.amz, w.said, w.clock, rxBytes = { rx += 1000; rx })
            e.check(w.p("B0TEST0003"))
            val r0 = w.amz.rests
            w.clock.t += 10_000; e.step()                                  // (next look in ~80 s: the page rests meanwhile)
            e.meter.count("looks") == 1 && e.meter.of("looks") > 0 && w.amz.rests > r0 }
        t("159_standby_line_says_the_real_reason") {
            val w = World(desk = false); w.other = true; w.add("B0TEST0004", 120.0, true, price = 89.99)
            w.check("B0TEST0004")
            val shown = Store.shown(w.store.log())
            shown.any { it.contains("in stock at \$89.99 - another phone / tablet buys it (this one stands by).") } &&
                shown.none { it.contains("the linked desktop buys it") } && w.amz.begins == 0 }
        // ---- 2.15 (owner, 2026-11-19: "Its a race to checkout, so whichever happens first is the winner and should lock the product")
        fun raceWorld(claim: Boolean?, mode: String = "both", desk: Boolean = true): Triple<World, Engine, ArrayList<String>> {
            val w = World(desk = desk); w.mode = mode
            val rel = ArrayList<String>()
            val e = Engine(w.store, w.amz, w.said, w.clock, { w.net }, { w.desk }, { w.other }, { w.mode }, { a -> w.verdicts[a] },
                failover = { w.fo }, pcHanded = { w.handed }, raceOn = { true }, raceLock = { claim }, raceRelease = { a, r -> rel += "$a:$r" })
            return Triple(w, e, rel)
        }
        t("160_race_won_orders_at_once_and_keeps_the_others_out") {
            val (w, e, rel) = raceWorld(true)
            w.add("B0TEST0001", 120.0, true); e.check(w.p("B0TEST0001"))
            w.p("B0TEST0001").purchased && w.amz.places == 1 && rel == listOf("B0TEST0001:bought") &&
                w.store.log().none { it.contains("waiting for the PC's own try") } }          // (no 2.2 wait: the lock decides)
        t("161_race_lost_never_orders_and_counts_nothing_against_this_device") {
            val (w, e, rel) = raceWorld(false)
            w.add("B0TEST0001", 120.0, true); e.check(w.p("B0TEST0001"))
            val p = w.p("B0TEST0001")
            w.amz.places == 0 && !p.purchased && !p.attempted && p.buy && p.fails == 0 && rel.isEmpty() &&
                p.status.startsWith("ANOTHER OF YOUR DEVICES IS ORDERING IT") && w.said.problems.isEmpty() && w.said.needYou.isEmpty() }
        t("162_race_lock_not_reachable_falls_back_to_the_pc_first_rule") {
            val (w, e, rel) = raceWorld(null)
            w.verdicts["B0TEST0001"] = "bought" to w.clock.t
            w.add("B0TEST0001", 120.0, true); e.check(w.p("B0TEST0001"))
            w.amz.places == 0 && rel.isEmpty() && w.p("B0TEST0001").status.startsWith("THE PC BOUGHT IT") }
        t("163_race_won_but_amazon_says_no_order_frees_the_lock") {
            val (w, e, rel) = raceWorld(true)
            w.add("B0TEST0001", 120.0, true); w.amz.placeFail = 1; e.check(w.p("B0TEST0001"))
            !w.p("B0TEST0001").purchased && rel == listOf("B0TEST0001:failed") }
        t("164_race_on_two_phones_both_may_buy_pc_mode_still_only_watches") {
            val (w, e, _) = raceWorld(true, desk = false); w.other = true
            w.add("B0TEST0001", 120.0, true); e.check(w.p("B0TEST0001"))
            val (w2, e2, _) = raceWorld(true, mode = "pc", desk = true)
            w2.add("B0TEST0002", 120.0, true); e2.check(w2.p("B0TEST0002"))
            w.amz.places == 1 && w2.amz.places == 0 }
        t("165_race_ready_only_when_every_linked_device_knows_the_lock") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val (net, posts) = hub()
            val wa = World(); val la = Link(wa.store, net, { mapOf("amz" to true) }) { wa.clock.t }
            la.connect(code); la.cycle()
            val sentLk = posts.mapNotNull { LinkCrypto.unseal(sec, it)?.let { j -> MiniJson.obj(j) } }.any { it["lk"] == true }
            fun pc(lk: Boolean) = posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-pc", "r" to "desktop", "at" to wa.clock.t / 1000.0,
                "amz" to true, "items" to emptyList<Any>(), "lk" to lk))))
            pc(false); la.cycle(); val oldPc = la.raceReady()
            pc(true); la.cycle(); val newPc = la.raceReady()
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "p-old", "r" to "phone", "at" to wa.clock.t / 1000.0, "amz" to true,
                "items" to emptyList<Any>()))))
            la.cycle(); val oldPhone = la.raceReady()
            val g = la.lockGroup()
            sentLk && !oldPc && newPc && !oldPhone && g != null && g.length == 32 && g == LinkCrypto.lockGroup(sec) && g.matches(Regex("[0-9a-f]{32}")) }
        t("166_activity_shows_only_restocks_checkouts_and_problems") {
            val keep = listOf("11-18 21:57:34  Nauctis Collector Booster Box: in stock at \$323.88 (another Restalker spotted it first) - the linked desktop buys it (this phone stands by).",
                "11-19 04:39:59  Nauctis Secret Lair Bundle: CHECKOUT started (\$89.99, cap \$90.00)",
                "11-19 04:40:04  Nauctis Secret Lair Bundle: not bought - Amazon checkout: sold out under us",
                "11-19 05:00:00  X: BOUGHT at \$89.99 - order 111-2", "11-19 05:01:00  X: PRACTICE checkout started",
                "11-19 05:02:00  X: price drop to \$300.00 (was \$330.00).",
                "11-18 14:44:48  Updated to v2.11.", "11-19 05:04:00  X: ANOTHER: another of your devices got to Place your order first - not ordered here.")
            val drop = listOf("11-18 15:28:09  · The watching notice was swiped away - watching goes on.",
                "11-19 05:03:00  ! Report could not be sent (no internet?) - try again.",        // (1.0.2: reports are not events)
                "11-19 04:40:05  Report sent (code rkr-abc): automatic: X: not bought - sold out",
                "11-17 17:50:25  Phone / tablet 51c1: set to Both buy (from this device).", "11-17 17:38:33  The Hobbit Collector Booster Box: cap \$485.00.",
                "11-17 17:38:33  X: Buy ON.", "11-16 11:01:39  Watching switched ON.", "11-16 15:11:52  From the desktop: Reality Fracture Collector Booster Box added (cap \$330.00).",
                "11-19 04:40:04    checkout step: FLOW_BLOCKED - sold out", "11-16 15:10:49  Linked with the desktop. Products are shared from now on.",
                "11-17 17:38:12  The Hobbit Collector Booster Box: looked at by you - for sale over your cap (\$699.99)")
            val days = ActivityLog.byDay(listOf("11-18 10:00:00  a", "11-18 11:00:00  b", "11-19 09:00:00  c"))
            val jan = java.time.LocalDate.of(2027, 1, 2).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            keep.all { ActivityLog.important(it) } && drop.none { ActivityLog.important(it) } &&
                days.map { it.first } == listOf("11-19", "11-18") && days[1].second == listOf("11-18 11:00:00  b", "11-18 10:00:00  a") &&
                ActivityLog.dayLabel("12-31", jan) == "Thursday, December 31" && ActivityLog.dayLabel("01-02", jan) == "Today" &&
                ActivityLog.dayLabel("01-01", jan) == "Yesterday" && ActivityLog.split("11-18 21:57:34  hello") == ("21:57" to "hello") }
        t("167_attention_marks_go_away_when_tapped_and_come_back_daily") {
            val items = listOf(Attention.Item("signin", "amazon", "Sign in to Amazon"), Attention.Item("battery", "phone", "Allow watching all day"))
            val s0 = emptyMap<String, String>()
            val shown0 = Attention.showing(items, s0, true, "2026-11-19")
            val s1 = Attention.tapped(s0, items, "amazon", "2026-11-19")
            val shown1 = Attention.showing(items, s1, true, "2026-11-19")
            val next = Attention.showing(items, s1, true, "2026-11-20")
            val off = Attention.showing(items, s1, false, "2026-11-20")
            val s2 = Attention.tapped(s1, items.drop(1), "phone", "2026-11-20")      // (signed in meanwhile: its entry goes)
            val back = Settings.fromMap(MiniJson.obj(MiniJson.write(Settings(attnDaily = false, attnSeen = s1, modeV = 1).toMap())))
            shown0.size == 2 && shown1.map { it.key } == listOf("battery") && next.size == 2 && off.map { it.key } == listOf("battery") &&
                s2 == mapOf("battery" to "2026-11-20") && !back.attnDaily && back.attnSeen == s1 && back.modeV == 1 && Settings().attnDaily }
        // 2.15 (owner: "the CAP should not be required to watch, but is required for buying")
        // 1.1.16 (owner, 2026-12-06: "No restock notifications should be given to watchers if they have no cap set ... The only exception
        // ... an alert sent if an item is restocked at MSRP"): until 1.1.15 a product without a cap was told at ANY price
        t("168_no_cap_watch_is_read_and_shared_never_told_never_bought_but_told_once_at_or_under_msrp") {
            val w = World(); val seen = ArrayList<String>()
            val e = Engine(w.store, w.amz, w.said, w.clock, { "wifi" }, { false }, { false }, { "both" }, { null }, onSighting = { a, _ -> seen.add(a) })
            w.add("B0NOCAP001", 0.0, buy = true, price = 650.0)          // (Buy on without a cap - e.g. an old record: still never bought)
            e.check(w.p("B0NOCAP001"))
            val p = w.p("B0NOCAP001")
            val noCap = !p.buyable && p.overCap && p.price == 650.0 && p.status.startsWith("in stock - no cap set") && w.said.restocks.isEmpty() && w.amz.begins == 0 && w.amz.places == 0 &&
                seen == listOf("B0NOCAP001") && p.inStock                                       // read, shown as in stock, shared with the others - not told
            // with a published MSRP: over it - not told; at or under it - told, once for the restock
            w.add("B0NOCAP009", 0.0, buy = false, price = 520.0); w.store.update("idB0NOCAP009") { it.copy(msrp = 455.88) }
            e.check(w.p("B0NOCAP009"))
            val overMsrp = w.said.restocks.isEmpty() && w.p("B0NOCAP009").overCap
            w.amz.items["B0NOCAP009"] = FakeAmazon.Item(true, 455.88, "Magic: The Gathering Test Product B0NOCAP009 Collector Booster Box")
            e.check(w.p("B0NOCAP009")); e.check(w.p("B0NOCAP009"))
            val atMsrp = w.said.restocks == listOf("B0NOCAP009") && w.p("B0NOCAP009").buyable && w.amz.begins == 0
            // muted by you: never told (a product with a cap, at or under it)
            w.add("B0NOCAP010", 100.0, buy = false, price = 90.0); w.store.update("idB0NOCAP010") { it.copy(muted = true) }
            e.check(w.p("B0NOCAP010"))
            val muted = w.said.restocks == listOf("B0NOCAP009") && w.p("B0NOCAP010").buyable && w.store.log().any { it.contains("muted by you") }
            println("    168: noCap=$noCap overMsrp=$overMsrp atMsrp=$atMsrp muted=$muted | ${p.status}")
            noCap && overMsrp && atMsrp && muted &&
                Product(id = "x", asin = "B0NOCAP001", cap = 0.0).forPage()["cap"] == NEVER_CAP && Product(id = "x", asin = "B0NOCAP001", cap = 0.0, msrp = 455.88).forPage()["cap"] == 455.88 &&
                Product(id = "x", asin = "B0NOCAP001", cap = 80.0, msrp = 455.88).forPage()["cap"] == 80.0
        }
        t("169_no_cap_buy_now_on_the_message_asks_for_a_cap") {
            val w = World(); w.add("B0NOCAP002", 0.0, buy = false, price = 90.0)
            w.engine.send(Engine.Cmd.BuyNow(w.p("B0NOCAP002").id)); w.engine.step()
            w.amz.begins == 0 && w.said.needYou.any { it.startsWith("Not bought - no cap") } && !w.p("B0NOCAP002").buy
        }
        // 2.15 (owner: "When the app starts up, it should do an automatic 1 time check of all products so that the data is included as a base")
        t("170_start_up_look_writes_prices_of_unwatched_products_quietly") {
            val w = World(); val seen = ArrayList<String>()
            val e = Engine(w.store, w.amz, w.said, w.clock, { "wifi" }, { false }, { false }, { "both" }, { null }, onSighting = { a, _ -> seen.add(a) })
            w.add("B0BASE0001", 0.0, buy = false, price = 120.0); w.store.update("idB0BASE0001") { it.copy(watch = false) }
            w.add("B0BASE0002", 0.0, buy = false, stock = false); w.store.update("idB0BASE0002") { it.copy(watch = false) }
            e.send(Engine.Cmd.Baseline("idB0BASE0001")); e.step()
            e.send(Engine.Cmd.Baseline("idB0BASE0002")); e.step()
            val a = w.p("B0BASE0001"); val b = w.p("B0BASE0002")
            val quiet = a.price == 120.0 && a.lastCheck > 0 && b.lastCheck > 0 && b.status.startsWith("out of stock") && w.said.restocks.isEmpty() && seen.isEmpty() &&
                w.amz.begins == 0 && w.store.log().none { it.contains("B0BASE") && !it.contains("  " + Store.QUIET) && ActivityLog.important(it) }
            val n = w.amz.gotoCount
            e.send(Engine.Cmd.Baseline("idB0BASE0001")); e.step()                       // looked at a moment ago: not again
            val fresh = w.amz.gotoCount == n
            w.store.update("idB0BASE0001") { it.copy(watch = true, cap = 150.0) }        // switched on later with a cap, still in stock under it: the message comes then
            e.check(w.p("B0BASE0001"))
            quiet && fresh && w.said.restocks == listOf("B0BASE0001")
        }
        t("171_start_up_look_watched_product_usual_look_and_respects_wifi_only") {
            val w = World(); w.add("B0BASE0003", 100.0, buy = true, price = 95.0)
            w.store.setSettings { it.copy(wifiOnly = true) }; w.net = "mobile"
            w.engine.send(Engine.Cmd.Baseline("idB0BASE0003")); w.engine.step()
            val skipped = w.amz.gotoCount == 0
            w.net = "wifi"; w.store.setSettings { it.copy(wifiOnly = false) }
            w.engine.send(Engine.Cmd.Baseline("idB0BASE0003")); w.engine.step()
            skipped && w.amz.places == 1
        }
        // 1.0 (owner, 2026-11-19: '"Bought" should be sortable by all, product, store, etc.')
        t("172_bought_groups_by_month_product_store_device") {
            val z = java.time.ZoneId.of("UTC")
            val at = { y: Int, m: Int, d: Int -> java.time.LocalDate.of(y, m, d).atTime(12, 0).atZone(z).toInstant().toEpochMilli() }
            val list = listOf(
                Buy(at(2026, 11, 18), "Amazon", "Nauctis Bundle", 89.99, "the app", "Pixel 9", "B0A", true),
                Buy(at(2026, 11, 2), "Walmart", "Hobbit Box", 455.88, "Chrome", "Desktop", "", false),
                Buy(at(2026, 10, 30), "Amazon", "hobbit box", null, "Firefox", "Desktop", "B0B", false),
                Buy(at(2026, 11, 19), "Amazon", "", 10.0, "the app", "Galaxy Tab", "B0C", false),
                Buy(at(2025, 12, 31), "Best Buy", "Nauctis Bundle", 80.0, "Edge", "Desktop", "", false))
            val all = Buys.grouped(list, Buys.ALL, z); val pr = Buys.grouped(list, Buys.PRODUCT, z)
            val st = Buys.grouped(list, Buys.STORE, z); val dv = Buys.grouped(list, Buys.DEVICE, z)
            val none = Buys.grouped(emptyList(), Buys.ALL, z)
            none.isEmpty() &&
                // All: a bar per month, the newest month first; inside, the newest purchase first; the month's total (no price = not counted)
                all.map { it.title } == listOf("November 2026", "October 2026", "December 2025") && all.map { it.key } == listOf("m:2026-11", "m:2026-10", "m:2025-12") &&
                all[0].rows.map { it.asin } == listOf("B0C", "B0A", "") && Math.abs(all[0].total - 555.87) < 0.001 && all[1].total == 0.0 &&
                // Product: A to Z, upper / lower case the same product; no name = its Amazon code
                pr.map { it.title } == listOf("B0C", "Hobbit Box", "Nauctis Bundle") && pr[1].rows.size == 2 && pr[1].rows[0].store == "Walmart" &&
                Math.abs(pr[2].total - 169.99) < 0.001 &&
                // Store: A to Z
                st.map { it.title } == listOf("Amazon", "Best Buy", "Walmart") && st[0].rows.size == 3 &&
                // Device: this device first (marked), then A to Z
                dv.map { it.title } == listOf("Pixel 9 (this device)", "Desktop", "Galaxy Tab") && dv[1].rows.size == 3 &&
                // every purchase is in exactly one group, whatever the grouping
                listOf(all, pr, st, dv).all { g -> g.sumOf { it.rows.size } == list.size && g.all { it.rows == it.rows.sortedByDescending { r -> r.at } } }
        }
        // 1.0 (owner, 2026-11-19: "My version of the app should clearly distinguish itself as "beta" whereas all other versions should be standard")
        t("173_beta_only_while_newer_than_the_version_everyone_has") {
            val note = "{\"version\": \"2.14\", \"code\": 25, \"apk\": \"x\", \"sha256\": \"y\"}"
            UpdatePlan.publicCode(note) == 25L && UpdatePlan.publicCode("") == null && UpdatePlan.publicCode("not json") == null &&
                UpdatePlan.publicCode("{\"code\": 0}") == null && UpdatePlan.publicCode(null) == null &&
                UpdatePlan.isBeta(27, 25, false) && UpdatePlan.isBeta(27, 25, true) &&            // newer than everyone's: beta (whoever runs it)
                !UpdatePlan.isBeta(27, 27, true) && !UpdatePlan.isBeta(27, 27, false) &&          // released to everyone: standard, the owner's too
                !UpdatePlan.isBeta(25, 27, false) && !UpdatePlan.isBeta(25, 27, true) &&          // an older copy: standard
                UpdatePlan.isBeta(27, null, true) && !UpdatePlan.isBeta(27, null, false) &&       // not known yet: only the owner's devices
                // the name starts again at 1.0.0, the code keeps counting: 1.0.0 (code 27) is offered to a 2.15 (code 26), never the other way
                UpdatePlan.parse("{\"version\": \"1.0.0\", \"code\": 27, \"apk\": \"${UpdatePlan.APK_PREFIX}1.0.0/restalker-mobile-1.0.0.apk\", \"sha256\": \"${"a".repeat(64)}\"}", 26)?.version == "1.0.0" &&
                APP_VERSION.count { it == '.' } == 2 &&                                           // (three parts: a two-part 1.x would meet its old release)
                UpdatePlan.parse("{\"version\": \"2.15\", \"code\": 26, \"apk\": \"${UpdatePlan.APK_PREFIX}2.15/restalker-mobile-2.15.apk\", \"sha256\": \"${"a".repeat(64)}\"}", 27) == null
        }
        // 1.0.2 (owner: "each notification should have a basic one line of what happened ... only once for each event ... a restock happened,
        // what action was taken, and the ultimate result in the same notification")
        t("172_activity_one_entry_per_event") {
            val raw = listOf(
                "11-19 04:39:10  Nauctis Secret Lair Bundle: in stock at \$89.99 - buying it now.",
                "11-19 04:39:11  Nauctis Secret Lair Bundle: CHECKOUT started (\$89.99, cap \$90.00)",
                "11-19 04:40:02  Nauctis Secret Lair Bundle: not bought - Amazon checkout: Amazon took the product out of the checkout - sold out under us (Amazon says: \"Sorry, the quantity you requested is no longer available.\")",
                "11-19 04:40:05  Report sent (code rkr-abc): automatic: Nauctis Secret Lair Bundle: not bought - Amazon checkout",
                "11-19 04:41:00  Nauctis Secret Lair Bundle: CHECKOUT started (\$89.99, cap \$90.00)",
                "11-19 04:41:40  Nauctis Secret Lair Bundle: not bought - Amazon checkout: Amazon took the product out of the checkout - sold out under us",
                "11-19 13:47:00  Nauctis Collector Booster Box: in stock at \$323.88 (another Restalker spotted it first) - another phone / tablet buys it (this one stands by).",
                "11-19 14:05:00  Magic: The Gathering | The Hobbit Collector Booster Box: in stock at \$99.99 - buying it now.",
                "11-19 14:05:01  Magic: The Gathering | The Hobbit Collector Booster Box: CHECKOUT started (\$99.99, cap \$120.00)",
                "11-19 14:05:03  Magic: The Gathering | The Hobbit Collector Booster Box: Place your order allowed (item \$99.99) - waiting for Amazon's confirmation",
                "11-19 14:05:05  Magic: The Gathering | The Hobbit Collector Booster Box: BOUGHT at \$99.99 - order 111-1000000-2000001. Looking it up in your Amazon orders before telling you.",
                "11-19 16:36:00  ! The report could not be sent (no internet?) - try again.",
                "11-19 23:04:00  Updated to v1.0.1.",
                "11-19 23:10:00  Star Trek Collector Booster Box: cap \$555.00.",
                "11-19 23:11:00  Star Trek Collector Booster Box: price drop to \$399.99 (was \$455.00).")
            val ev = ActivityLog.events(raw.filter { ActivityLog.important(it) })
            val txt = ev.map { "${it.time} ${it.product} | ${it.text} | ${it.tone}" }
            txt.forEach { println("    $it") }
            ev.size == 5 &&
                txt[0] == "23:11 Star Trek Collector Booster Box | Price drop to \$399.99 (was \$455.00) | 0" &&
                txt[1] == "23:04  | Updated to v1.0.1 | 0" &&
                txt[2] == "14:05 Magic: The Gathering | The Hobbit Collector Booster Box | In stock \$99.99 → checkout → bought at \$99.99 · order 111-1000000-2000001 | 1" &&
                txt[3] == "13:47 Nauctis Collector Booster Box | In stock \$323.88 (another Restalker spotted it) → another of your devices buys it | 0" &&
                txt[4] == "04:39 Nauctis Secret Lair Bundle | In stock \$89.99 → checkout (2 tries) → missed (sold out) | -1" &&
                ev.none { it.text.contains("rkr-") } && ActivityLog.eventsByDay(ev).size == 1
        }
        t("173_activity_a_new_restock_later_is_a_new_event") {
            val raw = listOf(
                "11-19 04:39:10  X Box: in stock at \$80.00 - you were sent a message.",
                "11-19 06:00:00  X Box: in stock at \$85.00 - you were sent a message.",
                "11-19 06:01:00  X Box: CHECKOUT started (\$85.00, cap \$90.00)",
                "11-19 06:02:00  X Box: another of your devices got to Place your order first - not ordered here.")
            val ev = ActivityLog.events(raw.filter { ActivityLog.important(it) })
            ev.map { it.text } == listOf("In stock \$85.00 → checkout → another of your devices ordered it", "In stock \$80.00 → you were sent a message")
        }
        // ---- 1.0.4 (owner, 2026-11-20, notes 1-3): how old the data is; presence of the linked devices; watch hours; the message limit
        t("177_in_stock_now_only_when_seen_in_the_last_6_hours_and_ages_in_words") {
            val now = 1_800_000_000_000L; val h = 3_600_000L
            val fresh = Product("a", "B0AGE00001", cap = 100.0, watch = false, overCap = true, price = 120.0, lastCheck = now - 5 * h)
            val old = fresh.copy(id = "b", lastCheck = now - 7 * h)
            val pcFresh = old.copy(id = "c", dSt = "in", dPr = 90.0, dAt = now - 60_000)          // the linked PC saw it a minute ago
            val pcOld = Product("d", "B0AGE00004", cap = 100.0, dSt = "over", dPr = 130.0, dAt = now - 17 * h)
            val out = Product("e", "B0AGE00005", cap = 100.0, lastCheck = now - 1000)
            fresh.hot(now) && !old.hot(now) && old.inStock && pcFresh.hot(now) && !pcOld.hot(now) && pcOld.inStock && !out.hot(now) &&
                Ago.words(2_000) == "just now" && Ago.words(54_000) == "54s ago" && Ago.words(12 * 60_000L) == "12 min ago" &&
                Ago.words(6 * h + 5 * 60_000) == "6 h ago" && Ago.words(47 * h) == "47 h ago" && Ago.words(72 * h) == "3 days ago" &&
                Product.HOT_FRESH_MS == Engine.BASELINE_FRESH }
        t("178_watch_hours_rule") {
            val W = WatchHours
            val utc = java.util.TimeZone.getTimeZone("UTC"); val la = java.util.TimeZone.getTimeZone("America/Los_Angeles")
            val t = java.time.ZonedDateTime.of(2026, 11, 20, 23, 30, 0, 0, java.time.ZoneId.of("UTC")).toInstant().toEpochMilli()
            val night = Settings(hoursOn = true, hoursFrom = 22 * 60, hoursTo = 7 * 60)
            val day = Settings(hoursOn = true, hoursFrom = 9 * 60, hoursTo = 17 * 60)
            W.minuteOfDay(t, utc) == 23 * 60 + 30 && W.minuteOfDay(t, la) == 15 * 60 + 30 &&
                W.inside(Settings(), t, utc) &&                                              // off: all day
                W.inside(night, t, utc) && !W.inside(night, t, la) &&                        // over midnight: 11:30 PM in, 3:30 PM out
                W.inside(true, 22 * 60, 7 * 60, 6 * 60 + 59) && !W.inside(true, 22 * 60, 7 * 60, 7 * 60) && W.inside(true, 22 * 60, 7 * 60, 22 * 60) &&
                !W.inside(day, t, utc) && W.inside(day, t, la) && W.inside(true, 9 * 60, 17 * 60, 9 * 60) && !W.inside(true, 9 * 60, 17 * 60, 17 * 60) &&
                W.inside(true, 600, 600, 5) &&                                               // the same time twice: all day
                W.label(22 * 60) == "10:00 PM" && W.label(0) == "12:00 AM" && W.label(12 * 60 + 5) == "12:05 PM" && W.label(7 * 60 + 30) == "7:30 AM" &&
                W.words(Settings()) == "All day" && W.words(night) == "10:00 PM - 7:00 AM" && W.step(0, -30) == 1410 && W.step(1410, 30) == 0 &&
                Settings.fromMap(MiniJson.obj(MiniJson.write(night.toMap()))) == night && !Settings.fromMap(mapOf("watching" to true)).hoursOn &&
                Settings.fromMap(mapOf("hoursFrom" to 99999L, "hoursTo" to -5L)).let { it.hoursFrom == 1439 && it.hoursTo == 0 } }
        t("179_outside_the_watch_hours_nothing_is_looked_at_or_bought_but_check_now_still_runs") {
            val utc = java.util.TimeZone.getTimeZone("UTC")
            val w = World()
            val eng = Engine(w.store, w.amz, w.said, w.clock, { "wifi" }, zone = { utc })
            w.add("B0TEST0901", 120.0, true, stock = true, price = 99.0)
            val min = WatchHours.minuteOfDay(w.clock.t, utc)
            // the hours end right now: outside
            w.store.setSettings { it.copy(hoursOn = true, hoursFrom = WatchHours.step(min, -120), hoursTo = min) }
            repeat(5) { eng.step() }
            val idle = w.amz.gotoCount == 0 && w.amz.places == 0 && !eng.inHours() && w.said.last.startsWith("Outside your watch hours")
            eng.send(Engine.Cmd.Crowd("B0TEST0901")); eng.send(Engine.Cmd.Go("B0TEST0901")); eng.step(); eng.step()
            val tipsIgnored = w.amz.gotoCount == 0
            // inside again: it is looked at and bought
            w.store.setSettings { it.copy(hoursFrom = WatchHours.step(min, -60), hoursTo = WatchHours.step(min, 60)) }
            repeat(8) { eng.step() }
            idle && tipsIgnored && eng.inHours() && w.amz.places == 1 && w.p("B0TEST0901").purchased
        }
        t("180_message_limit_answer_and_what_waits") {
            val now = 1_800_000_000_000L
            val body = "{\"username\":\"*\",\"role\":\"anonymous\",\"limits\":{\"basis\":\"ip\",\"messages\":250,\"attachment_total_size\":20971520}," +
                "\"stats\":{\"messages\":230,\"messages_remaining\":20,\"reset_at\":${now / 1000 + 3600}}}"
            val q = NtfyQuota.parse(body, now)!!
            val empty = q.copy(left = 0)
            q.limit == 250 && q.left == 20 && q.resetAt == now + 3_600_000L && NtfyQuota.parse("<html>", now) == null && NtfyQuota.parse("{}", now) == null &&
                !NtfyQuota.may(q, now, NtfyQuota.KEEP_FOR_URGENT) && NtfyQuota.may(q.copy(left = 41), now, NtfyQuota.KEEP_FOR_URGENT) &&
                !NtfyQuota.may(q.copy(left = 100), now, NtfyQuota.KEEP_FOR_NORMAL) && NtfyQuota.may(null, now, 100) &&      // not known: send
                NtfyQuota.may(q, now + 3_600_001L, 100) &&                                    // the count started again: send
                NtfyQuota.may(q, now + 7 * 3_600_000L, 100) &&                                // an old answer: not trusted
                NtfyQuota.usedUp(empty, now) && !NtfyQuota.usedUp(q, now) && !NtfyQuota.usedUp(empty, now + 3_600_001L) && !NtfyQuota.usedUp(null, now) &&
                NtfyQuota.fromMap(MiniJson.obj(MiniJson.write(q.toMap()))) == q }
        t("181_presence_from_the_relay_shows_a_running_pc_and_tablet_while_the_link_channel_is_silent") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val posts = ArrayList<String>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = posts.mapIndexed { i, b -> MiniJson.write(mapOf("event" to "message", "id" to "m$i", "time" to 1_800_000_000L + i, "message" to b)) }.joinToString("\n")
            }
            val wa = World(); val la = Link(wa.store, net, { mapOf("amz" to true, "nm" to "Phone", "vn" to "1.0.4") }) { wa.clock.t }
            la.connect(code)
            val t0 = wa.clock.t / 1000.0
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to t0, "amz" to true, "lk" to true, "items" to emptyList<Any>()))))
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "p-tab", "r" to "phone", "at" to t0, "amz" to true, "nm" to "Tablet", "vn" to "2.14", "bm" to "both", "items" to emptyList<Any>()))))
            la.cycle()
            // 17 hours later nothing new came over the link channel (the day's free messages were used up) ...
            wa.clock.t += 17 * 3_600_000L
            val t1 = wa.clock.t / 1000.0
            val stale = la.devices("Phone")
            val staleLine = la.state().second
            // ... but the relay heard the PC 4 minutes ago and the tablet 9 minutes ago (their sealed words), plus someone else's beat
            fun w(d: String, r: String, nm: String, vn: String) = LinkCrypto.seal(sec, MiniJson.write(mapOf("d" to d, "r" to r, "nm" to nm, "vn" to vn)))
            val other = LinkCrypto.seal(ByteArray(32) { 7 }, MiniJson.write(mapOf("d" to "d-evil", "r" to "desktop", "nm" to "x", "vn" to "v1")))
            val took = la.takePresence(listOf(w("d-x", "desktop", "PC", "v145") to t1 - 240, w("p-tab", "phone", "Tablet", "1.0.4") to t1 - 540,
                w("p-new", "phone", "Old phone", "1.0.4") to t1 - 100, other to t1 - 5, "garbage" to t1, w("d-x", "desktop", "PC", "v145") to t1 + 9999))
            val d = la.devices("Phone")
            val pc = d.first { it.pc }; val tab = d.first { it.id == "p-tab" }; val nw = d.first { it.id == "p-new" }
            val line = la.state().second
            // the buying rules still go by the link channel alone: the PC's post is 17 h old -> this phone buys
            val buyRule = !la.desktopBuys() && la.pcSyncBehindS() in (17 * 3600L - 5)..(17 * 3600L + 5)
            // its own words are sealed with the link secret and say who it is
            val mine = MiniJson.obj(LinkCrypto.unseal(sec, la.who()))!!
            // a new link forgets the old link's presence; kept across a restart otherwise
            val again = Link(wa.store, net, { mapOf("nm" to "Phone") }) { wa.clock.t }.devices("Phone").first { it.pc }.agoS
            la.unlink()
            stale.first { it.pc }.agoS >= 17 * 3600 && staleLine.contains("silent") && took == 3 &&
                pc.agoS in 235..245 && pc.vn == "v145" && pc.syncAgoS >= 17 * 3600 && tab.agoS in 535..545 && tab.vn == "1.0.4" && tab.mode == "both" &&
                nw.agoS in 95..105 && nw.name == "Old phone" && nw.mode == "" && d.none { it.id == "d-evil" } && d.size == 4 &&
                line.contains("the PC is running") && line.contains("17 h ago") && buyRule &&
                mine["d"].asStr()!!.startsWith("p-") && mine["r"] == "phone" && mine["nm"] == "Phone" && mine["vn"] == "1.0.4" &&
                again in 235..245 && la.who() == null && la.devices("Phone").isEmpty() && la.takePresence(listOf(w("d-x", "desktop", "PC", "v145") to t1)) == 0 }
        t("182_a_choice_made_on_the_pc_reaches_this_device_and_the_hourly_post_waits_when_messages_are_low") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val posts = ArrayList<String>(); val inbox = ArrayList<String>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = inbox.joinToString("\n")
            }
            var low = false
            val w = World(); val l = Link(w.store, net, { mapOf("amz" to true, "nm" to "Phone") }, { low }) { w.clock.t }
            l.connect(code); l.cycle()
            val dev = MiniJson.obj(LinkCrypto.unseal(sec, posts.last()))!!["d"].asStr()!!
            fun desk(set: Map<String, Any?>?) {
                val t = w.clock.t / 1000.0
                val o = linkedMapOf<String, Any?>("v" to 1, "d" to "d-x", "r" to "desktop", "at" to t, "amz" to true, "items" to emptyList<Any>())
                if (set != null) o["set"] = set
                inbox.add(MiniJson.write(mapOf("event" to "message", "id" to "m${inbox.size + 1}", "time" to t, "message" to LinkCrypto.seal(sec, MiniJson.write(o)))))
            }
            w.clock.t += 60_000
            desk(mapOf("d" to "p-someone-else", "bm" to "phone", "fo" to true, "at" to w.clock.t / 1000.0)); l.cycle()
            val notMine = w.store.settings().buyMode == "both"
            w.clock.t += 60_000
            desk(mapOf("d" to dev, "bm" to "both", "fo" to false, "at" to w.clock.t / 1000.0)); l.cycle()
            val took = w.store.settings().let { it.buyMode == "both" && !it.failover } && w.store.log().any { it.contains("changed on the PC") }
            // an older change than this device's own choice does not win
            w.store.setSettings { it.copy(buyMode = "pc", buyModeAt = w.clock.t + 5_000) }
            w.clock.t += 60_000
            desk(mapOf("d" to dev, "bm" to "phone", "fo" to true, "at" to (w.clock.t - 120_000) / 1000.0)); l.cycle()
            val olderLost = w.store.settings().buyMode == "pc"
            // the hourly "still here": waits while few messages are left; a change still goes out at once
            l.cycle(); val n0 = posts.size
            low = true; w.clock.t += 61 * 60_000L; l.cycle()
            val waited = posts.size == n0
            w.add("B0TEST0911", 50.0, false); l.touched(); l.cycle()
            val changeWent = posts.size == n0 + 1
            low = false; w.clock.t += 61 * 60_000L; l.cycle()
            notMine && took && olderLost && waited && changeWent && posts.size == n0 + 2 }
        t("185_the_link_goes_over_the_relay_and_over_ntfy_only_for_a_device_that_reads_only_there") {
            val code = LinkCrypto.make(); val (ch, sec) = LinkCrypto.parse(code)!!
            val ntfyPosts = ArrayList<String>(); val ntfyBox = ArrayList<String>(); var ntfyGets = 0
            val relayPosts = ArrayList<Pair<String, String>>(); val relayBox = ArrayList<Map<String, Any?>>(); val goBox = ArrayList<Map<String, Any?>>()
            var relayUp = true; var id = 0
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { ntfyPosts.add(body); return 200 }
                override fun get(url: String): String { ntfyGets++; return ntfyBox.joinToString("\n") }
                override fun sync(reads: Map<String, String>): Map<String, List<Map<String, Any?>>>? {
                    if (!relayUp) return null
                    fun since(c: String) = reads[c]?.toIntOrNull() ?: 0
                    return mapOf(ch to relayBox.filter { (it["id"] as String).toInt() > since(ch) }, "$ch-go" to goBox.filter { (it["id"] as String).toInt() > since("$ch-go") })
                }
                override fun relayPost(channel: String, body: String): Boolean { if (!relayUp) return false; relayPosts.add(channel to body); return true }
            }
            val w = World(); val l = Link(w.store, net, { mapOf("amz" to true, "nm" to "Phone", "vn" to "1.0.6") }) { w.clock.t }
            val heard = ArrayList<Map<String, Any?>>(); l.onGo = { heard.add(it) }
            fun msg(d: String, r: String, extra: Map<String, Any?> = emptyMap()): String =
                LinkCrypto.seal(sec, MiniJson.write(linkedMapOf<String, Any?>("v" to 1, "d" to d, "r" to r, "at" to w.clock.t / 1000.0, "amz" to true, "items" to emptyList<Any>()) + extra))
            fun onRelay(text: String, go: Boolean = false) { (if (go) goBox else relayBox).add(mapOf("id" to (++id).toString(), "time" to w.clock.t / 1000.0, "event" to "message", "message" to text)) }
            fun onNtfy(text: String) { ntfyBox.add(MiniJson.write(mapOf("event" to "message", "id" to "n${ntfyBox.size + 1}", "time" to w.clock.t / 1000.0, "message" to text))) }
            fun lastPost() = MiniJson.obj(LinkCrypto.unseal(sec, relayPosts.last().second))!!
            // linking with a PC that already posts on the relay (v147): the phone finds it there - not one message on ntfy
            onRelay(msg("d-pc", "desktop", mapOf("rl" to 1)))
            l.connect(code); val r1 = l.cycle()
            val a = r1 == "ok" && ntfyPosts.isEmpty() && relayPosts.size == 1 && relayPosts[0].first == ch && lastPost()["rl"].asDouble() == 1.0 && l.pcReadsRelay() && !l.usesNtfy()
            // an hour of rounds later (the first 15 minutes after linking are over): ntfy is not even read in a usual round
            w.clock.t += 20 * 60_000L; l.cycle(); val g0 = ntfyGets
            w.clock.t += 60_000; l.cycle(); w.clock.t += 60_000; w.add("B0TEST0931", 50.0, false); l.touched(); l.cycle()
            val b = ntfyGets == g0 && ntfyPosts.isEmpty() && relayPosts.size == 2
            // the PC says an older app is on the link (nf): ntfy is read in that very round, the older phone is found, it gets ours there too
            w.clock.t += 60_000
            onNtfy(msg("p-old", "phone", mapOf("hi" to true, "nm" to "Old phone")))
            onRelay(msg("d-pc", "desktop", mapOf("rl" to 1, "nf" to 1)))
            l.cycle()
            val c = ntfyGets == g0 + 1 && ntfyPosts.size == 1 && l.onlyNtfy && l.usesNtfy() && lastPost()["nf"].asDouble() == 1.0 &&
                l.devices("Phone").any { it.name == "Old phone" }
            // the same post by both ways is taken once; the fast channel's messages from the PC reach the app once, a phone's never
            val go = msg("d-pc", "desktop", mapOf("go" to mapOf("a" to "B0TEST0931")))
            val al = msg("d-pc", "desktop", mapOf("al" to mapOf("ti" to "BOUGHT: x", "tx" to "y", "k" to "purchase bought")))
            onRelay(go, go = true); onRelay(al, go = true); onRelay(msg("p-other", "phone", mapOf("hb" to 1)), go = true)
            w.clock.t += 60_000; l.cycle(); w.clock.t += 60_000; l.cycle()
            val d = heard.size == 2 && heard[0]["go"].asMap()?.get("a") == "B0TEST0931" && heard[1]["al"].asMap()?.get("ti") == "BOUGHT: x" && !l.fresh(go) && l.fresh("rk1:new")
            // that phone updates (its post now carries rl): nothing on ntfy any more
            w.clock.t += 60_000; onRelay(msg("p-old", "phone", mapOf("rl" to 1, "nm" to "Old phone"))); onRelay(msg("d-pc", "desktop", mapOf("rl" to 1, "nf" to 0))); l.cycle()
            val n1 = ntfyPosts.size; w.clock.t += 60_000; w.add("B0TEST0932", 60.0, false); l.touched(); l.cycle()
            val e = !l.onlyNtfy && ntfyPosts.size == n1 && lastPost()["nf"].asDouble() == 0.0
            // the relay is not reached: the round and the post go over ntfy as before 1.0.6, and the post says so (rl 0)
            relayUp = false; w.clock.t += 60_000; w.add("B0TEST0933", 70.0, false); l.touched(); val r2 = l.cycle()
            val viaNtfy = MiniJson.obj(LinkCrypto.unseal(sec, ntfyPosts.last()))!!
            val f = r2 == "ok" && ntfyPosts.size == n1 + 1 && viaNtfy["rl"].asDouble() == 0.0 && l.usesNtfy() && !l.relayOk
            // its heartbeat on the fast channel: on the relay alone when the PC reads it there, on ntfy when the relay does not take it
            relayUp = true; w.clock.t += 60_000; l.cycle(); val n2 = ntfyPosts.size; val rp = relayPosts.size
            val hb1 = l.postGo(mapOf("hb" to 1)) && ntfyPosts.size == n2 && relayPosts.size == rp + 1 && relayPosts.last().first == "$ch-go"
            relayUp = false; val hb2 = l.postGo(mapOf("hb" to 1)) && ntfyPosts.size == n2 + 1
            a && b && c && d && e && f && hb1 && hb2 }
        t("186_the_crowds_line_on_the_relay_is_read_with_its_own_mark") {
            val w = World(); val cs = CrowdState(w.store) { w.clock.t }
            fun ev(id: String, c: String, asin: String, t: Double) = mapOf("id" to id, "time" to t, "event" to "message",
                "message" to MiniJson.write(Crowd.sighting(c, asin, 99.0, t)))
            val now = w.clock.t / 1000.0
            val looked = ArrayList<String>()
            val r1 = cs.takeRelay(listOf(ev("7", "aaaaaaaaaaaa", "B0TEST0941", now), ev("8", "bbbbbbbbbbbb", "B0TEST0941", now), ev("9", "aaaaaaaaaaaa", "B0TEST0942", now),
                ev("10", "aaaaaaaaaaaa", "B0NOTMINE1", now)), setOf("B0TEST0941", "B0TEST0942")) { looked.add(it); true }
            val old = cs.since
            // the same sighting on the old channel a moment later: no second look; the old channel's mark is its own
            val r2 = cs.take(listOf(MiniJson.write(mapOf("id" to "ntfyid1", "event" to "message", "message" to MiniJson.write(Crowd.sighting("aaaaaaaaaaaa", "B0TEST0941", 99.0, now))))),
                setOf("B0TEST0941", "B0TEST0942")) { looked.add(it); true }
            val again = CrowdState(w.store) { w.clock.t }
            r1 == listOf("B0TEST0941", "B0TEST0942") && r2.isEmpty() && cs.rsince == "10" && old == "" && cs.since == "ntfyid1" && again.rsince == "10" && again.since == "ntfyid1" &&
                looked.size == 2 }
        t("187_a_report_to_the_team_carries_no_order_number_and_the_answer_about_reports_is_kept") {
            val text = "- 11-20 14:02 B0TEST0001 \$99.99 order 111-1000000-2000001 verified=true\n11-20 14:02  Box: BOUGHT at \$99.99 - order 113-7654321-1234567. Looking it up.\nphone 555-1234567 stays, cap \$120.00, 2026-11-20"
            val out = Report.noOrders(text)
            val w = World(); w.store.setSettings { it.copy(reportAsked = true, autoReport = false) }
            val again = Store(w.dir); val fresh = World()
            // 1.1.11: the other stores' order numbers are hidden too (they have other shapes) - in the purchase list, the product's
            // status and the log; words after "order" that are no number stay
            val st = "- 11-30 09:00 Target B0TEST0001 \$89.99 order 102030000000 verified=true\n- 11-30 09:05 Best Buy B0TEST0002 \$54.99 order BBY01-806123456789 verified=true\n" +
                "- 11-30 09:06 Walmart B0TEST0003 \$20.00 order 2000123-456789 verified=true\n- 11-30 09:07 GameStop B0TEST0004 \$30.00 order - verified=false Unclear - check your GameStop orders\n" +
                "- B0TEST0001 cap \$100.00 box watch=true buy=false | BOUGHT at Target - order 102030000000 | Hobbit Box\n" +
                "11-30 09:00:09  Hobbit Box: BOUGHT at Target for \$89.99 - order 102030000000.\n11-30 09:00:10  Hobbit Box: 1 of 2 bought - the next order follows (Buy 2).\n" +
                "11-30 09:01:00  ! Avatar Box: order at GameStop unclear - Place order was pressed. Not bought again (press Re-arm after checking your GameStop orders).\n" +
                "reading your orders 12 times; one order per product; ORDER MAY HAVE BEEN PLACED at Target; cap \$120.00; B0TEST0001; 2026-11-30; order 2 of 3; Order: 9912345678"
            val so = Report.noOrders(st)
            val stores = listOf("102030000000", "BBY01-806123456789", "2000123-456789", "9912345678").none { so.contains(it) } &&
                so.contains("Target B0TEST0001 \$89.99 order (hidden) verified=true") && so.contains("Best Buy B0TEST0002 \$54.99 order (hidden) verified=true") &&
                so.contains("order - verified=false Unclear - check your GameStop orders") && so.contains("BOUGHT at Target - order (hidden) | Hobbit Box") &&
                so.contains("BOUGHT at Target for \$89.99 - order (hidden).") && so.contains("the next order follows (Buy 2)") && so.contains("order at GameStop unclear - Place order was pressed") &&
                so.contains("reading your orders 12 times; one order per product; ORDER MAY HAVE BEEN PLACED at Target; cap \$120.00; B0TEST0001; 2026-11-30; order 2 of 3; Order: (hidden)")
            if (!stores) println("    187: $so")
            stores && !out.contains("111-1000000-2000001") && !out.contains("113-7654321-1234567") && out.contains("order (hidden) verified=true") && out.contains("order (hidden). Looking") &&
                out.contains("555-1234567") && out.contains("\$99.99") && out.contains("2026-11-20") && Report.noOrders("") == "" &&
                again.settings().reportAsked && !again.settings().autoReport && !fresh.store.settings().reportAsked && fresh.store.settings().autoReport }
        t("184_a_message_of_the_pc_is_one_of_this_devices_kinds") {
            NotifyPrefs.pcKind("purchase bought", "BOUGHT: Hobbit Box") == "bought" && NotifyPrefs.pcKind("purchase oldbought", "x") == "bought" &&
                NotifyPrefs.pcKind("purchase submitted", "Order placed") == "bought" && NotifyPrefs.pcKind("", "Bought: Box at $99") == "bought" &&
                NotifyPrefs.pcKind("purchase failed", "NOT bought: sold out") == "need" && NotifyPrefs.pcKind("purchase cvv", "Card code needed") == "need" &&
                NotifyPrefs.pcKind("purchase approve", "Approve shipping?") == "need" && NotifyPrefs.pcKind("", "Amazon wants you to sign in") == "need" &&
                NotifyPrefs.pcKind("restock", "x") == "restock" && NotifyPrefs.pcKind("push", "TrackaLacker: in stock") == "restock" &&
                NotifyPrefs.pcKind("", "IN STOCK: Box") == "restock" && NotifyPrefs.pcKind("error", "") == "need" }
        t("183_the_live_count_says_stalkers") {
            Crowd.activeWords(3) == "3 stalkers active now" && Crowd.activeWords(1) == "1 stalker active now" && Crowd.activeWords(12) == "12 stalkers active now" &&
                !Crowd.activeWords(2).contains("device") }
        // 1.0.8 (owner: "I also have been unable to clear the 'bought' message on products. When I rearm something, it automatically
        // switches back to just watching")
        t("188_re_arm_clears_bought_and_turns_buy_on_and_it_is_bought_again") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            val bought = w.p("B0TEST0001")
            w.store.update("idB0TEST0001") { it.rearmed() }
            val p = w.p("B0TEST0001")
            val cleared = bought.purchased && !bought.buy && !p.purchased && !p.attempted && p.orderNumber == null && p.buy && p.watch && p.fails == 0
            w.amz.items["B0TEST0001"]!!.stock = false; w.check("B0TEST0001"); w.amz.items["B0TEST0001"]!!.stock = true; w.check("B0TEST0001")
            cleared && w.amz.places == 2 && w.store.purchases().size == 2 }
        t("189_re_arm_without_a_cap_leaves_buy_off_and_buy_switch_on_a_bought_product_re_arms") {
            val nocap = Product("x", "B0TEST0009", cap = 0.0, purchased = true, attempted = true).rearmed()
            val on = Product("y", "B0TEST0009", cap = 99.0, purchased = true, attempted = true, orderNumber = "1").withBuy(true)
            val running = Product("z", "B0TEST0009", cap = 99.0, attempted = true, inProgress = true).withBuy(true)
            val off = Product("v", "B0TEST0009", cap = 99.0, buy = true).withBuy(false)
            !nocap.buy && !nocap.purchased && on.buy && !on.purchased && !on.attempted && on.orderNumber == null &&
                running.attempted && running.inProgress && running.buy && !off.buy && off.watch }
        t("190_a_buy_switched_on_without_re_arm_is_still_never_a_second_order") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.check("B0TEST0001")
            w.store.update("idB0TEST0001") { it.copy(buy = true) }
            w.check("B0TEST0001")
            w.amz.places == 1 }
        // 1.0.9 (owner: "I think the app may be making my phone slower"): "Both buy" while the PC is watching -> this phone's own looks
        // every 10 min (not every 90 s); the PC's in-stock signal still makes it look and buy at once; PC not watching -> 90 s again
        fun nextLookAfter(w: World, asin: String, maxMs: Long): Long? {
            val t0 = w.clock.t; val last = w.p(asin).lastCheck
            while (w.clock.t - t0 < maxMs) { w.engine.step(); if (w.p(asin).lastCheck != last) return w.p(asin).lastCheck - t0 }
            return null
        }
        t("191_both_while_the_pc_watches_this_phone_looks_every_10_min") {
            val w = World(desk = false); w.mode = "both"; w.pcw = true; w.add("B0TEST0951", 120.0, true, stock = false)
            w.store.setSettings { it.copy(ordersReadAt = w.clock.t) }
            w.store.update("idB0TEST0951") { it.copy(lastCheck = w.clock.t) }
            val gap = nextLookAfter(w, "B0TEST0951", 15 * 60_000L)
            gap != null && gap >= 10 * 60_000L && gap < 11 * 60_000L }
        t("192_both_pc_not_watching_or_phone_mode_the_usual_90_s") {
            val w = World(desk = false); w.mode = "both"; w.pcw = false; w.add("B0TEST0952", 120.0, true, stock = false)
            w.store.setSettings { it.copy(ordersReadAt = w.clock.t) }
            w.store.update("idB0TEST0952") { it.copy(lastCheck = w.clock.t) }
            val gap = nextLookAfter(w, "B0TEST0952", 15 * 60_000L)
            val w2 = World(desk = false); w2.mode = "phone"; w2.pcw = true; w2.add("B0TEST0953", 120.0, true, stock = false)
            w2.store.setSettings { it.copy(ordersReadAt = w2.clock.t) }
            w2.store.update("idB0TEST0953") { it.copy(lastCheck = w2.clock.t) }
            val gap2 = nextLookAfter(w2, "B0TEST0953", 15 * 60_000L)
            // and the PC stops being heard while waiting: back to 90 s
            val w3 = World(desk = false); w3.mode = "both"; w3.pcw = true; w3.add("B0TEST0954", 120.0, true, stock = false)
            w3.store.setSettings { it.copy(ordersReadAt = w3.clock.t) }
            w3.store.update("idB0TEST0954") { it.copy(lastCheck = w3.clock.t) }
            val none = nextLookAfter(w3, "B0TEST0954", 3 * 60_000L)
            w3.pcw = false
            val gap3 = nextLookAfter(w3, "B0TEST0954", 2 * 60_000L)
            gap != null && gap in 90_000L..120_000L && gap2 != null && gap2 in 90_000L..120_000L && none == null && gap3 != null && gap3 < 60_000L }
        t("193_both_while_the_pc_watches_its_signal_still_looks_and_buys_at_once") {
            val w = World(desk = true); w.mode = "both"; w.pcw = true; w.add("B0TEST0955", 120.0, true)
            w.store.update("idB0TEST0955") { it.copy(lastCheck = w.clock.t) }
            val t0 = w.clock.t
            w.engine.send(Engine.Cmd.Go("B0TEST0955")); w.engine.step()
            w.amz.places == 1 && w.p("B0TEST0955").purchased && w.clock.t - t0 < 60_000L }
        // 1.1.0 (owner, 2026-11-22: "throttle the system based on battery life. Use 50% and 25% battery life as the steps to reduce battery
        // usage, even when the PC is not running. This should be a default setting but allowed to be changed by the user manually")
        fun gapAt(level: Int?, charging: Boolean, save: Boolean = true, mode: String = "phone", pcw: Boolean = false): Long? {
            val w = World(desk = false); w.mode = mode; w.pcw = pcw; w.batt = level to charging; w.add("B0TEST0961", 120.0, true, stock = false)
            w.store.setSettings { it.copy(ordersReadAt = w.clock.t, batterySave = save) }
            w.store.update("idB0TEST0961") { it.copy(lastCheck = w.clock.t) }
            return nextLookAfter(w, "B0TEST0961", 20 * 60_000L)
        }
        t("194_battery_steps_50_and_25_percent") {
            BatteryPace.minMs(100, false, true) == 0L && BatteryPace.minMs(51, false, true) == 0L && BatteryPace.minMs(50, false, true) == 5 * 60_000L &&
                BatteryPace.minMs(26, false, true) == 5 * 60_000L && BatteryPace.minMs(25, false, true) == 15 * 60_000L && BatteryPace.minMs(1, false, true) == 15 * 60_000L &&
                BatteryPace.minMs(10, true, true) == 0L && BatteryPace.minMs(10, false, false) == 0L && BatteryPace.minMs(null, false, true) == 0L &&
                BatteryPace.words(80, false, true) == null && BatteryPace.words(40, false, true)!!.contains("every 5 min") && BatteryPace.words(20, false, true)!!.contains("every 15 min") }
        t("195_low_battery_slows_this_phones_own_looks_even_without_the_pc") {
            val full = gapAt(80, false); val half = gapAt(50, false); val quarter = gapAt(25, false)
            full != null && full in 90_000L..120_000L && half != null && half in 300_000L..330_000L && quarter != null && quarter in 900_000L..930_000L }
        t("196_charging_or_switched_off_or_unknown_full_pace") {
            listOf(gapAt(20, true), gapAt(20, false, save = false), gapAt(null, false)).all { it != null && it in 90_000L..120_000L } }
        t("197_with_the_pc_watching_the_slower_of_the_two") {
            val a = gapAt(40, false, mode = "both", pcw = true); val b = gapAt(20, false, mode = "both", pcw = true)
            a != null && a in 600_000L..630_000L && b != null && b in 900_000L..930_000L }
        t("198_low_battery_a_restock_signal_still_looks_and_buys_at_once") {
            val w = World(desk = false); w.mode = "phone"; w.batt = 10 to false; w.add("B0TEST0962", 120.0, true)
            w.store.update("idB0TEST0962") { it.copy(lastCheck = w.clock.t) }
            val t0 = w.clock.t
            w.engine.send(Engine.Cmd.Go("B0TEST0962")); w.engine.step()
            val w2 = World(desk = false); w2.mode = "phone"; w2.batt = 10 to false; w2.add("B0TEST0963", 120.0, false)
            w2.store.update("idB0TEST0963") { it.copy(lastCheck = w2.clock.t) }
            val last = w2.p("B0TEST0963").lastCheck
            w2.engine.send(Engine.Cmd.Crowd("B0TEST0963")); w2.engine.step()
            w.amz.places == 1 && w.p("B0TEST0962").purchased && w.clock.t - t0 < 60_000L && w2.p("B0TEST0963").lastCheck != last }
        t("199_save_battery_on_by_default_kept_and_switchable") {
            val dflt = Settings().batterySave; val old = Settings.fromMap(mapOf("watching" to true)).batterySave
            val off = Settings.fromMap(Settings(batterySave = false).toMap()).batterySave
            val on = Settings.fromMap(Settings(batterySave = true).toMap()).batterySave
            dflt && old && !off && on }
        t("200_self_check_allows_for_the_slower_pace") {
            val st = Settings(watching = true, intervalSec = 90)
            val p = Product("a", "B0TEST0964", cap = 99.0, watch = true, lastCheck = 1_000_000L)
            val now = 1_000_000L + 20 * 60_000L
            val slow = Health.check(HealthIn(now = now, paceMs = 15 * 60_000L, products = listOf(p), purchases = emptyList(), settings = st, serviceRunning = true, serviceSince = 1L, net = "wifi"))
            val fast = Health.check(HealthIn(now = now, paceMs = 90_000L, products = listOf(p), purchases = emptyList(), settings = st, serviceRunning = true, serviceSince = 1L, net = "wifi"))
            slow.none { it.first == "stalled" } && fast.any { it.first == "stalled" } }
        // 1.1.1 (owner: "i want to be able to save and reload all my data when i download the new app from the play store")
        t("201_saved_data_comes_back_whole_on_the_same_device") {
            val a = World(); val s = a.store
            s.add(Product(id = "p1", asin = "B0TEST0970", name = "Hobbit Box", cap = 460.0, buy = true, watch = true, purchased = true, year = "2026"))
            s.add(Product(id = "p2", asin = "B0TEST0971", name = "Bundle", cap = 55.0, watch = false))
            s.setSettings { it.copy(watching = true, intervalSec = 120, masterCode = "M-1", deviceName = "My phone", nDrop = true, hoursOn = true, reportAsked = true, batterySave = false) }
            s.addPurchase(Purchase(5_000L, "B0TEST0970", "Hobbit Box", 455.88, "111-1234567-1234567", true))
            s.log("In stock: Hobbit Box"); s.writeFile("folded.json", "[\"2026\"]"); s.writeFile("link.json", "{\"code\":\"RK1.abc.def\",\"dev\":\"d1\"}")
            s.writeFile("crowd.json", "{\"id\":\"c-77\"}"); s.writeFile("tcg_history.json", "{}")
            val text = Backup.make(s, "1.1.1", "Google Pixel 7", 9_000_000L)
            val b = World(); val t2 = b.store
            t2.add(Product(id = "old", asin = "B0TEST0979", name = "Old one")); t2.writeFile("suggested.txt", "x")
            val info = Backup.read(text, "google pixel 7")
            val line = Backup.apply(t2, info, 9_100_000L)
            val re = Store(b.dir)                                    // what a restart reads
            val p1 = re.product("p1"); val st = re.settings()
            info.ok && info.sameDevice && info.linked && info.products == 2 && info.purchases == 1 && !text.contains("tcg_history") &&
                re.products().map { it.id } == listOf("p1", "p2") && p1?.cap == 460.0 && p1.buy && p1.purchased && p1.year == "2026" &&
                !st.watching && st.intervalSec == 120 && st.masterCode == "M-1" && st.deviceName == "My phone" && st.nDrop && st.hoursOn && st.reportAsked && !st.batterySave &&
                re.purchases().single().order == "111-1234567-1234567" && re.log().any { it.contains("In stock: Hobbit Box") } &&
                re.log().last().contains("Saved data loaded (2 products, 1 purchase") && line.startsWith("Saved data loaded") &&
                re.readFile("folded.json") == "[\"2026\"]" && re.readFile("link.json")!!.contains("RK1.abc.def") && re.readFile("crowd.json")!!.contains("c-77") &&
                re.readFile("suggested.txt") == null && t2.products().size == 2 && !t2.settings().watching }
        t("202_saved_data_on_another_device_leaves_the_link_and_the_codes_alone") {
            val a = World(); val s = a.store
            s.add(Product(id = "p1", asin = "B0TEST0972", name = "Box", cap = 99.0))
            s.setSettings { it.copy(masterCode = "M-1", deviceName = "Old phone", alertTopic = "rk-old", alertsOn = true, reportTopic = "rep-old", intervalSec = 150) }
            s.writeFile("link.json", "{\"code\":\"RK1.old.old\",\"dev\":\"d1\"}"); s.writeFile("crowd.json", "{\"id\":\"c-old\"}")
            val text = Backup.make(s, "1.1.1", "Google Pixel 7", 1L)
            val b = World(); val t2 = b.store
            t2.setSettings { it.copy(deviceName = "New phone", reportTopic = "rep-new") }
            t2.writeFile("link.json", "{\"code\":\"RK1.new.new\",\"dev\":\"d9\"}"); t2.writeFile("crowd.json", "{\"id\":\"c-new\"}")
            val info = Backup.read(text, "samsung SM-S918U")
            Backup.apply(t2, info, 2L)
            val re = Store(b.dir); val st = re.settings()
            info.ok && !info.sameDevice && !info.linked && Backup.summary(info).contains("link this device again") &&
                re.products().single().asin == "B0TEST0972" && st.intervalSec == 150 &&
                st.masterCode == "" && st.deviceName == "New phone" && st.alertTopic == "" && !st.alertsOn && st.reportTopic == "rep-new" &&
                re.readFile("link.json")!!.contains("RK1.new.new") && re.readFile("crowd.json")!!.contains("c-new") &&
                re.log().last().contains("the device link was not loaded") }
        t("203_a_wrong_or_damaged_file_is_refused_and_nothing_changes") {
            val a = World(); val s = a.store
            s.add(Product(id = "keep", asin = "B0TEST0973", name = "Keep me", cap = 10.0))
            val good = Backup.make(s, "1.1.1", "D", 1L)
            val newer = good.replace("\"${Backup.MARK}\":1", "\"${Backup.MARK}\":2")
            val noList = MiniJson.write(mapOf(Backup.MARK to 1, "files" to mapOf("settings.json" to "{}")))
            val badList = MiniJson.write(mapOf(Backup.MARK to 1, "files" to mapOf("products.json" to "{not json")))
            val badSet = MiniJson.write(mapOf(Backup.MARK to 1, "files" to mapOf("products.json" to "[]", "settings.json" to "oops")))
            val sneaky = MiniJson.write(mapOf(Backup.MARK to 1, "files" to mapOf("products.json" to "[]", "../evil.txt" to "x", "crash.txt" to "x", "link.json" to 5)))
            val bad = listOf(null, "", "hello", "[1,2]", "{\"a\":1}", good.dropLast(20), newer, noList, badList, badSet, "x".repeat(Backup.MAX_CHARS + 1))
            val refused = bad.all { t -> val i = Backup.read(t, "D"); !i.ok && i.why.isNotBlank() && try { Backup.apply(s, i, 2L); false } catch (e: IllegalArgumentException) { true } }
            val sn = Backup.read(sneaky, "D")
            refused && Backup.read(newer, "D").why.contains("newer Restalker") && sn.ok && sn.files.keys == setOf("products.json") &&
                Store(a.dir).products().single().id == "keep" && Backup.read(good, "D").ok }
        t("204_after_a_load_nothing_writes_over_it_until_the_restart") {
            val a = World(); val s = a.store
            s.add(Product(id = "p1", asin = "B0TEST0974", name = "One", cap = 10.0))
            val text = Backup.make(s, "1.1.1", "D", 1L)
            val b = World(); val t2 = b.store
            Backup.apply(t2, Backup.read(text, "D"), 2L); t2.freeze()
            t2.add(Product(id = "late", asin = "B0TEST0975", name = "Late")); t2.setSettings { it.copy(intervalSec = 999) }; t2.writeFile("link.json", "{\"code\":\"late\"}")
            val re = Store(b.dir)
            re.products().map { it.id } == listOf("p1") && re.settings().intervalSec != 999 && re.readFile("link.json") == null &&
                Backup.fileName(1_795_000_000_000L).matches(Regex("restalker-data-\\d{4}-\\d{2}-\\d{2}\\.json")) }
        t("205_loading_an_older_file_never_forgets_a_purchase_made_since") {
            val a = World(); val s = a.store
            s.add(Product(id = "p1", asin = "B0TEST0976", name = "Box", cap = 99.0, buy = true))
            s.addPurchase(Purchase(1_000L, "B0TEST0976", "Box", 90.0, "111-0000001-0000001", true))
            val text = Backup.make(s, "1.1.1", "D", 2_000L)
            s.addPurchase(Purchase(3_000L, "B0TEST0976", "Box", 91.0, "111-0000002-0000002", true))      // bought after the file was saved
            s.addPurchase(Purchase(4_000L, "B0TEST0976", "Box", 92.0, "111-0000003-0000003", true))
            Backup.apply(s, Backup.read(text, "D"), 5_000L)
            val re = Store(a.dir).purchases()
            re.size == 3 && re.map { it.at } == listOf(4_000L, 3_000L, 1_000L) && !Limit.mayBuy(re.count { it.asin == "B0TEST0976" }, false) }
        t("206_activity_reads_the_same_after_a_load_and_a_restart") {
            val a = World(); val s = a.store
            fun ev(st: Store) = ActivityLog.events(st.log().filter { ActivityLog.important(it) }).map { it.text }
            s.log("The Hobbit Collector Booster Box: in stock at \$455.88."); a.clock.t += 60_000
            s.log("The Hobbit Collector Booster Box: in stock at \$350.00 - buying it now."); s.log("The Hobbit Collector Booster Box: CHECKOUT started (\$350.00, cap \$400.00)")
            val before = ev(s)
            Backup.apply(s, Backup.read(Backup.make(s, "1.1.1", "D", a.clock.t), "D"), a.clock.t)
            val after = ev(s)
            val re = Store(a.dir) { a.clock.t + 120_000 }
            re.log("The Hobbit Collector Booster Box: in stock at \$350.00 - buying it now."); re.log("The Hobbit Collector Booster Box: CHECKOUT started (\$350.00, cap \$400.00)")
            val again = ev(re)
            println("    206: $before | $after | $again")
            before == listOf("In stock \$455.88 → checkout") && after == before && again == listOf("In stock \$350.00 → checkout", "In stock \$455.88 → checkout") }
        // ---- 1.1.2: the held-open connection's client (Ws.kt) against a stand-in server on this machine
        t("207_ws_connects_reads_pushed_lines_and_sends") {
            val srv = WsStandIn(); srv.start()
            val w = Ws("ws://127.0.0.1:${srv.port}/v1/ws?c=0123456789ab", 5_000)
            val hello = w.recv(3_000)
            val big = "x".repeat(70_000)
            srv.push("{\"t\":\"m\",\"ch\":\"crowd\",\"id\":\"7\"}"); srv.push(big); srv.pushSplit("über ", "zwei Teile")
            val a = w.recv(3_000); val b = w.recv(3_000); val c = w.recv(3_000)
            w.send("hello relay ✓"); w.send("y".repeat(300)); w.send("z".repeat(70_000))
            val got = (1..3).map { srv.taken.poll(3, java.util.concurrent.TimeUnit.SECONDS) }
            val quiet = w.recv(300)
            val t0 = System.currentTimeMillis(); w.ping(); w.recv(400); val ponged = w.lastRx >= t0
            srv.pingClient(); w.recv(400); val answered = srv.pongs.poll(2, java.util.concurrent.TimeUnit.SECONDS) != null
            w.close(); srv.stop()
            println("    207: hello=$hello a=$a b=${b?.length} c=$c sent=${got.map { it?.length }} quiet=$quiet ponged=$ponged answered=$answered path=${srv.path}")
            hello == "{\"t\":\"hello\"}" && a == "{\"t\":\"m\",\"ch\":\"crowd\",\"id\":\"7\"}" && b == big && c == "über zwei Teile" &&
                got[0] == "hello relay ✓" && got[1]?.length == 300 && got[2]?.length == 70_000 && quiet == null && ponged && answered && srv.path == "/v1/ws?c=0123456789ab" }
        t("208_ws_a_refused_or_ended_connection_is_said_plainly") {
            val srv = WsStandIn(refuse = true); srv.start()
            val refused = try { Ws("ws://127.0.0.1:${srv.port}/v1/ws?c=bad", 3_000); "opened" } catch (e: Ws.Closed) { e.message ?: "" }
            srv.stop()
            val srv2 = WsStandIn(); srv2.start()
            val w = Ws("ws://127.0.0.1:${srv2.port}/x", 3_000); w.recv(2_000)
            srv2.closeClient(4000, "a newer connection of this device")
            val closed = try { w.recv(2_000); "still open" } catch (e: Ws.Closed) { e.message ?: "" }
            val after = try { w.send("x"); "sent" } catch (e: Exception) { "refused" }
            srv2.stop()
            val nobody = try { Ws("ws://127.0.0.1:1/x", 1_500); "opened" } catch (e: Ws.Closed) { "closed" }
            val wrongKey = WsStandIn(badAccept = true).let { s3 -> s3.start(); val r = try { Ws("ws://127.0.0.1:${s3.port}/x", 3_000); "opened" } catch (e: Ws.Closed) { e.message ?: "" }; s3.stop(); r }
            println("    208: refused=$refused | closed=$closed | after=$after | nobody=$nobody | wrongKey=$wrongKey")
            refused.startsWith("refused: HTTP/1.1 400") && closed.contains("4000") && closed.contains("a newer connection") && after == "refused" && nobody == "closed" && wrongKey.contains("wrong accept key") }
        // ---- 1.1.3
        t("210_a_restock_line_says_whether_a_message_could_really_be_shown") {
            val w = World(buying = false); w.add("B0TEST0001", 120.0, false); w.check("B0TEST0001")
            val shown = w.store.log().any { it.contains("in stock") && it.endsWith("you were sent a message.") }
            val w2 = World(buying = false); w2.said.noShow = "notifications are switched off for Restalker in this device's settings."
            w2.add("B0TEST0001", 120.0, false); w2.check("B0TEST0001")
            val honest = w2.store.log().any { it.contains("in stock") && it.contains("NO message could be shown: notifications are switched off") }
            val never = w2.store.log().none { it.contains("you were sent a message") }
            shown && honest && never && w2.said.restocks.size == 1 }
        t("211_a_page_that_fails_once_is_not_needs_you_three_in_a_row_is") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.silent = true
            w.check("B0TEST0001"); val one = w.engine.failedInARow("idB0TEST0001")
            w.check("B0TEST0001"); w.check("B0TEST0001"); val three = w.engine.failedInARow("idB0TEST0001")
            w.amz.silent = false; w.check("B0TEST0001"); val after = w.engine.failedInARow("idB0TEST0001")
            println("    211: $one $three $after status=${w.p("B0TEST0001").status}")
            one == 1 && three == 3 && after == 0 }
        t("212_settings_1_1_3_keep_their_values_and_old_files_get_the_defaults") {
            val d = Settings()
            val back = Settings.fromMap(MiniJson.obj(MiniJson.write(d.copy(setupFolded = true, reopenAfterUpdate = false).toMap()))!!)
            val old = Settings.fromMap(MiniJson.obj(MiniJson.write(d.toMap().filterKeys { it != "setupFolded" && it != "reopenAfterUpdate" }))!!)
            !d.setupFolded && d.reopenAfterUpdate && back.setupFolded && !back.reopenAfterUpdate && !old.setupFolded && old.reopenAfterUpdate }
        t("213_after_an_update_open_notify_or_nothing") {
            val now = 1_800_000_000_000L; val p = UpdatePlan::afterUpdate
            p(now - 30_000, now, true, 28, false) == "open" &&            // Android 9: the screen may be opened
                p(now - 30_000, now, true, 34, false) == "notify" &&      // Android 14 without the permission: a notification to tap
                p(now - 30_000, now, true, 34, true) == "open" &&         // ... with "Display over other apps": opened
                p(now - 30_000, now, false, 28, true) == "nothing" &&     // the setting is off
                p(0, now, true, 28, true) == "nothing" &&                 // the screen was not open when the update started
                p(now - 16 * 60_000, now, true, 28, true) == "nothing" && // long ago (not this update)
                p(now + 5_000, now, true, 28, true) == "nothing" }
        t("214_amazons_purchase_limit_is_kept_for_that_seller_only") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.refused.add("ATVPDKIKX0DER")
            w.check("B0TEST0001")
            val p1 = w.p("B0TEST0001"); val lim = p1.limitsAt(w.clock.t)
            val kept = lim.keys == setOf("ATVPDKIKX0DER") && lim["ATVPDKIKX0DER"]!!["name"] == "Amazon.com" &&
                kotlin.math.abs((lim["ATVPDKIKX0DER"]!!["until"].asLong() ?: 0) - w.clock.t - Engine.LIMIT_MS) < 60_000
            val calm = p1.buy && p1.fails == 0 && p1.lockedUntil == 0L && !p1.attempted && !p1.purchased && !p1.inProgress &&
                w.said.needYou.count { it.startsWith("Amazon's purchase limit reached") } == 1 && w.said.needYou.last().contains("another seller") && w.said.problems.isEmpty()
            // the same seller again and again: looked at, never a second checkout, never a second message
            val b0 = w.amz.begins
            repeat(4) { w.clock.t += 30_000; w.check("B0TEST0001") }
            val alone = w.amz.begins == b0 && w.p("B0TEST0001").status.startsWith("seller limit") && !w.p("B0TEST0001").buyable &&
                w.said.needYou.count { it.startsWith("Amazon's purchase limit reached") } == 1 && w.p("B0TEST0001").fails == 0
            // another seller takes the buy box: bought
            w.amz.seller = "A2OTHERSELLER1" to "Other Shop"; w.clock.t += 30_000; w.check("B0TEST0001")
            kept && calm && alone && w.amz.places == 1 && w.said.bought.size == 1
        }
        t("215_the_seller_limit_ends_after_6_hours_and_when_you_choose_buy_again") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.refused.add("ATVPDKIKX0DER"); w.check("B0TEST0001")
            val b0 = w.amz.begins
            w.amz.refused.clear(); w.clock.t += 60_000; w.check("B0TEST0001")
            val still = w.amz.begins == b0                                           // (Amazon would sell now, but the 6 hours are not over)
            w.store.update("idB0TEST0001") { it.withBuy(false) }; w.store.update("idB0TEST0001") { it.withBuy(true) }     // Buy off and on = try sooner
            val cleared = w.p("B0TEST0001").limits.isEmpty()
            w.clock.t += 60_000; w.check("B0TEST0001")
            val bought = w.amz.places == 1
            val w2 = World(); w2.add("B0TEST0002", 120.0, true); w2.amz.refused.add("ATVPDKIKX0DER"); w2.check("B0TEST0002"); w2.amz.refused.clear()
            w2.clock.t += Engine.LIMIT_MS + 60_000; w2.check("B0TEST0002")
            still && cleared && bought && w2.amz.places == 1
        }
        t("216_a_limit_without_a_known_seller_rests_the_whole_listing_and_is_saved") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.refused.add("*"); w.check("B0TEST0001")
            val p1 = w.p("B0TEST0001"); val b0 = w.amz.begins
            w.amz.refused.clear(); w.amz.seller = "A2OTHERSELLER1" to "Other Shop"; w.clock.t += 60_000; w.check("B0TEST0001")
            val rests = p1.limitsAt(w.clock.t).keys == setOf("*") && w.amz.begins == b0 && w.said.needYou.any { it.contains("does not try this listing for 6 hours") }
            // saved and read back; what the page part is handed
            val back = Product.fromMap(MiniJson.obj(MiniJson.write(p1.toMap()))!!)!!
            val page = back.forPage()["limitSellers"].asMap()
            val none = Product(id = "x", asin = "B0TEST0009").forPage().containsKey("limitSellers")
            rests && back.limits == p1.limits && page != null && page.containsKey("*") && !none && Product.fromMap(mapOf("id" to "o", "asin" to "B0TEST0003"))!!.limits.isEmpty()
        }
        t("217_a_page_that_is_still_arriving_is_asked_again_until_its_buy_box_is_complete") {
            val w = World(); w.add("B0TEST0001", 120.0, true)
            repeat(5) { w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "box" to false, "reason" to "the page is still arriving")) }
            // (1.1.7: "buyable" while the page is still arriving IS taken - the fastest way is the default again; see PressLadder)
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to true, "ready" to "loading", "box" to true, "early" to true, "price" to 99.99, "kind" to "buy_now", "title" to "Magic: The Gathering Test Product B0TEST0001 Collector Booster Box"))
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to true, "ready" to "interactive", "box" to true, "price" to 99.99, "kind" to "buy_now", "title" to "Magic: The Gathering Test Product B0TEST0001 Collector Booster Box"))
            val t0 = w.clock.t; w.check("B0TEST0001")
            // six looks: the sixth said buyable while the page was still arriving -> bought at once; nothing waited for after that
            w.amz.eligibleAsks == 6 && w.amz.places == 1 && w.amz.gotoCount >= 1 && w.clock.t - t0 < 60_000 && w.engine.pressLadderText().contains("Early presses 1,")
        }
        t("218_not_buyable_counts_only_when_the_page_has_been_read") {
            val w = World(); w.add("B0TEST0001", 120.0, true, stock = false)
            repeat(3) { w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "reason" to "purchase control no longer available")) }
            repeat(3) { w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "complete", "reason" to "purchase control no longer available", "title" to "Magic: The Gathering Test Product B0TEST0001 Collector Booster Box")) }
            w.check("B0TEST0001")
            val sold = w.amz.eligibleAsks == 6 && w.amz.begins == 0 && w.p("B0TEST0001").status.startsWith("out of stock")
            // over the cap while still arriving is not believed; when the page has been read it is, at once
            val w2 = World(); w2.add("B0TEST0002", 50.0, true, price = 99.99)
            w2.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "price" to 99.99, "reason" to "price above cap"))
            w2.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "interactive", "price" to 99.99, "reason" to "price above cap", "title" to "Magic: The Gathering Test Product B0TEST0002 Collector Booster Box"))
            w2.check("B0TEST0002")
            // a page part that does not say how far the page is (before 1.1.5): one look, as always
            val w3 = World(); w3.add("B0TEST0003", 120.0, true, stock = false); w3.check("B0TEST0003")
            // a page that never finishes arriving: the look ends by itself
            val w4 = World(); w4.add("B0TEST0004", 120.0, true)
            repeat(400) { w4.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "reason" to "the page is still arriving")) }
            val t4 = w4.clock.t; w4.check("B0TEST0004")
            sold && w2.amz.eligibleAsks == 2 && w2.amz.begins == 0 && w2.p("B0TEST0002").overCap && w3.amz.eligibleAsks == 1 &&
                w4.amz.begins == 0 && w4.clock.t - t4 < Engine.LOOK_MS + 20_000 && w4.amz.eligibleAsks < 400
        }
        t("219_a_page_that_is_not_the_product_page_is_said_so_and_nothing_is_bought") {
            val w = World(); w.add("B0TEST0001", 120.0, true)
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "complete", "reason" to "Amazon sent a page without the product (\"Amazon.com\")", "title" to "Amazon.com"))
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "complete", "reason" to "Amazon sent a page without the product (\"Amazon.com\")", "title" to "Amazon.com"))
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "complete", "reason" to "Amazon sent a page without the product (\"Amazon.com\")", "title" to "Amazon.com"))
            w.check("B0TEST0001")
            val p1 = w.p("B0TEST0001")
            val said = p1.status.contains("page without the product") && !p1.buyable && w.amz.begins == 0 && !p1.status.startsWith("out of stock") && !p1.status.startsWith("NOT THIS PRODUCT")
            w.clock.t += 60_000; w.check("B0TEST0001")            // the next look gets the real page: bought
            said && w.amz.places == 1
        }
        t("220_the_ladder_starts_with_the_fastest_way_and_tries_the_slower_one_only_on_evidence") {
            var now = 1_000_000L; val l = PressLadder({ now })
            val a = l.early() && l.stage == "default"
            repeat(30) { l.press(true) }; repeat(2) { l.press(true); l.junk() }
            val b = l.early() && l.trials == 0                       // 2 of 32: nothing changes
            repeat(8) { l.press(true); l.junk() }
            val c = !l.early() && l.stage == "trial" && l.trials == 1 && l.until - now == PressLadder.TRIAL_MS
            a && b && c
        }
        t("221_the_slower_way_is_kept_only_when_proven_and_ends_by_itself") {
            var now = 1_000_000L; val l = PressLadder({ now })
            repeat(4) { l.press(true); l.junk() }
            repeat(10) { l.press(false) }                            // the trial: ten presses, no such page
            val proven = l.stage == "hold" && !l.early() && l.proven == 1 && l.hold == PressLadder.HOLD
            now += PressLadder.HOLD + 1
            val back = l.early() && l.stage == "retry"               // 30 minutes later: the fastest way again, by itself
            repeat(3) { l.press(true); l.junk() }; repeat(10) { l.press(false) }
            val twice = l.stage == "hold" && l.hold == 2 * PressLadder.HOLD          // proven again: twice as long, not for ever
            now += 2 * PressLadder.HOLD + 1
            proven && back && twice && l.early()
        }
        t("222_a_slower_way_that_is_not_proven_better_is_dropped_at_once_and_not_tried_again_for_2_hours") {
            var now = 1_000_000L; val l = PressLadder({ now })
            repeat(3) { l.press(true); l.junk() }
            repeat(10) { l.press(false); l.junk() }                  // the trial: such pages follow the slower presses too
            val cleared = l.early() && l.stage == "cleared" && l.proven == 0 && l.quietUntil - now == PressLadder.QUIET
            repeat(6) { l.press(true); l.junk() }
            val quiet = l.early() && l.trials == 1                   // no flip-flopping inside the 2 hours
            val l2 = PressLadder({ now }); repeat(3) { l2.press(true); l2.junk() }; now += PressLadder.TRIAL_MS + 1; l2.press(false)
            val few = l2.early() && l2.stage == "cleared"            // a trial with too few presses to tell: not proven
            repeat(20) { l2.press(true) }
            cleared && quiet && few && l2.stage == "default" && l2.quiet == 0L
        }
        t("223_the_ladder_is_kept_across_a_restart_and_a_page_without_the_product_is_counted_once") {
            var now = 1_000_000L; val l = PressLadder({ now })
            repeat(4) { l.press(true); l.junk(); l.junk() }          // (the second word about the same page is not a second page)
            val l2 = PressLadder({ now }, l.save())
            val l3 = PressLadder({ now }, "not json")
            now += 121_000; l2.junk()                                // (a page long after the press is not the press's doing)
            l.earlyJunk == 4 && l2.stage == "trial" && !l2.early() && l2.earlyJunk == 4 && l2.until == l.until && l3.early() && l3.stage == "default"
        }
        t("224_the_wait_after_failed_checkouts_grows_30s_1_2_5_min_and_no_longer") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.placeFail = 99
            val waits = ArrayList<Long>()
            repeat(3) { w.check("B0TEST0001") }; waits += w.p("B0TEST0001").lockedUntil - w.clock.t
            repeat(4) { w.clock.t = w.p("B0TEST0001").lockedUntil + 1; w.check("B0TEST0001"); waits += w.p("B0TEST0001").lockedUntil - w.clock.t }
            val told = w.said.needYou.count { it.startsWith("Checkout is not finishing") }
            fun near(a: Long, b: Long) = a in (b - 5_000)..b
            near(waits[0], 30_000) && near(waits[1], 60_000) && near(waits[2], 120_000) && near(waits[3], 300_000) && near(waits[4], 300_000) && told == 1
        }
        t("225_a_new_restock_or_another_price_ends_that_wait_at_once") {
            val w = World(); w.add("B0TEST0001", 120.0, true); w.amz.placeFail = 3
            repeat(3) { w.check("B0TEST0001") }
            val waiting = w.p("B0TEST0001").lockedUntil > w.clock.t
            val b0 = w.amz.begins; w.clock.t += 2_000; w.check("B0TEST0001")
            val same = w.amz.begins == b0                                               // the same standing offer: it waits
            w.amz.items["B0TEST0001"]!!.price = 94.99; w.clock.t += 2_000; w.check("B0TEST0001")
            val price = w.amz.begins == b0 + 1 && w.p("B0TEST0001").purchased          // another price: tried at once (and bought)
            val w2 = World(); w2.add("B0TEST0001", 120.0, true); w2.amz.placeFail = 3
            repeat(3) { w2.check("B0TEST0001") }
            w2.amz.items["B0TEST0001"]!!.stock = false; w2.clock.t += 2_000; w2.check("B0TEST0001")
            val still = w2.p("B0TEST0001").lockedUntil > w2.clock.t                     // sold out: nothing new yet
            w2.amz.items["B0TEST0001"]!!.stock = true; w2.clock.t += 2_000; val b2 = w2.amz.begins; w2.check("B0TEST0001")
            waiting && same && price && still && w2.amz.begins == b2 + 1 && w2.p("B0TEST0001").purchased
        }
        t("226_linked_devices_buy_together_by_default_and_a_chosen_who_buys_is_kept") {
            val fresh = Settings().buyMode == "both" && Settings.fromMap(emptyMap()).buyMode == "both"
            val oldDefault = Settings.fromMap(mapOf("buyMode" to "pc")).buyMode == "both"                   // "pc" never chosen: it was only the old default
            val chosenPc = Settings.fromMap(mapOf("buyMode" to "pc", "buyModeAt" to 1_700_000_000_000L)).buyMode == "pc"
            val chosenPhone = Settings.fromMap(mapOf("buyMode" to "phone")).buyMode == "phone"
            fresh && oldDefault && chosenPc && chosenPhone && Settings.fromMap(mapOf("buyMode" to "everyone")).buyMode == "both"
        }
        t("227_a_tracker_alert_is_matched_to_a_watched_product_by_its_address_or_number") {
            val ps = listOf(Product(id = "a", asin = "B0TEST0001", name = "Magic: The Gathering Final Fantasy Collector Booster Box", tokens = Tokens.fromTitle("Final Fantasy Collector Booster Box"), watch = true),
                Product(id = "b", asin = "B0TEST0002", name = "Magic: The Gathering Edge of Eternities Bundle", tokens = Tokens.fromTitle("Edge of Eternities Bundle"), watch = true))
            val link = TrackerMatch.match("RESTOCK! https://www.amazon.com/Magic-Gathering-Final/dp/B0TEST0001?tag=x in stock $119", ps)
            val bare = TrackerMatch.match("In stock now: B0TEST0002 (MSRP)", ps)
            val gp = TrackerMatch.match("amazon.com/gp/product/b0test0001 back", ps)
            val other = TrackerMatch.match("Restock https://www.amazon.com/dp/B0OTHER999 Final Fantasy Collector Booster Box", ps)       // another Amazon product: not guessed at by name
            val inWord = TrackerMatch.match("code XB0TEST0001Z", ps)
            link.single().product.id == "a" && link.single().amazon && bare.single().product.id == "b" && gp.single().product.id == "a" && other.isEmpty() && inWord.isEmpty()
        }
        t("228_a_tracker_alert_is_matched_by_the_product_name_and_another_store_is_not_amazon") {
            val ps = listOf(Product(id = "a", asin = "B0TEST0001", name = "Final Fantasy Collector Booster Box", tokens = Tokens.fromTitle("Final Fantasy Collector Booster Box"), watch = true),
                Product(id = "c", asin = "B0TEST0003", name = "Final Fantasy Collector Booster", tokens = Tokens.fromTitle("Final Fantasy Collector Booster"), watch = true),
                Product(id = "b", asin = "B0TEST0002", name = "Edge of Eternities Bundle", tokens = Tokens.fromTitle("Edge of Eternities Bundle"), watch = true),
                Product(id = "d", asin = "B0TEST0004", name = "Collector Booster", tokens = listOf("collector", "booster"), watch = true))
            val box = TrackerMatch.match("Amazon restock: MTG FINAL FANTASY Collector Booster Box - $479.99", ps)
            val nostore = TrackerMatch.match("Edge of Eternities Bundle is back in stock!", ps)
            val walmart = TrackerMatch.match("Walmart restock: Final Fantasy Collector Booster Box", ps)
            val both = TrackerMatch.match("Target and Amazon: Edge of Eternities Bundle", ps)
            val partial = TrackerMatch.match("Amazon: Final Fantasy Commander Deck", ps)
            // the box, not also the single booster (the longer name wins); the product named only by common words is never matched by name
            box.map { it.product.id } == listOf("a") && box[0].amazon && nostore.single().product.id == "b" && !nostore[0].amazon && walmart.isEmpty() &&
                both.single().product.id == "b" && both[0].amazon && partial.isEmpty() && TrackerMatch.match("", ps).isEmpty() &&
                TrackerMatch.cleanName("TYPA <Restocks>! \u2728") == "TYPA Restocks" && TrackerMatch.cleanName("x".repeat(90)).length == 40
        }
        t("229_the_pcs_buttons_are_taken_only_as_a_ticket_or_an_https_address_at_most_three") {
            val l = PcButtons.take(listOf(mapOf("l" to "Approve $6.99 shipping", "b" to "rk1 AbCdEfGhIjKlMnOpQrStUv"), mapOf("l" to "Do not buy", "b" to "rk1 ZZZZZZZZZZZZZZZZZZZZZZZZ"),
                mapOf("l" to "Bad", "b" to "rm -rf"), mapOf("l" to "Js", "u" to "javascript:alert(1)"), mapOf("l" to "", "b" to "rk1 AbCdEfGhIjKlMnOpQrStUv"),
                mapOf("l" to "Your orders", "u" to "https://www.amazon.com/gp/css/order-history"), mapOf("l" to "Fourth", "u" to "https://example.com/")))
            l.size == 3 && l[0].ticket == "rk1 AbCdEfGhIjKlMnOpQrStUv" && l[0].label.startsWith("Approve") && l[1].ticket != null && l[2].url == "https://www.amazon.com/gp/css/order-history" &&
                PcButtons.take(null).isEmpty()
        }
        t("230_a_notice_is_shown_once_and_never_an_older_one_again") {
            Notices.isNew(5, 4, "Update") && !Notices.isNew(5, 5, "Update") && !Notices.isNew(4, 5, "Update") && !Notices.isNew(0, 0, "Update") && !Notices.isNew(6, 5, "  ")
        }
        t("231_a_look_stops_the_page_when_it_has_its_answer_unless_the_product_is_about_to_be_bought") {
            val w = World(); w.add("B0TEST0001", 120.0, false)                       // watched only, in stock: answered -> stopped
            w.check("B0TEST0001"); val watchOnly = w.amz.stops == 1 && w.amz.places == 0
            val w2 = World(); w2.add("B0TEST0001", 120.0, true); w2.amz.items["B0TEST0001"]!!.stock = false
            w2.check("B0TEST0001"); val soldOut = w2.amz.stops == 1                  // set to Buy, sold out: answered -> stopped
            val w3 = World(); w3.add("B0TEST0001", 120.0, true)
            w3.check("B0TEST0001")                                                   // set to Buy and buyable: the page is needed whole - bought
            watchOnly && soldOut && w3.amz.stops == 0 && w3.amz.places == 1
        }
        t("232_a_pc_that_is_down_is_told_once_it_has_lasted_then_daily_and_when_it_is_back") {
            // 1.1.10: no clock of its own - it is told since when the phones have TAKEN OVER (Link.pcDown), and speaks when that has lasted
            val t0 = 1_800_000_000_000L; val T = PcSilence.TELL_AFTER_MS
            val up = PcSilence.decide(true, null, false, 0, t0)                                  // the PC is up: nothing
            val restart = PcSilence.decide(true, t0 - 3 * 60_000, false, 0, t0)                  // taken over 3 minutes ago (a restart, an update): nothing yet
            val first = PcSilence.decide(true, t0 - T, false, 0, t0)                             // it has lasted 15 minutes: told
            val again = PcSilence.decide(true, t0 - T, false, first.second, t0 + 60_000)         // a minute later: not again
            val day = PcSilence.decide(true, t0 - T, false, first.second, t0 + PcSilence.AGAIN_MS)  // a day later, still down: once more
            val back = PcSilence.decide(true, null, false, first.second, t0 + 200)               // up again: "back", and forgotten
            val quiet = PcSilence.decide(true, null, false, 0, t0 + 300)                         // ... said once
            val bye = PcSilence.decide(true, t0 - 10 * T, true, 0, t0)                           // stopped at the PC on purpose: nothing
            val unlinked = PcSilence.decide(false, t0 - 10 * T, false, 5, t0)
            val w1 = PcSilence.words(20 * 60_000L, true); val w2 = PcSilence.words(74 * 3_600_000L, false)
            up == (null to 0L) && restart == (null to 0L) && first == ("silent" to t0) && again == (null to t0) && day.first == "silent" && back == ("back" to 0L) &&
                quiet == (null to 0L) && bye == (null to 0L) && unlinked == (null to 0L) &&
                w1.contains("stopped 20 minutes ago") && w1.contains("took over by themselves") && w2.contains("Nothing has been heard") && w2.contains("3 days ago") &&
                ActivityLog.important("11-29 10:00:00  $w1") && ActivityLog.important("11-29 10:00:00  $w2") && ActivityLog.important("11-29 10:20:00  Your PC's Restalker is back.")
        }
        t("233_a_crowd_sighting_over_this_phones_own_cap_is_not_looked_at") {
            val w = World(); w.add("B0TEST0001", 80.0, true, price = 113.13)
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001", 113.13)); w.engine.step()
            val skipped = w.amz.gotoCount == 0 && w.store.log().any { it.contains("another Restalker saw it for sale at \$113.13 - over your cap (\$80.00), not looked at") }
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001", 113.13)); w.engine.step()
            val once = w.store.log().count { it.contains("not looked at for that") } == 1         // (said once an hour, not 61 times)
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001", 79.99)); w.engine.step()
            val under = w.amz.gotoCount == 1                                                     // at or under the cap: looked at
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001")); w.engine.step()
            val noPrice = w.amz.gotoCount == 2                                                   // no price in the sighting: looked at, as before
            val w2 = World(); w2.add("B0TEST0002", 0.0, false, price = 500.0); w2.engine.send(Engine.Cmd.Crowd("B0TEST0002", 500.0)); w2.engine.step()
            skipped && once && under && noPrice && w2.amz.gotoCount == 0 && w2.p("B0TEST0002").nPr == 500.0   // 1.1.16: no cap here - nothing would be told, so not looked at; the network's reading is kept
        }
        t("234_over_the_cap_ends_the_look_the_moment_price_and_buy_box_are_in") {
            val w = World(); w.add("B0TEST0002", 50.0, true, price = 99.99)
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "box" to false, "reason" to "the page is still arriving"))
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "box" to false, "price" to 99.99, "reason" to "price above cap"))   // the box is not complete yet: not believed
            w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "box" to true, "price" to 99.99, "reason" to "price above cap", "title" to "Magic: The Gathering Test Product B0TEST0002 Collector Booster Box"))
            repeat(5) { w.amz.arriving.add(mapOf("ok" to true, "eligible" to false, "ready" to "loading", "box" to true, "price" to 99.99, "reason" to "price above cap")) }
            w.check("B0TEST0002")
            w.amz.eligibleAsks == 3 && w.amz.stops == 1 && w.amz.begins == 0 && w.p("B0TEST0002").status.startsWith("for sale over your cap (\$99.99)")
        }
        t("235_activity_shows_watching_stopped_and_started_and_still_not_the_small_switches") {
            ActivityLog.important("11-25 08:27:13  Watching STOPPED on this phone (the Stop watching button) - nothing is watched or bought here until it is started again.") &&
                ActivityLog.important("11-27 17:32:36  Watching started on this phone.") && ActivityLog.important("11-28 09:00:00  Your PC's Restalker is back (it is heard again).") &&
                !ActivityLog.important("11-25 08:27:13  Watching switched OFF.") && !ActivityLog.important("11-25 08:27:13  Practice mode switched ON (nothing is bought).") &&
                !ActivityLog.important("11-25 05:43:23  From the desktop: Star Trek Collector Booster: Buy 1.") &&
                ActivityLog.events(listOf("11-25 08:27:13  Watching STOPPED on this phone (the Stop watching button) - nothing is watched or bought here until it is started again.",
                    "11-27 17:32:36  Watching started on this phone.")).let { e -> e.size == 2 && e.any { it.text.contains("Watching STOPPED") } }
        }
        t("209_ws_base64_is_right") {
            fun ok(sx: String) = Ws.b64(sx.toByteArray()) == java.util.Base64.getEncoder().encodeToString(sx.toByteArray())
            listOf("", "a", "ab", "abc", "abcd", "the sample nonce", "ünïcödé ✓ \u0000\u00ff").all { ok(it) } &&
                Ws.b64(ByteArray(256) { it.toByte() }) == java.util.Base64.getEncoder().encodeToString(ByteArray(256) { it.toByte() }) }
        // ------------------------------------------------------------------ 1.1.9: the light look, the close watch, trackers pooled, turns
        val HOB = "B0GXC89N66"
        t("236_the_offers_list_says_what_could_be_bought_the_hobbit_case") {
            // the owner's PC, 2026-11-25/26: a reseller's $698 in the buy box, Amazon's own $455.88 underneath, the cap $485
            val r = ListLook.read(offers(Triple("NNU Store", 698.0, true), Triple("Amazon.com", 455.88, true), pinnedFirst = true))!!
            val v = ListLook.verdict(r, 485.0)
            val amazon = r.ok && r.offers.size == 2 && r.offers[0].pinned && v.kind == ListLook.Kind.AMAZON && v.price == 455.88
            val over = ListLook.verdict(r, 400.0).let { it.kind == ListLook.Kind.OVER && it.price == 455.88 }
            val used = ListLook.verdict(ListLook.read(offers(Triple("Amazon Resale", 300.0, false), Triple("NNU Store", 698.0, true)))!!, 485.0).let { it.kind == ListLook.Kind.OVER && it.price == 698.0 }
            val other = ListLook.verdict(ListLook.read(offers(Triple("Card Shop", 450.0, null), Triple("Amazon.com", 500.0, true)))!!, 485.0).let { it.kind == ListLook.Kind.OTHER && it.price == 450.0 && it.seller == "Card Shop" }
            val none = ListLook.verdict(ListLook.read(offers())!!, 485.0).kind == ListLook.Kind.NONE
            val noCap = ListLook.verdict(r, 0.0).kind == ListLook.Kind.OVER                            // no cap: never "at or under" it
            val llc = ListLook.amazonPrice(listOf(ListLook.Offer("Amazon.com Services LLC", 455.88, true, false), ListLook.Offer("Amazon Warehouse", 10.0, true, false))) == 455.88
            val bad = ListLook.read(noList("no offers list in the answer"))!!.let { !it.ok && !it.refused } && ListLook.read(noList("robot check"))!!.refused &&
                ListLook.read(noList("no offers list in the answer", 503L))!!.let { !it.refused && it.busy && !it.ok } && ListLook.read(noList("no offers list in the answer", 429L))!!.busy &&     // (1.1.18: "busy" is not the robot check)
                ListLook.read(noList("robot check", 503L))!!.let { it.refused && !it.busy } && ListLook.read(mapOf("err" to "TypeError: Failed to fetch", "ms" to 12000L))!!.let { !it.ok && !it.refused && it.why.contains("Failed to fetch") } &&
                ListLook.read(null) == null
            val urls = ListLook.listUrl(HOB) == "https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=B0GXC89N66&pc=dp" && ListLook.pinUrl(HOB) == "https://www.amazon.com/dp/B0GXC89N66?m=ATVPDKIKX0DER&psc=1"
            val money = ListLook.priceIn("IN STOCK at Amazon! | Magic: The Gathering - The Hobbit Collector Booster Box in stock for \$455.88 (MSRP) • Affiliate") == 455.88 &&
                ListLook.priceIn("now \$1,299.00 at Amazon") == 1299.0 && ListLook.priceIn("back in stock") == null && ListLook.priceIn("in stock for \$40") == 40.0
            println("    236: $amazon $over $used $other $none $noCap $llc $bad $urls $money")
            amazon && over && used && other && none && noCap && llc && bad && urls && money
        }
        t("237_the_light_look_is_used_while_it_works_and_comes_back_by_itself") {
            var now = 1_000_000L; val l = ListLadder({ now })
            repeat(5) { l.fail("no offers list in the answer", false) }
            val stillOn = l.on()
            val off1 = l.fail("no offers list in the answer", false) && !l.on() && l.offUntil == now + 10 * 60_000L
            now += 10 * 60_000L; val back = l.on()
            repeat(5) { l.fail("x", false) }; val off2 = l.fail("x", false) && l.offUntil == now + 20 * 60_000L          // fails again: twice as long
            now += 20 * 60_000L; l.ok(); val reset = l.offN == 0 && l.on()
            // 1.1.19: Amazon refuses - off at once, and the quiet FINDS its length: 30 minutes first; refused again before the quick
            // look had worked that long -> twice as long (a day at most); it worked at least that long -> half; two days without a
            // refusal start anew (1.1.17: 2 h, only ever growing; 1.1.16: 10-120 min, forgotten at the first good answer)
            val refused = l.fail("robot check", true) && !l.on() && l.offUntil == now + 30 * 60_000L && l.refused == 1L && l.refN == 1 && l.baseMs == 30 * 60_000L
            val kept = ListLadder({ now }, l.save()).let { !it.on() && it.offUntil == l.offUntil && it.good == 1L && it.bad == 13L && it.refN == 1 && it.refAt == now && it.baseMs == l.baseMs && it.backAt == l.backAt }
            val older = ListLadder({ now }, "{\"offUntil\":0,\"offN\":0,\"good\":5,\"bad\":2,\"refused\":2,\"why\":\"robot check\",\"refusedOff\":false}").let { it.on() && it.refN == 0 && it.good == 5L }   // (a file saved by 1.1.16)
            // (a file of 1.1.18 in the middle of an 8-hour quiet: the quick look is asked once, the quiet finds its length anew)
            val from18 = ListLadder({ now }, "{\"offUntil\":${now + 5 * 3_600_000L},\"offN\":1,\"good\":5,\"bad\":2,\"refused\":3,\"why\":\"robot check\",\"refusedOff\":true,\"refN\":3,\"refAt\":${now - 3 * 3_600_000L}}").let { x ->
                x.on() && x.refN == 0 && x.fail("robot check", true) && x.offUntil == now + 30 * 60_000L }
            var n3 = 5_000_000L; val l3 = ListLadder({ n3 })
            val grow = (1..8).map { l3.fail("robot check", true); val q = l3.offUntil - n3; n3 = l3.offUntil + 60_000L; l3.ok(); q / 60_000L }     // (asked again, refused a minute later)
            // ... the quick look then WORKS for as long as the quiet was: the next quiet is half; and half again; never under 30 min
            val shrink = (1..7).map { n3 = l3.offUntil + l3.baseMs; l3.ok(); l3.fail("robot check", true); (l3.offUntil - n3) / 60_000L }
            n3 += 49 * 3_600_000L; l3.fail("robot check", true); val anew = l3.offUntil - n3 == 30 * 60_000L && l3.refN == 1
            val growing = grow == listOf(30L, 60L, 120L, 240L, 480L, 960L, 1440L, 1440L) && shrink == listOf(720L, 360L, 180L, 90L, 45L, 30L, 30L) && anew && older && from18
            var n2 = 0L; val l2 = ListLadder({ n2 }); repeat(60) { repeat(6) { l2.fail("x", false) }; n2 = l2.offUntil }
            val capped = run { val before = n2; repeat(6) { l2.fail("x", false) }; l2.offUntil - before == 2 * 3_600_000L }  // never longer than 2 hours
            println("    237: $stillOn $off1 $back $off2 $reset $refused $kept $capped growing=$growing $grow $shrink | ${l.text()}")
            stillOn && off1 && back && off2 && reset && refused && kept && capped && growing && l.text().contains("OFF for another")
        }
        t("238_how_long_looks_take_is_measured") {
            val lt = LookTimes()
            val empty = lt.text().contains("none measured")
            listOf(900L, 1100L, 1000L, 5000L, 1200L).forEach { lt.add("Amazon's offers list", it, 30_000) }; lt.add("the product's page", 15_000)
            val tx = lt.text()
            println("    238: $tx")
            empty && lt.middle("Amazon's offers list") == 1100L && lt.count("the product's page") == 1 && tx.contains("Amazon's offers list: 5 looks, middle 1.1 s") && tx.contains("the product's page: 1 looks, middle 15.0 s") && tx.contains("29 KB")
        }
        t("239_your_own_phones_take_turns_half_a_round_apart") {
            val place = Turns.place("p-7ae0", listOf("p-2af7")) == (1 to 2) && Turns.place("p-2af7", listOf("p-7ae0", "p-2af7", "")) == (0 to 2) && Turns.place("p-1", emptyList()) == (0 to 1)
            val round = 90_000L
            val a = Turns.phase(3, 11, 0, 2, round); val b = Turns.phase(3, 11, 1, 2, round)
            val apart = ((b - a + round) % round) == round / 2
            val spread = (0 until 11).map { Turns.phase(it, 11, 0, 1, round) }.zipWithNext().all { (x, y) -> y - x in 8_000L..8_200L }
            val three = (0..2).map { Turns.phase(0, 5, it, 3, round) } == listOf(0L, 30_000L, 60_000L)
            val first = Turns.due(0L, round, a) <= 1_795_000_000_000L                               // never looked at: due at once
            val t0 = 1_795_000_000_000L; val d1 = Turns.due(t0, round, a); val d2 = Turns.due(d1, round, a)
            val steady = d1 - t0 in (round * 6 / 10)..(round * 16 / 10) && d2 - d1 == round && d1 % round == a          // then once a round, at its own moment
            println("    239: $place $apart $spread $three $first $steady ($a $b)")
            place && apart && spread && three && first && steady
        }
        t("240_a_turn_is_one_small_question_the_whole_page_only_now_and_then_never_faster_than_the_pace") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            listOf("B0TEST0001", "B0TEST0002", "B0TEST0003").forEach { w.add(it, 50.0, false, stock = false) }
            w.runFor(60_000L)
            fun pages() = w.engine.times.count("the product's page")                               // (page LOOKS - a product's picture is fetched apart, once, as before)
            val firstPages = pages() == 3                                                          // the first look at each product: its page (name, picture, a base)
            w.runFor(13 * 60_000L)
            val light = pages() == 3 && w.amz.peeks in 22..30                                      // then 13 minutes of small questions only (3 products every 90 s)
            val gaps = w.amz.peeked.map { it.second }.zipWithNext().all { (x, y) -> y - x >= Engine.LIGHT_GAP_MS }
            w.runFor(50 * 60_000L)
            val backstop = pages() == 6                                                            // once an hour each page once more (1.1.16; it was every 15 minutes)
            val status = w.p("B0TEST0001").status == "out of stock" && w.said.restocks.isEmpty()
            val tx = w.engine.lightText()
            println("    240: pages ${w.amz.gotoCount} lists ${w.amz.peeks} $firstPages $light $gaps $backstop $status | ${w.amz.gone.map { it.takeLast(14) }}")
            firstPages && light && gaps && backstop && status && tx.contains("Light looks") && tx.contains("ON") && tx.contains("Amazon's offers list:")
        }
        t("241_the_phone_alone_buys_amazons_own_offer_the_page_did_not_show_the_hobbit_case") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add(HOB, 485.0, true, stock = true, price = 698.0)                                   // the product's page: a reseller at $698 in the buy box
            w.amz.pinItems[HOB] = FakeAmazon.Item(true, 455.88, "Magic: The Gathering | The Hobbit Collector Booster Box | 12")   // Amazon as the seller: $455.88
            w.runFor(30_000L)
            val overFirst = w.p(HOB).status.startsWith("for sale over your cap (\$698.00)") && w.said.bought.isEmpty()   // as on 2026-11-25: nothing to buy on the page
            w.amz.lists[HOB] = offers(Triple("NNU Store", 698.0, true), Triple("Amazon.com", 455.88, true), pinnedFirst = true)
            w.runFor(4 * 60_000L)
            val pinned = w.amz.gone.any { it == ListLook.pinUrl(HOB) }
            val bought = w.said.bought.size == 1 && w.p(HOB).purchased
            val told = w.sightings.any { it.first == HOB && it.second == 455.88 } && w.own.any { it.first == HOB && it.second == 455.88 }
            val tx = w.engine.lightText()
            val timed = tx.contains("BOUGHT") && tx.contains("no PC was heard - this phone alone") && tx.contains("seen -> checkout started")
            println("    241: $overFirst $pinned $bought $told $timed | ${tx.lines().last()}")
            overFirst && pinned && bought && told && timed
        }
        t("242_what_the_list_says_is_shown_and_shared_like_a_page_look") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add("B0TEST0001", 50.0, false, stock = false); w.add("B0TEST0002", 50.0, false, stock = false)
            w.runFor(40_000L); val pages = w.amz.gotoCount
            w.amz.lists["B0TEST0001"] = offers(Triple("Card Shop", 79.99, true))
            w.runFor(3 * 60_000L)
            val a = w.p("B0TEST0001"); val b = w.p("B0TEST0002")
            val over = a.status == "for sale over your cap (\$79.99)" && a.overCap && a.price == 79.99 && !a.buyable
            val shared = w.sightings.count { it.first == "B0TEST0001" } == 1                        // said once (the change), not at every look
            w.amz.lists.remove("B0TEST0001"); w.runFor(3 * 60_000L)
            val gone = w.p("B0TEST0001").let { it.status == "out of stock" && !it.overCap }
            println("    242: $over $shared $gone pages=${w.amz.gotoCount - pages} ${b.status}")
            over && shared && gone && b.status == "out of stock" && w.amz.gotoCount == pages && w.said.restocks.isEmpty()
        }
        t("243_a_list_that_cannot_be_read_falls_back_to_the_page_look") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add("B0TEST0001", 50.0, false, stock = false)
            w.runFor(30_000L)
            w.amz.lists["B0TEST0001"] = noList("no offers list in the answer")
            w.runFor(12 * 60_000L)
            val pages = w.amz.gotoCount; val lists = w.amz.peeks
            val off = !w.engine.listLadder.on() && lists == 6 && pages >= 7 && w.store.log().count { it.contains("Light looks: Amazon's offers list could not be read") } == 1
            w.amz.lists.remove("B0TEST0001")
            w.runFor(12 * 60_000L)
            val back = w.engine.listLadder.on() && w.amz.peeks > lists                              // tried again by itself after 10 minutes
            val w2 = World(); w2.mode = "solo"; w2.amz.peekOn = true; w2.add("B0TEST0002", 50.0, false, stock = false); w2.runFor(30_000L)
            w2.amz.lists["B0TEST0002"] = noList("robot check"); w2.runFor(3 * 60_000L)
            val refused = !w2.engine.listLadder.on() && w2.amz.peeks == 1 && w2.engine.listLadder.refused == 1L   // Amazon says slow down: the list is left alone at once
            println("    243: $off (lists $lists pages $pages) $back $refused")
            off && back && refused
        }
        t("244_a_trackers_alert_makes_the_phone_look_at_once_and_watch_the_list_closely") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add(HOB, 485.0, false, stock = true, price = 698.0)                                  // watched for alerts only (Buy is off): still looked at
            w.add("B0TEST0002", 50.0, false, stock = false)
            w.runFor(20 * 60_000L + 5_000L)
            val p0 = w.amz.peeked.size; val g0 = w.amz.gotoCount; val t0 = w.clock.t
            w.engine.send(Engine.Cmd.Tracker(HOB, "TrackaLacker", 698.0)); w.engine.step()
            val overCap = w.amz.peeked.size == p0 && w.store.log().any { it.contains("TrackaLacker alerted at \$698.00 - over your cap (\$485.00), not looked at") }
            w.engine.send(Engine.Cmd.Tracker(HOB, "TrackaLacker", 455.88)); w.engine.step()
            val atOnce = w.amz.peeked.size == p0 + 1 && w.amz.peeked.last().first == HOB
            w.runFor(Engine.CLOSE_FOR_MS + 30_000L)
            val closeLooks = w.amz.peeked.drop(p0).count { it.first == HOB && it.second - t0 <= Engine.CLOSE_FOR_MS }
            val other = w.amz.peeked.drop(p0).count { it.first == "B0TEST0002" }
            val ended = w.engine.lightText().contains("watched closely for") && w.engine.lightText().contains("Ended: no new sign of the restock")
            val paced = w.amz.peeked.map { it.second }.filter { it > t0 + 2_000L }.zipWithNext().all { (x, y) -> y - x >= Engine.LIGHT_GAP_MS }   // (after the alert's own look)
            println("    244: $overCap $atOnce close=$closeLooks other=$other pages=${w.amz.gotoCount - g0} $ended $paced")
            // (about one look every 6-7 s for 3 minutes - the rule of 1.1.9, kept: 1.1.17's every 30 s for a product that is not set
            //  to Buy was taken back in 1.1.18; the other product keeps its own turns; the pace still holds)
            overCap && atOnce && closeLooks in 16..31 && other >= 1 && ended && paced
        }
        t("245_a_reported_restock_the_list_shows_is_bought_within_the_close_watch") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add(HOB, 485.0, true, stock = true, price = 698.0)
            w.amz.pinItems[HOB] = FakeAmazon.Item(true, 455.88, "Magic: The Gathering | The Hobbit Collector Booster Box | 12")
            w.runFor(60_000L)
            w.engine.send(Engine.Cmd.Tracker(HOB, "TrackaLacker", 455.88)); w.engine.step()
            val notYet = w.said.bought.isEmpty()                                                   // the list does not show it yet (a tracker is often first)
            val t0 = w.clock.t
            w.runFor(40_000L)
            w.amz.lists[HOB] = offers(Triple("NNU Store", 698.0, true), Triple("Amazon.com", 455.88, true), pinnedFirst = true)   // 40 s later it is in the list
            w.runFor(20_000L)
            val bought = w.said.bought.size == 1
            val within = w.store.purchases().firstOrNull()?.let { it.at - t0 < 60_000L } == true    // bought in the first look after it appeared (not at the next 90-s turn)
            println("    245: $notYet $bought $within")
            notYet && bought && within
        }
        t("246_without_the_light_look_a_trackers_amazon_alert_also_opens_the_page_with_amazon_as_the_seller") {
            val w = World(); w.mode = "solo"                                                       // (this phone's browser cannot ask for the list)
            w.add(HOB, 485.0, true, stock = true, price = 698.0)
            w.amz.pinItems[HOB] = FakeAmazon.Item(true, 455.88, "Magic: The Gathering | The Hobbit Collector Booster Box | 12")
            w.engine.send(Engine.Cmd.Tracker(HOB, "TrackaLacker", 455.88)); w.engine.step()
            println("    246: ${w.amz.gone} bought=${w.said.bought}")
            // 1.1.15: the page with Amazon as the seller is opened FIRST (until 1.1.14 the ordinary page came first - it showed the
            // reseller's $698 - and only then that one), and the product is bought from it at once
            w.amz.gone.first() == ListLook.pinUrl(HOB) && w.said.bought.size == 1 && w.amz.peeks == 0
        }
        t("247_at_most_eight_close_watches_an_hour_and_the_page_backstop_checks_the_list") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            val ids = (1..10).map { "B0TEST00" + it.toString().padStart(2, '0') }
            ids.forEach { w.add(it, 50.0, false, stock = false) }
            w.runFor(3 * 60_000L)
            ids.forEach { w.engine.send(Engine.Cmd.Tracker(it, "TrackaLacker", 40.0)); w.engine.step() }
            w.runFor(12 * 60_000L)
            val eight = Regex("watched closely for").findAll(w.engine.lightText()).count() == 8
            // the list says "no offer" and, right after, the page shows the product for sale: the list was wrong - counted against it
            val w2 = World(); w2.mode = "solo"; w2.amz.peekOn = true; w2.add("B0TEST0001", 50.0, false, stock = true, price = 79.99)
            w2.runFor(64 * 60_000L)
            val counted = w2.engine.listLadder.wrong == 1L && w2.engine.listLadder.on()             // one page that disagrees: counted, the list stays on
            w2.runFor(125 * 60_000L)
            val offAt3 = w2.engine.listLadder.wrong == 3L && w2.store.log().any { it.contains("Amazon's offers list disagreed with the product pages") }   // three in a row: off for a while
            val w3 = World(); w3.mode = "solo"; w3.amz.peekOn = true; w3.add("B0TEST0001", 50.0, false, stock = false); w3.runFor(130 * 60_000L)
            val agrees = w3.engine.listLadder.wrong == 0L && w3.engine.listLadder.on()              // the page agrees (not for sale): nothing counted
            println("    247: $eight $counted $offAt3 $agrees wrong=${w2.engine.listLadder.wrong}")
            eight && counted && offAt3 && agrees
        }
        t("248_two_of_your_phones_see_a_product_twice_as_often_and_a_hot_product_is_looked_at_more") {
            fun world(i: Int, n: Int): World { val w = World(); w.mode = "solo"; w.amz.peekOn = true; w.place = i to n
                listOf("B0TEST0001", "B0TEST0002", "B0TEST0003", "B0TEST0004").forEach { w.add(it, 50.0, false, stock = false) }; return w }
            val a = world(0, 2); val b = world(1, 2)
            a.runFor(12 * 60_000L); b.runFor(12 * 60_000L)
            val ta = a.amz.peeked.filter { it.first == "B0TEST0002" }.map { it.second }; val tb = b.amz.peeked.filter { it.first == "B0TEST0002" }.map { it.second }
            val all = (ta + tb).sorted().filter { it > 5 * 60_000L + (ta.minOrNull() ?: 0L) - 5 * 60_000L }.drop(2)
            val gaps = all.zipWithNext().map { (x, y) -> y - x }
            val half = gaps.isNotEmpty() && gaps.all { it in 38_000L..52_000L }                    // together: every 45 s (each alone: every 90 s)
            val each = ta.zipWithNext().drop(1).all { (x, y) -> y - x in 84_000L..96_000L }
            val said = a.engine.lightText().contains("this phone is number 1 of 2") && b.said.last.contains("at its own moments beside your 1 other phone(s) - none waits for another")
            val h = world(0, 1); h.runFor(3 * 60_000L)
            h.engine.send(Engine.Cmd.Crowd("B0TEST0003")); h.engine.step()                         // a sign of a restock: hot for 6 hours
            h.runFor(Engine.CLOSE_FOR_MS + 60_000L); val t1 = h.clock.t; h.runFor(15 * 60_000L)
            val hot = h.amz.peeked.count { it.first == "B0TEST0003" && it.second >= t1 }; val cold = h.amz.peeked.count { it.first == "B0TEST0001" && it.second >= t1 }
            println("    248: $half $each $said gaps=$gaps hot=$hot cold=$cold")
            half && each && said && hot in (cold * 2 - 4)..(cold * 2 + 4) && cold in 8..11
        }
        t("256_the_line_the_relay_hands_a_device_that_is_linked_to_nothing_makes_this_app_look") {
            // 1.1.11 (owner, 2026-11-30: "for my unlinked device, it should still see the data being provided by the PC ... an absolute
            // requirement"). The line below is, to the letter, what the relay's own code pushed to two devices with random codes and no
            // link after PC v164's own code told it of a sighting (tools/crowd_unlinked_test.mjs, the relay run locally). Here the
            // app's own reader takes it - as an app that has never been linked to anything, with only the product on its watch list.
            val heard = "{\"t\":\"m\",\"ch\":\"crowd\",\"id\":\"2\",\"time\":1796081473.8,\"event\":\"message\",\"message\":\"{\\\"v\\\":1,\\\"c\\\":\\\"883ef131abb3\\\",\\\"k\\\":\\\"s\\\",\\\"a\\\":\\\"B09VB14M3X\\\",\\\"s\\\":\\\"Amazon\\\",\\\"st\\\":\\\"in\\\",\\\"t\\\":1796081473.8,\\\"p\\\":284.99}\"}"
            val w = World(); val t = 1_796_081_474_000L                                        // (a fresh install: no link, no desktop, its own random code)
            val cs = CrowdState(w.store) { t }
            val o = MiniJson.obj(heard)
            val looks = ArrayList<String>()
            val took = cs.takeRelay(listOf(o ?: emptyMap()), setOf("B09VB14M3X")) { a -> looks.add(a); true }
            val again = cs.takeRelay(listOf(o ?: emptyMap()), setOf("B09VB14M3X")) { a -> looks.add(a); true }       // (the same line twice: one look)
            val other = CrowdState(World().store) { t }.takeRelay(listOf(o ?: emptyMap()), setOf("B0NOTMINE0")) { a -> looks.add(a); true }   // (a product this device does not watch)
            println("    256: obj=${o != null} took=$took again=$again other=$other price=${cs.lastPrice["B09VB14M3X"]} counted=${cs.count()}")
            o != null && took == listOf("B09VB14M3X") && again.isEmpty() && other.isEmpty() && looks == listOf("B09VB14M3X") && cs.lastPrice["B09VB14M3X"] == 284.99 && cs.count() == 2
        }
        // ------------------------------------------------------------------ 1.1.11: the other stores on the phone
        t("257_the_other_stores_links_which_store_its_product_number_and_what_the_apps_browser_may_open") {
            val tgU = "https://www.target.com/p/the-hobbit-collector-booster-box/-/A-1001234567"
            val wmU = "https://www.walmart.com/ip/Magic-The-Gathering-The-Hobbit/20238910984?classType=REGULAR"
            val bbU = "https://www.bestbuy.com/site/wizards-of-the-coast-the-hobbit/6686925.p?skuId=6686925"
            val gsU = "https://www.gamestop.com/toys-games/trading-cards/products/the-hobbit-box/20036547.html"
            val tg = Stores.ofUrl(tgU)!!; val wm = Stores.ofUrl(wmU)!!; val bb = Stores.ofUrl(bbU)!!; val gs = Stores.ofUrl(gsU)!!
            val stores = tg.key == "target" && wm.key == "walmart" && bb.key == "bestbuy" && gs.key == "gamestop"
            // told by the address alone - a look-alike address, a plain http one, another shop: not a store this phone reads or buys at
            val others = Stores.ofUrl("https://www.target.com.evil.com/p/x/-/A-1001234567") == null && Stores.ofUrl("http://www.target.com/p/x/-/A-1001234567") == null &&
                Stores.ofUrl("https://nottarget.com/p/x") == null && Stores.ofUrl("https://www.tcgplayer.com/product/1") == null && Stores.ofUrl(null) == null &&
                Stores.ofUrl("https://www.amazon.com/dp/B0GXC89N66") == null
            val skus = Stores.sku(tg, tgU) == "1001234567" && Stores.sku(wm, wmU) == "20238910984" && Stores.sku(wm, "https://www.walmart.com/ip/20238910984") == "20238910984" &&
                Stores.sku(bb, bbU) == "6686925" && Stores.sku(bb, "https://www.bestbuy.com/product/wizards-hobbit/JXJ2C7XW9K") == null && Stores.sku(gs, gsU) == "20036547" &&
                Stores.sku(tg, "https://www.target.com/p/-/A-1008962948") == "1008962948"
            val hosts = Stores.allowedHost("www.amazon.com") && Stores.allowedHost("www.target.com") && Stores.allowedHost("login.target.com") && Stores.allowedHost("gsp.target.com") &&
                Stores.allowedHost("identity.walmart.com") && Stores.allowedHost("bestbuy.com") && Stores.allowedHost("WWW.GameStop.com") &&
                !Stores.allowedHost("target.com.evil.com") && !Stores.allowedHost("evilwalmart.com") && !Stores.allowedHost("www.google.com") && !Stores.allowedHost(null)
            val pages = tg.onCart("https://www.target.com/cart") && !tg.onCart("https://www.target.com/checkout") && tg.isCheckout("https://www.target.com/checkout") &&
                !wm.isCheckout("https://www.walmart.com/checkout/thankyou") && wm.isCheckout("https://www.walmart.com/checkout/review-order") &&
                tg.isSignin("https://www.target.com/login?client_id=ecom-web") && bb.isSignin("https://www.bestbuy.com/identity/signin?token=x") && !bb.isSignin(bbU) &&
                gs.isCheckout("https://www.gamestop.com/spcheckout/") && gs.onCart("https://www.gamestop.com/cart/") && Stores.ofName("Best Buy")?.key == "bestbuy" && Stores.ofName("GameStop")?.key == "gamestop" && Stores.ofName("Costco") == null
            // a product's rows: one per store (the first), https only, a known store only; the PC's time (seconds) and the phone's (ms) both read
            val p = Product(id = "x", asin = "B0GXC89N66", others = listOf(
                mapOf("s" to "Target", "st" to "out", "pr" to null, "at" to 1_796_000_000.0, "u" to tgU), mapOf("s" to "Target", "st" to "in", "pr" to 1.0, "at" to 5L, "u" to "https://www.target.com/p/other/-/A-2"),
                mapOf("s" to "TCGplayer", "st" to "in", "pr" to 400.0, "at" to 5L, "u" to "https://www.tcgplayer.com/product/1"), mapOf("s" to "Walmart", "st" to "", "pr" to null, "at" to 0L, "u" to "http://www.walmart.com/ip/1"),
                mapOf("s" to "Whatever the row says", "st" to "over", "pr" to 120.0, "at" to 1_796_000_000_000L, "u" to gsU)))
            val ls = Stores.links(p)
            val rows = ls.map { it.store.key } == listOf("target", "gamestop") && ls[0].at == 1_796_000_000_000L && ls[1].at == 1_796_000_000_000L && ls[1].price == 120.0 && ls[0].url == tgU
            val q = Stores.seen(p, "target", "in", 89.99, 1_796_000_100_000L)
            val wrote = Stores.links(q)[0].let { it.st == "in" && it.price == 89.99 && it.at == 1_796_000_100_000L && it.url == tgU } && q.others[1] == p.others[1] && q.others.size == 5 &&
                Stores.seen(p, "walmart", "in", 1.0, 5L) == p                                       // (no row of that store this phone can use: nothing changes)
            println("    257: stores=$stores others=$others skus=$skus hosts=$hosts pages=$pages rows=$rows wrote=$wrote")
            stores && others && skus && hosts && pages && rows && wrote
        }
        t("258_a_stores_page_is_this_product_by_its_number_its_kind_its_set_and_its_name") {
            val nm = "The Hobbit Collector Booster Box"
            val p = Product(id = "x", asin = "B0GXC89N66", name = nm, kind = "box", set = "The Hobbit", tokens = Tokens.fromTitle(nm), cap = 500.0, watch = true)
            val tg = Stores.byKey("target")!!; val url = "https://www.target.com/p/the-hobbit/-/A-1001234567"
            fun why(title: String, sku: String?, pp: Product = p, u: String = url, st: Stores.S = tg) = Stores.identityProblem(pp, st, u, title, sku)
            val right = why("Magic: The Gathering The Hobbit Collector Booster Box", "1001234567") == "" && why("Magic The Gathering: The Hobbit Collector Booster Display (12 packs)", "1001234567") == ""
            val otherNumber = why("Magic: The Gathering The Hobbit Collector Booster Box", "1009999999").contains("another product")
            // the link's own number, but the page is a pack / a bundle / another set's box (a wrong link in the list): never this product
            val otherKind = why("Magic: The Gathering The Hobbit Collector Booster", "1001234567").contains("box") && why("Magic: The Gathering The Hobbit Bundle", "1001234567").isNotEmpty()
            val otherSet = why("Magic: The Gathering Lorwyn Eclipsed Collector Booster Box", "1001234567").contains("set") && why("Magic: The Gathering Lorwyn Eclipsed Collector Booster Box", null).contains("set")
            val noNumber = why("Magic: The Gathering - The Hobbit Collector Booster Box", null) == "" && why("", "1001234567").contains("could not be read")
            // a Play Booster box of the same set is another product (and cheaper - it would pass the cap): never taken for the Collector box
            val booster = why("Magic: The Gathering The Hobbit Play Booster Box", null).contains("Collector Booster") && why("Magic: The Gathering The Hobbit Play Booster Box", "1001234567").contains("Collector Booster") &&
                why("Magic: The Gathering The Hobbit Collector's Booster Box", "1001234567") == "" &&
                Stores.identityProblem(p.copy(name = "The Hobbit Play Booster Box", tokens = Tokens.fromTitle("The Hobbit Play Booster Box")), tg, url, "Magic: The Gathering The Hobbit Collector Booster Box", "1001234567").contains("Play Booster") &&
                Stores.identityProblem(p.copy(name = "Bloomburrow Bundle", kind = "bundle", set = "Bloomburrow", tokens = Tokens.fromTitle("Bloomburrow Bundle")), tg, url, "Magic: The Gathering Bloomburrow Bundle - 9 Play Boosters, 30 Lands", "1001234567") == ""
            // names the stores write differently: apostrophes, a shortened set name, "Single" left out
            val bg = Product(id = "y", asin = "B09VB14M3X", name = "Commander Legends: Battle for Baldur's Gate Collector Booster Box", kind = "box", set = "Commander Legends Battle For Baldur's Gate",
                tokens = Tokens.fromTitle("Commander Legends: Battle for Baldur's Gate Collector Booster Box"))
            val bb = Stores.byKey("bestbuy")!!; val bbU = "https://www.bestbuy.com/site/legends-baldurs-gate/6500001.p?skuId=6500001"
            val shortName = why("Wizards of The Coast - Magic: The Gathering Legends Baldurs Gate Collector Booster Box", "6500001", bg, bbU, bb) == "" &&
                why("Wizards of The Coast - Magic: The Gathering Legends Baldurs Gate Collector Booster Box", null, bg, bbU, bb) == ""
            val pk = Product(id = "z", asin = "B0H6H4TXPZ", name = "Star Trek Single Collector Booster", kind = "pack", set = "Star Trek", tokens = Tokens.fromTitle("Star Trek Single Collector Booster"))
            val pkU = "https://www.bestbuy.com/site/star-trek-collector-booster/6686925.p?skuId=6686925"
            val pack = why("Wizards of The Coast - Magic: The Gathering Star Trek Collector Booster", "6686925", pk, pkU, bb) == "" &&
                why("Wizards of The Coast - Magic: The Gathering Star Trek Collector Booster Box", "6686925", pk, pkU, bb).contains("pack") &&
                why("Wizards of The Coast - Magic: The Gathering Star Trek Beam Me Up Bundle", "6686925", pk, pkU, bb).isNotEmpty()
            val shapes = Stores.shapeProblem("box", "Hobbit Collector Booster Box") == "" && Stores.shapeProblem("box", "Hobbit Collector Boosters - 12 Packs") == "" && Stores.shapeProblem("box", "Hobbit Bundle Box").isNotEmpty() &&
                Stores.shapeProblem("bundle", "Star Trek Beam Me Up Bundle") == "" && Stores.shapeProblem("bundle", "Star Trek Collector Booster").isNotEmpty() && Stores.shapeProblem("other", "anything at all") == ""
            println("    258: right=$right otherNumber=$otherNumber otherKind=$otherKind otherSet=$otherSet noNumber=$noNumber booster=$booster shortName=$shortName pack=$pack shapes=$shapes")
            right && otherNumber && otherKind && otherSet && noNumber && booster && shortName && pack && shapes
        }
        t("259_a_look_at_another_store_writes_down_what_it_saw_tells_you_once_and_tells_the_crowd_once") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to true
            val shop = w.atStore(A, "target", 100.0, buy = false, price = 89.99, storeOn = false)
            w.runFor(25 * 60_000L)
            val row = w.row(A, "target")
            val looks = w.amz.storeOpens.size                                                     // each link at most every 10 minutes: 3 looks in 25 minutes
            val seenIt = row.st == "in" && row.price == 89.99 && row.at > 0 && looks == 3
            val toldOnce = w.said.storeRestocks == listOf("$A|Target|89.99") && w.storeSightings == listOf("$A|Target|89.99") && w.said.restocks.isEmpty()
            val onlyRead = w.amz.pressed.isEmpty() && shop.cart.isEmpty() && shop.places == 0     // a look presses nothing and adds nothing
            // sold out, then back: the row follows, and the NEW restock is told again (once)
            shop.items.values.first().stock = false; w.runFor(11 * 60_000L)
            val out = w.row(A, "target").st == "out"
            shop.items.values.first().also { it.stock = true; it.price = 79.99 }; w.runFor(11 * 60_000L)
            val again = w.row(A, "target").let { it.st == "in" && it.price == 79.99 } && w.said.storeRestocks.size == 2 && w.storeSightings.last() == "$A|Target|79.99"
            // over your cap: written down as such, no message; a page of ANOTHER product: not counted at all
            shop.items.values.first().price = 140.0; w.runFor(11 * 60_000L)
            val over = w.row(A, "target").let { it.st == "over" && it.price == 140.0 } && w.said.storeRestocks.size == 2
            shop.items.values.first().also { it.price = 60.0; it.title = "Magic: The Gathering Lorwyn Eclipsed Collector Booster Box" }; w.runFor(11 * 60_000L)
            val wrong = w.row(A, "target").st == "" && w.said.storeRestocks.size == 2 && w.engine.storesText().contains("another product's page 1")
            println("    259: looks=$looks seenIt=$seenIt toldOnce=$toldOnce onlyRead=$onlyRead out=$out again=$again over=$over wrong=$wrong | ${w.engine.storesText().take(300)}")
            seenIt && toldOnce && onlyRead && out && again && over && wrong
        }
        t("260_amazon_stays_first_no_store_page_on_mobile_data_none_while_your_pc_watches_and_only_a_few") {
            val A = "B0TEST0001"
            fun world(f: (World) -> Unit = {}): World { val w = World(); w.batt = 80 to true; w.atStore(A, "target", 100.0, false, storeOn = false); w.atStore(A, "walmart", 100.0, false, storeOn = false); f(w); w.runFor(31 * 60_000L); return w }
            val base = World().also { it.batt = 80 to true; it.add(A, 100.0, false, stock = false); it.runFor(31 * 60_000L) }
            val on = world()
            val amazonSame = Math.abs(on.amz.asks.size - base.amz.asks.size) <= 1                 // Amazon is looked at as often as without any store link
            val t = on.amz.storeOpens.map { it.second }
            val few = t.size in 6..8 && t.zipWithNext().all { (a, b) -> b - a >= Engine.STORE_GAP_MS }   // two links, each every 10 minutes; never two store pages within 30 s
            // 1.1.19 (owner: the stores' own "also on mobile data" switch was "redundant or conflicting with the wifi only button"): ONE
            // switch decides - Wi-Fi only. On: nothing on mobile data. Off: the stores are looked at there too (few pages, as on Wi-Fi).
            val cell = world { w -> w.net = "mobile"; w.store.setSettings { it.copy(wifiOnly = true) } }.amz.storeOpens.isEmpty()
            val cellOk = world { w -> w.net = "mobile" }.amz.storeOpens.size in 6..8
            val pc = world { it.mode = "both"; it.pcw = true }.amz.storeOpens.isEmpty()           // your PC is watching: it reads them (far more often)
            val off = world { w -> w.store.setSettings { it.copy(storesWatch = false) } }.amz.storeOpens.isEmpty()
            val bat = world { it.batt = 80 to false }.amz.storeOpens.map { it.second }
            val onBattery = bat.size in 4..8 && bat.zipWithNext().all { (a, b) -> b - a >= Engine.STORE_GAP_BATTERY_MS }     // not charging: at most one store page every 2 minutes
            val low = world { it.batt = 20 to false }.amz.storeOpens.size in 2..4                 // battery at 25 % or less: every 15 minutes, like Amazon's own looks
            // a restock at Amazon is being watched closely: no store page is opened meanwhile
            val cw = World(); cw.batt = 80 to true; cw.amz.peekOn = true; cw.atStore(A, "target", 100.0, false, storeOn = false)
            cw.runFor(60_000L); val before = cw.amz.storeOpens.size
            cw.engine.send(Engine.Cmd.Tracker(A, "Trackalacker", 50.0)); cw.runFor(4 * 60_000L)
            val closeFirst = cw.amz.storeOpens.size == before && cw.amz.peeks >= 5      // (1.1.17: Buy is off - watched every 30 s)
            // many products: the next Amazon look is never 8 s away - the other stores are still read (a link nobody read for 20 minutes
            // gets its page anyway), and Amazon loses next to nothing for it; Wi-Fi only is kept for a reported restock too
            fun many(n: Int, link: Boolean): World { val w = World(); w.batt = 80 to true; w.amz.peekOn = true; w.store.setSettings { it.copy(intervalSec = 60) }
                (1..n).forEach { w.add("B0TEST00%02d".format(it), 100.0, false, stock = false) }
                if (link) w.atStore("B0TEST0001", "target", 100.0, false, storeOn = false)
                w.runFor(65 * 60_000L); return w }
            val m0 = many(12, false); val m1 = many(12, true)                                      // 12 products: a gap of 8 s still comes up now and then - the usual turns
            val m2 = many(30, false); val m3 = many(30, true)                                      // 30 products: Amazon looks back to back - the link is read every 20 minutes anyway
            val notStarved = m1.amz.storeOpens.size in 5..7 && m1.amz.asks.size >= m0.amz.asks.size * 97 / 100 &&
                m3.amz.storeOpens.size in 3..4 && m3.amz.asks.size >= m2.amz.asks.size * 97 / 100
            val wo = World(); wo.net = "mobile"; wo.atStore(A, "target", 100.0, false, storeOn = false); wo.store.setSettings { it.copy(wifiOnly = true, storesOnData = true) }
            wo.engine.send(Engine.Cmd.StoreSeen(A, "target", 89.99)); wo.runFor(60_000L)
            val wifiOnly = wo.amz.storeOpens.isEmpty()
            println("    260: amazon ${on.amz.asks.size}/${base.amz.asks.size} storePages=${t.size} few=$few cell=$cell cellOk=$cellOk pc=$pc off=$off battery=${bat.size} $onBattery low=$low close=$closeFirst (peeks ${cw.amz.peeks}, store pages $before -> ${cw.amz.storeOpens.size}) many: amazon ${m1.amz.asks.size}/${m0.amz.asks.size} store pages ${m1.amz.storeOpens.size}; back to back: amazon ${m3.amz.asks.size}/${m2.amz.asks.size} store pages ${m3.amz.storeOpens.size} wifiOnly=$wifiOnly")
            amazonSame && few && cell && cellOk && pc && off && onBattery && low && closeFirst && notStarved && wifiOnly
        }
        t("261_bought_at_target_the_whole_checkout_one_order_the_lock_written_before_place_order") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to true
            val shop = w.atStore(A, "target", 100.0, buy = true, price = 89.99)
            w.runFor(3 * 60_000L)
            val p = w.p(A)
            val ordered = shop.places == 1 && shop.orders == listOf("ORD-1000") && shop.lockAtPlace == true && shop.cart.isEmpty()
            val booked = p.purchased && p.attempted && !p.buy && !p.inProgress && p.orderNumber == "ORD-1000" && w.store.log().any { it.contains("BOUGHT at Target for \$89.99 - order ORD-1000") } &&
                w.store.purchases().let { it.size == 1 && it[0].order == "ORD-1000" && it[0].store == "Target" && it[0].verified && it[0].note == "" && it[0].price == 89.99 && it[0].asin == A }
            val told = w.said.storeBought == listOf("$A|Target|ORD-1000") && w.said.bought.isEmpty() && w.said.storeRestocks.isEmpty()
            // every request that presses a button was put ONCE (never the asking way, which asks again when no answer comes)
            val PRESS = setOf("buynow", "add", "removeover", "qty1", "ship", "remove", "tocheckout", "dismiss", "advance", "place", "cvv", "cvvsubmit")
            val once = w.amz.pressed == listOf("add", "ship", "tocheckout", "dismiss", "place") && w.amz.asked.none { it in PRESS }
            val order = w.amz.asked.filter { it != "ping" }.let { it.indexOf("pdp") < it.indexOf("cart") && it.indexOf("cart") < it.indexOf("checkout") && it.indexOf("checkout") < it.indexOf("confirm") }
            w.runFor(40 * 60_000L)
            val never2 = shop.places == 1 && w.store.purchases().size == 1                        // one order: it is never bought again by itself
            val report = w.engine.storesText().let { it.contains("it may buy at: Target") && it.contains("checkouts 1, bought 1") } && w.engine.lightText().contains("at Target: seen -> checkout started")
            println("    261: ordered=$ordered booked=$booked told=$told once=$once (${w.amz.pressed}) order=$order never2=$never2 report=$report")
            ordered && booked && told && once && order && never2 && report
        }
        t("262_nothing_is_bought_at_a_store_you_did_not_switch_on_or_while_a_linked_pc_buys") {
            val A = "B0TEST0001"
            fun world(buy: Boolean = true, cap: Double = 100.0, on: Boolean = true, price: Double? = 89.99, f: (World) -> Unit = {}): Pair<World, FakeShop> {
                val w = World(); w.batt = 80 to true; val sh = w.atStore(A, "target", cap, buy, price = price, storeOn = on); f(w); w.runFor(12 * 60_000L); return w to sh }
            val (a, sa) = world(on = false)                                                       // the store is not switched on (the default): a message, no order
            val notOn = sa.places == 0 && sa.cart.isEmpty() && a.amz.pressed.isEmpty() && a.said.storeRestocks.size == 1 && !a.p(A).purchased && a.p(A).buy
            val (b, sb) = world { it.mode = "pc"; it.desk = true }                                // a linked PC buys: it does the other stores itself
            val pcBuys = sb.places == 0 && sb.cart.isEmpty() && b.said.storeRestocks.size == 1
            val (b2, sb2) = world { it.mode = "both"; it.desk = true }                            // ... also with "all buy together" (two devices in one store cart would spoil each other's order)
            val pcBoth = sb2.places == 0 && sb2.cart.isEmpty() && b2.said.storeRestocks.size == 1
            val (c, sc) = world(buy = false)                                                      // Buy is off for the product
            val buyOff = sc.places == 0 && c.said.storeRestocks.size == 1
            val (d, sd) = world(cap = 0.0, buy = false)                                           // 1.1.16: watched without a cap - read and shown as for sale, never told, never bought
            val noCap = sd.places == 0 && d.said.storeRestocks.isEmpty() && d.row(A, "target").st == "over"
            val (d2, sd2) = world(cap = 0.0, buy = false) { w -> w.store.update(w.p(A).id) { it.copy(msrp = 95.0) } }   // ... but at or under its MSRP: told once
            val atMsrp = sd2.places == 0 && d2.said.storeRestocks.size == 1 && d2.row(A, "target").st == "in"
            val (d3, _) = world(buy = false) { w -> w.store.update(w.p(A).id) { it.copy(muted = true) } }               // muted by you: never told
            val mutedOne = d3.said.storeRestocks.isEmpty() && d3.store.log().any { it.contains("muted by you") }
            val (e, se) = world(price = 120.0)                                                    // over the cap: nothing
            val over = se.places == 0 && e.said.storeRestocks.isEmpty() && e.row(A, "target").st == "over" && e.amz.pressed.isEmpty()
            val (f, sf) = world { w -> w.store.setSettings { it.copy(buying = false) } }          // Buy automatically is off
            val master = sf.places == 0 && f.said.storeRestocks.size == 1
            val (g, sg) = world { w -> w.store.update(w.p(A).id) { it.copy(attempted = true) } }  // already ordered once (at Amazon, say): not again at a store
            val locked = sg.places == 0 && g.amz.pressed.isEmpty()
            val (h, sh) = world { w -> w.store.setSettings { it.copy(practice = true) } }         // practice mode: it stops before Place order, the cart is emptied again
            val practice = sh.places == 0 && sh.cart.isEmpty() && h.amz.pressed.contains("tocheckout") && !h.p(A).attempted && !h.p(A).purchased
            println("    262: notOn=$notOn pcBuys=$pcBuys pcBoth=$pcBoth buyOff=$buyOff noCap=$noCap over=$over master=$master locked=$locked practice=$practice")
            println("    262b: atMsrp=$atMsrp muted=$mutedOne")
            notOn && pcBuys && pcBoth && buyOff && noCap && atMsrp && mutedOne && over && master && locked && practice
        }
        t("263_every_money_check_stops_the_checkout_before_place_order_and_the_cart_is_emptied_again") {
            val A = "B0TEST0001"
            fun run(f: (FakeShop) -> Unit): Triple<World, FakeShop, String> {
                val w = World(); w.batt = 80 to true; val sh = w.atStore(A, "target", 100.0, buy = true, price = 89.99); f(sh); w.runFor(3 * 60_000L)
                return Triple(w, sh, w.store.log().filter { it.contains("not bought at Target") }.joinToString(" | ")) }      // (what Activity says about it)
            val bad = ArrayList<String>()
            fun stops(name: String, words: String, needYou: Boolean = false, f: (FakeShop) -> Unit) {
                val (w, sh, status) = run(f)
                val ok = sh.places == 0 && sh.orders.isEmpty() && !w.p(A).purchased && !w.p(A).attempted && !w.p(A).inProgress && status.contains(words) && sh.cart.none { it["sku"] == "1001234567" } &&
                    w.store.purchases().isEmpty() && (!needYou || w.said.needYou.any { it.contains(words) })
                if (!ok) bad += "$name [places=${sh.places} status='$status' cart=${sh.cart.size} needYou=${w.said.needYou.take(1)}]"
            }
            stops("the cart shows a higher price than the page", "the cart price \$120.00 is over the cap") { it.cartPrice = 120.0 }
            stops("another item of yours is in the cart already", "your Target cart holds 1 other item(s) (\"Something else of yours\" no. 777)", needYou = true) { it.cart.add(mutableMapOf("title" to "Something else of yours", "sku" to "777", "qty" to 1, "price" to 5.0)) }
            stops("the checkout stays on store pickup", "store pickup (never allowed)") { it.pickup = true; it.pickupStuck = true }
            stops("tax of more than 12 %", "is more than 12 % of item + shipping", needYou = true) { it.taxRate = 0.2 }
            stops("extra fees over \$6", "extra fees", needYou = true) { it.fees = 9.0 }
            stops("shipping over \$20", "shipping \$25.00 is over \$20", needYou = true) { it.shipping = 25.0 }
            stops("the button's amount is not the total", "the Place order button and the total differ") { it.totalOff = 5.0 }
            stops("the checkout shows another product", "the checkout page does not show this product") { it.identityAtCheckout = false }
            stops("the checkout shows two of it", "the checkout does not show exactly one item") { it.qtyAtCheckout = 2 }
            stops("no saved card is selected", "no saved payment card is selected", needYou = true) { it.problems = listOf("no saved payment card is selected") }
            stops("the store asks for the card's security code", "security code", needYou = true) { it.cvv = true }
            stops("no Place order button", "no Place order button on the checkout page") { it.noPlaceButton = true }
            stops("Place order is greyed out", "ORDER NOT PLACED - the Place Your Order button is missing or greyed out") { it.placeMissing = true }
            stops("Add to cart does not work", "Add to Cart: the item could not be added") { it.addFails = "the item could not be added" }
            // the other item of yours stays in the cart (only this product's line is taken out again); the security code is never typed
            val (w1, s1, _) = run { it.cart.add(mutableMapOf("title" to "Something else of yours", "sku" to "777", "qty" to 1, "price" to 5.0)) }
            val keepsYours = s1.cart.size == 1 && s1.cart[0]["sku"] == "777"
            val (_, s2, _) = run { it.cvv = true }
            val noCode = s2.cvvTyped == 0
            // two of it in the cart: made one, then bought; a price on the page that is not shown: the cart and the checkout decide
            val (w3, s3, _) = run { it.addQty = 2 }
            val madeOne = s3.places == 1 && w3.amz.pressed.contains("qty1") && w3.p(A).purchased
            val (w4, s4, _) = run { it.items.values.first().price = null; it.cartPrice = 89.99 }
            val noPagePrice = s4.places == 1 && w4.p(A).purchased
            val (w5, s5, st5) = run { it.items.values.first().price = null; it.cartPrice = 130.0 }
            val noPagePriceOver = s5.places == 0 && st5.contains("the cart price \$130.00 is over the cap")
            w5.runFor(25 * 60_000L)
            val heldAfterOver = w5.amz.pressed.count { it == "add" } == 1                         // ... and a page without a price does not start it again for 2 hours
            println("    263: bad=$bad keepsYours=$keepsYours noCode=$noCode madeOne=$madeOne noPagePrice=$noPagePrice over=$noPagePriceOver held=$heldAfterOver ${w1.said.problems.take(1)}")
            bad.isEmpty() && keepsYours && noCode && madeOne && noPagePrice && noPagePriceOver && heldAfterOver
        }
        t("264_a_robot_check_or_a_sign_in_is_never_answered_the_store_rests_and_you_are_told_once") {
            val A = "B0TEST0001"
            // a check on the product page: nothing is pressed, that store's pages rest 30 minutes (then 60), one message an hour
            val w = World(); w.batt = 80 to true
            val shop = w.atStore(A, "target", 100.0, buy = true, price = 89.99); shop.check = "Target shows a human / security check"
            w.runFor(29 * 60_000L)
            val rested = w.amz.storeOpens.size == 1 && w.amz.pressed.isEmpty() && w.said.needYou.count { it.contains("Target wants to check it's you") } == 1 && shop.places == 0
            w.runFor(60 * 60_000L)
            val longer = w.amz.storeOpens.size == 2 && w.said.needYou.count { it.contains("Target wants to check it's you") } == 1      // 30 min, then 60: the second look, no second message within the hour
            shop.check = null; w.runFor(70 * 60_000L)
            val back = shop.places == 1 && w.p(A).purchased                                       // the check is gone (you answered it): it goes on by itself
            // a check at the checkout: stopped there, nothing ordered
            val w2 = World(); w2.batt = 80 to true
            val s2 = w2.atStore(A, "target", 100.0, buy = true, price = 89.99); s2.checkAtCheckout = "Target shows a human / security check"
            w2.runFor(3 * 60_000L)
            val atCheckout = s2.places == 0 && !w2.p(A).attempted && w2.said.needYou.any { it.contains("Target wants to check it's you") } && w2.store.log().any { it.contains("not bought at Target - Target shows a human / security check") }
            // the store wants a sign-in at its checkout: you are told, and nothing is tried there until the app's browser was used
            val w3 = World(); w3.batt = 80 to true
            val s3 = w3.atStore(A, "target", 100.0, buy = true, price = 89.99); s3.signinAtCheckout = true
            w3.runFor(25 * 60_000L)
            val signin = s3.places == 0 && w3.said.needYou.count { it.startsWith("Sign in to Target") } == 1 && (w3.store.settings().storeSigninAt["target"] ?: 0L) > 0 &&
                w3.amz.pressed.count { it == "tocheckout" } == 1                                   // one try; not again while it waits for you
            s3.signinAtCheckout = false; w3.store.setSettings { it.copy(storeSigninAt = emptyMap()) }      // (what closing the app's browser does)
            w3.runFor(25 * 60_000L)
            val afterSignin = s3.places == 1 && w3.p(A).purchased
            // Settings, Other stores says what stands in the way (the check while it rests; the sign-in while it is waited for)
            val w3b = World(); w3b.batt = 80 to true
            val s3b = w3b.atStore(A, "target", 100.0, buy = true, price = 89.99); s3b.signinAtCheckout = true
            w3b.runFor(5 * 60_000L)
            val noteSignin = w3b.engine.storeNote("target") == "Target: sign in again" && w3b.engine.storeNote("walmart") == null
            // 1.1.11: a store that is only WATCHED on this device (buying there is not switched on) rests quietly: no message, no
            // warning in Activity - the line is kept for the report, and Settings says it
            val w4 = World(); w4.batt = 80 to true
            val s4 = w4.atStore(A, "target", 100.0, buy = true, price = 89.99, storeOn = false); s4.check = "Target shows a human / security check"
            w4.runFor(29 * 60_000L)
            val quiet = w4.amz.storeOpens.size == 1 && w4.said.needYou.none { it.contains("Target") } && w4.said.problems.none { it.contains("Target") } &&
                w4.store.log().none { it.contains("! Target") } && w4.store.log().any { it.contains("Target shows a human / security check") && it.contains(Store.QUIET) } &&
                w4.store.log().filter { ActivityLog.important(it) }.none { it.contains("security check") }
            val noteCheck = w4.engine.storeNote("target") == "Target: pass its human check"
            // you opened the store in the app's browser (to pass its check yourself): its rest ends, the next look tells
            val opens0 = w4.amz.storeOpens.size
            s4.check = null; w4.engine.send(Engine.Cmd.StoreOpened("target")); w4.runFor(60_000L)
            val lookedAgain = w4.amz.storeOpens.size == opens0 + 1 && w4.engine.storeNote("target") == null && w4.said.storeRestocks == listOf("$A|Target|89.99")
            // ... and a store that is not resting is not touched by it (no extra look out of turn)
            val w5 = World(); w5.batt = 80 to true
            w5.atStore(A, "target", 100.0, buy = false, price = 89.99, stock = false, storeOn = false)
            w5.runFor(60_000L); val o5 = w5.amz.storeOpens.size
            w5.engine.send(Engine.Cmd.StoreOpened("target")); w5.runFor(60_000L)
            val untouched = o5 == 1 && w5.amz.storeOpens.size == 1
            println("    264: rested=$rested longer=$longer (${w.amz.storeOpens.size}) back=$back atCheckout=$atCheckout signin=$signin afterSignin=$afterSignin noteSignin=$noteSignin quiet=$quiet noteCheck=$noteCheck lookedAgain=$lookedAgain (${w4.amz.storeOpens.size - opens0} looks, told ${w4.said.storeRestocks}) untouched=$untouched ($o5 -> ${w5.amz.storeOpens.size})")
            rested && longer && back && atCheckout && signin && afterSignin && noteSignin && quiet && noteCheck && lookedAgain && untouched
        }
        t("265_place_order_pressed_and_no_answer_counts_as_maybe_ordered_never_as_not_ordered") {
            val A = "B0TEST0001"
            fun world(f: (FakeShop) -> Unit): Pair<World, FakeShop> { val w = World(); w.batt = 80 to true; val sh = w.atStore(A, "target", 100.0, buy = true, price = 89.99); f(sh); w.runFor(5 * 60_000L); return w to sh }
            // pressed, and the store never says anything: maybe ordered - not bought again, you are asked to look
            val (a, sa) = world { it.noConfirm = true }
            val unclear = sa.places == 1 && a.p(A).attempted && !a.p(A).purchased && !a.p(A).buy && a.store.log().any { it.contains("order at Target unclear") } &&
                a.said.needYou.any { it.startsWith("Check your Target orders") } && a.store.purchases().let { it.size == 1 && it[0].order == null && it[0].store == "Target" && !it[0].verified && it[0].note == "Unclear - check your Target orders" }
            a.runFor(40 * 60_000L)
            val notAgain = sa.places == 1
            // the press got no answer back (the page moved on), and the store's thank-you page came: bought
            val (b, sb) = world { it.placeLost = true }
            val lostButPlaced = sb.places == 1 && b.p(A).purchased && b.p(A).orderNumber == "ORD-1000"
            // the press got no answer AND nothing came: maybe ordered (never "not placed")
            val (c, sc) = world { it.placeLost = true; it.noConfirm = true }
            val lostAndSilent = sc.places == 1 && c.p(A).attempted && !c.p(A).buy && !c.p(A).purchased && c.store.log().any { it.contains("order at Target unclear") }
            // the store itself says the order was NOT placed because of the payment: Place order is NOT pressed again and again - you are
            // told once, and nothing is tried at that store until you used the app's browser there (the product itself is not locked)
            val (d, sd) = world { it.placeRefused = "payment was declined" }
            d.runFor(25 * 60_000L)
            val refused = sd.places == 1 && !d.p(A).attempted && d.p(A).buy && !d.p(A).purchased && d.store.log().any { it.contains("not bought at Target - ORDER NOT PLACED - payment was declined") } &&
                d.said.problems.any { it.contains("payment was declined") } && d.said.needYou.count { it.startsWith("Target did not take the payment") } == 1
            sd.placeRefused = null; d.store.setSettings { it.copy(storeSigninAt = emptyMap()) }      // (you looked into it in the app's browser)
            sd.items.values.first().stock = false; d.runFor(11 * 60_000L); sd.items.values.first().stock = true; d.runFor(11 * 60_000L)       // ... and at the next restock it is bought
            val triedAgain = sd.places == 2 && d.p(A).purchased
            // a checkout that fails for no clear reason (here: Place order greyed out) is tried again after a short wait - 3 times for one
            // restock, then you are told and the next restock starts afresh
            val (g, sg) = world { it.placeMissing = true }
            g.runFor(25 * 60_000L)
            val tries = g.amz.pressed.count { it == "place" }
            val bounded = tries == 3 && sg.places == 0 && g.said.needYou.count { it.startsWith("Checkout at Target is not finishing") } == 1 && !g.p(A).attempted && g.p(A).buy
            val quick = g.amz.storeOpens.map { it.second }.let { t -> t.size >= 3 && t[2] - t[0] < 4 * 60_000L }         // (the three tries come within minutes, not at 10-minute turns)
            sg.placeMissing = false; sg.items.values.first().stock = false; g.runFor(11 * 60_000L); sg.items.values.first().stock = true; g.runFor(11 * 60_000L)
            val nextRestock = sg.places == 1 && g.p(A).purchased
            // the thank-you page shows no order number: bought and told - but "Buy 2" does not go on by itself without a number
            val (e, se) = world { it.orderShown = false }
            val noNumber = se.places == 1 && e.p(A).purchased && e.p(A).orderNumber == null && e.said.storeBought == listOf("$A|Target|null")
            val w2 = World(); w2.batt = 80 to true; val s2 = w2.atStore(A, "target", 100.0, buy = true, price = 89.99)
            w2.store.update(w2.p(A).id) { it.copy(qty = 2, qtySince = w2.clock.t) }; w2.runFor(30 * 60_000L)
            val buyTwo = s2.places == 2 && w2.store.purchases().size == 2 && w2.p(A).purchased && !w2.p(A).buy
            val w3 = World(); w3.batt = 80 to true; val s3 = w3.atStore(A, "target", 100.0, buy = true, price = 89.99); s3.orderShown = false
            w3.store.update(w3.p(A).id) { it.copy(qty = 2, qtySince = w3.clock.t) }; w3.runFor(30 * 60_000L)
            val buyTwoNoNumber = s3.places == 1 && w3.p(A).purchased
            println("    265: unclear=$unclear notAgain=$notAgain lostButPlaced=$lostButPlaced lostAndSilent=$lostAndSilent refused=$refused triedAgain=$triedAgain (${sd.places}) bounded=$bounded ($tries tries) quick=$quick nextRestock=$nextRestock noNumber=$noNumber buyTwo=$buyTwo (${s2.places}) buyTwoNoNumber=$buyTwoNoNumber")
            unclear && notAgain && lostButPlaced && lostAndSilent && refused && triedAgain && bounded && quick && nextRestock && noNumber && buyTwo && buyTwoNoNumber
        }
        t("266_another_restalker_saw_it_at_a_store_this_phone_looks_there_at_once_and_buys_what_it_sees_itself") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to false; w.pcw = true                                    // (your PC is watching: no store page by itself - 1.1.19: mobile data alone no longer means that)
            val shop = w.atStore(A, "walmart", 100.0, buy = true, price = 89.99)
            w.runFor(20 * 60_000L)
            val quiet = w.amz.storeOpens.isEmpty()
            val cs = CrowdState(w.store) { w.clock.t }
            fun line(store: String, price: Double?, id: String, c: String = "aaaaaaaaaaaa") = mapOf<String, Any?>("id" to id, "event" to "message", "message" to MiniJson.write(
                linkedMapOf<String, Any?>("v" to 1, "c" to c, "k" to "s", "a" to A, "s" to store, "st" to "in", "t" to w.clock.t / 1000.0).also { if (price != null) it["p"] = price }))
            fun take(ev: Map<String, Any?>) = cs.takeRelay(listOf(ev), setOf(A), { a, k, pr -> if (Stores.links(w.p(a)).none { it.store.key == k }) false else { w.engine.send(Engine.Cmd.StoreSeen(a, k, pr)); true } }) { false }
            val over = take(line("Walmart", 150.0, "1")); w.runFor(5_000L)                          // seen at a price over THIS phone's cap: not looked at for that
            val overNotLooked = over == listOf("$A|walmart") && w.amz.storeOpens.isEmpty()
            w.clock.t += 3 * 60_000L
            val noLink = take(line("Target", 80.0, "2"))                                           // a store this phone has no link for (this product): nothing
            val took = take(line("Walmart", 89.99, "3", c = "bbbbbbbbbbbb")); val twice = take(line("Walmart", 89.99, "4", c = "cccccccccccc"))      // the same news again within 2 minutes: one look
            w.runFor(60_000L)
            val looked = took == listOf("$A|walmart") && noLink.isEmpty() && twice.isEmpty() && w.amz.storeOpens.isNotEmpty()
            val boughtItself = shop.places == 1 && w.p(A).purchased && w.said.storeBought == listOf("$A|Walmart|ORD-1000") && cs.count() == 4
            // the crowd's word alone never buys: the store says sold out when this phone looks -> nothing
            val w2 = World(); w2.net = "mobile"; val s2 = w2.atStore(A, "walmart", 100.0, buy = true, price = 89.99, stock = false)
            w2.engine.send(Engine.Cmd.StoreSeen(A, "walmart", 89.99)); w2.runFor(60_000L)
            val wordAlone = s2.places == 0 && w2.amz.storeOpens.size == 1 && w2.row(A, "walmart").st == "out" && w2.amz.pressed.isEmpty()
            val w3 = World(); w3.batt = 80 to true; val s3 = w3.atStore(A, "walmart", 100.0, buy = true, price = 89.99)
            w3.engine.pausedFor = "you are using the browser"
            w3.engine.send(Engine.Cmd.StoreSeen(A, "walmart", 89.99)); w3.runFor(30_000L)
            val browserKept = w3.amz.storeOpens.isEmpty() && s3.places == 0
            w3.engine.pausedFor = null; w3.runFor(3 * 60_000L)
            val afterBrowser = s3.places == 1
            // this phone's own store sighting goes to the crowd with the store's name
            val sg = Crowd.sighting("aaaaaaaaaaaa", A, 89.99, 1.8e9, "Best Buy"); val sg0 = Crowd.sighting("aaaaaaaaaaaa", A, 89.99, 1.8e9); val sgBad = Crowd.sighting("aaaaaaaaaaaa", A, 89.99, 1.8e9, "Somewhere")
            val shares = sg["s"] == "Best Buy" && sg0["s"] == "Amazon" && sgBad["s"] == "Amazon" && Crowd.clean(sg, 1.8e9)?.s == "Best Buy" && w.storeSightings == listOf("$A|Walmart|89.99")
            println("    266: quiet=$quiet overNotLooked=$overNotLooked looked=$looked ($took $noLink $twice) boughtItself=$boughtItself wordAlone=$wordAlone browserKept=$browserKept afterBrowser=$afterBrowser shares=$shares")
            quiet && overNotLooked && looked && boughtItself && wordAlone && browserKept && afterBrowser && shares
        }
        t("267_your_devices_take_a_stores_one_cart_one_at_a_time_the_claim_is_made_before_anything_is_added") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to true; w.mode = "both"; w.race = true; w.raceAnswer = false      // another of your devices has claimed it
            val shop = w.atStore(A, "target", 100.0, buy = true, price = 89.99)
            w.runFor(3 * 60_000L)
            val stoodBack = shop.places == 0 && shop.cart.isEmpty() && w.amz.pressed.isEmpty() && w.raceLog == listOf("claim $A") && !w.p(A).attempted && !w.p(A).inProgress
            val w2 = World(); w2.batt = 80 to true; w2.mode = "both"; w2.race = true; w2.raceAnswer = true      // this device has it
            val s2 = w2.atStore(A, "target", 100.0, buy = true, price = 89.99)
            w2.runFor(3 * 60_000L)
            val won = s2.places == 1 && w2.raceLog == listOf("claim $A", "release $A bought")
            val w3 = World(); w3.batt = 80 to true; w3.mode = "both"; w3.race = true; w3.raceAnswer = true
            val s3 = w3.atStore(A, "target", 100.0, buy = true, price = 89.99); s3.taxRate = 0.3
            w3.runFor(3 * 60_000L)
            val freed = s3.places == 0 && w3.raceLog == listOf("claim $A", "release $A failed")   // not bought: the others are let in again at once
            val w4 = World(); w4.batt = 80 to true; w4.race = true; w4.raceAnswer = null          // the lock could not be asked (no link): this device goes on alone
            val s4 = w4.atStore(A, "target", 100.0, buy = true, price = 89.99); w4.runFor(3 * 60_000L)
            val alone = s4.places == 1 && w4.raceLog == listOf("claim $A")
            println("    267: stoodBack=$stoodBack won=$won (${w2.raceLog}) freed=$freed (${w3.raceLog}) alone=$alone")
            stoodBack && won && freed && alone
        }
        t("268_walmart_best_buy_and_gamestop_buy_now_two_sellers_in_the_cart_and_the_settings_are_kept") {
            val A = "B0TEST0001"
            // Walmart: Buy now goes straight to the checkout (no cart step)
            val w = World(); w.batt = 80 to true
            val shop = w.atStore(A, "walmart", 100.0, buy = true, price = 89.99); shop.items.values.first().buyNow = true
            w.runFor(3 * 60_000L)
            val buyNow = shop.places == 1 && w.amz.pressed.first() == "buynow" && "add" !in w.amz.pressed && w.said.storeBought == listOf("$A|Walmart|ORD-1000")
            // Target's Buy now is a pop-up, not a way to the checkout: never pressed there
            val wt = World(); wt.batt = 80 to true
            val st = wt.atStore(A, "target", 100.0, buy = true, price = 89.99); st.items.values.first().buyNow = true
            wt.runFor(3 * 60_000L)
            val targetNoBuyNow = st.places == 1 && "buynow" !in wt.amz.pressed
            // Walmart: the product is in the cart from two sellers - the one over the cap goes, the one within it is bought
            val w2 = World(); w2.batt = 80 to true
            val s2 = w2.atStore(A, "walmart", 100.0, buy = true, price = 89.99)
            s2.cart.add(mutableMapOf("title" to "Magic: The Gathering The Hobbit Collector Booster Box (12 Packs)", "sku" to "1001234567", "qty" to 1, "price" to 139.0))
            w2.runFor(3 * 60_000L)
            val twoSellers = s2.places == 1 && w2.amz.pressed.contains("removeover") && w2.store.purchases().single().price == 89.99
            // Best Buy and GameStop: the same checkout (Best Buy has no "dismiss" / "advance" steps)
            val wb = World(); wb.batt = 80 to true; val sb = wb.atStore(A, "bestbuy", 100.0, buy = true, price = 89.99); wb.runFor(3 * 60_000L)
            val wg = World(); wg.batt = 80 to true; val sg = wg.atStore(A, "gamestop", 100.0, buy = true, price = 89.99); wg.runFor(3 * 60_000L)
            val bestBuy = sb.places == 1 && "dismiss" !in wb.amz.pressed && "advance" !in wb.amz.pressed && wb.said.storeBought == listOf("$A|Best Buy|ORD-1000")
            val gameStop = sg.places == 1 && "advance" in wg.amz.pressed && wg.said.storeBought == listOf("$A|GameStop|ORD-1000")
            // in store only (it cannot be shipped): told as not in stock, never bought (store pickup is never allowed)
            val wp = World(); wp.batt = 80 to true; val sp = wp.atStore(A, "bestbuy", 100.0, buy = true, price = 89.99); sp.items.values.first().storeOnly = true; wp.runFor(12 * 60_000L)
            val storeOnly = sp.places == 0 && wp.amz.pressed.isEmpty() && wp.row(A, "bestbuy").st == "out" && wp.said.storeRestocks.isEmpty()
            // the settings: defaults, kept, and a store that is not one of the four is dropped
            val d = Settings.fromMap(emptyMap()); val dflt = d.storesWatch && !d.storesOnData && d.storeBuy.isEmpty() && d.storeSigninAt.isEmpty()
            val kept = Settings.fromMap(Settings(storesWatch = false, storesOnData = true, storeBuy = listOf("target", "walmart"), storeSigninAt = mapOf("target" to 5L)).toMap())
                .let { !it.storesWatch && it.storesOnData && it.storeBuy == listOf("target", "walmart") && it.storeSigninAt == mapOf("target" to 5L) }
            val cleaned = Settings.fromMap(mapOf("storeBuy" to listOf("target", "ebay", "target"), "storeSigninAt" to mapOf("ebay" to 5L))).let { it.storeBuy == listOf("target") && it.storeSigninAt.isEmpty() }
            println("    268: buyNow=$buyNow (${w.amz.pressed}) targetNoBuyNow=$targetNoBuyNow twoSellers=$twoSellers bestBuy=$bestBuy (${wb.amz.pressed}) gameStop=$gameStop (${wg.amz.pressed}) storeOnly=$storeOnly dflt=$dflt kept=$kept cleaned=$cleaned")
            buyNow && targetNoBuyNow && twoSellers && bestBuy && gameStop && storeOnly && dflt && kept && cleaned
        }
        t("269_paid_links_and_the_support_page_are_off_until_the_release_home_switches_them_on_and_never_amazons") {
            val tg = "https://www.target.com/p/the-hobbit/-/A-1001234567"; val wm = "https://www.walmart.com/ip/The-Hobbit/20238910984?classType=REGULAR#reviews"
            val tcg = "https://www.tcgplayer.com/product/654321"; val amz = "https://www.amazon.com/dp/B0GXC89N66"
            // no file, a broken file, another version of it, every store "off": nothing changes on any link, nothing is shown
            val offs = listOf(null, "", "{", "[]", """{"v":2,"paid":{"target":{"on":true,"params":"x=1"}}}""",
                """{"v":1,"paid":{"target":{"on":false,"wrap":"https://goto.target.com/c/1/2/3?u="},"walmart":{"params":"affp1=abc"}},"support":{"on":false,"url":"https://example.org/support"}}""")
            val allOff = offs.all { j -> val c = Extras.parse(j); listOf(tg, wm, tcg, amz).all { Extras.paidLink(it, c) == (it to false) } && c.supportUrl == "" && c.codes.isEmpty() && c.merchUrl == "" && c.shops.isEmpty() }
            // switched on: the partner network's address with the store page behind it, or a tag on the store page's own address
            val on = Extras.parse("""{"v":1,"paid":{"target":{"on":true,"wrap":"https://goto.target.com/c/1/2/3?u="},"walmart":{"on":true,"params":"affp1=abc&wmlspartner=xyz"},
                "tcgplayer":{"on":true,"params":"partner=RSTLK&utm_source=RSTLK"},"amazon":{"on":true,"params":"tag=nope-20"},"ebay":{"on":true,"params":"x=1"},
                "bestbuy":{"on":true,"wrap":"http://plain.example/?u="},"gamestop":{"on":true,"params":"bad value"}},
                "support":{"on":true,"url":"https://example.org/support","play":false,"codes":["${Extras.codeMark("RSTK-THANK-YOU-0001")}","not-a-mark"]},
                "merch":{"on":true,"url":"https://example.org/shop"},"shops":[{"on":true,"name":"Card Kingdom","url":"https://www.cardkingdom.com/"},{"on":false,"name":"Off","url":"https://x.example/"}]}""")
            val wrapped = Extras.paidLink(tg, on) == ("https://goto.target.com/c/1/2/3?u=" + java.net.URLEncoder.encode(tg, "UTF-8") to true)
            val tagged = Extras.paidLink(wm, on) == ("https://www.walmart.com/ip/The-Hobbit/20238910984?classType=REGULAR&affp1=abc&wmlspartner=xyz#reviews" to true) &&
                Extras.paidLink(tcg, on) == ("$tcg?partner=RSTLK&utm_source=RSTLK" to true) &&
                Extras.paidLink("$tcg?partner=RSTLK&utm_source=RSTLK", on).second == false          // (already tagged: left as it is)
            // never Amazon's, never a site that is not one of the stores, never by a rule that is not a safe https address / tag
            val never = Extras.paidLink(amz, on) == (amz to false) && Extras.paidLink("https://www.ebay.com/itm/1", on).second == false &&
                Extras.paidLink("https://www.bestbuy.com/site/x/6686925.p?skuId=6686925", on).second == false && Extras.paidLink("https://www.gamestop.com/products/x/20036547.html", on).second == false &&
                Extras.paidLink("https://www.target.com.evil.com/p/x", on).second == false && Extras.paidLink("http://www.target.com/p/x", on).second == false
            // the support page, the thank-you code (a star - nothing else), what waits for later
            val support = on.supportUrl == "https://example.org/support" && !on.supportInPlay && on.codes.size == 1 &&
                Extras.supporter("RSTK-THANK-YOU-0001", on) && Extras.supporter(" rstk thank you 0001 ", on) && !Extras.supporter("RSTK-THANK-YOU-0002", on) && !Extras.supporter("", on) && !Extras.supporter("short", on) &&
                !Extras.supporter("RSTK-THANK-YOU-0001", Extras.Cfg())
            val later = on.merchUrl == "https://example.org/shop" && on.shops.map { it.name } == listOf("Card Kingdom")
            val kept = Settings.fromMap(Settings(supporterCode = "RSTK-THANK-YOU-0001").toMap()).supporterCode == "RSTK-THANK-YOU-0001" && Settings.fromMap(emptyMap()).supporterCode == ""
            // the file as it is in the release home today: everything off
            val shipped = try { java.io.File(System.getProperty("rk.links") ?: "/nonexistent").readText() } catch (e: Exception) { null }
            val shippedOff = shipped == null || Extras.parse(shipped).let { c -> c.paid.isEmpty() && c.supportUrl == "" && c.codes.isEmpty() && c.merchUrl == "" && c.shops.isEmpty() }
            println("    269: allOff=$allOff wrapped=$wrapped tagged=$tagged never=$never support=$support later=$later kept=$kept shipped file read=${shipped != null} off=$shippedOff")
            allOff && wrapped && tagged && never && support && later && kept && shippedOff
        }
        t("270_a_purchase_keeps_its_store_on_the_bought_screen_for_linked_devices_and_in_saved_data") {
            // 1.1.11: a purchase at another store was shown under "Amazon" with "In your Amazon orders" (the store was a fixed word)
            val t0 = 1_800_000_000_000L
            val amazonOk = Purchase(t0, "B0A", "Box A", 10.0, "111-1", true)
            val amazonNot = Purchase(t0 + 1, "B0B", "Box B", 11.0, "111-2", false)
            val amazonUnclear = Purchase(t0 + 2, "B0C", "Box C", 12.0, null, false, "unclear - check Amazon")
            val targetOk = Purchase(t0 + 3, "B0D", "Box D", 13.0, "9001", true, "", store = "Target")
            val targetNoNumber = Purchase(t0 + 4, "B0E", "Box E", 14.0, null, false, "Target confirmed the order - its number was not shown", store = "Target")
            val bbUnclear = Purchase(t0 + 5, "B0F", "Box F", 15.0, null, false, "Unclear - check your Best Buy orders", store = "Best Buy")
            val gsBare = Purchase(t0 + 6, "B0G", "Box G", 16.0, null, false, "", store = "GameStop")
            val all = listOf(amazonOk, amazonNot, amazonUnclear, targetOk, targetNoNumber, bbUnclear, gsBare)
            val mine = Buys.mine(all, "my phone")
            val stores = mine.map { it.store } == listOf("Amazon", "Amazon", "Amazon", "Target", "Target", "Best Buy", "GameStop")
            val marks = mine.map { Buys.mark(it) } == listOf(
                "In your Amazon orders" to true, "Not found in your orders - check Amazon" to false, "unclear - check Amazon" to false,
                "Order confirmed by Target" to true, "Target confirmed the order - its number was not shown" to false,
                "Unclear - check your Best Buy orders" to false, "Check your GameStop orders" to false)
            // another device's purchase has no mark (its order list is not this device's to look into)
            // (1.1.12: a linked device's purchase says whether the store confirmed it - when that device sends it; an older one's list has no mark)
            val others = Buys.fromLink(Buys.clean(Buys.post(all)), "PC").all { b -> Buys.mark(b)?.let { it.second == b.verified && (if (b.verified == true) it.first == "Confirmed by ${b.store}" else it.first.startsWith("Not confirmed by ${b.store}")) } == true } &&
                Buys.fromLink(Buys.clean(listOf(mapOf("t" to 1.8e9, "s" to "Walmart", "n" to "x", "p" to 5.0))), "PC").all { Buys.mark(it) == null }
            // what the linked devices get: the store's own name, and it comes back as that store
            val sent = Buys.post(all).associate { it["a"] to it["s"] }
            val posted = sent == mapOf("B0A" to "Amazon", "B0B" to "Amazon", "B0C" to "Amazon", "B0D" to "Target", "B0E" to "Target", "B0F" to "Best Buy", "B0G" to "GameStop")
            val heard = Buys.fromLink(Buys.clean(Buys.post(all)), "Phone 2").associate { it.asin to it.store } == sent.mapKeys { it.key as String }.mapValues { it.value as String }
            // saved data: the store survives a save and a load; a purchase saved before 1.1.11 (no store) is Amazon's; nonsense is not kept
            val round = all.map { Purchase.fromMap(MiniJson.obj(MiniJson.write(it.toMap()))!!) } == all
            val old = Purchase.fromMap(mapOf("at" to t0, "asin" to "B0A", "name" to "Box A", "price" to 10.0, "order" to "111-1", "verified" to true, "note" to ""))
            val oldIsAmazon = old == amazonOk && old.store == "Amazon"
            val blank = Purchase.fromMap(mapOf("at" to t0, "asin" to "B0A", "name" to "Box A", "store" to "   ")).store == "Amazon" &&
                Purchase.fromMap(mapOf("at" to t0, "asin" to "B0A", "name" to "Box A", "store" to "x".repeat(90))).store.length == 20
            // the same purchase heard from two devices is still shown once, and two stores' purchases of one product are two
            val twice = Buys.all(listOf(Buys.mine(listOf(targetOk), "my phone"), Buys.fromLink(Buys.clean(Buys.post(listOf(targetOk))), "PC"))).size == 1
            val twoStores = Buys.all(listOf(Buys.mine(listOf(targetOk, targetOk.copy(store = "Amazon", order = "111-9")), "my phone"))).size == 2
            println("    270: stores=$stores marks=$marks others=$others posted=$posted heard=$heard round=$round oldIsAmazon=$oldIsAmazon blank=$blank twice=$twice twoStores=$twoStores")
            stores && marks && others && posted && heard && round && oldIsAmazon && blank && twice && twoStores
        }
        t("273_the_same_product_rule_against_the_real_page_names_and_every_store_link_of_the_central_list") {
            // 1.1.11: the rule that says "this page is this product" was written from stand-in pages. These are the real ones: the page
            // names the owner's PC read at the stores (its reports of 2026-11-28..30) and every store link the central list carries.
            val T = Stores.byKey("target")!!; val W = Stores.byKey("walmart")!!; val B = Stores.byKey("bestbuy")!!; val G = Stores.byKey("gamestop")!!
            fun prod(name: String, kind: String, set: String) = Product(id = "x$name", asin = "B0" + Math.abs(name.hashCode()).toString().padStart(8, '0').take(8), name = name, kind = kind, set = set, tokens = Tokens.fromTitle(name), cap = 100.0)
            val hobbitAmazon = "Magic: The Gathering | The Hobbit Collector Booster Box | 12 Packs + 1 Foil Box Topper Card | Collectible Trading Card Game"
            val tgHobbit = "https://www.target.com/p/magic-the-gathering-the-hobbit-collector-booster-display/-/A-1012055683"
            val bbBundle = "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7"
            val bbPack = "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-collector-booster/JJ8VP7ZY5J"
            val gsCapenna = "https://www.gamestop.com/toys-games/trading-cards/products/wizards-of-the-coast-magic-the-gathering-streets-of-new-capenna-collector-booster-box/341937.html"
            val hobbit = prod("The Hobbit Collector Booster Box", "box", "The Hobbit")
            val stBundle = prod("Star Trek Beam Me Up Bundle", "bundle", "Star Trek"); val stPack = prod("Star Trek Collector Booster", "pack", "Star Trek")
            val capenna = prod("Streets of New Capenna Collector Booster Box", "box", "Streets of New Capenna")
            val byHand = prod(hobbitAmazon, "box", "")                               // (added by hand: it carries Amazon's long name)
            // (what, product, store, link, the page's name, the page's number, is it the product)
            val rows = listOf(
                listOf("Target Hobbit - real", hobbit, T, tgHobbit, "Magic The Gathering | The Hobbit Collector Booster Display : Target", "1012055683", true),
                listOf("Target Hobbit, kind not known - real", hobbit.copy(kind = "other"), T, tgHobbit, "Magic The Gathering | The Hobbit Collector Booster Display : Target", "1012055683", true),
                listOf("Best Buy Star Trek bundle - real", stBundle, B, bbBundle, "Wizards of The Coast - Magic: The Gathering Star Trek Beam Me Up Bundle", "6686939", true),
                listOf("Best Buy Star Trek single booster - real", stPack, B, bbPack, "Wizards of The Coast - Magic: The Gathering Star Trek Collector Booster", "6686925", true),
                listOf("GameStop New Capenna - real", capenna, G, gsCapenna, "Wizards of the Coast Magic: The Gathering Streets of New Capenna Collector Booster Box | GameStop", "341937", true),
                listOf("Target Hobbit, added by hand", byHand, T, tgHobbit, "Magic The Gathering | The Hobbit Collector Booster Display : Target", "1012055683", true),
                listOf("Target Hobbit, added by hand, the page's number not read", byHand, T, tgHobbit, "Magic The Gathering | The Hobbit Collector Booster Display : Target", null, true),
                listOf("Best Buy Hobbit, added by hand (no number in Best Buy's link)", byHand, B, "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-the-hobbit-collector-booster-box-12-packs/JJ8VP7KQJ9",
                    "Wizards of The Coast - Magic: The Gathering The Hobbit Collector Booster Box (12 Packs)", "6686111", true),
                listOf("Walmart Star Trek booster", stPack, W, "https://www.walmart.com/ip/MTG-STAR-TREK-COLLECTOR-BOOSTER-OMEGA/21055869180?conditionGroupCode=4&classType=REGULAR&from=/search", "MTG STAR TREK COLLECTOR BOOSTER OMEGA", "21055869180", true),
                listOf("GameStop's own spelling: Collecter", prod("FINAL FANTASY Collector Booster Box", "box", "Final Fantasy"), G, "https://www.gamestop.com/toys-games/trading-cards/products/magic-the-gathering-final-fantasy-collecter-booster-box/420330.html",
                    "Magic: The Gathering FINAL FANTASY Collecter Booster Box | GameStop", "420330", true),
                listOf("GameStop's name for the Star Trek bundle (no set in it)", stBundle, G, "https://www.gamestop.com/toys-games/trading-cards/products/magic-the-gathering-beam-me-up-bundle-box/448100.html",
                    "Magic: The Gathering Beam Me Up Bundle Box | GameStop", "448100", true),
                // not the product
                listOf("Target 'Product not found' - real (the dead Lorwyn Eclipsed link)", prod("Lorwyn Eclipsed Collector Booster Box", "box", "Lorwyn Eclipsed"), T, "https://www.target.com/p/-/A-1008962948", "Product not found", null, false),
                listOf("the same with the number kept", prod("Lorwyn Eclipsed Collector Booster Box", "box", "Lorwyn Eclipsed"), T, "https://www.target.com/p/-/A-1008962948", "Product not found : Target", "1008962948", false),
                listOf("the Hobbit box page for the Star Trek bundle", stBundle, T, tgHobbit, "Magic The Gathering | The Hobbit Collector Booster Display : Target", "1012055683", false),
                listOf("the bundle's page for the single booster (Best Buy: no number to go by)", stPack, B, bbPack, "Wizards of The Coast - Magic: The Gathering Star Trek Beam Me Up Bundle", "6686939", false),
                listOf("the single booster's page for the bundle", stBundle, B, bbBundle, "Wizards of The Coast - Magic: The Gathering Star Trek Collector Booster", "6686925", false),
                listOf("the Play Booster box for the Collector box", hobbit, G, "https://www.gamestop.com/x/446252.html", "Magic: The Gathering The Hobbit Play Booster Box | GameStop", "446252", false),
                listOf("another set's box, another number", hobbit, G, "https://www.gamestop.com/x/446252.html", "Wizards of the Coast Magic: The Gathering Streets of New Capenna Collector Booster Box | GameStop", "341937", false),
                listOf("another set's box under the link's own number", hobbit, G, "https://www.gamestop.com/x/446252.html", "Wizards of the Coast Magic: The Gathering Streets of New Capenna Collector Booster Box | GameStop", "446252", false),
                listOf("the box for the single booster", stPack, W, "https://www.walmart.com/ip/x/21055869180", "Magic: The Gathering Star Trek Collector Booster Box - 12 Packs", "21055869180", false),
                listOf("a store's front page", hobbit, W, "https://www.walmart.com/ip/seort/20238910984", "Walmart.com | Save Money. Live Better", null, false),
                listOf("the bundle for a box added by hand (Best Buy)", byHand, B, "https://www.bestbuy.com/product/x/JJ8VP7KQJ9", "Wizards of The Coast - Magic: The Gathering The Hobbit Bundle", "6686112", false))
            val wrongRows = rows.filter { r -> (Stores.identityProblem(r[1] as Product, r[2] as Stores.S, r[3] as String, r[4] as String, r[5] as String?) == "") != (r[6] as Boolean) }.map { it[0] }
            // a page that carries the whole name of ANOTHER product of your list is that product's ("Modern Horizons 3" does not say
            // which booster - its Play Booster Box sibling's page must not pass for it; "Dominaria" alone is not Dominaria United)
            val mh3 = prod("Modern Horizons 3", "box", "Modern Horizons 3"); val mh3Play = prod("Modern Horizons 3 Play Booster Box", "other", "Modern Horizons 3")
            val du = prod("Dominaria United Collector Booster Box", "box", "Dominaria United"); val dr = prod("Dominaria Remastered Collector Booster Box", "box", "Dominaria Remastered")
            val mine = listOf(mh3, mh3Play, du, dr, hobbit, stPack, stBundle)
            val u = "https://www.walmart.com/ip/x/123456789"
            val siblings = Stores.identityProblem(mh3, W, u, "Magic: The Gathering Modern Horizons 3 Play Booster Box - 36 Packs", "123456789", mine).contains("another product of your list") &&
                Stores.identityProblem(mh3, W, u, "Magic: The Gathering Modern Horizons 3 Collector Booster Display", "123456789", mine) == "" &&     // (its own page - and "display" is not "play")
                Stores.identityProblem(mh3Play, W, u, "Magic: The Gathering Modern Horizons 3 Play Booster Box - 36 Packs", "123456789", mine) == "" &&
                Stores.identityProblem(du, W, u, "Magic: The Gathering Dominaria Remastered Collector Booster Box", "123456789", mine) != "" &&
                Stores.identityProblem(du, W, u, "Magic: The Gathering Dominaria Remastered Collector Booster Box", "123456789") != "" &&      // (also without the sibling in your list: the set's name is asked whole)
                Stores.identityProblem(du, W, u, "Magic: The Gathering Dominaria United Collector Booster Box", "123456789", mine) == "" &&
                Stores.identityProblem(stPack, W, u, "Magic: The Gathering Star Trek Collector Booster", "123456789", mine) == ""              // (the box of the same name is no "other product" for the pack)
            // the links' own numbers, in every shape the central list has them (Best Buy's newest links carry none)
            val nums = Stores.sku(B, "https://www.bestbuy.com/site/x/6506749.p?skuId=6506749") == "6506749" && Stores.sku(B, bbPack) == null &&
                Stores.sku(B, "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-tarkir-dragonstorm-collector-booster-box-12-packs/JJ8VP7HV5S/sku/6617571") == "6617571" &&
                Stores.sku(T, "https://www.target.com/p/-/A-1008962948") == "1008962948" && Stores.sku(T, tgHobbit) == "1012055683" &&
                Stores.sku(W, "https://www.walmart.com/ip/seort/20238910984") == "20238910984" && Stores.sku(G, gsCapenna) == "341937"
            // every store link of the central list as it is shipped: the store is known, each product's own page (its name as the
            // link spells it) is taken, and every other product's page at that store is refused - even under this link's own number
            val catText = listOf(System.getProperty("rk.links")?.let { java.io.File(it).parentFile }, java.io.File("../../mobile"), java.io.File("../mobile"), java.io.File("mobile"))
                .firstNotNullOfOrNull { d -> try { d?.let { java.io.File(it, "catalog.json") }?.takeIf { it.isFile }?.readText() } catch (e: Exception) { null } }
            var own = 0; var ownBad = ArrayList<String>(); var cross = 0; var crossBad = ArrayList<String>(); var unknown = 0; var links = 0
            if (catText != null) {
                val items = (MiniJson.obj(catText)?.get("products")).asList().mapNotNull { it.asMap() }
                class L(val p: Product, val s: Stores.S, val url: String, val title: String)
                val all = ArrayList<L>()
                for (m in items) {
                    val name = m["n"].asStr() ?: ""
                    val p = Product(id = m["a"].asStr() ?: "", asin = m["a"].asStr() ?: "", name = name, kind = m["k"].asStr() ?: "other", set = m["gs"].asStr() ?: "", tokens = Tokens.fromTitle(name), cap = 100.0)
                    for (o in m["sx"].asList().mapNotNull { it.asMap() }) {
                        val url = o["u"].asStr() ?: continue
                        links++
                        val st = Stores.ofUrl(url); if (st == null) { unknown++; continue }
                        all.add(L(p, st, url, (Regex("/(?:site|product|p|ip|products)/([^/?#]+)").find(url)?.groupValues?.get(1) ?: "").replace("-", " ").trim()))
                    }
                }
                val everyone = all.map { it.p }.distinctBy { it.asin }
                for (l in all) {
                    if (l.title.length < 12) continue                    // (a link without words: /p/-/A-123, /ip/seort/123)
                    val num = Stores.sku(l.s, l.url)
                    own++; Stores.identityProblem(l.p, l.s, l.url, l.title, num, everyone).takeIf { it != "" }?.let { ownBad.add("${l.p.name} at ${l.s.name}: $it") }
                    for (o in all) {
                        if (o.s.key != l.s.key || o.p.asin == l.p.asin || o.title.length < 12) continue
                        cross++; if (Stores.identityProblem(l.p, l.s, l.url, o.title, num, everyone) == "") crossBad.add("${l.p.name} <- ${o.title}")
                    }
                }
            }
            val catalogOk = catText == null || (links >= 60 && unknown == 0 && own >= 50 && ownBad.isEmpty() && cross >= 1000 && crossBad.isEmpty())
            println("    273: real rows wrong=$wrongRows siblings=$siblings nums=$nums | central list: " + (if (catText == null) "NOT READ here" else "$links links, unknown store $unknown, own pages $own (refused ${ownBad.take(3)}), other products' pages $cross (taken ${crossBad.take(3)})"))
            wrongRows.isEmpty() && siblings && nums && catalogOk
        }
        t("274_a_product_set_to_buy_that_is_shown_in_stock_at_a_store_is_looked_at_there_at_once") {
            // (the owner's phone, 2026-12-03: the PC was stopped, the Gift Bundle stood "in stock at Walmart" on the phone, Buy was set -
            //  and the phone did not go there: on mobile data and on battery a store page is opened only every 20 minutes, in turn)
            val A = "B0TEST0001"
            fun world(buy: Boolean = true, storeOn: Boolean = true, stock: Boolean = true, pcw: Boolean = false): Pair<World, FakeShop> {
                val w = World(); w.net = "mobile"; w.batt = 80 to false; w.pcw = pcw
                return w to w.atStore(A, "walmart", 100.0, buy = buy, price = 89.99, stock = stock, storeOn = storeOn)
            }
            fun shown(w: World, st: String, price: Double?) = w.store.update(w.p(A).id) { Stores.seen(it, "walmart", st, price, w.clock.t) }
            val (w, shop) = world(); shown(w, "in", 89.99); w.runFor(45_000L)
            val bought = shop.places == 1 && w.p(A).purchased
            // ... also while the linked PC is watching (the PC tells, this device buys)
            val (wp, sp) = world(pcw = true); shown(wp, "in", 89.99); wp.runFor(45_000L)
            val withPc = sp.places == 1
            // nothing by this rule: not set to Buy / buying at that store is off here / shown over the cap / shown sold out
            val (w1, s1) = world(buy = false); shown(w1, "in", 89.99); w1.runFor(5 * 60_000L)
            val (w2, s2) = world(storeOn = false); shown(w2, "in", 89.99); w2.runFor(5 * 60_000L)
            val (w3, s3) = world(); shown(w3, "in", 150.0); w3.runFor(5 * 60_000L)
            val (w4, s4) = world(); shown(w4, "out", null); w4.runFor(5 * 60_000L)
            val notThese = listOf(w1, w2, w3, w4).all { it.amz.storeOpens.isEmpty() } && listOf(s1, s2, s3, s4).all { it.places == 0 }
            // the store says sold out when this device looks: ONE look for that reading - it is not opened again and again
            val (w5, s5) = world(stock = false); shown(w5, "in", 89.99); w5.runFor(10 * 60_000L)
            val once = w5.amz.storeOpens.size == 1 && s5.places == 0 && w5.row(A, "walmart").st == "out"
            // a NEW reading that shows it in stock again is a new reason
            s5.items.values.forEach { it.stock = true }; w5.clock.t += 61_000L; shown(w5, "in", 89.99); w5.runFor(45_000L)
            val again = w5.amz.storeOpens.size > 1 && s5.places == 1 && w5.p(A).purchased
            // set to Buy AFTER it was shown in stock (the re-arm of 2026-12-03): the look comes when Buy is set
            val (w6, s6) = world(buy = false); shown(w6, "in", 89.99); w6.runFor(3 * 60_000L)
            val waited = w6.amz.storeOpens.isEmpty()
            w6.store.update(w6.p(A).id) { it.copy(buy = true) }; w6.runFor(45_000L)
            val rearmed = waited && s6.places == 1
            println("    274: bought=$bought withPc=$withPc notThese=$notThese once=$once (${w5.amz.storeOpens.size}) again=$again rearmed=$rearmed")
            bought && withPc && notThese && once && again && rearmed
        }
        t("275_at_a_first_link_both_lists_are_joined_the_lower_cap_and_buy_only_where_both_had_it") {
            val w = World()
            fun add(a: String, cap: Double, buy: Boolean, watch: Boolean = true) = w.store.add(Product(id = "id$a", asin = a, name = "Product $a", cap = cap, buy = buy, watch = watch, kind = "box"))
            add("B0TEST0001", 455.0, true); add("B0TEST0002", 350.0, false); add("B0TEST0003", 90.0, true); add("B0TEST0004", 0.0, false, watch = false); add("B0TEST0005", 100.0, false)
            val posts = ArrayList<String>(); val inbox = ArrayList<String>()
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = inbox.joinToString("\n")
            }
            val l = Link(w.store, net) { w.clock.t }
            l.connect(code)
            fun item(a: String, c: Double, b: Boolean, wt: Boolean, t: Double, nc: Boolean = false) =
                linkedMapOf<String, Any?>("a" to a, "n" to "Product $a", "c" to c, "b" to b, "w" to wt, "k" to "box", "t" to t, "g" to false, "ba" to 0.0).also { if (nc) it["nc"] = true }
            fun desk(items: List<Map<String, Any?>>, t: Double) {
                val o = mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to t, "amz" to true, "items" to items)
                inbox.add(MiniJson.write(mapOf("event" to "message", "id" to "m${inbox.size + 1}", "time" to t, "message" to LinkCrypto.seal(sec, MiniJson.write(o)))))
            }
            val t0 = w.clock.t / 1000.0 - 5000
            desk(listOf(item("B0TEST0001", 485.0, true, true, t0),          // the PC's cap is higher: the phone's lower one stays
                item("B0TEST0002", 300.0, true, false, t0),                 // the PC's cap is lower, Buy only there, Watch only here
                item("B0TEST0005", 100.0, false, true, t0),                 // the same on both
                item("B0TEST0006", 80.0, true, true, t0),                   // only on the PC
                item("B0TEST0007", 0.0, false, false, t0, nc = true)), t0)  // only on the PC, without a price cap
            l.cycle()
            val p1 = w.p("B0TEST0001"); val p2 = w.p("B0TEST0002")
            val lower = p1.cap == 455.0 && p2.cap == 300.0
            val buyBoth = p1.buy && !p2.buy
            val watchEither = p2.watch
            val kept = w.p("B0TEST0003").let { it.cap == 90.0 && it.buy } && w.p("B0TEST0004").cap == 0.0 && w.p("B0TEST0005").let { it.cap == 100.0 && !it.buy }
            val added = w.p("B0TEST0006").let { it.cap == 80.0 && it.buy } && w.store.products().firstOrNull { it.asin == "B0TEST0007" }?.let { it.cap == 0.0 && !it.watch && !it.buy } == true
            val told = w.store.log().count { it.contains("Linked with your PC") } == 2 &&
                w.store.log().any { it.contains("Product B0TEST0001") && it.contains("the lower of the two") && it.contains("\$455.00") && it.contains("your PC had \$485.00") } &&
                w.store.log().any { it.contains("Product B0TEST0002") && it.contains("Buy was switched off: it was on only on your PC") }
            // what this phone sends: every product of its list (the one without a cap too, marked), the joined values as its own NEW change, and "a fresh link"
            val sent = MiniJson.obj(LinkCrypto.unseal(sec, posts.last())!!)!!
            val its = sent["items"].asList().mapNotNull { it.asMap() }.associateBy { it["a"].asStr() }
            val now = w.clock.t / 1000.0
            val posted = sent["fl"] == true && its.keys.containsAll(listOf("B0TEST0001", "B0TEST0002", "B0TEST0003", "B0TEST0004", "B0TEST0005")) &&
                its["B0TEST0004"]!!.let { it["nc"] == true && it["c"].asDouble() == 0.0 && it["b"] == false && it["w"] == false } && its["B0TEST0003"]!!["nc"] == null &&
                its["B0TEST0001"]!!.let { it["c"].asDouble() == 455.0 && Math.abs((it["t"].asDouble() ?: 0.0) - now) < 5 } &&
                its["B0TEST0002"]!!.let { it["c"].asDouble() == 300.0 && it["b"] == false && it["w"] == true && Math.abs((it["t"].asDouble() ?: 0.0) - now) < 5 } &&
                its["B0TEST0003"]!!["t"].asDouble() == 1.0
            // afterwards the usual rule: the newest change wins (a cap RAISED on the PC is taken; nothing is "joined" a second time)
            w.clock.t += 120_000; val t1 = w.clock.t / 1000.0
            desk(listOf(item("B0TEST0001", 470.0, true, true, t1)), t1); l.cycle()
            val later = w.p("B0TEST0001").cap == 470.0 && w.store.log().count { it.contains("Linked with your PC") } == 2
            // a product the PC has WITHOUT a cap never takes this phone's cap away
            w.clock.t += 120_000; val t2 = w.clock.t / 1000.0
            desk(listOf(item("B0TEST0003", 0.0, false, false, t2, nc = true)), t2); l.cycle()
            val capKept = w.p("B0TEST0003").let { it.cap == 90.0 && it.buy && it.watch }
            println("    275: lower=$lower buyBoth=$buyBoth watchEither=$watchEither kept=$kept added=$added told=$told posted=$posted (${its["B0TEST0004"]}) later=$later capKept=$capKept")
            lower && buyBoth && watchEither && kept && added && told && posted && later && capKept
        }
        t("276_warnings_are_kept_until_cleared_orders_get_a_link_and_a_crossed_out_order_does_not_count") {
            val w = World(); val st = w.store
            val id1 = Warnings.add(st, "B0TEST0001", "Box", "Buy was switched off when you linked", 1_000)
            val same = Warnings.add(st, "B0TEST0001", "Box", "Buy was switched off when you linked", 2_000)       // the same words: kept once
            val id2 = Warnings.add(st, "B0TEST0002", "Bundle", "Its price cap was lowered to \$90", 3_000)
            val two = Warnings.kept(st).size == 2 && id1 == same && id1 != id2
            st.setSettings { it.copy(storeBuy = listOf("walmart")) }
            val all = Warnings.all(st) { k -> if (k == "walmart") "sign in there" else null }
            val standing = all.size == 3 && all.first().id == id2 && all.last().let { !it.clear && it.go == "stores" && it.product == "Walmart" && it.kind == Warnings.STORE && it.arg == "walmart" && it.text == "sign in there" }
            val none = Warnings.all(st) { null }.size == 2
            val cleared = Warnings.clear(st, id1) == 1 && Warnings.clear(st, "store:walmart") == 0 && Warnings.kept(st).single().id == id2
            val allGone = Warnings.clear(st, "all") == 1 && Warnings.kept(st).isEmpty() && Warnings.clear(st, "all") == 0
            st.writeFile(Warnings.FILE, "not json"); val broken = Warnings.kept(st).isEmpty() && Warnings.add(st, "A", "n", "x", 5).isNotEmpty() && Warnings.kept(st).size == 1
            fun b(store: String, order: String?, v: Boolean? = null) = Buy(1, store, "Box", 9.0, "auto", "Phone", "B0TEST0001", true, v, order = order)
            val amz = Buys.orderLink(b("Amazon", "113-1106009-6661863")).second == "https://www.amazon.com/gp/your-account/order-details?orderID=113-1106009-6661863"
            val amzNo = Buys.orderLink(b("Amazon", null)).second.endsWith("/order-history")
            val wm = Buys.orderLink(b("Walmart", "200015948450933")).second == "https://www.walmart.com/orders/200015948450933"
            val wmNo = Buys.orderLink(b("Walmart", null)).let { it.first == "Your Walmart orders" && it.second.startsWith("https://www.walmart.com/") }
            val bb = Buys.orderLink(b("Best Buy", "BBY01-806")).let { it.first == "Your Best Buy orders" && it.second.contains("bestbuy.com") }   // (never another store's page)
            val odd = Buys.orderLink(b("Walmart", "<script>")).second.startsWith("https://www.walmart.com/") && !Buys.orderLink(b("Walmart", "<script>")).second.contains("<")
            val counted = Buys.counted(listOf(b("Walmart", "1"), b("Walmart", "2", true), b("Walmart", null, false))) == 2
            println("    276: $two $standing $none $cleared $allGone $broken $amz $amzNo $wm $wmNo $bb $odd $counted")
            two && standing && none && cleared && allGone && broken && amz && amzNo && wm && wmNo && bb && odd && counted
        }
        t("277_every_label_names_who_really_buys_the_other_phone_the_pc_this_device_or_nobody") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val posts = ArrayList<String>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = posts.mapIndexed { i, b -> MiniJson.write(mapOf("event" to "message", "id" to "m$i", "time" to 1.8e9 + i, "message" to b)) }.joinToString("\n")
            }
            val wa = World(); val wb = World()
            val la = Link(wa.store, net, { mapOf("amz" to true, "av" to 50L) }) { wa.clock.t }
            val lb = Link(wb.store, net, { mapOf("amz" to true, "av" to 50L) }) { wb.clock.t }
            val alone = la.buyRole("pc", true, false) == "here"                                  // not linked: this device
            la.connect(code); lb.connect(code); la.cycle(); lb.cycle(); la.cycle(); lb.cycle()
            val (first, second) = if (la.otherPhoneBuys()) lb to la else la to lb
            // no PC was ever heard: the phone that is first buys; the second names the OTHER PHONE (until 1.1.12: "the desktop buys")
            val noPc = first.buyRole("phone", true, false) == "here" && second.buyRole("phone", true, false) == "other" && second.buyRole("pc", true, false) == "other"
            // ... and with the race to checkout on, both buy - the second is not on standby (it was labelled so, and let itself sleep)
            val race = second.buyRole("phone", true, true) == "here" && second.buyRole("both", true, true) == "here" && second.buyRole("pc", true, true) == "other"
            // the PC runs and buys: a device that leaves buying to the PC names the PC; one set to buy itself buys
            fun pc(amz: Boolean, bye: Boolean = false, hand: Boolean = false) { posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0, "amz" to amz, "bye" to bye, "hand" to hand, "lk" to true, "items" to emptyList<Any>())))); la.cycle(); lb.cycle() }
            pc(true)
            val pcBuys = first.buyRole("pc", true, false) == "pc" && first.buyRole("pc", false, false) == "pc" && first.buyRole("phone", true, false) == "here"
            // the PC was stopped (v168: every post of a stopped PC says so): never "the PC buys"
            pc(false, bye = true)
            val stopped = first.buyRole("pc", true, false) == "here" && first.buyRole("pc", false, false) == "none" && !first.desktopBuys()
            // the PC handed buying to the phones: a "pc" device names another device
            pc(false, hand = true)
            val handed = first.buyRole("pc", true, false) == "other"
            // nothing heard of the PC for 46 minutes: nobody says "the PC buys"
            pc(true); wa.clock.t += 46 * 60_000L; wb.clock.t += 46 * 60_000L
            val silent = first.buyRole("pc", true, false) == "here" && first.buyRole("pc", false, false) == "none"
            println("    277: $alone $noPc $race $pcBuys $stopped $handed $silent")
            alone && noPc && race && pcBuys && stopped && handed && silent
        }
        t("278_a_trackers_alert_goes_straight_to_the_page_with_amazon_as_the_seller_the_offers_list_alongside") {
            // the owner's phone, 2026-12-03: Trackalacker alerted, the answer came 12-34 s later. The page the checkout starts from is
            // opened at once - Amazon as the seller - while the offers list is asked on its own page at the same moment
            val w = World(); w.mode = "solo"
            val pk = FakeAmazon(w.clock).also { it.peekOn = true }
            val e = Engine(w.store, w.amz, w.said, w.clock, peekPageIn = pk)
            w.add(HOB, 485.0, true, stock = true, price = 698.0)                                   // its own page: a reseller at $698
            w.amz.pinItems[HOB] = FakeAmazon.Item(true, 455.88, "Magic: The Gathering | The Hobbit Collector Booster Box | 12")
            w.store.setSettings { it.copy(watching = true, buying = true) }
            val t0 = w.clock.t; val pages0 = w.amz.gone.size
            e.send(Engine.Cmd.Tracker(HOB, "Trackalacker", 455.88, at = t0 - 300)); e.step()
            val first = w.amz.gone.getOrNull(pages0)
            val straight = first == ListLook.pinUrl(HOB)                                           // the FIRST thing opened: Amazon as the seller
            val bought = w.said.bought.size == 1 && w.p(HOB).purchased
            val side = pk.peeks == 1 && w.amz.peeks == 0                                           // the list: asked once, on ITS page - never on the product's page
            val tx = e.alertTimesText()
            val timed = tx.contains("first action 300 ms after the alert") && tx.contains("Amazon's offers list, asked at the same moment") && tx.contains("ORDERED")
            // an alert over the cap is still not looked at; a second alert for what was ordered opens nothing
            val pages1 = w.amz.gone.size
            w.add("B0TEST0002", 50.0, true, stock = false)
            e.send(Engine.Cmd.Tracker("B0TEST0002", "Trackalacker", 99.0, at = w.clock.t)); e.step()
            val overCap = w.amz.gone.size == pages1 && pk.peeks == 1
            // not buyable on the pinned page: the ordinary page is looked at too (never worse than before), nothing is bought
            w.add("B0TEST0003", 50.0, true, stock = false); val pages2 = w.amz.gone.size
            e.send(Engine.Cmd.Tracker("B0TEST0003", "Trackalacker", 45.0, at = w.clock.t)); e.step()
            val both = w.amz.gone.drop(pages2).let { it.size == 2 && it[0] == ListLook.pinUrl("B0TEST0003") && !it[1].contains("m=ATVPDKIKX0DER") } && w.said.bought.size == 1
            // with ONE page for everything (no page of its own for the list) the way of 1.1.13 stays: the list first
            val w2 = World(); w2.mode = "solo"; w2.amz.peekOn = true
            w2.add(HOB, 485.0, true, stock = false); w2.store.setSettings { it.copy(watching = true, buying = true) }
            w2.engine.send(Engine.Cmd.Tracker(HOB, "Trackalacker", 455.88)); w2.engine.step()
            val onePage = w2.amz.peeks >= 1 && w2.engine.alertTimesText().contains("none since")
            println("    278: $straight $bought $side $timed $overCap $both $onePage | $first | ${tx.take(260)}")
            straight && bought && side && timed && overCap && both && onePage
        }
        t("279_the_quick_check_of_best_buy_and_gamestop_reads_the_pcs_own_answers") {
            // Best Buy's price blocks (stock_detect.parse_bestbuy_blocks) and GameStop's tiles (sweep.parse_gamestop_tiles) - the same
            // answers the PC's readers take, read the same way
            val bb = """[{"sku":{"skuId":"6612345","buttonState":{"buttonState":"ADD_TO_CART","purchasable":true},"price":{"currentPrice":299.99}}},
                {"sku":{"skuId":"6612346","buttonState":{"buttonState":"SOLD_OUT","purchasable":false},"price":{"currentPrice":54.99}}},
                {"sku":{"skuId":"6612347","price":{"currentPrice":19.99}}},
                {"sku":{"skuId":6612348,"buttonState":{"buttonState":"Pre-Order","purchasable":true},"price":{"salePrice":"$1,099.50"}}},
                {"sku":{"skuId":"6612349","buttonState":{"buttonState":"ADD_TO_CART","purchasable":false}}}]"""
            val r = StoreLight.read("bestbuy", bb)
            val bbOk = r["6612345"] == StoreLight.Seen("in", 299.99) && r["6612346"]?.state == "out" && r["6612347"]?.state == "none" && r["6612347"]?.price == 19.99 &&
                r["6612348"] == StoreLight.Seen("in", 1099.5) && r["6612349"]?.state == "out"
            val gs = """{"productsJSON":{"20012345":{"id":"20012345","name":"The Hobbit Collector Booster Box","availability":{"available":true,"readyToOrder":true},"price":{"sale":"455.88","base":"499.99"}},
                "20012346":{"id":"11998877","constructorItemId":"X9","name":"Star Trek Bundle","availability":{"available":true,"readyToOrder":false},"price":{"base":"$99.99"}},
                "20012347":{"name":"No availability at all","price":{}},
                "20012348":{"name":"A pre-order","availability":{"available":true,"preorder":true},"price":{"sale":"","base":59.99}}}}"""
            val g = StoreLight.read("gamestop", gs)
            val gsOk = g["20012345"] == StoreLight.Seen("in", 455.88, "The Hobbit Collector Booster Box") && g["20012346"]?.state == "out" && g["11998877"]?.state == "out" && g["X9"]?.price == 99.99 &&
                g["20012347"]?.state == "out" && g["20012348"]?.let { it.state == "in" && it.price == 59.99 } == true
            val verdicts = StoreLight.verdict(r["6612345"], 300.0) == "in" && StoreLight.verdict(r["6612345"], 250.0) == "over" && StoreLight.verdict(r["6612346"], 300.0) == "out" &&
                StoreLight.verdict(null, 300.0) == "none" && StoreLight.verdict(r["6612347"], 300.0) == "none" && StoreLight.verdict(g["20012345"], 0.0) == "in"
            // what is not such an answer reads as nothing (the page look then stays in charge) - adversarial
            val junk = listOf(null, "", "<html>Access Denied</html>", "{", "[]", "{}", "{\"productsJSON\":\"x\"}", "null", "[1,2,3]").all { StoreLight.read("bestbuy", it).isEmpty() && StoreLight.read("gamestop", it).isEmpty() } &&
                StoreLight.read("walmart", bb).isEmpty()
            val bbS = Stores.byKey("bestbuy")!!; val gsS = Stores.byKey("gamestop")!!
            val urls = StoreLight.url(bbS, listOf("6612345", "6612346", "6612345")) == "https://www.bestbuy.com/api/3.0/priceBlocks?skus=6612345,6612346" &&
                // (1.1.15: GameStop's request is the PC's own, letter for letter - the numbers joined by an encoded comma)
                StoreLight.url(gsS, listOf("20012345", "446252")) == "https://www.gamestop.com/on/demandware.store/Sites-gamestop-us-Site/default/Tile-GetProductsJSON?data=20012345%2C446252&useTileImage=false" &&
                StoreLight.url(bbS, listOf("x'y", "<s>")) == null && StoreLight.url(Stores.byKey("walmart")!!, listOf("123456")) == null &&
                StoreLight.id(bbS, "https://www.bestbuy.com/site/x/6612345.p?skuId=6612345") == "6612345" && StoreLight.id(gsS, "https://www.gamestop.com/toys-games/trading-cards/products/x/20012345.html") == "20012345" &&
                StoreLight.supports("bestbuy") && StoreLight.supports("gamestop") && StoreLight.supports("target") && !StoreLight.supports("walmart")
            println("    279: $bbOk $gsOk $verdicts $junk $urls | $r | $g")
            bbOk && gsOk && verdicts && junk && urls
        }
        t("280_search_new_products_signed_in_and_a_removed_device") {
            val w = World(); val st = w.store
            fun pr(a: String, n: String, set: String, year: String, watch: Boolean) = st.add(Product(id = "id$a", asin = a, name = n, set = set, year = year, watch = watch))
            pr("B0GXC89N66", "The Hobbit Collector Booster Box", "The Hobbit", "2026", true); pr("B0GWS8DC8C", "The Hobbit Gift Bundle", "The Hobbit", "2026", false)
            pr("B0H6H8KS14", "Star Trek Beam Me Up Bundle", "Star Trek", "2026", true); pr("B09M8WPGK1", "Kamigawa: Neon Dynasty Collector Booster Box", "Kamigawa: Neon Dynasty", "2022", false)
            fun f(q: String, m: Int = 6) = Search.find(st.products(), q, m).map { it.asin }
            val search = f("hob") == listOf("B0GXC89N66", "B0GWS8DC8C") && f("BOX hobbit") == listOf("B0GXC89N66") && f("2022") == listOf("B09M8WPGK1") && f("b0h6h") == listOf("B0H6H8KS14") &&
                f("bundle").toSet() == setOf("B0GWS8DC8C", "B0H6H8KS14") && f("bundle")[0] == "B0H6H8KS14" && f("").isEmpty() && f("   ").isEmpty() && f("zzz").isEmpty() && f("o", 2).size == 2 &&
                f("<script>'\"").isEmpty() && f("star trek beam")[0] == "B0H6H8KS14"
            // --- new products of the central list
            fun list(vararg a: Pair<String, String>) = MiniJson.write(mapOf("products" to a.map { mapOf("a" to it.first, "n" to it.second, "k" to "box", "gy" to "2027", "gs" to "New Set") }))
            val l1 = list("B0AAAAAAA1" to "Old One Collector Booster Box", "B0GXC89N66" to "The Hobbit Collector Booster Box")
            val firstRead = Catalog.news(l1, st).isEmpty() && Catalog.offered(st).isEmpty()                 // the first reading only takes note
            val l2 = list("B0AAAAAAA1" to "Old One Collector Booster Box", "B0GXC89N66" to "The Hobbit Collector Booster Box", "B0BBBBBBB1" to "New Set Collector Booster Box", "B0BBBBBBB2" to "New Set Bundle")
            val offer = Catalog.news(l2, st).map { it.asin } == listOf("B0BBBBBBB1", "B0BBBBBBB2") && Catalog.news(l2, st).size == 2          // read again: the same offer, not doubled
            val bad = Catalog.news("junk", st).size == 2 && Catalog.news(null, st).size == 2 && Catalog.news("{\"products\":[]}", st).size == 2    // a list that cannot be read changes nothing
            val n0 = st.products().size
            val added = Catalog.addOffered(st, setOf("B0BBBBBBB1")) == 1 && st.products().size == n0 + 1 &&
                st.products().first { it.asin == "B0BBBBBBB1" }.let { it.cap == 0.0 && !it.watch && !it.buy && it.set == "New Set" } && Catalog.offered(st).isEmpty()
            val notAgain = Catalog.news(l2, st).isEmpty()                                                   // what you were offered is not offered again
            val l3 = list("B0BBBBBBB1" to "x", "B0CCCCCCC1" to "Another New Box")
            val grew = Catalog.news(l3, st).map { it.asin } == listOf("B0CCCCCCC1")
            Catalog.dismiss(st)
            val notNow = Catalog.offered(st).isEmpty() && Catalog.news(l3, st).isEmpty() && Catalog.addOffered(st, null) == 0
            // --- "Signed in" at a store: only what the app saw
            val wm = Stores.byKey("walmart")!!
            val none = !Stores.signed(st, "walmart", 0L)
            val stayed = Stores.noteBrowser(st, wm.signin, wm.signin, 1_000L) == null && !Stores.signed(st, "walmart", 0L)                       // left on the sign-in page: not signed in
            val notSignin = Stores.noteBrowser(st, "https://www.walmart.com/ip/x/123", "https://www.walmart.com/", 1_000L) == null               // a product page was opened: says nothing
            val elsewhere = Stores.noteBrowser(st, wm.signin, "https://www.target.com/", 1_000L) == null && Stores.noteBrowser(st, wm.signin, null, 1_000L) == null
            val signed = Stores.noteBrowser(st, wm.signin, "https://www.walmart.com/", 2_000L) == "walmart" && Stores.signed(st, "walmart", 0L) && !Stores.signed(st, "target", 0L)
            val askedAgain = !Stores.signed(st, "walmart", 3_000L)                                          // Walmart asked for a sign-in after that: "Sign in" again
            Stores.unsign(st, "walmart"); val unsigned = !Stores.signed(st, "walmart", 0L)
            println("    280: $search | $firstRead $offer $bad $added $notAgain $grew $notNow | $none $stayed $notSignin $elsewhere $signed $askedAgain $unsigned")
            search && firstRead && offer && bad && added && notAgain && grew && notNow && none && stayed && notSignin && elsewhere && signed && askedAgain && unsigned
        }
        t("281_a_phone_removes_a_linked_device_and_leaves_out_what_the_pc_removed") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val posts = ArrayList<String>(); val go = ArrayList<String>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { if (url.endsWith("-go")) go.add(body) else posts.add(body); return 200 }
                override fun get(url: String): String = posts.mapIndexed { i, b -> MiniJson.write(mapOf("event" to "message", "id" to "m$i", "time" to 1.8e9 + i, "message" to b)) }.joinToString("\n")
            }
            val wa = World(); val wb = World(); val wc = World()
            val la = Link(wa.store, net, { mapOf("amz" to true, "av" to 51L) }) { wa.clock.t }
            val lb = Link(wb.store, net, { mapOf("amz" to true, "av" to 51L) }) { wb.clock.t }
            val lc = Link(wc.store, net, { mapOf("amz" to true, "av" to 51L) }) { wc.clock.t }
            la.connect(code); lb.connect(code); lc.connect(code)
            repeat(2) { la.cycle(); lb.cycle(); lc.cycle() }
            val three = la.otherPhones() == 2 && la.devices("A").count { !it.me && !it.pc } == 2
            val other = la.devices("A").first { !it.me && !it.pc }.id
            val wasBuyer = listOf(la, lb, lc).count { it.otherPhoneBuys() } == 2                              // two stand behind the first
            val removed = la.removeDevice(other) && la.otherPhones() == 1 && la.devices("A").none { it.id == other }
            val told = go.isNotEmpty() && MiniJson.obj(LinkCrypto.unseal(sec, go.last()) ?: "")?.get("rmd") == other      // your PC is asked to remove it too
            la.cycle(); lb.cycle(); lc.cycle(); la.cycle()
            val stays = la.otherPhones() == 1 && la.devices("A").none { it.id == other }                    // it posts again: still left out here
            val notMe = !la.removeDevice(la.devices("A").first { it.me }.id) && !la.removeDevice("")
            // 1.1.17 (the owner's phones, 2026-12-09: a device removed "over a week ago" still stood in the list and could not be
            // removed): its beat on the relay brought it back. A removed device stays out - whatever is still heard of it
            la.takePresence(listOf(LinkCrypto.seal(sec, MiniJson.write(mapOf("d" to other, "r" to "phone", "nm" to "Old phone", "vn" to "1.1.10", "rl" to 1))) to wa.clock.t / 1000.0))
            val notBack = la.devices("A").none { it.id == other } && la.devices("A").size == 2
            // ... and the THIRD device leaves it out by itself (no PC on this link): the removal travels with the remover's post
            val third = if (lb.devices("B").first { it.me }.id == other) lc else lb
            val byItself = third.devices("T").none { it.id == other } && third.otherPhones() == 1
            third.takePresence(listOf(LinkCrypto.seal(sec, MiniJson.write(mapOf("d" to other, "r" to "phone", "nm" to "Old phone", "vn" to "1.1.10", "rl" to 1))) to wa.clock.t / 1000.0))
            val notBack3 = third.devices("T").none { it.id == other }
            // the PC's own "removed" list: left out on a phone that removed nothing itself
            val gone = third.devices("T").first { !it.me && !it.pc }.id
            posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-pc", "r" to "desktop", "at" to wb.clock.t / 1000.0, "amz" to true, "lk" to true, "gone" to listOf(gone), "items" to emptyList<Any>()))))
            third.cycle()
            val pcGone = third.devices("T").none { it.id == gone } && third.otherPhones() == 0
            // 1.1.17: a phone starts a link itself - no PC; another phone joins with its code (what the QR picture holds)
            val posts2 = ArrayList<String>()
            val net2 = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { if (!url.endsWith("-go")) posts2.add(body); return 200 }
                override fun get(url: String): String = posts2.mapIndexed { i, b2 -> MiniJson.write(mapOf("event" to "message", "id" to "m$i", "time" to 1.8e9 + i, "message" to b2)) }.joinToString("\n")
            }
            val wd = World(); val we = World()
            wd.add("B0TEST0001", 50.0, false, stock = false)
            val ld = Link(wd.store, net2, { mapOf("amz" to true, "av" to 54L) }) { wd.clock.t }
            val le = Link(we.store, net2, { mapOf("amz" to true, "av" to 54L) }) { we.clock.t }
            val none0 = ld.myCode() == null
            val started = ld.startOwn() == null && ld.linked()
            val code2 = ld.myCode()
            val joined = code2 != null && LinkCrypto.parse(code2) != null && le.connect(code2) == null
            repeat(2) { ld.cycle(); le.cycle() }
            val own = none0 && started && joined && ld.otherPhones() == 1 && le.otherPhones() == 1 && le.devices("E").none { it.pc } &&
                we.store.products().any { it.asin == "B0TEST0001" }                                 // the first phone's product arrived on the second
            println("    281: $three $wasBuyer $removed $told $stays $notMe notBack=$notBack byItself=$byItself notBack3=$notBack3 $pcGone own=$own")
            three && removed && told && stays && notMe && notBack && byItself && notBack3 && pcGone && own
        }
        t("282_the_quick_check_keeps_the_store_pages_shut_until_it_shows_stock_then_the_page_decides_and_buys") {
            val A = "B0TEST0001"; val sku = "6612345"
            fun bb(state: String, price: Double) = """[{"sku":{"skuId":"$sku","buttonState":{"buttonState":"$state","purchasable":${state == "ADD_TO_CART"}},"price":{"currentPrice":$price}}}]"""
            val w = World(); w.batt = 80 to true
            val shop = w.atStore(A, "bestbuy", 100.0, buy = true, price = 89.99, stock = false, sku = sku)
            var answer: Pair<Int, String>? = 200 to bb("SOLD_OUT", 89.99)
            w.amz.fetch = { base, url -> if (base == "https://www.bestbuy.com/robots.txt" && url.contains("priceBlocks?skus=$sku")) answer else 404 to "" }
            w.runFor(31 * 60_000L)
            // sold out by the quick check: asked often, its PAGE never opened, the reading written down
            val shut = w.amz.fetched.size >= 30 && w.amz.storeOpens.isEmpty() && w.row(A, "bestbuy").let { it.st == "out" && it.price == 89.99 } && shop.places == 0
            val pace = w.amz.fetched.map { it.second }.zipWithNext().all { (a, b) -> b - a >= Engine.STORE_LIGHT_MS - 2_000 }
            val shown = w.amz.faces.contains("tablet")                                                // the store is shown what the device is
            // it comes in stock: the next quick check sends the PAGE look there at once - and only the page buys
            shop.items.values.forEach { it.stock = true }; answer = 200 to bb("ADD_TO_CART", 89.99)
            val t0 = w.clock.t
            w.runFor(3 * 60_000L)
            val opened = w.amz.storeOpens.firstOrNull()?.second
            val quick = opened != null && opened - t0 <= Engine.STORE_LIGHT_MS + 5_000
            val bought = shop.places == 1 && w.p(A).purchased && w.store.log().any { it.contains("quick check shows it in stock") }
            // the quick check says "in stock" but the page does not (the page decides): looked at once for it, nothing bought
            val w2 = World(); w2.batt = 80 to true
            val shop2 = w2.atStore(A, "bestbuy", 100.0, buy = true, price = 89.99, stock = false, sku = sku)
            w2.amz.fetch = { _, _ -> 200 to bb("ADD_TO_CART", 89.99) }
            w2.runFor(20 * 60_000L)
            val pageDecides = shop2.places == 0 && !w2.p(A).purchased && w2.amz.storeOpens.size in 1..3      // (once at once; then only at the usual 10-minute turn)
            // over the cap by the quick check: its page is not opened for that
            val w3 = World(); w3.batt = 80 to true
            w3.atStore(A, "bestbuy", 100.0, buy = true, price = 149.99, stock = true, sku = sku)
            w3.amz.fetch = { _, _ -> 200 to bb("ADD_TO_CART", 149.99) }
            w3.runFor(20 * 60_000L)
            val over = w3.amz.storeOpens.isEmpty() && w3.row(A, "bestbuy").st == "over"
            // the quick check cannot be read (the store refuses it): after 3 tries the page looks carry on as before - nothing is lost
            val w4 = World(); w4.batt = 80 to true
            val shop4 = w4.atStore(A, "bestbuy", 100.0, buy = true, price = 89.99, sku = sku)
            w4.amz.fetch = { _, _ -> 200 to "<html>not the store's data</html>" }
            w4.runFor(12 * 60_000L)
            val unreadable = w4.amz.fetched.size == Engine.LIGHT_FAILS && shop4.places == 1 && w4.p(A).purchased && w4.engine.storeLightText().contains("RESTING")
            // 1.1.15: the store REFUSES it (403 / 429 / 435): not asked again and again - ONE try, then its pages as before for 2 hours
            val w6 = World(); w6.batt = 80 to true
            val shop6 = w6.atStore(A, "bestbuy", 100.0, buy = true, price = 89.99, sku = sku)
            w6.amz.fetch = { _, _ -> 435 to "" }
            w6.runFor(100 * 60_000L)
            val refusedOnce = w6.amz.fetched.size == 1 && shop6.places == 1 && w6.p(A).purchased && w6.store.log().any { it.contains("refuses its quick check for this browser right now (it answered 435)") }
            w6.runFor(30 * 60_000L)
            val fallback = unreadable && refusedOnce && w6.amz.fetched.size == 2                    // ... asked again after the 2 hours
            // Target and Walmart have no quick check: never asked
            val w5 = World(); w5.batt = 80 to true; w5.atStore(A, "target", 100.0, false, storeOn = false); w5.amz.fetch = { _, _ -> 200 to "{}" }; w5.runFor(15 * 60_000L)
            val noOthers = w5.amz.fetched.isEmpty() && w5.amz.storeOpens.isNotEmpty()
            println("    282: $shut $pace $shown $quick $bought $pageDecides $over $fallback $noOthers | asked ${w.amz.fetched.size} opened ${w.amz.storeOpens.size} / ${w2.amz.storeOpens.size} / ${w4.amz.fetched.size} | ${w.engine.storeLightText().take(200)}")
            shut && pace && shown && quick && bought && pageDecides && over && fallback && noOthers
        }
        t("283_a_stores_check_you_cleared_is_gone_back_for_at_once_and_its_message_opens_the_page") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to true
            val shop = w.atStore(A, "walmart", 100.0, buy = true, price = 84.94)
            shop.check = "Walmart shows a human / security check"
            w.runFor(3 * 60_000L)
            val stopped = shop.places == 0 && !w.p(A).purchased && w.engine.storeNote("walmart") != null
            val opens0 = w.amz.storeOpens.size
            // you pass the check in the app's browser (a page of its own) and close it: the engine is told the store was opened
            shop.check = null
            val t0 = w.clock.t
            w.engine.send(Engine.Cmd.StoreOpened("walmart")); w.engine.step()
            val atOnce = w.amz.storeOpens.size > opens0 && w.amz.storeOpens[opens0].second - t0 <= 1_000
            val bought = shop.places == 1 && w.p(A).purchased && w.store.log().any { it.contains("was opened by you - looking there again now") }
            // while you have a store open in the app's browser, its pages are left alone - the others are not
            val w2 = World(); w2.batt = 80 to true
            w2.atStore(A, "walmart", 100.0, false, storeOn = false)
            w2.engine.userAt = "walmart"; w2.runFor(25 * 60_000L)
            val paused = w2.amz.storeOpens.isEmpty()
            w2.engine.userAt = null; w2.runFor(15 * 60_000L)
            val resumed = w2.amz.storeOpens.isNotEmpty()
            // the message about the check opens the very page (the product's page at that store), not just the app
            val deep = w.said.needAt.any { it.startsWith("Walmart wants to check it's you -> https://www.walmart.com/ip/") }
            println("    283: $stopped $atOnce $bought $paused $resumed $deep | ${w.said.needAt.takeLast(2)}")
            stopped && atOnce && bought && paused && resumed && deep
        }
        t("272_the_round_through_the_stores_keeps_to_a_data_budget_measured_on_the_pages_themselves") {
            // 1.1.11: a store page every 30 s while charging was a guess about what such a page costs ("1 to 3 MB") - 120 to 360 MB an
            // hour by that same guess, against the app's own alarm at 60. The cost is measured at each look, and the usual round spends
            // at most 15 MB an hour on store pages while charging on Wi-Fi, 6 on battery, 3 on mobile data.
            val A = "B0TEST00"
            fun world(pageBytes: Long, minutes: Int, f: (World) -> Unit = {}): World {
                val w = World(); w.batt = 80 to true; w.amz.storePageBytes = pageBytes
                for (i in 1..6) w.atStore("$A%02d".format(i), listOf("target", "walmart", "bestbuy")[i % 3], 100.0, false, stock = false, storeOn = false, sku = "10012345%02d".format(i))
                f(w); w.runFor(minutes * 60_000L); return w }
            fun gaps(w: World) = w.amz.storeOpens.map { it.second }.zipWithNext().map { (a, b) -> b - a }
            fun mbPerHour(w: World, minutes: Int) = w.amz.rx / 1_048_576.0 / (minutes / 60.0)
            // light pages (100 KB): the floor decides - a page every 30 s at the most, each link every 10 minutes: 6 links = 36 an hour
            val light = world(100_000L, 60)
            val lightOk = light.amz.storeOpens.size in 30..37 && gaps(light).all { it >= Engine.STORE_GAP_MS } && mbPerHour(light, 60) < 4.0
            // heavy pages (2 million bytes = 1.9 MB): the budget decides - 15 MB an hour = a page every 7.6 minutes, whatever is due
            val heavy = world(2_000_000L, 120)
            val g = gaps(heavy)
            val heavyOk = g.drop(1).all { it >= 7 * 60_000L + 30_000L } && mbPerHour(heavy, 120) <= 15.0 + 2.0 && heavy.amz.storeOpens.size in 13..17
            // ... on battery 6 MB an hour (a page every 19 minutes), on mobile data - only if you allowed it - 3 (every 38 minutes)
            val bat = world(2_000_000L, 180) { it.batt = 80 to false }
            val batOk = gaps(bat).drop(1).all { it >= 19 * 60_000L } && mbPerHour(bat, 180) <= 6.0 + 1.0 && bat.amz.storeOpens.size in 8..10
            val cell = world(2_000_000L, 240) { w -> w.net = "mobile"; w.batt = 80 to false; w.store.setSettings { it.copy(storesOnData = true) } }
            val cellOk = gaps(cell).drop(1).all { it >= 38 * 60_000L } && mbPerHour(cell, 240) <= 3.0 + 0.6 && cell.amz.storeOpens.size in 5..7
            // the first page is not held back by the guess for longer than the guess says (1 MB: 4 minutes while charging), and the
            // measured size takes over from the second page on
            val first = heavy.amz.storeOpens.first().second - heavy.amz.storeOpens.first().second == 0L && g.first() >= 7 * 60_000L
            // pages that get lighter (the browser has the store's scripts by then): the round speeds up by itself
            val w2 = World(); w2.batt = 80 to true; w2.amz.storePageBytes = 3_000_000L
            for (i in 1..6) w2.atStore("$A%02d".format(i), "target", 100.0, false, stock = false, storeOn = false, sku = "10012345%02d".format(i))
            w2.runFor(40 * 60_000L); val slow = w2.amz.storeOpens.size
            w2.amz.storePageBytes = 150_000L; w2.runFor(60 * 60_000L)
            val faster = slow in 3..5 && w2.amz.storeOpens.size - slow >= 20
            // a reported restock is looked at at once, budget or not (and the look after it waits for the budget again)
            val w3 = world(2_000_000L, 9)
            val n0 = w3.amz.storeOpens.size
            w3.engine.send(Engine.Cmd.StoreSeen("${A}03", "target", 80.0)); w3.runFor(20_000L)
            val atOnce = n0 == 2 && w3.amz.storeOpens.size == 3
            w3.runFor(6 * 60_000L); val held = w3.amz.storeOpens.size == 3
            // the few pages go first to what this device could BUY there: a product set to Buy at a store you switched on comes
            // round three times as often as one it can only tell you about - and nothing is left out
            val w4 = World(); w4.batt = 80 to true; w4.amz.storePageBytes = 2_000_000L
            for (i in 1..2) w4.atStore("$A%02d".format(i), "target", 100.0, true, stock = false, storeOn = true, sku = "10012345%02d".format(i))
            for (i in 3..6) w4.atStore("$A%02d".format(i), "walmart", 100.0, false, stock = false, storeOn = false, sku = "10012345%02d".format(i))
            w4.runFor(10 * 60 * 60_000L)
            val per = w4.amz.storeOpens.groupingBy { it.first.substringAfterLast("10012345").take(2) }.eachCount()
            val buyLinks = listOf("01", "02").map { per[it] ?: 0 }; val tellLinks = listOf("03", "04", "05", "06").map { per[it] ?: 0 }
            val weighted = buyLinks.min() >= 2 * tellLinks.max() && tellLinks.min() >= 4 && w4.amz.storeOpens.size in 70..85
            // the report says what a page costs here and what follows from it
            val txt = heavy.engine.storesText()
            val said = txt.contains("a store page costs about 1953 KB here (measured over ${heavy.amz.storeOpens.size} looks)") && txt.contains("at most 15 / 6 / 3 MB an hour") &&
                txt.contains("a page at most every 457 s / 1144 s / 2288 s")
            val guess = World().engine.storesText().contains("a store page costs about 976 KB here (not measured yet - a guess)")
            println("    272: light=$lightOk (${light.amz.storeOpens.size} pages, ${"%.1f".format(mbPerHour(light, 60))} MB/h) heavy=$heavyOk (${heavy.amz.storeOpens.size} pages, ${"%.1f".format(mbPerHour(heavy, 120))} MB/h, gaps ${g.take(4).map { it / 1000 }}) " +
                "battery=$batOk (${bat.amz.storeOpens.size}, ${"%.1f".format(mbPerHour(bat, 180))} MB/h) mobile=$cellOk (${cell.amz.storeOpens.size}, ${"%.1f".format(mbPerHour(cell, 240))} MB/h) first=$first faster=$faster ($slow then ${w2.amz.storeOpens.size - slow}) " +
                "atOnce=$atOnce ($n0 -> ${w3.amz.storeOpens.size}) held=$held weighted=$weighted (to buy $buyLinks, to tell $tellLinks) said=$said guess=$guess | ${txt.take(420)}")
            lightOk && heavyOk && batOk && cellOk && first && faster && atOnce && held && weighted && said && guess
        }
        t("271_activity_folds_a_store_restock_into_one_entry_that_names_the_store") {
            // 1.1.11: the other stores' lines ("in stock at Target at ...", "CHECKOUT at Target started", "not bought at Target - ...")
            // were not known to the Activity screen: the entry did not name the store, and the checkout and its end stood as raw lines
            val N = "Magic: The Gathering | The Hobbit Collector Booster Box"
            val raw = listOf(
                // 1. bought at Target (the same product is in stock at Amazon over the cap meanwhile - its own entry)
                "11-30 09:00:00  $N: in stock at Target at \$89.99 - buying it there now.",
                "11-30 09:00:01  $N: CHECKOUT at Target started (\$89.99, cap \$100.00)",
                "11-30 09:00:02    Target checkout step: opening the product page",
                "11-30 09:00:03  $N: in stock at \$140.00 - you were sent a message.",
                "11-30 09:00:09  $N: BOUGHT at Target for \$89.99 - order 102030000000.",
                "11-30 09:00:09  $N: 1 of 2 bought - the next order follows (Buy 2).",
                // 2. Walmart: not switched on -> only told
                "11-30 10:00:00  Nauctis Bundle: in stock at Walmart at \$54.97 (another Restalker spotted it first) - you were sent a message (Walmart is not switched on for buying on this device - Settings, Other stores).",
                // 3. Best Buy: two tries, then sold out
                "11-30 11:00:00  Star Trek Box: in stock at Best Buy at \$399.99 - buying it there now.",
                "11-30 11:00:01  Star Trek Box: CHECKOUT at Best Buy started (\$399.99, cap \$410.00)",
                "11-30 11:00:20  Star Trek Box: not bought at Best Buy - the cart did not show it - looked at again in 30 s",
                "11-30 11:00:51  Star Trek Box: CHECKOUT at Best Buy started (\$399.99, cap \$410.00)",
                "11-30 11:01:10  Star Trek Box: not bought at Best Buy - Best Buy says it is sold out",
                // 4. GameStop: the order's answer never came
                "11-30 12:00:00  Avatar Box: in stock at GameStop - buying it there now.",
                "11-30 12:00:01  Avatar Box: CHECKOUT at GameStop started (cap \$300.00)",
                "11-30 12:01:40  ! Avatar Box: order at GameStop unclear - Place order was pressed and GameStop did not answer. Not bought again (press Re-arm after checking your GameStop orders).",
                // 5. the PC buys there
                "11-30 13:00:00  Final Fantasy Box: in stock at Target at \$149.99 - your PC buys at Target (this device only tells you).",
                // 6. no message could be shown (at Amazon and at a store)
                "11-30 14:00:00  Edge Box: in stock at \$70.00 - NO message could be shown: notifications are switched off for Restalker in the phone's settings",
                "11-30 14:30:00  Edge Box: in stock at Target at \$71.00 - NO message could be shown: notifications are switched off for Restalker in the phone's settings",
                // 7. a store's robot check (no product's entry)
                "11-30 15:00:00  ! Target: Target shows a human / security check. Restalker never answers it - Target's pages rest 30 min on this device.",
                // 8. a checkout line alone (the app was started in between)
                "11-30 16:00:00  Lorwyn Box: CHECKOUT at Walmart started (\$120.00, cap \$130.00)",
                "11-30 16:00:30  Lorwyn Box: BOUGHT at Walmart for \$120.00 (Walmart's page confirmed the order; its number was not shown).")
            val kept = raw.filter { ActivityLog.important(it) }
            val ev = ActivityLog.events(kept)
            val txt = ev.map { "${it.time} ${it.product} | ${it.text} | ${it.tone}" }
            txt.forEach { println("    $it") }
            val want = listOf(
                "16:00 Lorwyn Box | In stock at Walmart \$120.00 → checkout → bought at \$120.00 | 1",
                "15:00  | Target: Target shows a human / security check. Restalker never answers it - Target's pages rest 30 min on this device | -1",
                "14:30 Edge Box | In stock at Target \$71.00 → no message could be shown (notifications are switched off for Restalker in the phone's settings) | 0",
                "14:00 Edge Box | In stock \$70.00 → no message could be shown (notifications are switched off for Restalker in the phone's settings) | 0",
                "13:00 Final Fantasy Box | In stock at Target \$149.99 → another of your devices buys it | 0",
                "12:00 Avatar Box | Checkout at GameStop → order unclear - check your GameStop orders | -1",
                "11:00 Star Trek Box | In stock at Best Buy \$399.99 → checkout (2 tries) → missed (sold out) | -1",
                "10:00 Nauctis Bundle | In stock at Walmart \$54.97 (another Restalker spotted it) → you were sent a message | 0",
                "09:00 $N | In stock \$140.00 → you were sent a message | 0",
                "09:00 $N | In stock at Target \$89.99 → checkout → bought at \$89.99 · order 102030000000 · 1 of 2 bought - the next order follows (Buy 2) | 1")
            val same = txt == want
            if (!same) want.zip(txt + List(maxOf(0, want.size - txt.size)) { "(missing)" }).filter { it.first != it.second }.forEach { println("      WANT ${it.first}\n      GOT  ${it.second}") }
            // the step lines are not entries; the unclear order is one entry, not two
            val noSteps = kept.none { it.contains("checkout step") } && ev.none { it.text.contains("checkout step") }
            // Amazon's own lines read as before (172 and 173 check that too): a name with "at" in it is not taken for a store
            val amazon = ActivityLog.events(listOf("11-30 09:00:00  Cards at Target Field Box: in stock at \$10.00 - you were sent a message.")).map { "${it.product} | ${it.text}" } ==
                listOf("Cards at Target Field Box | In stock \$10.00 → you were sent a message")
            // a checkout that started without a price read: the cap is not shown as the price (at Amazon neither)
            val noCapAsPrice = ActivityLog.events(listOf("11-30 09:00:00  X Box: CHECKOUT started (cap \$300.00)", "11-30 09:00:30  X Box: not bought - the page did not answer",
                "11-30 10:00:00  Y Box: CHECKOUT at Target started (cap \$50.00)", "11-30 10:00:30  Y Box: not bought at Target - the page did not answer")).map { it.text } ==
                listOf("Checkout at Target → not bought (the page did not answer)", "Checkout → not bought (the page did not answer)")
            println("    271: same=$same (${txt.size} entries) noSteps=$noSteps amazon=$amazon noCapAsPrice=$noCapAsPrice")
            same && noSteps && amazon && noCapAsPrice
        }
        t("254_an_offer_over_your_cap_is_told_to_the_crowd_once_per_price_a_buyable_one_at_every_change") {
            // 1.1.11: a reseller's standing offer over the cap (the list cannot be read for one look in between) is the same offer, not news
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add("B0TEST0001", 50.0, false, stock = false); w.add("B0TEST0002", 50.0, false, stock = false)
            w.runFor(40_000L)
            w.amz.lists["B0TEST0001"] = offers(Triple("Card Shop", 79.99, true)); w.runFor(4 * 60_000L)
            val first = w.sightings.count { it.first == "B0TEST0001" }
            w.amz.lists.remove("B0TEST0001"); w.runFor(4 * 60_000L)                              // (gone for a few looks ...)
            w.amz.lists["B0TEST0001"] = offers(Triple("Card Shop", 79.99, true)); w.runFor(4 * 60_000L)   // (... and there again at the same price)
            val again = w.sightings.count { it.first == "B0TEST0001" }
            w.amz.lists.remove("B0TEST0001"); w.runFor(4 * 60_000L)
            w.amz.lists["B0TEST0001"] = offers(Triple("Card Shop", 74.99, true)); w.runFor(4 * 60_000L)   // (another price: that is news)
            val newPrice = w.sightings.count { it.first == "B0TEST0001" }
            w.amz.lists.remove("B0TEST0001"); w.runFor(Engine.OVER_SAME_MS + 60_000L)
            w.amz.lists["B0TEST0001"] = offers(Triple("Card Shop", 74.99, true)); w.runFor(4 * 60_000L)   // (the same price more than 6 hours later: told again)
            val later = w.sightings.count { it.first == "B0TEST0001" }
            // an offer AT or UNDER the cap is told at every change, as before
            w.amz.lists["B0TEST0002"] = offers(Triple("Amazon.com", 45.0, true)); w.runFor(4 * 60_000L)
            val buy1 = w.sightings.count { it.first == "B0TEST0002" }
            w.amz.lists.remove("B0TEST0002"); w.runFor(6 * 60_000L)
            w.amz.lists["B0TEST0002"] = offers(Triple("Amazon.com", 45.0, true)); w.runFor(4 * 60_000L)
            val buy2 = w.sightings.count { it.first == "B0TEST0002" }
            println("    254: first=$first again=$again newPrice=$newPrice later=$later buy1=$buy1 buy2=$buy2")
            first == 1 && again == 1 && newPrice == 2 && later == 3 && buy1 == 1 && buy2 == 2    // (while it stays in the list: once; gone and back: once more)
        }
        t("255_charging_on_wifi_this_device_looks_at_its_full_pace_whatever_the_pc_or_the_other_devices_do") {
            fun world(): World { val w = World(); w.amz.peekOn = true; listOf("B0TEST0001", "B0TEST0002").forEach { w.add(it, 50.0, false, stock = false) }; return w }
            val slow = world(); slow.mode = "both"; slow.desk = true; slow.pcw = true; slow.batt = 80 to false; slow.runFor(31 * 60_000L)
            val unplugged = slow.amz.asks.size in 6..8                                             // the PC is watching, not charging: every 10 minutes, as before
            val full = world(); full.mode = "both"; full.desk = true; full.pcw = true; full.batt = 80 to true; full.runFor(31 * 60_000L)
            val charging = full.amz.asks.size in 36..46 && full.engine.fullPace                    // charging on Wi-Fi: every 90 s per product (2 products, 31 minutes)
            val saidFull = full.said.last.contains("full pace (charging on Wi-Fi)")
            val cell = world(); cell.mode = "both"; cell.desk = true; cell.pcw = true; cell.batt = 80 to true; cell.net = "mobile"; cell.runFor(31 * 60_000L)
            val mobileData = cell.amz.asks.size in 6..8 && !cell.engine.fullPace                   // charging but on mobile data: the saving pace (the data plan)
            val sb = world(); sb.mode = "pc"; sb.desk = true; sb.batt = 80 to true; sb.runFor(31 * 60_000L)
            val standby = sb.amz.asks.size in 36..46 && sb.said.last.contains("stands by and watches at full pace")   // "PC only": it still does not buy, but it watches at full pace
            val low = world(); low.mode = "solo"; low.batt = 20 to true; low.runFor(31 * 60_000L)
            val lowCharging = low.amz.asks.size in 36..46                                          // a low battery that is charging was never slowed
            println("    255: unplugged=${slow.amz.asks.size} charging=${full.amz.asks.size} said=$saidFull mobile=${cell.amz.asks.size} standby=${sb.amz.asks.size} '${sb.said.last.take(90)}' low=${low.amz.asks.size}")
            unplugged && charging && saidFull && mobileData && standby && lowCharging
        }
        t("249_the_safeguards_hold_with_the_light_look_pc_watching_battery_stand_by_wifi_only") {
            fun world(): World { val w = World(); w.amz.peekOn = true; listOf("B0TEST0001", "B0TEST0002").forEach { w.add(it, 50.0, false, stock = false) }; return w }
            val pc = world(); pc.mode = "both"; pc.desk = true; pc.pcw = true; pc.runFor(31 * 60_000L)
            val withPc = pc.amz.asks.size in 6..8                                                  // the PC is watching: this phone looks every 10 minutes, as before
            val bat = world(); bat.mode = "solo"; bat.batt = 20 to false; bat.runFor(31 * 60_000L)
            val low = bat.amz.asks.size in 4..6                                                    // battery at 25 % or less: every 15 minutes
            val sb = world(); sb.mode = "pc"; sb.desk = true; sb.runFor(61 * 60_000L)
            val standby = sb.amz.asks.size in 4..6                                                 // the PC buys: a backup look every 30 minutes
            val wf = world(); wf.mode = "solo"; wf.net = "mobile"; wf.store.setSettings { it.copy(wifiOnly = true) }; wf.runFor(10 * 60_000L)
            val wifi = wf.amz.asks.isEmpty()
            val off = world(); off.mode = "solo"; off.store.setSettings { it.copy(watching = false) }; off.engine.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 40.0)); off.runFor(5 * 60_000L)
            val notWatching = off.amz.asks.isEmpty()                                               // watching off: nothing is asked, also not for an alert
            println("    249: withPc=${pc.amz.asks.size} low=${bat.amz.asks.size} standby=${sb.amz.asks.size} wifi=$wifi off=$notWatching")
            withPc && low && standby && wifi && notWatching
        }
        t("250_trackalackers_own_words_are_understood_and_a_chat_is_not_an_alert") {
            val hob = Product(id = "h", asin = HOB, name = "Magic: The Gathering | The Hobbit Collector Booster Box | 12", cap = 485.0, watch = true)
            val pack = Product(id = "k", asin = "B0GXC8PACK", name = "Magic: The Gathering | The Hobbit Collector Booster | 1 Pack", cap = 40.0, watch = true)
            val st = Product(id = "s", asin = "B0H6H2VXJB", name = "Magic: The Gathering | Star Trek Collector Booster Box", cap = 400.0, watch = true)
            val ps = listOf(hob, pack, st)
            val amz = "IN STOCK at Amazon!\nMagic: The Gathering - The Hobbit Collector Booster Box in stock for \$455.88 (MSRP) • Affiliate"
            val h1 = TrackerMatch.match(amz, ps)
            val box = h1.map { it.product.id } == listOf("h") && h1[0].amazon
            val walmart = TrackerMatch.match("IN STOCK at Walmart!\nMagic the Gathering Star Trek Collector Booster Box in stock for \$399.99 (Under MSRP) • Affiliate", ps).isEmpty()
            val tcg = TrackerMatch.match("IN STOCK at TcgPlayer!\nMagic: The Gathering The Hobbit Collector Booster Pack in stock for \$49.99 (Above MSRP) • Affiliate", ps).isEmpty()
            val alert = TrackerMatch.looksLikeAlert(amz) && TrackerMatch.looksLikeAlert("Restock! https://www.amazon.com/dp/B0GXC89N66") && TrackerMatch.looksLikeAlert("Hobbit box available now")
            val chat = !TrackerMatch.looksLikeAlert("did you get the Hobbit Collector Booster Box for your birthday?") && !TrackerMatch.looksLikeAlert("www.trackalacker.com | This site has been updated in the background.")
            println("    250: $box $walmart $tcg $alert $chat ${h1.map { it.product.id }}")
            box && walmart && tcg && alert && chat
        }
        // ------------------------------------------------------------------ 1.1.10: the PC is off -> the phones take over at once; the check-up look; where the time goes
        t("251_the_relay_says_the_pcs_program_stopped_and_the_phone_takes_over_90_seconds_later") {
            val code = LinkCrypto.make(); val (_, sec) = LinkCrypto.parse(code)!!
            val posts = ArrayList<String>()
            val times = ArrayList<Long>()
            val net = object : LinkNet {
                override fun post(url: String, body: String, asFile: Boolean): Int { posts.add(body); return 200 }
                override fun get(url: String): String = posts.mapIndexed { i, b -> MiniJson.write(mapOf("event" to "message", "id" to "m$i", "time" to (times.getOrNull(i) ?: (1_800_000_000L + i)), "message" to b)) }.joinToString("\n")
            }
            val wa = World(); val la = Link(wa.store, net, { mapOf("amz" to true, "nm" to "Phone", "vn" to "1.1.10") }) { wa.clock.t }
            la.connect(code)
            fun post() = run { while (times.size < posts.size) times.add(1_800_000_000L + times.size); times.add(wa.clock.t / 1000) }.let { posts.add(LinkCrypto.seal(sec, MiniJson.write(mapOf("v" to 1, "d" to "d-x", "r" to "desktop", "at" to wa.clock.t / 1000.0, "amz" to true, "lk" to true, "items" to emptyList<Any>())))) }
            post(); la.cycle()
            fun who(d: String, r: String) = LinkCrypto.seal(sec, MiniJson.write(mapOf("d" to d, "r" to r, "nm" to "x", "vn" to "v162")))
            fun line(on: Boolean, d: String = "d-x", r: String = "desktop") = mapOf("w" to who(d, r), "on" to on, "at" to wa.clock.t)
            val buys0 = la.desktopBuys()                                                         // the PC posted a moment ago: it buys
            // a PC that was never seen holding a line open: "not connected" says nothing about it
            la.linesAlive(); la.takeLines(listOf(line(false))); wa.clock.t += 5 * 60_000L; la.linesAlive()
            val neverSeen = la.desktopBuys() && !la.pcOffNow()
            la.takeLines(listOf(line(true)))                                                     // now it is seen connected
            val on = la.desktopBuys() && !la.pcOffNow() && la.pcDown().since == null
            la.takeLines(listOf(line(false)), event = true)                                      // the relay: its line closed (the program stopped)
            wa.clock.t += 60_000L; la.linesAlive()
            val grace = la.desktopBuys() && !la.pcOffNow()                                       // 60 s: it may just be reconnecting - nothing changes
            wa.clock.t += 31_000L; la.linesAlive()
            val off = !la.desktopBuys() && la.pcOffNow() && la.pcDown().let { it.linked && it.since != null && it.lineClosed }   // 91 s: the phone buys
            val told = PcSilence.decide(true, la.pcDown().since, false, 0, wa.clock.t)
            wa.clock.t += 15 * 60_000L; la.linesAlive()
            val toldLater = PcSilence.decide(true, la.pcDown().since, false, 0, wa.clock.t)      // ... and you are told once it has lasted 15 minutes
            la.takeLines(listOf(line(true)), event = true); post(); la.cycle()                   // it is back
            val back = la.desktopBuys() && !la.pcOffNow() && la.pcDown().since == null
            // a bounce: closed and open again within the grace -> never off
            la.takeLines(listOf(line(false)), event = true); wa.clock.t += 20_000L; la.linesAlive(); la.takeLines(listOf(line(true)), event = true); wa.clock.t += 120_000L; la.linesAlive()
            val bounce = la.desktopBuys()
            // 1.1.13: this phone's own line drops while the PC is OFF (said by the relay, longer than the grace): the PC stays off -
            // until it is heard again (a newer post of its)
            la.takeLines(listOf(line(false)), event = true); wa.clock.t += 200_000L; la.linesAlive()
            val offAgain = la.pcOffNow()
            la.linesUnknown()
            val kept = la.pcOffNow() && !la.desktopBuys() && la.pcDown().since != null
            wa.clock.t += 20 * 60_000L
            val keptLater = la.pcOffNow() && !la.desktopBuys() && la.buyRole("pc", true, false) == "here" && la.buyRole("pc", false, false) == "none"
            wa.clock.t += 5_000L; post(); la.cycle()                                             // the PC posts again: heard - it is up
            val unknown = kept && keptLater && !la.pcOffNow() && la.desktopBuys() && la.pcDown().since == null && la.buyRole("pc", true, false) == "pc" && la.buyRole("phone", true, false) == "here"
            // ... and what the relay said goes stale by itself when this phone's line is not heard on (no linesAlive)
            la.takeLines(listOf(line(true)), event = true); la.takeLines(listOf(line(false)), event = true); wa.clock.t += 200_000L
            val stale = !la.pcOffNow()
            // another phone of yours going off, or words sealed with someone else's key: nothing about the PC
            la.linesAlive(); la.takeLines(listOf(line(true)), event = true)
            la.takeLines(listOf(line(false, "p-tab", "phone"), mapOf("w" to LinkCrypto.seal(ByteArray(32) { 7 }, MiniJson.write(mapOf("d" to "d-x", "r" to "desktop"))), "on" to false), mapOf("w" to who("d-x", "desktop"))), event = true)
            wa.clock.t += 100_000L; la.linesAlive()
            val others = !la.pcOffNow()
            val tx = la.linesText()
            println("    251: $buys0 $neverSeen $on $grace $off ${told.first} ${toldLater.first} $back $bounce $offAgain $unknown $stale $others | ${tx.lines().first().take(160)}")
            buys0 && neverSeen && on && grace && off && told.first == null && toldLater.first == "silent" && back && bounce && offAgain && unknown && stale && others &&
                tx.contains("connected") && tx.contains("the relay said so the moment it changed")
        }
        t("252_the_check_up_page_look_is_every_tenth_turn_also_at_the_slow_pace") {
            // the owner's phone on 1.1.9: while the PC watched (a product every 10 minutes) every second look was a whole page
            val w = World(); w.amz.peekOn = true; w.mode = "both"; w.desk = true; w.pcw = true
            (1..11).forEach { w.add("B0TEST00" + it.toString().padStart(2, '0'), 50.0, true, stock = true, price = 79.99) }
            w.runFor(95 * 60_000L)
            val pages = w.engine.times.count("the product's page"); val lists = w.amz.peeks
            val slow = pages == 11 && lists in 80..100                                           // 95 minutes: the first look at each (11 pages), then lists only
            w.runFor(30 * 60_000L)
            val checkup = w.engine.times.count("the product's page") in 20..22                   // the 11th turn of each (about 100 minutes in): its page once
            val n = World(); n.mode = "solo"; n.amz.peekOn = true; n.add("B0TEST0001", 50.0, false, stock = false)
            n.runFor(65 * 60_000L)
            val usual = n.engine.times.count("the product's page") == 2                          // at the usual pace (every 90 s): once an hour (1.1.16; every 15 minutes until 1.1.15)
            println("    252: pages=$pages lists=$lists then ${w.engine.times.count("the product's page")} | usual pace: ${n.engine.times.count("the product's page")} pages, ${n.amz.peeks} lists")
            slow && checkup && usual
        }
        t("253_where_the_apps_time_goes_and_every_part_of_a_look_is_in_the_report") {
            val sh = TimeSheet(); val empty = sh.text().contains("nothing counted yet")
            sh.add("waiting for the next look", 90_000); sh.add("list looks", 900); sh.add("list looks", 42_000); sh.add("page looks", 4_000)
            val tx0 = sh.text()
            val sheet = empty && tx0.contains("waiting for the next look 65 %") && tx0.contains("list looks 31 % (2x, 42.9 s in all, the longest 42.0 s)") && tx0.contains("only the app's own steps")
            val w = World(); w.mode = "solo"; w.amz.peekOn = true; w.add("B0TEST0001", 50.0, false, stock = false)
            w.amz.lists["B0TEST0001"] = offers().toMutableMap().also { it["base"] = 2600L; it["wall"] = 3100L }
            w.runFor(10 * 60_000L)
            val tx = w.engine.lightText()
            val parts = tx.contains("Amazon's offers list:") && tx.contains("of it: Amazon's own answer:") && tx.contains("of it: getting the small page ready first") &&
                tx.contains("What the app's watching spent its time on") && tx.contains("waiting for the next look") && tx.contains("list looks") && tx.contains("page looks")
            w.engine.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 40.0)); w.engine.step(); w.runFor(Engine.CLOSE_FOR_MS + 30_000L)
            val closeLine = Regex("watched closely for \\d+ s - \\d+ looks at Amazon's offers list \\(a look took 0\\.4 s on average, the longest 0\\.4 s\\)").containsMatchIn(w.engine.lightText())
            val st = World(); st.mode = "solo"; st.amz.peekOn = true
            val e2 = Engine(st.store, st.amz, st.said, st.clock, { "wifi" }, { false }, { false }, { "solo" }, { null }, deviceState = { "screen off, phone idle" })
            st.add("B0TEST0002", 50.0, false, stock = false); repeat(400) { e2.step() }
            val state = e2.lightText().contains("Amazon's offers list, screen off, phone idle:") && e2.lightText().contains("the product's page, screen off, phone idle:")
            println("    253: $sheet $parts $closeLine $state | $tx0")
            sheet && parts && closeLine && state
        }
        // ================================================================== 1.1.15
        t("284_a_report_is_kept_until_the_relays_receipt_and_sent_again_by_itself") {
            val dir = kotlin.io.path.createTempDirectory("rkb").toFile(); var now = 1_800_000_000_000L
            val st = Store(dir) { now }
            val a = ReportBox.add(st, "[owner] sent by you", "note", "REPORT text", now)
            val written = ReportBox.waiting(st) == 1 && Store(dir) { now }.let { ReportBox.list(it).single().text == "REPORT text" }     // (it outlives the app)
            val dueNow = ReportBox.due(st, now).map { it.id } == listOf(a.id)                         // the first try: at once
            // not taken: the waits are 30 s, 2 min, 10 min, then every 30 min
            val waits = ArrayList<Long>()
            var cur = a
            for (i in 1..5) { cur = ReportBox.tried(st, a.id, now, "the relay was not reached")!!; waits.add(cur.dueAt() - now) }
            val ladder = waits == listOf(30_000L, 120_000L, 600_000L, 1_800_000L, 1_800_000L)
            val notYet = ReportBox.due(st, now + 29_000).isEmpty() && cur.tries == 5 && ReportBox.text(st, now).contains("tried 5x") && ReportBox.text(st, now).contains("the relay was not reached")
            val again = ReportBox.due(st, now + 1_800_000).size == 1
            // the receipt takes it out; a second report does not push the first away; the newest six stay; two days old: dropped
            val b = ReportBox.add(st, "automatic: x", "", "second", now + 5)
            val two = ReportBox.waiting(st) == 2
            ReportBox.done(st, a.id)
            val one = ReportBox.list(st).map { it.id } == listOf(b.id)
            for (i in 0 until 9) ReportBox.add(st, "r$i", "", "t$i", now + 10 + i)
            val six = ReportBox.waiting(st) == ReportBox.MAX && ReportBox.list(st).last().title == "r8"
            val old = ReportBox.due(st, now + ReportBox.KEEP_MS + 60_000).isEmpty() && ReportBox.waiting(st) == 0
            val none = ReportBox.text(st, now).contains("none")
            println("    284: $written $dueNow $ladder ($waits) $notYet $again $two $one $six $old $none")
            written && dueNow && ladder && notYet && again && two && one && six && old && none
        }
        t("285_targets_quick_check_reads_the_pcs_own_answer_and_the_stores_word_for_a_page_that_is_gone") {
            // (the answer as Target gave it to a test phone on 2026-12-06 - shortened)
            val ans = """{"errors":[{"message":"No product found with tcin 1008962948","extensions":{"backend":{"status":404}}},{"message":"No product found with tcin 1001978056"}],
                "data":{"product_summaries":[{"__typename":"ProductSummary","tcin":"1012944771","item":{"product_description":{"title":"Magic The Gathering | Star Trek Beam Me Up Bundle"}},
                "price":{"current_retail":114.99,"formatted_current_price":"$114.99"},"fulfillment":{"shipping_options":{"availability_status":"IN_STOCK"}}},
                {"tcin":"1012055683","price":{"current_retail_min":539.99},"fulfillment":{"shipping_options":{"availability_status":"OUT_OF_STOCK"}}},
                {"tcin":"1012000001","price":{"reg_retail":"$1,049.50"},"fulfillment":{"shipping_options":{"availability_status":"PRE_ORDER_SELLABLE"}}},
                {"tcin":"1012000002","price":{"current_retail":9.99},"fulfillment":{"shipping_options":{}}}]}}"""
            val r = StoreLight.read("target", ans)
            val read = r["1012944771"] == StoreLight.Seen("in", 114.99, "Magic The Gathering | Star Trek Beam Me Up Bundle") && r["1012055683"]?.let { it.state == "out" && it.price == 539.99 } == true &&
                r["1012000001"]?.let { it.state == "in" && it.price == 1049.5 } == true && "1012000002" !in r && r["1008962948"]?.state == "gone" && r["1001978056"]?.state == "gone"
            val verdicts = StoreLight.verdict(r["1008962948"], 500.0) == "gone" && StoreLight.verdict(r["1012944771"], 100.0) == "over" && StoreLight.verdict(r["1012944771"], 120.0) == "in"
            // the place comes from Target's own cookies - and only when they are what Target writes
            val ck = "TealeafAkaSid=abc; GuestLocation=85032|33.620|-112.000|AZ|US; visitorId=01A24AD8AAC602009AA0F3A9A7656837; fiatsCookie=DSI_233|DSN_Paradise%20Valley|DSZ_85032; _px3=zzz"
            val pl = StoreLight.targetPlace(ck)
            val place = pl == mapOf("store_id" to "233", "zip" to "85032", "latitude" to "33.620", "longitude" to "-112.000", "state" to "AZ", "visitor_id" to "01A24AD8AAC602009AA0F3A9A7656837")
            val enc = StoreLight.targetPlace("GuestLocation=93101%7C34.420%7C-119.700%7CCA%7CUS; fiatsCookie=DSI_1375%7CDSN_x")?.let { it["zip"] == "93101" && it["store_id"] == "1375" && it["visitor_id"]?.length == 32 } == true
            val bad = listOf(null, "", "GuestLocation=abc|1|2|AZ; fiatsCookie=DSI_233", "GuestLocation=85032|33.6|-112.0|AZ|US", "fiatsCookie=DSI_233",
                "GuestLocation=85032|x' or 1|-112.0|AZ; fiatsCookie=DSI_233", "GuestLocation=85032|33.6|-112.0|az; fiatsCookie=DSI_233").all { StoreLight.targetPlace(it) == null }
            val tg = Stores.byKey("target")!!
            val u = StoreLight.url(tg, listOf("1012944771", "1008962948", "1012944771", "x'y"), pl)
            val url = u == "https://redsky.target.com/redsky_aggregations/v1/web/product_summary_with_fulfillment_v1?key=${StoreLight.TARGET_KEY}&tcins=1012944771%2C1008962948&store_id=233&zip=85032&state=AZ&latitude=33.620&longitude=-112.000" +
                "&scheduled_delivery_store_id=233&required_store_id=233&has_required_store_id=true&channel=WEB&visitor_id=01A24AD8AAC602009AA0F3A9A7656837" &&
                StoreLight.url(tg, listOf("1012944771"), null) == null && StoreLight.id(tg, "https://www.target.com/p/-/A-1008962948") == "1008962948" && StoreLight.id(tg, "https://www.target.com/p/x/-/A-1012944771?preselect=1") == "1012944771"
            val junk = listOf(null, "", "<html>", "{", "{\"data\":{}}", "{\"data\":{\"product_summaries\":\"x\"}}").all { StoreLight.read("target", it).isEmpty() }
            println("    285: $read $verdicts $place $enc $bad $url $junk | $r")
            read && verdicts && place && enc && bad && url && junk
        }
        t("286_best_buys_second_request_its_numbers_and_gamestops_other_numbers") {
            // (the answers as the stores gave them to a test phone on 2026-12-06 - shortened)
            val pb = """[{"sku":{"buttonState":{"buttonState":"SOLD_OUT","displayText":"Sold Out","skuId":"6620416"},"price":{"currentPrice":279.99},"skuId":"6620416"}},
                {"sku":{"error":"Failed to retrieve price for sku 6678107: {\"type\":\"com.bestbuy.kraken.util.ProductNotFoundException\"}","skuId":"6678107"}},
                {"sku":{"error":"Failed to retrieve price for sku 6678101: x","skuId":"6678101"}}]"""
            val r1 = StoreLight.read("bestbuy", pb)
            val first = r1["6620416"]?.let { it.state == "out" && it.price == 279.99 } == true && r1["6678107"]?.state == "none" && r1["6678101"]?.state == "none"
            val need = StoreLight.unanswered("bestbuy", listOf("6620416", "6678107", "6678101", "6999999"), r1)
            val asksFor = need == listOf("6678107", "6678101", "6999999") && StoreLight.unanswered("gamestop", listOf("1"), emptyMap()).isEmpty()
            val u2 = StoreLight.url2(Stores.byKey("bestbuy")!!, need)
            val url2 = u2 == "https://www.bestbuy.com/api/tcfb/model.json?paths=" + java.net.URLEncoder.encode("[[\"shop\",\"buttonstate\",\"v5\",\"item\",\"skus\",[6678107,6678101,6999999],\"conditions\",\"NONE\",\"destinationZipCode\",\"10001\",\"storeId\",\"\",\"context\",\"cyp\",\"addAll\",\"false\"]]", "UTF-8").replace("+", "%20") + "&method=get" &&
                StoreLight.url2(Stores.byKey("gamestop")!!, need) == null && StoreLight.url2(Stores.byKey("bestbuy")!!, listOf("x")) == null
            // (Best Buy's own answer, letter for letter, as a test phone got it on 2026-12-06)
            val bs = """{"jsonGraph":{"shop":{"buttonstate":{"v5":{"item":{"skus":{"6678107":{"conditions":{"NONE":{"destinationZipCode":{"10001":{"storeId":{"":{"context":{"cyp":{"addAll":{"false":{"${'$'}type":"atom","value":{"buttonStateResponseInfos":[{"skuId":"6678107","buttonState":"SOLD_OUT","displayText":"Sold Out"}]},"${'$'}expires":-5000,"totalCacheTime":86400000}}}}}}}}}}},"6620416":{"conditions":{"NONE":{"destinationZipCode":{"10001":{"storeId":{"":{"context":{"cyp":{"addAll":{"false":{"${'$'}type":"atom","value":{"buttonStateResponseInfos":[{"skuId":"6620416","buttonState":"NOT_AVAILABLE","displayText":"Not Available"}]},"${'$'}expires":-5000,"totalCacheTime":86400000}}}}}}}}}}},"6678101":{"conditions":{"NONE":{"destinationZipCode":{"10001":{"storeId":{"":{"context":{"cyp":{"addAll":{"false":{"${'$'}type":"atom","value":{"buttonStateResponseInfos":[{"skuId":"6678101","buttonState":"IN_STORE_ONLY","displayText":"In-Store Only"}]},"${'$'}expires":-5000,"totalCacheTime":86400000}}}}}}}}}}}}}}}}}}"""
            val r2 = StoreLight.read("bestbuy", bs)
            val second = r2["6678107"]?.state == "out" && r2["6620416"]?.state == "out" && r2["6678101"]?.state == "out" && "10001" !in r2 && r2.size == 3 &&
                StoreLight.read("bestbuy", bs.replace("\"SOLD_OUT\"", "\"ADD_TO_CART\""))["6678107"]?.state == "in"
            val sku = StoreLight.bestbuySku("""<script>{"skuId":"6620416"} x {"skuId": "6620416"} {"skuId":"6999999"} "skuId":6620416</script>""") == "6620416" && StoreLight.bestbuySku("<html>nothing</html>") == null && StoreLight.bestbuySku(null) == null
            val tile = """{"action":"Tile-GetProductsJSON","productsJSON":{"446252":{"id":"446252","constructorItemId":"20035030","constructorVariationId":"446252","name":"Magic: The Gathering The Hobbit Collector Booster Box","price":{"base":"749.99","sale":null,"pro":"712.49"},"availability":{"readyToOrder":true,"available":true,"preorder":false}},
                "20033176":{"id":"443831","constructorItemId":"20033176","constructorVariationId":"443831","name":"Secrets of Strixhaven Collector Booster Box","price":{"base":"499.99","sale":null},"availability":{"readyToOrder":false,"available":true,"preorder":false}}}}"""
            val al = StoreLight.alts("gamestop", tile)
            val alts = al["446252"] == setOf("446252", "20035030") && al["20035030"] == setOf("446252", "20035030") && al["20033176"] == setOf("20033176", "443831") && al["443831"] == setOf("20033176", "443831") &&
                StoreLight.alts("bestbuy", tile).isEmpty() && StoreLight.alts("gamestop", "{").isEmpty() && StoreLight.alts("gamestop", null).isEmpty()
            val g = StoreLight.read("gamestop", tile)
            val gs = g["446252"]?.let { it.state == "in" && it.price == 749.99 } == true && g["20033176"]?.let { it.state == "out" && it.price == 499.99 } == true && g["443831"]?.state == "out"
            println("    286: $first $asksFor $url2 $second $sku $alts $gs | $need | $al | $r2")
            first && asksFor && url2 && second && sku && alts && gs
        }
        t("287_the_cart_is_safe_never_added_over_the_cap_known_by_every_number_and_only_what_was_added_is_taken_out") {
            val A = "B0TEST0001"; val bad = ArrayList<String>()
            fun world(key: String = "gamestop", price: Double? = 89.99, f: (World, FakeShop) -> Unit = { _, _ -> }): Pair<World, FakeShop> {
                val w = World(); w.batt = 80 to true; val sh = w.atStore(A, key, 100.0, buy = true, price = price, sku = "20035029"); f(w, sh); return w to sh }
            fun log(w: World) = w.store.log().joinToString(" | ")
            // a) the cart shows the product under ANOTHER number than its link and without the product's name: taken as another
            //    product - nothing is ordered, and the one line this checkout added is taken out again (until 1.1.14 it stayed, and
            //    every try added one more)
            val (w1, s1) = world { _, sh -> sh.cartSku = "446237"; sh.cartTitle = "" }
            w1.runFor(6 * 60_000L)
            if (!(s1.places == 0 && s1.cart.isEmpty() && s1.adds >= 1 && log(w1).contains("not this product"))) bad += "a) unknown line [places ${s1.places} cart ${s1.cart} adds ${s1.adds}]"
            // b) the same cart line, with the product's own NAME: it is this product - bought, once
            val (w2, s2) = world { _, sh -> sh.cartSku = "446237" }
            w2.runFor(4 * 60_000L)
            if (!(s2.places == 1 && s2.adds == 1 && w2.p(A).purchased && log(w2).contains("the cart shows it as"))) bad += "b) known by its name [places ${s2.places} adds ${s2.adds}]"
            // c) the store's quick check gave its other number: known at once, bought once
            val (w3, s3) = world { w, sh -> sh.cartSku = "446237"; sh.cartTitle = ""
                w.amz.fetch = { _, url -> if (url.contains("Tile-GetProductsJSON?data=20035029")) 200 to """{"productsJSON":{"20035029":{"id":"446237","constructorItemId":"20035029","name":"The Hobbit Collector Booster Box","price":{"base":"89.99"},"availability":{"available":true,"readyToOrder":true}}}}""" else 404 to "" } }
            w3.runFor(4 * 60_000L)
            if (!(s3.places == 1 && s3.adds == 1 && w3.p(A).purchased)) bad += "c) known by the quick check's number [places ${s3.places} adds ${s3.adds} ${w3.engine.storeLightText().take(160)}]"
            // d) the page shows NO price and the quick check says it is over the cap: nothing is added at all
            val (w4, s4) = world(price = null) { w, sh ->
                w.amz.fetch = { _, _ -> 200 to """{"productsJSON":{"20035029":{"id":"446237","name":"The Hobbit Collector Booster Box","price":{"base":"749.99"},"availability":{"available":true,"readyToOrder":true}}}}""" } }
            w4.runFor(30 * 60_000L)
            if (!(s4.adds == 0 && s4.places == 0 && s4.cart.isEmpty() && w4.amz.pressed.isEmpty() && w4.row(A, "gamestop").st == "over")) bad += "d) over the cap by the quick check [adds ${s4.adds} pressed ${w4.amz.pressed} row ${w4.row(A, "gamestop").st}]"
            // e) your own item is in the cart: nothing is ordered, YOUR item stays, ours goes, and you are told what is in the way
            val (w5, s5) = world { _, sh -> sh.cart.add(mutableMapOf("title" to "Your own controller", "sku" to "777001", "qty" to 2, "price" to 59.99)) }
            w5.runFor(4 * 60_000L)
            if (!(s5.places == 0 && s5.cart.size == 1 && s5.cart[0]["sku"] == "777001" && s5.cart[0]["qty"] == 2 && w5.said.needYou.any { it.contains("holds 1 other item(s) (\"Your own controller\" no. 777001)") })) bad += "e) your own item [cart ${s5.cart} ${w5.said.needYou.take(1)}]"
            // f) a sign-in stops the checkout after the add: the line is written down - and the NEXT checkout there (of another
            //    product) takes it out before it goes on, so it never stands in the way
            val w6 = World(); w6.batt = 80 to true
            val s6 = w6.atStore(A, "gamestop", 100.0, buy = true, price = 89.99, sku = "20035029"); s6.signinAtCheckout = true
            w6.runFor(3 * 60_000L)
            val leftThere = s6.cart.size == 1 && w6.engine.leftText().contains("GameStop: 1 line(s)") && Store(w6.dir) { w6.clock.t }.readFile("store_left.json")?.contains("20035029") == true
            val B = "B0TEST0002"
            w6.add(B, 100.0, true, stock = false)
            w6.store.update(w6.p(B).id) { it.copy(name = "Star Trek Beam Me Up Bundle", kind = "bundle", set = "Star Trek", tokens = Tokens.fromTitle("Star Trek Beam Me Up Bundle"),
                others = listOf(linkedMapOf<String, Any?>("s" to "GameStop", "st" to "", "pr" to null, "at" to 0L, "u" to "https://www.gamestop.com/toys-games/trading-cards/products/star-trek-beam-me-up-bundle/452301.html"))) }
            s6.items["https://www.gamestop.com/toys-games/trading-cards/products/star-trek-beam-me-up-bundle/452301.html"] = FakeShop.Item("Magic: The Gathering Star Trek Beam Me Up Bundle", "452301", 79.99, true)
            s6.items.values.first { it.sku == "20035029" }.stock = false                              // (the first product is sold out meanwhile)
            s6.signinAtCheckout = false; s6.asinAtPlace = B
            w6.store.setSettings { it.copy(storeSigninAt = emptyMap()) }; w6.engine.send(Engine.Cmd.StoreOpened("gamestop"))
            w6.runFor(25 * 60_000L)
            if (!(leftThere && s6.places == 1 && w6.p(B).purchased && s6.cart.isEmpty() && log(w6).contains("an earlier checkout had left there") && w6.engine.leftText() == "none"))
                bad += "f) the leftover [left $leftThere places ${s6.places} cart ${s6.cart} leftText ${w6.engine.leftText()}]"
            // g) the checkout shows no total, no tax and no shipping: what would be paid cannot be checked - you are asked
            val (w7, s7) = world("target") { _, sh -> sh.noTotals = true }
            w7.runFor(3 * 60_000L)
            if (!(s7.places == 0 && s7.cart.isEmpty() && w7.said.needYou.any { it.contains("no order total") })) bad += "g) no totals [places ${s7.places} ${w7.said.needYou.take(1)}]"
            // h) you lower the cap while the checkout runs: the price is checked against the cap of THAT moment
            val w8 = World(); w8.batt = 80 to true
            val s8 = w8.atStore(A, "target", 100.0, buy = true, price = 89.99)
            var lowered = false
            w8.amz.fetch = null
            val t8 = Thread { }                                                                       // (single-threaded world: lowered through the store's own hook below)
            s8.problems = emptyList()
            w8.store.onChange = { if (!lowered && w8.p(A).status.contains("checkout read")) { lowered = true; w8.store.update(w8.p(A).id) { it.copy(cap = 50.0) } } }
            w8.runFor(3 * 60_000L)
            if (!(lowered && s8.places == 0 && !w8.p(A).purchased && log(w8).contains("is over your cap now"))) bad += "h) the cap lowered meanwhile [lowered $lowered places ${s8.places} ${log(w8).takeLast(300)}]"
            println("    287: bad=$bad")
            bad.isEmpty()
        }
        t("288_best_buys_product_page_is_cut_the_product_is_added_by_best_buys_own_request_and_bought") {
            val A = "B0TEST0001"; val sku = "6612345"
            fun bb(state: String, price: Double) = """[{"sku":{"skuId":"$sku","buttonState":{"buttonState":"$state","purchasable":${state == "ADD_TO_CART"}},"price":{"currentPrice":$price}}}]"""
            fun world(price: Double, f: (World, FakeShop) -> Unit = { _, _ -> }): Pair<World, FakeShop> {
                val w = World(); w.batt = 80 to true
                val sh = w.atStore(A, "bestbuy", 100.0, buy = true, price = price, sku = sku)
                val it0 = sh.items.values.first(); sh.pageCut = true                                  // (its product page never loads: "Webpage not available")
                w.amz.factsText = "page chrome-error://chromewebdata/, title \"Webpage not available\", 209 letters"
                w.amz.fetch = { _, url -> if (url.contains("priceBlocks")) 200 to bb("ADD_TO_CART", price) else 404 to "" }
                w.amz.post = { url, json -> if (url == "https://www.bestbuy.com/cart/api/v1/addToCart" && json == "{\"items\":[{\"skuId\":\"$sku\"}]}") {
                    sh.cart.add(mutableMapOf("title" to it0.title, "sku" to sku, "qty" to 1, "price" to price)); 200 to "{\"cartCount\":1}" } else 400 to "{\"errorSummary\":{\"message\":\"no\"}}" }
                f(w, sh); w.runFor(6 * 60_000L); return w to sh }
            val (w1, s1) = world(89.99)
            val bought = s1.places == 1 && w1.p(A).purchased && w1.amz.posted.size == 1 && w1.store.log().any { it.contains("BOUGHT at Best Buy") }
            // sold out by Best Buy's own answer: nothing in the cart, nothing ordered; over the cap by the quick check: its request is never sent
            val (w2, s2) = world(89.99) { w, _ -> w.amz.post = { _, _ -> 400 to """{"errorSummary":{"errorCode":"ITEM_NOT_SELLABLE","message":"This item is currently unavailable for online purchase. The item was not added to your cart."}}""" } }
            val soldOut = s2.places == 0 && s2.cart.isEmpty() && w2.store.log().any { it.contains("Best Buy did not add it: This item is currently unavailable") }
            val (w3, s3) = world(149.99)
            val over = s3.places == 0 && w3.amz.posted.isEmpty() && s3.cart.isEmpty()
            // the line Best Buy's cart shows is ANOTHER product (its name): nothing is ordered and the line is taken out again
            val (w4, s4) = world(89.99) { w, sh -> w.amz.post = { _, _ -> sh.cart.add(mutableMapOf("title" to "Some other thing entirely", "sku" to sku, "qty" to 1, "price" to 89.99)); 200 to "{}" } }
            val wrong = s4.places == 0 && s4.cart.isEmpty() && w4.store.log().any { it.contains("not bought at Best Buy") }
            println("    288: $bought $soldOut $over $wrong | posted ${w1.amz.posted} | ${w2.store.log().lastOrNull { it.contains("not bought") }?.take(160)}")
            bought && soldOut && over && wrong
        }
        t("289_a_page_its_store_says_does_not_exist_is_a_reading_of_its_own_not_a_failed_look") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to true
            val shop = w.atStore(A, "target", 100.0, buy = false, price = 89.99, storeOn = false)
            shop.items.clear()                                                                        // (Target's page for it: "Product not found")
            w.amz.factsText = "page https://www.target.com/p/-/A-1001234567, title \"Product not found\", 1240 letters, complete"
            w.runFor(6 * 3_600_000L + 30 * 60_000L)
            val row = w.row(A, "target")
            val looks = w.amz.storeOpens.size
            // written down as "gone"; looked at again only every 6 hours (until 1.1.14: every 10 minutes, each counted as "not read")
            val gone = row.st == "gone" && looks in 2..3 && w.engine.storesText().contains("not read 0")
            val quiet = w.said.problems.isEmpty() && w.said.needYou.isEmpty() && !w.engine.facesText().contains("desktop: ")      // no other face tried, no report sent for it
            val warned = Warnings.kept(w.store).count { it.kind == Warnings.GONE && it.arg == "target" && it.text == "Target: product page not found" } == 1
            // Target's quick check names it gone too (with a place from Target's own cookies): its page is not opened for that at all
            val w2 = World(); w2.batt = 80 to true
            w2.atStore(A, "target", 100.0, buy = false, price = 89.99, storeOn = false)
            w2.amz.cookieJar = "GuestLocation=85032|33.620|-112.000|AZ|US; fiatsCookie=DSI_233|x; visitorId=01A24AD8AAC602009AA0F3A9A7656837"
            w2.amz.fetch = { base, url -> if (base == "https://www.target.com/robots.txt" && url.contains("tcins=1001234567") && url.contains("store_id=233")) 200 to """{"errors":[{"message":"No product found with tcin 1001234567"}],"data":{"product_summaries":[]}}""" else 404 to "" }
            w2.runFor(40 * 60_000L)
            val byQuick = w2.row(A, "target").st == "gone" && w2.amz.storeOpens.isEmpty() && w2.engine.storeLightText().contains("that Target says do not exist")
            // ... and a product Target has: its stock and price from the quick check, the page only when it is in stock
            val w3 = World(); w3.batt = 80 to true
            w3.atStore(A, "target", 100.0, buy = false, price = 89.99, stock = false, storeOn = false)
            w3.amz.cookieJar = w2.amz.cookieJar
            w3.amz.fetch = { _, _ -> 200 to """{"data":{"product_summaries":[{"tcin":"1001234567","price":{"current_retail":89.99},"fulfillment":{"shipping_options":{"availability_status":"OUT_OF_STOCK"}}}]}}""" }
            w3.runFor(20 * 60_000L)
            val quickOut = w3.row(A, "target").let { it.st == "out" && it.price == 89.99 } && w3.amz.storeOpens.isEmpty()
            println("    289: gone=$gone (looks $looks, ${row.st}) quiet=$quiet warned=$warned byQuick=$byQuick quickOut=$quickOut | ${w.engine.storesText().takeLast(200)}")
            gone && quiet && warned && byQuick && quickOut
        }
        t("290_amazon_refuses_the_quick_look_you_are_told_with_its_page_and_it_is_asked_again_when_you_close_it") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true; w.batt = 80 to true
            w.add("B0TEST0001", 50.0, false, stock = false)
            w.runFor(3 * 60_000L)
            val worked = w.engine.listLadder.on() && w.amz.peeks >= 1
            w.amz.lists["B0TEST0001"] = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 300L, "len" to 6000L, "out" to mapOf("ok" to false, "why" to "robot check", "refused" to true))
            val pk0 = w.amz.peeks
            w.runFor(5 * 60_000L)
            // 1.1.17: nothing is asked of you; one plain line. 1.1.19: the quick look is asked again after 30 minutes (the quiet finds
            // its own length from there), and EVERY watched product's page is looked at meanwhile, as often as the data limit pays for
            fun lines() = w.store.log().count { it.contains("Amazon's quick look is refused - asked again in") }
            val told = w.said.needAt.isEmpty() && w.said.needYou.none { it.contains("Amazon") } && lines() == 1 && w.store.log().none { it.contains("pass it yourself") } &&
                w.store.log().none { it.contains("Amazon's quick look is refused") && ActivityLog.important(it) } &&          // (the Activity page stays clear of it)
                w.engine.listLadder.refusedNow() && (w.engine.listLadder.offUntil - w.clock.t) in (20 * 60_000L)..(30 * 60_000L) && w.engine.lightText().contains("AMAZON REFUSES IT") &&
                w.store.log().none { it.contains("your PC") && it.contains("quick look") }                 // (a phone stands on its own: no word about a PC)
            // 1.1.19: the product is still LOOKED AT - also one that is not set to Buy - by its page, one page every ~4 minutes at the
            // Normal data limit (1.1.15: every look a page, back to back; 1.1.16-1.1.18: no page at all for it)
            val pg0 = w.amz.gone.count { it.contains("/dp/B0TEST0001") }
            val pagesMeanwhile = w.amz.peeks == pk0 + 1 && pg0 in 1..3 && w.engine.pace.gapMs == 11_000L
            w.runFor(60 * 60_000L)
            val pg1 = w.amz.gone.count { it.contains("/dp/B0TEST0001") } - pg0
            // asked again once after 30 minutes (refused: the next try is an hour later) - not again and again
            val onceOnly = w.said.needAt.isEmpty() && lines() == 2 && w.engine.listLadder.refused == 2L && w.amz.peeks == pk0 + 2 && pg1 in 10..16
            // a whole day of an Amazon that keeps refusing: asked 6 times (at the start, after 30 min, then 1, 2, 4, 8 h later) - until 1.1.16 about 20
            // every day, 1.1.17 4; and from the second day on once a day
            val d = World(); d.mode = "solo"; d.amz.peekOn = true; d.batt = 80 to true
            d.add("B0TEST0001", 50.0, false, stock = false); d.add("B0TEST0002", 50.0, true, stock = false); d.runFor(3 * 60_000L)
            listOf("B0TEST0001", "B0TEST0002").forEach { d.amz.lists[it] = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 300L, "len" to 6000L, "out" to mapOf("ok" to false, "why" to "robot check", "refused" to true)) }
            val dp0 = d.amz.peeks; val dg0 = d.amz.gone.size; d.runFor(24 * 3_600_000L)
            val buyPages = d.amz.gone.drop(dg0).count { it.contains("/dp/B0TEST0002") }; val watchPages = d.amz.gone.drop(dg0).count { it.contains("/dp/B0TEST0001") }
            // (1.1.18: the product set to Buy keeps its page looks at their usual turn while the quick look is quiet - 1.1.17's
            //  "one page every half hour" was taken back: it left a product set to Buy unlooked at for 30 minutes)
            // (the pages: never more than the data limit pays for - Normal, 5 MB an hour, a page 360 KB: one every 4.2 min, 343 a day -
            //  and the product set to Buy gets twice the pages of the one that is only watched)
            val day = d.amz.peeks - dp0 in 5..7 && d.engine.listLadder.refN in 5..7 && watchPages in 100..125 && buyPages in (2 * watchPages - 6)..(2 * watchPages + 6) && buyPages + watchPages <= 345 && d.said.needAt.isEmpty() &&
                d.store.log().count { it.contains("Amazon's quick look is refused - asked again in") } == d.amz.peeks - dp0
            // a second day of it: asked once more (the quiet has grown to a day), the pages go on
            val dp1 = d.amz.peeks; val dg1 = d.amz.gone.size; d.runFor(24 * 3_600_000L)
            val day2 = d.amz.peeks - dp1 in 1..2 && d.amz.gone.size - dg1 in 300..420       // (by what a page really cost here, measured as the looks go)
            // you pass the check in the app's browser and close it: the quick look is asked again at once
            w.amz.lists.remove("B0TEST0001")
            val pk1 = w.amz.peeks
            w.engine.send(Engine.Cmd.StoreOpened("amazon")); w.runFor(3 * 60_000L)
            val back = w.engine.listLadder.on() && !w.engine.listLadder.refusedNow() && w.amz.peeks > pk1
            // while it is refused and your PC is running, this phone's own whole-page looks are spaced out; an alert still looks at once
            fun pages(pc: Boolean): Int { val x = World(); x.mode = "phone"; x.amz.peekOn = true; x.batt = 80 to true
                val e = Engine(x.store, x.amz, x.said, x.clock, { "wifi" }, { false }, { false }, { "phone" }, { null }, battery = { 80 to true }, pcSignals = { pc }, rxBytes = { x.amz.rx })
                x.amz.items["B0TEST0001"] = FakeAmazon.Item(false, 99.99, "Magic: The Gathering Test Product B0TEST0001 Collector Booster Box")
                x.store.add(Product(id = "idB0TEST0001", asin = "B0TEST0001", cap = 50.0, buy = false, watch = true))
                x.amz.lists["B0TEST0001"] = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 300L, "len" to 6000L, "out" to mapOf("ok" to false, "why" to "robot check", "refused" to true))
                val end = x.clock.t + 60 * 60_000L; var g = 0; while (x.clock.t < end && g++ < 200_000) e.step()
                return x.amz.gone.count { it.contains("/dp/B0TEST0001") } }
            val alone = pages(false); val withPc = pages(true)
            // 1.1.19: without a PC the phone looks for itself (a page every ~4 min); with a PC running, every 10 min a product at most
            val spaced = alone in 10..16 && withPc in 1..4
            println("    290: worked=$worked told=$told pagesMeanwhile=$pagesMeanwhile onceOnly=$onceOnly back=$back spaced=$spaced (alone $alone, with the PC $withPc) day=$day day2=$day2 [${d.amz.peeks - dp1} asks, ${d.amz.gone.size - dg1} pages] (asked ${d.amz.peeks - dp0}x in 24 h, Buy product's pages $buyPages, watched-only $watchPages; meanwhile $pg0, then $pg1 in an hour) | ${w.said.needAt}")
            worked && told && pagesMeanwhile && onceOnly && back && spaced && day && day2
        }
        t("291_amazon_moved_a_listing_it_is_read_under_its_new_number_and_never_bought_from") {
            val A = "B09M8WPGK1"; val NEW = "B09NBZQ2RG"
            val w = World(); w.mode = "solo"
            w.add(A, 800.0, true, stock = true, price = 748.99)
            // (Amazon opens the old link on a page that carries the NEW number: the page part says "product identity changed" for
            //  the old one, with the page's own number, and reads the page under the new one)
            val real = w.amz.items[A]!!
            w.amz.moved[A] = NEW
            w.check(A)
            val p = w.p(A)
            val read = p.status.startsWith("Amazon moved it to product number $NEW - there: in stock at \$748.99") && p.price == 748.99 && p.lastCheck > 0
            val notBought = !p.buyable && !p.purchased && !p.attempted && w.amz.begins == 0 && w.said.bought.isEmpty() && w.sightings.isEmpty()     // under the cap and set to Buy - and still not bought, not shared
            // 1.1.19 (the owner's Kamigawa box: three warnings for it, a long text, only "Clear" - and it came back): ONE warning, one
            // short line, asked once
            w.check(A); w.check(A)
            val ws = Warnings.kept(w.store)
            val warned = ws.size == 1 && ws[0].kind == Warnings.MOVED && ws[0].arg == NEW && ws[0].text == "Amazon moved this product's page" && Brief.ok(ws[0].text)
            // "Keep mine": gone for good - also after the app starts again (a new engine) - still read there, never bought
            w.engine.warnAnswer(ws[0].id, "keep"); w.check(A)
            val w1 = World(dir0 = w.dir); w1.mode = "solo"; w1.amz.items[A] = real; w1.amz.moved[A] = NEW; w1.check(A)
            val kept = Warnings.kept(w.store).isEmpty() && Warnings.answer(w.store, Warnings.MOVED, A, NEW) == "keep" && !w1.p(A).purchased && w1.amz.begins == 0 &&
                w1.p(A).status.startsWith("Amazon moved it to product number $NEW")
            // "Use this page": Amazon is asked for the new number from then on, as this product - and it is bought
            val u = World(); u.mode = "solo"; u.add(A, 800.0, true, stock = true, price = 748.99); val ru = u.amz.items[A]!!; u.amz.moved[A] = NEW; u.amz.items[NEW] = ru
            u.check(A)
            val uw = Warnings.kept(u.store).single()
            val notYet = u.amz.begins == 0 && !u.p(A).purchased
            u.engine.warnAnswer(uw.id, "use"); u.runFor(60_000L)
            val used = u.p(A).purchased && u.p(A).asin == A && u.amz.gone.any { it.contains("/dp/$NEW") } && Warnings.kept(u.store).isEmpty() &&
                u.amz.orders.any { it.second == NEW } && Warnings.answer(u.store, Warnings.MOVED, A, NEW) == "use"
            // ... and that holds after a restart: no warning, the new number is asked for
            val u2 = World(dir0 = u.dir); u2.mode = "solo"; u2.amz.items[A] = ru; u2.amz.items[NEW] = ru; u2.amz.moved[A] = NEW; u2.check(A)
            val usedAfter = Warnings.kept(u.store).isEmpty() && u2.amz.gone.lastOrNull()?.contains("/dp/$NEW") == true
            // the page carries no number of its own (or the same): as before
            w.amz.moved.clear(); real.wrongPage = true
            w.check(A)
            val asBefore = w.p(A).status.startsWith("NOT THIS PRODUCT")
            println("    291: read=$read notBought=$notBought warned=$warned kept=$kept notYet=$notYet used=$used usedAfter=$usedAfter asBefore=$asBefore | ${p.status} | ${u.p(A).status} | ${real.title.take(20)}")
            read && notBought && warned && kept && notYet && used && usedAfter && asBefore
        }
        t("292_activity_has_a_lasting_record_of_its_own_90_days_saved_and_loaded_with_your_data") {
            val dir = kotlin.io.path.createTempDirectory("rka").toFile(); var now = 1_800_000_000_000L
            val st = Store(dir) { now }
            st.log("The Hobbit Collector Booster Box: BOUGHT at Target for \$89.99 - order ORD-1.")
            // two days of the working log's noise (details for a report): far more than its 400 lines
            for (i in 0 until 4000) { now += 60_000L; st.log("detail line $i", quiet = true); if (i % 800 == 0) st.log("Product $i: in stock at \$${10 + i}.00 - you were sent a message.") }
            val logSmall = st.log().size == Store.LOG_MAX && st.log().none { it.contains("ORD-1") }      // the working log has long forgotten the purchase
            val kept = st.activity().size == 6 && st.activity().first().contains("BOUGHT at Target") && st.activity().none { it.contains("detail line") }
            val events = ActivityLog.eventsByDay(ActivityLog.events(st.activity()))
            val days = events.size >= 2 && events.sumOf { it.second.size } >= 5
            // it outlives the app, and goes with "Save my data" / "Load my data"
            val again = Store(dir) { now }.activity() == st.activity()
            val saved = Backup.FILES.contains("activity.txt") && st.readFile("activity.txt")!!.lines().size == 6
            // 91 days later: the old lines are gone, the new one is there
            now += 91L * 86_400_000L
            st.log("Star Trek Bundle: BOUGHT at Walmart for \$84.94 - order 2000-1.")
            val pruned = st.activity().size == 1 && st.activity()[0].contains("Walmart") && Store(dir) { now }.activity().size == 1
            // a first start with this version: what the working log still holds is taken over
            val dir2 = kotlin.io.path.createTempDirectory("rka2").toFile()
            File(dir2, "log.txt").writeText("12-05 10:00:00  Old Product: BOUGHT at Target for \$1.00 - order A.\n12-05 10:00:01  · a detail\n12-05 10:00:02  Old Product: cap \$5")
            val seeded = Store(dir2) { now }.activity().let { it.size == 1 && it[0].contains("BOUGHT at Target") }
            println("    292: $logSmall $kept $days $again $saved $pruned $seeded | ${st.activitySpan()} | ${events.map { it.first to it.second.size }}")
            logSmall && kept && days && again && saved && pruned && seeded
        }
        t("293_add_newest_takes_what_the_central_list_gained_and_this_years_sets_and_nothing_twice") {
            val dir = kotlin.io.path.createTempDirectory("rkc").toFile()
            val st = Store(dir) { 1_800_000_000_000L }
            val list0 = """{"v":1,"products":[{"a":"B0OLD00001","n":"Throne of Eldraine Collector Booster Box","k":"box","gy":"2019","gs":"Throne of Eldraine"},
                {"a":"B0NEW00001","n":"The Hobbit Collector Booster Box","k":"box","gy":"2026","gs":"The Hobbit"},{"a":"B0NEW00002","n":"Nauctis Secret Lair Bundle","k":"bundle","gy":"2027","gs":"Nauctis"}]}"""
            val r1 = Catalog.importNewest(list0, st, yearNow = 2026)!!
            val first = r1.added == 2 && st.products().map { it.asin }.toSet() == setOf("B0NEW00001", "B0NEW00002") && st.products().all { !it.watch && !it.buy && it.cap == 0.0 }
            val r2 = Catalog.importNewest(list0, st, yearNow = 2026)!!
            val nothing = r2.added == 0 && r2.already == 2 && st.products().size == 2
            // the central list gains an OLDER product later: it is new to the list, so "newest" brings it too - once
            val list1 = list0.replace("""{"a":"B0NEW00002"""", """{"a":"B0OLD00002","n":"Kamigawa Neon Dynasty Collector Booster Box","k":"box","gy":"2022","gs":"Kamigawa"},{"a":"B0NEW00002"""")
            val r3 = Catalog.importNewest(list1, st, yearNow = 2026)!!
            val gained = r3.added == 1 && st.products().any { it.asin == "B0OLD00002" } && st.products().none { it.asin == "B0OLD00001" }
            val all = Catalog.import(list1, st)!!
            val rest = all.added == 1 && st.products().size == 4
            val junk = Catalog.importNewest(null, st) == null && Catalog.importNewest("{", st) == null && Catalog.importNewest("{\"products\":[]}", st) == null
            println("    293: $first $nothing $gained $rest $junk | ${r1.added} ${r2.added}/${r2.already} ${r3.added} ${all.added}")
            first && nothing && gained && rest && junk
        }
        t("294_the_one_order_lock_is_read_back_from_storage_and_a_lock_that_cannot_be_asked_stops_the_second_phone") {
            val A = "B0TEST0001"
            // the lock that was written is the lock that is on the disk
            val w = World(); w.mode = "solo"; w.add(A, 100.0, true, stock = true, price = 89.99)
            w.check(A)
            val bought = w.amz.places == 1 && w.amz.lockSeenAtReply == true && w.store.savedAs(w.p(A).id) { it.attempted && it.purchased }
            val notSaved = !w.store.savedAs("nope") { true } && !w.store.savedAs(w.p(A).id) { !it.attempted }
            // two phones, the shared lock cannot be asked (the relay does not answer): the phone that is NOT first in line does not
            // order; the one that is first in line does (a phone on its own is never locked out)
            fun phone(second: Boolean): World { val x = World(); x.mode = "phone"; x.race = true; x.raceAnswer = null; x.other = second; x.add(A, 100.0, true, stock = true, price = 89.99); x.check(A); return x }
            val second = phone(true); val firstInLine = phone(false)
            val held = second.amz.places == 0 && !second.p(A).purchased && second.store.log().any { it.contains("could not be asked") }
            val goes = firstInLine.amz.places == 1 && firstInLine.p(A).purchased
            // the cap is lowered between the checkout's start and Place your order: checked again against the cap of that moment
            val w2 = World(); w2.mode = "solo"; w2.add(A, 100.0, true, stock = true, price = 89.99)
            var done = false
            w2.store.onChange = { if (!done && w2.p(A).inProgress) { done = true; w2.store.update(w2.p(A).id) { it.copy(cap = 50.0) } } }
            w2.check(A)
            val capNow = done && w2.amz.places == 0 && !w2.p(A).purchased && w2.store.log().any { it.contains("is over your cap now") }
            println("    294: bought=$bought notSaved=$notSaved held=$held goes=$goes capNow=$capNow | ${second.store.log().lastOrNull()?.take(140)}")
            bought && notSaved && held && goes && capNow
        }
        t("295_every_product_gets_a_first_look_from_the_watcher_itself_watched_or_not_and_again_when_one_failed") {
            val w = World(); w.mode = "solo"; w.batt = 80 to true
            w.engine.firstLooksOn = { true }
            // one watched product, and five that came in from the central list afterwards: not watched, never looked at
            w.add("B0TEST0001", 50.0, false, stock = false)
            for (i in 2..6) { val a = "B0TEST000$i"
                w.amz.items[a] = FakeAmazon.Item(i == 3, 100.0 + i, "Magic: The Gathering Test Product $a Collector Booster Box")
                w.store.add(Product(id = "id$a", asin = a, cap = 0.0, buy = false, watch = false)) }
            w.amz.loadFailFor = "B0TEST0005"                                       // (one page does not load at its first try)
            w.runFor(150_000L)
            val ps = (2..6).map { w.p("B0TEST000$it") }
            val four = ps.filter { it.asin != "B0TEST0005" }.all { it.lastCheck > 0 && !w.engine.needsFirst(it) } && w.p("B0TEST0003").price == 103.0
            val failedOnce = w.p("B0TEST0005").let { it.status == "the page did not load" && w.engine.needsFirst(it) }
            // nothing was said, shared or bought for them (one of them is in stock) - and the watched product kept its own looks
            val quiet = w.said.restocks.isEmpty() && w.sightings.isEmpty() && w.amz.begins == 0 && w.p("B0TEST0001").lastCheck > 0
            w.amz.loadFailFor = null
            w.runFor(3 * 60_000L)                                                  // (2 minutes after the failed one: again)
            val again = w.p("B0TEST0005").let { it.lastCheck > 0 && it.status != "the page did not load" && !w.engine.needsFirst(it) }
            fun made() = Regex("made since the start (\\d+)").find(w.engine.firstText())!!.groupValues[1].toInt()
            val pagesFor = made()
            w.runFor(60 * 60_000L)
            val once = made() == pagesFor && pagesFor == 6                         // five first looks and the one made again - and then none, ever
            val text = w.engine.firstText().contains("without a first look now: 0 product(s)")
            // a product added while Watching is switched off gets its first look too; with the first looks off (as until 1.1.14) none
            val w2 = World(); w2.mode = "solo"; w2.batt = 80 to true; w2.engine.firstLooksOn = { true }
            w2.store.setSettings { it.copy(watching = false) }
            w2.amz.items["B0TEST0009"] = FakeAmazon.Item(false, 59.0, "Magic: The Gathering Test Product B0TEST0009 Bundle")
            w2.store.add(Product(id = "idB0TEST0009", asin = "B0TEST0009", cap = 0.0, buy = false, watch = false))
            w2.runFor(2 * 60_000L)
            val whileOff = w2.p("B0TEST0009").lastCheck > 0
            val w3 = World(); w3.mode = "solo"; w3.batt = 80 to true
            w3.amz.items["B0TEST0009"] = FakeAmazon.Item(false, 59.0, "x"); w3.store.add(Product(id = "idB0TEST0009", asin = "B0TEST0009", cap = 0.0, buy = false, watch = false))
            w3.add("B0TEST0001", 50.0, false, stock = false); w3.runFor(10 * 60_000L)
            val offAsBefore = w3.p("B0TEST0009").lastCheck == 0L
            // the other stores' links of a product that is not watched: a first reading each (Walmart has no quick check - its page)
            val w4 = World(); w4.batt = 80 to true; w4.engine.firstLooksOn = { true }
            val sh = w4.atStore("B0TEST0001", "walmart", 100.0, buy = false, price = 89.99, storeOn = false)
            w4.store.update(w4.p("B0TEST0001").id) { it.copy(watch = false, buy = false) }
            w4.amz.items["B0TEST0008"] = FakeAmazon.Item(false, 20.0, "Magic: The Gathering Test Product B0TEST0008 Bundle"); w4.store.add(Product(id = "idB0TEST0008", asin = "B0TEST0008", cap = 30.0, buy = false, watch = true))
            w4.runFor(20 * 60_000L)
            val row = w4.row("B0TEST0001", "walmart")
            val storeRow = row.st == "in" && row.price == 89.99 && sh.places == 0 && w4.said.restocks.isEmpty() && w4.said.storeBought.isEmpty() && w4.amz.storeOpens.size == 1
            println("    295: four=$four failedOnce=$failedOnce quiet=$quiet again=$again once=$once ($pagesFor) text=$text whileOff=$whileOff offAsBefore=$offAsBefore storeRow=$storeRow (${row.st} ${row.price} opens ${w4.amz.storeOpens.size}) | ${w.engine.firstText().takeLast(160)}")
            four && failedOnce && quiet && again && once && text && whileOff && offAsBefore && storeRow
        }
        t("296_both_buy_the_lock_cannot_be_asked_and_the_pc_is_running_the_pc_orders_the_phone_does_not") {
            val A = "B0TEST0001"
            fun phone(lockReady: Boolean, pcRunning: Boolean, verdict: String? = null): World { val x = World(desk = true); x.mode = "both"
                x.race = lockReady; x.raceAnswer = null; x.pcSig = pcRunning
                x.add(A, 100.0, true, stock = true, price = 89.99)
                if (verdict != null) x.verdicts[A] = verdict to x.clock.t
                x.check(A); return x }
            // the lock cannot be asked, the PC is running and says nothing about this product: the PC is the one that orders
            val a = phone(true, true)
            val held = a.amz.places == 0 && !a.p(A).purchased && !a.p(A).attempted && a.p(A).status.contains("the PC is the one that orders")
            // ... the PC is NOT heard: this phone is on its own as far as it can tell - it orders (never locked out)
            val b = phone(true, false)
            val alone = b.amz.places == 1 && b.p(A).purchased
            // ... the PC says its own try failed: this phone orders; the PC bought it: it does not
            val c = phone(true, true, "failed"); val d = phone(true, true, "bought")
            val words = c.amz.places == 1 && d.amz.places == 0
            // the lock is not in use at all (an older PC version in the group): as before - the phone orders after the PC's silence
            val e = phone(false, true)
            val asBefore = e.amz.places == 1
            println("    296: held=$held alone=$alone words=$words asBefore=$asBefore | ${a.p(A).status.take(140)}")
            held && alone && words && asBefore
        }
        // ---------------------------------------------------------------------------------------------- 1.1.16
        // (a tester's phone, 2026-12-06, app 1.1.14: 35 products watched WITHOUT a cap - the same 11 announced "in stock" again every
        //  12 minutes; measured in these tests on 1.1.15: 6 messages an hour for a product that simply stayed in stock, and a real
        //  restock told 810 s late. The quick look called any offer "over your cap", the whole page called it in stock.)
        t("297_without_a_cap_nothing_is_told_the_two_looks_agree_and_at_msrp_it_is_told_at_once_and_once") {
            val A = "B0NOCAP0A1"; val M = "B0NOCAP0M1"; val C = "B0CAPPED01"
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add(A, 0.0, false, stock = true, price = 100.0); w.amz.lists[A] = offers(Triple("Amazon.com", 100.0, true))            // no cap, no MSRP
            w.add(C, 150.0, false, stock = true, price = 100.0); w.amz.lists[C] = offers(Triple("Amazon.com", 100.0, true))          // a cap, in stock under it
            val words = LinkedHashSet<String>(); var t = 0L
            while (t < 125 * 60_000L) { w.runFor(30_000L); t += 30_000L; words.add(w.p(A).status.replace(Regex("\\(.*"), "").trim()) }
            val a = w.p(A)
            val quiet = w.said.restocks.count { it == A } == 0 && words == setOf("in stock - no cap set") && a.inStock && !a.buyable && a.overCap
            val capped = w.said.restocks.count { it == C } == 1 && w.p(C).buyable                                                   // one message in two hours, not one a quarter of an hour
            val shared = w.sightings.count { it.first == A } == 1                                                                   // the others still hear what this phone sees - once
            // a product without a cap but with an MSRP: out of stock, then back AT its MSRP - told within one turn, once
            w.add(M, 0.0, false, stock = false, price = 455.88); w.store.update("id$M") { it.copy(msrp = 455.88) }
            w.runFor(20 * 60_000L)
            w.amz.items[M] = FakeAmazon.Item(true, 455.88, "Magic: The Gathering Test Product $M Collector Booster Box"); w.amz.lists[M] = offers(Triple("Amazon.com", 455.88, true))
            val t0 = w.clock.t; var waited = -1L
            while (w.clock.t - t0 < 30 * 60_000L) { w.runFor(5_000L); if (w.said.restocks.contains(M)) { waited = w.clock.t - t0; break } }
            w.runFor(125 * 60_000L)
            val atMsrp = waited in 0..120_000L && w.said.restocks.count { it == M } == 1
            // ... and back over its MSRP: read, never told
            val w2 = World(); w2.mode = "solo"; w2.amz.peekOn = true
            w2.add(M, 0.0, false, stock = true, price = 520.0); w2.store.update("id$M") { it.copy(msrp = 455.88) }; w2.amz.lists[M] = offers(Triple("Amazon.com", 520.0, true))
            w2.runFor(125 * 60_000L)
            val overMsrp = w2.said.restocks.isEmpty() && w2.p(M).inStock && w2.p(M).status.startsWith("in stock - no cap set")
            println("    297: quiet=$quiet $words capped=$capped (${w.said.restocks.count { it == C }}) shared=$shared (${w.sightings.count { it.first == A }}) atMsrp=$atMsrp (after ${waited / 1000} s, ${w.said.restocks.count { it == M }}x) overMsrp=$overMsrp")
            quiet && capped && shared && atMsrp && overMsrp
        }
        t("298_a_product_in_stock_that_is_not_set_to_buy_costs_no_whole_page_a_turn_and_the_check_up_is_hourly") {
            val C = "B0CAPPED01"
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add(C, 150.0, false, stock = true, price = 100.0); w.amz.lists[C] = offers(Triple("Amazon.com", 100.0, true))
            w.runFor(125 * 60_000L)
            val pages = w.engine.times.count("the product's page")
            // set to Buy: the page IS opened at once (it is needed to buy) and it is bought
            val b = World(); b.mode = "solo"; b.amz.peekOn = true
            b.add(C, 150.0, true, stock = false, price = 100.0); b.runFor(10 * 60_000L)
            b.amz.items[C] = FakeAmazon.Item(true, 100.0, "Magic: The Gathering Test Product $C Collector Booster Box"); b.amz.lists[C] = offers(Triple("Amazon.com", 100.0, true))
            b.runFor(4 * 60_000L)
            println("    298: pages in 125 min: $pages (lists ${w.amz.peeks}); set to Buy: bought=${b.said.bought.size}")
            pages in 1..3 && w.amz.peeks >= 60 && w.said.restocks == listOf(C) && b.said.bought.size == 1
        }
        t("299_amazons_pace_five_seconds_slower_when_refused_one_try_faster_after_a_day_and_a_week_when_that_fails") {
            var t = 1_800_000_000_000L
            val p = AmzPace({ t })
            val start = p.gapMs == 10_000L
            p.ok(); t += 3_600_000L
            val r1 = p.refused() && p.gapMs == 15_000L
            p.refused(); val r2 = p.gapMs == 20_000L
            t += 23 * 3_600_000L; val notYet = !p.ok() && p.gapMs == 20_000L                    // not a whole day yet
            t += 2 * 3_600_000L; val faster = p.ok() && p.gapMs == 15_000L                       // a day without a refusal: one try, 5 s faster
            t += 3_600_000L; p.refused()                                                         // that try is refused within the day: back, and a week's rest
            val back = p.gapMs == 20_000L
            t += 3 * AmzPace.DAY_MS; val held = !p.ok() && p.gapMs == 20_000L
            t += 5 * AmzPace.DAY_MS; val again = p.ok() && p.gapMs == 15_000L                    // the week is over: tried again
            t += 2 * AmzPace.DAY_MS; val more = p.ok() && p.gapMs == 10_000L                     // it held for a day: the next step
            val kept = AmzPace({ t }, p.save()).let { it.gapMs == 10_000L && it.refusals == 3L && it.text().contains("at most once every 10 s") }
            repeat(60) { p.refused() }; val capped = p.gapMs == AmzPace.MAX_MS
            // in the engine: Amazon refuses the quick look -> the gap grows, it is written down, and it is still there after a restart
            val w = World(); w.mode = "solo"; w.amz.peekOn = true; w.add("B0TEST0001", 50.0, false, stock = false)
            w.runFor(3 * 60_000L)
            w.amz.lists["B0TEST0001"] = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 300L, "len" to 6000L, "out" to mapOf("ok" to false, "why" to "robot check", "refused" to true))
            w.runFor(3 * 60_000L)
            val inEngine = w.engine.pace.gapMs == 11_000L && AmzPace({ w.clock.t }, w.store.readFile("amz_pace.json")).gapMs == 11_000L && w.engine.lightText().contains("Amazon's pace (1.1.16)")
            // ... and the looks really keep that gap
            w.amz.lists.remove("B0TEST0001"); w.add("B0TEST0002", 50.0, false, stock = false); w.add("B0TEST0003", 50.0, false, stock = false)
            w.engine.send(Engine.Cmd.StoreOpened("amazon")); val n0 = w.amz.asks.size; w.runFor(20 * 60_000L)
            val gaps = w.amz.asks.drop(n0 + 1).zipWithNext().all { (x, y) -> y - x >= 11_000L }
            println("    299: $start $r1 $r2 $notYet $faster $back $held $again $more $kept $capped engine=$inEngine gaps=$gaps")
            start && r1 && r2 && notYet && faster && back && held && again && more && kept && capped && inEngine && gaps
        }
        t("300_the_data_limit_holds_the_apps_own_looks_and_never_a_signal") {
            var t = 1_800_000_000_000L
            val b = DataBudget { t }
            val first = b.hold("normal", 0L) == 0L
            var rx = 0L
            // a steady 26 KB every 6 s is 15.6 MB an hour: over Normal (5), under High (20)
            var held = 0L; repeat(600) { t += 6_000L; rx += 26_000L; val h = b.hold("normal", rx); if (h > 0) { held++; t += h } }
            val normal = held > 100 && b.usedLastHour() <= 5L * 1024 * 1024 * 115 / 100
            val bh = DataBudget { t }; var rx2 = 0L; var heldH = 0L; bh.hold("high", rx2); repeat(600) { t += 6_000L; rx2 += 26_000L; if (bh.hold("high", rx2) > 0) heldH++ }
            val high = heldH == 0L
            val unknown = DataBudget { t }.hold("low", -1L) == 0L
            // in the engine: whole pages back to back (the quick look is not there) on the Low limit
            fun world(tier: String): World { val w = World(); w.mode = "solo"; w.amz.amzPageBytes = 341_000L; w.engine.budgetOn = true
                w.store.setSettings { it.copy(dataTier = tier) }
                (1..8).forEach { w.add("B0TEST00" + it.toString().padStart(2, '0'), 50.0, false, stock = false) }; return w }
            val lo = world("low"); lo.runFor(3 * 3_600_000L); val hi = world("high"); hi.runFor(3 * 3_600_000L)
            val loMb = lo.amz.rx / 3.0 / 1048576.0; val hiMb = hi.amz.rx / 3.0 / 1048576.0
            val limited = loMb <= 2.6 && hiMb <= 22.0 && hiMb > loMb * 3 && lo.said.last.contains("Staying inside your data limit (Low - 2 MB an hour")
            // a tracker's alert is looked at AT ONCE all the same
            val n0 = lo.amz.gotoCount; val t0 = lo.clock.t
            lo.engine.send(Engine.Cmd.Tracker("B0TEST0003", "TrackaLacker", 40.0)); lo.engine.step()
            val signal = lo.amz.gotoCount > n0 && lo.clock.t - t0 < 30_000L
            // while the limit is slowing things down, a product set to Buy is looked at more often than one that is only watched
            val pr = world("low"); pr.store.update("idB0TEST0001") { it.copy(buy = true) }; pr.runFor(6 * 3_600_000L)
            fun looks(a: String) = pr.amz.gone.count { it.endsWith("/dp/$a") }
            val others = (2..8).sumOf { looks("B0TEST00" + it.toString().padStart(2, '0')) } / 7.0
            val first2 = looks("B0TEST0001") >= others * 1.4
            println("    300b: " + (1..8).map { looks("B0TEST00" + it.toString().padStart(2, '0')) } + " all pages ${pr.amz.gotoCount} | " + pr.amz.gone.takeLast(14).map { it.takeLast(2) })
            println("    300: first=$first normal=$normal (held $held, ${b.usedLastHour() / 1024} KB) high=$high unknown=$unknown limited=$limited (${"%.1f".format(loMb)} / ${"%.1f".format(hiMb)} MB an hour) signal=$signal buyFirst=$first2 (${looks("B0TEST0001")} / ${looks("B0TEST0002")}) | ${lo.engine.lightText().lines().first { it.startsWith("Data limit") }}")
            first && normal && high && unknown && limited && signal && first2
        }
        t("301_a_quick_look_is_received_only_as_far_as_it_is_needed_and_a_whole_answer_checks_that") {
            fun o(s: String, p: Double?, pinned: Boolean = false) = ListLook.Offer(s, p, true, pinned)
            val list = listOf(o("NNU Store", 698.0, true), o("Amazon.com", 455.88), o("Shop B", 470.0), o("Shop C", 499.0), o("Shop D", 520.0), o("Shop E", 600.0))
            val cut = ListLook.early(list, 485.0)                                              // the featured offer, then from the cheapest up to the first one over the cap
            val stops = cut.size == 4 && cut.last().seller == "Shop C" && ListLook.earlyAgrees(list, 485.0)
            val noCap = ListLook.early(list, 0.0).size == 2 && ListLook.earlyAgrees(list, 0.0)  // no price that matters: the featured one and the first after it
            val unsorted = listOf(o("Shop X", 700.0, true), o("Shop Y", 650.0), o("Amazon.com", 455.88))
            val caught = !ListLook.earlyAgrees(unsorted, 485.0)                                 // Amazon's offer BEHIND a dearer one: stopping early would have missed it
            // in the engine: 9 of 10 quick looks are cut, the 10th is whole; a whole one that disagrees switches cutting off
            val w = World(); w.mode = "solo"; w.amz.peekOn = true; w.amz.peekBytes = 26_000L; w.amz.cutBytes = 5_000L
            w.add("B0TEST0001", 50.0, false, stock = false); w.amz.lists["B0TEST0001"] = offers(Triple("Shop A", 79.0, true), Triple("Shop B", 85.0, true), Triple("Shop C", 99.0, true))
            w.runFor(40 * 60_000L)
            val mostCut = w.amz.early.size >= 15 && w.amz.early.all { it.second == 50.0 } && w.amz.peeks - w.amz.early.size in 2..5 && w.p("B0TEST0001").status.startsWith("for sale over your cap (\$79.00)")
            val cheaper = w.amz.rx < w.amz.peeks * 26_000L / 3
            w.amz.lists["B0TEST0001"] = offers(Triple("Shop X", 700.0, true), Triple("Shop Y", 650.0, true), Triple("Amazon.com", 45.0, true))
            w.amz.items["B0TEST0001"] = FakeAmazon.Item(true, 45.0, "Magic: The Gathering Test Product B0TEST0001 Collector Booster Box")
            val e0 = w.amz.early.size
            w.runFor(40 * 60_000L)
            val e1 = w.amz.early.size; w.runFor(40 * 60_000L)
            val off = w.amz.early.size == e1 && e1 - e0 <= 10 && w.store.log().any { it.contains("stopping early would have missed") } && w.said.restocks == listOf("B0TEST0001")
            println("    301: stops=$stops noCap=$noCap caught=$caught mostCut=$mostCut (${w.amz.early.size} cut of ${w.amz.peeks}) cheaper=$cheaper off=$off (${e1 - e0})")
            stops && noCap && caught && mostCut && cheaper && off
        }
        t("302_what_the_network_saw_is_kept_with_the_product_and_the_newest_reading_from_anyone_is_the_one_shown") {
            val w = World(); w.mode = "solo"; w.amz.peekOn = true
            w.add("B0TEST0001", 120.0, false, stock = false); w.runFor(2 * 60_000L)
            val own = w.p("B0TEST0001").stock().first == "out"
            w.clock.t += 60_000L
            w.store.update("idB0TEST0001") { it.copy(nPr = 99.0, nAt = w.clock.t) }
            val net = w.p("B0TEST0001").stock().let { it.first == "in" && it.second == 99.0 && it.third == w.clock.t }
            w.store.update("idB0TEST0001") { it.copy(nPr = 500.0) }
            val over = w.p("B0TEST0001").stock().first == "over"
            w.runFor(3 * 60_000L)
            val newer = w.p("B0TEST0001").stock().first == "out"                              // this phone's own look came after it: that one is shown
            // a product that is not watched and has the network's reading needs no first look of its own; one without any gets ONE small quick look
            val f = World(); f.mode = "solo"; f.amz.peekOn = true; f.engine.firstLooksOn = { true }
            f.add("B0TEST0002", 0.0, false, stock = true, price = 300.0); f.add("B0TEST0003", 0.0, false, stock = true, price = 310.0)
            f.store.update("idB0TEST0002") { it.copy(watch = false, nPr = 300.0, nAt = f.clock.t) }; f.store.update("idB0TEST0003") { it.copy(watch = false) }
            f.amz.lists["B0TEST0003"] = offers(Triple("Shop A", 310.0, true))
            f.runFor(30 * 60_000L)
            val first = f.amz.peeked.count { it.first == "B0TEST0002" } == 0 && f.amz.peeked.count { it.first == "B0TEST0003" } == 1 && f.engine.times.count("the product's page") == 0 &&
                f.p("B0TEST0003").price == 310.0 && f.said.restocks.isEmpty()
            val back = Product.fromMap(w.p("B0TEST0001").copy(muted = true).toMap())!!.let { it.muted && it.nPr == 500.0 }
            println("    302: own=$own net=$net over=$over newer=$newer first=$first (${f.amz.peeked.map { it.first.takeLast(1) }}, pages ${f.amz.gotoCount}) back=$back")
            own && net && over && newer && first && back
        }
        t("303_the_relays_one_answer_at_startup_readings_are_kept_and_approved_products_join_the_central_list") {
            val w = World(); val now = w.clock.t
            w.add("B0TEST0001", 120.0, false, stock = false); w.add("B0TEST0002", 0.0, false, stock = false)
            w.store.update("idB0TEST0002") { it.copy(nAt = now - 1_000L, nPr = 77.0) }
            val r = mapOf<String, Any?>("ok" to true, "at" to now, "seen" to listOf(
                listOf("B0TEST0001", "Amazon", now - 3_600_000L, 99.5), listOf("B0TEST0001", "Amazon", now - 7_200_000L, 150.0), listOf("B0TEST0001", "Target", now - 60_000L, 89.0),
                listOf("B0TEST0002", "Amazon", now - 5_000L, 300.0), listOf("B0TEST0003", "Amazon", now + 86_400_000L, 1.0), listOf("bad", "Amazon", now, 5.0)),
                "add" to listOf(mapOf("a" to "B0NEWADD01", "n" to "New Approved Collector Booster Box", "k" to "box"), mapOf("a" to "nope"), mapOf("a" to "B0HAVEIT01", "n" to "Old")))
            val n = Catalog.takeLatest(w.store, r, now)
            val a = w.p("B0TEST0001"); val b = w.p("B0TEST0002")
            val kept = n == 1 && a.nPr == 99.5 && a.nAt == now - 3_600_000L && b.nPr == 77.0                  // the newest Amazon reading; never an older one over a newer one
            val shown = a.stock().let { it.first == "in" && it.second == 99.5 }                               // under this phone's cap: "in"
            val list = "{\"products\":[{\"a\":\"B0HAVEIT01\",\"n\":\"Old\",\"k\":\"box\"}]}"
            val merged = MiniJson.obj(Catalog.withAdds(list, w.store))!!["products"].asList().mapNotNull { it.asMap()?.get("a").asStr() }
            val joined = merged == listOf("B0HAVEIT01", "B0NEWADD01")
            val imp = Catalog.import(Catalog.withAdds(list, w.store), w.store)
            val came = imp != null && w.store.products().any { it.asin == "B0NEWADD01" && !it.watch && it.cap == 0.0 && it.kind == "box" && it.msrp == null }
            println("    303: kept=$kept ($n) shown=$shown joined=$joined ($merged) came=$came")
            kept && shown && joined && came
        }
        t("305_the_data_limit_never_stops_the_quick_look_orders_every_half_hour_the_close_watch_every_six_seconds") {
            // 1.1.17 (a tester's phone, 2026-12-08: the Normal limit used up by big things - "next look in 15 min", 79 minutes
            // without one look). The quick look of every product comes at least every 10 minutes on Low whatever the limit says.
            val w = World(); w.mode = "solo"; w.amz.peekOn = true; w.amz.peekBytes = 18_000L; w.amz.cutBytes = 18_000L; w.amz.amzPageBytes = 600_000L; w.engine.budgetOn = true
            w.store.setSettings { it.copy(dataTier = "low") }
            (1..6).forEach { w.add("B0TEST00" + it.toString().padStart(2, '0'), 50.0, false, stock = false) }
            w.runFor(30 * 60_000L)
            w.amz.rx += 40L * 1024 * 1024                              // something big was received (whole pages, a store, your orders): the hour's share is gone
            val t0 = w.clock.t; val g0 = w.amz.gotoCount
            w.runFor(2 * 3_600_000L)
            val looks = (1..6).map { n -> w.amz.peeked.filter { it.first == "B0TEST00" + n.toString().padStart(2, '0') && it.second > t0 }.map { it.second } }
            val worst = looks.maxOf { l -> (listOf(t0) + l + listOf(w.clock.t)).zipWithNext().maxOf { (a, b) -> b - a } }
            val floor = looks.all { it.size >= 9 } && worst <= 12 * 60_000L
            val bigWait = w.amz.gotoCount == g0                           // ... and no whole page meanwhile: the big things still wait for the limit
            // your orders: read every half hour, tried to buy or not (1.1.17's "twice a day when idle" was taken back in 1.1.18: that
            // reading is what a purchase is checked against, and the early warning that Amazon signed this device out)
            fun reads(tried: Boolean): Int { val x = World(); x.mode = "solo"; x.amz.peekOn = true
                x.add("B0TEST0001", 50.0, true, stock = false)
                if (tried) { x.amz.items["B0TEST0001"]!!.stock = true; x.amz.items["B0TEST0001"]!!.price = 45.0; x.amz.placeFail = 99; x.runFor(5 * 60_000L); x.amz.items["B0TEST0001"]!!.stock = false }
                var n = 0; var last = x.store.settings().ordersReadAt; val end = x.clock.t + 3 * 3_600_000L
                while (x.clock.t < end) { x.runFor(60_000L); val a = x.store.settings().ordersReadAt; if (a != last) { n++; last = a } }
                return n }
            val idle = reads(false); val after = reads(true)
            val orders = idle in 5..7 && after in 5..7
            // the close watch of a reported restock: every 6 s for its 3 minutes (the rule of 1.1.9; 1.1.17's "at the accepted pace"
            // was taken back). And a gap that grew under Amazon's robot checks before 1.1.18 (here 20 s) starts again at 10 s, once.
            val c = World(); c.store.writeFile("amz_pace.json", "{\"gap\":20000}")
            val e = Engine(c.store, c.amz, c.said, c.clock, { "wifi" }, { false }, { false }, { "solo" }, { null }, battery = { 80 to true }, rxBytes = { c.amz.rx })
            c.amz.peekOn = true; c.amz.items["B0TEST0001"] = FakeAmazon.Item(false, 99.99, "Magic: The Gathering Test Product B0TEST0001 Collector Booster Box")
            c.store.add(Product(id = "idB0TEST0001", asin = "B0TEST0001", cap = 50.0, buy = true, watch = true))
            var g = 0; var end = c.clock.t + 5 * 60_000L; while (c.clock.t < end && g++ < 100_000) e.step()
            val c0 = c.clock.t; e.send(Engine.Cmd.Tracker("B0TEST0001", "TrackaLacker", 45.0))
            g = 0; end = c.clock.t + Engine.CLOSE_FOR_MS; while (c.clock.t < end && g++ < 100_000) e.step()
            val cl = c.amz.peeked.filter { it.second >= c0 }.map { it.second }
            val closePaced = e.pace.gapMs == AmzPace.START_MS && cl.size in 16..31 && cl.zipWithNext().all { (a, b) -> b - a >= Engine.LIGHT_GAP_MS - 500 } &&
                AmzPace({ c.clock.t }, c.store.readFile("amz_pace.json")).gapMs == AmzPace.START_MS && AmzPace({ 0L }, "{\"gap\":20000,\"v\":18}").gapMs == 20_000L   // (once: a gap learned by 1.1.18 is kept)
            println("    305: floor=$floor (looks ${looks.map { it.size }}, longest wait ${worst / 60_000} min) bigWait=$bigWait orders=$orders (idle $idle, after a try $after) closePaced=$closePaced (${cl.size} looks, gap ${e.pace.gapMs / 1000} s)")
            floor && bigWait && orders && closePaced
        }
        t("306_amazons_robot_check_meets_a_fresh_watching_browser_at_once_busy_only_slows_the_pace") {
            // (the owner, 2026-12-13: "I expect that you figure out a way to prevent the issue from ever happening. Find another way")
            val A = "B0TEST0001"
            val d = Dual(); d.add(A, 50.0, false); d.run(5 * 60_000L)
            // the watching is done by the browser that is NOT signed in; the signed-in one is not asked for a list or a product's page
            val apart = d.pub.peeks >= 2 && d.w.amz.peeks == 0 && d.w.amz.gone.none { it.contains("/dp/") }
            // Amazon shows the watching browser its robot check: a fresh identity, and the very next look is answered
            d.pub.lists[A] = robot(); d.onRenew = { d.pub.lists.remove(A) }
            val pk = d.pub.peeks; d.run(4 * 60_000L)
            val freshOne = d.renews == 1 && d.pub.peeks - pk >= 2 && d.e.listLadder.on() && !d.e.listLadder.refusedNow() && d.e.pace.gapMs == 6_000L &&
                d.w.said.needYou.isEmpty() && d.w.said.needAt.isEmpty() && d.logs("Amazon is not answering") == 0 && d.w.store.log().none { it.contains("fresh identity") && ActivityLog.important(it) }
            // ... and again later: each refusal that a fresh identity answers costs nothing
            d.pub.lists[A] = robot(); d.run(4 * 60_000L); val again = d.renews == 2 && d.e.listLadder.on()
            // Amazon refuses every fresh identity too: after FRESH_MAX in a row the phone goes quiet (the rule of 1.1.17) and the pace steps once
            d.onRenew = {}; d.pub.lists[A] = robot(); val r0 = d.renews; d.run(20 * 60_000L)
            val spent = d.renews - r0 == Engine.FRESH_MAX && d.e.listLadder.refusedNow() && d.e.pace.gapMs == 11_000L && d.logs("Amazon's quick look is refused - asked again in") == 1 && d.w.said.needAt.isEmpty()
            // "busy" (503 / 429) is not the robot check: no fresh identity, nothing rests for hours - the pace goes one step slower each time
            val b = Dual(); b.add(A, 50.0, false); b.run(2 * 60_000L)
            b.pub.lists[A] = noList("no offers list in the answer", 503L); b.run(5 * 60_000L)
            val busy = b.renews == 0 && !b.e.listLadder.refusedNow() && b.e.pace.gapMs >= 16_000L && b.e.watchText().contains("said \"busy\"")
            // a phone whose browser part cannot keep a second identity: the quick looks are asked without a session instead - once
            val o = Dual(renewOk = false); o.add(A, 50.0, false); o.run(2 * 60_000L)
            o.pub.lists[A] = robot(); o.run(3 * 60_000L)
            val sessionless = o.pub.sessionlessSet == listOf(true) && o.renews == 0 && o.e.watchText().contains("WITHOUT a session")
            o.run(20 * 60_000L); val thenQuiet = o.e.listLadder.refusedNow() && o.pub.sessionlessSet.size == 1
            // a tracker's alert: the watching browser looks at once and watches the list closely - and a robot answer during that is met the same way
            val k = Dual(); k.add(A, 120.0, false, stock = true, price = 698.0); k.pub.lists[A] = offers(Triple("NNU Store", 698.0, true)); k.run(2 * 60_000L)
            val kp = k.pub.peeks; k.e.send(Engine.Cmd.Tracker(A, "TrackaLacker", 99.99)); k.e.step(); k.run(30_000L)
            val closeLooks = k.pub.peeks - kp
            k.pub.lists[A] = robot(); k.onRenew = { k.pub.lists[A] = offers(Triple("NNU Store", 698.0, true)) }; k.run(30_000L)
            val alerted = closeLooks >= 4 && k.renews == 1 && k.e.listLadder.on() && k.w.amz.peeks == 0
            // ... and when the alert ITSELF meets the robot answer (the list is asked beside the page then - found on the test phones
            // by t8j: that way still went quiet for hours): the same rule - a fresh identity, the list stays in use
            val j = Dual(); j.add(A, 120.0, false, stock = true, price = 698.0); j.pub.lists[A] = offers(Triple("NNU Store", 698.0, true)); j.run(2 * 60_000L)
            j.pub.lists[A] = robot(); j.onRenew = { j.pub.lists[A] = offers(Triple("NNU Store", 698.0, true)) }
            j.e.send(Engine.Cmd.Tracker(A, "TrackaLacker", 99.99)); j.e.step(); j.run(40_000L)
            val alertRobot = j.renews == 1 && j.e.listLadder.on() && !j.e.listLadder.refusedNow() && j.logs("Amazon is not answering") == 0 && j.e.watchText().contains("answered again after a fresh one 1")
            println("    306c: alertRobot=$alertRobot (renews ${j.renews}) | ${j.e.watchText().take(200)} | ${j.e.listLadder.text().takeLast(120)}")
            println("    306b: alerted=$alerted (close looks $closeLooks in 30 s, renews ${k.renews}) | ${k.e.watchText().take(220)}")
            println("    306: apart=$apart freshOne=$freshOne (renews ${d.renews}) again=$again spent=$spent busy=$busy (gap ${b.e.pace.gapMs}) sessionless=$sessionless thenQuiet=$thenQuiet")
            apart && freshOne && again && spent && busy && sessionless && thenQuiet && alerted && alertRobot
        }
        t("307_an_offer_amazon_shows_to_visitors_but_not_to_the_account_is_waited_for_on_the_accounts_own_list_and_bought_when_it_comes") {
            // (a test phone that was not signed in, 2026-12-13: the Hobbit box at $455.88 with Buy Now for hours - the owner's signed-in tablet never got it)
            val title = "Magic: The Gathering | The Hobbit Collector Booster Box | 12"
            fun world(): Dual { val d = Dual(); d.add(HOB, 485.0, true, stock = true, price = 698.0)                    // (the page's buy box: a reseller's $698)
                d.pub.lists[HOB] = offersO(Triple("NNU Store", 698.0, "x".repeat(40)), Triple("Amazon.com", 455.88, OID))   // visitors see Amazon's own offer
                d.w.amz.lists[HOB] = offersO(Triple("NNU Store", 698.0, "x".repeat(40)))                                    // the account's list does not carry it
                return d }
            val d = world(); d.run(4 * 60_000L)
            val said = d.logs("to visitors who are not signed in, but not to your account") == 1 && d.e.watchText().contains("$HOB at \$455.88")
            // from then on: no page is chased, the account's own small list is asked every 30 s, no "missed restock" is reported
            val g0 = d.w.amz.gone.size; val k0 = d.w.amz.peeks; d.run(5 * 60_000L)
            val waited = d.w.amz.gone.drop(g0).none { it.contains("/dp/") } && d.w.amz.peeks - k0 in 8..11 && d.w.said.problems.none { it.contains("missed restock") } && d.w.said.bought.isEmpty() && d.w.amz.begins == 0
            // Amazon offers it to the account: its page shows it - bought
            d.w.amz.lists[HOB] = d.pub.lists[HOB]!!; d.w.amz.pinItems[HOB] = FakeAmazon.Item(true, 455.88, title); d.run(60_000L)
            val bought = d.w.said.bought.size == 1 && d.w.amz.places == 1 && d.logs("Amazon offers it to your account now") == 1
            // ... or the account's list carries it and neither page shows it (the buy box stays the reseller's): the offer's own Buy Now address
            val x = world(); x.run(4 * 60_000L)
            x.w.amz.lists[HOB] = x.pub.lists[HOB]!!; x.w.amz.directItems[HOB] = FakeAmazon.Item(true, 455.88, title); x.run(60_000L)
            val direct = x.w.amz.directs == 1 && x.w.amz.gone.any { it.contains("/checkout/entry/buynow?asin=$HOB&offeringID=") && it.contains("quantity=1") } && x.w.said.bought.size == 1 && x.w.amz.places == 1
            // the offer goes: the hold ends by itself
            val y = world(); y.run(4 * 60_000L); y.pub.lists[HOB] = offersO(Triple("NNU Store", 698.0, "x".repeat(40))); y.run(60_000L)
            val gone = y.e.watchText().contains("but not to this account: none now")
            println("    307: said=$said waited=$waited (account asked ${d.w.amz.peeks - k0}x in 5 min) bought=$bought direct=$direct (${x.w.amz.directs}) gone=$gone")
            said && waited && bought && direct && gone
        }
        t("308_amazons_error_page_ends_a_try_at_once_and_the_next_way_is_tried_at_once") {
            // (the owner's tablet, 2026-12-11 10:48: Buy Now -> Amazon's /errors/500 -> 30 s of waiting -> one try; the offer stood two more minutes)
            val w = World(); w.mode = "solo"; w.add(HOB, 485.0, true, stock = true, price = 455.88)
            w.amz.errorPages = 1; val t0 = w.clock.t; w.runFor(30_000L)
            val again = w.amz.begins == 2 && w.said.bought.size == 1 && w.store.purchases().first().at - t0 < 15_000L && w.store.log().any { it.contains("Amazon stopped this checkout - trying again at once from the product's page") }
            // the page does not offer it any more (the buy box went to a reseller) while Amazon's list still has the offer: its own Buy Now address
            val v = World(); v.mode = "solo"; v.amz.peekOn = true; v.add(HOB, 485.0, true, stock = true, price = 698.0)
            v.runFor(3 * 60_000L)                                                                    // (looked at before: a reseller's $698)
            v.amz.lists[HOB] = offersO(Triple("Amazon.com", 455.88, OID), Triple("NNU Store", 698.0, "x".repeat(40)))
            v.amz.pinItems[HOB] = FakeAmazon.Item(true, 455.88, "Magic: The Gathering | The Hobbit Collector Booster Box | 12")
            v.amz.directItems[HOB] = FakeAmazon.Item(true, 455.88, "x"); v.amz.errorPages = 1; v.amz.onErrorPage = { v.amz.pinItems.remove(HOB) }
            v.runFor(3 * 60_000L)
            val direct = v.amz.begins == 1 && v.amz.directs == 1 && v.said.bought.size == 1 && v.engine.routesText().contains("by the offer's own address 1 (ordered that way 1)")
            // the offer's address is refused too, and Amazon keeps answering with its error page: a few tries in a row, never without end
            val z = World(); z.mode = "solo"; z.add(HOB, 485.0, true, stock = true, price = 455.88); z.amz.errorPages = 99; z.runFor(20_000L)
            val bounded = z.amz.begins in 2..(1 + Engine.ROUTE_TRIES) && z.said.bought.isEmpty() && z.amz.places == 0
            // nothing of this in practice mode, and an offer number is used only while it is fresh and at or under the cap
            val u = ListLook.directUrl("b0gxc89n66", OID)
            val url = u == "https://www.amazon.com/checkout/entry/buynow?asin=B0GXC89N66&offeringID=AbCdEfGh1234567890%2BxYz%2FqwertyuiopASDFGHJKL&pipelineType=Chewbacca&d=tempo&quantity=1&buyNow=1"
            val r = ListLook.read(offersO(Triple("Amazon.com", 455.88, OID), Triple("Amazon.com", 500.0, "y".repeat(30)), Triple("Shop", 455.88, "z".repeat(30)), Triple("Amazon.com", 400.0, "short")))!!
            val oid = ListLook.amazonOid(r.offers, 455.88) == OID && ListLook.amazonOid(r.offers, 400.0) == null && ListLook.amazonOid(r.offers, 1.0) == null && ListLook.amazonOid(r.offers, null) == null
            println("    308: again=$again (begins ${w.amz.begins}) direct=$direct bounded=$bounded (begins ${z.amz.begins}) url=$url oid=$oid")
            again && direct && bounded && url && oid
        }
        t("309_a_stores_sign_in_is_checked_ahead_by_the_greeting_on_its_home_page_and_only_a_plain_no_is_told") {
            // (the owner, 2026-12-13: "Verify that the buying browsers will stay signed in and not be required to sign in right at checkout time")
            val A = "B0TEST0001"
            fun world(key: String, on: Boolean = true): Pair<World, FakeShop> { val w = World(); w.batt = 80 to true
                val sh = w.atStore(A, key, 100.0, buy = true, price = 89.99, stock = false, storeOn = on); w.engine.signChecksOn = true; return w to sh }
            // not signed in at a store that is switched on for buying: told, once a day, with the store's sign-in page; nothing is pressed
            val (w, sh) = world("target"); sh.signedIn = false; w.runFor(5 * 60_000L)
            fun told(x: World, name: String) = x.said.needAt.count { it.startsWith("Sign in to $name -> ") }
            val no = told(w, "Target") == 1 && sh.greets == 1 && w.amz.gone.contains("https://www.target.com/") && w.amz.pressed.isEmpty() && w.engine.signText().contains("Target:") && w.engine.signText().contains("NOT signed in")
            w.runFor(13 * 3_600_000L); val daily = told(w, "Target") == 1 && sh.greets in 2..4                       // checked every 6 hours, told once a day
            // you sign in and close the store's window: checked again at once
            sh.signedIn = true; val g0 = sh.greets; w.engine.send(Engine.Cmd.StoreOpened("target")); w.runFor(3 * 60_000L)
            val after = sh.greets == g0 + 1 && w.engine.signText().contains("signed in - greeted by name") && Stores.signedAt(w.store).containsKey("target")
            // signed in: nothing is said. Not known (the page greets nobody and offers no sign-in): nothing is said either
            val (w2, s2) = world("target"); w2.runFor(5 * 60_000L); val yes = w2.said.needYou.isEmpty() && s2.greets == 1
            val (w3, s3) = world("target"); s3.signedIn = null; w3.runFor(5 * 60_000L); val unknown = w3.said.needYou.isEmpty() && w3.engine.signText().contains("not known") && s3.accts == 0
            // a store that is not switched on for buying here is not checked at all
            val (w4, s4) = world("target", on = false); s4.signedIn = false; w4.runFor(30 * 60_000L); val notMine = s4.greets == 0 && w4.said.needYou.isEmpty()
            // Walmart's home page tells nothing: its account page is asked. It asks for the password -> told ...
            val (w5, s5) = world("walmart"); s5.signedIn = null; s5.acctSigned = false; w5.runFor(5 * 60_000L)
            val acctNo = s5.accts == 1 && told(w5, "Walmart") == 1 && w5.amz.gone.contains("https://www.walmart.com/account")
            // ... but not when this browser was seen signed in there lately (the PC's lesson: a store asks for the password again for its
            // account pages now and then while the cart and the checkout stay signed in) - no false "sign in again"
            val (w6, s6) = world("walmart"); s6.signedIn = null; s6.acctSigned = false; Stores.markSigned(w6.store, "walmart", w6.clock.t - 3 * 86_400_000L); w6.runFor(5 * 60_000L)
            val kept = s6.accts == 1 && w6.said.needYou.isEmpty() && w6.engine.signText().contains("seen signed in here")
            val (w7, s7) = world("walmart"); s7.signedIn = null; s7.acctSigned = true; w7.runFor(5 * 60_000L); val acctYes = w7.said.needYou.isEmpty() && Stores.signedAt(w7.store).containsKey("walmart")
            // a restart of the app does not check again at once (when each store was checked is kept); on mobile data: once a day, and only
            // when you allowed the other stores there - or right after you had the store open
            val e2 = Engine(w.store, w.amz, w.said, w.clock, battery = { 80 to true }); val g1 = sh.greets
            run { val end = w.clock.t + 10 * 60_000L; var g = 0; while (w.clock.t < end && g++ < 100_000) e2.step() }
            val kept2 = sh.greets == g1 && (w.store.readFile("sign_checks.json") ?: "").contains("\"target\"")
            val (w8, s8) = world("target"); w8.net = "mobile"; s8.signedIn = false; w8.store.setSettings { it.copy(wifiOnly = true) }; w8.runFor(30 * 60_000L)
            val mobileOff = s8.greets == 0                                                             // (Wi-Fi only: nothing on mobile data)
            w8.store.setSettings { it.copy(wifiOnly = false) }; w8.runFor(5 * 60_000L); val mobileAsked = s8.greets == 1      // (1.1.19: one switch - off = the stores too)
            w8.runFor(13 * 3_600_000L); val mobileDaily0 = s8.greets == 1
            w8.runFor(12 * 3_600_000L); val mobileDaily = mobileDaily0 && s8.greets == 2
            println("    309b: kept=$kept2 mobileOff=$mobileOff mobileAsked=$mobileAsked mobileDaily=$mobileDaily (greets ${s8.greets})")
            println("    309: no=$no daily=$daily (greets ${sh.greets}) after=$after yes=$yes unknown=$unknown notMine=$notMine acctNo=$acctNo kept=$kept acctYes=$acctYes | ${w.engine.signText().take(200)}")
            no && daily && after && yes && unknown && notMine && acctNo && kept && acctYes && kept2 && mobileOff && mobileAsked && mobileDaily
        }
        t("310_best_buys_product_pages_are_not_opened_on_a_phone_its_quick_check_is_the_reading_its_own_request_starts_the_checkout") {
            val A = "B0TEST0001"; val sku = "6612345"
            fun bb(state: String, price: Double) = """[{"sku":{"skuId":"$sku","buttonState":{"buttonState":"$state","purchasable":${state == "ADD_TO_CART"}},"price":{"currentPrice":$price}}}]"""
            fun world(buy: Boolean, quick: Double = 89.99, added: Double = 89.99, f: (World, FakeShop) -> Unit = { _, _ -> }): Pair<World, FakeShop> {
                val w = World(); w.batt = 80 to true
                val sh = w.atStore(A, "bestbuy", 100.0, buy = buy, price = added, sku = sku, storeOn = buy)
                val it0 = sh.items.values.first()
                w.amz.fetch = { _, url -> if (url.contains("priceBlocks")) 200 to bb("ADD_TO_CART", quick) else 404 to "" }
                w.amz.post = { url, json -> if (url == "https://www.bestbuy.com/cart/api/v1/addToCart" && json == "{\"items\":[{\"skuId\":\"$sku\"}]}") {
                    sh.cart.add(mutableMapOf("title" to it0.title, "sku" to sku, "qty" to 1, "price" to added))
                    200 to "{\"cartCount\":1,\"cartSubTotal\":$added,\"summaryItems\":[{\"skuId\":\"$sku\",\"lineId\":\"abc-1\",\"quantity\":1,\"price\":$added}]}" } else 400 to "{}" }
                f(w, sh); w.runFor(6 * 60_000L); return w to sh }
            fun productPages(w: World) = w.amz.gone.count { it.contains("bestbuy.com/site/") }
            // set to Buy: bought - and its product page was never asked for
            val (w1, s1) = world(true)
            val bought = s1.places == 1 && w1.p(A).purchased && w1.amz.posted.size == 1 && productPages(w1) == 0 && w1.store.log().any { it.contains("BOUGHT at Best Buy") } &&
                w1.engine.routesText().contains("readings taken that way")
            // only watched: told once by the quick check's own reading - no page at all
            val (w2, s2) = world(false)
            val told = w2.said.storeRestocks == listOf("$A|Best Buy|89.99") && w2.amz.storeOpens.isEmpty() && w2.row(A, "bestbuy").let { it.st == "in" && it.price == 89.99 } && s2.places == 0 && w2.amz.posted.isEmpty()
            // Best Buy's own answer says it added the product at a price over the cap: stopped before any page, the line taken out again
            val (w3, s3) = world(true, quick = 89.99, added = 149.99)
            val over = s3.places == 0 && s3.cart.isEmpty() && w3.store.log().any { it.contains("Best Buy put it into the cart at \$149.99 - over the cap") }
            // the request is not answered at all: the product's page is the way, as before
            val (w4, s4) = world(true) { w, _ -> w.amz.post = null }
            val fallback = s4.places == 1 && productPages(w4) >= 1
            // sold out by the quick check: nothing opened, nothing asked of the cart
            val w5 = World(); w5.batt = 80 to true; val s5 = w5.atStore(A, "bestbuy", 100.0, buy = true, price = 89.99, stock = false, sku = sku)
            w5.amz.fetch = { _, _ -> 200 to bb("SOLD_OUT", 89.99) }; w5.runFor(20 * 60_000L)
            val out = w5.amz.storeOpens.isEmpty() && w5.amz.posted.isEmpty() && s5.places == 0 && w5.row(A, "bestbuy").st == "out"
            println("    310: bought=$bought (pages ${productPages(w1)}) told=$told over=$over fallback=$fallback out=$out | ${w3.store.log().lastOrNull { it.contains("not bought") }?.take(140)}")
            bought && told && over && fallback && out
        }
        t("311_a_buy_now_that_leads_nowhere_is_left_out_at_that_store_and_the_buying_browser_keeps_its_identity") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to true
            val sh = w.atStore(A, "walmart", 100.0, buy = true, price = 89.99); sh.items.values.forEach { it.buyNow = true }
            sh.buyNowDead = true; sh.placeRefused = "We couldn't place your order"
            w.runFor(40 * 60_000L)
            val bn = w.amz.pressed.count { it == "buynow" }; val tries = sh.places
            // Buy now first; after it led nowhere twice, Add to cart straight away - and Buy now is tried again only now and then
            val leftOut = tries == 3 && bn == Engine.WAY_MISSES && w.amz.pressed.count { it == "add" } == 3 && w.engine.waysText().contains("Walmart: Add to cart first")   // (three tries a restock)
            // it works again: the next time it is tried it is taken, and remembered
            // the next restock: Add to cart straight away - bought (and the file keeps what was learned)
            sh.placeRefused = null; sh.items.values.forEach { it.stock = false }; w.runFor(25 * 60_000L)
            sh.items.values.forEach { it.stock = true }; w.runFor(25 * 60_000L)
            val back = w.p(A).purchased && w.amz.pressed.count { it == "buynow" } == bn && (w.store.readFile("store_ways.json") ?: "").contains("\"walmart\":4")
            // the buying browser's identity at a store is the one it had first - whatever the watching changes to later
            val f0 = w.engine.buyFaceFor("walmart")
            w.store.writeFile("store_faces.json", "{\"walmart\":\"desktop\"}")
            val e2 = Engine(w.store, w.amz, w.said, w.clock)
            val kept = f0 == "tablet" && e2.faceFor("walmart") == "desktop" && e2.buyFaceFor("walmart") == "tablet" && e2.facesText().contains("[the buying browser: tablet]")
            println("    311: leftOut=$leftOut (Buy now pressed $bn times in $tries checkouts) back=$back kept=$kept | ${w.engine.waysText().take(160)}")
            leftOut && back && kept
        }

        // ================================================================== 1.1.19 (the owner's list of 2026-12-14)
        t("312_while_amazon_refuses_the_quick_look_every_product_keeps_its_page_looks_whatever_used_the_data_limit") {
            // (the owner's phone, 2026-12-14 01:13: "watching runs but no product was looked at for 53 min" - Amazon refused the quick
            //  look and other things had used the data limit up; and a tracker's alert at 07:57 met a phone that had not looked for hours)
            val w = World(); w.mode = "solo"; w.amz.peekOn = true; w.batt = 80 to true
            w.add("B0TEST0001", 50.0, false, stock = false); w.add("B0TEST0002", 50.0, true, stock = false); w.runFor(3 * 60_000L)
            listOf("B0TEST0001", "B0TEST0002").forEach { w.amz.lists[it] = mapOf("id" to "x", "done" to true, "status" to 200L, "ms" to 300L, "len" to 6000L, "out" to mapOf("ok" to false, "why" to "robot check", "refused" to true)) }
            w.runFor(2 * 60_000L)
            w.amz.rx += 200L * 1024 * 1024                    // something else used 200 MB: the data limit holds everything back for a long time
            val g0 = w.amz.gone.size; val t0 = w.clock.t
            val at = ArrayList<Long>(); var seen = g0
            while (w.clock.t < t0 + 120 * 60_000L) { w.runFor(30_000L); if (w.amz.gone.size > seen) { at.add(w.clock.t); seen = w.amz.gone.size } }
            val pages = w.amz.gone.drop(g0).filter { it.contains("/dp/") }
            val longest = (listOf(t0) + at + listOf(w.clock.t)).zipWithNext().maxOf { (a, b) -> b - a }
            val never = pages.size >= 20 && longest <= 8 * 60_000L                       // never none: a page at least every few minutes (it was: 53 minutes of nothing)
            val notMore = pages.size <= 40                                               // never more than the limit pays for (1.1.15: back to back - 23 GB)
            val both = pages.count { it.contains("B0TEST0002") } >= pages.count { it.contains("B0TEST0001") } && pages.any { it.contains("B0TEST0001") }      // the one that is only watched too; Buy first
            // an alert is looked at AT ONCE all the same - the data limit and the refusal do not hold it
            val g1 = w.amz.gone.size
            w.engine.send(Engine.Cmd.Tracker("B0TEST0001", "Trackalacker", 40.0, at = w.clock.t)); w.runFor(3_000L)
            val alertNow = w.amz.gone.drop(g1).any { it.contains("B0TEST0001") }
            val words = !w.said.last.contains("PC") && w.engine.lightText().contains("Amazon's pages while the quick look does not work")
            // the page floor follows the data limit and what a page really costs
            val f = Engine.pageFloorMs("normal", 0, 0); val fl = Engine.pageFloorMs("low", 0, 0); val fh = Engine.pageFloorMs("high", 0, 0)
            val floors = f in 240_000L..270_000L && fl in 600_000L..680_000L && fh in 60_000L..70_000L && Engine.pageFloorMs("normal", 10L * 100 * 1024, 10) < f && Engine.pageFloorMs("high", 3L * 10 * 1024, 3) == 30_000L
            println("    312: never=$never (${pages.size} pages in 2 h, longest gap ${longest / 1000} s) notMore=$notMore both=$both alertNow=$alertNow words=$words floors=$floors ($fl $f $fh) | ${w.said.last}")
            never && notMore && both && alertNow && words && floors
        }
        t("313_amazons_check_on_the_watching_browsers_page_goes_through_three_ways_before_you_are_asked_anything") {
            val A = "B0TEST0001"
            val d = Dual(renewOk = false); d.add(A, 50.0, false); d.run(2 * 60_000L)
            d.pub.lists[A] = robot()                                       // the quick look is refused, so pages are looked at ...
            d.pub.items[A]!!.captcha = true                                // ... and the watching browser's page meets Amazon's check
            d.run(40 * 60_000L)
            val third = d.e.lightText().contains("the page's way now: the signed-in browser") && d.w.amz.gone.any { it.contains("/dp/$A") }
            val quiet = d.w.said.needYou.isEmpty() && d.w.said.needAt.isEmpty()                 // the signed-in browser reads it: nothing is asked of you
            val read = d.w.p(A).status.contains("out of stock") || d.w.p(A).lastCheck > 0
            // only when the LAST way meets the check too are you asked (once)
            d.w.amz.items[A]!!.captcha = true; d.run(20 * 60_000L)
            val asked = d.w.said.needAt.count { it.startsWith("Amazon wants to check it's you") } == 1
            // six hours later the first way is tried again by itself
            d.w.amz.items[A]!!.captcha = false; d.pub.items[A]!!.captcha = false; d.w.store.setSettings { it.copy(cooldownUntil = 0, cooldownStreak = 0) }
            d.run(7 * 3_600_000L)
            val back = d.e.lightText().contains("the page's way now: the watching browser as a tablet")
            println("    313: third=$third quiet=$quiet read=$read asked=$asked back=$back | ${d.e.lightText().substringAfter("Amazon's pages while").take(260)}")
            third && quiet && read && asked && back
        }
        t("314_a_warning_is_one_short_line_with_its_own_answer_one_per_matter_and_what_you_answered_is_kept") {
            val w = World(); val st = w.store
            // the owner's phone: three warnings of 1.1.18 for one product (the same matter, other words each time) -> one, short
            fun old(n: Int, title: String) = mapOf("id" to "w$n", "a" to "B09M8WPGK1", "n" to "Kamigawa: Neon Dynasty Collector Booster Box", "t" to 1000L + n,
                "x" to "Amazon now shows this product under another product number (B09NBZQ2RG: \"$title\"). Its price and stock are read there. Nothing is bought from it until you change its link (on your PC, or remove it here and add it again from that page).")
            st.writeFile(Warnings.FILE, MiniJson.write(mapOf("items" to listOf(old(1, "Magic The Gathering Kamigawa"), old(2, "Magic: The Gathering Kamigawa Neon"), old(3, "MTG Kamigawa"),
                mapOf("id" to "w4", "a" to "B0TEST0009", "n" to "Box", "t" to 5L, "x" to "Target says its page for this product does not exist any more (\"Product not found\"). If Target sells it under a new page, change that link on your PC (or remove the product here and add it again). Nothing was changed by itself."),
                mapOf("id" to "w5", "a" to "B0TEST0008", "n" to "Box 8", "t" to 6L, "x" to "No cap set: no restock message for this product - except when it comes back at or under its MSRP (\$99.99). It is still watched."),
                mapOf("id" to "w6", "a" to "B0TEST0007", "n" to "Box 7", "t" to 7L, "x" to "When this device was linked with your PC: its price cap is now \$90.00, the lower of the two (this device had \$100.00, your PC had \$90.00); Buy was switched off: it was on only on this device.")))))
            val k = Warnings.kept(st)
            val one = k.count { it.asin == "B09M8WPGK1" } == 1 && k.first { it.asin == "B09M8WPGK1" }.let { it.kind == Warnings.MOVED && it.arg == "B09NBZQ2RG" && it.text == "Amazon moved this product's page" }
            val kinds = k.size == 4 && k.first { it.asin == "B0TEST0009" }.let { it.kind == Warnings.GONE && it.arg == "target" && it.text == "Target: product page not found" } &&
                k.first { it.asin == "B0TEST0008" }.let { it.kind == Warnings.NOCAP && it.text == "No price cap - no restock alerts" } && k.first { it.asin == "B0TEST0007" }.kind == Warnings.LINK && Warnings.noCap(st, "B0TEST0008")
            val short = k.all { Brief.ok(it.text) } && Stores.ALL.all { Brief.ok(Warnings.words(Warnings.GONE, it.key)) } && Brief.ok(Warnings.words(Warnings.LINK, "", "cap \$12,345.00, Buy off"))
            // "Clear" on a matter that is asked once = "keep": it is not raised again - ever
            val moved = k.first { it.kind == Warnings.MOVED }
            Warnings.clear(st, moved.id)
            val again = Warnings.add(st, "B09M8WPGK1", "Kamigawa", Warnings.words(Warnings.MOVED, "B09NBZQ2RG"), 9_000, Warnings.MOVED, "B09NBZQ2RG")
            val notAgain = again == "" && Warnings.kept(st).none { it.kind == Warnings.MOVED } && Warnings.answer(st, Warnings.MOVED, "B09M8WPGK1", "B09NBZQ2RG") == "keep"
            // ... a NEW number for the same product is a new matter: asked once more
            val newOne = Warnings.add(st, "B09M8WPGK1", "Kamigawa", Warnings.words(Warnings.MOVED, "B0NEWNEW01"), 9_500, Warnings.MOVED, "B0NEWNEW01").isNotEmpty() &&
                Warnings.add(st, "B09M8WPGK1", "Kamigawa", "other words", 9_600, Warnings.MOVED, "B0NEWNEW01") == Warnings.kept(st).first { it.kind == Warnings.MOVED }.id
            // "Clear all" keeps the answers too; the no-cap sign may come back (its cause can)
            Warnings.clear(st, "all")
            val allKept = Warnings.kept(st).isEmpty() && Warnings.add(st, "B0TEST0009", "Box", "x", 9_700, Warnings.GONE, "target") == "" && Warnings.add(st, "B0TEST0008", "Box 8", Warnings.words(Warnings.NOCAP, ""), 9_800, Warnings.NOCAP, "").isNotEmpty()
            // a store's missing page: "Stop watching here" - that link is not looked at any more on this device; "Change link" - yours is used
            val A = "B0TEST0001"
            val x = World(); x.batt = 80 to true; val shop = x.atStore(A, "target", 100.0, buy = false, price = 89.99, stock = false)
            x.runFor(15 * 60_000L); val looked0 = x.amz.storeOpens.size
            val wid = Warnings.add(x.store, A, "Box", Warnings.words(Warnings.GONE, "target"), x.clock.t, Warnings.GONE, "target")
            x.engine.warnAnswer(wid, "off"); x.runFor(60 * 60_000L)
            val off = looked0 >= 1 && x.amz.storeOpens.size == looked0 && x.engine.storeOffAt(A, "target") && Warnings.kept(x.store).isEmpty()
            val x2 = World(dir0 = x.dir); val offKept = x2.engine.storeOffAt(A, "target")                                  // (kept across a restart)
            val badLink = !x.engine.storeLinkSet(A, "target", "https://www.walmart.com/ip/Something/123") && !x.engine.storeLinkSet(A, "target", "http://www.target.com/p/x/-/A-1") &&
                !x.engine.storeLinkSet(A, "target", "https://www.target.com/login") && !x.engine.storeLinkSet(A, "target", "not a link")
            val mine = "https://www.target.com/p/the-hobbit-collector-booster-box-new/-/A-1009999999"
            shop.items[mine] = FakeShop.Item("Magic: The Gathering The Hobbit Collector Booster Box (12 Packs)", "1009999999", 79.99, false)
            val set = x.engine.storeLinkSet(A, "target", mine) && Stores.links(x.p(A)).single().url == mine && !x.engine.storeOffAt(A, "target")
            x.runFor(30 * 60_000L)
            val used = x.amz.storeOpens.any { it.first == mine } || x.amz.gone.any { it == mine }
            Stores.linkOver = emptyMap()
            println("    314: one=$one kinds=$kinds short=$short notAgain=$notAgain newOne=$newOne allKept=$allKept off=$off offKept=$offKept badLink=$badLink set=$set used=$used | ${k.map { it.kind + ":" + it.text }}")
            one && kinds && short && notAgain && newOne && allKept && off && offKept && badLink && set && used
        }
        t("315_a_price_far_out_of_a_products_own_range_does_not_stretch_the_bar_and_is_not_what_the_network_saw") {
            // (the owner's Kamigawa box: cap $350, TCG about $330, one store's wrong tag $9,999 - the bar ran to $12,500)
            val (lo, hi) = CapStep.range(529.99, 350.0, null, 331.5, listOf(9999.0, 529.99, 489.0))
            val bar = hi <= 700.0 && lo in 200.0..260.0
            val asBefore = CapStep.range(455.88, 485.0, 455.88, 520.0, listOf(499.0, 679.45)) == CapStep.range(455.88, 485.0, 455.88, 520.0, listOf(499.0, 679.45, 99_999.0).filter { it < 100000 }) &&
                CapStep.range(455.88, 485.0, 455.88, 520.0, listOf(499.0, 679.45)).second >= 849.0          // a reseller's $679 is in range: the bar still shows it
            val rule = PriceSense.out(9999.0, listOf(350.0, 331.5, 529.99)) && !PriceSense.out(1000.0, listOf(350.0, 331.5, 529.99)) && PriceSense.out(1700.0, listOf(350.0, 331.5, 529.99)) &&
                !PriceSense.out(9999.0, emptyList()) && !PriceSense.out(null, listOf(1.0)) && PriceSense.sane(listOf(9999.0, 9998.0, 400.0), listOf(350.0, 330.0)) == listOf(400.0) &&
                !PriceSense.out(350.0, listOf(100.0)) && PriceSense.out(1500.0, listOf(100.0)) &&          // (one other figure alone is thin ground: only 10 times over it is out)
                PriceSense.sane(listOf(455.0), emptyList()) == listOf(455.0)
            val p = Product(id = "k", asin = "B09M8WPGK1", name = "Kamigawa: Neon Dynasty Collector Booster Box", cap = 350.0, tcg = 331.5, others = listOf(
                linkedMapOf<String, Any?>("s" to "Walmart", "u" to "https://www.walmart.com/ip/x/1", "pr" to 9999.0), linkedMapOf<String, Any?>("s" to "Target", "u" to "https://www.target.com/p/x/-/A-1", "pr" to 529.99)))
            val forP = PriceSense.outFor(p, 9999.0, "walmart") && !PriceSense.outFor(p, 529.99, "target") && (CapStep.high(p, listOf(1L to 360.0)) ?: 0.0) <= 600.0
            // another Restalker's sighting at such a price: not kept as "what the network saw", nobody looks because of it
            val w = World(); w.mode = "solo"; w.add("B0TEST0001", 120.0, false, stock = false)
            w.store.update(w.p("B0TEST0001").id) { it.copy(msrp = 99.99, tcg = 110.0) }
            val g0 = w.amz.gone.size
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001", 9999.0)); w.engine.step()
            val notKept = w.p("B0TEST0001").nPr == null && w.amz.gone.size == g0
            w.engine.send(Engine.Cmd.Crowd("B0TEST0001", 105.0)); w.engine.step()
            val kept = w.p("B0TEST0001").nPr == 105.0
            println("    315: bar=$bar ($lo..$hi) asBefore=$asBefore rule=$rule forP=$forP notKept=$notKept kept=$kept")
            bar && asBefore && rule && forP && notKept && kept
        }
        t("316_a_trackers_alert_heard_by_another_restalker_makes_this_phone_look_and_is_not_taken_for_a_sighting") {
            val A = "B0TEST0001"
            val now = 1_800_000_000.0
            val hint = Crowd.clean(mapOf("v" to 1.0, "c" to "aaaaaaaaaaaa", "k" to "s", "a" to A, "s" to "Amazon", "st" to "in", "t" to now, "p" to 89.99, "src" to "t"), now)
            val plain = Crowd.clean(mapOf("v" to 1.0, "c" to "aaaaaaaaaaaa", "k" to "s", "a" to A, "s" to "Amazon", "st" to "in", "t" to now, "p" to 89.99), now)
            val marked = hint?.hint == true && plain?.hint == false && hint.p == 89.99
            val w = World(); w.mode = "solo"; w.add(A, 120.0, false, stock = false)
            val cs = CrowdState(w.store) { w.clock.t }
            fun ev(id: String, src: String?) = mapOf<String, Any?>("id" to id, "event" to "message", "message" to MiniJson.write(
                linkedMapOf<String, Any?>("v" to 1, "c" to "bbbbbbbbbbbb", "k" to "s", "a" to A, "s" to "Amazon", "st" to "in", "t" to w.clock.t / 1000.0, "p" to 89.99).also { if (src != null) it["src"] = src }))
            val got = ArrayList<Boolean>()
            cs.takeRelay(listOf(ev("1", "t")), setOf(A)) { a -> got.add(cs.lastHint[a] == true); w.engine.send(Engine.Cmd.Crowd(a, cs.lastPrice[a], cs.lastHint[a] == true)); true }
            w.engine.step()
            val looked = got == listOf(true) && w.amz.gone.any { it.contains(A) } && w.p(A).nPr == null &&                 // looked at, and NOT kept as "the network saw it at $89.99"
                w.store.log().any { it.contains("a tracker alerted another Restalker - looking now") } &&
                Store.shown(w.store.log()).any { it.contains("alerted - gone when this phone looked (another Restalker's tracker alerted)") }
            // a real sighting is still one
            w.clock.t += 3 * 60_000L
            cs.takeRelay(listOf(ev("2", null)), setOf(A)) { a -> w.engine.send(Engine.Cmd.Crowd(a, cs.lastPrice[a], cs.lastHint[a] == true)); true }
            w.engine.step()
            val sighting = w.p(A).nPr == 89.99 && cs.lastHint[A] == false
            println("    316: marked=$marked looked=$looked sighting=$sighting")
            marked && looked && sighting
        }
        t("317_activity_counts_a_products_restocks_by_day_and_says_who_noticed_each") {
            val P = "The Hobbit Collector Booster Box"
            fun l(d: String, t: String, x: String) = "$d $t:00  $x"
            val lines = listOf(
                l("12-13", "22:10", "$P: in stock at \$455.88 - you were sent a message."),
                l("12-14", "00:18", "$P: alerted - gone when this phone looked (Trackalacker alerted first)."),
                l("12-14", "07:57", "$P: alerted - gone when this phone looked (Trackalacker alerted first)."),
                l("12-14", "08:30", "$P: in stock at \$455.88 (Trackalacker alerted first) - you were sent a message."),
                l("12-14", "09:40", "$P: in stock at \$455.88 (another Restalker spotted it first) - you were sent a message."),
                l("12-14", "10:50", "$P: in stock at \$449.00 - you were sent a message."),
                l("12-14", "11:05", "$P: alerted - gone when this phone looked (another Restalker's tracker alerted)."),
                l("12-14", "12:00", "$P: in stock at \$455.88 (Trackalacker alerted first) - buying it now."),
                l("12-14", "12:00", "$P: CHECKOUT started at \$455.88 (cap \$485.00)."),
                l("12-14", "12:01", "$P: BOUGHT at \$455.88 - order 111-1 (in your Amazon orders)."),
                l("12-14", "13:10", "$P: in stock at Target at \$449.99 - you were sent a message."))
            val keptAll = lines.all { ActivityLog.important(it) }
            val days = ActivityLog.eventsByDay(ActivityLog.events(lines))
            val today = days.first { it.first == "12-14" }.second
            val seen = today.first { it.text.startsWith("In stock \$") && it.text.contains("× today") }
            val gone = today.first { it.text.startsWith(ActivityLog.GONE) }
            val counted = seen.count == 3 && seen.text.contains("3× today") && seen.times == listOf("10:50", "09:40", "08:30") && seen.time == "10:50" &&
                seen.src.contains("this phone 1") && seen.src.contains("tracker app 1") && seen.src.contains("another user 1")
            val goneOne = gone.count == 3 && gone.src.contains("tracker app 2") && gone.src.contains("another user's tracker 1") && gone.text == ActivityLog.GONE + " · 3× today"
            val bought = today.count { it.text.contains("bought at \$455.88") && it.tone == 1 && it.src == "tracker app" } == 1                 // a restock with a checkout stays an entry of its own
            val shop = today.count { it.text.startsWith("In stock at Target") && it.count == 1 && it.src == "this phone" } == 1                // another store's is kept apart
            val yesterday = days.first { it.first == "12-13" }.second.single().let { it.count == 1 && it.src == "this phone" && !it.text.contains("×") }
            val few = today.size == 4
            val src = ActivityLog.source("in stock at \$1 (your PC spotted it first)") == "your PC" && ActivityLog.source("in stock") == "this phone"
            println("    317: kept=$keptAll counted=$counted goneOne=$goneOne bought=$bought shop=$shop yesterday=$yesterday few=$few (${today.size}) src=$src | ${today.map { it.time + " " + it.text + " [" + it.src + "]" }}")
            keptAll && counted && goneOne && bought && shop && yesterday && few && src
        }
        t("318_watch_hours_are_typed_and_tracker_apps_are_the_only_apps_that_are_read") {
            val WH = WatchHours
            val times = WH.parse("10:30 pm") == 22 * 60 + 30 && WH.parse("10.30PM") == 22 * 60 + 30 && WH.parse("22:30") == 22 * 60 + 30 && WH.parse("2230") == 22 * 60 + 30 && WH.parse("7") == 420 &&
                WH.parse("7am") == 420 && WH.parse("12 am") == 0 && WH.parse("12pm") == 720 && WH.parse(" 6:05 a ") == 365 && WH.parse("0:00") == 0 && WH.parse("23:59") == 1439
            val notTimes = listOf("", "24:00", "13pm", "7:60", "0am", "half past", "10:3", "-1", "7:5pm x").all { WH.parse(it) == null }
            val back = listOf(0, 365, 420, 720, 1350, 1439).all { WH.parse(WH.label(it)) == it }                     // what the field shows is read back as the same time
            val T = TrackerApps
            val apps = T.known("com.trackalacker.app") && T.known("com.pricklyfish.hotstock") && T.known("io.typa.restock") && !T.known("com.restalker.mobile") &&
                listOf("com.whatsapp", "com.google.android.gm", "com.discord", "com.robinhood.android", "com.samsung.android.messaging", "com.chase.sig.android", "com.android.vending").none { T.known(it) }
            val names = T.byName("TYPA - Restock Alerts") && T.byName("PokeWatcher") && T.byName("In-Stock Tracker") && T.byName("Restockd") &&
                listOf("Messages", "Gmail", "Stocks", "Robinhood", "Discord", "WhatsApp", "Chase", "Calendar").none { T.byName(it) }
            println("    318: times=$times notTimes=$notTimes back=$back apps=$apps names=$names")
            times && notTimes && back && apps && names
        }
        t("319_a_stores_sign_in_window_has_three_ways_and_cannot_ship_words_are_not_your_problem") {
            val w = World(); val st = w.store
            val first = SignWays.wayOf(st, "target") == 0
            val n1 = SignWays.stalled(st, "target", 0); val n2 = SignWays.stalled(st, "target", 1); val n3 = SignWays.stalled(st, "target", 2)
            val order = n1 == 1 && n2 == 2 && n3 == null && SignWays.wayOf(st, "target") == 0 && SignWays.wayOf(st, "walmart") == 0        // every way tried: it starts over - a store may have mended its page
            SignWays.stalled(st, "target", 0); SignWays.worked(st, "target", 1)
            val kept = SignWays.wayOf(st, "target") == 1 && SignWays.wayOf(World(dir0 = w.dir).store, "target") == 1 && SignWays.stalled(st, "target", 1) == 2
            val words = SignWays.text(st).contains("Target: way 3") && SignWays.text(st).contains("Walmart: way 1")
            // Amazon's "cannot be shipped" words at the checkout: not a matter for you - the next way at once, and it is bought
            val A = "B0TEST0001"
            val b = World(); b.mode = "solo"; b.add(A, 120.0, true, stock = true, price = 99.99)
            b.amz.shipBlocks = 1; val t0 = b.clock.t; b.runFor(60_000L)
            val bought = b.p(A).purchased && b.amz.begins == 2 && b.said.needYou.isEmpty() && b.said.needAt.isEmpty() && b.store.purchases().first().at - t0 < 20_000L &&
                b.store.log().any { it.contains("Amazon stopped this checkout - trying again at once") } && b.store.log().none { it.contains("your address") || it.contains("delivery address") }
            // ... and when every way meets them: it ends as a checkout that did not finish - never "check your address"
            val z = World(); z.mode = "solo"; z.add(A, 120.0, true, stock = true, price = 99.99); z.amz.shipBlocks = 99; z.runFor(30_000L)
            val bounded = !z.p(A).purchased && z.amz.begins in 2..4 && z.said.needYou.none { it.contains("address", true) }
            println("    319: first=$first order=$order ($n1 $n2 $n3) kept=$kept words=$words bought=$bought (begins ${b.amz.begins}) bounded=$bounded (begins ${z.amz.begins}, said ${z.said.needYou.map { it.take(50) }})")
            first && order && kept && words && bought && bounded
        }
        t("320_every_alert_is_one_short_line_whatever_the_product_or_the_store") {
            // (owner, 2026-12-14: "What is 'too long'? You need to be able to define this so that it can be universally applied" -
            //  the problem in at most Brief.MAX letters, the product's name on its own line, one button)
            val lines = listOf("Amazon wants to check it's you", "x".repeat(200), "Checkout at GameStop is not finishing because the page did not answer in time",
                "Sign in to Best Buy", "  two   spaces\nand a line break. ", "A".repeat(40), "A".repeat(41), "word ".repeat(20))
            val cut = lines.all { Brief.ok(Brief.line(it)) } && Brief.line("Sign in to Best Buy") == "Sign in to Best Buy" && Brief.line("A".repeat(40)).length == 40 &&
                Brief.line("A".repeat(41)).endsWith("…") && Brief.line("  two   spaces\nand a line break. ") == "two spaces and a line break" && !Brief.line("word ".repeat(20)).contains("  ")
            // every title any test of this run raised - with every store's name where a store is named - is short enough AS WRITTEN (not cut)
            val titles = allTitles.toList()
            val long = titles.filter { !Brief.ok(it) }
            val enough = titles.size >= 8
            println("    320: cut=$cut titles=${titles.size} tooLong=$long | $titles")
            cut && enough && long.isEmpty()
        }
        // ---------------- 1.1.20: the project's home, the central settings, links for everyone
        t("321_every_file_of_the_home_has_two_addresses_and_the_second_is_used_when_the_first_fails") {
            val ways = Home.ways("mobile/catalog.json")
            val two = ways.size == 2 && ways[0] == Home.RAW + "mobile/catalog.json" && ways[1] == Home.FORWARD + "mobile/catalog.json" && ways.all { it.startsWith("https://") } &&
                !ways.any { it.contains("stevenmanuel") } && java.net.URI(ways[0]).host != java.net.URI(ways[1]).host
            val asked = ArrayList<String>()
            val first = Home.fetch("mobile/catalog.json", { u -> asked.add(u); "{\"products\": []}" }) == "{\"products\": []}" && asked.size == 1
            asked.clear()
            val second = Home.fetch("mobile/catalog.json", { u -> asked.add(u); if (u.startsWith(Home.RAW)) throw java.io.IOException("answer 404") else "{\"ok\": 1}" }) == "{\"ok\": 1}" && asked.size == 2
            // (an error page or a sign-in page that answers "200" is not the file either)
            val notPage = Home.fetch("mobile/catalog.json", { u -> if (u.startsWith(Home.RAW)) "<html>Not found</html>" else "{\"ok\": 2}" }) == "{\"ok\": 2}"
            val both = try { Home.fetch("mobile/catalog.json", { throw java.io.IOException("no internet") }); false } catch (e: java.io.IOException) { true }
            val bothPages = try { Home.fetch("mobile/catalog.json", { "<html></html>" }); false } catch (e: java.io.IOException) { true }
            println("    321: two=$two first=$first second=$second notPage=$notPage both=$both bothPages=$bothPages")
            two && first && second && notPage && both && bothPages
        }
        fun ecPair(): java.security.KeyPair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        fun signedFile(kp: java.security.KeyPair, settings: String): String {
            val sig = java.security.Signature.getInstance("SHA256withECDSA").run { initSign(kp.private); update(settings.toByteArray(Charsets.UTF_8)); sign() }
            return MiniJson.write(linkedMapOf("d" to settings, "s" to java.util.Base64.getEncoder().encodeToString(sig)))
        }
        fun pubOf(kp: java.security.KeyPair) = java.util.Base64.getEncoder().encodeToString(kp.public.encoded)
        t("322_central_settings_only_a_file_signed_by_restalkers_key_counts_and_every_value_stays_inside_its_limits") {
            Central.reset()
            val kp = ecPair(); val pub = pubOf(kp); val other = ecPair()
            val st = Store(kotlin.io.path.createTempDirectory("rkc").toFile()) { 1_800_000_000_000L }
            val builtIn = Central.num("alert_len", 40, 30, 80) == 40L && !Central.off("buy_target") && Central.trackerApps().isEmpty() && Central.addr("target", "signin", "target.com") == null
            val body = """{"v":1,"n":5,"num":{"alert_len":60,"list_quiet_min":100000,"page_kb":-3,"price_out_x10":2.5,"amz_way_back_min":"soon"},"off":["buy_target","trackers"],
                "stores":{"target":{"signin":"https://www.target.com/login/new","cart":"https://evil.example/cart","orders":"http://www.target.com/orders"},
                          "walmart":{"signin":"https://walmart.com.evil.example/login","cart":"https://www.walmart.com@evil.example/cart","orders":"https://www.walmart.com:8443/orders"}},
                "trackers":[{"p":"com.example.restocks","n":"Restock <b>Pro</b>"},{"p":"Not A Package"},{"p":"com.restalker.mobile","n":"x"}],"tracker_words":["stock informer","x","drop(.*)"],
                "master":{"off":["buy_amazon"]}}"""
            val good = signedFile(kp, body)
            // not signed by Restalker's key, changed after signing, not the file at all: nothing changes
            val refused = !Central.take(st, signedFile(other, body), false, 10L, pub) && !Central.take(st, good.replace("buy_target", "buy_amazon"), false, 10L, pub) &&
                !Central.take(st, "<html>Not found</html>", false, 10L, pub) && !Central.take(st, null, false, 10L, pub) && !Central.take(st, "{}", false, 10L, pub) &&
                !Central.take(st, signedFile(kp, """{"v":2,"n":9,"off":["buy_target"]}"""), false, 10L, pub) && !Central.off("buy_target") && Central.serial == 0L && st.readFile(Central.FILE) == null
            val taken = Central.take(st, good, false, 20L, pub) && Central.serial == 5L
            // numbers: inside the limits only (a whole number); everything else keeps the built-in value
            val nums = Central.num("alert_len", 40, 30, 80) == 60L && Central.num("list_quiet_min", 30, 5, 240) == 30L && Central.num("page_kb", 360, 60, 2000) == 360L &&
                Central.num("price_out_x10", 30, 15, 100) == 30L && Central.num("amz_way_back_min", 360, 30, 1440) == 360L && Central.num("never_named", 7, 1, 9) == 7L &&
                Brief.MAX == 60 && ListLadder.REF_START_MS == 30 * 60_000L && PriceSense.TIMES == 3.0
            val offs = Central.off("buy_target") && Central.off("trackers") && !Central.off("buy_amazon") && !Central.off("watch_target")
            // a store's address: https and that store's own address only
            val addrs = Stores.byKey("target")!!.signin == "https://www.target.com/login/new" && Stores.byKey("target")!!.cart == "https://www.target.com/cart" &&
                Stores.byKey("target")!!.orders == "https://www.target.com/orders" && Stores.byKey("walmart")!!.signin == "https://www.walmart.com/account/login" &&
                Stores.byKey("walmart")!!.cart == "https://www.walmart.com/cart" && Stores.byKey("walmart")!!.orders == "https://www.walmart.com/orders"
            val apps = Central.trackerApps() == listOf("com.example.restocks" to "Restock bPro/b".replace("/", "")) || Central.trackerApps().map { it.first } == listOf("com.example.restocks")
            val trk = TrackerApps.known("com.example.restocks") && TrackerApps.known("com.trackalacker.app") && !TrackerApps.known("com.whatsapp") && TrackerApps.ALL.size == 3 &&
                TrackerApps.byName("Stock Informer UK") && !TrackerApps.byName("Xylophone") && !TrackerApps.byName("drop it") && Central.trackerWords() == listOf("stock informer")
            // the owner's devices first: their part of the file counts only there
            val notMaster = !Central.off("buy_amazon")
            Central.reset(); Central.load(st, true, pub)
            val master = Central.off("buy_amazon") && !Central.off("buy_target") && Central.serial == 5L
            // kept across a restart; an older file than the one in force is not taken (no going back); a newer one is
            Central.reset(); Central.load(st, false, pub)
            val kept = Central.off("buy_target") && Central.serial == 5L
            val noBack = !Central.take(st, signedFile(kp, """{"v":1,"n":4}"""), false, 30L, pub) && Central.off("buy_target")
            val newer = Central.take(st, signedFile(kp, """{"v":1,"n":6}"""), false, 40L, pub) && !Central.off("buy_target") && Brief.MAX == 40 && Stores.byKey("target")!!.signin == "https://www.target.com/account"
            // the app's own built-in key is a real key, and a file signed by another key is nothing to it
            val realKey = try { java.security.KeyFactory.getInstance("EC").generatePublic(java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(Central.PUB))); true } catch (e: Exception) { false }
            // ... and the file the project's home serves right now IS signed by it (made by another tool than this test) and changes nothing
            val shippedText = listOf(System.getProperty("rk.links")?.let { java.io.File(it).parentFile }, java.io.File("../../mobile"), java.io.File("../mobile"), java.io.File("mobile"))
                .firstNotNullOfOrNull { d -> try { d?.let { java.io.File(it, "central.signed") }?.takeIf { it.isFile }?.readText() } catch (e: Exception) { null } }
            val shipped = Central.open(shippedText)?.let { (it["n"].asLong() ?: 0L) >= 1L } == true
            Central.reset()
            val ownKeyOnly = !Central.take(st, good, false, 50L) && !Central.off("buy_target")
            Central.reset()
            println("    322: builtIn=$builtIn refused=$refused taken=$taken nums=$nums offs=$offs addrs=$addrs apps=$apps trk=$trk notMaster=$notMaster master=$master kept=$kept noBack=$noBack newer=$newer realKey=$realKey ownKeyOnly=$ownKeyOnly")
            println("    322: shipped=$shipped")
            builtIn && refused && taken && nums && offs && addrs && apps && trk && notMaster && master && kept && noBack && newer && realKey && ownKeyOnly && shipped
        }
        t("323_a_central_off_switch_stops_exactly_that_one_thing_and_says_so_once") {
            Central.reset()
            val A = "B0TEST0001"; val kp = ecPair(); val pub = pubOf(kp)
            fun world(off: String?): Pair<World, FakeShop> {
                val w = World(); w.batt = 80 to true
                if (off != null) Central.take(w.store, signedFile(kp, """{"v":1,"n":1,"off":["$off"]}"""), false, w.clock.t, pub) else Central.reset()
                val sh = w.atStore(A, "target", 100.0, true, price = 89.99); w.runFor(12 * 60_000L); return w to sh }
            val (a, sa) = world(null)
            val base = sa.places == 1 && a.p(A).purchased
            val (b, sb) = world("buy_target")
            val noBuy = sb.places == 0 && sb.cart.isEmpty() && !b.p(A).purchased && b.said.storeRestocks.size == 1 && b.amz.storeOpens.isNotEmpty() &&
                b.store.log().count { it.contains("paused buying at Target for everyone") } == 1
            val (c, sc) = world("buy_walmart")                                  // another store's switch changes nothing here
            val otherStore = sc.places == 1
            val (d, sd) = world("watch_target")
            val noWatch = sd.places == 0 && d.amz.storeOpens.isEmpty() && d.said.storeRestocks.isEmpty() && d.store.log().count { it.contains("paused watching at Target") } == 1
            Central.reset()
            val (e, se) = world(null)                                           // the switch is gone again: everything as before
            val back = se.places == 1
            println("    323: base=$base noBuy=$noBuy otherStore=$otherStore noWatch=$noWatch back=$back")
            base && noBuy && otherStore && noWatch && back
        }
        t("324_a_page_approved_for_everyone_replaces_the_list's_and_a_link_you_set_before_it_but_not_one_you_set_after") {
            Central.reset()
            val A = "B0TEST0001"; val B = "B0TEST0002"
            val x = World(); x.batt = 80 to true; val shop = x.atStore(A, "target", 100.0, buy = false, price = 89.99, stock = false)
            val t0 = x.clock.t
            val list = Stores.links(x.p(A)).single().url
            val mine = "https://www.target.com/p/mine/-/A-1001111111"; val appr = "https://www.target.com/p/approved/-/A-1002222222"; val appr2 = "https://www.target.com/p/approved-two/-/A-1003333333"
            shop.items[appr] = FakeShop.Item("Magic: The Gathering The Hobbit Collector Booster Box (12 Packs)", "1002222222", 79.99, false)
            // nothing of yours: the approved page is used (bad rows are nothing)
            val wid = Warnings.add(x.store, A, "Box", Warnings.words(Warnings.GONE, "target"), x.clock.t, Warnings.GONE, "target")
            val n1 = Stores.takeCentral(x.store, listOf(listOf(A, "target", appr, t0 - 1000), listOf(A, "target", "https://evil.example/p", t0), listOf(A, "target", "http://www.target.com/p/x", t0),
                listOf(A, "walmart", appr, t0), listOf("bad", "target", appr, t0), listOf(A, "target", appr2, t0 + 86_400_000L * 30), listOf(A, "target"), "junk", null), x.clock.t)
            val used = n1 == 1 && Stores.links(x.p(A)).single().url == appr && list != appr && Warnings.kept(x.store).none { it.id == wid } && Stores.centralAt == t0 - 1000
            x.runFor(30 * 60_000L)
            val looked = x.amz.storeOpens.any { it.first == appr }
            // you set your own AFTER the approval: yours stays
            x.clock.t += 60_000L
            val own = x.engine.storeLinkSet(A, "target", mine) && Stores.links(x.p(A)).single().url == mine
            val same = Stores.takeCentral(x.store, listOf(listOf(A, "target", appr, t0 - 1000)), x.clock.t) == 0 && Stores.links(x.p(A)).single().url == mine
            // a NEWER approval than your own setting replaces yours (owner, 2026-12-14: the central change "overrides the user's manually changed link")
            x.clock.t += 60_000L
            val n2 = Stores.takeCentral(x.store, listOf(listOf(A, "target", appr2, x.clock.t)), x.clock.t)
            val over = n2 == 1 && Stores.links(x.p(A)).single().url == appr2 && "$A|target" !in Stores.linkOver
            // an approval OLDER than your own setting is kept for later but yours stays in force
            x.clock.t += 60_000L
            x.engine.storeLinkSet(A, "target", mine)
            Stores.takeCentral(x.store, listOf(listOf(A, "target", appr, x.clock.t - 30_000L)), x.clock.t)
            val older = Stores.links(x.p(A)).single().url == mine && Stores.central["$A|target"]?.first == appr
            // a link from before 1.1.20 has no time: any approval replaces it
            Stores.linkOver = mapOf("$A|target" to mine); Stores.linkOverAt = emptyMap()
            val legacy = Stores.takeCentral(x.store, listOf(listOf(A, "target", appr, x.clock.t)), x.clock.t) == 1 && Stores.links(x.p(A)).single().url == appr
            // kept across a restart; and the relay's start-up answer carries them
            val x2 = World(dir0 = x.dir); val kept = Stores.links(x2.p(A)).single().url == appr && Stores.central.size == 1
            val y = World(); y.atStore(B, "walmart", 100.0, buy = false, stock = false)
            Catalog.takeLatest(y.store, mapOf("ok" to true, "seen" to emptyList<Any>(), "add" to emptyList<Any>(), "links" to listOf(listOf(B, "walmart", "https://www.walmart.com/ip/Approved/777", y.clock.t - 5))), y.clock.t)
            val viaRelay = Stores.links(y.p(B)).single().url == "https://www.walmart.com/ip/Approved/777"
            Stores.linkOver = emptyMap(); Stores.linkOverAt = emptyMap(); Stores.central = emptyMap()
            println("    324: used=$used looked=$looked own=$own same=$same over=$over older=$older legacy=$legacy kept=$kept viaRelay=$viaRelay")
            used && looked && own && same && over && older && legacy && kept && viaRelay
        }
        t("325_a_link_you_set_reaches_your_other_linked_devices_and_the_later_setting_wins") {
            val A = "B0TEST0001"
            val x = World(); x.batt = 80 to true; x.atStore(A, "target", 100.0, buy = false, stock = false)
            val now = x.clock.t
            val u1 = "https://www.target.com/p/one/-/A-1001111111"; val u2 = "https://www.target.com/p/two/-/A-1002222222"
            x.engine.storeLinkSet(A, "target", u1)
            val post = Stores.ownPost()
            val posted = post.size == 1 && (post["$A|target"] as List<*>)[0] == u1 && ((post["$A|target"] as List<*>)[1] as Double) == now / 1000.0
            // the other device: takes a later one, not an older one, not the same again, not a bad one
            val sameAgain = Stores.takeOwn(x.store, post, now) == 0
            val later = Stores.takeOwn(x.store, mapOf("$A|target" to listOf(u2, (now + 5000) / 1000.0)), now + 6000) == 1 && Stores.links(x.p(A)).single().url == u2
            val olderNo = Stores.takeOwn(x.store, mapOf("$A|target" to listOf(u1, (now + 1000) / 1000.0)), now + 7000) == 0 && Stores.links(x.p(A)).single().url == u2
            val bad = Stores.takeOwn(x.store, mapOf("$A|target" to listOf("https://evil.example/x", (now + 9000) / 1000.0), "$A|nostore" to listOf(u1, (now + 9000) / 1000.0),
                "junk" to listOf(u1, (now + 9000) / 1000.0), "$A|walmart" to listOf(u1, (now + 9000) / 1000.0), "$A|target " to "x", "B0TEST0009|target" to listOf(u1)), now + 10_000) == 0
            val future = Stores.takeOwn(x.store, mapOf("$A|target" to listOf(u1, (now + 86_400_000L) / 1000.0)), now + 10_000) == 0
            // a page approved for everyone later than that setting is not undone by it
            Stores.takeCentral(x.store, listOf(listOf(A, "target", "https://www.target.com/p/approved/-/A-1003333333", now + 20_000)), now + 20_000)
            val notUndone = Stores.takeOwn(x.store, mapOf("$A|target" to listOf(u1, (now + 15_000) / 1000.0)), now + 21_000) == 0 && Stores.links(x.p(A)).single().url.contains("approved")
            val x2 = World(dir0 = x.dir); val kept = Stores.links(x2.p(A)).single().url.contains("approved")
            Stores.linkOver = emptyMap(); Stores.linkOverAt = emptyMap(); Stores.central = emptyMap()
            println("    325: posted=$posted sameAgain=$sameAgain later=$later olderNo=$olderNo bad=$bad future=$future notUndone=$notUndone kept=$kept")
            posted && sameAgain && later && olderNo && bad && future && notUndone && kept
        }
        t("304_a_store_page_with_another_version_selected_is_not_this_product_nothing_read_as_stock_nothing_bought") {
            val A = "B0TEST0001"
            val w = World(); w.batt = 80 to true
            val sh = w.atStore(A, "gamestop", 100.0, true, price = 89.99)
            sh.items.values.forEach { it.version = "pre-owned" }
            w.runFor(12 * 60_000L)
            val not = sh.places == 0 && sh.cart.isEmpty() && w.said.storeRestocks.isEmpty() && !w.p(A).purchased && w.row(A, "gamestop").st != "in" &&
                w.engine.storesText().contains("another product's page 1") || w.engine.storesText().contains("another version")
            // the new one selected again: read and bought as always
            sh.items.values.forEach { it.version = null }
            w.runFor(40 * 60_000L)
            val then = sh.places == 1 && w.p(A).purchased
            println("    304: not=$not then=$then (places ${sh.places}) | ${w.engine.storesText().lines().firstOrNull { it.contains("GameStop") }?.take(200)}")
            not && then
        }
        return results
    }

    /** A tiny WebSocket server on this machine for the Ws tests (handshake, text / ping / close frames, split messages). */
    class WsStandIn(private val refuse: Boolean = false, private val badAccept: Boolean = false) {
        private val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        val taken = java.util.concurrent.LinkedBlockingQueue<String>()
        val pongs = java.util.concurrent.LinkedBlockingQueue<Int>()
        @Volatile var path = ""
        @Volatile private var out: java.io.OutputStream? = null
        @Volatile private var sock: java.net.Socket? = null
        private val ready = java.util.concurrent.CountDownLatch(1)
        fun start() { Thread({ try { serve() } catch (e: Exception) { } }, "ws-stand-in").also { it.isDaemon = true }.start() }
        fun stop() { try { sock?.close() } catch (e: Exception) { }; try { server.close() } catch (e: Exception) { } }
        private fun frame(op: Int, data: ByteArray, fin: Boolean = true) {
            ready.await(3, java.util.concurrent.TimeUnit.SECONDS)
            val o = java.io.ByteArrayOutputStream(); o.write((if (fin) 0x80 else 0) or op)
            val n = data.size
            when { n < 126 -> o.write(n); n < 65_536 -> { o.write(126); o.write(n ushr 8); o.write(n and 0xFF) }
                   else -> { o.write(127); for (i in 7 downTo 0) o.write(((n.toLong() ushr (8 * i)) and 0xFF).toInt()) } }
            o.write(data)
            synchronized(this) { out!!.write(o.toByteArray()); out!!.flush() }
        }
        fun push(text: String) = frame(0x1, text.toByteArray(Charsets.UTF_8))
        fun pushSplit(a: String, b: String) { frame(0x1, a.toByteArray(Charsets.UTF_8), fin = false); frame(0x0, b.toByteArray(Charsets.UTF_8)) }
        fun pingClient() = frame(0x9, "p".toByteArray())
        fun closeClient(code: Int, why: String) = frame(0x8, byteArrayOf((code ushr 8).toByte(), (code and 0xFF).toByte()) + why.toByteArray())
        private fun serve() {
            val s = server.accept(); sock = s
            val ins = s.getInputStream(); val o = s.getOutputStream()
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) { val b = ins.read(); if (b < 0) return; head.append(b.toChar()) }
            path = head.toString().substringBefore("\r\n").split(" ").getOrElse(1) { "" }
            if (refuse) { o.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".toByteArray()); o.flush(); s.close(); return }
            val key = Regex("(?im)^sec-websocket-key:\\s*(\\S+)").find(head)!!.groupValues[1]
            val acc = java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-1").digest(((if (badAccept) "x" else "") + key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
            o.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $acc\r\n\r\n".toByteArray()); o.flush()
            out = o; ready.countDown()
            push("{\"t\":\"hello\"}")
            val d = java.io.DataInputStream(ins)
            while (true) {
                val b0 = d.read(); if (b0 < 0) return
                val b1 = d.readUnsignedByte()
                var n = (b1 and 0x7F).toLong()
                if (n == 126L) n = d.readUnsignedShort().toLong() else if (n == 127L) n = d.readLong()
                val mask = ByteArray(4); if (b1 and 0x80 != 0) d.readFully(mask) else return        // (a client must mask what it sends)
                val data = ByteArray(n.toInt()); d.readFully(data)
                for (i in data.indices) data[i] = (data[i].toInt() xor mask[i and 3].toInt()).toByte()
                when (b0 and 0x0F) { 0x1 -> taken.offer(String(data, Charsets.UTF_8)); 0x9 -> frame(0xA, data); 0xA -> pongs.offer(data.size); 0x8 -> return }
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        val r = run()
        val bad = r.filterValues { !it }.keys
        println(if (bad.isEmpty()) "ALL PASS (${r.size})" else "SOME FAILED: $bad")
        if (bad.isNotEmpty()) kotlin.system.exitProcess(1)
    }
}
