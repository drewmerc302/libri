package libri.engine.port.linebreak

import com.ibm.icu.lang.UCharacter
import com.ibm.icu.lang.UProperty
import com.ibm.icu.text.BreakIterator as IcuBreakIterator
import com.ibm.icu.util.ULocale
import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure-Kotlin line breaker against ICU4J's BreakIterator.getLineInstance (what Android's java.text.BreakIterator is),
 * break for break, plus a tally of how the JDK's own java.text.BreakIterator (not ICU) compares on the same strings.
 *
 * Thai, Lao, Khmer and Myanmar are left out of the exact comparisons: ICU runs a dictionary there that is not ported (see
 * LineBreakRules). They have their own tests, which check that every break found is one ICU finds.
 */
class LineBreakIcuParityTest {
    private val icu = IcuBreakIterator.getLineInstance(ULocale.ROOT)
    private val jdk = java.text.BreakIterator.getLineInstance(java.util.Locale.ROOT)

    private fun icuBreaks(s: String): List<Int> {
        icu.setText(s)
        val out = ArrayList<Int>()
        var b = icu.next()
        while (b != IcuBreakIterator.DONE && b < s.length) { out.add(b); b = icu.next() }
        return out
    }

    private fun jdkBreaks(s: String): List<Int> {
        jdk.setText(s)
        val out = ArrayList<Int>()
        var b = jdk.next()
        while (b != java.text.BreakIterator.DONE && b < s.length) { out.add(b); b = jdk.next() }
        return out
    }

    private fun ourBreaks(s: String): List<Int> {
        val out = ArrayList<Int>()
        LineBreakRules.breaks(s.toCharArray(), s.length) { out.add(it) }
        return out
    }

    private fun describe(s: String) = s.codePoints().toArray().joinToString(" ") { "%04X".format(it) }

    private fun isDictionary(cp: Int) = LineBreakRules.category(cp) >= LineBreakTables.DICTIONARY_START

    // ---- Corpus ----

    private val lbShort: Map<Int, String> = (0..0x10FFFF).map { UCharacter.getIntPropertyValue(it, UProperty.LINE_BREAK) }.distinct().sorted()
        .associateWith { UCharacter.getPropertyValueName(UProperty.LINE_BREAK, it, UProperty.NameChoice.SHORT) ?: "?$it" }

    /** Per Line_Break class, up to `per` assigned-or-not code points spread evenly over the class (no dictionary scripts). */
    private fun classPools(per: Int): List<IntArray> {
        val byClass = HashMap<Int, ArrayList<Int>>()
        for (cp in 0..0x10FFFF) {
            if (isDictionary(cp)) continue
            byClass.getOrPut(UCharacter.getIntPropertyValue(cp, UProperty.LINE_BREAK)) { ArrayList() }.add(cp)
        }
        return byClass.toSortedMap().values.map { all ->
            if (all.size <= per) all.toIntArray() else IntArray(per) { all[(it.toLong() * (all.size - 1) / (per - 1)).toInt()] }
        }
    }

    /** Characters the rules single out beyond their class: the maqaf, hyphens, quotes, prefixes and postfixes, emoji, flags, brackets. */
    private val special: IntArray = (
        "\u05BE-\u2010\u2011\u2012\u2013\u2014\u00AD\u058A\u2E3A \u00A0\u202F\u2007\t\n\r\u0085\u2028\u2029\u200B\u200C\u200D\u2060\uFEFF" +
            "\"'\u00AB\u00BB\u2018\u2019\u201C\u201D\u2039\u203A\u201A\u201E\u300C\u300D\u300E\u300F()[]{}\uFF08\uFF09\u3008\u3009\u3010\u3011" +
            "\$%\u00A3\u00A5\u20AC\u2030\u2031\u00B0\u2032\u2033\u0023\u002B\u00B1\u2212.,:;!?\u2026\u203C\u2047/\\|_@&*" +
            "0123456789\u0660\u0669\u06F0\u0967\u3007\uFF10\uFF19aZ\u00E9\u0416\u05D0\u05EA\u0627\u064A\u3042\u30A2\u4E00\u9FFF\uAC00\uD7A3\uFF21\uFF76" +
            "\u0300\u0301\u0308\u0903\u093C\u094D\u1100\u1160\u11A8\u3099\u309A\u30FC\u3005\u3041\u30FB\u3002\u3001\uFF0C\uFF0E\uFF01\uFF1F\u2E80\u3400" +
            "\u00A9\u00AE\u203C\u2049\u2122\u2139\u231A\u2328\u2600\u2640\u2764\u2B50\uFE0E\uFE0F"
        ).codePoints().toArray() + intArrayOf(
        0x1F1E6, 0x1F1E7, 0x1F1FA, 0x1F1F8, 0x1F600, 0x1F468, 0x1F469, 0x1F467, 0x1F3FB, 0x1F3FF, 0x1F44D, 0x1F4A9, 0x1F9D1, 0x1F680, 0x1FA70,
        0x1F000, 0x1F0A0, 0x20000, 0x2A6DF, 0x1B000, 0x1F200, 0xE0020, 0xE0001, 0xE0100, 0xF0000, 0x10FFFD, 0x1D7CE, 0x1E900, 0x10800, 0x1F3F4,
        0xD800, 0xDBFF, 0xDC00, 0xDFFF, 0xFFFE, 0xFFFF, 0xE000, 0x378, 0x2FFFF,
    )

