package droid

import android.app.Activity
import android.content.Context
import android.content.DroidContext
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewRootImpl
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.cinterop.useContents
import libri.droid.host.A11yBridge
import libri.droid.host.A11yElement
import libri.droid.host.A11yRootView
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIAccessibilityTraitAdjustable
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIAccessibilityTraitHeader
import platform.UIKit.UIAccessibilityTraitImage
import platform.UIKit.UIAccessibilityTraitNotEnabled
import platform.UIKit.UIAccessibilityTraitSelected
import platform.UIKit.UIAccessibilityTraitStaticText
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow
import platform.UIKit.accessibilityElements
import platform.UIKit.isAccessibilityElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A droid window inside a real host UIView (the a11y container, in a UIWindow), with VoiceOver switched on, and the bridge running. */
internal class A11yHost(w: Int = 900, h: Int = 1800, val activity: Activity? = null, build: (Context, LinearLayout) -> Unit) {
    val context: Context = DroidContext()
    val screen = UIWindow(frame = CGRectMake(0.0, 0.0, 300.0, 600.0))
    val container = A11yRootView()
    val column = LinearLayout(context).also { it.orientation = LinearLayout.VERTICAL }
    val frame = FrameLayout(context)
    val root = ViewRootImpl(context, frame)
    val bridge: A11yBridge
    /** Notifications the bridge posted: (name, argument). */
    val posted = ArrayList<Pair<UInt, Any?>>()

    init {
        AccessibilityManager.shared().override = true
        container.setFrame(CGRectMake(0.0, 0.0, 300.0, 600.0))
        screen.addSubview(container)
        build(context, column)
        frame.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.attach()
        root.setSize(w, h)
        root.layoutIfNeeded()
        bridge = A11yBridge(root, activity, container)
        bridge.poster = { name, arg -> posted.add(name to arg) }
        bridge.start()
    }

    fun elements(): List<A11yElement> = bridge.elements().filterIsInstance<A11yElement>()
    fun labels(): List<String?> = elements().map { it.accessibilityLabel() }

    /** What a change made by the app needs to be seen: a new snapshot of the tree. */
    fun refresh() { root.layoutIfNeeded(); bridge.invalidate(); bridge.flush() }

    fun close() {
        bridge.stop()
        root.detach()
        AccessibilityManager.shared().override = null
    }

    companion object {
        val scale: Double get() = UIScreen.mainScreen.scale
    }
}

internal fun a11y(w: Int = 900, h: Int = 1800, activity: Activity? = null, build: (Context, LinearLayout) -> Unit, body: (A11yHost) -> Unit) {
    val host = A11yHost(w, h, activity, build)
    try { body(host) } finally { host.close() }
}

internal fun LinearLayout.row(v: View, height: Int = 100) = addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))

/** A checkbox: description, clickable, checkable and checked as the app's rows make them. */
internal class A11yCheck(context: Context) : View(context) {
    var on = false
    init { contentDescription = "Shuffle"; isClickable = true; setOnClickListener { on = !on } }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.CheckBox"
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = on
    }
}

/** The kit slider's accessibility, as Slider.kt does it: a percent range, scroll forward/back and set progress. */
internal class A11ySeek(context: Context) : View(context) {
    var value = 0.5
    init { contentDescription = "Speed" }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.SeekBar"
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, (value * 100).toFloat())
        if (value > 0.0) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (value < 1.0) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
    }
    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        value = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> value + 0.05
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> value - 0.05
            android.R.id.accessibilityActionSetProgress -> (arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) ?: return false) / 100.0
            else -> return super.performAccessibilityAction(action, arguments)
        }
        return true
    }
}

/** Items of its own: two virtual children under a host that has no words, as the kit's drawn tabs do. */
internal class A11yItems(context: Context) : View(context) {
    val picked = ArrayList<Int>()
    val focused = ArrayList<Int>()
    val provider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId == HOST_VIEW_ID) {
                val info = AccessibilityNodeInfo(this@A11yItems)
                this@A11yItems.onInitializeAccessibilityNodeInfo(info)
                info.className = "android.view.View"
                info.collectionInfo = AccessibilityNodeInfo.CollectionInfo(1, 2, false)
                info.addChild(this@A11yItems, 0)
                info.addChild(this@A11yItems, 1)
                return info
            }
            if (virtualViewId !in 0..1) return null
            val info = AccessibilityNodeInfo(this@A11yItems, virtualViewId)
            info.setParent(this@A11yItems)
            info.className = "android.widget.Button"
            info.text = if (virtualViewId == 0) "Read" else "Listen"
            info.isClickable = true
            info.isSelected = virtualViewId == 0
            info.isVisibleToUser = true
            info.collectionItemInfo = AccessibilityNodeInfo.CollectionItemInfo(0, 1, virtualViewId, 1, false, virtualViewId == 0)
            info.addAction(AccessibilityAction.ACTION_CLICK)
            // The item's half of the view.
            val half = width / 2
            val out = Rect()
            this@A11yItems.getBoundsOnScreen(out)
            out.left += virtualViewId * half
            out.right = out.left + half
            info.setBoundsInScreen(out)
            return info
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (virtualViewId == HOST_VIEW_ID) return this@A11yItems.performAccessibilityAction(action, arguments)
            return when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> { picked.add(virtualViewId); true }
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> { focused.add(virtualViewId); true }
                else -> false
            }
        }
    }
    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = provider
}

