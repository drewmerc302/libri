package android.graphics.text

import android.graphics.Paint
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Typeface

/**
 * Android's system font chain for the iOS system fonts: a codepoint the paint's own typeface has no glyph for is drawn in
 * a font the system chooses for it (FontMgr.matchFamilyStyleCharacter, with the paint's language), as Android falls
 * through to its Noto fonts. The language picks among the Han-unified fonts the way Android's locale list does.
 */
internal object FontFallback {
    /** A stretch of text `[start, end)` in one font: the paint's own (`face` null) or a fallback's. */
    class Segment(val start: Int, val end: Int, val face: Typeface?)

    /** The BCP 47 tag of the paint's locale, or null when it has none. */
    fun language(paint: Paint): String? = paint.textLocale.toString().replace('_', '-').takeIf { it.isNotEmpty() }

    private val lock = Any()
    private val matches = HashMap<String, Typeface?>()
    private val probes = HashMap<Int, Font>()

    /** Han and kana and hangul prefer the system's own face for the language: CoreText's cascade alone ignores it. */
    private fun preferred(language: String?): List<String> {
        val l = language?.lowercase() ?: return emptyList()
        return when {
            l.startsWith("ja") -> listOf("Hiragino Sans", "Hiragino Kaku Gothic ProN")
            l.startsWith("ko") -> listOf("Apple SD Gothic Neo")
            l.startsWith("zh-hant-hk") || l.startsWith("zh-hk") -> listOf("PingFang HK")
            l.startsWith("zh-hant") || l.startsWith("zh-tw") || l.startsWith("zh-mo") -> listOf("PingFang TC")
            l.startsWith("zh") -> listOf("PingFang SC")
            else -> emptyList()
        }
    }

    private fun isCjk(cp: Int): Boolean =
        cp in 0x2E80..0x30FF || cp in 0x3100..0x9FFF || cp in 0xA960..0xA97F || cp in 0xAC00..0xD7FF || cp in 0xF900..0xFAFF ||
            cp in 0xFE30..0xFE4F || cp in 0xFF00..0xFFEF || cp in 0x1100..0x11FF || cp in 0x20000..0x3FFFF

    private fun covers(face: Typeface, cp: Int): Boolean {
        val f = synchronized(lock) { probes.getOrPut(face.uniqueId) { Font(face, 12f) } }
        return f.getUTF32Glyph(cp).toInt() != 0
    }

    /** A system font with a glyph for `cp` in about this style, or null. Cached by language, style and codepoint. */
    fun match(cp: Int, style: FontStyle, family: String?, language: String?): Typeface? {
        val key = "$cp|${style.weight}|${style.slant}|${language ?: ""}|${family ?: ""}"
        synchronized(lock) { if (matches.containsKey(key)) return matches[key] }
        val mgr = FontMgr.default
        var found: Typeface? = null
        if (isCjk(cp)) {
            for (name in preferred(language)) {
                val t = mgr.matchFamilyStyle(name, style)
                if (t != null && covers(t, cp)) { found = t; break }
            }
        }
        if (found == null) {
            val langs = language?.let { arrayOf(it) }
            found = mgr.matchFamilyStyleCharacter(family, style, langs, cp)?.takeIf { covers(it, cp) }
                ?: mgr.matchFamilyStyleCharacter(null, style, langs, cp)?.takeIf { covers(it, cp) }
        }
        synchronized(lock) { matches[key] = found }
        return found
    }

    private fun category(cp: Int): CharCategory? = if (cp <= 0xFFFF) cp.toChar().category else null

    private fun isExtender(cp: Int): Boolean = cp == 0x200D || cp == 0x200C || cp in 0xFE00..0xFE0F || cp in 0x1F3FB..0x1F3FF ||
        cp in 0xE0100..0xE01EF || cp == 0x20E3 || cp in 0xE0020..0xE007F || when (category(cp)) {
        CharCategory.NON_SPACING_MARK, CharCategory.ENCLOSING_MARK, CharCategory.COMBINING_SPACING_MARK -> true
        else -> false
    }

    /** Spaces, punctuation, symbols and digits go with the font of the text around them (a space between two Hebrew words). */
    private fun isNeutral(cp: Int): Boolean = when (category(cp)) {
        CharCategory.SPACE_SEPARATOR, CharCategory.DECIMAL_DIGIT_NUMBER, CharCategory.CONNECTOR_PUNCTUATION, CharCategory.DASH_PUNCTUATION,
        CharCategory.START_PUNCTUATION, CharCategory.END_PUNCTUATION, CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION,
        CharCategory.OTHER_PUNCTUATION, CharCategory.MATH_SYMBOL, CharCategory.CURRENCY_SYMBOL, CharCategory.MODIFIER_SYMBOL,
        CharCategory.CONTROL, CharCategory.FORMAT -> true
        else -> false
    }

    internal fun codePointAt(s: String, i: Int): Int {
        val c = s[i]
        if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
            return 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
        }
        return c.code
    }

    /**
     * `text` cut into stretches by font. One segment with a null face when the paint's typeface has every glyph (the usual
     * case, decided cheaply), otherwise a stretch per font, in logical order.
     */
    fun segments(text: String, own: Font, style: FontStyle, family: String?, language: String?): List<Segment> {
        val n = text.length
        var i = 0
        var missing = false
        while (i < n) {
            val cp = codePointAt(text, i)
            if (cp > 0x7F && own.getUTF32Glyph(cp).toInt() == 0 && !isExtender(cp) && !isNeutral(cp)) { missing = true; break }
            i += if (cp > 0xFFFF) 2 else 1
        }
        if (!missing) return listOf(Segment(0, n, null))
        val out = ArrayList<Segment>()
        var segStart = 0
        var cur: Typeface? = null
        i = 0
        while (i < n) {
            val cp = codePointAt(text, i)
            val len = if (cp > 0xFFFF) 2 else 1
            val ownHas = cp <= 0x7F || own.getUTF32Glyph(cp).toInt() != 0
            val face: Typeface? = when {
                // Marks, joiners and variation selectors stay with the character they follow.
                i > 0 && isExtender(cp) && (cur == null && ownHas || cur != null && covers(cur, cp)) -> cur
                ownHas && !(cur != null && isNeutral(cp) && covers(cur, cp)) -> null
                cur != null && covers(cur, cp) -> cur
                else -> match(cp, style, family, language) ?: if (ownHas) null else cur
            }
            if (i > 0 && face !== cur) {
                out.add(Segment(segStart, i, cur))
                segStart = i
            }
            cur = face
            i += len
        }
        out.add(Segment(segStart, n, cur))
        return out
    }
}