    /** Sequences that matter as units: ZWJ emoji, flags, keycaps, tag sequences, prefix and postfix numbers, URLs. */
    private val units: List<String> = listOf(
        "\uD83D\uDC69\u200D\uD83D\uDC69\u200D\uD83D\uDC67", "\uD83D\uDC68\u200D\uD83D\uDE80", "\uD83C\uDDFA\uD83C\uDDF8", "\uD83C\uDDE6\uD83C\uDDE7\uD83C\uDDE8",
        "\uD83D\uDC4D\uD83C\uDFFB", "1\uFE0F\u20E3", "\u2764\uFE0F", "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F",
        "\$3.14", "3.14%", "(1)", "[2]", "\u00A312,345.67", "-5", "+7%", "\u20AC 10", "US\$20", "1,000", "1.000,50", "12:30", "2024-12-17", "a/b/c",
        "http://example.com/path?x=1&y=2#frag", "https://a.b/c-d_e/f.html", "user@example.com", "\u05D5\u05BE3.14", "\u05D0\u05BE\u05D1", "\u05E9\u05DC\u05D5\u05DD\u05BE\u05E2\u05D5\u05DC\u05DD",
        "\"quoted\"", "\u00ABfrench\u00BB", "\u201Cenglish\u201D", "\u300C\u65E5\u672C\u300D", "\u2014", "a\u2014b", "e.g.", "a--b", "x - y", "\u3042\u3044\u3046", "\u4E2D\u6587",
    )

    private fun pick(r: Random, a: IntArray) = a[r.nextInt(a.size)]

    private fun randomString(r: Random, pools: List<IntArray>): String {
        val sb = StringBuilder()
        val n = 1 + r.nextInt(if (r.nextInt(4) == 0) 60 else 24)
        repeat(n) {
            when (r.nextInt(12)) {
                0 -> sb.append(units[r.nextInt(units.size)])
                1, 2 -> sb.appendCodePoint(pick(r, special))
                3 -> sb.append(if (r.nextBoolean()) ' ' else "  ")
                else -> sb.appendCodePoint(pick(r, pools[r.nextInt(pools.size)]))
            }
        }
        return sb.toString()
    }

    // ---- Exact comparison ----

    private class Tally { var strings = 0; var equal = 0; var jdkEqual = 0; var jdkBreaks = 0; var icuBreaks = 0; var ourBreaks = 0 }

    private fun compare(name: String, strings: Sequence<String>, tally: Tally = Tally()): Tally {
        var shown = 0
        for (s in strings) {
            val want = icuBreaks(s)
            val got = ourBreaks(s)
            tally.strings++
            tally.icuBreaks += want.size
            tally.ourBreaks += got.size
            if (want == got) tally.equal++ else if (shown++ < 8) println("MISMATCH $name: ${describe(s)}\n   icu=$want\n   our=$got")
            val j = jdkBreaks(s)
            tally.jdkBreaks += j.size
            if (j == want) tally.jdkEqual++
        }
        return tally
    }

    private val report = ArrayList<String>()

    private fun record(name: String, t: Tally, extra: String = "") {
        val line = "$name: ${t.strings} strings; this implementation == ICU4J on ${t.equal} (${t.strings - t.equal} differ); " +
            "JDK java.text.BreakIterator == ICU4J on ${t.jdkEqual} (${t.strings - t.jdkEqual} differ); breaks ICU=${t.icuBreaks} ours=${t.ourBreaks} jdk=${t.jdkBreaks}$extra"
        println(line)
        report.add(line)
        File("build").mkdirs()
        File("build/linebreak-parity.txt").appendText(line + "\n")
    }

