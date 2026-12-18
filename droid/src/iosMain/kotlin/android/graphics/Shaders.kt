package android.graphics

import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.GradientStyle
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/**
 * A shader as Android's Shader: a Skia shader made on first use (and again when it has changed), with a local matrix.
 */
open class Shader() {
    enum class TileMode(internal val sk: FilterTileMode) { CLAMP(FilterTileMode.CLAMP), REPEAT(FilterTileMode.REPEAT), MIRROR(FilterTileMode.MIRROR), DECAL(FilterTileMode.DECAL) }

    private var local: Matrix? = null
    private val built = arrayOfNulls<org.jetbrains.skia.Shader>(2)
    private var builtFor = -1

    fun getLocalMatrix(localM: Matrix): Boolean {
        val m = local ?: return false
        localM.set(m)
        return true
    }

    fun setLocalMatrix(localM: Matrix?) {
        local = localM?.let { Matrix(it) }
        invalidate()
    }

    internal fun invalidate() { built[0] = null; built[1] = null }

    /** The Skia shader, in the shader's own space; `filterBitmap` is the paint's, for a bitmap shader left to the default. */
    internal open fun build(filterBitmap: Boolean): org.jetbrains.skia.Shader =
        throw UnsupportedOperationException("A bare Shader draws nothing")

    internal fun resolve(filterBitmap: Boolean): org.jetbrains.skia.Shader {
        val i = if (filterBitmap) 1 else 0
        built[i]?.let { return it }
        val base = build(filterBitmap)
        val m = local
        val s = if (m != null && !m.isIdentity()) base.makeWithLocalMatrix(m.toSkia()) else base
        built[i] = s
        return s
    }

    internal fun style(tx: TileMode): GradientStyle = GradientStyle(tx.sk, false, null)
}

class BitmapShader(private val bitmap: Bitmap, private val tileX: TileMode, private val tileY: TileMode) : Shader() {
    var filterMode: Int = FILTER_MODE_DEFAULT
        set(value) { field = value; invalidate() }

    fun getFilterMode(): Int = filterMode
    fun setFilterMode(mode: Int) { filterMode = mode }

    override fun build(filterBitmap: Boolean): org.jetbrains.skia.Shader {
        val linear = when (filterMode) { FILTER_MODE_LINEAR -> true; FILTER_MODE_NEAREST -> false; else -> filterBitmap }
        val sampling: SamplingMode = if (linear) FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE) else FilterMipmap(FilterMode.NEAREST, MipmapMode.NONE)
        return bitmap.image().makeShader(tileX.sk, tileY.sk, sampling, null)
    }

    companion object {
        const val FILTER_MODE_DEFAULT = 0
        const val FILTER_MODE_NEAREST = 1
        const val FILTER_MODE_LINEAR = 2
    }
}

class LinearGradient(
    private val x0: Float, private val y0: Float, private val x1: Float, private val y1: Float,
    private val colors: IntArray, private val positions: FloatArray?, private val tile: TileMode,
) : Shader() {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, color0: Int, color1: Int, tile: TileMode) :
        this(x0, y0, x1, y1, intArrayOf(color0, color1), null, tile)

    override fun build(filterBitmap: Boolean): org.jetbrains.skia.Shader {
        require(colors.size >= 2) { "needs >= 2 number of colors" }
        require(positions == null || positions.size == colors.size) { "color and position arrays must be of equal length" }
        return org.jetbrains.skia.Shader.makeLinearGradient(x0, y0, x1, y1, colors, positions, style(tile))
    }
}

class RadialGradient(
    private val centerX: Float, private val centerY: Float, private val radius: Float,
    private val colors: IntArray, private val stops: FloatArray?, private val tile: TileMode,
) : Shader() {
    constructor(centerX: Float, centerY: Float, radius: Float, centerColor: Int, edgeColor: Int, tile: TileMode) :
        this(centerX, centerY, radius, intArrayOf(centerColor, edgeColor), null, tile)

    override fun build(filterBitmap: Boolean): org.jetbrains.skia.Shader {
        require(radius > 0) { "radius must be > 0" }
        require(colors.size >= 2) { "needs >= 2 number of colors" }
        require(stops == null || stops.size == colors.size) { "color and position arrays must be of equal length" }
        return org.jetbrains.skia.Shader.makeRadialGradient(centerX, centerY, radius, colors, stops, style(tile))
    }
}

