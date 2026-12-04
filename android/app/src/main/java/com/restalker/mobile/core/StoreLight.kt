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

    fun supports(key: String): Boolean = key == "bestbuy" || key == "gamestop"

    /** The number a store's quick check knows the product by, from its link. */
    fun id(s: Stores.S, url: String): String? = when (s.key) {
        "bestbuy" -> Stores.sku(s, url)?.takeIf { Regex("\\d{5,9}").matches(it) }
        "gamestop" -> Regex("/(\\d{5,})\\.html").find(url)?.groupValues?.get(1)
        else -> null
    }

    /** The store's small page the request is made from, and the request for these numbers (at most 40 / 20, as the PC asks). */
    fun base(s: Stores.S): String = "https://www.${s.host}/robots.txt"
    fun url(s: Stores.S, ids: List<String>): String? {
        val l = ids.filter { Regex("[0-9]{5,12}").matches(it) }.distinct()
        if (l.isEmpty()) return null
        return when (s.key) {
            "bestbuy" -> "https://www.bestbuy.com/api/3.0/priceBlocks?skus=" + l.take(40).joinToString(",")
            "gamestop" -> "https://www.gamestop.com/on/demandware.store/Sites-gamestop-us-Site/default/Tile-GetProductsJSON?data=" +
                java.net.URLEncoder.encode(MiniJson.write(l.take(20)), "UTF-8") + "&useTileImage=false"
            else -> null
        }
    }

    /** The answer -> what it says per number. Empty = it could not be read (not this kind of answer). */
    fun read(key: String, text: String?): Map<String, Seen> {
        val t = text ?: return emptyMap()
        return try { when (key) { "bestbuy" -> bestbuy(t); "gamestop" -> gamestop(t); else -> emptyMap() } } catch (e: Exception) { emptyMap() }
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
    private class Rec { var state: String? = null; var purchasable: Boolean? = null; var price: Double? = null }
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
        val res = LinkedHashMap<String, Seen>()
        for ((k, r) in out) {
            if (r.state == null && r.purchasable == null && r.price == null) continue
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
