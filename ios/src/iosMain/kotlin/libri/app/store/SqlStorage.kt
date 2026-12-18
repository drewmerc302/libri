@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.store

import android.content.Context
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.value
import libri.core.platform.Storage
import libri.core.util.Json
import libri.engine.port.synchronized
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import libri.ios.sqlite.SQLITE_DONE
import libri.ios.sqlite.SQLITE_NULL
import libri.ios.sqlite.SQLITE_OPEN_CREATE
import libri.ios.sqlite.SQLITE_OPEN_FULLMUTEX
import libri.ios.sqlite.SQLITE_OPEN_READWRITE
import libri.ios.sqlite.SQLITE_ROW
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.toCPointer
import cnames.structs.sqlite3
import libri.ios.sqlite.sqlite3_bind_text
import libri.ios.sqlite.sqlite3_busy_timeout
import libri.ios.sqlite.sqlite3_close
import libri.ios.sqlite.sqlite3_column_bytes
import libri.ios.sqlite.sqlite3_column_text
import libri.ios.sqlite.sqlite3_column_type
import libri.ios.sqlite.sqlite3_errmsg
import libri.ios.sqlite.sqlite3_exec
import libri.ios.sqlite.sqlite3_finalize
import libri.ios.sqlite.sqlite3_open_v2
import libri.ios.sqlite.sqlite3_prepare_v2
import libri.ios.sqlite.sqlite3_reset
import libri.ios.sqlite.sqlite3_step
import cnames.structs.sqlite3_stmt
import kotlinx.cinterop.toKString

/** SQLite refused a statement or the file would not open: the iOS twin of android.database.sqlite.SQLiteException. */
class SqlException(message: String) : RuntimeException(message)

/**
 * The library's records in SQLite: a table per store, `key TEXT PRIMARY KEY, value TEXT`, the value JSON, as on Android
 * (same file name, tables and encoding, so a library backup and docs/DATA.md hold for both). Write-ahead logging is on.
 * One connection, every call under this object's monitor (what SQLiteOpenHelper's one writable database gives on
 * Android); the first call opens the database. Keys are in code point order (SQLite compares UTF-8 bytes). A store name
 * outside [Storage.STORES] throws IllegalArgumentException; a failing database throws [SqlException]; a value that is
 * not JSON (a damaged row) reads as null.
 */
class SqlStorage internal constructor(private val path: String) : Storage {
    /** The database in the app's Application Support folder (created on first use), like Android's `databases/libri.db`. */
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : this(defaultPath())

    private val lock = Any()
    private var handle: CPointer<sqlite3>? = null

    /** Closes the connection; the next call opens it again. Not on Android's API: for tests that reopen the file. */
    internal fun close() = synchronized(lock) {
        handle?.let { sqlite3_close(it) }
        handle = null
    }

    override fun get(store: String, key: String): Any? = synchronized(lock) {
        val sql = "SELECT value FROM ${table(store)} WHERE key = ?"
        query(sql, listOf(key)) { s -> if (s.next()) s.json(0) else null }
    }

    override fun put(store: String, key: String, value: Any?) {
        val text = Json.write(value)
        synchronized(lock) { run("INSERT OR REPLACE INTO ${table(store)} (key, value) VALUES (?, ?)", listOf(key, text)) }
    }

    /** Whole or not at all: a value that cannot be written as JSON, or any failing row, rolls the lot back. */
    override fun putMany(store: String, entries: List<Pair<String, Any?>>) {
        val sql = "INSERT OR REPLACE INTO ${table(store)} (key, value) VALUES (?, ?)"
        synchronized(lock) {
            val d = db()
            exec(d, "BEGIN IMMEDIATE")
            var ok = false
            try {
                val s = prepare(d, sql)
                try {
                    for ((key, value) in entries) {
                        s.bind(1, key)
                        s.bind(2, Json.write(value))
                        s.stepDone()
                        sqlite3_reset(s.stmt)
                    }
                } finally {
                    sqlite3_finalize(s.stmt)
                }
                exec(d, "COMMIT")
                ok = true
            } finally {
                if (!ok) sqlite3_exec(d, "ROLLBACK", null, null, null)
            }
        }
    }

