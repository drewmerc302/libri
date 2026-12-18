package android.graphics.fonts

import android.content.res.AssetManager
import android.graphics.Typeface
import java.io.File
import java.nio.ByteBuffer
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr

class FontStyle(val weight: Int = FONT_WEIGHT_NORMAL, val slant: Int = FONT_SLANT_UPRIGHT) {
    fun getWeight(): Int = weight
    fun getSlant(): Int = slant

    override fun equals(other: Any?): Boolean = other is FontStyle && other.weight == weight && other.slant == slant
    override fun hashCode(): Int = weight * 31 + slant
    override fun toString(): String = "FontStyle { weight=$weight, slant=${if (slant == FONT_SLANT_ITALIC) "ITALIC" else "UPRIGHT"} }"

    companion object {
        const val FONT_WEIGHT_MIN = 1
        const val FONT_WEIGHT_THIN = 100
        const val FONT_WEIGHT_EXTRA_LIGHT = 200
        const val FONT_WEIGHT_LIGHT = 300
        const val FONT_WEIGHT_NORMAL = 400
        const val FONT_WEIGHT_MEDIUM = 500
        const val FONT_WEIGHT_SEMI_BOLD = 600
        const val FONT_WEIGHT_BOLD = 700
        const val FONT_WEIGHT_EXTRA_BOLD = 800
        const val FONT_WEIGHT_BLACK = 900
        const val FONT_WEIGHT_MAX = 1000
        const val FONT_SLANT_UPRIGHT = 0
        const val FONT_SLANT_ITALIC = 1
    }
}

/** One font: a Skia typeface made from its bytes (variation axes applied). */
class Font private constructor(
    internal val sk: org.jetbrains.skia.Typeface,
    internal val data: Data?,
    val style: FontStyle,
) {
    fun getStyle(): FontStyle = style

    /** Names the file this font is made from, the same for every use of it (a stable number per font here). */
    var sourceIdentifier: Int = 0
        internal set
    fun getSourceIdentifier(): Int = sourceIdentifier
    val ttcIndex: Int get() = 0
    fun getTtcIndex(): Int = 0

    companion object {
        private var next = 1
        private val pool = HashMap<String, Font>()

        /** A Font standing for an existing typeface (a Typeface of the app), numbered once. */
        internal fun of(sk: org.jetbrains.skia.Typeface, data: Data?, style: FontStyle): Font =
            Font(sk, data, style).also { synchronized(pool) { it.sourceIdentifier = next++ } }

        /** The system's font for a family and style, one Font for all that ask (a shaper's fallback). */
        internal fun fallback(sk: org.jetbrains.skia.Typeface): Font = synchronized(pool) {
            val st = sk.fontStyle
            pool.getOrPut("${sk.familyName}|${st.weight}|${st.slant}|${sk.glyphsCount}") {
                Font(sk, null, FontStyle(st.weight, if (sk.isItalic) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT)).also { it.sourceIdentifier = next++ }
            }
        }
    }

    class Builder private constructor(private val read: () -> ByteArray) {
        constructor(buffer: ByteBuffer) : this({ buffer.duplicate().let { b -> ByteArray(b.remaining()).also { out -> b.get(out) } } })
        constructor(assets: AssetManager, path: String) : this({ assets.open(path).use { it.readBytes() } })
        constructor(file: File) : this({ file.readBytes() })

        private var weight = -1
        private var slant = -1
        private var variations: String? = null
        private var ttc = 0

        fun setWeight(weight: Int): Builder { this.weight = weight; return this }
        fun setSlant(slant: Int): Builder { this.slant = slant; return this }
        fun setTtcIndex(ttcIndex: Int): Builder { ttc = ttcIndex; return this }
        fun setFontVariationSettings(variationSettings: String?): Builder { variations = variationSettings; return this }

        /** Throws, as Android's, when the bytes are not a font. */
        fun build(): Font {
            val data = Data.makeFromBytes(read(), 0)
            val base = FontMgr.default.makeFromData(data, ttc) ?: throw java.io.IOException("Failed to read font data")
            val tf = Typeface.withVariations(base, variations)
            val w = if (weight >= 0) weight else tf.fontStyle.weight
            val s = if (slant >= 0) slant else if (tf.isItalic) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT
            return Font(tf, data, FontStyle(w, s))
        }
    }
}

class FontFamily private constructor(private val fonts: List<Font>) {
    fun getSize(): Int = fonts.size
    fun getFont(index: Int): Font = fonts[index]

    class Builder(font: Font) {
        private val list = arrayListOf(font)
        fun addFont(font: Font): Builder { list.add(font); return this }
        fun build(): FontFamily = FontFamily(list.toList())
    }
}