    @Test fun randomStringsOfEveryClassEqualIcu() {
        File("build/linebreak-parity.txt").delete()
        val pools = classPools(40)
        println("classes: " + lbShort.values.joinToString(" ") + " (${pools.size} pools)")
        val r = Random(20261217L)
        val total = 100_000
        val t = compare("random", (0 until total).asSequence().map { randomString(r, pools) })
        record("random", t)
        assertEquals(total, t.strings)
        assertEquals("strings where this differs from ICU4J", 0, t.strings - t.equal)
    }

    /** Every pair of characters, with context on both sides, so every cell of the pair table (and the rules that look further) is hit. */
    @Test fun everyPairOfClassRepresentativesEqualsIcu() {
        val reps = ArrayList<Int>()
        for (pool in classPools(5)) for (cp in pool) reps.add(cp)
        for (cp in special) if (!isDictionary(cp)) reps.add(cp)
        val distinct = reps.distinct()
        val contexts = listOf(Pair("", ""), Pair("a", "b"), Pair("1", "2"), Pair("\u05D0", "\u05D1"), Pair("(", ")"), Pair("\u4E00", "\u3042"), Pair("\uD83D\uDE00", "\uD83D\uDE00"))
        val strings = sequence {
            for (a in distinct) for (b in distinct) for ((pre, post) in contexts) {
                yield(pre + String(Character.toChars(a)) + String(Character.toChars(b)) + post)
            }
        }
        val t = compare("pairs", strings)
        record("pairs (${distinct.size} characters)", t)
        assertEquals(0, t.strings - t.equal)
    }

    // ---- Realistic text ----