/** Something that has a custom action, a long click and a heading. */
internal class A11yRow(context: Context) : View(context) {
    val ran = ArrayList<Int>()
    init { contentDescription = "Moby Dick"; isClickable = true; isLongClickable = true; setOnClickListener { } }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityAction(R_ARCHIVE, "Archive"))
        info.addAction(AccessibilityAction(R_NOLABEL, null))
    }
    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == R_ARCHIVE) { ran.add(action); return true }
        return super.performAccessibilityAction(action, arguments)
    }
    companion object { const val R_ARCHIVE = 0x7f000001; const val R_NOLABEL = 0x7f000002 }
}

class A11yElementsTest {
    private fun tree(context: Context, col: LinearLayout) {
        col.row(Button(context).apply { text = "Play"; contentDescription = "Play audiobook"; setOnClickListener { } })
        col.row(TextView(context).apply { text = "Chapters"; isAccessibilityHeading = true })
        col.row(A11yCheck(context))
        col.row(A11ySeek(context))
        col.row(A11yItems(context))
        col.row(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setOnClickListener { }
            addView(TextView(context).apply { text = "Dune" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50))
            addView(TextView(context).apply { text = "Frank Herbert" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50))
        })
        col.row(View(context).apply { contentDescription = "Hidden"; visibility = View.GONE })
        col.row(View(context).apply { contentDescription = "Skipped"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        col.row(FrameLayout(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(TextView(context).apply { text = "Behind" })
        })
        col.row(A11yRow(context))
    }

    @Test
    fun elementsFollowTheTreeInReadingOrder() = a11y(build = ::tree) { h ->
        // Play, heading, check, seek, tab Read, tab Listen, the merged row, the row: the hidden, skipped and hidden-subtree views are not stops.
        assertEquals(
            listOf("Play audiobook", "Chapters", "Shuffle", "Speed", "Read", "Listen", "Dune, Frank Herbert", "Moby Dick"),
            h.labels(),
        )
        assertEquals(8, h.container.accessibilityElements()?.size, "the host view hands UIKit the same elements")
        assertFalse(h.container.isAccessibilityElement, "the host view is a container, not a stop")
        assertTrue(h.elements().all { it.isAccessibilityElement() })
    }

    @Test
    fun anElementKeepsItsIdentityWhileItsViewIsInTheTree() = a11y(build = ::tree) { h ->
        val before = h.elements()
        h.refresh()
        val after = h.elements()
        assertEquals(before.size, after.size)
        for (i in before.indices) assertTrue(before[i] === after[i], "element $i is the same object, so VoiceOver keeps its focus")
    }

    @Test
    fun traitsComeFromRoleAndState() = a11y(build = ::tree) { h ->
        val e = h.elements()
        fun has(i: Int, t: ULong) = e[i].accessibilityTraits() and t != 0uL
        assertTrue(has(0, UIAccessibilityTraitButton), "Button class")
        assertTrue(has(1, UIAccessibilityTraitHeader), "heading")
        assertTrue(has(1, UIAccessibilityTraitStaticText), "plain text")
        assertFalse(has(1, UIAccessibilityTraitButton))
        assertTrue(has(2, UIAccessibilityTraitButton), "checkable")
        assertTrue(has(3, UIAccessibilityTraitAdjustable), "RangeInfo")
        assertFalse(has(3, UIAccessibilityTraitButton), "adjustable, not a button")
        assertTrue(has(4, UIAccessibilityTraitSelected), "the selected tab")
        assertFalse(has(5, UIAccessibilityTraitSelected), "the other tab")
        assertTrue(has(6, UIAccessibilityTraitButton), "a clickable container")
        h.column.getChildAt(0).isEnabled = false
        h.refresh()
        assertTrue(h.elements()[0].accessibilityTraits() and UIAccessibilityTraitNotEnabled != 0uL, "disabled")
    }

    @Test
    fun imagesAreImages() = a11y(build = { c, col -> col.row(android.widget.ImageView(c).apply { contentDescription = "Cover of Dune" }) }) { h ->
        assertEquals(listOf("Cover of Dune"), h.labels())
        assertTrue(h.elements()[0].accessibilityTraits() and UIAccessibilityTraitImage != 0uL)
    }

    @Test
    fun valuesAreStateRangeAndChecked() = a11y(build = ::tree) { h ->
        val e = h.elements()
        assertEquals("Not checked", e[2].accessibilityValue())
        assertEquals("50%", e[3].accessibilityValue(), "percent range")
        assertEquals(null, e[0].accessibilityValue())
        (h.column.getChildAt(2) as A11yCheck).on = true
        h.column.getChildAt(0).stateDescription = "Paused"
        h.refresh()
        assertEquals("Checked", h.elements()[2].accessibilityValue())
        assertEquals("Paused", h.elements()[0].accessibilityValue(), "a state description wins")
    }

    @Test
    fun framesAreTheViewsBoundsInPoints() = a11y(build = ::tree) { h ->
        val s = A11yHost.scale
        val e = h.elements()
        fun frame(i: Int) = e[i].accessibilityFrame().useContents { listOf(origin.x, origin.y, size.width, size.height) }
        val f0 = frame(0)
        val f1 = frame(1)
        assertEquals(900.0 / s, f0[2], 0.01, "a row is as wide as the window, in points")
        assertEquals(100.0 / s, f0[3], 0.01)
        assertEquals(100.0 / s, f1[1] - f0[1], 0.01, "the second row is 100 px lower")
        // The tab items are the halves of their view.
        val f4 = frame(4)
        val f5 = frame(5)
        assertEquals(450.0 / s, f4[2], 0.01)
        assertEquals(450.0 / s, f5[0] - f4[0], 0.01)
    }

    @Test
    fun aClickableContainerSpeaksItsChildrenAndTheyAreNotStopsOfTheirOwn() = a11y(build = ::tree) { h ->
        assertEquals(1, h.labels().count { it == "Dune, Frank Herbert" })
        assertFalse(h.labels().contains("Dune"))
        assertFalse(h.labels().contains("Frank Herbert"))
    }

    @Test
    fun aDescriptionOnAClickableContainerIsWhatItSays() = a11y(build = { c, col ->
        col.row(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; contentDescription = "Open Dune"; setOnClickListener { }
            addView(TextView(c).apply { text = "Dune" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50))
        })
    }) { h -> assertEquals(listOf("Open Dune"), h.labels()) }

