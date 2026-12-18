package android.graphics

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Color ints as Android has them: 0xAARRGGBB, not premultiplied. */
object Color {
    const val BLACK: Int = -0x1000000
    const val DKGRAY: Int = -0xbbbbbc
    const val GRAY: Int = -0x777778
    const val LTGRAY: Int = -0x333334
    const val WHITE: Int = -0x1
    const val RED: Int = -0x10000
    const val GREEN: Int = -0xff0100
    const val BLUE: Int = -0xffff01
    const val YELLOW: Int = -0x100
    const val CYAN: Int = -0xff0001
    const val MAGENTA: Int = -0xff01
    const val TRANSPARENT: Int = 0

    fun alpha(color: Int): Int = color ushr 24
    fun red(color: Int): Int = (color shr 16) and 0xFF
    fun green(color: Int): Int = (color shr 8) and 0xFF
    fun blue(color: Int): Int = color and 0xFF
    fun rgb(red: Int, green: Int, blue: Int): Int = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int = (alpha shl 24) or (red shl 16) or (green shl 8) or blue

    /** The color's luminance, 0 to 1 (Rec. 709 on linear values), as Color.luminance(int) answers. */
    fun luminance(color: Int): Float {
        fun lin(c: Int): Double { val s = c / 255.0; return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return (0.2126 * lin(red(color)) + 0.7152 * lin(green(color)) + 0.0722 * lin(blue(color))).toFloat()
    }

    fun parseColor(colorString: String): Int {
        if (colorString.isNotEmpty() && colorString[0] == '#') {
            var color = colorString.substring(1).toLongOrNull(16) ?: throw IllegalArgumentException("Unknown color")
            if (colorString.length == 7) color = color or 0x00000000ff000000L
            else if (colorString.length != 9) throw IllegalArgumentException("Unknown color")
            return color.toInt()
        }
        NAMES[colorString.lowercase()]?.let { return it }
        throw IllegalArgumentException("Unknown color")
    }

    private val NAMES = mapOf(
        "black" to BLACK, "darkgray" to DKGRAY, "gray" to GRAY, "lightgray" to LTGRAY, "white" to WHITE, "red" to RED,
        "green" to GREEN, "blue" to BLUE, "yellow" to YELLOW, "cyan" to CYAN, "magenta" to MAGENTA,
        "aqua" to -0xff0001, "fuchsia" to -0xff01, "darkgrey" to DKGRAY, "grey" to GRAY, "lightgrey" to LTGRAY,
        "lime" to -0xff0100, "maroon" to -0x800000, "navy" to -0xffff80, "olive" to -0x7f8000, "purple" to -0x7fff80,
        "silver" to -0x3f3f40, "teal" to -0xff7f80,
    )

    /** `hsv`: hue 0..360, saturation 0..1, value 0..1. */
    fun HSVToColor(hsv: FloatArray): Int = HSVToColor(255, hsv)

    fun HSVToColor(alpha: Int, hsv: FloatArray): Int {
        val h = hsv[0]
        val s = hsv[1].coerceIn(0f, 1f)
        val v = hsv[2].coerceIn(0f, 1f)
        val hh = (((h % 360f) + 360f) % 360f) / 60f
        val i = floor(hh).toInt()
        val f = hh - i
        val p = v * (1 - s)
        val q = v * (1 - s * f)
        val t = v * (1 - s * (1 - f))
        val (r, g, b) = when (i) {
            0 -> Triple(v, t, p)
            1 -> Triple(q, v, p)
            2 -> Triple(p, v, t)
            3 -> Triple(p, q, v)
            4 -> Triple(t, p, v)
            else -> Triple(v, p, q)
        }
        return argb(alpha, (r * 255f).roundToInt(), (g * 255f).roundToInt(), (b * 255f).roundToInt())
    }

    fun colorToHSV(color: Int, hsv: FloatArray) {
        val r = red(color) / 255f
        val g = green(color) / 255f
        val b = blue(color) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        var h = when {
            d == 0f -> 0f
            mx == r -> ((g - b) / d) % 6f
            mx == g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        if (h < 0) h += 360f
        hsv[0] = h
        hsv[1] = if (mx == 0f) 0f else d / mx
        hsv[2] = mx
    }

}

/** The color spaces the app names: sRGB only (what Skia is drawn in here). */
class ColorSpace private constructor(val name: String) {
    enum class Named { SRGB, LINEAR_SRGB, DISPLAY_P3 }

    override fun toString(): String = name

    companion object {
        private val sRGB = ColorSpace("sRGB IEC61966-2.1")
        private val linear = ColorSpace("sRGB IEC61966-2.1 (linear)")
        private val p3 = ColorSpace("Display P3")
        fun get(named: Named): ColorSpace = when (named) { Named.SRGB -> sRGB; Named.LINEAR_SRGB -> linear; Named.DISPLAY_P3 -> p3 }
    }
}

object PixelFormat {
    const val UNKNOWN = 0
    const val TRANSLUCENT = -3
    const val TRANSPARENT = -2
    const val OPAQUE = -1
    const val RGBA_8888 = 1
    const val RGBX_8888 = 2
    const val RGB_888 = 3
    const val RGB_565 = 4
}