    private val english = listOf(
        "It was the best of times, it was the worst of times; the year was 1859 -- or perhaps 1860.",
        "\u201CDon\u2019t go there,\u201D she said. \u201CIt costs \$1,250.50 (about \u20AC1,100) and takes 3\u20134 hours.\u201D",
        "See https://example.com/path/to/page?id=42&ref=a-b#section or write to reader@example.org for the e-book.",
        "The well-known author (b. 1923) wrote 12 novels; sales rose 15% in Q3, but fell by 2.5% afterwards.",
        "He ran 5 km/h faster than the 10:30 train, which left at 7:45 p.m. on 17/12/2026 from Platform 9\u00BE.",
        "Chapter 12: The Return of the King \u2014 an epic, sprawling, unforgettable finale!",
        "Visit www.example.co.uk/very/long/path_with_underscores/and-hyphens/file.name.html now.",
    )
    private val russian = listOf(
        "\u0412\u0441\u0435 \u0441\u0447\u0430\u0441\u0442\u043B\u0438\u0432\u044B\u0435 \u0441\u0435\u043C\u044C\u0438 \u043F\u043E\u0445\u043E\u0436\u0438 \u0434\u0440\u0443\u0433 \u043D\u0430 \u0434\u0440\u0443\u0433\u0430, \u043A\u0430\u0436\u0434\u0430\u044F \u043D\u0435\u0441\u0447\u0430\u0441\u0442\u043B\u0438\u0432\u0430\u044F \u0441\u0435\u043C\u044C\u044F \u043D\u0435\u0441\u0447\u0430\u0441\u0442\u043B\u0438\u0432\u0430 \u043F\u043E-\u0441\u0432\u043E\u0435\u043C\u0443.",
        "\u00AB\u041F\u0440\u0438\u0435\u0437\u0436\u0430\u0439\u0442\u0435 \u043A \u043D\u0430\u043C \u0432 2027 \u0433\u043E\u0434\u0443\u00BB, \u2014 \u0441\u043A\u0430\u0437\u0430\u043B \u043E\u043D, \u0438 \u0446\u0435\u043D\u0430 \u0441\u043E\u0441\u0442\u0430\u0432\u0438\u043B\u0430 1\u00A0250 \u0440\u0443\u0431. (\u043E\u043A\u043E\u043B\u043E 15%).",
        "\u0421\u0441\u044B\u043B\u043A\u0430: https://ru.example.org/\u043A\u043D\u0438\u0433\u0430/\u0433\u043B\u0430\u0432\u0430-3?\u0441\u0442\u0440=12 \u0438 \u043F\u043E\u0447\u0442\u0430 \u0438\u0432\u0430\u043D@example.ru.",
    )
    private val hebrew = listOf(
        "\u05D1\u05E8\u05D0\u05E9\u05D9\u05EA \u05D1\u05E8\u05D0 \u05D0\u05DC\u05D4\u05D9\u05DD \u05D0\u05EA \u05D4\u05E9\u05DE\u05D9\u05DD \u05D5\u05D0\u05EA \u05D4\u05D0\u05E8\u05E5.",
        "\u05D4\u05D5\u05D0 \u05E9\u05D9\u05DC\u05DD \u05DB\u05DC\u05D5\u05D1\u05D4 \u05D5\u05BE3.14 \u05E9\u05E7\u05DC\u05D9\u05DD \u05D5\u05D2\u05DD 15% \u05DE\u05E1 \u05D1\u05D0\u05EA\u05E8 https://example.co.il/a/b.",
        "\u05D1\u05D9\u05EA\u05BE\u05E1\u05E4\u05E8 \u05D2\u05D3\u05D5\u05DC (\u05E9\u05E0\u05EA 2024) \u05E2\u05DD 1,500 \u05EA\u05DC\u05DE\u05D9\u05D3\u05D9\u05DD \u2014 \u05D5\u05DE\u05D4 \u05E2\u05D5\u05D3?",
    )
    private val arabic = listOf(
        "\u0627\u0644\u0644\u063A\u0629 \u0627\u0644\u0639\u0631\u0628\u064A\u0629 \u0647\u064A \u0625\u062D\u062F\u0649 \u0623\u0643\u062B\u0631 \u0627\u0644\u0644\u063A\u0627\u062A \u0627\u0646\u062A\u0634\u0627\u0631\u0627\u064B \u0641\u064A \u0627\u0644\u0639\u0627\u0644\u0645.",
        "\u0627\u0634\u062A\u0631\u064A\u062A \u0627\u0644\u0643\u062A\u0627\u0628 \u0628\u0640 \u0662\u0665\u066B\u0665\u0660 \u062F\u0648\u0644\u0627\u0631\u0627\u064B (\u0661\u0665\u066A \u062E\u0635\u0645) \u0645\u0646 https://example.com/ar/book.",
        "\u0642\u0627\u0644: \u00AB\u0623\u0647\u0644\u0627\u064B \u0628\u0643\u0645\u00BB \u062B\u0645 \u063A\u0627\u062F\u0631 \u0627\u0644\u063A\u0631\u0641\u0629 \u0641\u064A \u0627\u0644\u0633\u0627\u0639\u0629 \u0663:\u0663\u0660.",
    )
    private val chinese = listOf(
        "\u4ECA\u5929\u5929\u6C14\u5F88\u597D\uFF0C\u6211\u4EEC\u4E00\u8D77\u53BB\u516C\u56ED\u73A9\u5427\u3002\u4F60\u89C9\u5F97\u600E\u4E48\u6837\uFF1F",
        "\u201C\u6B22\u8FCE\u6765\u5230\u5317\u4EAC\uFF01\u201D\u4ED6\u8BF4\uFF0C\u7968\u4EF7\u662F\uFFE5128.50\uFF08\u7EA6\u5408 18 \u7F8E\u5143\uFF09\uFF0C\u7F51\u5740 https://example.cn/\u4E66/\u7B2C3\u7AE0 \u3002",
        "\u300A\u7EA2\u697C\u68A6\u300B\u662F\u4E2D\u56FD\u53E4\u5178\u6587\u5B66\u7684\u5DC5\u5CF0\u4E4B\u4F5C\uFF0C\u5171\u4E00\u767E\u4E8C\u5341\u56DE\uFF0C\u7EA6 73% \u7684\u7248\u672C\u4E3A\u7B80\u4F53\u3002",
    )
    private val japanese = listOf(
        "\u543E\u8F29\u306F\u732B\u3067\u3042\u308B\u3002\u540D\u524D\u306F\u307E\u3060\u7121\u3044\u3002\u3069\u3053\u3067\u751F\u308C\u305F\u304B\u3068\u3093\u3068\u898B\u5F53\u304C\u3064\u304B\u306C\u3002",
        "\u300C\u3053\u3093\u306B\u3061\u306F\u3001\u30B3\u30FC\u30D2\u30FC\u3092\u4E00\u676F\u304F\u3060\u3055\u3044\u3002\u300D\u3068\u5F7C\u5973\u306F\u8A00\u3063\u305F\uFF08\u4FA1\u683C\uFF1A\u00A5450\u3001\u7D045%\u5F15\u304D\uFF09\u3002",
        "\u30B9\u30DE\u30FC\u30C8\u30D5\u30A9\u30F3\u3067\u96FB\u5B50\u66F8\u7C4D\u3092\u8AAD\u3080\u3068\u3001\u30A2\u30D7\u30EA\u306E\u30D0\u30FC\u30B8\u30E7\u30F3 2.0 \u304C https://example.jp/\u30DA\u30FC\u30B8 \u3067\u516C\u958B\u3055\u308C\u307E\u3057\u305F\u3002",
        "\u3061\u3087\u3063\u3068\u2026\u2026\u5F85\u3063\u3066\uFF01\u3000\u3042\u3068\uFF13\u5206\u3067\u7740\u304F\u3088\u3002",
    )
    private val korean = listOf(
        "\uC624\uB298 \uB0A0\uC528\uAC00 \uC815\uB9D0 \uC88B\uB124\uC694. \uC6B0\uB9AC \uAC19\uC774 \uACF5\uC6D0\uC5D0 \uAC00\uC694. \uAC00\uACA9\uC740 12,500\uC6D0\uC785\uB2C8\uB2E4.",
    )