/**
 * AGSL through Skia's runtime effects. AGSL is SkSL with Android's restrictions (`half4 main(float2)`, `shader.eval`,
 * `layout(color)` uniforms), so a program written for Android compiles as it is; a program that Skia rejects throws
 * IllegalArgumentException from the constructor, as Android's does.
 */
class RuntimeShader(private val source: String) : Shader() {
    private val effect: RuntimeEffect = try {
        RuntimeEffect.makeForShader(source)
    } catch (e: Throwable) {
        throw IllegalArgumentException(e.message ?: "The shader did not compile", e)
    }
    private val builder = RuntimeShaderBuilder(effect)

    override fun build(filterBitmap: Boolean): org.jetbrains.skia.Shader = builder.makeShader(null)

    fun setColorUniform(uniformName: String, color: Int) {
        // layout(color) uniforms take the sRGB color unpremultiplied; the effect converts it to the surface's space.
        uniform(uniformName) {
            builder.uniform(uniformName, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, Color.alpha(color) / 255f)
        }
    }

    fun setFloatUniform(uniformName: String, value: Float) = uniform(uniformName) { builder.uniform(uniformName, value) }
    fun setFloatUniform(uniformName: String, value1: Float, value2: Float) = uniform(uniformName) { builder.uniform(uniformName, value1, value2) }
    fun setFloatUniform(uniformName: String, value1: Float, value2: Float, value3: Float) =
        uniform(uniformName) { builder.uniform(uniformName, value1, value2, value3) }
    fun setFloatUniform(uniformName: String, value1: Float, value2: Float, value3: Float, value4: Float) =
        uniform(uniformName) { builder.uniform(uniformName, value1, value2, value3, value4) }
    fun setFloatUniform(uniformName: String, values: FloatArray) = uniform(uniformName) { builder.uniform(uniformName, values) }

    fun setIntUniform(uniformName: String, value: Int) = uniform(uniformName) { builder.uniform(uniformName, value) }
    fun setIntUniform(uniformName: String, value1: Int, value2: Int) = uniform(uniformName) { builder.uniform(uniformName, value1, value2) }
    fun setIntUniform(uniformName: String, value1: Int, value2: Int, value3: Int) =
        uniform(uniformName) { builder.uniform(uniformName, value1, value2, value3) }
    fun setIntUniform(uniformName: String, value1: Int, value2: Int, value3: Int, value4: Int) =
        uniform(uniformName) { builder.uniform(uniformName, value1, value2, value3, value4) }
    fun setIntUniform(uniformName: String, values: IntArray) = when (values.size) {
        1 -> setIntUniform(uniformName, values[0])
        2 -> setIntUniform(uniformName, values[0], values[1])
        3 -> setIntUniform(uniformName, values[0], values[1], values[2])
        4 -> setIntUniform(uniformName, values[0], values[1], values[2], values[3])
        else -> throw IllegalArgumentException("Uniform $uniformName needs 1 to 4 ints")
    }

    fun setInputShader(shaderName: String, shader: Shader) {
        uniform(shaderName) { builder.child(shaderName, shader.resolve(true)) }
    }

    /** API 33's setInputBuffer: a bitmap shader as the input, sampled as that shader says. */
    fun setInputBuffer(shaderName: String, shader: BitmapShader) = setInputShader(shaderName, shader)

    /** The names the program declares: Skia's builder ignores an unknown one, Android's throws, so the check is made here. */
    private val declared: Set<String> =
        Regex("uniform\\s+(?:shader|colorFilter|blender|\\w+)\\s+(\\w+)\\s*(?:\\[\\d+])?\\s*;").findAll(source).map { it.groupValues[1] }.toSet()

    private inline fun uniform(name: String, set: () -> Unit) {
        require(name in declared) { "Uniform $name not found" }
        try {
            set()
        } catch (e: Throwable) {
            throw IllegalArgumentException("Uniform $name could not be set: ${e.message}", e)
        }
        invalidate()
    }
}
