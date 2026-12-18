package android.graphics

import org.jetbrains.skia.PathEffect as SkPathEffect

/** Skia's blend modes, under Android's names (BlendMode and PorterDuff.Mode). */
enum class BlendMode {
    CLEAR, SRC, DST, SRC_OVER, DST_OVER, SRC_IN, DST_IN, SRC_OUT, DST_OUT, SRC_ATOP, DST_ATOP, XOR, PLUS, MODULATE, SCREEN,
    OVERLAY, DARKEN, LIGHTEN, COLOR_DODGE, COLOR_BURN, HARD_LIGHT, SOFT_LIGHT, DIFFERENCE, EXCLUSION, MULTIPLY, HUE, SATURATION,
    COLOR, LUMINOSITY;

    internal val sk: org.jetbrains.skia.BlendMode get() = org.jetbrains.skia.BlendMode.valueOf(name)
}

class PorterDuff private constructor() {
    enum class Mode {
        CLEAR, SRC, DST, SRC_OVER, DST_OVER, SRC_IN, DST_IN, SRC_OUT, DST_OUT, SRC_ATOP, DST_ATOP, XOR, DARKEN, LIGHTEN, MULTIPLY, SCREEN, ADD, OVERLAY;

        internal val blend: BlendMode get() = if (this == ADD) BlendMode.PLUS else BlendMode.valueOf(name)
    }
}

open class Xfermode

class PorterDuffXfermode(val mode: PorterDuff.Mode) : Xfermode()

open class ColorFilter {
    private var built: org.jetbrains.skia.ColorFilter? = null

    internal open fun build(): org.jetbrains.skia.ColorFilter = throw UnsupportedOperationException("A bare ColorFilter filters nothing")
    internal fun resolve(): org.jetbrains.skia.ColorFilter = built ?: build().also { built = it }
}

/** Android's translation column is in 0..255; Skia's, in 0..1. */
class ColorMatrix() {
    private val m = FloatArray(20)

    init { reset() }

    constructor(src: FloatArray) : this() { set(src) }
    constructor(src: ColorMatrix) : this() { set(src) }

    fun getArray(): FloatArray = m
    val array: FloatArray get() = m

    fun reset() {
        m.fill(0f)
        m[0] = 1f; m[6] = 1f; m[12] = 1f; m[18] = 1f
    }

    fun set(src: ColorMatrix) { src.m.copyInto(m) }
    fun set(src: FloatArray) { src.copyInto(m, 0, 0, 20) }

    fun setScale(rScale: Float, gScale: Float, bScale: Float, aScale: Float) {
        m.fill(0f)
        m[0] = rScale; m[6] = gScale; m[12] = bScale; m[18] = aScale
    }

    /** axis: 0 red, 1 green, 2 blue */
    fun setRotate(axis: Int, degrees: Float) {
        reset()
        val r = degrees.toDouble() * kotlin.math.PI / 180.0
        val c = kotlin.math.cos(r).toFloat()
        val s = kotlin.math.sin(r).toFloat()
        when (axis) {
            0 -> { m[6] = c; m[7] = s; m[11] = -s; m[12] = c }
            1 -> { m[0] = c; m[2] = -s; m[10] = s; m[12] = c }
            2 -> { m[0] = c; m[1] = s; m[5] = -s; m[6] = c }
            else -> throw RuntimeException()
        }
    }

    fun setConcat(matA: ColorMatrix, matB: ColorMatrix) {
        val a = matA.m
        val b = matB.m
        val tmp = FloatArray(20)
        var index = 0
        for (j in 0 until 20 step 5) {
            for (i in 0 until 4) {
                tmp[index++] = a[j + 0] * b[i + 0] + a[j + 1] * b[i + 5] + a[j + 2] * b[i + 10] + a[j + 3] * b[i + 15]
            }
            tmp[index++] = a[j + 0] * b[4] + a[j + 1] * b[9] + a[j + 2] * b[14] + a[j + 3] * b[19] + a[j + 4]
        }
        tmp.copyInto(m)
    }

    fun preConcat(prematrix: ColorMatrix) = setConcat(this, prematrix)
    fun postConcat(postmatrix: ColorMatrix) = setConcat(postmatrix, this)

    fun setSaturation(sat: Float) {
        reset()
        val invSat = 1 - sat
        val r = 0.213f * invSat
        val g = 0.715f * invSat
        val b = 0.072f * invSat
        m[0] = r + sat; m[1] = g; m[2] = b
        m[5] = r; m[6] = g + sat; m[7] = b
        m[10] = r; m[11] = g; m[12] = b + sat
    }

