package libri.engine.text

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.layout.Bidi
import libri.engine.util.Interner
import libri.engine.util.grown

/**
 * Every distinct word of a book, shaped once: a run of characters with no place to break in it, in one face, shaped in
 * em so the same entry serves every type size. Not thread-safe: each layout thread has its own.
 */
class WordCache(private val shaper: Shaper) {
    /** Each word's advance in em. */
    @JvmField var advance = FloatArray(1024)

    /** A word's glyphs are glyphs g0[word] until g1[word] of the arrays below. */
    @JvmField var g0 = IntArray(1024)
    @JvmField var g1 = IntArray(1024)
    @JvmField var glyphId = IntArray(8192)
    @JvmField var glyphX = FloatArray(8192)
    @JvmField var glyphY = FloatArray(8192)

    /** A word's chars are entries c0[word] until c0[word + 1] of [charAdvance]: how far the caret moves across each, in em. */
    @JvmField var c0 = IntArray(1025)
    @JvmField var charAdvance = FloatArray(8192)
    @JvmField var charCount = 0
    /**
     * For each glyph, the face to draw it with: the word's own, or another where the shaper fell back. A glyph id means
     * nothing without its face, so this must travel with it all the way to the pen.
     */
    @JvmField var glyphFace = IntArray(8192)
    @JvmField var glyphCount = 0

    /** 1 for a word shaped right to left: its glyphs stand left to right as seen, its chars' advances in reading order. */
    @JvmField var rtl = ByteArray(1024)

    /** How many words are held (and were shaped). */
    var size = 0
        private set

    private val byFace = ArrayList<Interner?>()
    private val wordOf = ArrayList<IntArray?>()
    private val buffer = GlyphBuffer()

    /** The word for text[start, end) in `face`: looked up without allocating, shaped the first time it is seen. */
    fun word(face: Int, text: CharArray, start: Int, end: Int): Int {
        while (byFace.size <= face) { byFace.add(null); wordOf.add(null) }
        val names = byFace[face] ?: Interner(2048).also { byFace[face] = it }
        val before = names.size
        val local = names.intern(text, start, end)
        var map = wordOf[face] ?: IntArray(2048).also { wordOf[face] = it }
        if (local < before) return map[local]
        if (local >= map.size) { map = map.copyOf(map.size * 2); wordOf[face] = map }
        val word = size
        map[local] = word
        buffer.clear()
        val backwards = Bidi.hasRtl(text, start, end)
        val total = shaper.shape(face, text, start, end, backwards, buffer)
        advance = advance.grown(word + 1); g0 = g0.grown(word + 1); g1 = g1.grown(word + 1); rtl = rtl.grown(word + 1)
        rtl[word] = if (backwards) 1 else 0
        val n = buffer.count
        glyphId = glyphId.grown(glyphCount + n); glyphX = glyphX.grown(glyphCount + n)
        glyphY = glyphY.grown(glyphCount + n); glyphFace = glyphFace.grown(glyphCount + n)
        c0 = c0.grown(word + 2); charAdvance = charAdvance.grown(charCount + buffer.chars)
        System.arraycopy(buffer.advances, 0, charAdvance, charCount, buffer.chars)
        c0[word] = charCount
        charCount += buffer.chars
        c0[word + 1] = charCount
        System.arraycopy(buffer.ids, 0, glyphId, glyphCount, n)
        System.arraycopy(buffer.xs, 0, glyphX, glyphCount, n)
        System.arraycopy(buffer.ys, 0, glyphY, glyphCount, n)
        for (i in 0 until n) glyphFace[glyphCount + i] = if (buffer.faces[i] < 0) face else buffer.faces[i]
        advance[word] = total
        g0[word] = glyphCount
        glyphCount += n
        g1[word] = glyphCount
        size = word + 1
        return word
    }

    private val blanks = HashMap<Int, Int>()

    /** A word of one char and no glyphs, `em` wide: a picture or a gap set in a line. One per width. */
    fun blank(em: Float): Int = blanks.getOrPut(em.toRawBits()) {
        val word = size
        advance = advance.grown(word + 1); g0 = g0.grown(word + 1); g1 = g1.grown(word + 1); rtl = rtl.grown(word + 1)
        c0 = c0.grown(word + 2); charAdvance = charAdvance.grown(charCount + 1)
        c0[word] = charCount
        charAdvance[charCount++] = em
        c0[word + 1] = charCount
        advance[word] = em
        g0[word] = glyphCount; g1[word] = glyphCount
        rtl[word] = 0
        size = word + 1
        word
    }
}