    override fun delete(store: String, key: String) {
        synchronized(lock) { run("DELETE FROM ${table(store)} WHERE key = ?", listOf(key)) }
    }

    override fun deletePrefix(store: String, prefix: String) {
        val (where, args) = prefixRange(prefix)
        synchronized(lock) { run("DELETE FROM ${table(store)}$where", args) }
    }

    override fun all(store: String, prefix: String): List<Any?> {
        val (where, args) = prefixRange(prefix)
        return synchronized(lock) {
            query("SELECT value FROM ${table(store)}$where ORDER BY key", args) { s ->
                val out = ArrayList<Any?>()
                while (s.next()) out.add(s.json(0))
                out
            }
        }
    }

    override fun entries(store: String): List<Pair<String, Any?>> = synchronized(lock) {
        query("SELECT key, value FROM ${table(store)} ORDER BY key", emptyList()) { s ->
            val out = ArrayList<Pair<String, Any?>>()
            while (s.next()) out.add((s.text(0) ?: "") to s.json(1))
            out
        }
    }

    override fun keys(store: String): List<String> = synchronized(lock) {
        query("SELECT key FROM ${table(store)} ORDER BY key", emptyList()) { s ->
            val out = ArrayList<String>()
            while (s.next()) out.add(s.text(0) ?: "")
            out
        }
    }

    // ---- the connection ----

    /** The open connection, opened (and the tables made) on first use. Call under [lock]. */
    private fun db(): CPointer<sqlite3> {
        handle?.let { return it }
        val opened = memScoped {
            val out = alloc<CPointerVar<sqlite3>>()
            val rc = sqlite3_open_v2(path, out.ptr, SQLITE_OPEN_READWRITE or SQLITE_OPEN_CREATE or SQLITE_OPEN_FULLMUTEX, null)
            val d = out.value
            if (rc != 0) {
                val why = if (d != null) sqlite3_errmsg(d)?.toKString() else null
                if (d != null) sqlite3_close(d)
                throw SqlException("cannot open $path: ${why ?: "code $rc"}")
            }
            d!!
        }
        try {
            sqlite3_busy_timeout(opened, 10_000)
            exec(opened, "PRAGMA journal_mode=WAL")
            exec(opened, "PRAGMA synchronous=NORMAL")
            // WITHOUT ROWID keeps each table in key order in one tree, so a store read in key order is one straight walk.
            for (store in Storage.STORES) {
                exec(opened, "CREATE TABLE IF NOT EXISTS \"$store\" (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) WITHOUT ROWID")
            }
        } catch (e: Throwable) {
            sqlite3_close(opened)
            throw e
        }
        handle = opened
        return opened
    }

    private fun exec(d: CPointer<sqlite3>, sql: String) {
        val rc = sqlite3_exec(d, sql, null, null, null)
        if (rc != 0) throw SqlException("${sqlite3_errmsg(d)?.toKString()} ($sql)")
    }

    private class Statement(val db: CPointer<sqlite3>, val stmt: CPointer<sqlite3_stmt>) {
        fun bind(index: Int, text: String) {
            val bytes = text.encodeToByteArray()
            // The explicit byte count keeps a NUL inside the text; TRANSIENT makes SQLite copy it before this call returns.
            val rc = sqlite3_bind_text(stmt, index, text, bytes.size, TRANSIENT)
            if (rc != 0) throw SqlException("bind: ${sqlite3_errmsg(db)?.toKString()}")
        }

        fun next(): Boolean {
            val rc = sqlite3_step(stmt)
            if (rc == SQLITE_ROW) return true
            if (rc == SQLITE_DONE) return false
            throw SqlException("step: ${sqlite3_errmsg(db)?.toKString()}")
        }

        fun stepDone() {
            while (next()) { /* no rows expected */ }
        }