    fun setRGB2YUV() {
        reset()
        m[0] = 0.299f; m[1] = 0.587f; m[2] = 0.114f
        m[5] = -0.16874f; m[6] = -0.33126f; m[7] = 0.5f
        m[10] = 0.5f; m[11] = -0.41869f; m[12] = -0.08131f
    }

    fun setYUV2RGB() {
        reset()
        m[2] = 1.402f
        m[5] = 1f; m[6] = -0.34414f; m[7] = -0.71414f
        m[10] = 1f; m[11] = 1.772f; m[12] = 0f
    }

    internal fun toSkia(): org.jetbrains.skia.ColorMatrix {
        val v = m.copyOf()
        for (i in intArrayOf(4, 9, 14, 19)) v[i] = v[i] / 255f
        return org.jetbrains.skia.ColorMatrix(*v)
    }
}

class ColorMatrixColorFilter(array: FloatArray) : ColorFilter() {
    private val matrix: FloatArray = array.copyOf(20)

    constructor(matrix: ColorMatrix) : this(matrix.getArray())

    fun getColorMatrix(colorMatrix: ColorMatrix) { colorMatrix.set(matrix) }

    override fun build(): org.jetbrains.skia.ColorFilter = org.jetbrains.skia.ColorFilter.makeMatrix(ColorMatrix(matrix).toSkia())
}

class LightingColorFilter(val colorMultiply: Int, val colorAdd: Int) : ColorFilter() {
    override fun build(): org.jetbrains.skia.ColorFilter = org.jetbrains.skia.ColorFilter.makeLighting(colorMultiply, colorAdd)
}

class PorterDuffColorFilter(val color: Int, val mode: PorterDuff.Mode) : ColorFilter() {
    override fun build(): org.jetbrains.skia.ColorFilter = org.jetbrains.skia.ColorFilter.makeBlend(color, mode.blend.sk)
}

open class PathEffect {
    internal open fun build(): SkPathEffect = throw UnsupportedOperationException("A bare PathEffect does nothing")
    private var built: SkPathEffect? = null
    internal fun resolve(): SkPathEffect = built ?: build().also { built = it }
}

class CornerPathEffect(private val radius: Float) : PathEffect() {
    override fun build(): SkPathEffect = SkPathEffect.makeCorner(radius)
}

class DashPathEffect(intervals: FloatArray, private val phase: Float) : PathEffect() {
    private val intervals = intervals.copyOf()

    init {
        require(intervals.size >= 2) { "needs >= 2 number of intervals" }
    }

    override fun build(): SkPathEffect = SkPathEffect.makeDash(intervals, phase)
}

/** What a view's outline provider fills in (ViewOutlineProvider is the view layer's). */
class Outline() {
    private var rect: Rect? = null
    private var radius = 0f
    private var isOvalShape = false
    private var alphaValue = 0f
    private var empty = true

    constructor(src: Outline) : this() { set(src) }

    fun setEmpty() { rect = null; radius = 0f; isOvalShape = false; empty = true }
    fun isEmpty(): Boolean = empty
    internal fun boundsOrNull(): Rect? = rect
    internal fun cornerRadius(): Float = radius
    internal fun isOval(): Boolean = isOvalShape
    fun canClip(): Boolean = !isOvalShape
    fun setAlpha(alpha: Float) { alphaValue = alpha }
    fun getAlpha(): Float = alphaValue
    fun set(src: Outline) { rect = src.rect?.let { Rect(it) }; radius = src.radius; isOvalShape = src.isOvalShape; alphaValue = src.alphaValue; empty = src.empty }
    fun setRect(left: Int, top: Int, right: Int, bottom: Int) = setRoundRect(left, top, right, bottom, 0f)
    fun setRect(rect: Rect) = setRect(rect.left, rect.top, rect.right, rect.bottom)
    fun setRoundRect(left: Int, top: Int, right: Int, bottom: Int, radius: Float) {
        if (left >= right || top >= bottom) { setEmpty(); return }
        rect = Rect(left, top, right, bottom); this.radius = radius; isOvalShape = false; empty = false
    }

    fun setRoundRect(rect: Rect, radius: Float) = setRoundRect(rect.left, rect.top, rect.right, rect.bottom, radius)
    fun setOval(left: Int, top: Int, right: Int, bottom: Int) {
        if (left >= right || top >= bottom) { setEmpty(); return }
        rect = Rect(left, top, right, bottom); radius = 0f; isOvalShape = true; empty = false
    }

    fun setOval(rect: Rect) = setOval(rect.left, rect.top, rect.right, rect.bottom)
    fun getRect(outRect: Rect): Boolean { val r = rect ?: return false; outRect.set(r); return true }
    fun getRadius(): Float = radius
}
