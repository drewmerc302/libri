package droid

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.DroidContext
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.RenderNode
import android.os.SystemClock
import android.view.Choreographer
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.ViewRootImpl
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import platform.CoreFoundation.CFRunLoopRunInMode
import platform.CoreFoundation.kCFRunLoopDefaultMode

private val EXACTLY = View.MeasureSpec.EXACTLY
private fun spec(size: Int, mode: Int = EXACTLY) = View.MeasureSpec.makeMeasureSpec(size, mode)

private fun spin(seconds: Double) { CFRunLoopRunInMode(kCFRunLoopDefaultMode, seconds, false) }

/** A window of `w` x `h` holding `content`, laid out. */
private class Window(val context: Context, val w: Int, val h: Int, content: View) {
    val frame = FrameLayout(context)
    val root = ViewRootImpl(context, frame)
    private var nanos = 1_000_000_000L

    init {
        frame.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.attach()
        root.setSize(w, h)
        root.layoutIfNeeded()
    }

    /** Runs Choreographer frames, 16 ms apart. */
    fun frames(n: Int) { repeat(n) { nanos += 16_000_000L; Choreographer.getInstance().doFrame(nanos) } }

    fun draw(bitmap: android.graphics.Bitmap) { root.draw(Canvas(bitmap)) }
}

private fun motion(action: Int, x: Float, y: Float, down: Long, time: Long) = MotionEvent.obtain(down, time, action, x, y, 0)

/** A view that records the touch actions it sees. */
private open class Probe(context: Context, val consume: Boolean = true) : View(context) {
    val actions = ArrayList<Int>()
    var specW = 0
    var specH = 0
    var wantW = -1
    var wantH = -1

    override fun onTouchEvent(event: MotionEvent): Boolean { actions.add(event.actionMasked); return consume }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        specW = widthMeasureSpec; specH = heightMeasureSpec
        if (wantW >= 0 || wantH >= 0) setMeasuredDimension(if (wantW >= 0) wantW else getDefaultSize(0, widthMeasureSpec), if (wantH >= 0) wantH else getDefaultSize(0, heightMeasureSpec))
        else super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

private fun fixed(context: Context, w: Int, h: Int) = Probe(context).also { it.wantW = w; it.wantH = h }

class ViewsTest {
    private val context = DroidContext()

    // ------------------------------------------------------------------------------------------ LinearLayout

