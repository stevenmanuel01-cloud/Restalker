package com.restalker.mobile.core

import java.io.File

/** Everything the app keeps, as small JSON files in its own private folder (no account, no passwords: store sign-ins stay inside
 *  the app's browser, like Chrome keeps you signed in). Every write goes to a temporary file first, then replaces the old one. */
class Store(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var products: List<Product> = emptyList()
    private var settings: Settings = Settings()
    private var purchases: List<Purchase> = emptyList()
    private val logLines = ArrayDeque<String>()
    /** Files found damaged at start (set aside as NAME.bad; told in the log). Declared before init: init fills it. */
    val damaged = ArrayList<String>()
    var onChange: (() -> Unit)? = null

    init {
        dir.mkdirs()
        products = list("products.json")?.mapNotNull { it.asMap()?.let(Product::fromMap) } ?: emptyList()
        settings = read("settings.json")?.let { t -> MiniJson.obj(t) ?: run { setAside("settings.json"); null } }.let(Settings::fromMap)
        purchases = list("purchases.json")?.mapNotNull { it.asMap()?.let(Purchase::fromMap) } ?: emptyList()
        read("log.txt")?.lines()?.filter { it.isNotBlank() }?.takeLast(LOG_MAX)?.forEach { logLines.addLast(it) }
        if (damaged.isNotEmpty()) logLines.addLast("! These files were damaged and set aside (the app started without them): ${damaged.joinToString()}")
        // a checkout that was running when the app was closed: it is not running any more (the lock fields stay as they were)
        if (products.any { it.inProgress }) { products = products.map { it.copy(inProgress = false) }; saveProducts() }
    }

    /** A file that can't be read (damaged) is kept aside as NAME.bad and the app starts without it - it never stops the app. */
    private fun list(name: String): List<*>? {
        val t = read(name) ?: return null
        return try { MiniJson.read(t) as? List<*> ?: throw IllegalArgumentException("not a list") } catch (e: Exception) { setAside(name); null }
    }
    private fun setAside(name: String) {
        try { File(dir, name).renameTo(File(dir, "$name.bad")) } catch (e: Exception) {}
        damaged.add(name)
    }

    private fun read(name: String): String? = try { File(dir, name).takeIf { it.exists() }?.readText() } catch (e: Exception) { null }
    private fun write(name: String, text: String) {
        if (frozen) return                             // (1.1.1: saved data was just loaded - nothing is written over it before the restart)
        dir.mkdirs()                                   // (the folder is always there - unless removed under us; then it is made again)
        val tmp = File(dir, "$name.tmp"); tmp.writeText(text)
        if (!tmp.renameTo(File(dir, name))) { File(dir, name).delete(); tmp.renameTo(File(dir, name)) }
    }
    private fun saveProducts() = write("products.json", MiniJson.write(products.map { it.toMap() }))

    fun products(): List<Product> = synchronized(lock) { products }
    fun product(id: String): Product? = synchronized(lock) { products.firstOrNull { it.id == id } }
    fun settings(): Settings = synchronized(lock) { settings }
    fun purchases(): List<Purchase> = synchronized(lock) { purchases }
    fun log(): List<String> = synchronized(lock) { logLines.toList() }

    fun update(id: String, f: (Product) -> Product): Product? {
        val out = synchronized(lock) {
            val i = products.indexOfFirst { it.id == id }; if (i < 0) return null
            val n = f(products[i]); products = products.toMutableList().also { it[i] = n }; saveProducts(); n
        }
        onChange?.invoke(); return out
    }
    /** 1.1.15: the product as the FILE holds it now fits [pred] - read back from storage (a lock that only lives in memory is no lock). */
    fun savedAs(id: String, pred: (Product) -> Boolean): Boolean = synchronized(lock) {
        if (frozen) return@synchronized false
        try { (list("products.json") ?: emptyList<Any?>()).mapNotNull { it.asMap()?.let(Product::fromMap) }.firstOrNull { it.id == id }?.let(pred) == true } catch (e: Exception) { false }
    }
    fun add(p: Product): Boolean {
        synchronized(lock) { if (products.any { it.asin == p.asin }) return false; products = products + p; saveProducts() }
        onChange?.invoke(); return true
    }
    fun remove(id: String) { synchronized(lock) { products = products.filter { it.id != id }; saveProducts() }; onChange?.invoke() }
    fun setSettings(f: (Settings) -> Settings): Settings {
        val s = synchronized(lock) { settings = f(settings); write("settings.json", MiniJson.write(settings.toMap())); settings }
        onChange?.invoke(); return s
    }
    fun addPurchase(p: Purchase) {
        synchronized(lock) { purchases = (listOf(p) + purchases).take(500); write("purchases.json", MiniJson.write(purchases.map { it.toMap() })) }
        onChange?.invoke()
    }
    /** [quiet] (2.13): a detail for the problem reports only - kept in the log (and sent with a report) but not shown in Activity. */
    fun log(line: String, quiet: Boolean = false) {
        val t = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(clock()))
        synchronized(lock) {
            logLines.addLast("$t  ${if (quiet) QUIET else ""}$line"); while (logLines.size > LOG_MAX) logLines.removeFirst()
            if (++writes % 10 == 0 || line.startsWith("!")) write("log.txt", logLines.joinToString("\n"))
        }
        onChange?.invoke()
    }
    fun flushLog() = synchronized(lock) { write("log.txt", logLines.joinToString("\n")) }
    private var writes = 0

    /** A small file of its own (the desktop link): read / written whole, safely. */
    fun readFile(name: String): String? = synchronized(lock) { read(name) }
    fun writeFile(name: String, text: String) = synchronized(lock) { write(name, text) }

    /** 1.1.1 ("Load my data"): these files are put in place whole and everything kept in memory is read from them again. A file
     *  given as null is removed. Whoever keeps a copy of its own (the device link, the crowd) reads its file again after a restart -
     *  the app restarts itself right after ([freeze] keeps anything still running from writing over the loaded files until then). */
    fun restore(files: Map<String, String?>) {
        synchronized(lock) {
            for ((name, text) in files) if (text == null) try { File(dir, name).delete() } catch (e: Exception) { } else write(name, text)
            products = (list("products.json")?.mapNotNull { it.asMap()?.let(Product::fromMap) } ?: emptyList()).map { it.copy(inProgress = false) }
            settings = Settings.fromMap(read("settings.json")?.let { MiniJson.obj(it) })
            purchases = list("purchases.json")?.mapNotNull { it.asMap()?.let(Purchase::fromMap) } ?: emptyList()
            logLines.clear(); read("log.txt")?.lines()?.filter { it.isNotBlank() }?.takeLast(LOG_MAX)?.forEach { logLines.addLast(it) }
        }
        onChange?.invoke()
    }
    fun freeze() { synchronized(lock) { frozen = true } }
    @Volatile private var frozen = false

    fun newId(): String = synchronized(lock) { "p" + clock().toString(36) + (products.size + 1) }

    companion object {
        const val LOG_MAX = 400
        /** 2.13 (owner: "All of the crossed out alerts are useless and shouldn't be included"): the mark of a report-only line. */
        const val QUIET = "· "
        /** What Activity (and a product's Latest) shows: every line but the report-only details. */
        fun shown(lines: List<String>): List<String> = lines.filter { !it.contains("  $QUIET") }
    }
}
