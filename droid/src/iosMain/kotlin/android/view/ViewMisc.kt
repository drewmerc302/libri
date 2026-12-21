package android.view

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.widget.FrameLayout

// ------------------------------------------------------------------------------------------- ViewOutlineProvider

abstract class ViewOutlineProvider {
    abstract fun getOutline(view: View, outline: Outline)

    companion object {
        /** The outline of the view's background (a round rect of its size; the alpha is not drawn here). */
        val BACKGROUND: ViewOutlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRect(0, 0, view.width, view.height)
                if (view.background == null) outline.setEmpty()
            }
        }
        val BOUNDS: ViewOutlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) { outline.setRect(0, 0, view.width, view.height) }
        }
        val PADDED_BOUNDS: ViewOutlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRect(view.paddingLeft, view.paddingTop, view.width - view.paddingRight, view.height - view.paddingBottom)
            }
        }
    }
}

// ----------------------------------------------------------------------------------------- ViewPropertyAnimator

/**
 * `view.animate()`: properties of one view tweened together; the tween starts on the next frame unless [start] is called
 * (it is the same either way). Asking for a property that is already moving cancels that tween only.
 */
class ViewPropertyAnimator internal constructor(private val view: View) {
    private enum class Prop { ALPHA, TRANSLATION_X, TRANSLATION_Y, SCALE_X, SCALE_Y, ROTATION, X, Y }
    private class Tween(val prop: Prop, var from: Float, val delta: Float)
    private class Bundle(val animator: ValueAnimator, val tweens: MutableList<Tween>)

    private var durationMs = -1L
    private var startDelayMs = 0L
    private var interpolatorValue: TimeInterpolator? = null
    private var interpolatorSet = false
    private var listener: Animator.AnimatorListener? = null
    private var updateListener: ValueAnimator.AnimatorUpdateListener? = null
    private var startAction: Runnable? = null
    private var endAction: Runnable? = null
    private var layer = false
    private val pending = ArrayList<Pair<Prop, Float>>() // property and the end value asked for
    private val running = ArrayList<Bundle>()
    private var scheduled = false
    private val starter = Choreographer.FrameCallback { scheduled = false; startPending() }

    fun setDuration(duration: Long): ViewPropertyAnimator { require(duration >= 0) { "Animators cannot have negative duration: $duration" }; durationMs = duration; return this }
    fun getDuration(): Long = if (durationMs >= 0) durationMs else 300L
    fun setStartDelay(delay: Long): ViewPropertyAnimator { startDelayMs = delay; return this }
    fun getStartDelay(): Long = startDelayMs
    fun setInterpolator(i: TimeInterpolator?): ViewPropertyAnimator { interpolatorValue = i; interpolatorSet = true; return this }
    fun getInterpolator(): TimeInterpolator? = interpolatorValue
    fun setListener(l: Animator.AnimatorListener?): ViewPropertyAnimator { listener = l; return this }
    fun setUpdateListener(l: ValueAnimator.AnimatorUpdateListener?): ViewPropertyAnimator { updateListener = l; return this }
    fun withLayer(): ViewPropertyAnimator { layer = true; return this }
    fun withStartAction(r: Runnable?): ViewPropertyAnimator { startAction = r; return this }
    fun withEndAction(r: Runnable?): ViewPropertyAnimator { endAction = r; return this }

    fun alpha(v: Float) = add(Prop.ALPHA, v)
    fun alphaBy(v: Float) = add(Prop.ALPHA, view.alpha + v)
    fun translationX(v: Float) = add(Prop.TRANSLATION_X, v)
    fun translationXBy(v: Float) = add(Prop.TRANSLATION_X, view.translationX + v)
    fun translationY(v: Float) = add(Prop.TRANSLATION_Y, v)
    fun translationYBy(v: Float) = add(Prop.TRANSLATION_Y, view.translationY + v)
    fun scaleX(v: Float) = add(Prop.SCALE_X, v)
    fun scaleY(v: Float) = add(Prop.SCALE_Y, v)
    fun rotation(v: Float) = add(Prop.ROTATION, v)
    fun x(v: Float) = add(Prop.X, v)
    fun y(v: Float) = add(Prop.Y, v)

