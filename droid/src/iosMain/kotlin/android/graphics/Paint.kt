package android.graphics

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import org.jetbrains.skia.FontEdging
import org.jetbrains.skia.FontFeature
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.TextBlob

/**
 * Android's Paint over a Skia paint and font. Skia keeps no text state in its Paint, so the text half (typeface, size,
 * scale, skew, spacing, alignment, features) is here, and the Skia Font and the shaped line are made from it as needed.
 */
open class Paint() {
    internal val sk = org.jetbrains.skia.Paint()

    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }
    enum class Align { LEFT, CENTER, RIGHT }

    class FontMetrics {
        var top = 0f
        var ascent = 0f
        var descent = 0f
        var bottom = 0f
        var leading = 0f
        override fun toString(): String = "FontMetrics{top=$top, ascent=$ascent, descent=$descent, bottom=$bottom, leading=$leading}"
    }

    class FontMetricsInt {
        var top = 0
        var ascent = 0
        var descent = 0
        var bottom = 0
        var leading = 0
        override fun toString(): String = "FontMetricsInt{top=$top, ascent=$ascent, descent=$descent, bottom=$bottom, leading=$leading}"
    }

    // ---- State ----
    private var flagBits = 0
    private var styleValue = Style.FILL
    private var capValue = Cap.BUTT
    private var joinValue = Join.MITER
    private var shaderValue: Shader? = null
    private var colorFilterValue: ColorFilter? = null
    private var xfermodeValue: Xfermode? = null
    private var blendModeValue: BlendMode? = null
    private var pathEffectValue: PathEffect? = null
    private var typefaceValue: Typeface? = null
    private var shadow: FloatArray? = null
    private var shadowColor = 0
    private var fontCache: org.jetbrains.skia.Font? = null
    private var fontFor: Typeface? = null
    private var variedKey: String? = null
    private var varied: org.jetbrains.skia.Typeface? = null

    var textSize: Float = 12f
        set(value) { field = value; fontCache = null }
    var textScaleX: Float = 1f
        set(value) { field = value; fontCache = null }
    var textSkewX: Float = 0f
        set(value) { field = value; fontCache = null }
    var letterSpacing: Float = 0f
    var wordSpacing: Float = 0f
    var textAlign: Align = Align.LEFT
    var textLocale: java.util.Locale = java.util.Locale.getDefault()
    fun getTextLocale(): java.util.Locale = textLocale
    fun setTextLocale(locale: java.util.Locale) { textLocale = locale }
    var fontFeatureSettings: String? = null
    var fontVariationSettings: String? = null
        set(value) { field = value; fontCache = null }

    constructor(flags: Int) : this() { this.flags = flags }
    constructor(paint: Paint) : this() { set(paint) }

    init {
        sk.isAntiAlias = false
    }

    fun reset() {
        sk.reset()
        flagBits = 0
        styleValue = Style.FILL; capValue = Cap.BUTT; joinValue = Join.MITER
        shaderValue = null; colorFilterValue = null; xfermodeValue = null; blendModeValue = null; pathEffectValue = null
        typefaceValue = null; shadow = null
        textSize = 12f; textScaleX = 1f; textSkewX = 0f; letterSpacing = 0f; wordSpacing = 0f; textAlign = Align.LEFT
        fontFeatureSettings = null; fontVariationSettings = null
        fontCache = null
    }

    fun set(src: Paint?) {
        if (src == null || src === this) return
        reset()
        flags = src.flags
        color = src.color
        style = src.style
        strokeWidth = src.strokeWidth
        strokeMiter = src.strokeMiter
        strokeCap = src.strokeCap
        strokeJoin = src.strokeJoin
        shader = src.shader
        colorFilter = src.colorFilter
        xfermodeValue = src.xfermodeValue; blendModeValue = src.blendModeValue
        sk.blendMode = src.sk.blendMode
        pathEffect = src.pathEffect
        typeface = src.typeface
        textSize = src.textSize; textScaleX = src.textScaleX; textSkewX = src.textSkewX
        letterSpacing = src.letterSpacing; wordSpacing = src.wordSpacing; textAlign = src.textAlign
        fontFeatureSettings = src.fontFeatureSettings; fontVariationSettings = src.fontVariationSettings
        shadow = src.shadow?.copyOf(); shadowColor = src.shadowColor
        applyShadow()
    }

    // ---- Flags ----
    var flags: Int
        get() = flagBits
        set(value) {
            flagBits = value
            sk.isAntiAlias = value and ANTI_ALIAS_FLAG != 0
            sk.isDither = value and DITHER_FLAG != 0
            fontCache = null
        }

    fun getFlags(): Int = flags
    fun setFlags(flags: Int) { this.flags = flags }

    private fun flag(f: Int) = flagBits and f != 0
    private fun flag(f: Int, on: Boolean) { flags = if (on) flagBits or f else flagBits and f.inv() }

    var isAntiAlias: Boolean
        get() = flag(ANTI_ALIAS_FLAG)
        set(value) = flag(ANTI_ALIAS_FLAG, value)
    var isDither: Boolean
        get() = flag(DITHER_FLAG)
        set(value) = flag(DITHER_FLAG, value)
    var isFilterBitmap: Boolean
        get() = flag(FILTER_BITMAP_FLAG)
        set(value) = flag(FILTER_BITMAP_FLAG, value)
    var isLinearText: Boolean
        get() = flag(LINEAR_TEXT_FLAG)
        set(value) = flag(LINEAR_TEXT_FLAG, value)
    var isSubpixelText: Boolean
        get() = flag(SUBPIXEL_TEXT_FLAG)
        set(value) = flag(SUBPIXEL_TEXT_FLAG, value)
    var isUnderlineText: Boolean
        get() = flag(UNDERLINE_TEXT_FLAG)
        set(value) = flag(UNDERLINE_TEXT_FLAG, value)
    var isStrikeThruText: Boolean
        get() = flag(STRIKE_THRU_TEXT_FLAG)
        set(value) = flag(STRIKE_THRU_TEXT_FLAG, value)
    var isFakeBoldText: Boolean
        get() = flag(FAKE_BOLD_TEXT_FLAG)
        set(value) = flag(FAKE_BOLD_TEXT_FLAG, value)

    // ---- Drawing state ----
    var color: Int
        get() = sk.color
        set(value) { sk.color = value }
    var alpha: Int
        get() = sk.color ushr 24
        set(value) { sk.color = (sk.color and 0x00FFFFFF) or (value.coerceIn(0, 255) shl 24) }

    fun setARGB(a: Int, r: Int, g: Int, b: Int) { color = Color.argb(a, r, g, b) }

    var style: Style
        get() = styleValue
        set(value) {
            styleValue = value
            sk.mode = when (value) { Style.FILL -> PaintMode.FILL; Style.STROKE -> PaintMode.STROKE; Style.FILL_AND_STROKE -> PaintMode.STROKE_AND_FILL }
        }
    var strokeWidth: Float
        get() = sk.strokeWidth
        set(value) { sk.strokeWidth = value }
    var strokeMiter: Float
        get() = sk.strokeMiter
        set(value) { sk.strokeMiter = value }
    var strokeCap: Cap
        get() = capValue
        set(value) {
            capValue = value
            sk.strokeCap = when (value) { Cap.BUTT -> PaintStrokeCap.BUTT; Cap.ROUND -> PaintStrokeCap.ROUND; Cap.SQUARE -> PaintStrokeCap.SQUARE }
        }
    var strokeJoin: Join
        get() = joinValue
        set(value) {
            joinValue = value
            sk.strokeJoin = when (value) { Join.MITER -> PaintStrokeJoin.MITER; Join.ROUND -> PaintStrokeJoin.ROUND; Join.BEVEL -> PaintStrokeJoin.BEVEL }
        }

    var shader: Shader?
        get() = shaderValue
        set(value) { shaderValue = value }
    var colorFilter: ColorFilter?
        get() = colorFilterValue
        set(value) { colorFilterValue = value }
    var xfermode: Xfermode?
        get() = xfermodeValue
        set(value) {
            xfermodeValue = value
            blendModeValue = null
            sk.blendMode = (value as? PorterDuffXfermode)?.mode?.blend?.sk ?: org.jetbrains.skia.BlendMode.SRC_OVER
        }
    var blendMode: BlendMode?
        get() = blendModeValue
        set(value) {
            blendModeValue = value
            xfermodeValue = null
            sk.blendMode = value?.sk ?: org.jetbrains.skia.BlendMode.SRC_OVER
        }
    var pathEffect: PathEffect?
        get() = pathEffectValue
        set(value) { pathEffectValue = value }

    fun setShadowLayer(radius: Float, dx: Float, dy: Float, shadowColor: Int) {
        shadow = if (radius > 0f) floatArrayOf(radius, dx, dy) else null
        this.shadowColor = shadowColor
        applyShadow()
    }

    fun clearShadowLayer() { shadow = null; applyShadow() }

    private fun applyShadow() {
        val s = shadow
        sk.imageFilter = if (s == null || shadowColor ushr 24 == 0) null else {
            val sigma = 0.57735f * s[0] + 0.5f
            ImageFilter.makeDropShadow(s[1], s[2], sigma, sigma, shadowColor, null)
        }
    }

    /** The Skia paint for a draw: the shader and filter as they are now. */
    internal fun skPaint(): org.jetbrains.skia.Paint {
        sk.shader = shaderValue?.resolve(isFilterBitmap)
        sk.colorFilter = colorFilterValue?.resolve()
        sk.pathEffect = pathEffectValue?.resolve()
        return sk
    }

    // ---- Text ----
    var typeface: Typeface?
        get() = typefaceValue
        set(value) { typefaceValue = value; fontCache = null }

    internal fun skFeatures(): Array<FontFeature>? = features()

    /**
     * The font a shaped run used, as droid's Font (the paint's own typeface keeps one Font; a fallback the system chose is
     * one per family and style), and whether it lacks the bold and the italic this paint asks for, so they are synthesized.
     */
    internal fun fontFor(skia: org.jetbrains.skia.Typeface): Triple<android.graphics.fonts.Font, Boolean, Boolean> {
        val tf = typefaceValue ?: Typeface.DEFAULT
        val own = skFont().typeface
        val askedBold = isFakeBoldText || tf.fakeBold
        if (own != null && (skia === own || skia.uniqueId == own.uniqueId)) {
            return Triple(tf.asFont(), askedBold, tf.isItalic && !skia.isItalic)
        }
        val font = android.graphics.fonts.Font.fallback(skia)
        return Triple(font, askedBold || (tf.weight >= 600 && skia.fontStyle.weight < 600), tf.isItalic && !skia.isItalic)
    }

    /** Each char's advance (after the shaping of the run), written to `advances` from `advancesIndex`; the run's width. */
    fun getTextRunAdvances(chars: CharArray, index: Int, count: Int, contextIndex: Int, contextCount: Int, isRtl: Boolean, advances: FloatArray?, advancesIndex: Int): Float {
        val s = chars.concatToString(index, index + count)
        if (advances == null) return android.graphics.text.TextRunShaper.advances(s, isRtl, this, FloatArray(count), 0)
        return android.graphics.text.TextRunShaper.advances(s, isRtl, this, advances, advancesIndex)
    }

    fun getTextRunAdvances(text: CharSequence, start: Int, end: Int, contextStart: Int, contextEnd: Int, isRtl: Boolean, advances: FloatArray?, advancesIndex: Int): Float {
        val s = text.subSequence(start, end).toString()
        val out = advances ?: FloatArray(s.length)
        return android.graphics.text.TextRunShaper.advances(s, isRtl, this, out, if (advances == null) 0 else advancesIndex)
    }

    internal fun skFont(): org.jetbrains.skia.Font {
        fontCache?.let { return it }
        val tf = typefaceValue ?: Typeface.DEFAULT
        var skTf = tf.sk
        val vs = fontVariationSettings
        if (!vs.isNullOrBlank()) {
            if (variedKey != vs + tf.hashCode()) {
                varied = Typeface.withVariations(tf.sk, vs)
                variedKey = vs + tf.hashCode()
            }
            skTf = varied ?: skTf
        }
        val f = org.jetbrains.skia.Font(skTf, textSize, textScaleX, textSkewX)
        f.edging = if (isAntiAlias) FontEdging.ANTI_ALIAS else FontEdging.ALIAS
        f.isSubpixel = isSubpixelText
        f.isLinearMetrics = isLinearText
        f.isEmboldened = isFakeBoldText || tf.fakeBold
        fontFor = tf
        fontCache = f
        return f
    }

    private fun features(): Array<FontFeature>? = fontFeatureSettings?.let { parseFeatures(it) }

    /** The same font at this paint's size, scale, skew and edging, in another typeface (a fallback's). */
    internal fun skFontWith(face: org.jetbrains.skia.Typeface): org.jetbrains.skia.Font {
        val own = skFont()
        if (own.typeface === face) return own
        val f = org.jetbrains.skia.Font(face, textSize, textScaleX, textSkewX)
        f.edging = own.edging
        f.isSubpixel = own.isSubpixel
        f.isLinearMetrics = own.isLinearMetrics
        f.isEmboldened = own.isEmboldened
        return f
    }

    /**
     * A line shaped (fallback fonts and bidi included), with letter spacing (em, after every glyph) and word spacing
     * (after every space) added to the glyphs' x. `xs[i]` is glyph i's x from the line's start; `width` the line's width.
     */
    internal class Line(val glyphs: android.graphics.text.PositionedGlyphs, val xs: FloatArray, val width: Float)

    internal fun line(text: String): Line {
        val g = android.graphics.text.TextRunShaper.shapeLine(text, 0f, 0f, this)
        val n = g.glyphCount()
        val xs = FloatArray(n) { g.getGlyphX(it) }
        val step = letterSpacing * textSize
        if (step == 0f && wordSpacing == 0f) return Line(g, xs, g.advance)
        var extra = 0f
        for (i in 0 until n) {
            xs[i] += extra
            extra += step
            // A glyph is a space when its cluster's char is one.
            if (wordSpacing != 0f && g.clusters[i] in text.indices && text[g.clusters[i]] == ' ') extra += wordSpacing
        }
        return Line(g, xs, g.advance + extra)
    }

    /** The x of each glyph of `text` as drawn from the origin (letter spacing in). */
    internal fun glyphXs(text: String): FloatArray = line(text).xs

    fun measureText(text: String): Float = if (text.isEmpty()) 0f else line(text).width
    fun measureText(text: String, start: Int, end: Int): Float = measureText(text.substring(start, end))
    fun measureText(text: CharSequence, start: Int, end: Int): Float = measureText(text.subSequence(start, end).toString())
    fun measureText(text: CharArray, index: Int, count: Int): Float = measureText(text.concatToString(index, index + count))

    /** How many characters of `text` fit in `maxWidth` going forwards or backwards; their width in `measuredWidth[0]`. */
    fun breakText(text: String, measureForwards: Boolean, maxWidth: Float, measuredWidth: FloatArray?): Int =
        breakText(text, 0, text.length, measureForwards, maxWidth, measuredWidth)

    fun breakText(text: CharSequence, start: Int, end: Int, measureForwards: Boolean, maxWidth: Float, measuredWidth: FloatArray?): Int {
        val s = text.subSequence(start, end).toString()
        if (s.isEmpty()) { measuredWidth?.set(0, 0f); return 0 }
        // The largest prefix (or suffix) that fits: widths only grow with length, so a binary search.
        var lo = 0
        var hi = s.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            val part = if (measureForwards) s.substring(0, mid) else s.substring(s.length - mid)
            if (measureText(part) <= maxWidth) lo = mid else hi = mid - 1
        }
        if (measuredWidth != null && measuredWidth.isNotEmpty()) {
            measuredWidth[0] = if (lo == 0) 0f else measureText(if (measureForwards) s.substring(0, lo) else s.substring(s.length - lo))
        }
        return lo
    }

    /** The ink's bounds relative to the origin and baseline, rounded outwards (Android's). */
    /** The outline of `text`'s chars `start until end` as drawn at (x, y): the glyphs' paths, from the fonts that draw them. */
    fun getTextPath(text: String, start: Int, end: Int, x: Float, y: Float, path: Path) {
        path.reset()
        if (start >= end) return
        val line = line(text.substring(start, end))
        val w = line.width
        val x0 = when (textAlign) { Align.LEFT -> x; Align.CENTER -> x - w / 2f; Align.RIGHT -> x - w }
        val g = line.glyphs
        val ownSk = (typefaceValue ?: Typeface.DEFAULT).sk
        for (i in 0 until g.glyphCount()) {
            val font = g.getFont(i)
            val face = if (font.sk === ownSk || font.sk.uniqueId == ownSk.uniqueId) skFont().typeface!! else font.sk
            val outline = skFontWith(face).getPath(g.getGlyphId(i).toShort()) ?: continue
            path.sk.addPath(outline, x0 + line.xs[i], y + g.getGlyphY(i), false)
        }
    }
    fun getTextPath(text: CharArray, index: Int, count: Int, x: Float, y: Float, path: Path) =
        getTextPath(text.concatToString(), index, index + count, x, y, path)

    fun getTextBounds(text: String, start: Int, end: Int, bounds: Rect) {
        val s = text.substring(start, end)
        if (s.isEmpty()) { bounds.set(0, 0, 0, 0); return }
        val r = skFont().measureText(s, null)
        bounds.set(floor(r.left).toInt(), floor(r.top).toInt(), ceil(r.right).toInt(), ceil(r.bottom).toInt())
    }

    fun getTextBounds(text: CharSequence, start: Int, end: Int, bounds: Rect) = getTextBounds(text.toString(), start, end, bounds)
    fun getTextBounds(text: CharArray, index: Int, count: Int, bounds: Rect) = getTextBounds(text.concatToString(), index, index + count, bounds)

    val fontMetrics: FontMetrics get() = FontMetrics().also { getFontMetrics(it) }
    fun getFontMetrics(): FontMetrics = fontMetrics

    /** Fills `metrics`; returns the line spacing (descent - ascent + leading). */
    fun getFontMetrics(metrics: FontMetrics?): Float {
        val m = skFont().metrics
        if (metrics != null) {
            metrics.top = m.top; metrics.ascent = m.ascent; metrics.descent = m.descent; metrics.bottom = m.bottom; metrics.leading = m.leading
        }
        return m.descent - m.ascent + m.leading
    }

    val fontMetricsInt: FontMetricsInt get() = FontMetricsInt().also { getFontMetricsInt(it) }
    fun getFontMetricsInt(): FontMetricsInt = fontMetricsInt

    fun getFontMetricsInt(fmi: FontMetricsInt?): Int {
        val m = skFont().metrics
        val top = floor(m.top).toInt(); val ascent = floor(m.ascent).toInt()
        val descent = ceil(m.descent).toInt(); val bottom = ceil(m.bottom).toInt(); val leading = m.leading.roundToInt()
        if (fmi != null) { fmi.top = top; fmi.ascent = ascent; fmi.descent = descent; fmi.bottom = bottom; fmi.leading = leading }
        return descent - ascent + leading
    }

    val fontSpacing: Float get() = getFontMetrics(null)
    fun getFontSpacing(): Float = fontSpacing
    fun ascent(): Float = skFont().metrics.ascent
    fun descent(): Float = skFont().metrics.descent

    /** Draws the text at the baseline origin (x, y) on a Skia canvas. */
    internal fun drawText(canvas: org.jetbrains.skia.Canvas, text: String, x: Float, y: Float) {
        if (text.isEmpty()) return
        val line = line(text)
        val w = line.width
        val x0 = when (textAlign) { Align.LEFT -> x; Align.CENTER -> x - w / 2f; Align.RIGHT -> x - w }
        val p = skPaint()
        // One blob per stretch of glyphs from the same font (the paint's own, or a fallback the system chose).
        val g = line.glyphs
        val n = g.glyphCount()
        val own = skFont()
        val ownSk = (typefaceValue ?: Typeface.DEFAULT).sk
        var i = 0
        while (i < n) {
            val font = g.getFont(i)
            val bold = g.getFakeBold(i)
            val italic = g.getFakeItalic(i)
            var j = i + 1
            while (j < n && g.getFont(j) === font && g.getFakeBold(j) == bold && g.getFakeItalic(j) == italic) j++
            val face = if (font.sk === ownSk || font.sk.uniqueId == ownSk.uniqueId) own.typeface!! else font.sk
            val f = org.jetbrains.skia.Font(face, textSize, textScaleX, if (italic && textSkewX == 0f && font.sk !== ownSk) -0.25f else textSkewX)
            f.edging = own.edging
            f.isSubpixel = own.isSubpixel
            f.isLinearMetrics = own.isLinearMetrics
            f.isEmboldened = bold
            val ids = ShortArray(j - i) { g.getGlyphId(i + it).toShort() }
            val pos = Array(j - i) { org.jetbrains.skia.Point(line.xs[i + it], g.getGlyphY(i + it)) }
            TextBlob.makeFromPos(ids, pos, f)?.let { canvas.drawTextBlob(it, x0, y, p) }
            i = j
        }
        if (isUnderlineText || isStrikeThruText) {
            val m = skFont().metrics
            val thick = m.underlineThickness ?: (textSize / 18f)
            val line1 = org.jetbrains.skia.Paint().also { it.color = sk.color; it.mode = PaintMode.FILL; it.isAntiAlias = isAntiAlias }
            if (isUnderlineText) {
                val top = y + (m.underlinePosition ?: (textSize / 9f))
                canvas.drawRect(org.jetbrains.skia.Rect.makeLTRB(x0, top, x0 + w, top + thick), line1)
            }
            if (isStrikeThruText) {
                val top = y + (m.strikeoutPosition ?: (-textSize / 4f))
                canvas.drawRect(org.jetbrains.skia.Rect.makeLTRB(x0, top, x0 + w, top + (m.strikeoutThickness ?: (textSize / 18f))), line1)
            }
        }
    }

    companion object {
        const val ANTI_ALIAS_FLAG = 0x01
        const val FILTER_BITMAP_FLAG = 0x02
        const val DITHER_FLAG = 0x04
        const val UNDERLINE_TEXT_FLAG = 0x08
        const val STRIKE_THRU_TEXT_FLAG = 0x10
        const val FAKE_BOLD_TEXT_FLAG = 0x20
        const val LINEAR_TEXT_FLAG = 0x40
        const val SUBPIXEL_TEXT_FLAG = 0x80
        const val DEV_KERN_TEXT_FLAG = 0x100
        const val LCD_TEXT_FLAG = 0x200
        const val EMBEDDED_BITMAP_TEXT_FLAG = 0x400

        /** CSS font-feature-settings: `'lnum'`, `"liga" 0`, `'tnum' 1, 'kern'`. */
        internal fun parseFeatures(settings: String): Array<FontFeature>? {
            val out = ArrayList<FontFeature>()
            for (part in settings.split(',')) {
                val bits = part.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (bits.isEmpty()) continue
                val tag = bits[0].trim('\'', '"')
                if (tag.length != 4) continue
                val v = when (val raw = bits.getOrNull(1)) { null, "on" -> 1; "off" -> 0; else -> raw.toIntOrNull() ?: 1 }
                out.add(FontFeature(tag, v))
            }
            return if (out.isEmpty()) null else out.toTypedArray()
        }
    }
}
