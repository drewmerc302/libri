package droid

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.Random
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JvmUtilTest {
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int): Date {
        val c = Calendar.getInstance()
        c.clear()
        c.set(y, m, d, h, min, s)
        return c.time
    }

    @Test fun simpleDateFormatPatterns() {
        val d = at(2026, Calendar.MARCH, 7, 9, 5, 3)
        assertEquals("2026-03-07 09:05", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(d))
        assertEquals("2026-03-07", SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(d))
        assertEquals("09:05:03.000", SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(d))
        assertEquals("7 March 2026", SimpleDateFormat("d MMMM yyyy", Locale.UK).format(d))
        assertEquals("7 Mar, 09:05", SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(d))
    }

    @Test fun calendarAddAndActualMaximum() {
        val c = Calendar.getInstance()
        c.clear()
        c.set(2026, Calendar.JANUARY, 31, 0, 0, 0)
        c.add(Calendar.MONTH, 1)
        assertEquals(28, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.FEBRUARY, c.get(Calendar.MONTH))
        assertEquals(28, c.getActualMaximum(Calendar.DAY_OF_MONTH))
        c.add(Calendar.DAY_OF_MONTH, 1)
        assertEquals(Calendar.MARCH, c.get(Calendar.MONTH))
        assertEquals(1, c.get(Calendar.DAY_OF_MONTH))
    }

    @Test fun concurrentHashMapBasics() {
        val m = ConcurrentHashMap<String, Int>()
        assertNull(m.putIfAbsent("a", 1))
        assertEquals(1, m.putIfAbsent("a", 2))
        m.merge("a", 5) { x, y -> x + y }
        assertEquals(6, m["a"])
        assertEquals(7, m.compute("a") { _, v -> (v ?: 0) + 1 })
        assertEquals(1, m.size)
        val set = ConcurrentHashMap.newKeySet<String>()
        assertTrue(set.add("x"))
        assertTrue(!set.add("x"))
    }

    @Test fun treeMapIsSorted() {
        val m = TreeMap<String, Int>()
        m["b"] = 2; m["a"] = 1; m["c"] = 3
        assertEquals(listOf("a", "b", "c"), m.keys.toList())
    }

    @Test fun collectionsSynchronizedAndUnmodifiable() {
        val l = Collections.synchronizedList(ArrayList<Int>())
        l.add(2); l.add(1)
        Collections.sort(l)
        assertEquals(listOf(1, 2), l)
        val s = Collections.synchronizedSet(HashSet<String>())
        assertTrue(s.add("q"))
        assertEquals(0, Collections.emptyList<Int>().size)
        assertEquals(listOf(9), Collections.singletonList(9))
    }

    @Test fun crc32KnownValue() {
        val crc = CRC32()
        crc.update("123456789".encodeToByteArray())
        assertEquals(0xCBF43926L, crc.value)
    }

    @Test fun urlEncoder() {
        assertEquals("a+b%26c", URLEncoder.encode("a b&c", "UTF-8"))
        assertEquals("%C3%A9", URLEncoder.encode("\u00e9", "UTF-8"))
        assertEquals("abc-_.*", URLEncoder.encode("abc-_.*", "UTF-8"))
    }

    @Test fun stringFormatForms() {
        assertEquals("1,234,567", String.format(Locale.UK, "%,d", 1234567))
        assertEquals("3.5", String.format("%.1f", 3.45f.toDouble() + 0.05))
        assertEquals("#00ff7f", String.format("#%06x", 0x00ff7f))
        assertEquals("12.35\u00d7", String.format("%.2f\u00d7", 12.345))
        assertEquals("50.0%", String.format("%.1f%%", 50.0))
        assertEquals("  7|7  |007", String.format("%3d|%-3d|%03d", 7, 7, 7))
        assertEquals("a-1", String.format("%s-%d", "a", 1))
    }

    @Test fun stackTraceElementPresent() {
        val e = try { throw IllegalStateException("x") } catch (e: Exception) { e }
        assertTrue(e.stackTrace.isNotEmpty())
    }

    @Test fun linkedHashMapAccessOrderEvicts() {
        val m = object : LinkedHashMap<String, Int>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > 2
        }
        m["a"] = 1; m["b"] = 2
        m["a"]
        m["c"] = 3
        assertEquals(listOf("a", "c"), m.keys.toList())
    }

    @Test fun byteBufferOrderAndTypes() {
        val b = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x01020304)
        b.putFloat(1.5f)
        b.flip()
        assertEquals(0x01020304, b.getInt())
        assertEquals(1.5f, b.getFloat())
        val big = ByteBuffer.wrap(byteArrayOf(0, 0, 1, 0))
        assertEquals(256, big.getInt(0))
    }

    @Test fun randomMatchesJavaSequence() {
        val r = Random(42)
        assertEquals(0, r.nextInt(10))
        assertEquals(63, r.nextInt(100))
    }

    @Test fun mathSystemInteger() {
        assertEquals(3.0, Math.floor(3.7))
        assertEquals(3, Math.floorMod(-1, 4))
        assertEquals("ff", Integer.toHexString(255))
        assertEquals(Int.MAX_VALUE, Integer.MAX_VALUE)
        assertTrue(System.currentTimeMillis() > 1_700_000_000_000L)
        assertEquals(1, Integer.parseInt("1"))
    }
}
