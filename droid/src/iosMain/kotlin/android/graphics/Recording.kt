package android.graphics

import org.jetbrains.skia.PictureRecorder

/** A recording of draw calls, as a Skia picture. */
class Picture() {
    private var recorder: PictureRecorder? = null
    internal var recorded: org.jetbrains.skia.Picture? = null
    var width: Int = 0
        private set
    var height: Int = 0
        private set

    constructor(src: Picture?) : this() {
        if (src != null) { recorded = src.recorded; width = src.width; height = src.height }
    }

    fun getWidth(): Int = width
    fun getHeight(): Int = height

    fun beginRecording(width: Int, height: Int): Canvas {
        check(recorder == null) { "Picture is already recording" }
        this.width = width; this.height = height
        val r = PictureRecorder()
        recorder = r
        return Canvas(r, width, height)
    }

    fun endRecording() {
        val r = recorder ?: return
        recorded = r.finishRecordingAsPicture()
        recorder = null
    }

    fun draw(canvas: Canvas) {
        val p = recorded ?: return
        canvas.playPicture(p, null)
    }
}

/**
 * A display list: recorded draw calls and the properties a compositor moves them by (position, translation, alpha,
 * scale, rotation, clip). [Canvas.drawRenderNode] replays them with those applied.
 */
class RenderNode(val name: String?) {
    private var recorder: PictureRecorder? = null
    private var list: org.jetbrains.skia.Picture? = null

    var left = 0
        private set
    var top = 0
        private set
    var right = 0
        private set
    var bottom = 0
        private set

    var alpha = 1f
    var translationX = 0f
    var translationY = 0f
    var translationZ = 0f
    var elevation = 0f
    var scaleX = 1f
    var scaleY = 1f
    var rotationZ = 0f
    var rotation: Float
        get() = rotationZ
        set(value) { rotationZ = value }
    private var pivotXValue = 0f
    private var pivotYValue = 0f
    private var pivotSet = false
    var pivotX: Float
        get() = if (pivotSet) pivotXValue else width / 2f
        set(value) { pivotXValue = value; pivotSet = true }
    var pivotY: Float
        get() = if (pivotSet) pivotYValue else height / 2f
        set(value) { pivotYValue = value; pivotSet = true }
    var clipToBounds = true
    var hasOverlappingRendering = true
    private var forceDark = true
    private var layerPaint: Paint? = null
    private var layer = false

    val width: Int get() = right - left
    val height: Int get() = bottom - top
    fun getWidth(): Int = width
    fun getHeight(): Int = height
    fun getLeft(): Int = left
    fun getTop(): Int = top
    fun getRight(): Int = right
    fun getBottom(): Int = bottom

    fun setPosition(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        this.left = left; this.top = top; this.right = right; this.bottom = bottom
        return true
    }

    fun setPosition(position: Rect): Boolean = setPosition(position.left, position.top, position.right, position.bottom)
    fun setLeftTopRightBottom(left: Int, top: Int, right: Int, bottom: Int): Boolean = setPosition(left, top, right, bottom)
    fun offsetLeftAndRight(offset: Int): Boolean { left += offset; right += offset; return true }
    fun offsetTopAndBottom(offset: Int): Boolean { top += offset; bottom += offset; return true }

    fun setAlpha(a: Float): Boolean { alpha = a; return true }
    fun getAlpha(): Float = alpha
    fun setTranslationX(v: Float): Boolean { translationX = v; return true }
    fun setTranslationY(v: Float): Boolean { translationY = v; return true }
    fun setTranslationZ(v: Float): Boolean { translationZ = v; return true }
    fun getTranslationX(): Float = translationX
    fun getTranslationY(): Float = translationY
    fun setScaleX(v: Float): Boolean { scaleX = v; return true }
    fun setScaleY(v: Float): Boolean { scaleY = v; return true }
    fun setRotationZ(v: Float): Boolean { rotationZ = v; return true }
    fun setPivotX(v: Float): Boolean { pivotX = v; return true }
    fun setPivotY(v: Float): Boolean { pivotY = v; return true }
    fun setClipToBounds(clip: Boolean): Boolean { clipToBounds = clip; return true }
    fun getClipToBounds(): Boolean = clipToBounds
    fun setHasOverlappingRendering(has: Boolean): Boolean { hasOverlappingRendering = has; return true }
    fun hasOverlappingRendering(): Boolean = hasOverlappingRendering
    fun setElevation(e: Float): Boolean { elevation = e; return true }

    /** Recorded as given; Android's forced dark is a platform recoloring this build never applies. */
    fun setForceDarkAllowed(allow: Boolean): Boolean { forceDark = allow; return true }
    fun isForceDarkAllowed(): Boolean = forceDark

    fun setUseCompositingLayer(forceToLayer: Boolean, paint: Paint?): Boolean {
        layer = forceToLayer; layerPaint = paint; return true
    }

    fun hasIdentityMatrix(): Boolean = translationX == 0f && translationY == 0f && scaleX == 1f && scaleY == 1f && rotationZ == 0f

    fun beginRecording(width: Int, height: Int): Canvas {
        check(recorder == null) { "Recording currently in progress - missing #endRecording() call?" }
        val r = PictureRecorder()
        recorder = r
        return Canvas(r, width, height)
    }

    fun beginRecording(): Canvas = beginRecording(width, height)

    fun endRecording() {
        val r = recorder ?: throw IllegalStateException("No recording in progress, forgot to call #beginRecording()?")
        list = r.finishRecordingAsPicture()
        recorder = null
    }

    fun hasDisplayList(): Boolean = list != null

    fun discardDisplayList() { list = null }

    internal fun drawInto(canvas: Canvas) {
        val pic = list ?: return
        if (alpha <= 0f) return
        val sk = canvas.sk
        val count = sk.save()
        sk.translate(left + translationX, top + translationY)
        if (scaleX != 1f || scaleY != 1f || rotationZ != 0f) {
            sk.translate(pivotX, pivotY)
            if (rotationZ != 0f) sk.rotate(rotationZ)
            if (scaleX != 1f || scaleY != 1f) sk.scale(scaleX, scaleY)
            sk.translate(-pivotX, -pivotY)
        }
        if (clipToBounds) sk.clipRect(org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()), org.jetbrains.skia.ClipMode.INTERSECT, false)
        if (alpha < 1f || layer) {
            val paint = (layerPaint?.skPaint()?.makeClone() ?: org.jetbrains.skia.Paint())
            paint.alpha = (paint.alpha * alpha.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
            canvas.playPicture(pic, paint)
        } else {
            canvas.playPicture(pic, null)
        }
        sk.restoreToCount(count)
    }
}