    @Test
    fun linearLayoutVerticalWeightsShareTheExcess() {
        val ll = LinearLayout(context).also { it.orientation = LinearLayout.VERTICAL }
        val fixedChild = fixed(context, 50, 100)
        val a = Probe(context); val b = Probe(context)
        ll.addView(fixedChild, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100))
        ll.addView(a, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ll.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 3f))
        ll.measure(spec(300), spec(600))
        ll.layout(0, 0, ll.measuredWidth, ll.measuredHeight)
        assertEquals(300, ll.measuredWidth); assertEquals(600, ll.measuredHeight)
        assertEquals(100, fixedChild.height)
        assertEquals(125, a.height)
        assertEquals(375, b.height)
        assertEquals(0, fixedChild.top); assertEquals(100, a.top); assertEquals(225, b.top)
        assertEquals(300, a.width)
    }

    @Test
    fun linearLayoutHorizontalMarginsPaddingAndGravity() {
        val ll = LinearLayout(context).also { it.orientation = LinearLayout.HORIZONTAL; it.setPadding(10, 20, 10, 20) }
        val a = fixed(context, 50, 40); val b = fixed(context, 30, 20)
        ll.addView(a, LinearLayout.LayoutParams(50, 40).also { it.setMargins(5, 5, 5, 5) })
        ll.addView(b, LinearLayout.LayoutParams(30, 20).also { it.gravity = Gravity.BOTTOM })
        ll.measure(spec(500), spec(200))
        ll.layout(0, 0, 500, 200)
        assertEquals(15, a.left); assertEquals(25, a.top)
        // b starts after a's right margin and sits at the bottom of the padded area.
        assertEquals(15 + 50 + 5, b.left)
        assertEquals(200 - 20 - 20, b.top)
    }

    @Test
    fun linearLayoutWrapContentSumsChildrenMarginsAndPadding() {
        val ll = LinearLayout(context).also { it.orientation = LinearLayout.VERTICAL; it.setPadding(4, 6, 8, 10) }
        ll.addView(fixed(context, 100, 30), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = 2 })
        ll.addView(fixed(context, 60, 50), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = 3 })
        ll.measure(spec(1000, View.MeasureSpec.AT_MOST), spec(1000, View.MeasureSpec.AT_MOST))
        assertEquals(100 + 4 + 8, ll.measuredWidth)
        assertEquals(30 + 2 + 50 + 3 + 6 + 10, ll.measuredHeight)
    }

    @Test
    fun linearLayoutGravityPlacesTheWholeStack() {
        val ll = LinearLayout(context).also { it.orientation = LinearLayout.VERTICAL; it.gravity = Gravity.CENTER }
        val a = fixed(context, 40, 40)
        ll.addView(a, LinearLayout.LayoutParams(40, 40))
        ll.measure(spec(200), spec(200))
        ll.layout(0, 0, 200, 200)
        assertEquals(80, a.left); assertEquals(80, a.top)
    }

    // ------------------------------------------------------------------------------------------- FrameLayout

    @Test
    fun frameLayoutGravityAndMargins() {
        val fl = FrameLayout(context)
        val center = fixed(context, 40, 20)
        val corner = fixed(context, 30, 30)
        fl.addView(center, FrameLayout.LayoutParams(40, 20, Gravity.CENTER))
        fl.addView(corner, FrameLayout.LayoutParams(30, 30, Gravity.BOTTOM or Gravity.RIGHT).also { it.setMargins(0, 0, 7, 9) })
        fl.measure(spec(200), spec(100))
        fl.layout(0, 0, 200, 100)
        assertEquals(80, center.left); assertEquals(40, center.top)
        assertEquals(200 - 7 - 30, corner.left); assertEquals(100 - 9 - 30, corner.top)
    }

    // -------------------------------------------------------------------------------------------- ScrollView

    @Test
    fun scrollViewMeasuresChildUnspecifiedAndClampsScroll() {
        val sv = ScrollView(context)
        val content = Probe(context).also { it.wantW = 400; it.wantH = 1000 }
        sv.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sv.measure(spec(400), spec(400))
        sv.layout(0, 0, 400, 400)
        assertEquals(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.getMode(content.specH))
        assertEquals(1000, content.height)
        sv.scrollTo(0, 5000)
        assertEquals(600, sv.scrollY)
        sv.scrollTo(0, -50)
        assertEquals(0, sv.scrollY)
        sv.scrollTo(0, 250)
        assertEquals(250, sv.scrollY)
    }

    @Test
    fun scrollViewWithShortContentDoesNotScroll() {
        val sv = ScrollView(context)
        sv.addView(fixed(context, 400, 100), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sv.measure(spec(400), spec(400))
        sv.layout(0, 0, 400, 400)
        sv.scrollTo(0, 80)
        assertEquals(0, sv.scrollY)
    }

    @Test
    fun scrollViewDragsAndFlings() {
        val sv = ScrollView(context)
        val content = Probe(context, consume = false).also { it.wantW = 400; it.wantH = 3000 }
        sv.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val win = Window(context, 400, 600, sv)
        val t0 = SystemClock.uptimeMillis()
        sv.dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN, 200f, 500f, t0, t0))
        var y = 500f
        for (i in 1..8) { y -= 40f; sv.dispatchTouchEvent(motion(MotionEvent.ACTION_MOVE, 200f, y, t0, t0 + i * 10L)) }
        val dragged = sv.scrollY
        assertTrue(dragged in 250..330, "drag moved the content by the finger's travel less the slop: $dragged")
        sv.dispatchTouchEvent(motion(MotionEvent.ACTION_UP, 200f, y, t0, t0 + 90L))
        for (i in 0 until 12) { spin(0.03); win.frames(2); win.draw(bitmap(400, 600)) }
        assertTrue(sv.scrollY > dragged, "the fling carried on after release: ${sv.scrollY} vs $dragged")
        assertTrue(sv.scrollY <= 2400)
    }

    // ----------------------------------------------------------------------------------------- touch dispatch

    private class Interceptor(context: Context) : FrameLayout(context) {
        val intercepts = ArrayList<Int>()
        val ownTouches = ArrayList<Int>()
        var startY = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            intercepts.add(ev.actionMasked)
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) startY = ev.y
            return ev.actionMasked == MotionEvent.ACTION_MOVE && abs(ev.y - startY) > 20f
        }

        override fun onTouchEvent(event: MotionEvent): Boolean { ownTouches.add(event.actionMasked); return true }
    }

    @Test
    fun parentInterceptsDragAfterSlopAndChildGetsCancel() {
        val parent = Interceptor(context)
        val child = Probe(context)
        parent.addView(child, FrameLayout.LayoutParams(200, 200))
        val win = Window(context, 200, 200, parent)
        val t = 1000L
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN, 100f, 100f, t, t))
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_MOVE, 100f, 110f, t, t + 10))
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_MOVE, 100f, 140f, t, t + 20))
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_MOVE, 100f, 150f, t, t + 30))
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_UP, 100f, 150f, t, t + 40))
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL), child.actions)
        assertTrue(parent.ownTouches.isNotEmpty() && parent.ownTouches.last() == MotionEvent.ACTION_UP, "the parent took the rest: ${parent.ownTouches}")
        win.frames(1)
    }

    private class Stubborn(context: Context) : Probe(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
            return super.onTouchEvent(event)
        }
    }

    @Test
    fun requestDisallowInterceptKeepsTheParentOut() {
        val parent = Interceptor(context)
        val child = Stubborn(context)
        parent.addView(child, FrameLayout.LayoutParams(200, 200))
        Window(context, 200, 200, parent)
        val t = 1000L
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN, 100f, 100f, t, t))
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_MOVE, 100f, 190f, t, t + 10))
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_UP, 100f, 190f, t, t + 20))
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), child.actions)
        assertEquals(listOf(MotionEvent.ACTION_DOWN), parent.intercepts, "the parent was asked on the press only")
        assertTrue(parent.ownTouches.isEmpty())
    }

    @Test
    fun touchOutsideAChildGoesToTheParent() {
        val parent = Interceptor(context)
        val child = Probe(context)
        parent.addView(child, FrameLayout.LayoutParams(50, 50))
        Window(context, 200, 200, parent)
        parent.dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN, 150f, 150f, 5, 5))
        assertTrue(child.actions.isEmpty())
        assertEquals(listOf(MotionEvent.ACTION_DOWN), parent.ownTouches)
    }

    @Test
    fun tapOnAClickableViewClicks() {
        val v = View(context).also { it.isClickable = true }
        var clicks = 0
        v.setOnClickListener { clicks++ }
        val fl = FrameLayout(context)
        fl.addView(v, FrameLayout.LayoutParams(100, 100))
        Window(context, 200, 200, fl)
        val t = SystemClock.uptimeMillis()
        fl.dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN, 50f, 50f, t, t))
        // A press inside a container waits the tap timeout (it may turn into a scroll) before it shows.
        assertTrue(!v.isPressed)
        spin(0.2)
        assertTrue(v.isPressed)
        fl.dispatchTouchEvent(motion(MotionEvent.ACTION_UP, 50f, 50f, t, t + 230))
        assertEquals(1, clicks)
        spin(0.2) // the pressed look lingers for the pressed-state duration
        assertTrue(!v.isPressed)
    }

    @Test
    fun movingOutOfTheViewCancelsTheClick() {
        val v = View(context).also { it.isClickable = true }
        var clicks = 0
        v.setOnClickListener { clicks++ }
        val fl = FrameLayout(context)
        fl.addView(v, FrameLayout.LayoutParams(100, 100))
        Window(context, 400, 400, fl)
        val t = SystemClock.uptimeMillis()
        fl.dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN, 50f, 50f, t, t))
        fl.dispatchTouchEvent(motion(MotionEvent.ACTION_MOVE, 300f, 300f, t, t + 10))
        fl.dispatchTouchEvent(motion(MotionEvent.ACTION_UP, 300f, 300f, t, t + 20))
        assertEquals(0, clicks)
    }

    @Test
    fun holdingPressedLongClicksAndThenDoesNotClick() {
        val v = View(context).also { it.isClickable = true; it.isLongClickable = true }
        var clicks = 0
        var longs = 0
        v.setOnClickListener { clicks++ }
        v.setOnLongClickListener { longs++; true }
        val fl = FrameLayout(context)
        fl.addView(v, FrameLayout.LayoutParams(100, 100))
        Window(context, 200, 200, fl)
        val t = SystemClock.uptimeMillis()
        fl.dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN, 50f, 50f, t, t))
        spin(0.8)
        assertEquals(1, longs)
        fl.dispatchTouchEvent(motion(MotionEvent.ACTION_UP, 50f, 50f, t, t + 800))
        assertEquals(0, clicks)
    }

    // ------------------------------------------------------------------------------------ velocity, gestures

    @Test
    fun velocityTrackerReadsASteadySwipe() {
        val tracker = VelocityTracker.obtain()
        for (i in 0..10) {
            val ev = motion(if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, 10f * i, 20f * i, 0, 10L * i)
            tracker.addMovement(ev)
        }
        tracker.computeCurrentVelocity(1000)
        // 10 px per 10 ms = 1000 px/s on x, 2000 px/s on y.
        assertTrue(abs(tracker.xVelocity - 1000f) < 60f, "x ${tracker.xVelocity}")
        assertTrue(abs(tracker.yVelocity - 2000f) < 120f, "y ${tracker.yVelocity}")
        tracker.computeCurrentVelocity(1000, 500f)
        assertEquals(500f, tracker.xVelocity)
        tracker.recycle()
    }

    private class Recorder : GestureDetector.SimpleOnGestureListener() {
        val log = ArrayList<String>()
        var flingX = 0f
        var scrollSum = 0f
        override fun onDown(e: MotionEvent): Boolean { log.add("down"); return true }
        override fun onSingleTapUp(e: MotionEvent): Boolean { log.add("tap"); return true }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean { log.add("scroll"); scrollSum += distanceX; return true }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean { log.add("fling"); flingX = velocityX; return true }
    }

    @Test
    fun gestureDetectorReportsATap() {
        val r = Recorder()
        val d = GestureDetector(context, r)
        val t = SystemClock.uptimeMillis()
        d.onTouchEvent(motion(MotionEvent.ACTION_DOWN, 50f, 50f, t, t))
        d.onTouchEvent(motion(MotionEvent.ACTION_UP, 51f, 50f, t, t + 40))
        assertEquals(listOf("down", "tap"), r.log)
    }

    @Test
    fun gestureDetectorReportsScrollThenFling() {
        val r = Recorder()
        val d = GestureDetector(context, r)
        val t = 5000L
        d.onTouchEvent(motion(MotionEvent.ACTION_DOWN, 300f, 50f, t, t))
        var x = 300f
        for (i in 1..8) { x -= 30f; d.onTouchEvent(motion(MotionEvent.ACTION_MOVE, x, 50f, t, t + 10L * i)) }
        d.onTouchEvent(motion(MotionEvent.ACTION_UP, x, 50f, t, t + 90))
        assertEquals("down", r.log.first())
        assertTrue(r.log.count { it == "scroll" } >= 7, r.log.toString())
        assertEquals("fling", r.log.last())
        assertTrue(r.scrollSum > 0f, "dragging left scrolls by a positive distance")
        assertTrue(r.flingX < -1000f, "fling velocity ${r.flingX}")
        assertTrue("tap" !in r.log)
    }

    // ---------------------------------------------------------------------------------------------- animation

    @Test
    fun valueAnimatorReachesItsEndValueAndFiresListenersInOrder() {
        val log = ArrayList<String>()
        val values = ArrayList<Float>()
        val a = ValueAnimator.ofFloat(0f, 100f)
        a.duration = 1000
        a.interpolator = android.view.animation.LinearInterpolator()
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationStart(animation: Animator) { log.add("start") }
            override fun onAnimationEnd(animation: Animator) { log.add("end") }
        })
        a.addUpdateListener { values.add(it.animatedValue as Float); log.add("update") }
        a.start()
        val c = Choreographer.getInstance()
        c.doFrame(10_000_000_000L)
        c.doFrame(10_500_000_000L)
        c.doFrame(11_000_000_000L)
        c.doFrame(11_016_000_000L)
        assertEquals("start", log.first())
        assertEquals("end", log.last())
        assertEquals(1, log.count { it == "end" })
        assertTrue(log.indexOf("update") in 1 until log.indexOf("end"))
        assertEquals(100f, a.animatedValue as Float)
        assertTrue(values.any { abs(it - 50f) < 1f }, "midpoint seen: $values")
        assertEquals(values.sorted(), values, "values only rise")
        assertTrue(!a.isRunning)
    }

    @Test
    fun valueAnimatorCancelFiresCancelThenEnd() {
        val log = ArrayList<String>()
        val a = ValueAnimator.ofInt(0, 10).also { it.duration = 500 }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) { log.add("cancel") }
            override fun onAnimationEnd(animation: Animator) { log.add("end") }
        })
        a.start()
        Choreographer.getInstance().doFrame(20_000_000_000L)
        a.cancel()
        assertEquals(listOf("cancel", "end"), log)
    }

    // ------------------------------------------------------------------------------------- redraw and render

    @Test
    fun invalidateReachesTheHostRedrawCounter() {
        val v = View(context)
        val win = Window(context, 100, 100, v)
        win.frames(2)
        val before = win.root.redrawCount
        win.frames(2)
        assertEquals(before, win.root.redrawCount, "nothing asked, nothing drawn")
        v.invalidate()
        win.frames(1)
        assertEquals(before + 1, win.root.redrawCount)
        v.requestLayout()
        win.frames(1)
        assertEquals(before + 2, win.root.redrawCount)
    }

    private fun tree(): View {
        val ll = LinearLayout(context).also { it.orientation = LinearLayout.HORIZONTAL; it.setBackground(ColorDrawable(Color.WHITE)) }
        ll.addView(View(context).also { it.setBackground(ColorDrawable(Color.RED)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        ll.addView(View(context).also { it.setBackground(ColorDrawable(Color.BLUE)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        return ll
    }

    @Test
    fun drawingAViewTreeIntoABitmapShowsItsBackgrounds() {
        val win = Window(context, 100, 60, tree())
        val bm = bitmap(100, 60)
        win.draw(bm)
        assertColor(Color.RED, bm.getPixel(20, 30))
        assertColor(Color.BLUE, bm.getPixel(80, 30))
    }

    @Test
    fun renderNodeRecordingOfAViewTreeMatchesTheDirectDraw() {
        val win = Window(context, 100, 60, tree())
        val direct = bitmap(100, 60)
        win.draw(direct)
        val node = RenderNode("tree")
        node.setPosition(0, 0, 100, 60)
        val rec = node.beginRecording(100, 60)
        win.root.draw(rec)
        node.endRecording()
        val replay = bitmap(100, 60)
        canvasOf(replay).drawRenderNode(node)
        val a = IntArray(6000); val b = IntArray(6000)
        direct.getPixels(a, 0, 100, 0, 0, 100, 60)
        replay.getPixels(b, 0, 100, 0, 0, 100, 60)
        for (i in a.indices) assertColor(a[i], b[i], 1, "pixel $i")
        assertColor(Color.RED, replay.getPixel(10, 10))
    }
}
