package libri.droid.host

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewRootImpl
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIAccessibilityAnnouncementNotification
import platform.UIKit.UIAccessibilityConvertFrameToScreenCoordinates
import platform.UIKit.UIAccessibilityLayoutChangedNotification
import platform.UIKit.UIAccessibilityPostNotification
import platform.UIKit.UIAccessibilityScreenChangedNotification
import platform.UIKit.UIAccessibilityScrollDirectionDown
import platform.UIKit.UIAccessibilityScrollDirectionLeft
import platform.UIKit.UIAccessibilityScrollDirectionNext
import platform.UIKit.UIAccessibilityScrollDirectionPrevious
import platform.UIKit.UIAccessibilityScrollDirectionRight
import platform.UIKit.UIAccessibilityScrollDirectionUp
import platform.UIKit.UIGestureRecognizerStateEnded
import platform.UIKit.UIRectEdgeLeft
import platform.UIKit.UIScreen
import platform.UIKit.UIScreenEdgePanGestureRecognizer
import platform.UIKit.isAccessibilityElement
import platform.UIKit.setAccessibilityElements
import platform.UIKit.setAccessibilityElementsBlock
import platform.darwin.NSObject

/**
 * Makes the droid view tree readable and operable by VoiceOver: builds the accessibility elements of a window's views
 * (and of their providers' virtual items) as [A11yElement]s inside the host [A11yRootView], keeps them current as the
 * tree changes (debounced), turns droid's accessibility events into UIKit notifications, and carries VoiceOver's actions
 * (activate, increment, scroll, custom actions, escape) to the views as Android accessibility actions.
 * Main thread only.
 */
internal class A11yBridge(val root: ViewRootImpl, val activity: Activity?, val container: A11yRootView) : AccessibilityManager.Sink {
    private val manager = AccessibilityManager.shared()
    private val tree = A11yTree()
    private val cache = HashMap<A11yKey, A11yElement>()
    private var list: List<Any> = emptyList()
    private var signature: List<String> = emptyList()
    private var dirty = true
    private var baselined = false
    private var scheduled = false
    private var started = false
    private var screenChange: String? = null
    private var screenChanged = false
    private var panes = HashSet<View>()
    private val liveText = HashMap<View, String?>()
    private val handler = Handler(Looper.getMainLooper())
    private val flushTask = Runnable { scheduled = false; flush() }
    private val stateListener = AccessibilityManager.AccessibilityStateChangeListener { if (it) invalidate() }
    private var edge: EdgeBack? = null

    /** How a UIKit accessibility notification is posted: tests capture them here. */
    var poster: (UInt, Any?) -> Unit = { name, argument -> UIAccessibilityPostNotification(name, argument) }

    /** What "back" does: the same key path as Escape. Tests replace it. */
    var backAction: () -> Boolean = { dispatchBack() }

    fun start() {
        if (started) return
        started = true
        container.bridge = this
        container.isAccessibilityElement = false
        container.setAccessibilityElementsBlock { elements() }
        manager.addSink(this)
        manager.addAccessibilityStateChangeListener(stateListener)
        edge = EdgeBack(this).also { it.attach(container) }
        invalidate()
    }

    fun stop() {
        if (!started) return
        started = false
        manager.removeSink(this)
        manager.removeAccessibilityStateChangeListener(stateListener)
        handler.removeCallbacks(flushTask)
        scheduled = false
        edge?.detach(container)
        edge = null
        container.setAccessibilityElementsBlock(null)
        container.setAccessibilityElements(null)
        container.bridge = null
    }

    /** The elements VoiceOver walks, in reading order; rebuilt when the tree changed since the last ask. */
    fun elements(): List<Any> {
        val now = SystemClock.uptimeMillis()
        // Changes are only reported while a screen reader runs; asked by other tools (or just started), the tree is read again when it is old.
        if (dirty || now - builtAt > STALE_MS) rebuild(announce = false)
        return list
    }

    /** The tree may have changed: the elements are rebuilt at the next ask or flush, and VoiceOver is told shortly. */
    fun invalidate() {
        dirty = true
        tree.generation++
        if (!started || scheduled || !manager.isEnabled()) return
        scheduled = true
        handler.postDelayed(flushTask, DEBOUNCE_MS)
    }

    /** The host drew a frame: anything on screen may have moved or changed. */
    fun redrawn() { if (started && manager.isEnabled()) invalidate() }

    /** Rebuilds now and tells VoiceOver what changed (what the debounce timer does). */
    fun flush() {
        if (!manager.isEnabled()) { dirty = true; return }
        val before = signature
        rebuild(announce = true)
        val title = screenChange
        val screen = screenChanged
        screenChange = null
        screenChanged = false
        if (screen) poster(UIAccessibilityScreenChangedNotification, title)
        else if (signature != before) poster(UIAccessibilityLayoutChangedNotification, null)
    }

