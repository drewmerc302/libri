package android.graphics

import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.RRect
import org.jetbrains.skia.SurfaceProps

/**
 * Android's Canvas over a Skia canvas: the host hands it the Compose canvas's native one, a Bitmap gets a raster one, a
 * Picture or RenderNode records into a recorder's. Units are pixels. Draws take the droid Paint's Skia paint (and its
 * font, for text) at the moment of the call.
 */
open class Canvas {
    internal var sk: org.jetbrains.skia.Canvas
    private var target: Bitmap? = null
    private var recorder: PictureRecorder? = null
    private var w = 0
    private var h = 0
    private val plain = org.jetbrains.skia.Paint()

    /** Over a Skia canvas of `width` x `height` pixels (the host's Compose canvas, a surface's). */
    constructor(skia: org.jetbrains.skia.Canvas, width: Int = 0, height: Int = 0) {
        sk = skia; w = width; h = height
    }

    constructor(bitmap: Bitmap) {
        require(bitmap.isMutable) { "Immutable bitmap passed to Canvas constructor" }
        target = bitmap
        sk = org.jetbrains.skia.Canvas(bitmap.sk, SurfaceProps())
        w = bitmap.width; h = bitmap.height
    }

    /** A canvas over nothing yet: Canvas() then setBitmap. */
    constructor() {
        sk = org.jetbrains.skia.Canvas(org.jetbrains.skia.Bitmap().also { it.allocN32Pixels(1, 1, false) }, SurfaceProps())
    }