    private fun add(p: Prop, end: Float): ViewPropertyAnimator {
        pending.removeAll { it.first == p }
        pending.add(p to end)
        if (!scheduled) { scheduled = true; Choreographer.getInstance().postFrameCallback(starter) }
        return this
    }

    fun start() {
        if (scheduled) { Choreographer.getInstance().removeFrameCallback(starter); scheduled = false }
        startPending()
    }

    fun cancel() {
        if (scheduled) { Choreographer.getInstance().removeFrameCallback(starter); scheduled = false }
        pending.clear()
        for (b in ArrayList(running)) b.animator.cancel()
    }

    private fun current(p: Prop): Float = when (p) {
        Prop.ALPHA -> view.alpha; Prop.TRANSLATION_X -> view.translationX; Prop.TRANSLATION_Y -> view.translationY
        Prop.SCALE_X -> view.scaleX; Prop.SCALE_Y -> view.scaleY; Prop.ROTATION -> view.rotation
        Prop.X -> view.x; Prop.Y -> view.y
    }

    private fun set(p: Prop, v: Float) {
        when (p) {
            Prop.ALPHA -> view.alpha = v; Prop.TRANSLATION_X -> view.translationX = v; Prop.TRANSLATION_Y -> view.translationY = v
            Prop.SCALE_X -> view.scaleX = v; Prop.SCALE_Y -> view.scaleY = v; Prop.ROTATION -> view.rotation = v
            Prop.X -> view.setX(v); Prop.Y -> view.setY(v)
        }
    }

    private fun startPending() {
        if (pending.isEmpty()) return
        val asked = ArrayList(pending)
        pending.clear()
        // The same property in an older tween stops there; a tween left with nothing is canceled (its end action runs).
        for (b in ArrayList(running)) {
            b.tweens.removeAll { t -> asked.any { it.first == t.prop } }
            if (b.tweens.isEmpty()) b.animator.cancel()
        }
        val tweens = ArrayList<Tween>()
        for ((p, end) in asked) { val from = current(p); tweens.add(Tween(p, from, end - from)) }
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = getDuration()
        a.startDelay = startDelayMs
        if (interpolatorSet) a.interpolator = interpolatorValue
        val bundle = Bundle(a, tweens)
        val l = listener
        val upd = updateListener
        val sa = startAction
        val ea = endAction
        val hadLayer = layer
        val oldLayer = view.layerType
        startAction = null
        endAction = null
        layer = false
        a.addUpdateListener {
            val f = it.animatedValue as Float
            for (t in bundle.tweens) set(t.prop, t.from + t.delta * f)
            upd?.onAnimationUpdate(it)
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationStart(animation: Animator) {
                if (hadLayer) view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                sa?.run()
                l?.onAnimationStart(animation)
            }
            override fun onAnimationCancel(animation: Animator) { l?.onAnimationCancel(animation) }
            override fun onAnimationRepeat(animation: Animator) { l?.onAnimationRepeat(animation) }
            override fun onAnimationEnd(animation: Animator) {
                running.remove(bundle)
                if (hadLayer) view.setLayerType(oldLayer, null)
                l?.onAnimationEnd(animation)
                ea?.run()
            }
        })
        running.add(bundle)
        a.start()
    }
}

// ----------------------------------------------------------------------------------------------------- PixelCopy

/** A picture of a window or a view: the view tree drawn again into the bitmap (there is no compositor to read from). */
object PixelCopy {
    const val SUCCESS = 0
    const val ERROR_UNKNOWN = 1
    const val ERROR_TIMEOUT = 2
    const val ERROR_SOURCE_NO_DATA = 3
    const val ERROR_SOURCE_INVALID = 4
    const val ERROR_DESTINATION_INVALID = 5

    fun interface OnPixelCopyFinishedListener { fun onPixelCopyFinished(copyResult: Int) }