    private var builtAt = 0L

    private fun rebuild(announce: Boolean) {
        dirty = false
        builtAt = SystemClock.uptimeMillis()
        tree.build(root.decorView)
        val out = ArrayList<Any>(tree.nodes.size)
        val live = HashSet<A11yKey>()
        for (n in tree.nodes) {
            live.add(n.key)
            val field = n.view as? android.widget.EditText
            // The native field of an EditText that has the keyboard is a real UIKit control: it is the stop.
            if (field != null && !n.isVirtual && EditorOverlay.isShowing(field)) {
                EditorOverlay.nativeView?.let { out.add(it); continue }
            }
            val e = cache[n.key]
            if (e != null) { e.node = n; out.add(e) } else out.add(A11yElement(container, n, this).also { cache[n.key] = it })
        }
        cache.keys.retainAll(live)
        list = out
        signature = tree.nodes.map { n -> "${n.key.virtualId}|${n.label()}|${n.value()}|${A11yElement.traits(n)}|${n.key.view.hashCode()}" }
        container.setAccessibilityElements(out)
        trackPanes(announce)
        trackLive(announce)
        baselined = true
    }

    /** A pane (a sheet, a drawer) that was not up before is a screen change, named by its title. */
    private fun trackPanes(announce: Boolean) {
        val now = HashSet<View>(tree.panes)
        if (announce && baselined) {
            val appeared = tree.panes.lastOrNull { it !in panes }
            if (appeared != null) { screenChanged = true; screenChange = appeared.accessibilityPaneTitle?.toString() }
        }
        panes = now
    }

    /** A live region that appeared, or whose words changed, is spoken (polite and assertive alike). */
    private fun trackLive(announce: Boolean) {
        val seen = HashSet<View>()
        for (v in tree.liveViews) {
            seen.add(v)
            val text = tree.spokenText(v)
            val had = liveText.containsKey(v)
            val before = liveText[v]
            liveText[v] = text
            if (announce && baselined && text != null && (!had || before != text)) poster(UIAccessibilityAnnouncementNotification, text)
        }
        liveText.keys.retainAll(seen)
    }

    // ---- droid events -> UIKit notifications ----

    private fun owns(v: View?): Boolean = v == null || v.attachInfo?.root === root

    override fun onChanged(view: View, changeType: Int) {
        if (started && owns(view)) invalidate()
    }

