package libri.core

import libri.core.library.KindTag
import libri.core.library.addedWords
import libri.core.library.agoWords
import libri.core.library.dayWords
import libri.core.library.extOf
import libri.core.library.kindTag
import libri.core.library.whenWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import libri.core.port.Calendar
import libri.core.port.TimeZone

/** test/list-details.test.ts: the list's details line. */
class ListDetailsTest {
    private val zone = TimeZone.getTimeZone("Europe/Bucharest")

    /** A local time, as `new Date(year, month, day, hour, minute)` (months from 0). */
    private fun local(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long =
        Calendar.getInstance(zone).apply { clear(); set(year, month, day, hour, minute) }.timeInMillis

    private val now = local(2026, 10, 22, 15, 30)
    private val hour = 3_600_000L

    @Test fun givesEachFormatItsKindClassAsTheAddSheetDoes() {
        assertEquals(KindTag("EPUB", "book"), kindTag("epub"))
        assertEquals("book", kindTag("fb2").tint)
        // Kindle's their own color (the round 3 board: PDF, MOBI, EPUB).
        assertEquals("mobi", kindTag("mobi").tint)
        assertEquals("mobi", kindTag("azw3").tint)
        assertEquals(KindTag("PDF", "pdf"), kindTag("pdf"))
        assertEquals(KindTag("CBZ", "comic"), kindTag("cbz"))
        assertEquals(KindTag("M4B", "audio"), kindTag("m4b", true))
        assertEquals(KindTag("AUDIO", "audio"), kindTag("", true))
        assertEquals("other", kindTag("xyz").tint)
        assertEquals("epub", extOf("The Salt Road.EPUB"))
        assertEquals("", extOf("noext"))
    }

    @Test fun saysWhenABookWasReadNeverOpenedOrFinished() {
        val opened = now - 2 * hour
        val added = now - 30 * 24 * hour
        assertEquals("Read 2 h ago", whenWords(opened, added, finished = false, listening = false, byAdded = false, now = now, zone = zone))
        assertEquals("Played 2 h ago", whenWords(opened, added, finished = false, listening = true, byAdded = false, now = now, zone = zone))
        assertEquals("Added 3 Nov", whenWords(null, local(2026, 10, 3, 9), finished = false, listening = false, byAdded = false, now = now, zone = zone))
        // Sorted by Recently added it always says Added.
        assertEquals("Added 3 Nov", whenWords(now - hour, local(2026, 10, 3, 9), finished = false, listening = false, byAdded = true, now = now, zone = zone))
        // A finished one has no "when": its progress line says Finished and the day.
        assertNull(whenWords(opened, added, finished = true, listening = false, byAdded = false, now = now, zone = zone))
    }

    @Test fun saysATimeShortly() {
        assertEquals("just now", agoWords(now - 20_000, now, zone))
        assertEquals("12 min ago", agoWords(now - 12 * 60_000, now, zone))
        assertEquals("yesterday", agoWords(local(2026, 10, 21, 23), now, zone))
        assertEquals("14 Nov", agoWords(local(2026, 10, 14, 10), now, zone))
        assertEquals("2 Jan 2025", dayWords(local(2025, 0, 2), now, zone))
        assertEquals("Added today", addedWords(now - hour, now, zone))
        assertEquals("Added yesterday", addedWords(local(2026, 10, 21, 8), now, zone))
    }
}
