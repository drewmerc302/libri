package libri.app.platform

import libri.engine.util.IntList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HyphensTest {
    private fun points(word: String, language: String, hyphens: Hyphens = Hyphens()): List<Int> {
        val into = IntList()
        hyphens.points(word.toCharArray(), 0, word.length, language, into)
        return List(into.size) { into[it] }
    }

    private fun show(word: String, at: List<Int>): String {
        val sb = StringBuilder()
        for (i in word.indices) {
            if (i in at) sb.append('-')
            sb.append(word[i])
        }
        return sb.toString()
    }

    @Test
    fun englishWordsGetRisingPointsInsideTheWord() {
        for (word in listOf("international", "hyphenation", "responsibility", "extraordinary")) {
            val at = points(word, "en")
            println("HYPHENS en $word -> ${show(word, at)}")
            assertTrue(at.isNotEmpty(), "no points for $word")
            assertEquals(at.sorted().distinct(), at, "$word rises")
            assertTrue(at.all { it in 1 until word.length }, "$word inside")
        }
        // The usual syllable breaks are among them.
        assertTrue(points("hyphenation", "en").any { it in setOf(2, 5) }, show("hyphenation", points("hyphenation", "en")))
        assertTrue(points("international", "en").any { it in setOf(2, 5, 7) }, show("international", points("international", "en")))
    }

    @Test
    fun germanWordsGetPoints() {
        for (word in listOf("Donaudampfschifffahrt", "Entscheidungsfindung", "Kindergarten", "Gesundheitswesen")) {
            val at = points(word, "de")
            println("HYPHENS de $word -> ${show(word, at)}")
            assertTrue(at.isNotEmpty(), "no points for $word")
            assertEquals(at.sorted().distinct(), at)
            assertTrue(at.all { it in 1 until word.length })
        }
        // A regional tag (de-DE) is understood too, and the compound's seams are among the points.
        val at = points("Kindergarten", "de-DE")
        assertTrue(at.isNotEmpty(), show("Kindergarten", at))
        assertTrue(at.any { it == 3 || it == 6 }, show("Kindergarten", at))
    }

    @Test
    fun anUnknownLanguageGivesNone() {
        assertTrue(points("international", "xx").isEmpty())
        assertTrue(points("Donaudampfschifffahrt", "zz-ZZ").isEmpty())
    }

    @Test
    fun shortAndEmptyRangesGiveNone() {
        val h = Hyphens()
        assertTrue(points("a", "en", h).isEmpty())
        assertTrue(points("", "en", h).isEmpty())
        val into = IntList()
        h.points("xxinternationalxx".toCharArray(), 2, 15, "en", into)
        assertTrue(into.size > 0)
        // Offsets are from the start of the range.
        assertTrue((0 until into.size).all { into[it] in 1 until 13 })
    }

    @Test
    fun theSameWordTwiceAnswersTheSame() {
        val h = Hyphens()
        assertEquals(points("international", "en", h), points("international", "en", h))
    }

    @Test
    fun aWordFromADifferentLanguageIsKeptApart() {
        val h = Hyphens()
        val en = points("Kindergarten", "en", h)
        val de = points("Kindergarten", "de", h)
        assertEquals(de, points("Kindergarten", "de", h))
        assertEquals(en, points("Kindergarten", "en", h))
    }
}
