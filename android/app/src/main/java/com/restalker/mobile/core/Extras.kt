package com.restalker.mobile.core

/** 1.1.11 (owner, 2026-11-29/30: "the affiliate link should 100% be included (for all stores, not just amazon). This is the only way the
 *  program can be free for users and still make money without ads" ... "have a few just waiting in the background for after launch, so we
 *  are prepared for when we need them"): what keeps Restalker free without adverts. All of it is switched by ONE small file in the
 *  release home (mobile/links.json) - so switching a part on needs no new app version - and every part is OFF until that file says
 *  otherwise (a store's partner programme has to accept the owner first; a support page has to exist first):
 *   - paid links: a store's page that YOU open in your own browser (the Open buttons, the price links) may carry the owner's partner
 *     tag; the store then pays the owner a commission and your price is the same. Every such link is marked "paid link". Never
 *     Amazon's (its programme does not allow that in an app), and never a page the app's own browser opens to watch or to buy.
 *   - support: a page where you can support Restalker if you want to, and a thank-you code that puts a star beside the app's name.
 *     Nothing else depends on it - no feature, no speed, no place in any line.
 *   - waiting for later (read and kept here, shown nowhere yet): a merchandise page, other card shops.
 *  Pure: CoreTests. */
object Extras {
    const val URL = "https://raw.githubusercontent.com/stevenmanuel01-cloud/Restalker/main/mobile/links.json"
    const val FILE = "links.json"
    /** The stores a paid link may be made for in the app, by the site of the link (Amazon is not among them, on purpose). */
    private val SITES = mapOf("target" to "target.com", "walmart" to "walmart.com", "bestbuy" to "bestbuy.com", "gamestop" to "gamestop.com", "tcgplayer" to "tcgplayer.com")

    /** How a store's partner link is made: [wrap] = the partner network's own address, the store page goes behind it (encoded); or
     *  [params] = a tag put on the store page's own address. */
    class Rule(val wrap: String, val params: String)
    class Shop(val name: String, val url: String)
    class Cfg(val paid: Map<String, Rule> = emptyMap(), val supportUrl: String = "", val supportInPlay: Boolean = false,
              val codes: Set<String> = emptySet(), val merchUrl: String = "", val shops: List<Shop> = emptyList())

    private val PARAMS = Regex("^[A-Za-z0-9_.~%=&-]{3,200}$")
    private fun okUrl(u: String?): String? = u?.takeIf { it.startsWith("https://") && it.length in 12..300 && it.none { c -> c.isWhitespace() || c == '"' || c == '<' || c == '>' } }

    /** The file -> what is switched on (anything odd in it is left out; no file / a broken file = everything off). */
    fun parse(json: String?): Cfg {
        val root = MiniJson.obj(json ?: return Cfg()) ?: return Cfg()
        if (root["v"].asDouble() != 1.0) return Cfg()
        val paid = LinkedHashMap<String, Rule>()
        for ((k, v) in root["paid"].asMap() ?: emptyMap()) {
            val m = v.asMap() ?: continue
            if (k !in SITES || m["on"] != true) continue
            val wrap = okUrl(m["wrap"].asStr()) ?: ""
            val params = (m["params"].asStr() ?: "").takeIf { PARAMS.matches(it) } ?: ""
            if (wrap.isNotEmpty() || params.isNotEmpty()) paid[k] = Rule(wrap, params)
        }
        val sup = root["support"].asMap() ?: emptyMap()
        val codes = sup["codes"].asList().mapNotNull { it.asStr()?.lowercase() }.filter { Regex("^[0-9a-f]{64}$").matches(it) }.take(5000).toSet()
        val shops = root["shops"].asList().mapNotNull { it.asMap() }.mapNotNull { m ->
            val n = (m["name"].asStr() ?: "").trim().take(30); val u = okUrl(m["url"].asStr())
            if (n.isEmpty() || u == null || m["on"] != true) null else Shop(n, u) }.take(12)
        return Cfg(paid, if (sup["on"] == true) okUrl(sup["url"].asStr()) ?: "" else "", sup["play"] == true, codes,
            (root["merch"].asMap())?.let { if (it["on"] == true) okUrl(it["url"].asStr()) else null } ?: "", shops)
    }

    private fun siteOf(url: String): String? {
        val h = Regex("^https://([^/?#:@\\s]+)(?:[:/?#]|$)").find(url)?.groupValues?.get(1)?.lowercase() ?: return null
        return SITES.entries.firstOrNull { (_, site) -> h == site || h.endsWith(".$site") }?.key
    }

    /** The address to open in the user's own browser for [url], and whether it is a paid link (then it must be marked as one). */
    fun paidLink(url: String, cfg: Cfg): Pair<String, Boolean> {
        val r = cfg.paid[siteOf(url) ?: return url to false] ?: return url to false
        if (r.wrap.isNotEmpty()) return (r.wrap + java.net.URLEncoder.encode(url, "UTF-8")) to true
        val have = Regex("[?&]([^=&#]+)=").findAll(url).map { it.groupValues[1] }.toSet()
        val add = r.params.split('&').filter { it.contains('=') && it.substringBefore('=') !in have }
        if (add.isEmpty()) return url to false
        val frag = url.indexOf('#').let { if (it < 0) "" else url.substring(it) }
        val base = if (frag.isEmpty()) url else url.substring(0, url.length - frag.length)
        return (base + (if (base.contains('?')) "&" else "?") + add.joinToString("&") + frag) to true
    }

    /** A thank-you code: letters and digits, read without regard to case, spaces or dashes; the file lists the codes' fingerprints only. */
    fun codeMark(code: String): String {
        val c = code.uppercase().filter { it.isLetterOrDigit() }
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(("restalker-supporter:$c").toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }
    fun supporter(code: String, cfg: Cfg): Boolean = code.count { it.isLetterOrDigit() } >= 8 && codeMark(code) in cfg.codes
}
