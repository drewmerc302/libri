package android.graphics

import android.content.res.AssetManager
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import java.io.File
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontSlant
import org.jetbrains.skia.FontVariation

/**
 * A Skia typeface with Android's Typeface API. Skia's default typeface on iOS is empty (draws nothing), so every
 * Typeface here holds a real one: a system family through FontMgr, or a font's bytes through FontMgr.makeFromData.
 */
class Typeface internal constructor(
    internal val sk: org.jetbrains.skia.Typeface,
    /** The CSS-style weight (100..900) and slant this typeface stands for. */
    val weight: Int,
    val isItalic: Boolean,
    /** Draw this much bolder than the face has (a bold asked of a family with no bold). */
    internal val fakeBold: Boolean = false,
    internal val familyName: String? = null,
    /** The bytes this face was made from, so a clone can be varied. */
    internal val source: Data? = null,
) {
    val isBold: Boolean get() = weight >= 600 || fakeBold

    private var fontValue: Font? = null

    /** This typeface as a Font (one object, so its source identifier stays the same). */
    internal fun asFont(): Font = fontValue ?: Font.of(sk, source, FontStyle(weight, if (isItalic) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT)).also { fontValue = it }

    fun getStyle(): Int = (if (isBold) BOLD else 0) or (if (isItalic) ITALIC else 0)
    val style: Int get() = getStyle()

    override fun toString(): String = "Typeface(${familyName ?: sk.familyName}, $weight${if (isItalic) " italic" else ""})"

    /** Typeface.Builder: a font file or asset, its variation axes as `'wght' 600`. */
    class Builder private constructor(private val read: () -> ByteArray) {
        constructor(assets: AssetManager, path: String) : this({ assets.open(path).use { it.readBytes() } })
        constructor(path: String) : this({ File(path).readBytes() })
        constructor(file: File) : this({ file.readBytes() })

        private var weightSet = -1
        private var italicSet = -1
        private var variations: String? = null
        private var ttc = 0

        fun setWeight(weight: Int): Builder { weightSet = weight; return this }
        fun setItalic(italic: Boolean): Builder { italicSet = if (italic) 1 else 0; return this }
        fun setTtcIndex(ttcIndex: Int): Builder { ttc = ttcIndex; return this }
        fun setFontVariationSettings(variationSettings: String?): Builder { variations = variationSettings; return this }
        fun setFallback(familyName: String?): Builder = this

        /** Null when the font cannot be read. */
        fun build(): Typeface? = try {
            val bytes = read()
            val data = Data.makeFromBytes(bytes, 0)
            val base = FontMgr.default.makeFromData(data, ttc) ?: return null
            val tf = withVariations(base, variations)
            Typeface(tf, if (weightSet >= 0) weightSet else tf.fontStyle.weight, if (italicSet >= 0) italicSet == 1 else tf.isItalic, source = data)
        } catch (e: Exception) {
            null
        }
    }

    /** Typeface.CustomFallbackBuilder: the family's first font (the system fallback is Skia's own, per glyph). */
    class CustomFallbackBuilder(private val family: FontFamily) {
        private var style: FontStyle? = null
        private var fallback: String? = null
        private val extra = ArrayList<FontFamily>()

        fun setSystemFallback(familyName: String): CustomFallbackBuilder { fallback = familyName; return this }
        fun setStyle(style: FontStyle): CustomFallbackBuilder { this.style = style; return this }
        fun addCustomFallback(family: FontFamily): CustomFallbackBuilder { extra.add(family); return this }

        fun build(): Typeface {
            val font = family.getFont(0)
            val s = style ?: font.style
            return Typeface(font.sk, s.weight, s.slant == FontStyle.FONT_SLANT_ITALIC, familyName = font.sk.familyName, source = font.data)
        }
    }

    companion object {
        const val NORMAL = 0
        const val BOLD = 1
        const val ITALIC = 2
        const val BOLD_ITALIC = 3

        /** Skia's weight for a family at `weight`, upright or italic, from the system's fonts. Null when the family is unknown. */
        private fun system(names: List<String>, weight: Int, italic: Boolean): Pair<org.jetbrains.skia.Typeface, String>? {
            val style = org.jetbrains.skia.FontStyle(weight, 5, if (italic) FontSlant.ITALIC else FontSlant.UPRIGHT)
            for (n in names) {
                val t = FontMgr.default.matchFamilyStyle(n, style) ?: FontMgr.default.legacyMakeTypeface(n, style)
                if (t != null && t.familyName.isNotEmpty() && !t.isEmptyFace()) return t to n
            }
            return null
        }

        // iOS: the system sans is SF (not nameable through CoreText families), so Helvetica Neue stands for it; Georgia
        // is the serif the platform ships.
        private val SANS = listOf("Helvetica Neue", "Helvetica", "Arial")
        private val SERIF_NAMES = listOf("Georgia", "Times New Roman", "Times")
        private val MONO = listOf("Menlo", "Courier New", "Courier")

        private fun make(names: List<String>, weight: Int, italic: Boolean): Typeface {
            val (tf, name) = system(names, weight, italic)
                ?: system(SANS + SERIF_NAMES + MONO, weight, italic)
                ?: throw IllegalStateException("The system has no usable font")
            return Typeface(tf, weight, italic, fakeBold = weight >= 600 && tf.fontStyle.weight < 600, familyName = name)
        }

        private fun org.jetbrains.skia.Typeface.isEmptyFace(): Boolean = glyphsCount == 0

        val DEFAULT: Typeface by lazy { make(SANS, 400, false) }
        val DEFAULT_BOLD: Typeface by lazy { make(SANS, 700, false) }
        val SANS_SERIF: Typeface by lazy { make(SANS, 400, false) }
        val SERIF: Typeface by lazy { make(SERIF_NAMES, 400, false) }
        val MONOSPACE: Typeface by lazy { make(MONO, 400, false) }

        private fun namesFor(family: Typeface?): List<String> {
            val n = family?.familyName ?: return SANS
            return listOf(n) + SANS
        }

        fun defaultFromStyle(style: Int): Typeface = create(null as Typeface?, style)

        fun create(familyName: String?, style: Int): Typeface {
            val names = when (familyName?.lowercase()) {
                null, "sans-serif", "sans", "default" -> SANS
                "serif" -> SERIF_NAMES
                "monospace" -> MONO
                else -> listOf(familyName) + SANS
            }
            return make(names, if (style and BOLD != 0) 700 else 400, style and ITALIC != 0)
        }

        fun create(family: Typeface?, style: Int): Typeface =
            create(family, if (style and BOLD != 0) 700 else 400, style and ITALIC != 0)

        /** The family at `weight` (1..1000) and slant; a bundled variable font takes its weight axis. */
        fun create(family: Typeface?, weight: Int, italic: Boolean): Typeface {
            val w = weight.coerceIn(1, 1000)
            if (family == null) return make(SANS, w, italic)
            // A font with a weight axis: set it. Not a variable font: the family's closest weight, bolder drawn if need be.
            val axes = family.sk.variationAxes
            val wght = axes?.firstOrNull { it.tag == "wght" }
            if (wght != null) {
                val v = w.toFloat().coerceIn(wght.minValue, wght.maxValue)
                return Typeface(family.sk.makeClone(FontVariation("wght", v)), w, italic, familyName = family.familyName, source = family.source)
            }
            if (family.source != null) {
                return Typeface(family.sk, w, italic, fakeBold = w >= 600 && family.weight < 600, familyName = family.familyName, source = family.source)
            }
            return make(namesFor(family), w, italic)
        }

        /** A font in the app's assets folder. Throws, as Android's, when it cannot be read. */
        fun createFromAsset(mgr: AssetManager, path: String): Typeface =
            Builder(mgr, path).build() ?: throw RuntimeException("Font asset not found $path")

        fun createFromFile(path: String?): Typeface =
            Builder(path ?: throw RuntimeException("Font asset not found")).build() ?: throw RuntimeException("Font asset not found $path")

        fun createFromFile(file: File?): Typeface =
            Builder(file ?: throw RuntimeException("Font asset not found")).build() ?: throw RuntimeException("Font asset not found $file")

        /** A typeface for the bytes of a font file (droid's own use: Font.Builder and Typeface.Builder). */
        internal fun withVariations(base: org.jetbrains.skia.Typeface, settings: String?): org.jetbrains.skia.Typeface {
            if (settings.isNullOrBlank()) return base
            val vars = parseVariations(settings)
            if (vars.isEmpty()) return base
            return base.makeClone(vars.toTypedArray(), 0)
        }

        /** `'wght' 600, 'wdth' 90` */
        internal fun parseVariations(settings: String): List<FontVariation> = settings.split(',').mapNotNull { part ->
            val bits = part.trim().split(Regex("\\s+"))
            if (bits.size != 2) return@mapNotNull null
            val tag = bits[0].trim('\'', '"')
            val v = bits[1].toFloatOrNull() ?: return@mapNotNull null
            if (tag.length != 4) null else FontVariation(tag, v)
        }
    }
}
