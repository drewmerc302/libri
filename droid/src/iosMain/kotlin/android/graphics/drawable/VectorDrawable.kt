package android.graphics.drawable

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import kotlin.math.floor

/**
 * A vector image (Android's `<vector>` resource): a viewport, a size in dp, and a tree of groups (translate, rotate, scale
 * about a pivot) holding paths (SVG path data, fill and stroke with color, alpha, width, cap, join, miter limit, fill rule).
 * It draws at whatever its bounds are; its intrinsic size is the declared dp size times the resources' density.
 *
 * The tree is plain data ([Data]): the app's build writes it into Kotlin from `res/drawable`, so no XML is read at
 * run time. Path data is parsed once, by Skia (`Path.makeFromSVGString`), the first time a path is drawn; every drawable
 * made from the same data shares that. Tint, alpha and color filter belong to each drawable.
 */
class VectorDrawable(private val data: Data, resources: Resources? = null) : Drawable() {
    sealed class Node

    class Group(
        val name: String? = null,
        val rotation: Float = 0f,
        val pivotX: Float = 0f,
        val pivotY: Float = 0f,
        val scaleX: Float = 1f,
        val scaleY: Float = 1f,
        val translateX: Float = 0f,
        val translateY: Float = 0f,
        val children: List<Node> = emptyList(),
    ) : Node()

    class PathNode(
        val pathData: String,
        /** ARGB; 0 paints no fill (Android's default). */
        val fillColor: Int = 0,
        val strokeColor: Int = 0,
        val strokeWidth: Float = 0f,
        val fillAlpha: Float = 1f,
        val strokeAlpha: Float = 1f,
        /** Paint.Cap ordinal: 0 butt, 1 round, 2 square. */
        val strokeLineCap: Int = 0,
        /** Paint.Join ordinal: 0 miter, 1 round, 2 bevel. */
        val strokeLineJoin: Int = 0,
        val strokeMiterLimit: Float = 4f,
        val evenOdd: Boolean = false,
        val name: String? = null,
    ) : Node() {
        private var parsed: Path? = null
        internal fun path(): Path? {
            parsed?.let { return it }
            val sk = try { org.jetbrains.skia.Path.makeFromSVGString(pathData) } catch (e: IllegalArgumentException) { null } ?: return null
            return Path().also {
                it.sk = sk
                it.fillType = if (evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
                parsed = it
            }
        }
    }

    class Data(
        val name: String?,
        val widthDp: Float,
        val heightDp: Float,
        val viewportWidth: Float,
        val viewportHeight: Float,
        val root: Group,
        /** android:alpha of the vector element. */
        val alpha: Float = 1f,
    )

    private val density: Float = resources?.displayMetrics?.density?.takeIf { it > 0f } ?: 1f
    private var alphaValue = (data.alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
    private var filter: ColorFilter? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
    private val layer = Paint()

    val name: String? get() = data.name
    val viewportWidth: Float get() = data.viewportWidth
    val viewportHeight: Float get() = data.viewportHeight
    fun getViewportWidth(): Float = data.viewportWidth
    fun getViewportHeight(): Float = data.viewportHeight

    override fun getIntrinsicWidth(): Int = floor(data.widthDp * density + 0.5f).toInt()
    override fun getIntrinsicHeight(): Int = floor(data.heightDp * density + 0.5f).toInt()

    override fun mutate(): Drawable = this

    override fun getAlpha(): Int = alphaValue
    override fun setAlpha(alpha: Int) { alphaValue = alpha.coerceIn(0, 255); invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { filter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0 || alphaValue == 0) return
        val vw = data.viewportWidth
        val vh = data.viewportHeight
        if (vw <= 0f || vh <= 0f) return
        val outer = canvas.save()
        // Alpha and tint apply to the vector as a whole, as Android's cached bitmap drawn with a paint.
        if (alphaValue < 255 || filter != null) {
            layer.alpha = alphaValue
            layer.colorFilter = filter
            canvas.saveLayer(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), layer)
        }
        canvas.clipRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(b.width() / vw, b.height() / vh)
        drawGroup(canvas, data.root)
        canvas.restoreToCount(outer)
    }

    private fun drawGroup(canvas: Canvas, g: Group) {
        val s = canvas.save()
        canvas.translate(g.translateX + g.pivotX, g.translateY + g.pivotY)
        if (g.rotation != 0f) canvas.rotate(g.rotation)
        if (g.scaleX != 1f || g.scaleY != 1f) canvas.scale(g.scaleX, g.scaleY)
        canvas.translate(-g.pivotX, -g.pivotY)
        for (c in g.children) when (c) {
            is Group -> drawGroup(canvas, c)
            is PathNode -> drawPath(canvas, c)
        }
        canvas.restoreToCount(s)
    }

    private fun drawPath(canvas: Canvas, p: PathNode) {
        val path = p.path() ?: return
        if (p.fillColor ushr 24 != 0) {
            fill.color = withAlpha(p.fillColor, p.fillAlpha)
            canvas.drawPath(path, fill)
        }
        if (p.strokeColor ushr 24 != 0 && p.strokeWidth > 0f) {
            stroke.color = withAlpha(p.strokeColor, p.strokeAlpha)
            stroke.strokeWidth = p.strokeWidth
            stroke.strokeMiter = p.strokeMiterLimit
            stroke.strokeCap = when (p.strokeLineCap) { 1 -> Paint.Cap.ROUND; 2 -> Paint.Cap.SQUARE; else -> Paint.Cap.BUTT }
            stroke.strokeJoin = when (p.strokeLineJoin) { 1 -> Paint.Join.ROUND; 2 -> Paint.Join.BEVEL; else -> Paint.Join.MITER }
            canvas.drawPath(path, stroke)
        }
    }

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = ((color ushr 24) * alpha + 0.5f).toInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }
}