    @Test
    fun aButtonInsideAClickableContainerStaysAStop() = a11y(build = { c, col ->
        col.row(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; setOnClickListener { }
            addView(TextView(c).apply { text = "Dune" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50))
            addView(Button(c).apply { text = "More"; setOnClickListener { } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50))
        }, 100)
    }) { h -> assertEquals(listOf("Dune", "More"), h.labels()) }

    @Test
    fun providerItemsAreElementsAndTheHostWithoutWordsIsNot() = a11y(build = ::tree) { h ->
        val e = h.elements()
        assertEquals(listOf("Read", "Listen"), e.subList(4, 6).map { it.accessibilityLabel() })
        assertTrue(e[4].accessibilityTraits() and UIAccessibilityTraitButton != 0uL)
    }

    @Test
    fun anItemOffScreenIsNotAStop() = a11y(h = 250, build = ::tree) { h ->
        // 250 px of window shows the first two and a half rows only.
        assertEquals(listOf("Play audiobook", "Chapters", "Shuffle"), h.labels())
    }

    @Test
    fun customActionsListTheAppsOwnAndLongPress() = a11y(build = ::tree) { h ->
        val last = h.elements().last()
        val names = last.customActions().map { it.name }
        assertEquals(listOf("Long press", "Archive"), names, "an action without a label has no name to say, and click is not one")
        assertTrue(h.elements()[0].customActions().isEmpty())
    }

    @Test
    fun customActionRunsOnTheView() = a11y(build = ::tree) { h ->
        val e = h.elements().last()
        val row = h.column.getChildAt(h.column.childCount - 1) as A11yRow
        assertTrue(h.bridge.performCustom(e.node, A11yRow.R_ARCHIVE))
        assertEquals(listOf(A11yRow.R_ARCHIVE), row.ran)
    }

    @Test
    fun theElementOfAProviderItemIsAskedForItsFocusAndThatReachesTheProvider() = a11y(build = ::tree) { h ->
        val items = h.column.getChildAt(4) as A11yItems
        h.elements()[5].focusChanged(true)
        assertEquals(listOf(1), items.focused)
    }

    @Test
    fun selectorsVoiceOverCallAreOnTheElementClass() = a11y(build = ::tree) { h ->
        val e = h.elements()[0]
        for (sel in listOf("accessibilityActivate", "accessibilityIncrement", "accessibilityDecrement", "accessibilityScroll:", "accessibilityElementDidBecomeFocused", "accessibilityElementDidLoseFocus")) {
            assertTrue(e.respondsToSelector(platform.Foundation.NSSelectorFromString(sel)), sel)
        }
        assertTrue(h.container.respondsToSelector(platform.Foundation.NSSelectorFromString("accessibilityPerformEscape")))
        assertNotNull(e.accessibilityContainer())
    }
}
