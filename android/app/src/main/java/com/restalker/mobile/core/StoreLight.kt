package com.restalker.mobile.core

/** 1.1.14 (owner, 2026-12-03: "doing nothing also won't prove it - do some research and testing here to see if it is plausible, and
 *  if so then implement"): the QUICK check of another store - a port of what the PC's readers have done for months (sweep.py):
 *  ONE small request per store for ALL its watched products, the data the store's own pages ask for to draw the price and the
 *  button, asked from inside the app's store page (the store's own address, the store's own cookies):
 *   - Best Buy:  /api/3.0/priceBlocks?skus=...                         (sweep._bestbuy, stock_detect.parse_bestbuy_blocks)
 *   - GameStop:  .../Tile-GetProductsJSON?data=...&useTileImage=false   (sweep._gamestop, sweep.parse_gamestop_tiles)
 *  A few KB instead of a 1.5 MB page, under a second instead of 10-20 s. Target (its request needs a store and zip of the account)
 *  and Walmart (its quick way on the PC is a search PAGE) keep the page look.
 *  What it is trusted with: saying "not in stock" / "over your cap" - then the product's page there need not be opened; and saying
 *  "in stock" - then the PAGE is looked at, at once, and only the page decides (and buys). Nothing is ever bought on a quick check
 *  alone. A store whose quick check cannot be read falls back to the page look by itself (Engine). Pure: CoreTests. */
object StoreLight {
    /** in | out | over (in stock, dearer than the cap) | none (the answer does not name it) */
    data class Seen(val state: String, val price: Double?, val name: String = "")

    fun supports(key: String): Boolean = key == "bestbuy" || key == "gamestop" || key == "target"

    /** The number a store's quick check knows the product by, from its link. */
    fun id(s: Stores.S, url: String): String? = when (s.key) {
        "bestbuy" -> Stores.sku(s, url)?.takeIf { Regex("\\d{5,9}").matches(it) }
        "gamestop" -> Regex("/(\\d{5,})\\.html").find(url)?.groupValues?.get(1)
        "target" -> Regex("/A-(\\d{5,12})(?:[/?#]|$)").find(url)?.groupValues?.get(1)
        else -> null
    }

    // ---- 1.1.15 - Target (the PC's own reader: sweep._target / ground_truth_poller.target_batch_urls): ONE request for all its
    //      products, Target's own "product summary" - the online (shipping) stock word and the price of each, and Target's own word
    //      for a product that does not exist any more. Target answers for a PLACE (a real store and its zip): the one this
    //      browser's own Target pages use, read from Target's own cookies - exactly what Target's page sends itself.
    const val TARGET_KEY = "9f36aeafbe60771e321a7cc95a78140772ab3e96"
    /** A real Target store (Minneapolis) for a browser that has no place of its own yet - the ONLINE stock is the same from any. */
    val TARGET_ANY_PLACE = mapOf("store_id" to "1375", "zip" to "55403", "state" to "MN", "latitude" to "44.9690", "longitude" to "-93.2730", "visitor_id" to "0123456789ABCDEF0123456789ABCDEF")
    /** Target's cookies (as one "a=b; c=d" line) -> the place: store_id, zip, state, latitude, longitude, visitor_id. null = none yet. */
    fun targetPlace(cookies: String?): Map<String, String>? {
        val ck = HashMap<String, String>()
        for (part in (cookies ?: return null).split(";")) { val i = part.indexOf('='); if (i > 0) ck[part.substring(0, i).trim()] = part.substring(i + 1).trim() }
        fun dec(v: String?) = try { java.net.URLDecoder.decode(v ?: "", "UTF-8") } catch (e: Exception) { v ?: "" }
        val gl = dec(ck["GuestLocation"]).split("|")
        if (gl.size < 4 || !Regex("\\d{5}").matches(gl[0]) || !Regex("[A-Z]{2}").matches(gl[3])) return null
        if (!Regex("-?\\d{1,3}(\\.\\d{1,8})?").matches(gl[1]) || !Regex("-?\\d{1,3}(\\.\\d{1,8})?").matches(gl[2])) return null
        val st = Regex("DSI_(\\d{1,6})").find(dec(ck["fiatsCookie"]))?.groupValues?.get(1) ?: return null
        val vid = ck["visitorId"]?.takeIf { Regex("[0-9A-Fa-f]{32}").matches(it) } ?: "0123456789ABCDEF0123456789ABCDEF"
        return mapOf("store_id" to st, "zip" to gl[0], "latitude" to gl[1], "longitude" to gl[2], "state" to gl[3], "visitor_id" to vid)
    }