    override fun onEvent(source: View?, event: AccessibilityEvent) {
        if (!started || !owns(source)) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_ANNOUNCEMENT -> {
                val words = event.text.mapNotNull { A11yNode.words(it) }.joinToString(". ")
                if (words.isNotEmpty()) poster(UIAccessibilityAnnouncementNotification, words)
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                screenChanged = true
                screenChange = event.text.mapNotNull { A11yNode.words(it) }.joinToString(". ").ifEmpty { null }
                invalidate()
            }
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED,
            AccessibilityEvent.TYPE_VIEW_HOVER_ENTER, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT,
            AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_START, AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_END -> Unit
            else -> invalidate()
        }
    }

    // ---- VoiceOver -> droid actions ----

    /** A frame in the window's pixels, as the screen's points. */
    fun screenFrame(node: A11yNode): CValue<CGRect> {
        val r = node.frame() ?: return CGRectMake(0.0, 0.0, 0.0, 0.0)
        val s = UIScreen.mainScreen.scale
        return UIAccessibilityConvertFrameToScreenCoordinates(
            CGRectMake(r.left / s, r.top / s, (r.right - r.left) / s, (r.bottom - r.top) / s), container,
        )
    }

    /** Double tap: a click on the node; a field takes the focus and the keyboard; what takes no click is left to a tap at its centre. */
    fun activate(e: A11yElement): Boolean {
        val n = e.node
        val before = "${n.label()}|${n.value()}|${A11yElement.traits(n)}"
        var done: Boolean
        if (n.info().isEditable) {
            // A field is not clicked: it takes the focus and the keyboard, as a tap on it does.
            done = n.view.requestFocus()
            val imm = n.view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(n.view, 0)
        } else {
            done = n.perform(AccessibilityNodeInfo.ACTION_CLICK)
        }
        changed()
        if (done && before != "${n.label()}|${n.value()}|${A11yElement.traits(n)}") poster(UIAccessibilityLayoutChangedNotification, e)
        return done
    }

    /** Swipe up or down on an adjustable node: scroll forward or back, else a step of its range. */
    fun adjust(n: A11yNode, direction: Int): Boolean {
        val forward = direction > 0
        val step = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        var done = n.has(step) && n.perform(step)
        if (!done && n.has(AccessibilityAction.ACTION_SET_PROGRESS.id)) {
            val r = n.info().rangeInfo
            if (r != null) {
                val target = (r.current + (r.max - r.min) / 10f * direction).coerceIn(r.min, r.max)
                val args = Bundle().also { it.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, target) }
                done = n.perform(AccessibilityAction.ACTION_SET_PROGRESS.id, args)
            }
        }
        changed()
        return done
    }

    /** Three-finger swipe: the node, or the nearest view around it that scrolls that way, scrolls. */
    fun scroll(n: A11yNode, direction: Long): Boolean {
        val actions: IntArray = when (direction) {
            UIAccessibilityScrollDirectionUp -> intArrayOf(AccessibilityAction.ACTION_SCROLL_DOWN.id, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            UIAccessibilityScrollDirectionDown -> intArrayOf(AccessibilityAction.ACTION_SCROLL_UP.id, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            UIAccessibilityScrollDirectionLeft -> intArrayOf(AccessibilityAction.ACTION_SCROLL_RIGHT.id, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            UIAccessibilityScrollDirectionRight -> intArrayOf(AccessibilityAction.ACTION_SCROLL_LEFT.id, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            UIAccessibilityScrollDirectionNext -> intArrayOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            UIAccessibilityScrollDirectionPrevious -> intArrayOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            else -> return false
        }
        val forward = actions.last() == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        var cur: A11yNode? = n
        var done = false
        while (cur != null && !done) {
            done = scrollWith(cur, actions, forward)
            cur = cur.parent
        }
        // Then the views around the node.
        var v = (n.view.parent as? View)
        while (v != null && !done) {
            done = scrollWith(A11yNode(tree, v, android.view.accessibility.AccessibilityNodeProvider.HOST_VIEW_ID, null), actions, forward)
            v = v.parent as? View
        }
        changed()
        return done
    }

    private fun scrollWith(n: A11yNode, actions: IntArray, forward: Boolean): Boolean {
        for (a in actions) if (n.has(a) && n.perform(a)) return true
        // The platform's scroll views advertise scrolling but take it here.
        val v = n.view
        if (!n.isVirtual && n.info().isScrollable && actions.any { n.has(it) }) {
            val sign = if (forward) 1 else -1
            when (v) {
                is ScrollView -> { v.smoothScrollBy(0, sign * (v.height * 4 / 5)); return true }
                is HorizontalScrollView -> { v.smoothScrollBy(sign * (v.width * 4 / 5), 0); return true }
            }
        }
        return false
    }

    fun focusChanged(n: A11yNode, gained: Boolean) {
        n.perform(if (gained) AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS else AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
    }

    fun performCustom(n: A11yNode, id: Int): Boolean {
        val done = n.perform(id)
        changed()
        return done
    }

    /** What the node showed may have changed by an action: reads again soon. */
    private fun changed() { invalidate() }

    /** Back: the Back key through the activity, as Escape does (OnBackInvokedDispatcher first, then onBackPressed). */
    fun back(): Boolean = backAction()

    private fun dispatchBack(): Boolean {
        val a = activity ?: return false
        val now = SystemClock.uptimeMillis()
        val handled = a.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        a.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        return handled
    }

    companion object {
        const val DEBOUNCE_MS = 150L
        const val STALE_MS = 200L
    }
}

private const val EDGE_BACK_DISTANCE = 80.0
private const val EDGE_BACK_MIN = 24.0
private const val EDGE_BACK_SPEED = 600.0

/**
 * The iOS back swipe: a drag in from the left edge, far enough or fast enough, is "back". It sits on the host view and
 * lets the touch go on to the window until it is recognised (then the window's touch is cancelled).
 */
internal class EdgeBack(private val bridge: A11yBridge) : NSObject() {
    private val recognizer = UIScreenEdgePanGestureRecognizer(target = this, action = NSSelectorFromString("edgePan:")).also { it.edges = UIRectEdgeLeft }

    fun attach(view: A11yRootView) { view.addGestureRecognizer(recognizer) }
    fun detach(view: A11yRootView) { view.removeGestureRecognizer(recognizer) }
    val isAttached: Boolean get() = recognizer.view != null

    /** Whether a drag that ended after `dx` points with horizontal velocity `vx` (points a second) is a back swipe. */
    fun isBack(dx: Double, vx: Double): Boolean = dx >= EDGE_BACK_DISTANCE || (dx > EDGE_BACK_MIN && vx >= EDGE_BACK_SPEED)

    @ObjCAction
    fun edgePan(g: UIScreenEdgePanGestureRecognizer) {
        if (g.state != UIGestureRecognizerStateEnded) return
        val dx = g.translationInView(g.view).useContents { x }
        val vx = g.velocityInView(g.view).useContents { x }
        if (isBack(dx, vx)) bridge.back()
    }

}
