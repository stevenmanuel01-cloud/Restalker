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
    /** 1.1.15: the lasting Activity record (when, the line) - declared before init: init fills it. */
    private val actLines = ArrayDeque<Pair<Long, String>>()
    private var actWrites = 0
    @Volatile private var frozen = false
    /** Files found damaged at start (set aside as NAME.bad; told in the log). Declared before init: init fills it. */
    val damaged = ArrayList<String>()
    var onChange: (() -> Unit)? = null

    init {
        dir.mkdirs()
        products = list("products.json")?.mapNotNull { it.asMap()?.let(Product::fromMap) } ?: emptyList()
        settings = read("settings.json")?.let { t -> MiniJson.obj(t) ?: run { setAside("settings.json"); null } }.let(Settings::fromMap)
        purchases = list("purchases.json")?.mapNotNull { it.asMap()?.let(Purchase::fromMap) } ?: emptyList()
        read("log.txt")?.lines()?.filter { it.isNotBlank() }?.takeLast(LOG_MAX)?.forEach { logLines.addLast(noPlace(it)) }
        loadActivity()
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
            val full = "$t  ${if (quiet) QUIET else ""}$line"
            logLines.addLast(full); while (logLines.size > LOG_MAX) logLines.removeFirst()
            if (++writes % 10 == 0 || line.startsWith("!")) write("log.txt", logLines.joinToString("\n"))
            if (!quiet && ActivityLog.important(full)) addActivity(clock(), full)
        }
        onChange?.invoke()
    }
    fun flushLog() = synchronized(lock) { write("log.txt", logLines.joinToString("\n")) }
    private var writes = 0

    // ---- 1.1.15 (owner, 2026-12-06: "the app is not saving and displaying activity logs correctly. It is only showing the data for the
    // current day, whereas it should contain a running log ... of all activity"): the log above is the app's working record - its
    // newest 400 lines, most of them details for a report - so Activity, which was made from it, reached back a few hours. What
    // Activity shows now has a record of its own (activity.txt): every line that counts as an event, kept for ACT_KEEP_MS (90
    // days, ACT_MAX lines at most), added to line by line, saved with "Save my data" and brought back by "Load my data".
    private fun loadActivity() {
        actLines.clear()
        val t = read(ACT_FILE)?.let { old -> noPlace(old).also { if (it != old) try { write(ACT_FILE, it) } catch (e: Exception) { } } }
        if (t == null) {
            // (the first start with this record: what the working log still holds is taken over)
            val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
            val f = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            for (l in logLines) if (ActivityLog.important(l)) {
                val at = try { f.parse("$year-" + l.substring(0, 14))?.time ?: clock() } catch (e: Exception) { clock() }
                actLines.addLast((if (at > clock() + 86_400_000L) at - 365L * 86_400_000L else at) to l)
            }
            if (actLines.isNotEmpty()) saveActivity()
            return
        }
        for (row in t.lines()) { val i = row.indexOf('\t'); if (i <= 0) continue; val at = row.substring(0, i).toLongOrNull() ?: continue; actLines.addLast(at to row.substring(i + 1)) }
        while (actLines.size > ACT_MAX) actLines.removeFirst()
    }
    private fun saveActivity() { try { write(ACT_FILE, actLines.joinToString("\n") { "${it.first}\t${it.second}" }) } catch (e: Exception) { } }
    private fun addActivity(at: Long, full: String) {
        actLines.addLast(at to full)
        val old = at - ACT_KEEP_MS
        var cut = false
        while (actLines.size > ACT_MAX || (actLines.isNotEmpty() && actLines.first().first < old)) { actLines.removeFirst(); cut = true }
        if (frozen) return
        // (one line is added to the file; the whole file is written anew only when old lines were dropped, and now and then)
        if (cut || ++actWrites % 200 == 0) saveActivity()
        else try { dir.mkdirs(); File(dir, ACT_FILE).appendText((if (File(dir, ACT_FILE).length() > 0) "\n" else "") + "$at\t$full") } catch (e: Exception) { }
    }
    /** What Activity shows: every event line of the last 90 days, oldest first (the log's own form: "MM-dd HH:mm:ss  text"). */
    fun activity(): List<String> = synchronized(lock) { actLines.map { it.second } }
    fun activitySpan(): String = synchronized(lock) {
        if (actLines.isEmpty()) "Activity record: empty" else "Activity record (1.1.15: kept 90 days, saved with your data): ${actLines.size} event lines, the oldest of " +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(actLines.first().first)) }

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
            logLines.clear(); read("log.txt")?.lines()?.filter { it.isNotBlank() }?.takeLast(LOG_MAX)?.forEach { logLines.addLast(noPlace(it)) }
            loadActivity()
        }
        onChange?.invoke()
    }
    fun freeze() { synchronized(lock) { frozen = true } }

    fun newId(): String = synchronized(lock) { "p" + clock().toString(36) + (products.size + 1) }

    companion object {
        const val LOG_MAX = 400
        const val ACT_FILE = "activity.txt"
        // 1.1.16 (owner, 2026-12-06: "We don't need or want any location data to be stored or transmitted at all"): until 1.1.15
        // the record of a page that could not be read carried the page's first words - at Walmart and Target the town and ZIP the
        // store shows. Those words are taken out of everything that was kept (and are not written any more: AmazonWeb.facts).
        private val BEGINS = Regex(", begins: \"[^\"\n]*\"?")
        fun noPlace(text: String): String = if (text.contains("begins: \"")) BEGINS.replace(text, "") else text
        const val ACT_MAX = 6000
        const val ACT_KEEP_MS = 90L * 86_400_000L
        /** 2.13 (owner: "All of the crossed out alerts are useless and shouldn't be included"): the mark of a report-only line. */
        const val QUIET = "· "
        /** What Activity (and a product's Latest) shows: every line but the report-only details. */
        fun shown(lines: List<String>): List<String> = lines.filter { !it.contains("  $QUIET") }
    }
}