    /** The store's small page the request is made from, and the request for these numbers (at most 40 / 20, as the PC asks). */
    fun base(s: Stores.S): String = "https://www.${s.host}/robots.txt"
    fun url(s: Stores.S, ids: List<String>, place: Map<String, String>? = null): String? {
        val l = ids.filter { Regex("[0-9]{5,12}").matches(it) }.distinct()
        if (l.isEmpty()) return null
        return when (s.key) {
            "target" -> place?.let { pl ->
                val st = pl["store_id"] ?: return null
                "https://redsky.target.com/redsky_aggregations/v1/web/product_summary_with_fulfillment_v1?key=$TARGET_KEY&tcins=" + l.take(24).joinToString("%2C") +
                    "&store_id=$st&zip=${pl["zip"]}&state=${pl["state"]}&latitude=${pl["latitude"]}&longitude=${pl["longitude"]}" +
                    "&scheduled_delivery_store_id=$st&required_store_id=$st&has_required_store_id=true&channel=WEB&visitor_id=${pl["visitor_id"]}" }
            "bestbuy" -> "https://www.bestbuy.com/api/3.0/priceBlocks?skus=" + l.take(40).joinToString(",")
            // 1.1.15 (the owner's phone, 2026-12-04/05: GameStop's quick check never named a product): the request is the PC's own,
            // letter for letter (sweep.GS_TILE - the numbers joined by an encoded comma). Until 1.1.14 the numbers were sent as a
            // JSON list, which GameStop does not answer with product data.
            "gamestop" -> "https://www.gamestop.com/on/demandware.store/Sites-gamestop-us-Site/default/Tile-GetProductsJSON?data=" +
                l.take(20).joinToString("%2C") + "&useTileImage=false"
            else -> null
        }
    }

    /** 1.1.15 - Best Buy's SECOND small request (the PC's: ground_truth_poller._bb_buttonstate_url): just the buy-button word of
     *  each product. Asked for the numbers the price request did not answer for (it errors for a product that is not on sale now). */
    fun url2(s: Stores.S, ids: List<String>): String? {
        if (s.key != "bestbuy") return null
        val l = ids.filter { Regex("[0-9]{5,9}").matches(it) }.distinct().take(40)
        if (l.isEmpty()) return null
        val path = "[[\"shop\",\"buttonstate\",\"v5\",\"item\",\"skus\",[" + l.joinToString(",") + "],\"conditions\",\"NONE\",\"destinationZipCode\",\"10001\",\"storeId\",\"\",\"context\",\"cyp\",\"addAll\",\"false\"]]"
        return "https://www.bestbuy.com/api/tcfb/model.json?paths=" + java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20") + "&method=get"
    }
    /** The numbers of [ids] the first answer left without a button word (to ask the second request for). */
    fun unanswered(key: String, ids: List<String>, got: Map<String, Seen>): List<String> =
        if (key != "bestbuy") emptyList() else ids.distinct().filter { got[it]?.state.let { st -> st == null || st == "none" } }

    /** 1.1.15 - Best Buy's product number is not in its newer links (".../product/<name>/JJ8VP7ZYF7"): the page itself carries it
     *  ("skuId":"6620416" - the number its own page asks the quick requests with). -> the number named most often, null = none. */
    fun bestbuySku(html: String?): String? {
        val counts = HashMap<String, Int>()
        for (m in Regex("\"skuId\"\\s*:\\s*\"?(\\d{6,9})\"?").findAll(html ?: return null)) counts.merge(m.groupValues[1], 1, Int::plus)
        return counts.maxByOrNull { it.value }?.key
    }

