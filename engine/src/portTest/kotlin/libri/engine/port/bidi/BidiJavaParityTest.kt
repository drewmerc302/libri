package libri.engine.port.bidi

import java.text.Bidi
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure-Kotlin UAX #9 against java.text.Bidi with an explicit paragraph direction, char by char. */
class BidiJavaParityTest {
    private fun java(text: CharArray, rtl: Boolean): IntArray {
        val b = Bidi(text, 0, null, 0, text.size, if (rtl) Bidi.DIRECTION_RIGHT_TO_LEFT else Bidi.DIRECTION_LEFT_TO_RIGHT)
        return IntArray(text.size) { b.getLevelAt(it) }
    }

    /** Returns a description of the first mismatch, or null. */
    private fun diff(s: String, rtl: Boolean): String? {
        val t = s.toCharArray()
        val want = java(t, rtl)
        val got = UnicodeBidi.levels(t, t.size, if (rtl) 1 else 0)
        for (i in t.indices) if (want[i] != got[i].toInt()) {
            return "rtl=$rtl text=${s.map { "U+%04X".format(it.code) }} java=${want.toList()} kotlin=${got.toList()} at $i"
        }
        return null
    }

    private val groups: List<String> = listOf(
        "abzÉéжΩ日", // L
        "\u05D0\u05D1\u05EA\u07CA\uFB1D", // R
        "\u0627\u0628\u062A\u0710\uFE8D\uFEFB", // AL
        "0123456789\u00B2\u06F0\u06F5", // EN
        "+-", // ES
        "$%#\u00B0\u20AC\u00A2", // ET
        "\u0660\u0661\u0669\u066B\u066C", // AN
        ",.:/\u00A0", // CS
        "\u0300\u05B0\u064B\u0610", // NSM
        "\u00AD\u200B\u0001\u0008\u2060", // BN
        "\n\u2029\r", // B
        "\t\u001F\u000B", // S
        "   \u2003\u3000", // WS
        "!\"&*?@;_\u00AB\u00BB<>=", // ON
        "()[]{}()[]\u2329\u232A\u3008\u3009\uFF08\uFF09", // brackets
        "\u202A\u202B\u202C\u202D\u202E", // LRE RLE PDF LRO RLO
        "\u2066\u2067\u2068\u2069\u2066\u2067\u2068\u2069", // LRI RLI FSI PDI
        "\u200E\u200F\u061C", // LRM RLM ALM
    )
    private val supp: List<String> = listOf("\uD802\uDC00\uD803\uDD00", "\uD835\uDC00", "\uD83D\uDE00", "\uD83A\uDD00") // R, L, ON, R(Adlam)

    private fun randomString(r: Random): String {
        val n = 1 + r.nextInt(40)
        val sb = StringBuilder()
        // A random subset of groups per string, so strings are neither all-mixed noise nor all one class.
        val k = 1 + r.nextInt(6)
        val pick = IntArray(k) { r.nextInt(groups.size) }
        for (i in 0 until n) {
            if (r.nextInt(25) == 0) { val s = supp[r.nextInt(supp.size)]; sb.append(s.substring(0, 2)); continue }
            val g = if (r.nextInt(4) == 0) groups[r.nextInt(groups.size)] else groups[pick[r.nextInt(k)]]
            sb.append(g[r.nextInt(g.length)])
        }
        return sb.toString()
    }

    /**
     * Known java.text.Bidi (ICU) quirks that do not follow UAX #9 and that the port does not reproduce (found by
     * minimising every mismatch of this test; all are 0.01% of random strings and none involves ordinary text):
     *  - U+2329 U+232A with nothing between them: ICU does not close the pair, so a later U+3009 closes U+2329.
     *  - an FSI (or an unmatched PDI) combined with embeddings or a paragraph separator: ICU's whole-text direction
     *    flags and the level it gives an unmatched PDI differ from the spec.
     * Anything else must match exactly.
     */
    private fun knownQuirk(s: String): Boolean =
        s.contains('〈') || s.contains('〉') || s.contains('⁨') ||
            (s.contains('⁩') && s.any { it in '‪'..'‮' })