    private val languages = mapOf("English" to english, "Russian" to russian, "Hebrew" to hebrew, "Arabic" to arabic, "Chinese" to chinese, "Japanese" to japanese, "Korean" to korean)

    @Test fun realisticSentencesEqualIcu() {
        var all = Tally()
        for ((lang, sentences) in languages) {
            // Each sentence alone, each pair in a paragraph (with a space and with a newline), and the whole language in one paragraph.
            val texts = ArrayList<String>()
            texts.addAll(sentences)
            for (a in sentences) for (b in sentences) { texts.add("$a $b"); texts.add("$a\n$b") }
            texts.add(sentences.joinToString(" "))
            val t = compare(lang, texts.asSequence())
            record(lang, t)
            all = all.also { it.strings += t.strings; it.equal += t.equal; it.jdkEqual += t.jdkEqual; it.icuBreaks += t.icuBreaks; it.ourBreaks += t.ourBreaks; it.jdkBreaks += t.jdkBreaks }
            assertEquals("$lang: strings where this differs from ICU4J", 0, t.strings - t.equal)
        }
        // Across languages: every sentence of one followed by every sentence of another (mixed scripts in one line).
        val cross = ArrayList<String>()
        for ((la, sa) in languages) for ((lb, sb) in languages) if (la != lb) for (a in sa) for (b in sb) cross.add("$a $b")
        val t = compare("cross-language", cross.asSequence())
        record("cross-language", t)
        assertEquals(0, t.strings - t.equal)
    }

    // ---- The maqaf ----

    @Test fun maqafBehavesAsIcuDoes() {
        // U+05BE HEBREW PUNCTUATION MAQAF is Line_Break BA (break after): a line may start after it, but not before a digit
        // in ICU's tailoring of "\u05D5\u05BE3.14"; whatever ICU does is what is pinned here.
        for (s in listOf("\u05D5\u05BE3.14", "\u05D5 3.14", "\u05D0\u05BE\u05D1\u05BE\u05D2", "\u05E9\u05DC\u05D5\u05DD\u05BE\u05E2\u05D5\u05DC\u05DD \u05D5\u05BE3.14 \u05D8\u05E7\u05E1\u05D8")) {
            assertEquals(describe(s), icuBreaks(s), ourBreaks(s))
        }
        val lb = UCharacter.getPropertyValueName(UProperty.LINE_BREAK, UCharacter.getIntPropertyValue(0x05BE, UProperty.LINE_BREAK), UProperty.NameChoice.SHORT)
        println("maqaf: Line_Break=$lb, Java type ${Character.getType(0x05BE)}; ICU4J ${icuBreaks("\u05D5\u05BE3.14")} JDK ${jdkBreaks("\u05D5\u05BE3.14")} ours ${ourBreaks("\u05D5\u05BE3.14")} for \"\u05D5\u05BE3.14\"")
    }

    // ---- Dictionary scripts (Thai, Lao, Khmer, Myanmar) ----

