// Thai, Lao, Khmer and Myanmar: word-boundary breaks inside the run, from CFStringTokenizer, next to the breaks ICU4J gives
// (written down below as literals; ICU's dictionary differs from Apple's, so only broad agreement is required).
package libri.engine.port

import libri.engine.port.linebreak.LineBreakRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SaBreaksTest {
    private fun apple(s: String): List<Int> {
        val chars = s.toCharArray()
        val out = ArrayList<Int>()
        LineBreaker().breaks(chars, chars.size) { out.add(it) }
        return out
    }

    private fun rules(s: String): List<Int> {
        val chars = s.toCharArray()
        val out = ArrayList<Int>()
        LineBreakRules.breaks(chars, chars.size) { out.add(it) }
        return out
    }

    // ICU4J 79.1 BreakIterator.getLineInstance(ROOT), breaks strictly inside the text.
    private val icu = listOf(
        "ฉันรักภาษาไทยมาก" to listOf(3, 6, 10, 13),
        "วันนี้อากาศดีมากเราไปเดินเล่นที่สวนสาธารณะกันเถอะ" to listOf(3, 6, 11, 13, 16, 19, 21, 25, 29, 32, 35, 42, 45),
        "ประเทศไทยมีประชากรมากกว่าหกสิบล้านคน" to listOf(9, 11, 18, 25, 27, 30, 34),
        "พระอาทิตย์ขึ้นทางทิศตะวันออกและตกทางทิศตะวันตก" to listOf(10, 14, 17, 20, 25, 28, 31, 33, 36, 39, 44),
        "เขาไปโรงเรียนทุกวันตอนเช้า" to listOf(3, 5, 13, 16, 19, 22),
        "Hello ภาษาไทย world" to listOf(6, 10, 14),
        "ສະບາຍດີທຸກຄົນ" to listOf(7),
        "ខ្ញុំស្រលាញ់ប្រទេសកម្ពុជា" to listOf(5, 12, 18),
        "မြန်မာနိုင်ငံသည်လှပသည်" to listOf(13, 16, 19),
    )

    private fun isMark(c: Char): Boolean = codePointType(c.code) in 6..8
    private fun isLetter(c: Char): Boolean = codePointIsLetterOrDigit(c.code)

    @Test
    fun breaksFallInsideThaiRunsAtWordBoundaries() {
        val s = "ฉันรักภาษาไทยมาก"
        assertEquals(emptyList(), rules(s), "the rules alone find nothing inside a Thai run")
        val got = apple(s)
        assertTrue(got.isNotEmpty(), "no breaks inside the run")
        assertEquals(got.sorted().distinct(), got)
        assertTrue(got.all { it in 1 until s.length })
    }

    @Test
    fun breaksAreNeverInsideAClusterAndEverySegmentIsLettersAndMarks() {
        var agree = 0
        var total = 0
        var ours = 0
        for ((text, expected) in icu) {
            val got = apple(text)
            assertEquals(got.sorted().distinct(), got, "rising: $text")
            for (b in got) {
                assertTrue(b in 1 until text.length, "range $b in $text")
                assertTrue(!isMark(text[b]), "break before a combining mark at $b in $text")
                assertTrue(text[b - 1].code !in 0x0E40..0x0E44 && text[b - 1].code !in 0x0EC0..0x0EC4, "break after a prefix vowel at $b in $text")
            }
            var from = 0
            for (b in got + text.length) {
                val segment = text.substring(from, b).trim()
                assertTrue(segment.all { isLetter(it) || isMark(it) }, "segment '$segment' of $text has more than letters and marks")
                from = b
            }
            val hit = expected.count { it in got }
            agree += hit
            total += expected.size
            ours += got.size
            println("SA  $text\n    icu=$expected\n    cf =$got   (${hit}/${expected.size} of ICU's)")
        }
        println("SA  agreement with ICU: $agree/$total of ICU's breaks found; ours total $ours")
        assertTrue(agree * 100 >= total * 60, "agreement with ICU too low: $agree of $total")
    }

    @Test
    fun everyBreakTheRulesFindIsStillThere() {
        for ((text, _) in icu) {
            val base = rules(text)
            val got = apple(text)
            assertTrue(got.containsAll(base), "lost a rule break in $text: rules $base, got $got")
        }
    }

    @Test
    fun englishAndCjkAreUnchanged() {
        val samples = listOf(
            "The quick brown fox jumps over the lazy dog, and the dog barked at the well-known fox.",
            "日本語の文章です。これは長い文で、折り返しの確認に使います。",
            "中文句子，用于测试换行：这是一个很长的句子。",
            "한국어 문장입니다. 줄바꿈 테스트를 위한 문장.",
            "mixed English 日本語 and more text, (with) punctuation-and-hyphens.",
            "",
            "a",
        )
        for (s in samples) assertEquals(rules(s), apple(s), s)
    }
}