    fun request(source: Window, dest: Bitmap, listener: OnPixelCopyFinishedListener, listenerThread: Handler) =
        copy(source.decorView, null, dest, listener, listenerThread)

    fun request(source: Window, srcRect: android.graphics.Rect?, dest: Bitmap, listener: OnPixelCopyFinishedListener, listenerThread: Handler) =
        copy(source.decorView, srcRect, dest, listener, listenerThread)

    fun request(source: View, dest: Bitmap, listener: OnPixelCopyFinishedListener, listenerThread: Handler) =
        copy(source, null, dest, listener, listenerThread)

    private fun copy(view: View, src: android.graphics.Rect?, dest: Bitmap, listener: OnPixelCopyFinishedListener, handler: Handler) {
        if (!dest.isMutable) throw IllegalArgumentException("Bitmap is not mutable")
        val result = if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) ERROR_SOURCE_INVALID else {
            val c = Canvas(dest)
            dest.eraseColor(0)
            val s = src ?: android.graphics.Rect(0, 0, view.width, view.height)
            c.save()
            // Stretched to the bitmap when the sizes differ, as Android scales the copy.
            c.scale(dest.width.toFloat() / s.width(), dest.height.toFloat() / s.height())
            c.translate(-s.left.toFloat(), -s.top.toFloat())
            view.drawRoot(c)
            c.restore()
            SUCCESS
        }
        handler.post { listener.onPixelCopyFinished(result) }
    }
}

// ----------------------------------------------------------------------------------------------- Window and decor

interface WindowManager {
    class LayoutParams() : ViewGroup.LayoutParams(-1, -1) {
        var x = 0
        var y = 0
        var flags = 0
        var gravity = 0
        var softInputMode = 0
        var type = 0
        var format = 0
        var alpha = 1f
        var dimAmount = 1f
        var screenBrightness = BRIGHTNESS_OVERRIDE_NONE
        var windowAnimations = 0
        var layoutInDisplayCutoutMode = 0
        var token: Any? = null

        constructor(w: Int, h: Int, type: Int, flags: Int, format: Int) : this() { width = w; height = h; this.type = type; this.flags = flags; this.format = format }

        companion object {
            const val FLAG_KEEP_SCREEN_ON = 0x80
            const val FLAG_FULLSCREEN = 0x400
            const val FLAG_LAYOUT_IN_SCREEN = 0x100
            const val FLAG_LAYOUT_NO_LIMITS = 0x200
            const val FLAG_NOT_FOCUSABLE = 0x8
            const val FLAG_NOT_TOUCHABLE = 0x10
            const val FLAG_NOT_TOUCH_MODAL = 0x20
            const val FLAG_SECURE = 0x2000
            const val FLAG_DIM_BEHIND = 0x2
            const val FLAG_TRANSLUCENT_STATUS = 0x04000000
            const val FLAG_TRANSLUCENT_NAVIGATION = 0x08000000
            const val FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS = Int.MIN_VALUE
            const val FLAG_SHOW_WHEN_LOCKED = 0x00080000
            const val SOFT_INPUT_ADJUST_RESIZE = 0x10
            const val SOFT_INPUT_ADJUST_PAN = 0x20
            const val SOFT_INPUT_ADJUST_NOTHING = 0x30
            const val SOFT_INPUT_ADJUST_UNSPECIFIED = 0x00
            const val SOFT_INPUT_STATE_HIDDEN = 0x02
            const val SOFT_INPUT_STATE_ALWAYS_HIDDEN = 0x03
            const val SOFT_INPUT_STATE_VISIBLE = 0x04
            const val BRIGHTNESS_OVERRIDE_NONE = -1.0f
            const val BRIGHTNESS_OVERRIDE_OFF = 0.0f
            const val BRIGHTNESS_OVERRIDE_FULL = 1.0f
            const val TYPE_APPLICATION = 2
            const val TYPE_APPLICATION_PANEL = 1000
            const val LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT = 0
            const val LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES = 1
            const val LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER = 2
            const val LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS = 3
        }
    }

