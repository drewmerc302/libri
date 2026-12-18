@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package libri.app.store

import cnames.structs.sqlite3
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import libri.core.platform.Storage
import libri.ios.sqlite.sqlite3_close
import libri.ios.sqlite.sqlite3_exec
import libri.ios.sqlite.sqlite3_open
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_group_async
import platform.darwin.dispatch_group_create
import platform.darwin.dispatch_group_wait
import platform.darwin.DISPATCH_TIME_FOREVER
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageTest {
    private val dir = NSTemporaryDirectory() + "libri-sql-" + NSUUID().UUIDString
    private val path = "$dir/libri.db"
    private val opened = ArrayList<SqlStorage>()

    private fun open(): SqlStorage {
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        return SqlStorage(path).also { opened.add(it) }
    }

    @AfterTest
    fun cleanUp() {
        opened.forEach { it.close() }
        NSFileManager.defaultManager.removeItemAtPath(dir, error = null)
    }

    private val sample: List<Any?> = listOf(
        mapOf("title" to "A Tale", "pages" to 312.0, "read" to true, "tags" to listOf("a", "b"), "note" to null),
        listOf(1.0, 2.5, -3.0, "x", false, null, mapOf("k" to listOf<Any?>())),
        42.0, -0.5, "plain", "", "line\nbreak \"quoted\" \\ back \u00e9\u4e2d\ud83d\ude00", true, false,
    )

    @Test
    fun everyStoreRoundTripsEveryJsonShape() {
        val s = open()
        for (store in Storage.STORES) {
            sample.forEachIndexed { i, v -> s.put(store, "k$i", v) }
            sample.forEachIndexed { i, v -> assertEquals(v, s.get(store, "k$i"), "$store k$i") }
            assertEquals(sample, s.all(store), store)
            assertEquals(sample.indices.map { "k$it" }, s.keys(store), store)
            assertEquals(sample.indices.map { "k$it" to sample[it] }, s.entries(store), store)
        }
    }

    @Test
    fun nullIsStoredAndMissingReadsAsNull() {
        val s = open()
        s.put(Storage.BOOKS, "a", null)
        assertNull(s.get(Storage.BOOKS, "a"))
        assertEquals(listOf("a"), s.keys(Storage.BOOKS))
        assertEquals(listOf<Any?>(null), s.all(Storage.BOOKS))
        assertNull(s.get(Storage.BOOKS, "missing"))
    }

    @Test
    fun putReplacesAndDeleteRemoves() {
        val s = open()
        s.put(Storage.SETTINGS, "k", "one")
        s.put(Storage.SETTINGS, "k", "two")
        assertEquals("two", s.get(Storage.SETTINGS, "k"))
        assertEquals(1, s.keys(Storage.SETTINGS).size)
        s.delete(Storage.SETTINGS, "k")
        assertNull(s.get(Storage.SETTINGS, "k"))
        assertTrue(s.keys(Storage.SETTINGS).isEmpty())
        s.delete(Storage.SETTINGS, "never")
    }

    @Test
    fun storesAreSeparate() {
        val s = open()
        s.put(Storage.BOOKS, "k", "book")
        s.put(Storage.POSITIONS, "k", "position")
        assertEquals("book", s.get(Storage.BOOKS, "k"))
        assertEquals("position", s.get(Storage.POSITIONS, "k"))
        assertFailsWith<IllegalArgumentException> { s.get("nope", "k") }
        assertFailsWith<IllegalArgumentException> { s.put("books\" ; DROP TABLE books; --", "k", 1.0) }
    }

    @Test
    fun keysComeInCodePointOrder() {
        val s = open()
        // Code point order, not UTF-16 order: U+FF5E sorts before U+1F600 although its UTF-16 unit is greater than the surrogate's.
        val keys = listOf("b", "B", "a", "\uff5e", "\ud83d\ude00", "a1", "A", "10", "9", "\u00e9")
        keys.forEach { s.put(Storage.BOOKMARKS, it, it) }
        val expected = listOf("10", "9", "A", "B", "a", "a1", "b", "\u00e9", "\uff5e", "\ud83d\ude00")
        assertEquals(expected, s.keys(Storage.BOOKMARKS))
        assertEquals(expected, s.all(Storage.BOOKMARKS))
        assertEquals(expected, s.entries(Storage.BOOKMARKS).map { it.first })
    }

    @Test
    fun prefixQueriesAreExactForAnyText() {
        val s = open()
        val keys = listOf("book1:a", "book1:b", "book10:a", "Book1:a", "book2:a", "book1", "book", "bo\u00e9", "book1:\ud83d\ude00", "%", "_", "book1:%")
        keys.forEach { s.put(Storage.HIGHLIGHTS, it, it) }
        assertEquals(listOf("book1:%", "book1:a", "book1:b", "book1:\ud83d\ude00"), s.all(Storage.HIGHLIGHTS, "book1:"))
        assertEquals(listOf("book1", "book10:a", "book1:%", "book1:a", "book1:b", "book1:\ud83d\ude00"), s.all(Storage.HIGHLIGHTS, "book1"))
        assertEquals(listOf("%"), s.all(Storage.HIGHLIGHTS, "%"))
        assertEquals(listOf("_"), s.all(Storage.HIGHLIGHTS, "_"))
        assertTrue(s.all(Storage.HIGHLIGHTS, "zzz").isEmpty())
        assertEquals(keys.size, s.all(Storage.HIGHLIGHTS).size)
        s.deletePrefix(Storage.HIGHLIGHTS, "book1:")
        assertEquals(listOf("%", "Book1:a", "_", "book", "book1", "book10:a", "book2:a", "bo\u00e9"), s.keys(Storage.HIGHLIGHTS))
        s.deletePrefix(Storage.HIGHLIGHTS, "")
        assertTrue(s.keys(Storage.HIGHLIGHTS).isEmpty())
    }

    @Test
    fun prefixEndingInTheLastCodePointStillBounds() {
        val s = open()
        val top = "\udbff\udfff"
        listOf("a$top", "a$top$top", "a$top!", "b", "a").forEach { s.put(Storage.FOLDERS, it, it) }
        assertEquals(listOf("a$top", "a$top!", "a$top$top"), s.all(Storage.FOLDERS, "a$top"))
        assertEquals(listOf("a$top$top"), s.all(Storage.FOLDERS, "a$top$top"))
        s.put(Storage.FOLDERS, top, "top")
        s.put(Storage.FOLDERS, "$top$top", "toptop")
        assertEquals(listOf("top", "toptop"), s.all(Storage.FOLDERS, top))
    }

    @Test
    fun putManyIsOneTransactionAndRollsBackOnFailure() {
        val s = open()
        val entries = (0 until 200).map { "k${it.toString().padStart(3, '0')}" to mapOf("n" to it.toDouble()) }
        s.putMany(Storage.AUDIOBOOKS, entries)
        assertEquals(entries, s.entries(Storage.AUDIOBOOKS))
        s.putMany(Storage.AUDIOBOOKS, emptyList())
        assertEquals(200, s.keys(Storage.AUDIOBOOKS).size)

        // A value Json cannot write (an object it has no encoding for) must leave nothing of the batch behind.
        assertFailsWith<Throwable> { s.putMany(Storage.AUDIOBOOKS, listOf("new1" to "ok", "new2" to Any(), "new3" to "ok")) }
        assertNull(s.get(Storage.AUDIOBOOKS, "new1"))
        assertEquals(200, s.keys(Storage.AUDIOBOOKS).size)
        // and the connection is still usable afterwards
        s.put(Storage.AUDIOBOOKS, "after", "fine")
        assertEquals("fine", s.get(Storage.AUDIOBOOKS, "after"))
    }

    @Test
    fun aReopenKeepsTheData() {
        val a = open()
        a.put(Storage.BOOKS, "kept", mapOf("v" to 1.0))
        a.putMany(Storage.POSITIONS, listOf("p" to "q"))
        a.close()
        val b = open()
        assertEquals(mapOf("v" to 1.0), b.get(Storage.BOOKS, "kept"))
        assertEquals("q", b.get(Storage.POSITIONS, "p"))
        assertTrue(NSFileManager.defaultManager.fileExistsAtPath(path))
    }

    @Test
    fun aDamagedRowReadsAsNull() {
        val s = open()
        s.put(Storage.BOOKS, "good", "x")
        s.close()
        // A second handle writes text that is not JSON straight into the table.
        val raw = SqlRaw(path)
        raw.exec("INSERT OR REPLACE INTO \"books\" (key, value) VALUES ('bad', '{not json')")
        raw.close()
        val again = open()
        assertNull(again.get(Storage.BOOKS, "bad"))
        assertEquals(listOf<Any?>(null, "x"), again.all(Storage.BOOKS))
    }

    @Test
    fun twoThreadsWritingAtOnceLoseNothing() {
        val s = open()
        val group = dispatch_group_create()
        val queue = dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)
        val errors = ArrayList<Throwable>()
        for (t in 0 until 2) {
            dispatch_group_async(group, queue) {
                try {
                    for (i in 0 until 300) {
                        s.put(Storage.BOOKS, "t$t-${i.toString().padStart(4, '0')}", mapOf("t" to t.toDouble(), "i" to i.toDouble()))
                        if (i % 50 == 0) s.putMany(Storage.POSITIONS, (0 until 20).map { "t$t-$i-$it" to it.toDouble() })
                        s.get(Storage.BOOKS, "t${1 - t}-0000")
                        s.keys(Storage.BOOKS)
                    }
                } catch (e: Throwable) {
                    errors.add(e)
                }
            }
        }
        dispatch_group_wait(group, DISPATCH_TIME_FOREVER)
        assertTrue(errors.isEmpty(), "failed: $errors")
        assertEquals(600, s.keys(Storage.BOOKS).size)
        assertEquals(300, s.all(Storage.BOOKS, "t0-").size)
        assertEquals(300, s.all(Storage.BOOKS, "t1-").size)
        assertEquals(2 * 6 * 20, s.keys(Storage.POSITIONS).size)
        assertEquals(mapOf("t" to 1.0, "i" to 299.0), s.get(Storage.BOOKS, "t1-0299"))
    }
}

/** A second, plain SQLite handle on the database file, for the test that writes what SqlStorage never would. */
private class SqlRaw(path: String) {
    private val db: CPointer<sqlite3> = memScoped {
        val out = alloc<CPointerVar<sqlite3>>()
        check(sqlite3_open(path, out.ptr) == 0) { "cannot open $path" }
        out.value!!
    }

    fun exec(sql: String) = check(sqlite3_exec(db, sql, null, null, null) == 0) { "failed: $sql" }

    fun close() {
        sqlite3_close(db)
    }
}