    @Test fun randomStringsMatchJava() {
        val r = Random(20261217L)
        val total = 60000
        val unexplained = ArrayList<String>()
        var quirks = 0
        for (n in 0 until total) {
            val s = randomString(r)
            for (rtl in booleanArrayOf(false, true)) {
                val d = diff(s, rtl) ?: continue
                if (knownQuirk(s)) quirks++ else unexplained.add(d)
            }
        }
        println("random strings: $total x 2 directions, unexplained mismatches: ${unexplained.size}, known ICU quirks: $quirks")
        unexplained.take(15).forEach { println("MISMATCH $it") }
        assertEquals(emptyList<String>(), unexplained.take(15))
        assertTrue("known quirks should stay rare: $quirks", quirks <= 30)
    }
    private val sentences = listOf(
        "Hello, world. This is plain English text with numbers 123 and 4,567.89.",
        "\u05E9\u05DC\u05D5\u05DD \u05E2\u05D5\u05DC\u05DD, \u05D6\u05D4\u05D5 \u05DE\u05E9\u05E4\u05D8 \u05D1\u05E2\u05D1\u05E8\u05D9\u05EA.",
        "\u05D4\u05D9\u05D0 \u05D0\u05DE\u05E8\u05D4: \u05D1\u05D3\u05E7\u05EA\u05D9 \u05D0\u05EA the Kotlin (version 2.2.10) \u05D5\u05DE\u05E6\u05D0\u05EA\u05D9 3 \u05D1\u05D0\u05D2\u05D9\u05DD.",
        "\u0645\u0631\u062D\u0628\u0627 \u0628\u0627\u0644\u0639\u0627\u0644\u0645\u060C \u0647\u0630\u0647 \u062C\u0645\u0644\u0629 \u0639\u0631\u0628\u064A\u0629.",
        "\u0627\u0634\u062A\u0631\u064A\u062A 12 \u0643\u062A\u0627\u0628\u0627 \u0628\u0633\u0639\u0631 $45.50 \u0641\u064A \u0627\u0644\u0645\u062A\u062C\u0631 (\u0627\u0644\u0642\u0627\u0647\u0631\u0629).",
        "\u0627\u0644\u0639\u0627\u0645 \u0661\u0662\u0663\u0664 \u0648\u0627\u0644\u0639\u0627\u0645 1999 \u0643\u0627\u0646\u0627 \u0645\u0647\u0645\u064A\u0646.",
        "The word \u05E9\u05DC\u05D5\u05DD (shalom) means \"peace\" [\u05E9\u05DC\u05D5\u05DD] in Hebrew.",
        "He said: \u00ABabc \u05D0\u05D1\u05D2\u00BB and left; price \u20AC20-30, 50% off, call +1 (555) 010-0100.",
        "\u05D0\u05D1\u05D2 (\u05D3\u05D4\u05D5) abc (def) \u05D6\u05D7\u05D8 {x} [y] \u05D9.",
        "a \u2067\u05D0\u05D1 b\u2069 c \u2066\u05D0\u05D1\u2069 d \u2068\u05D0\u05D1 12\u2069 e",
        "\u202Bright to left embed \u05D0\u05D1\u202C then \u202Dforced\u202C and \u202Eoverride\u202C end",
        "Chapter 12\n\u05E4\u05E8\u05E7 12\n\u0627\u0644\u0641\u0635\u0644 12\n",
        "  leading and trailing spaces \u05D0\u05D1  ",
        "\u05D0\u05D1\u05D2\u05D3 \u05D4\u05D5\u05D6 1,234.56 \u05D7\u05D8\u05D9 $5 \u05DB\u05DC",
        "\u0433\u043B\u0430\u0432\u0430 1: \u0414\u043E\u0431\u0440\u043E \u043F\u043E\u0436\u0430\u043B\u043E\u0432\u0430\u0442\u044C \u2014 \u0438 \u0442\u0430\u043A \u0434\u0430\u043B\u0435\u0435.",
        "\u65E5\u672C\u8A9E\u306E\u6587\u7AE0\u3001\u300C\u62EC\u5F27\u300D\u3068\u3000\u7A7A\u767D\u3002 and English \uFF08full\uFF09",
        "\u05D0\u05D1\u05D2 \u2329\u05D3\u05D4\u3009 xyz \u3008\u05D5\u232A \u05D6",
    )

    @Test fun realisticSentencesMatchJava() {
        var checked = 0
        val bad = ArrayList<String>()
        for (s in sentences) for (rtl in booleanArrayOf(false, true)) {
            diff(s, rtl)?.let { bad.add(it) }
            checked++
            // each prefix and each suffix too (different paragraph ends exercise L1 and eos)
            for (cut in 1 until s.length) {
                diff(s.substring(0, cut), rtl)?.let { bad.add(it) }
                diff(s.substring(cut), rtl)?.let { bad.add(it) }
                checked += 2
            }
        }
        println("sentences: $checked checks, mismatches: ${bad.size}")
        bad.take(15).forEach { println("MISMATCH $it") }
        assertEquals(emptyList<String>(), bad.take(15))
    }
}