    /** GameStop: every number its answer gives one product (the link's long number, the cart's short one) -> each number's set.
     *  The cart shows another number than the product's link - both are needed to know a cart line as this product. */
    fun alts(key: String, text: String?): Map<String, Set<String>> {
        if (key != "gamestop") return emptyMap()
        val pj = try { (MiniJson.obj(text ?: return emptyMap()) ?: return emptyMap())["productsJSON"] as? Map<*, *> } catch (e: Exception) { null } ?: return emptyMap()
        val out = LinkedHashMap<String, Set<String>>()
        for ((k, r) in pj) {
            val rec = r as? Map<*, *> ?: continue
            val set = LinkedHashSet<String>()
            for (alt in listOf(k, rec["id"], rec["masterId"], rec["sku"], rec["constructorVariationId"], rec["constructorItemId"])) {
                val a = alt?.let { str(it) }?.trim()?.takeIf { Regex("[0-9]{4,12}").matches(it) } ?: continue
                set.add(a)
            }
            for (a in set) out[a] = (out[a] ?: emptySet()) + set
        }
        return out
    }

    /** The answer -> what it says per number. Empty = it could not be read (not this kind of answer). */
    fun read(key: String, text: String?): Map<String, Seen> {
        val t = text ?: return emptyMap()
        return try { when (key) { "bestbuy" -> bestbuy(t); "gamestop" -> gamestop(t); "target" -> target(t); else -> emptyMap() } } catch (e: Exception) { emptyMap() }
    }

    // ---- Target (ground_truth_poller.parse_target_summaries + sweep._tg_gone): the ONLINE shipping word of each product; a product
    //      Target itself says does not exist ("No product found with tcin N") reads as "gone"
    private fun target(text: String): Map<String, Seen> {
        val out = LinkedHashMap<String, Seen>()
        for (m in Regex("No product found with tcin (\\d{5,12})").findAll(text)) out[m.groupValues[1]] = Seen("gone", null)
        val items = ((MiniJson.obj(text) ?: return out)["data"] as? Map<*, *>)?.get("product_summaries") as? List<*> ?: return out
        for (x in items) {
            val it = x as? Map<*, *> ?: continue
            val tcin = it["tcin"]?.let { v -> str(v) }?.takeIf { v -> Regex("\\d{5,12}").matches(v) } ?: continue
            val word = (((it["fulfillment"] as? Map<*, *>)?.get("shipping_options") as? Map<*, *>)?.get("availability_status") ?: "").toString().uppercase()
            val state = when (word) {
                "IN_STOCK", "LIMITED_STOCK", "PRE_ORDER_SELLABLE" -> "in"
                "OUT_OF_STOCK", "UNAVAILABLE", "NOT_SOLD_ONLINE", "PRE_ORDER_UNSELLABLE", "NOT_AVAILABLE" -> "out"
                else -> continue                                   // (no online word: the page look stays in charge of it)
            }
            val pr = it["price"] as? Map<*, *>
            var price: Double? = null
            for (k in listOf("current_retail", "current_retail_min", "reg_retail")) { price = num(pr?.get(k)); if (price != null) break }
            out[tcin] = Seen(state, price, (((it["item"] as? Map<*, *>)?.get("product_description") as? Map<*, *>)?.get("title") ?: "").toString())
        }
        return out
    }

