package libri.app.page

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import libri.app.kit.Style
import libri.app.kit.Tokens
import libri.app.kit.libri
import kotlin.math.abs

/**
 * Text selection over a page: a gray wash under the words and two house-shaped handles in the keys' color with the
 * look's outline and shadow; near the view's foot a handle turns over, above the words. Rectangles come from the engine
 * in the page's px; the layer only maps and draws them. Dragging a handle reports the finger; the screen asks the engine
 * for the new range.
 */
class SelectionLayer(context: Context, private val listener: Listener) : View(context) {
    private var rects = FloatArray(0)
    private var shown = false
    private var held = 0 // 0 none, 1 the start handle, 2 the end handle
    /** A dark page: the wash lightens the paper, else it darkens it. */
    private var darkPage = false
    /** The page's text color, for the handles' hard shadow; null for the interface's. */
    private var pageInk: Int? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wash = Path()
    private val row = Path()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER }
    /** The page's text area origin in the view, and view px per page px. */
    private var leftEdge = 0f
    private var topEdge = 0f
    private var scale = 1f
    /** How far a held handle's point sits from the finger, so the finger does not hide the letters. */
    private var grabDy = 0f
    /** Where a held handle is drawn while dragged (the finger moved by [grabDy]), not at its letter. */
    private var dragX = 0f
    private var dragY = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Handles only: the page draws its own wash (PicturePages), and the rectangles are in view px. */
    var washless = false

    /** The page's text area on the view, as TextPages draws it. */
    fun frame(left: Float, top: Float, scale: Float) {
        this.leftEdge = left
        this.topEdge = top
        this.scale = scale
        invalidate()
    }

    /** Whether the page is dark: the wash multiplies on a light page and screens on a dark one, keeping the letters. */
    fun pageDark(dark: Boolean, ink: Int? = null) {
        if (darkPage == dark && pageInk == ink) return
        darkPage = dark
        pageInk = ink
        invalidate()
    }

    /** The handles' hard shadow color: the page's text when known, else the interface's ink if it matches, else a plain one. */
    private fun inkColor(): Int {
        pageInk?.let { return it or (0xFF shl 24) }
        val pal = context.libri.palette
        return if (pal.dark == darkPage) pal.ink else if (darkPage) 0xFFE9E5DC.toInt() else 0xFF1C1B19.toInt()
    }

    /** The selection's bounds in view px, for the popup to stand by. */
    fun wordsBox(): FloatArray? {
        if (!shown) return null
        var t = Float.MAX_VALUE; var b = -Float.MAX_VALUE; var l = Float.MAX_VALUE; var r = -Float.MAX_VALUE
        for (i in 0 until rects.size / 4) {
            l = minOf(l, leftEdge + rects[i * 4] * scale); t = minOf(t, topEdge + rects[i * 4 + 1] * scale)
            r = maxOf(r, leftEdge + rects[i * 4 + 2] * scale); b = maxOf(b, topEdge + rects[i * 4 + 3] * scale)
        }
        return floatArrayOf(l, t, r, b)
    }

    /** Rectangles in the page's px, four numbers each, in reading order. */
    fun show(rects: FloatArray) {
        this.rects = rects
        shown = rects.size >= 4
        // A handle dragged past the other swaps ends: held follows the end under the finger, so the fixed end keeps its handle.
        if (held != 0 && shown) held = moving()
        invalidate()
    }

    /** The end nearer the finger (1 the start, 2 the end), lines weighing most. */
    private fun moving(): Int {
        fun far(p: FloatArray): Float = abs((p[1] + p[2]) / 2 - dragY) * 4 + abs(p[0] - dragX)
        return if (far(point(true)) <= far(point(false))) 1 else 2
    }

    fun clear() {
        shown = false
        held = 0
        rects = FloatArray(0)
        invalidate()
    }

    val active: Boolean get() = shown

    /** The start or end handle's point in view px: x, and the rectangle's top and bottom. */
    private fun point(start: Boolean): FloatArray {
        val i = if (start) 0 else rects.size - 4
        val x = leftEdge + (if (start) rects[i] else rects[i + 2]) * scale
        return floatArrayOf(x, topEdge + rects[i + 1] * scale, topEdge + rects[i + 3] * scale)
    }

    /** Whether handles of a line ending at `lineBottom` stand over the words, too near the view's foot to fit under. */
    fun handlesOver(lineBottom: Float): Boolean = lineBottom + Tokens.dpf(context, FLIP_ROOM) > height

    /** How far a handle and its touch area reach from the words, in px: the popup stands past it, never over a handle. */
    fun handleRoom(): Float = Tokens.dpf(context, (ROOF + BODY) / 2 + 2f + REACH)

    override fun onDraw(canvas: Canvas) {
        if (!shown) return
        val st = Style.of(context.libri.palette.dark)
        fill.color = if (darkPage) WASH_NIGHT else WASH_DAY
        fill.blendMode = if (darkPage) BlendMode.SCREEN else BlendMode.MULTIPLY
        hardShadow = st.shadowInk
        shadeK = st.shade
        shadowAngle = st.angle
        shadowDistance = st.distance
        // A faint outline when the look has none, or handles melt into paper of their own color.
        val pal = context.libri.palette
        val outlined = st.outline > 0f && st.outlineStrength > 0f
        edgeWidth = (if (outlined) maxOf(st.outline, 1f) else 1f) * resources.displayMetrics.density
        edgeColor = ((((if (outlined) st.outlineStrength else KEYS_EDGE) * 255).toInt().coerceIn(0, 255)) shl 24) or (pal.ink and 0xFFFFFF)
        if (!washless) drawRects(canvas)
        drawHandle(canvas, aimed(true))
        drawHandle(canvas, aimed(false))
    }

    /** Where a handle is drawn: a held one glides with the finger while the words follow a letter at a time. */
    private fun aimed(start: Boolean): FloatArray {
        val p = point(start)
        if (held != (if (start) 1 else 2)) return p
        val half = (p[2] - p[1]) / 2
        return floatArrayOf(dragX, dragY - half, dragY + half)
    }

    /** The rectangles as one shape on whole pixels, so rows share edges with no seam and no pixel is washed twice. */
    private fun drawRects(canvas: Canvas) {
        fun px(v: Float) = Math.round(v).toFloat()
        wash.reset()
        for (i in 0 until rects.size / 4) {
            val t = px(topEdge + rects[i * 4 + 1] * scale)
            val b = px(topEdge + rects[i * 4 + 3] * scale)
            row.reset()
            row.addRect(px(leftEdge + rects[i * 4] * scale), t, px(leftEdge + rects[i * 4 + 2] * scale), b, Path.Direction.CW)
            wash.op(row, Path.Op.UNION)
        }
        canvas.drawPath(wash, fill)
    }

    /** The style's handle shadow and outline at the last draw. */
    private var hardShadow = false
    private var shadeK = 1f
    private var shadowAngle = 45f
    private var shadowDistance = 1f
    private var edgeWidth = 0f
    private var edgeColor = 0

    /** One handle: a house with a 45-degree gable, its point at the foot of the end's letter; flipped near the view's foot. */
    private fun drawHandle(canvas: Canvas, p: FloatArray) {
        val night = darkPage
        val flipped = handlesOver(p[2])
        val w = Tokens.dpf(context, HALF_W)
        val roof = Tokens.dpf(context, ROOF)
        val h = Tokens.dpf(context, ROOF + BODY)
        if (shapeFor != w) {
            shapeFor = w
            housePath.reset()
            housePath.moveTo(0f, 0f); housePath.lineTo(w, roof); housePath.lineTo(w, h); housePath.lineTo(-w, h); housePath.lineTo(-w, roof); housePath.close()
            val round = CornerPathEffect(Tokens.dpf(context, 1.3f))
            shadowPaint.pathEffect = round; plainPaint.pathEffect = round; hardPaint.pathEffect = round; edgePaint.pathEffect = round
        }
        // The shadow falls down the page either way: a flipped handle is drawn upside down, so its shadow is cast up.
        val drop = Tokens.dpf(context, SHADOW_DROP)
        if (shadowFlipped != flipped || shadowNight != night) {
            shadowFlipped = flipped
            shadowNight = night
            shadowPaint.setShadowLayer(Tokens.dpf(context, SHADOW_BLUR), 0f, if (flipped) -drop else drop, if (night) 0xE6000000.toInt() else 0x9E2A2622.toInt())
        }
        val baseY = if (flipped) p[1] else p[2]
        val face = context.libri.palette.surface
        if (hardShadow) {
            // The style's hard shadow: the house again in the text color, offset.
            val a = Math.toRadians(shadowAngle.toDouble())
            val d = Tokens.dpf(context, HARD_DROP) * shadowDistance
            hardPaint.color = ((shadeK.coerceIn(0f, 1f) * 255).toInt() shl 24) or (inkColor() and 0xFFFFFF)
            if (d > 0f) drawHouse(canvas, p[0] + (Math.cos(a) * d).toFloat(), baseY + (Math.sin(a) * d).toFloat(), flipped, hardPaint)
            plainPaint.color = face
            drawHouse(canvas, p[0], baseY, flipped, plainPaint)
        } else {
            shadowPaint.color = face
            drawHouse(canvas, p[0], baseY, flipped, shadowPaint)
        }
        if (edgeWidth > 0f) {
            edgePaint.strokeWidth = edgeWidth
            edgePaint.color = edgeColor
            drawHouse(canvas, p[0], baseY, flipped, edgePaint)
        }
    }

    private fun drawHouse(canvas: Canvas, x: Float, y: Float, flipped: Boolean, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        if (flipped) canvas.scale(1f, -1f)
        canvas.drawPath(housePath, paint)
        canvas.restore()
    }
    private val plainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }

    private val housePath = Path()
    private var shapeFor = -1f
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shadowFlipped: Boolean? = null
    private var shadowNight: Boolean? = null

    /** Which handle a touch at (x, y) takes, 0 for none; the nearer when both are in reach (a short word). */
    private fun handleAt(x: Float, y: Float): Int {
        if (!shown) return 0
        val reach = Tokens.dpf(context, REACH)
        var best = 0
        var bestDistance = Float.MAX_VALUE
        for ((n, start) in listOf(1 to true, 2 to false)) {
            val p = point(start)
            val middle = Tokens.dpf(context, (ROOF + BODY) / 2 + 2f)
            val cy = if (handlesOver(p[2])) p[1] - middle else p[2] + middle
            val dx = abs(x - p[0])
            val dy = abs(y - cy)
            if (dx < reach && dy < reach && dx + dy < bestDistance) { best = n; bestDistance = dx + dy }
        }
        return best
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = handleAt(event.x, event.y)
                if (held == 0) return false // not on a handle: the page takes the touch (a tap there ends the selection)
                val p = point(held == 1)
                grabDy = (p[1] + p[2]) / 2 - event.y
                dragX = p[0]
                dragY = (p[1] + p[2]) / 2
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (held != 0) {
                dragX = event.x
                dragY = event.y + grabDy
                invalidate()
                listener.onHandle(held == 1, dragX, dragY)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held != 0) {
                held = 0
                invalidate()
                listener.onSettled()
            }
        }
        return held != 0
    }

    companion object {
        /** The house: half its width, the roof's height and the walls', in dp (24 by 38.4 in all). */
        const val HALF_W = 12f
        const val ROOF = 12f
        const val BODY = 26.4f
        /** The drop shadow's blur and fall, in dp. */
        const val SHADOW_BLUR = 7f
        const val SHADOW_DROP = 4.5f
        /** The hard shadow's fall at the style's full distance, in dp. */
        const val HARD_DROP = 3.5f
        /** The faint outline's strength when the style has none. */
        const val KEYS_EDGE = 0.45f
        /** Touch reach from a handle's middle, in dp. */
        const val REACH = 29f
        /** Within this many dp of the view's foot, handles turn over. */
        const val FLIP_ROOM = 46f
        /** The wash: multiplied with a light page, screened with a dark one. */
        const val WASH_DAY = 0xFFD2D2D2.toInt()
        const val WASH_NIGHT = 0xFF484848.toInt()
    }

    interface Listener {
        /** A handle was dragged to a point; `start` says which handle. */
        fun onHandle(start: Boolean, x: Float, y: Float)

        fun onSettled()
    }
}