        /** Column `i` as text; null for SQL NULL. Read by byte count, so a NUL inside is kept. */
        fun text(i: Int): String? {
            if (sqlite3_column_type(stmt, i) == SQLITE_NULL) return null
            val n = sqlite3_column_bytes(stmt, i)
            val p = sqlite3_column_text(stmt, i) ?: return ""
            return if (n == 0) "" else p.readBytes(n).decodeToString()
        }

        /** Column `i` parsed as JSON: null for SQL NULL or a value that is not JSON. */
        fun json(i: Int): Any? {
            val t = text(i) ?: return null
            return try {
                Json.parse(t)
            } catch (e: Json.JsonError) {
                null
            }
        }
    }

    private fun prepare(d: CPointer<sqlite3>, sql: String): Statement = memScoped {
        val out = alloc<CPointerVar<sqlite3_stmt>>()
        val rc = sqlite3_prepare_v2(d, sql, -1, out.ptr, null)
        val s = out.value
        if (rc != 0 || s == null) throw SqlException("${sqlite3_errmsg(d)?.toKString()} ($sql)")
        Statement(d, s)
    }

    private fun run(sql: String, args: List<String>) {
        val s = prepare(db(), sql)
        try {
            args.forEachIndexed { i, a -> s.bind(i + 1, a) }
            s.stepDone()
        } finally {
            sqlite3_finalize(s.stmt)
        }
    }

    private fun <T> query(sql: String, args: List<String>, read: (Statement) -> T): T {
        val s = prepare(db(), sql)
        try {
            args.forEachIndexed { i, a -> s.bind(i + 1, a) }
            return read(s)
        } finally {
            sqlite3_finalize(s.stmt)
        }
    }

    /** The store's table, quoted. Only the known stores, so no other text ever reaches the SQL. */
    private fun table(store: String): String {
        require(store in Storage.STORES) { "no store named $store" }
        return "\"$store\""
    }

    /** Keys starting with `prefix` as a primary-key range: exact for any text, unlike LIKE (case, escaping). */
    private fun prefixRange(prefix: String): Pair<String, List<String>> {
        if (prefix.isEmpty()) return "" to emptyList()
        val after = after(prefix) ?: return " WHERE key >= ?" to listOf(prefix)
        return " WHERE key >= ? AND key < ?" to listOf(prefix, after)
    }

    /**
     * The smallest text greater than every text that starts with `prefix`: its last code point raised by one (past the
     * surrogates), dropping trailing U+10FFFF first. Null when the prefix is nothing but U+10FFFF: then every key from it
     * on starts with it. SQLite compares text as UTF-8 bytes, which is code point order, so this bound is exact.
     */
    private fun after(prefix: String): String? {
        var end = prefix.length
        while (end > 0) {
            var start = end - 1
            if (prefix[start].isLowSurrogate() && start > 0 && prefix[start - 1].isHighSurrogate()) start--
            val last = if (end - start == 2) 0x10000 + ((prefix[start].code - 0xD800) shl 10) + (prefix[start + 1].code - 0xDC00) else prefix[start].code
            if (last < 0x10FFFF) {
                val next = if (last + 1 in 0xD800..0xDFFF) 0xE000 else last + 1
                val sb = StringBuilder(end)
                sb.append(prefix, 0, start)
                if (next >= 0x10000) {
                    val v = next - 0x10000
                    sb.append((0xD800 + (v shr 10)).toChar()).append((0xDC00 + (v and 0x3FF)).toChar())
                } else {
                    sb.append(next.toChar())
                }
                return sb.toString()
            }
            end = start
        }
        return null
    }

    private companion object {
        const val NAME = "libri.db"

        /** SQLITE_TRANSIENT, a macro the C import skips: the destructor "pointer" -1 tells SQLite to copy the bound text. */
        val TRANSIENT: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = (-1L).toCPointer()

        /** `<Application Support>/libri.db`, the folder made if missing. */
        fun defaultPath(): String {
            val base = (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String) ?: "."
            NSFileManager.defaultManager.createDirectoryAtPath(base, withIntermediateDirectories = true, attributes = null, error = null)
            return "$base/$NAME"
        }
    }
}