    /** A recording canvas (Picture.beginRecording, RenderNode.beginRecording). */
    internal constructor(recorder: PictureRecorder, width: Int, height: Int) {
        this.recorder = recorder
        sk = recorder.beginRecording(org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()), null)
        w = width; h = height
    }

    enum class VertexMode { TRIANGLES, TRIANGLE_STRIP, TRIANGLE_FAN }

    fun setBitmap(bitmap: Bitmap?) {
        if (bitmap == null) { target = null; w = 0; h = 0; return }
        require(bitmap.isMutable) { "Immutable bitmap passed to Canvas.setBitmap" }
        target = bitmap
        sk = org.jetbrains.skia.Canvas(bitmap.sk, SurfaceProps())
        w = bitmap.width; h = bitmap.height
    }

    val width: Int get() = w
    val height: Int get() = h
    fun getWidth(): Int = w
    fun getHeight(): Int = h
    var density: Int = 160
    fun isHardwareAccelerated(): Boolean = true
    val isHardwareAccelerated: Boolean get() = true
    fun isOpaque(): Boolean = false

    private fun drew() { target?.touched() }
    private fun p(paint: Paint?) = paint?.skPaint() ?: plain.also { it.reset() }

    // ---- State ----
    fun save(): Int = sk.save()
    fun restore() { sk.restore() }
    val saveCount: Int get() = sk.saveCount
    fun getSaveCount(): Int = sk.saveCount
    fun restoreToCount(saveCount: Int) { sk.restoreToCount(saveCount) }

    fun saveLayer(bounds: RectF?, paint: Paint?): Int = sk.saveLayer(bounds?.toSkia(), paint?.skPaint())
    fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?): Int = sk.saveLayer(left, top, right, bottom, paint?.skPaint())
    fun saveLayerAlpha(bounds: RectF?, alpha: Int): Int = sk.saveLayer(bounds?.toSkia(), alphaPaint(alpha))
    fun saveLayerAlpha(left: Float, top: Float, right: Float, bottom: Float, alpha: Int): Int = sk.saveLayer(left, top, right, bottom, alphaPaint(alpha))
    private fun alphaPaint(alpha: Int) = org.jetbrains.skia.Paint().also { it.alpha = alpha.coerceIn(0, 255) }

    fun translate(dx: Float, dy: Float) { sk.translate(dx, dy) }
    fun scale(sx: Float, sy: Float) { sk.scale(sx, sy) }
    fun scale(sx: Float, sy: Float, px: Float, py: Float) { sk.translate(px, py); sk.scale(sx, sy); sk.translate(-px, -py) }
    fun rotate(degrees: Float) { sk.rotate(degrees) }
    fun rotate(degrees: Float, px: Float, py: Float) { sk.rotate(degrees, px, py) }
    fun skew(sx: Float, sy: Float) { sk.skew(sx, sy) }
    fun concat(matrix: Matrix?) { if (matrix != null) sk.concat(matrix.toSkia()) }
    fun setMatrix(matrix: Matrix?) { if (matrix == null) sk.resetMatrix() else sk.setMatrix(matrix.toSkia()) }
    fun getMatrix(ctm: Matrix) { ctm.setFrom(sk.localToDeviceAsMatrix33) }
    fun getMatrix(): Matrix = Matrix().also { getMatrix(it) }
    fun getClipBounds(bounds: Rect): Boolean {
        val c = sk.localToDeviceAsMatrix33
        val inv = Matrix().also { it.setFrom(c) }
        val to = Matrix()
        if (!inv.invert(to)) return false
        // The device clip is not exposed; the canvas's own size, in local coordinates, is the bound.
        val r = RectF(0f, 0f, w.toFloat(), h.toFloat())
        to.mapRect(r)
        bounds.set(r.left.toInt(), r.top.toInt(), kotlin.math.ceil(r.right).toInt(), kotlin.math.ceil(r.bottom).toInt())
        return !bounds.isEmpty()
    }

    fun clipRect(rect: RectF): Boolean { sk.clipRect(rect.toSkia(), ClipMode.INTERSECT, false); return !rect.isEmpty() }
    fun clipRect(rect: Rect): Boolean { sk.clipRect(rect.toSkiaF(), ClipMode.INTERSECT, false); return !rect.isEmpty() }
    fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        sk.clipRect(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), ClipMode.INTERSECT, false); return left < right && top < bottom
    }

    fun clipRect(left: Int, top: Int, right: Int, bottom: Int): Boolean = clipRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    fun clipOutRect(rect: RectF): Boolean { sk.clipRect(rect.toSkia(), ClipMode.DIFFERENCE, false); return true }
    fun clipOutRect(rect: Rect): Boolean { sk.clipRect(rect.toSkiaF(), ClipMode.DIFFERENCE, false); return true }
    fun clipOutRect(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        sk.clipRect(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), ClipMode.DIFFERENCE, false); return true
    }

    fun clipOutRect(left: Int, top: Int, right: Int, bottom: Int): Boolean = clipOutRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    fun clipPath(path: Path): Boolean { sk.clipPath(path.sk, ClipMode.INTERSECT, true); return !path.isEmpty() }
    fun clipOutPath(path: Path): Boolean { sk.clipPath(path.sk, ClipMode.DIFFERENCE, true); return true }

    fun quickReject(rect: RectF): Boolean = quickReject(rect.left, rect.top, rect.right, rect.bottom)
    fun quickReject(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        if (w == 0 || h == 0) return false
        val m = Matrix().also { it.setFrom(sk.localToDeviceAsMatrix33) }
        val r = RectF(left, top, right, bottom)
        m.mapRect(r)
        return r.right <= 0f || r.bottom <= 0f || r.left >= w || r.top >= h
    }

    // ---- Shapes ----
    fun drawColor(color: Int) { sk.drawPaint(plain.also { it.reset(); it.color = color }); drew() }
    fun drawColor(color: Int, mode: BlendMode) { sk.drawPaint(plain.also { it.reset(); it.color = color; it.blendMode = mode.sk }); drew() }
    fun drawColor(color: Int, mode: PorterDuff.Mode) = drawColor(color, mode.blend)
    fun drawARGB(a: Int, r: Int, g: Int, b: Int) = drawColor(Color.argb(a, r, g, b))
    fun drawRGB(r: Int, g: Int, b: Int) = drawColor(Color.rgb(r, g, b))
    fun drawPaint(paint: Paint) { sk.drawPaint(paint.skPaint()); drew() }

    fun drawPoint(x: Float, y: Float, paint: Paint) { sk.drawPoint(x, y, paint.skPaint()); drew() }
    fun drawPoints(pts: FloatArray, paint: Paint) { sk.drawPoints(pts, paint.skPaint()); drew() }
    fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) { sk.drawLine(startX, startY, stopX, stopY, paint.skPaint()); drew() }
    fun drawRect(rect: RectF, paint: Paint) { sk.drawRect(rect.toSkia(), paint.skPaint()); drew() }
    fun drawRect(r: Rect, paint: Paint) { sk.drawRect(r.toSkiaF(), paint.skPaint()); drew() }
    fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        sk.drawRect(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), paint.skPaint()); drew()
    }

    fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) = drawRoundRect(rect.left, rect.top, rect.right, rect.bottom, rx, ry, paint)
    fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint) {
        sk.drawRRect(RRect.makeLTRB(left, top, right, bottom, rx, ry), paint.skPaint()); drew()
    }

    fun drawOval(oval: RectF, paint: Paint) { sk.drawOval(oval.toSkia(), paint.skPaint()); drew() }
    fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        sk.drawOval(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), paint.skPaint()); drew()
    }

    fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) { sk.drawCircle(cx, cy, radius, paint.skPaint()); drew() }
    fun drawArc(oval: RectF, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: Paint) =
        drawArc(oval.left, oval.top, oval.right, oval.bottom, startAngle, sweepAngle, useCenter, paint)

    fun drawArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: Paint) {
        sk.drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, paint.skPaint()); drew()
    }

    fun drawPath(path: Path, paint: Paint) { sk.drawPath(path.sk, paint.skPaint()); drew() }

    // ---- Bitmaps and pictures ----
    private fun sampling(paint: Paint?): SamplingMode = if (paint != null && paint.isFilterBitmap) FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE) else FilterMipmap(FilterMode.NEAREST, MipmapMode.NONE)

    private fun drawImage(bitmap: Bitmap, src: org.jetbrains.skia.Rect?, dst: org.jetbrains.skia.Rect, paint: Paint?) {
        check(!bitmap.isRecycled) { "Canvas: trying to use a recycled bitmap $bitmap" }
        val s = src ?: org.jetbrains.skia.Rect.makeWH(bitmap.width.toFloat(), bitmap.height.toFloat())
        sk.drawImageRect(bitmap.image(), s, dst, sampling(paint), p(paint), true)
        drew()
    }

    fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) {
        drawImage(bitmap, null, org.jetbrains.skia.Rect.makeXYWH(left, top, bitmap.width.toFloat(), bitmap.height.toFloat()), paint)
    }

    fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) = drawImage(bitmap, src?.toSkiaF(), dst.toSkia(), paint)
    fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: Rect, paint: Paint?) = drawImage(bitmap, src?.toSkiaF(), dst.toSkiaF(), paint)

    fun drawBitmap(bitmap: Bitmap, matrix: Matrix, paint: Paint?) {
        sk.save()
        sk.concat(matrix.toSkia())
        drawImage(bitmap, null, org.jetbrains.skia.Rect.makeWH(bitmap.width.toFloat(), bitmap.height.toFloat()), paint)
        sk.restore()
    }

    fun drawBitmap(colors: IntArray, offset: Int, stride: Int, x: Float, y: Float, width: Int, height: Int, hasAlpha: Boolean, paint: Paint?) {
        val b = Bitmap.fromArgb(colors, offset, stride, width, height)
        drawBitmap(b, x, y, paint)
    }

    fun drawPicture(picture: Picture) { picture.draw(this) }
    fun drawPicture(picture: Picture, dst: RectF) {
        sk.save(); sk.translate(dst.left, dst.top)
        if (picture.width > 0 && picture.height > 0) sk.scale(dst.width() / picture.width, dst.height() / picture.height)
        picture.draw(this); sk.restore()
    }

    fun drawPicture(picture: Picture, dst: Rect) = drawPicture(picture, RectF(dst))

    /** Draws a node as its properties say: moved, scaled, rotated about its pivot, clipped to its bounds, at its alpha. */
    fun drawRenderNode(node: RenderNode) {
        if (!node.hasDisplayList()) return
        node.drawInto(this)
        drew()
    }

    internal fun playPicture(picture: org.jetbrains.skia.Picture, paint: org.jetbrains.skia.Paint?) { sk.drawPicture(picture, null, paint); drew() }

    // ---- Text ----
    /**
     * Glyphs by id at positions (x, y pairs from `positionIndex`) in `font`, with the paint's size, color and style; the
     * paint's fake bold and skew synthesize what the font lacks.
     */
    fun drawGlyphs(glyphIds: IntArray, glyphIdOffset: Int, positions: FloatArray, positionOffset: Int, glyphCount: Int, font: android.graphics.fonts.Font, paint: Paint) {
        if (glyphCount <= 0) return
        val f = org.jetbrains.skia.Font(font.sk, paint.textSize, paint.textScaleX, paint.textSkewX)
        f.edging = if (paint.isAntiAlias) org.jetbrains.skia.FontEdging.ANTI_ALIAS else org.jetbrains.skia.FontEdging.ALIAS
        f.isSubpixel = paint.isSubpixelText
        f.isLinearMetrics = paint.isLinearText
        f.isEmboldened = paint.isFakeBoldText
        val ids = ShortArray(glyphCount) { glyphIds[glyphIdOffset + it].toShort() }
        val pos = Array(glyphCount) { org.jetbrains.skia.Point(positions[positionOffset + it * 2], positions[positionOffset + it * 2 + 1]) }
        val blob = org.jetbrains.skia.TextBlob.makeFromPos(ids, pos, f) ?: return
        sk.drawTextBlob(blob, 0f, 0f, paint.skPaint())
        drew()
    }

    fun drawText(text: String, x: Float, y: Float, paint: Paint) { paint.drawText(sk, text, x, y); drew() }
    fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, paint: Paint) { paint.drawText(sk, text.substring(start, end), x, y); drew() }
    fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
        paint.drawText(sk, text.subSequence(start, end).toString(), x, y); drew()
    }

    fun drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, paint: Paint) {
        paint.drawText(sk, text.concatToString(index, index + count), x, y); drew()
    }

    // ---- Vertices ----
    /** The pre-Vertices overload: float pairs, optional texture coordinates and colors, as Android draws them (modulated). */
    fun drawVertices(
        mode: VertexMode, vertexCount: Int, verts: FloatArray, vertOffset: Int, texs: FloatArray?, texOffset: Int,
        colors: IntArray?, colorOffset: Int, indices: ShortArray?, indexOffset: Int, indexCount: Int, paint: Paint,
    ) {
        val pts = verts.copyOfRange(vertOffset, vertOffset + vertexCount)
        val tx = texs?.copyOfRange(texOffset, texOffset + vertexCount)
        val cs = colors?.copyOfRange(colorOffset, colorOffset + vertexCount / 2)
        val ix = if (indices != null && indexCount > 0) indices.copyOfRange(indexOffset, indexOffset + indexCount) else null
        val m = when (mode) { VertexMode.TRIANGLES -> org.jetbrains.skia.VertexMode.TRIANGLES; VertexMode.TRIANGLE_STRIP -> org.jetbrains.skia.VertexMode.TRIANGLE_STRIP; VertexMode.TRIANGLE_FAN -> org.jetbrains.skia.VertexMode.TRIANGLE_FAN }
        // As Android: with no shader the vertex colors are drawn as they are (the paint's color is not used, only its
        // alpha); with one, the shader's colors are modulated by them. Skia blends the paint's color in when it has no
        // shader, which drew every colored mesh (the Curl's paper back) in the paint's black.
        val blend = if (paint.shader == null && cs != null) org.jetbrains.skia.BlendMode.DST else org.jetbrains.skia.BlendMode.MODULATE
        sk.drawVertices(m, pts, cs, tx, ix, blend, paint.skPaint())
        drew()
    }

}