    fun addView(view: View, params: ViewGroup.LayoutParams)
    fun updateViewLayout(view: View, params: ViewGroup.LayoutParams)
    fun removeView(view: View)
}

/** The window the activity shows its views in: one decor view, sized by the host to the screen. */
open class Window internal constructor(val context: Context) {
    interface Callback {
        fun dispatchKeyEvent(event: KeyEvent): Boolean
        fun dispatchTouchEvent(event: MotionEvent): Boolean
        fun onWindowFocusChanged(hasFocus: Boolean)
    }

    private val decor = DecorView(context, this)
    internal val viewRoot: ViewRootImpl by lazy { ViewRootImpl(context, decor) }
    private var attrs = WindowManager.LayoutParams()
    private var callbackValue: Callback? = null
    private val controller = WindowInsetsController()
    private var fits = true

    val decorView: ViewGroup get() = decor
    fun getDecorView(): ViewGroup = decor
    fun peekDecorView(): View? = decor
    val insetsController: WindowInsetsController? get() = controller
    fun getInsetsController(): WindowInsetsController? = controller

    var attributes: WindowManager.LayoutParams
        get() = attrs
        set(value) { attrs = value }
    fun getAttributes(): WindowManager.LayoutParams = attrs
    fun setAttributes(a: WindowManager.LayoutParams) { attrs = a; decor.windowAttributesChanged() }
    fun addFlags(flags: Int) { attrs.flags = attrs.flags or flags; decor.windowAttributesChanged() }
    fun clearFlags(flags: Int) { attrs.flags = attrs.flags and flags.inv(); decor.windowAttributesChanged() }
    fun setFlags(flags: Int, mask: Int) { attrs.flags = (attrs.flags and mask.inv()) or (flags and mask); decor.windowAttributesChanged() }
    fun setSoftInputMode(mode: Int) { attrs.softInputMode = mode }
    fun getSoftInputMode(): Int = attrs.softInputMode
    fun setLayout(width: Int, height: Int) { attrs.width = width; attrs.height = height }
    fun setFormat(format: Int) { attrs.format = format }
    fun setGravity(gravity: Int) { attrs.gravity = gravity }
    fun setWindowAnimations(resId: Int) { attrs.windowAnimations = resId }
    fun setDimAmount(a: Float) { attrs.dimAmount = a }
    fun requestFeature(featureId: Int): Boolean = true
    fun setTitle(title: CharSequence?) {}
    fun setBackgroundDrawable(d: Drawable?) { decor.background = d }
    fun setBackgroundDrawableResource(id: Int) {}

    var statusBarColor: Int = 0
    var navigationBarColor: Int = 0
    var navigationBarDividerColor: Int = 0
    var isStatusBarContrastEnforced: Boolean = true
    var isNavigationBarContrastEnforced: Boolean = true
    fun setStatusBarColor(c: Int) { statusBarColor = c }
    fun getStatusBarColor(): Int = statusBarColor
    fun setNavigationBarColor(c: Int) { navigationBarColor = c }
    fun getNavigationBarColor(): Int = navigationBarColor
    fun setNavigationBarDividerColor(c: Int) { navigationBarDividerColor = c }
    fun isStatusBarContrastEnforced(): Boolean = isStatusBarContrastEnforced
    fun setStatusBarContrastEnforced(on: Boolean) { isStatusBarContrastEnforced = on }
    fun isNavigationBarContrastEnforced(): Boolean = isNavigationBarContrastEnforced
    fun setNavigationBarContrastEnforced(on: Boolean) { isNavigationBarContrastEnforced = on }

    fun setDecorFitsSystemWindows(decorFitsSystemWindows: Boolean) { fits = decorFitsSystemWindows; decor.fitsSystemWindows(decorFitsSystemWindows) }
    fun decorFitsSystemWindows(): Boolean = fits

    fun setCallback(cb: Callback?) { callbackValue = cb }

