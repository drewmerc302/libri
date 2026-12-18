package droid

import android.app.Activity
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeProvider
import android.view.View
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIRectEdgeLeft
import platform.UIKit.UIScreenEdgePanGestureRecognizer
import platform.UIKit.accessibilityPerformEscape
import libri.droid.host.EdgeBack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class A11yBackTest {
    private fun withBack(body: (A11yHost, ArrayList<String>) -> Unit) {
        val backs = ArrayList<String>()
        val activity = object : Activity() {}
        activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { backs.add("back") }
        a11y(activity = activity, build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h -> body(h, backs) }
    }

    @Test
    fun voiceOverEscapeDispatchesBack() = withBack { h, backs ->
        assertTrue(h.container.accessibilityPerformEscape(), "the two-finger Z is handled")
        assertEquals(listOf("back"), backs)
    }

    @Test
    fun escapeWithNoActivityIsNotHandled() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        assertFalse(h.container.accessibilityPerformEscape())
    }

    @Test
    fun theBackSwipeDispatchesTheSameBack() = withBack { h, backs ->
        val edge = EdgeBack(h.bridge)
        assertFalse(edge.isBack(30.0, 100.0), "a short, slow drag is not back")
        assertTrue(edge.isBack(120.0, 0.0), "far enough")
        assertTrue(edge.isBack(40.0, 900.0), "or fast enough")
        h.bridge.back()
        assertEquals(listOf("back"), backs)
    }

    @Test
    fun theEdgeGestureIsOnTheHostViewAtTheLeftEdge() = withBack { h, _ ->
        val g = h.container.gestureRecognizers.orEmpty().filterIsInstance<UIScreenEdgePanGestureRecognizer>()
        assertEquals(1, g.size)
        assertEquals(UIRectEdgeLeft, g[0].edges)
        h.bridge.stop()
        assertEquals(0, h.container.gestureRecognizers.orEmpty().filterIsInstance<UIScreenEdgePanGestureRecognizer>().size, "removed with the bridge")
    }

    @Test
    fun voiceOverStateReachesTheListeners() {
        val m = AccessibilityManager.shared()
        val seen = ArrayList<Boolean>()
        val l = AccessibilityManager.AccessibilityStateChangeListener { seen.add(it) }
        m.addAccessibilityStateChangeListener(l)
        try {
            m.override = false
            m.voiceOverChanged()
            m.override = true
            m.voiceOverChanged()
            m.voiceOverChanged()
            assertEquals(listOf(true), seen.takeLast(1))
            assertTrue(m.isEnabled() && m.isTouchExplorationEnabled(), "VoiceOver is touch exploration")
            m.override = false
            m.voiceOverChanged()
            assertEquals(false, seen.last())
            assertFalse(m.isTouchExplorationEnabled())
        } finally {
            m.removeAccessibilityStateChangeListener(l)
            m.override = null
        }
    }

    @Test
    fun nothingIsPostedWhileVoiceOverIsOff() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        AccessibilityManager.shared().override = false
        h.column.getChildAt(0).announceForAccessibility("Quiet")
        h.bridge.invalidate()
        h.bridge.flush()
        assertEquals(emptyList(), h.posted)
    }

    @Test
    fun aDelegateOnAViewShapesItsNodeAndItsActions() = a11y(build = { c, col ->
        col.row(object : View(c) {}.apply {
            contentDescription = "Panel"
            isClickable = true
            setOnClickListener { }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.isClickable = false
                    info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                }
            }
        })
    }) { h ->
        // SheetPanel's delegate: a panel that takes taps but is not a button to the screen reader.
        val e = h.elements()[0]
        assertEquals(0uL, e.accessibilityTraits() and platform.UIKit.UIAccessibilityTraitButton)
        assertEquals("Panel", e.accessibilityLabel())
    }

    @Test
    fun anEventSentUpFromAChildReachesTheManagerOnce() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        val m = AccessibilityManager.shared()
        val v = h.column.getChildAt(0)
        val e = AccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED)
        e.setSource(v)
        assertTrue(v.parent!!.requestSendAccessibilityEvent(v, e))
        assertEquals(1, m.events.count { it === e }, "through the column and the frame, delivered once by the topmost")
    }

    @Test
    fun nodeInfoActionsAreTheSdkValues() {
        val a = AccessibilityNodeInfo.AccessibilityAction
        assertEquals(0x01020038, a.ACTION_SCROLL_UP.id)
        assertEquals(0x0102003a, a.ACTION_SCROLL_DOWN.id)
        assertEquals(android.R.id.accessibilityActionScrollUp, a.ACTION_SCROLL_UP.id)
        assertEquals(android.R.id.accessibilityActionSetProgress, a.ACTION_SET_PROGRESS.id)
        assertEquals(4096, a.ACTION_SCROLL_FORWARD.id)
        val info = AccessibilityNodeInfo()
        info.addAction(a.ACTION_CLICK)
        info.addAction(a.ACTION_SCROLL_FORWARD)
        assertEquals(16 or 4096, info.actions)
        assertNull(info.sourceView)
        assertEquals(AccessibilityNodeProvider.HOST_VIEW_ID, info.sourceVirtualId)
    }
}
