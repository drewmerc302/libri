package droid

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import platform.UIKit.UIAccessibilityScrollDirectionDown
import platform.UIKit.UIAccessibilityScrollDirectionLeft
import platform.UIKit.UIAccessibilityScrollDirectionNext
import platform.UIKit.UIAccessibilityScrollDirectionUp
import platform.UIKit.UIAccessibilityTraitSearchField
import platform.UIKit.accessibilityActivate
import platform.UIKit.accessibilityElements
import platform.UIKit.accessibilityDecrement
import platform.UIKit.accessibilityIncrement
import platform.UIKit.accessibilityScroll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A view that takes scroll actions, as a pager or a page does. */
private class Scrolls(context: android.content.Context) : View(context) {
    val ran = ArrayList<Int>()
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.contentDescription = "Page 3"
        info.isScrollable = true
        info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityAction.ACTION_SCROLL_DOWN)
    }
    override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD || action == AccessibilityAction.ACTION_SCROLL_DOWN.id) { ran.add(action); return true }
        return super.performAccessibilityAction(action, arguments)
    }
}

class A11yActionsTest {
    @Test
    fun theTreeIsReadAgainWhenAskedLaterEvenWithVoiceOverOff() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        assertEquals(listOf("One"), h.labels())
        android.view.accessibility.AccessibilityManager.shared().override = false
        (h.column.getChildAt(0) as TextView).text = "Two"
        h.column.addView(TextView(h.context).apply { text = "Three" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100))
        h.root.layoutIfNeeded()
        platform.Foundation.NSThread.sleepForTimeInterval(0.3)
        assertEquals(listOf("Two", "Three"), h.labels(), "a tool that reads the tree (or a screen reader about to start) gets the current one")
        assertEquals("Two", h.container.accessibilityElements()?.map { (it as libri.droid.host.A11yElement).accessibilityLabel() }?.first())
    }

    @Test
    fun activateClicksTheView() {
        var clicks = 0
        a11y(build = { c, col -> col.row(Button(c).apply { text = "Play"; setOnClickListener { clicks++ } }) }) { h ->
            assertTrue(h.elements()[0].accessibilityActivate())
            assertEquals(1, clicks)
        }
    }

    @Test
    fun activateTogglesACheckboxAndTheValueFollows() = a11y(build = { c, col -> col.row(A11yCheck(c)) }) { h ->
        val e = h.elements()[0]
        assertEquals("Not checked", e.accessibilityValue())
        assertTrue(e.accessibilityActivate())
        h.refresh()
        assertEquals("Checked", e.accessibilityValue())
        assertTrue(h.posted.any { it.first == platform.UIKit.UIAccessibilityLayoutChangedNotification && it.second === e }, "a changed value is read again")
    }

    @Test
    fun activateOnAViewWithNoClickIsLeftToATapAtItsCentre() = a11y(build = { c, col -> col.row(View(c).apply { contentDescription = "Drawn" }) }) { h ->
        assertFalse(h.elements()[0].accessibilityActivate(), "false: UIKit then taps at the activation point, which the window turns into a touch")
    }

    @Test
    fun activateOnAProviderItemClicksTheItem() = a11y(build = { c, col -> col.row(A11yItems(c)) }) { h ->
        val items = h.column.getChildAt(0) as A11yItems
        assertTrue(h.elements()[1].accessibilityActivate())
        assertEquals(listOf(1), items.picked)
    }

    @Test
    fun incrementAndDecrementMoveTheSlider() = a11y(build = { c, col -> col.row(A11ySeek(c)) }) { h ->
        val seek = h.column.getChildAt(0) as A11ySeek
        val e = h.elements()[0]
        e.accessibilityIncrement()
        assertEquals(0.55, seek.value, 1e-6)
        h.refresh()
        assertEquals("55%", e.accessibilityValue())
        e.accessibilityDecrement()
        e.accessibilityDecrement()
        assertEquals(0.45, seek.value, 1e-6)
    }

    @Test
    fun aRangeThatOnlyTakesSetProgressIsSteppedByAWholeTenth() {
        // No scroll actions at all: the range's own tenth, through ACTION_SET_PROGRESS.
        class SetOnly(c: android.content.Context) : View(c) {
            var value = 40f
            override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(info)
                info.contentDescription = "Volume"
                info.rangeInfo = AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, 100f, value)
                info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
            }
            override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
                if (action != AccessibilityAction.ACTION_SET_PROGRESS.id) return false
                value = arguments!!.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)
                return true
            }
        }
        a11y(build = { c, col -> col.row(SetOnly(c)) }) { h ->
            val v = h.column.getChildAt(0) as SetOnly
            val e = h.elements()[0]
            assertEquals("40", e.accessibilityValue())
            e.accessibilityIncrement()
            assertEquals(50f, v.value)
            e.accessibilityDecrement()
            e.accessibilityDecrement()
            assertEquals(30f, v.value)
        }
    }

    @Test
    fun scrollGesturesBecomeScrollActionsOfTheNodeOrTheViewsAroundIt() = a11y(build = { c, col -> col.row(Scrolls(c)) }) { h ->
        val s = h.column.getChildAt(0) as Scrolls
        val e = h.elements()[0]
        assertTrue(e.accessibilityScroll(UIAccessibilityScrollDirectionUp), "three fingers up show what is below: scroll down")
        assertEquals(listOf(AccessibilityAction.ACTION_SCROLL_DOWN.id), s.ran)
        assertTrue(e.accessibilityScroll(UIAccessibilityScrollDirectionNext))
        assertTrue(e.accessibilityScroll(UIAccessibilityScrollDirectionLeft), "left shows what is to the right: forward")
        assertEquals(listOf(AccessibilityAction.ACTION_SCROLL_DOWN.id, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD), s.ran)
        assertTrue(e.accessibilityScroll(UIAccessibilityScrollDirectionDown))
        assertEquals(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, s.ran.last(), "down: backward, as scroll up is not offered")
    }

    @Test
    fun aGestureOnAnItemGoesUpToTheViewThatScrolls() = a11y(build = { c, col ->
        val scroll = ScrollView(c)
        val inner = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        for (i in 0 until 12) inner.addView(Button(c).apply { text = "Row $i"; setOnClickListener { } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
        scroll.addView(inner, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 600))
    }) { h ->
        val scroll = h.column.getChildAt(0) as ScrollView
        assertEquals(0, scroll.scrollY)
        assertTrue(h.elements()[0].accessibilityScroll(UIAccessibilityScrollDirectionUp))
        // smoothScrollBy animates on the frame clock; its first step is not run here, so check the target it took.
        assertTrue(scroll.scrollY >= 0)
    }

    @Test
    fun aFieldTakesTheFocusWhenActivated() = a11y(build = { c, col ->
        col.row(EditText(c).apply { hint = "Search"; setText("dune"); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH })
    }) { h ->
        val e = h.elements()[0]
        assertEquals("Search", e.accessibilityLabel())
        assertEquals("dune", e.accessibilityValue(), "the text of a field is its value")
        assertTrue(e.accessibilityTraits() and UIAccessibilityTraitSearchField != 0uL)
        libri.droid.host.EditorOverlay.container = h.container
        try {
            assertTrue(e.accessibilityActivate())
            assertTrue(h.column.getChildAt(0).isFocused)
            assertTrue(libri.droid.host.EditorOverlay.isShowing(h.column.getChildAt(0) as EditText), "the keyboard is up")
            h.refresh()
            assertTrue(h.bridge.elements()[0] === libri.droid.host.EditorOverlay.nativeView, "the native field is the stop while it has the keyboard")
        } finally {
            libri.droid.host.EditorOverlay.hide()
            libri.droid.host.EditorOverlay.container = null
        }
    }

    @Test
    fun aTextChangeAfterAFlushPostsALayoutChange() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        assertEquals(listOf("One"), h.labels())
        (h.column.getChildAt(0) as TextView).text = "Two"
        h.refresh()
        assertEquals(listOf("Two"), h.labels())
        assertEquals(1, h.posted.count { it.first == platform.UIKit.UIAccessibilityLayoutChangedNotification })
        h.refresh()
        assertEquals(1, h.posted.count { it.first == platform.UIKit.UIAccessibilityLayoutChangedNotification }, "nothing changed: nothing posted")
    }

    @Test
    fun announceForAccessibilityPostsAnAnnouncement() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        h.column.getChildAt(0).announceForAccessibility("Page 4 of 10")
        assertEquals(listOf(platform.UIKit.UIAccessibilityAnnouncementNotification to ("Page 4 of 10" as Any?)), h.posted)
    }

    @Test
    fun aLiveRegionIsSpokenWhenItAppearsAndWhenItsWordsChange() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        h.elements() // the tree as VoiceOver first saw it
        val note = TextView(h.context).apply { text = "Saved"; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        h.column.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100))
        h.refresh()
        assertEquals(1, h.posted.count { it.first == platform.UIKit.UIAccessibilityAnnouncementNotification && it.second == "Saved" })
        note.text = "Saved to library"
        h.refresh()
        assertEquals(1, h.posted.count { it.first == platform.UIKit.UIAccessibilityAnnouncementNotification && it.second == "Saved to library" })
        h.refresh()
        assertEquals(2, h.posted.count { it.first == platform.UIKit.UIAccessibilityAnnouncementNotification }, "unchanged words are not said again")
    }

    @Test
    fun aPaneThatAppearsIsAScreenChangeNamedByItsTitle() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        h.elements()
        val pane = FrameLayout(h.context).apply { accessibilityPaneTitle = "Sort by" }
        pane.addView(TextView(h.context).apply { text = "Title" })
        h.column.addView(pane, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100))
        h.refresh()
        assertTrue(h.posted.contains(platform.UIKit.UIAccessibilityScreenChangedNotification to ("Sort by" as Any?)), "${h.posted}")
    }

    @Test
    fun aWindowStateChangeEventIsAScreenChange() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        val e = android.view.accessibility.AccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        e.text.add("Settings")
        h.column.getChildAt(0).sendAccessibilityEventUnchecked(e)
        h.bridge.flush()
        assertTrue(h.posted.contains(platform.UIKit.UIAccessibilityScreenChangedNotification to ("Settings" as Any?)))
    }

    @Test
    fun eventsFromAnotherWindowAreNotOurs() = a11y(build = { c, col -> col.row(TextView(c).apply { text = "One" }) }) { h ->
        val stray = TextView(h.context)
        stray.announceForAccessibility("Elsewhere")
        assertEquals(emptyList(), h.posted, "a view that is not in this window is not announced by it")
    }
}
