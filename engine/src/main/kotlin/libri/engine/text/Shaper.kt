package libri.engine.text

import libri.engine.port.*
import kotlin.jvm.JvmField

/** Turns a run of characters in one face into glyphs, in em (1.0 = the font size), so one answer serves every type size. */
interface Shaper {
    /** Shapes text[start, end), all in one direction, in `face`, into `out`; returns the run's advance. */
    fun shape(face: Int, text: CharArray, start: Int, end: Int, rtl: Boolean, out: GlyphBuffer): Float

    /** Whether [shape] may run on several threads at once, and beside the [Fonts] calls; else one thing at a time. */
    val parallel: Boolean get() = false
}

/** Where a [Shaper] writes: reused from call to call, so shaping allocates nothing once warm. */
class GlyphBuffer(capacity: Int = 64) {
    @JvmField var ids = IntArray(capacity)
    @JvmField var xs = FloatArray(capacity)
    @JvmField var ys = FloatArray(capacity)

    /** For each glyph, the face it comes from, when the face asked for has no glyph for the character; -1 for that face. */
    @JvmField var faces = IntArray(capacity)
    @JvmField var count = 0

    /** For each char shaped, how far the caret moves across it, in em; 0 for one sharing the glyph before (a ligature's). */
    @JvmField var advances = FloatArray(capacity)
    @JvmField var chars = 0

    fun clear() { count = 0; chars = 0 }

    /** Adds the next char's advance, in the text's own order. */
    fun advance(value: Float) {
        if (chars == advances.size) advances = advances.copyOf(chars * 2)
        advances[chars++] = value
    }

    /** `face` is left at -1 when the glyph comes from the face that was asked for. */
    fun add(id: Int, x: Float, y: Float, face: Int = -1) {
        if (count == ids.size) {
            val n = count * 2
            ids = ids.copyOf(n); xs = xs.copyOf(n); ys = ys.copyOf(n); faces = faces.copyOf(n)
        }
        ids[count] = id; xs[count] = x; ys[count] = y; faces[count] = face
        count++
    }
}

/** A face's own measures, in em. */
class FaceMetrics {
    @JvmField var ascent = 0.8f
    @JvmField var descent = 0.2f
    @JvmField var lineGap = 0f
    @JvmField var xHeight = 0.5f
    @JvmField var capHeight = 0.7f
}

/** The platform's fonts. A face is a number it gives out for one font at one weight and slant, used by the shaper and the pen. */
interface Fonts {
    /** A face for the bytes of a font file; -1 when this platform cannot read them. */
    fun load(bytes: ByteArray, weight: Int, italic: Boolean): Int

    /** A face of a family the platform itself has, at a weight and slant; -1 when it has none. */
    fun named(family: String, weight: Int, italic: Boolean): Int

    fun metrics(face: Int, into: FaceMetrics)

    /** A face drawing `face`'s lowercase as its own small capitals (OpenType `smcp`), or -1: the engine then makes them. */
    fun smallCaps(face: Int): Int = -1

    /** `face` at the optical size for text of `opsz` points (OpenType `opsz`); `face` itself when its font has no such axis. */
    fun opticalSize(face: Int, opsz: Float): Int = face
}