    /** What a reading means for a product with this cap. */
    fun verdict(s: Seen?, cap: Double): String = when {
        s == null -> "none"
        s.state != "in" -> s.state
        s.price != null && cap > 0 && s.price > cap + 0.001 -> "over"
        else -> "in"
    }

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble().takeIf { it > 0 }
        is String -> v.replace("$", "").replace(",", "").trim().toDoubleOrNull()?.takeIf { it > 0 }
        else -> null
    }

    // ---- Best Buy (stock_detect.parse_bestbuy_blocks, read as loosely: every product number it finds, its button word, whether it
    //      is purchasable, its current price) - and sweep._bestbuy's meaning of them
    private class Rec { var state: String? = null; var purchasable: Boolean? = null; var price: Double? = null; var noPrice = false }
    private val SKU = Regex("\\d{5,9}")
    private fun bestbuy(text: String): Map<String, Seen> {
        val data = (MiniJson.obj("{\"x\":$text}") ?: return emptyMap())["x"]            // (the answer may be a list)
        val out = LinkedHashMap<String, Rec>()
        fun visit(node: Any?, sku0: String?, depth: Int) {
            if (depth > 30) return
            var sku = sku0
            if (node is Map<*, *>) {
                val s = node["skuId"] ?: node["sku"] ?: node["skuid"]
                if ((s is String || s is Number) && SKU.matches(str(s))) sku = str(s)
                if (sku != null) {
                    val rec = out.getOrPut(sku) { Rec() }
                    (node["buttonState"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { rec.state = it.uppercase().replace(" ", "_").replace("-", "_") }
                    (node["purchasable"] as? Boolean)?.let { rec.purchasable = it }
                    for (k in listOf("currentPrice", "salePrice")) if (node.containsKey(k) && rec.price == null) num(node[k])?.let { rec.price = it }
                }
                for ((k, v) in node) visit(v, if (SKU.matches(k.toString())) k.toString() else sku, depth + 1)
            } else if (node is List<*>) for (v in node) visit(v, sku, depth + 1)
        }
        visit(data, null, 0)
        // (the PC's rule, sweep._bestbuy: a product the price request "failed to retrieve" IS named - without a button word)
        for (m in Regex("Failed to retrieve price for sku (\\d{5,9})").findAll(text)) out.getOrPut(m.groupValues[1]) { Rec() }.let { if (it.state == null && it.purchasable == null) it.noPrice = true }
        val res = LinkedHashMap<String, Seen>()
        for ((k, r) in out) {
            if (r.state == null && r.purchasable == null && r.price == null) { if (r.noPrice) res[k] = Seen("none", null); continue }
            // in stock = the button says Add to cart (or Pre-order) and the product is not marked "not purchasable"
            val buy = r.state == "ADD_TO_CART" || r.state == "PRE_ORDER" || r.state == "PREORDER"
            // (no button word in the answer: not known - the PC then asks a second request; here the page look stays in charge)
            res[k] = Seen(if (r.state == null) (if (r.purchasable == false) "out" else "none") else if (buy && r.purchasable != false) "in" else "out", r.price)
        }
        return res
    }
    private fun str(v: Any?): String = if (v is Number && v.toDouble() == Math.floor(v.toDouble())) v.toLong().toString() else v.toString()

    // ---- GameStop (sweep.parse_gamestop_tiles): in stock only when available AND ready to order (or a pre-order)
    private fun gamestop(text: String): Map<String, Seen> {
        val pj = (MiniJson.obj(text) ?: return emptyMap())["productsJSON"] as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Seen>()
        for ((key, r) in pj) {
            val rec = r as? Map<*, *> ?: continue
            val av = rec["availability"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            fun yes(v: Any?) = v == true || (v is String && v.equals("true", true)) || (v is Number && v.toDouble() != 0.0)
            val avail = yes(av["available"]) && (yes(av["readyToOrder"]) || yes(av["preorder"]))
            val pr = rec["price"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            var price: Double? = null
            for (k in listOf("sale", "base")) { val v = pr[k]; if (v != null && v != "") { val n = num(v) ?: (v as? Number)?.toDouble(); if (n != null) { price = n; break } } }
            val seen = Seen(if (avail) "in" else "out", price, (rec["name"] ?: "").toString())
            for (alt in listOf(key, rec["id"], rec["constructorVariationId"], rec["constructorItemId"])) {
                val a = alt?.let { str(it) }?.takeIf { it.isNotEmpty() } ?: continue
                if (a !in out) out[a] = seen
            }
        }
        return out
    }
}
