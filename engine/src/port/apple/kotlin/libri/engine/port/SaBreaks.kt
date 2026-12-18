// Word-boundary line breaks inside Thai, Lao, Khmer and Myanmar runs, from Apple's own dictionary segmentation.
//
// ICU's line rules (LineBreakRules) find no break inside a run of Line_Break=SA characters; ICU itself runs a dictionary over
// the run. This adds the same kind of opportunity on Apple: the word boundaries CFStringTokenizer finds in the run. The
// dictionaries differ, so the breaks are not always ICU's, but they are word boundaries, and never inside a grapheme cluster.
@file:OptIn(ExperimentalForeignApi::class)

package libri.engine.port

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import libri.engine.port.linebreak.LineBreakRules
import platform.CoreFoundation.CFLocaleCreate
import platform.CoreFoundation.CFRangeMake
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCharacters
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFStringTokenizerAdvanceToNextToken
import platform.CoreFoundation.CFStringTokenizerCreate
import platform.CoreFoundation.CFStringTokenizerGetCurrentTokenRange
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFStringTokenizerUnitWordBoundary

internal object SaBreaks {
    private const val NONE = 0
    private const val THAI = 1
    private const val LAO = 2
    private const val KHMER = 3
    private const val MYANMAR = 4
    private val tags = arrayOf("", "th", "lo", "km", "my")

    /** The script of a Line_Break=SA character this port segments (0: not one). Digits and signs that are not SA are left out. */
    private fun script(c: Int): Int = when (c) {
        in 0x0E01..0x0E3A, in 0x0E40..0x0E4E -> THAI
        in 0x0E81..0x0ECD, in 0x0EDC..0x0EDF -> LAO
        in 0x1780..0x17D3, 0x17DD -> KHMER
        in 0x1000..0x103F, in 0x1050..0x109F -> MYANMAR
        else -> NONE
    }

    /** Thai and Lao prefix vowels: written before their consonant, so a line may not end after one. */
    private fun isPrefix(c: Int): Boolean = c in 0x0E40..0x0E44 || c in 0x0EC0..0x0EC4

    /** A break before `text[p]` that would split a grapheme cluster or a syllable: a mark follows, or a prefix vowel / virama precedes. */
    private fun splitsCluster(text: CharArray, p: Int): Boolean {
        val c = text[p].code
        val t = codePointType(c)
        if (t == 6 || t == 7 || t == 8) return true  // Mn, Me, Mc (Character.NON_SPACING_MARK, ENCLOSING_MARK, COMBINING_SPACING_MARK)
        if (c == 0x0E33 || c == 0x0EB3 || c == 0x17B6) return true  // sara am / aa: written as a letter, but joins to the one before
        val before = text[p - 1].code
        return isPrefix(before) || before == 0x17D2 || before == 0x1039 || before == 0x200D
    }

    /** Segments the run [from, to) and adds the boundaries it finds, strictly inside it, to `out`. */
    private fun segment(text: CharArray, from: Int, to: Int, script: Int, out: MutableList<Int>) {
        val n = to - from
        val str = text.usePinned { CFStringCreateWithCharacters(null, it.addressOf(from).reinterpret(), n.convert()) } ?: return
        val tag = CFStringCreateWithCString(null, tags[script], kCFStringEncodingUTF8)
        val locale = CFLocaleCreate(null, tag)
        val tokenizer = CFStringTokenizerCreate(null, str, CFRangeMake(0, n.convert()), kCFStringTokenizerUnitWordBoundary, locale)
        try {
            if (tokenizer == null) return
            var last = 0
            while (CFStringTokenizerAdvanceToNextToken(tokenizer) != 0uL) {
                val (loc, len) = CFStringTokenizerGetCurrentTokenRange(tokenizer).useContents { location.toInt() to length.toInt() }
                for (b in intArrayOf(loc, loc + len)) {
                    if (b > last && b < n && !splitsCluster(text, from + b)) { out.add(from + b); last = b }
                }
            }
        } finally {
            if (tokenizer != null) CFRelease(tokenizer)
            if (locale != null) CFRelease(locale)
            if (tag != null) CFRelease(tag)
            CFRelease(str)
        }
    }

    /** The rules' breaks, plus the dictionary's word boundaries inside each SA run, rising. */
    fun breaks(text: CharArray, length: Int, found: (Int) -> Unit) {
        var firstSa = -1
        for (i in 0 until length) if (text[i].code >= 0x0E01 && script(text[i].code) != NONE) { firstSa = i; break }
        if (firstSa < 0) return LineBreakRules.breaks(text, length, found)

        val extra = ArrayList<Int>()
        var i = firstSa
        while (i < length) {
            val s = script(text[i].code)
            if (s == NONE) { i++; continue }
            var j = i + 1
            while (j < length && script(text[j].code) == s) j++
            if (j - i > 1) segment(text, i, j, s, extra)
            i = j
        }
        var k = 0
        LineBreakRules.breaks(text, length) { b ->
            while (k < extra.size && extra[k] < b) found(extra[k++])
            if (k < extra.size && extra[k] == b) k++
            found(b)
        }
        while (k < extra.size) found(extra[k++])
    }
}