    private val thai = listOf(
        "\u0E20\u0E32\u0E29\u0E32\u0E44\u0E17\u0E22\u0E40\u0E1B\u0E47\u0E19\u0E20\u0E32\u0E29\u0E32\u0E23\u0E32\u0E0A\u0E01\u0E32\u0E23\u0E02\u0E2D\u0E07\u0E1B\u0E23\u0E30\u0E40\u0E17\u0E28\u0E44\u0E17\u0E22",
        "\u0E2A\u0E27\u0E31\u0E2A\u0E14\u0E35\u0E04\u0E23\u0E31\u0E1A \u0E22\u0E34\u0E19\u0E14\u0E35\u0E17\u0E35\u0E48\u0E44\u0E14\u0E49\u0E23\u0E39\u0E49\u0E08\u0E31\u0E01 \u0E23\u0E32\u0E04\u0E32 1,250.50 \u0E1A\u0E32\u0E17 https://example.co.th/\u0E2B\u0E19\u0E49\u0E32 \u0E43\u0E0A\u0E49\u0E44\u0E14\u0E49",
        "\u0E09\u0E31\u0E19\u0E0A\u0E2D\u0E1A\u0E2D\u0E48\u0E32\u0E19\u0E2B\u0E19\u0E31\u0E07\u0E2A\u0E37\u0E2D\u0E43\u0E19\u0E27\u0E31\u0E19\u0E2B\u0E22\u0E38\u0E14\u0E2A\u0E38\u0E14\u0E2A\u0E31\u0E1B\u0E14\u0E32\u0E2B\u0E4C (\u0E1B\u0E35 2567)",
        "\u201C\u0E02\u0E2D\u0E1A\u0E04\u0E38\u0E13\u0E21\u0E32\u0E01\u0E04\u0E48\u0E30\u201D \u0E40\u0E18\u0E2D\u0E1E\u0E39\u0E14 \u0E41\u0E25\u0E49\u0E27\u0E40\u0E14\u0E34\u0E19\u0E2D\u0E2D\u0E01\u0E44\u0E1B",
    )

    @Test fun thaiHasEveryRuleBreakAndNoneIcuLacks() {
        val texts = ArrayList<String>()
        texts.addAll(thai)
        for (a in thai) for (b in thai) texts.add("$a $b")
        texts.add(thai.joinToString(" "))
        // Thai among other scripts, digits, punctuation, and random Thai-block characters.
        val r = Random(7)
        val thaiBlock = (0x0E01..0x0E5B).filter { UCharacter.isDefined(it) }.toIntArray()
        val pools = classPools(10)
        repeat(20_000) {
            val sb = StringBuilder()
            repeat(1 + r.nextInt(30)) {
                when (r.nextInt(5)) {
                    0, 1 -> sb.appendCodePoint(pick(r, thaiBlock))
                    2 -> sb.appendCodePoint(pick(r, special))
                    else -> sb.appendCodePoint(pick(r, pools[r.nextInt(pools.size)]))
                }
            }
            texts.add(sb.toString())
        }
        var equal = 0
        var subset = 0
        var missing = 0
        var extra = 0
        var icuTotal = 0
        var ourTotal = 0
        for (s in texts) {
            val want = icuBreaks(s)
            val got = ourBreaks(s)
            icuTotal += want.size; ourTotal += got.size
            if (want == got) equal++
            if (want.containsAll(got)) subset++ else { extra += (got - want.toSet()).size; if (extra < 10) println("EXTRA break: ${describe(s)} icu=$want our=$got") }
            missing += (want - got.toSet()).size
        }
        val line = "dictionary scripts: ${texts.size} strings; equal to ICU4J on $equal; ours a subset of ICU4J's on $subset; breaks ICU=$icuTotal ours=$ourTotal (missing ${missing} dictionary breaks, ${extra} breaks ICU lacks)"
        println(line)
        File("build").mkdirs()
        File("build/linebreak-parity.txt").appendText(line + "\n")
        assertEquals("breaks this finds that ICU4J does not", 0, extra)
        assertEquals(texts.size, subset)
        assertTrue(ourTotal > 0)
    }

    @Test fun thaiRunsWithoutADictionaryHaveNoInnerBreaks() {
        // The documented gap: the run of Thai letters is one unit; ICU's dictionary would split it into words.
        val s = thai[0]
        assertEquals(emptyList<Int>(), ourBreaks(s))
        println("Thai sample: ICU4J finds ${icuBreaks(s)} inside a ${s.length}-char run; ours ${ourBreaks(s)}")
    }
}
