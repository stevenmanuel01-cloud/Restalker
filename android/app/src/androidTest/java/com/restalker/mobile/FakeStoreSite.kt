package com.restalker.mobile

import androidx.test.platform.app.InstrumentationRegistry

/** 1.1.11: a stand-in for another store, at Target's address - the pages in androidTest/assets/store. The desktop's own page part
 *  (assets/engine/store_content.js) reads these pages the way it reads a real store's: tools/phone_store_test.mjs proves that in a
 *  real browser on a computer, request for request. Here the app's own checkout driver asks them, on a phone. */
class FakeStoreSite {
    val path = "/p/the-hobbit-collector-booster-box/-/A-1001234567"
    val url = "https://www.target.com$path"
    val sku = "1001234567"
    @Volatile var title = "Magic: The Gathering The Hobbit Collector Booster Box"
    @Volatile var price = 89.99
    @Volatile var stock = true
    @Volatile var check = false                        // a human / security check on every page
    @Volatile var slowMs = 0L                          // 1.1.12: the product page takes this long to arrive (a throttled phone, a slow store)
    @Volatile var taxRate = 0.08
    @Volatile var shipping = 0.0
    @Volatile var places = 0
    val orders: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf<String>())
    val requests: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf<String>())
    private class Line(val sku: String, var qty: Int, val price: Double, val title: String, val path: String)
    private val cart = mutableListOf<Line>()
    @Synchronized fun cartSize() = cart.size

    private val pages = HashMap<String, String>()
    private fun t(name: String) = pages.getOrPut(name) { InstrumentationRegistry.getInstrumentation().context.assets.open("store/$name").bufferedReader().use { it.readText() } }
    private fun fill(t: String, m: Map<String, String>) = Regex("\\{\\{([A-Z0-9_]+)\\}\\}").replace(t) { m[it.groupValues[1]] ?: "" }
    private fun money(v: Double) = "$" + String.format(java.util.Locale.US, "%.2f", v)

    /** -> (kind, body) for a request to this store, null for any other site. */
    /** 1.1.18: what the home page's header says - "Hi, Tester" (signed in) or "Sign in". */
    @Volatile var signedIn = true
    @Synchronized fun handle(url: String, method: String): Pair<String, String>? {
        val u = android.net.Uri.parse(url)
        val host = u.host ?: ""
        if (!(host == "target.com" || host.endsWith(".target.com"))) return null
        requests.add("$method $url")
        val p = u.path ?: "/"
        if (check && !p.startsWith("/__")) return "text/html" to t("check.html")
        when {
            p == path -> { if (slowMs > 0) try { Thread.sleep(slowMs) } catch (e: InterruptedException) { }
                return "text/html" to fill(t("pdp.html"), mapOf("TITLE" to title, "PRICE" to money(price), "COUNT" to cart.size.toString(),
                "BUTTON" to (if (stock) "Add to cart" else "Sold out"), "DISABLED" to (if (stock) "" else "disabled"), "FULFILLMENT" to "Shipping: Free - get it by Friday")) }
            // 1.1.18: the home page - its header greets a signed-in shopper by name (what the sign-in check reads), or offers Sign in
            p == "/" || p.isEmpty() -> return "text/html" to ("<!doctype html><html><head><meta charset=\"utf-8\"><title>Target</title></head><body><header><nav>" +
                listOf("Categories", "Deals", "New and featured", "Pickup and delivery", "Grocery", "Clothing, shoes and accessories", "Home and furniture", "Electronics", "Toys", "Video games", "Trading cards",
                    "Sports and outdoors", "Beauty", "Health", "Gift cards", "Registry", "Weekly ad", "Find stores", "Track an order", "Returns", "Help")
                    .joinToString(" ") { "<a href=\"#\">$it</a>" } + (if (signedIn) " <a href=\"#\">Hi, Tester</a>" else " <a href=\"#\">Sign in</a>") + " <a href=\"/cart\">Cart</a></nav></header><main><h1>Welcome</h1></main></body></html>")
            p == "/__add" -> { val l = cart.firstOrNull { it.sku == sku }; if (l != null) l.qty++ else cart.add(Line(sku, 1, price, title, path)); return "text/plain" to "ok" }
            p == "/__remove" -> { cart.removeAll { it.sku == u.getQueryParameter("sku") }; return "text/plain" to "ok" }
            p == "/__qty1" -> { cart.forEach { if (it.sku == u.getQueryParameter("sku")) it.qty = 1 }; return "text/plain" to "ok" }
            p == "/cart" -> return "text/html" to fill(t("cart.html"), mapOf(
                "LINES" to cart.joinToString("") { l -> fill(t("line.html"), mapOf("PATH" to l.path, "TITLE" to l.title, "PRICE" to money(l.price), "SKU" to l.sku,
                    "Q1" to (if (l.qty == 1) "selected" else ""), "Q2" to (if (l.qty == 2) "selected" else ""))) },
                "SUBTOTAL" to money(cart.sumOf { it.price * it.qty }),
                "CHECKOUT" to (if (cart.isNotEmpty()) "<button onclick=\"location.href='/checkout'\">Check out</button>" else "<p>Your cart is empty</p>")))
            p == "/checkout" -> {
                val l = cart.firstOrNull() ?: return "text/html" to fill(t("cart.html"), mapOf("LINES" to "", "SUBTOTAL" to money(0.0), "CHECKOUT" to "<p>Your cart is empty</p>"))
                val tax = Math.round((l.price + shipping) * taxRate * 100) / 100.0
                return "text/html" to fill(t("checkout.html"), mapOf("TITLE" to l.title, "QTY" to l.qty.toString(), "SUBTOTAL" to money(l.price * l.qty),
                    "SHIPPING" to (if (shipping > 0) money(shipping) else "Free"), "TAX" to money(tax), "TOTAL" to money(l.price * l.qty + shipping + tax)))
            }
            p == "/__place" -> { places++; orders.add("1020" + (30000000 + orders.size)); cart.clear(); return "text/plain" to "ok" }
            p == "/co-thankyou" -> return "text/html" to fill(t("thanks.html"), mapOf("ORDER" to (orders.lastOrNull() ?: "")))
        }
        return null
    }
}