    /** Told each frame's times (FrameMetrics) on its handler's thread, with the frames dropped since its last call. */
    fun interface OnFrameMetricsAvailableListener {
        fun onFrameMetricsAvailable(window: Window, frameMetrics: FrameMetrics, dropCountSinceLastInvocation: Int)
    }

    private val frameListeners = ArrayList<Pair<OnFrameMetricsAvailableListener, android.os.Handler>>()

    fun addOnFrameMetricsAvailableListener(listener: OnFrameMetricsAvailableListener, handler: android.os.Handler) {
        synchronized(frameListeners) { frameListeners += listener to handler }
    }

    fun removeOnFrameMetricsAvailableListener(listener: OnFrameMetricsAvailableListener) {
        synchronized(frameListeners) { frameListeners.removeAll { it.first === listener } }
    }

    /** A frame drawn from `start` to `end` (uptime clock, ns); `first` for the window's first. Main thread. */
    internal fun frameDrawn(start: Long, end: Long, first: Boolean) {
        val listeners = synchronized(frameListeners) { if (frameListeners.isEmpty()) return; frameListeners.toList() }
        val hz = Display.main.refreshRate.takeIf { it > 0f } ?: 60f
        val metrics = FrameMetrics(start, end - start, (1_000_000_000L / hz).toLong(), first)
        for ((l, h) in listeners) h.post { l.onFrameMetricsAvailable(this, metrics, 0) }
    }
    fun getCallback(): Callback? = callbackValue

    open fun setContentView(view: View) { setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
    open fun setContentView(view: View, params: ViewGroup.LayoutParams) { decor.setContent(view, params) }
    open fun addContentView(view: View, params: ViewGroup.LayoutParams) { decor.addContent(view, params) }
    fun findViewById(id: Int): View? = decor.findViewById(id)
    fun <T : View> requireViewById(id: Int): T { @Suppress("UNCHECKED_CAST") return decor.findViewById(id) as T }

    companion object {
        const val FEATURE_NO_TITLE = 1
        const val FEATURE_ACTION_BAR = 8
        const val ID_ANDROID_CONTENT = 0x01020002
    }
}

/** The window's top view: a frame for the content, padded by the system bars when the window asks to fit them. */
internal class DecorView(context: Context, private val window: Window) : FrameLayout(context) {
    internal fun frameDrawn(start: Long, end: Long, first: Boolean) = window.frameDrawn(start, end, first)

    private var content: View? = null
    private var fit = true
    private var lastInsets: WindowInsets = WindowInsets.CONSUMED

    init {
        setBackground(ColorDrawable(0))
    }

    fun setContent(view: View, params: ViewGroup.LayoutParams) {
        content?.let { removeView(it) }
        content = view
        addView(view, 0, params)
    }

    fun addContent(view: View, params: ViewGroup.LayoutParams) { addView(view, params) }

    fun fitsSystemWindows(on: Boolean) { fit = on; applyFit() }
    fun windowAttributesChanged() { setKeepScreenOn((window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0) }

    private fun applyFit() {
        val i = if (fit) lastInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()) else android.graphics.Insets.NONE
        if (i.left != paddingLeft || i.top != paddingTop || i.right != paddingRight || i.bottom != paddingBottom) setPadding(i.left, i.top, i.right, i.bottom)
    }

    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
        lastInsets = insets
        applyFit()
        // With the decor taking the bars as padding, what is passed on is what is left.
        val passed = if (fit) insets.inset(paddingLeft, paddingTop, paddingRight, paddingBottom) else insets
        return super.dispatchApplyWindowInsets(passed)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val cb = window.getCallback()
        return if (cb != null) cb.dispatchKeyEvent(event) else super.dispatchKeyEvent(event)
    }

    fun superDispatchKeyEvent(event: KeyEvent): Boolean = super.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val cb = window.getCallback()
        return if (cb != null) cb.dispatchTouchEvent(event) else super.dispatchTouchEvent(event)
    }

    fun superDispatchTouchEvent(event: MotionEvent): Boolean = super.dispatchTouchEvent(event)

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        window.getCallback()?.onWindowFocusChanged(hasWindowFocus)
    }
}
