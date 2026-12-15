package com.restalker.mobile.core

/**
 * 1.1.20 (owner, 2026-12-14: "Have you considered the potential of variable information being housed off the app, and pulled in
 * from a central location? This could give us the ability to update databases of information without having to force a whole
 * new release" - "It would also mean being sure that the change would be beneficial and not regress anything on the app"):
 * the CENTRAL SETTINGS - one small signed file at the project's home (Home), read at start and every half hour.
 *
 * What it can change, and nothing else:
 *   - which apps count as tracker apps ("trackers": [{"p": package, "n": name}], "tracker_words": plain words in an app's name);
 *   - a store's sign-in / cart / orders address ("stores": {"target": {"signin": ...}}) - only an https address of that store itself;
 *   - switches that turn one thing OFF for everyone ("off": ["buy_target", "watch_walmart", "buy_amazon", "trackers"]);
 *   - a few fixed numbers ("num": {...}) - each only inside the limits written where it is used; outside them the built-in one stays.
 * "master": {...} holds the same keys for the owner's devices only (a change is tried there first).
 *
 * Nothing breaks when the file is missing, old, damaged or not signed by Restalker's key: then every built-in value stays in
 * force (the last good file is kept on the phone). It carries no program code and cannot reach checkout steps. Pure: CoreTests.
 */
object Central {
    const val PATH = "mobile/central.signed"
    const val FILE = "central.signed"
    const val EVERY_MS = 30 * 60_000L
    /** Restalker's signing key for this file (its public half; the private half is never in the project or in any app). */
    const val PUB = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEbZ3elAtWwPpbfjbaBG7rmwLq9ZhyyxOY7eG/w56/UMjryqcujmjBfd9JvhjFo3p7PoxKtukh0ItwyVECSZXT0g=="

    @Volatile private var cur: Map<String, Any?> = emptyMap()
    @Volatile var serial = 0L; private set
    @Volatile var takenAt = 0L; private set
    @Volatile var askedAt = 0L
    @Volatile var misses = 0; private set

    fun verify(text: String, sigB64: String, pubB64: String): Boolean = try {
        val dec = java.util.Base64.getDecoder()
        val pk = java.security.KeyFactory.getInstance("EC").generatePublic(java.security.spec.X509EncodedKeySpec(dec.decode(pubB64)))
        java.security.Signature.getInstance("SHA256withECDSA").run { initVerify(pk); update(text.toByteArray(Charsets.UTF_8)); verify(dec.decode(sigB64)) }
    } catch (e: Exception) { false }

    /** The signed file's settings ({"d": the settings as text, "s": the signature of exactly that text}) - null when it is not right. */
    fun open(signed: String?, pub: String = PUB): Map<String, Any?>? {
        if (signed == null || signed.length > 300_000) return null
        val o = MiniJson.obj(signed) ?: return null
        val d = o["d"].asStr() ?: return null
        val s = o["s"].asStr() ?: return null
        if (!verify(d, s, pub)) return null
        val m = MiniJson.obj(d) ?: return null
        if (m["v"].asLong() != 1L || (m["n"].asLong() ?: -1L) < 0L) return null
        return m
    }

    /** A file that was just read. true = it is the one in force now (an older one than the one in force is not taken: no going back). */
    fun take(store: Store, signed: String?, master: Boolean, now: Long, pub: String = PUB): Boolean {
        val m = open(signed, pub)
        if (m == null) { misses++; return false }
        val n = m["n"].asLong() ?: 0L
        if (n < serial) return false
        use(m, master); serial = n; takenAt = now
        try { store.writeFile(FILE, signed!!) } catch (e: Exception) { }
        return true
    }
    /** At start: the last good file kept on this phone. */
    fun load(store: Store, master: Boolean, pub: String = PUB) {
        val m = try { open(store.readFile(FILE), pub) } catch (e: Exception) { null } ?: return
        use(m, master); serial = m["n"].asLong() ?: 0L
    }
    private fun use(m: Map<String, Any?>, master: Boolean) { cur = if (master) m + (m["master"].asMap() ?: emptyMap()) else m }
    /** Tests: back to the built-in values. */
    fun reset() { cur = emptyMap(); serial = 0L; takenAt = 0L; askedAt = 0L; misses = 0 }

    /** A fixed number: the central one when it is a whole number inside [min]..[max], else the built-in [def]. */
    fun num(name: String, def: Long, min: Long, max: Long): Long {
        val v = cur["num"].asMap()?.get(name).asDouble() ?: return def
        return if (v.isFinite() && v == Math.floor(v) && v >= min && v <= max) v.toLong() else def
    }
    fun off(what: String): Boolean = cur["off"].asList().any { it.asStr() == what }
    /** A store's address ([which]: signin / cart / orders): only https, only that store's own address. */
    fun addr(key: String, which: String, host: String): String? {
        val u = cur["stores"].asMap()?.get(key).asMap()?.get(which).asStr() ?: return null
        if (!u.startsWith("https://") || u.length > 300 || u.any { it <= ' ' || it == '"' || it == '\'' || it == '<' || it == '>' || it == '\\' || it == '@' }) return null
        val h = u.removePrefix("https://").substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
        if (h.contains(':')) return null
        return if (h == host || h.endsWith(".$host")) u else null
    }
    private val PKG = Regex("^[a-z][a-z0-9_]*(\\.[a-z0-9_]+){1,8}$")
    /** More tracker apps: (package, name). */
    fun trackerApps(): List<Pair<String, String>> = cur["trackers"].asList().take(60).mapNotNull { x ->
        val m = x.asMap() ?: return@mapNotNull null
        val p = m["p"].asStr()?.takeIf { it.length <= 100 && PKG.matches(it) && !it.startsWith("com.restalker") } ?: return@mapNotNull null
        p to TrackerMatch.cleanName(m["n"].asStr() ?: p).ifBlank { p }
    }
    /** More words that say "tracker app" in an app's name: plain words only (letters, digits, a space or a hyphen), 4 to 30 long. */
    fun trackerWords(): List<String> = cur["tracker_words"].asList().take(40).mapNotNull { it.asStr()?.lowercase()?.takeIf { w -> Regex("^[a-z0-9][a-z0-9 -]{2,28}[a-z0-9]$").matches(w) } }

    /** For the diagnostics. */
    fun text(now: Long): String = "Central settings (1.1.20): " + (if (serial > 0 || cur.isNotEmpty()) "file number $serial in force" else "the built-in values (no file taken yet)") +
        (if (takenAt > 0) ", read ${(now - takenAt) / 60_000} min ago" else "") + (if (misses > 0) ", $misses read(s) were not a good file" else "") +
        "; off: " + (cur["off"].asList().mapNotNull { it.asStr() }.take(12).joinToString().ifBlank { "nothing" }) +
        "; numbers changed: " + ((cur["num"].asMap()?.keys ?: emptySet()).take(12).joinToString().ifBlank { "none" }) +
        "; tracker apps added: ${trackerApps().size}; store addresses changed: " + ((cur["stores"].asMap()?.keys ?: emptySet()).take(6).joinToString().ifBlank { "none" })
}
