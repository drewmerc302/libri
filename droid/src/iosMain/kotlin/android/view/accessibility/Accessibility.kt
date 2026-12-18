package android.view.accessibility

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIAccessibilityVoiceOverStatusDidChangeNotification

// Declarations only (this layer): what is set is stored and can be read back; bridging it to VoiceOver is a later layer.

/** One node of the accessibility tree: the properties of a view or a virtual item, and the actions it takes. */
class AccessibilityNodeInfo() {
    constructor(source: View) : this() { setSource(source) }
    constructor(root: View, virtualDescendantId: Int) : this() { setSource(root, virtualDescendantId) }

    class AccessibilityAction(val id: Int, val label: CharSequence?) {
        constructor(id: Int) : this(id, null)
        fun getId(): Int = id
        fun getLabel(): CharSequence? = label
        override fun equals(other: Any?): Boolean = other is AccessibilityAction && other.id == id
        override fun hashCode(): Int = id

        companion object {
            val ACTION_FOCUS = AccessibilityAction(1)
            val ACTION_CLEAR_FOCUS = AccessibilityAction(2)
            val ACTION_SELECT = AccessibilityAction(4)
            val ACTION_CLEAR_SELECTION = AccessibilityAction(8)
            val ACTION_CLICK = AccessibilityAction(16)
            val ACTION_LONG_CLICK = AccessibilityAction(32)
            val ACTION_ACCESSIBILITY_FOCUS = AccessibilityAction(64)
            val ACTION_CLEAR_ACCESSIBILITY_FOCUS = AccessibilityAction(128)
            val ACTION_NEXT_AT_MOVEMENT_GRANULARITY = AccessibilityAction(256)
            val ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY = AccessibilityAction(512)
            val ACTION_SCROLL_FORWARD = AccessibilityAction(4096)
            val ACTION_SCROLL_BACKWARD = AccessibilityAction(8192)
            val ACTION_COPY = AccessibilityAction(16384)
            val ACTION_PASTE = AccessibilityAction(32768)
            val ACTION_CUT = AccessibilityAction(65536)
            val ACTION_SET_SELECTION = AccessibilityAction(131072)
            val ACTION_EXPAND = AccessibilityAction(262144)
            val ACTION_COLLAPSE = AccessibilityAction(524288)
            val ACTION_DISMISS = AccessibilityAction(1048576)
            val ACTION_SET_TEXT = AccessibilityAction(2097152)
            val ACTION_SHOW_ON_SCREEN = AccessibilityAction(0x01020036)
            val ACTION_SCROLL_TO_POSITION = AccessibilityAction(0x01020037)
            val ACTION_SCROLL_UP = AccessibilityAction(0x01020038)
            val ACTION_SCROLL_LEFT = AccessibilityAction(0x01020039)
            val ACTION_SCROLL_DOWN = AccessibilityAction(0x0102003a)
            val ACTION_SCROLL_RIGHT = AccessibilityAction(0x0102003b)
            val ACTION_CONTEXT_CLICK = AccessibilityAction(0x0102003c)
            val ACTION_SET_PROGRESS = AccessibilityAction(0x0102003d)
        }
    }

    class CollectionInfo(val rowCount: Int, val columnCount: Int, val isHierarchical: Boolean, val selectionMode: Int) {
        constructor(rowCount: Int, columnCount: Int, hierarchical: Boolean) : this(rowCount, columnCount, hierarchical, SELECTION_MODE_NONE)
        fun getRowCount(): Int = rowCount
        fun getColumnCount(): Int = columnCount
        fun isHierarchical(): Boolean = isHierarchical
        fun getSelectionMode(): Int = selectionMode
        companion object {
            const val SELECTION_MODE_NONE = 0
            const val SELECTION_MODE_SINGLE = 1
            const val SELECTION_MODE_MULTIPLE = 2
            fun obtain(rowCount: Int, columnCount: Int, hierarchical: Boolean): CollectionInfo = CollectionInfo(rowCount, columnCount, hierarchical, SELECTION_MODE_NONE)
            fun obtain(rowCount: Int, columnCount: Int, hierarchical: Boolean, selectionMode: Int): CollectionInfo = CollectionInfo(rowCount, columnCount, hierarchical, selectionMode)
        }
    }

    class CollectionItemInfo(val rowIndex: Int, val rowSpan: Int, val columnIndex: Int, val columnSpan: Int, val isHeading: Boolean, val isSelected: Boolean) {
        constructor(rowIndex: Int, rowSpan: Int, columnIndex: Int, columnSpan: Int, heading: Boolean) : this(rowIndex, rowSpan, columnIndex, columnSpan, heading, false)
        fun getRowIndex(): Int = rowIndex
        fun getRowSpan(): Int = rowSpan
        fun getColumnIndex(): Int = columnIndex
        fun getColumnSpan(): Int = columnSpan
        fun isHeading(): Boolean = isHeading
        fun isSelected(): Boolean = isSelected
        companion object {
            fun obtain(rowIndex: Int, rowSpan: Int, columnIndex: Int, columnSpan: Int, heading: Boolean): CollectionItemInfo = CollectionItemInfo(rowIndex, rowSpan, columnIndex, columnSpan, heading, false)
            fun obtain(rowIndex: Int, rowSpan: Int, columnIndex: Int, columnSpan: Int, heading: Boolean, selected: Boolean): CollectionItemInfo = CollectionItemInfo(rowIndex, rowSpan, columnIndex, columnSpan, heading, selected)
        }
    }

    class RangeInfo(val type: Int, val min: Float, val max: Float, val current: Float) {
        fun getType(): Int = type
        fun getMin(): Float = min
        fun getMax(): Float = max
        fun getCurrent(): Float = current
        companion object {
            const val RANGE_TYPE_INT = 0
            const val RANGE_TYPE_FLOAT = 1
            const val RANGE_TYPE_PERCENT = 2
            fun obtain(type: Int, min: Float, max: Float, current: Float): RangeInfo = RangeInfo(type, min, max, current)
        }
    }

    var className: CharSequence? = null
    var packageName: CharSequence? = null
    var contentDescription: CharSequence? = null
    var text: CharSequence? = null
    var hintText: CharSequence? = null
    var stateDescription: CharSequence? = null
    var paneTitle: CharSequence? = null
    var viewIdResourceName: String? = null
    var error: CharSequence? = null
    var isEnabled = true
    var isClickable = false
    var isLongClickable = false
    var isFocusable = false
    var isFocused = false
    var isSelected = false
    var isChecked = false
    var isCheckable = false
    var isScrollable = false
    var isVisibleToUser = true
    var isAccessibilityFocused = false
    var isScreenReaderFocusable = false
    var isHeading = false
    var isPassword = false
    var isEditable = false
    var isDismissable = false
    var isImportantForAccessibility = true
    var isContentInvalid = false
    var isMultiLine = false
    var liveRegion = 0
    var collectionInfo: CollectionInfo? = null
    var collectionItemInfo: CollectionItemInfo? = null
    var rangeInfo: RangeInfo? = null
    var labelFor: View? = null
    var maxTextLength = -1
    var inputType = 0
    var drawingOrder = 0
    var isShowingHintText = false
    var isTextEntryKey = false
    var isContextClickable = false
    var isTextSelectable = false

    private val actionList = ArrayList<AccessibilityAction>()
    private val children = ArrayList<Pair<View?, Int>>()
    private var parentView: View? = null
    private var parentVirtual = -1
    private var source: View? = null
    private var sourceVirtual = AccessibilityNodeProvider.HOST_VIEW_ID
    private val screen = Rect()
    private val window = Rect()
    private val parentBounds = Rect()
    private var selStart = -1
    private var selEnd = -1

    val actions: Int get() = actionList.fold(0) { acc, a -> if (a.id in 1..0x40000000 && (a.id and (a.id - 1)) == 0) acc or a.id else acc }
    fun getActions(): Int = actions
    val actionList2: List<AccessibilityAction> get() = actionList
    fun getActionList(): List<AccessibilityAction> = actionList

    fun addAction(action: Int) { addAction(AccessibilityAction(action)) }
    fun addAction(action: AccessibilityAction) { if (actionList.none { it.id == action.id }) actionList.add(action) }
    fun removeAction(action: Int): Boolean = actionList.removeAll { it.id == action }
    fun removeAction(action: AccessibilityAction): Boolean = actionList.removeAll { it.id == action.id }

    fun setSource(view: View) { source = view; sourceVirtual = AccessibilityNodeProvider.HOST_VIEW_ID }
    fun setSource(root: View, virtualDescendantId: Int) { source = root; sourceVirtual = virtualDescendantId }
    fun setParent(parent: View) { parentView = parent; parentVirtual = AccessibilityNodeProvider.HOST_VIEW_ID }
    fun setParent(root: View, virtualDescendantId: Int) { parentView = root; parentVirtual = virtualDescendantId }
    fun addChild(child: View) { children.add(child to AccessibilityNodeProvider.HOST_VIEW_ID) }
    fun addChild(root: View, virtualDescendantId: Int) { children.add(root to virtualDescendantId) }
    fun getChildCount(): Int = children.size
    val childCount: Int get() = children.size

    /** The view this node is about, and which item of it ([AccessibilityNodeProvider.HOST_VIEW_ID] for the view itself). */
    internal val sourceView: View? get() = source
    internal val sourceVirtualId: Int get() = sourceVirtual
    /** The children added with `addChild`: (root view, virtual id). */
    internal val childRefs: List<Pair<View?, Int>> get() = children

    /** Asks the source (the view, or the provider's item) to do `action`, as a service would. False when it has no source. */
    fun performAction(action: Int): Boolean = performAction(action, null)
    fun performAction(action: Int, arguments: Bundle?): Boolean {
        val v = source ?: return false
        val provider = v.getAccessibilityNodeProvider()
        if (provider != null) return provider.performAction(sourceVirtual, action, arguments)
        return if (sourceVirtual == AccessibilityNodeProvider.HOST_VIEW_ID) v.performAccessibilityAction(action, arguments) else false
    }

    fun setBoundsInScreen(b: Rect) { screen.set(b) }
    fun getBoundsInScreen(outBounds: Rect) { outBounds.set(screen) }
    fun setBoundsInWindow(b: Rect) { window.set(b) }
    fun getBoundsInWindow(outBounds: Rect) { outBounds.set(window) }
    fun setBoundsInParent(b: Rect) { parentBounds.set(b) }
    fun getBoundsInParent(outBounds: Rect) { outBounds.set(parentBounds) }
    fun setTextSelection(start: Int, end: Int) { selStart = start; selEnd = end }

    fun getClassName(): CharSequence? = className
    fun setClassName(c: CharSequence?) { className = c }
    fun getPackageName(): CharSequence? = packageName
    fun setPackageName(c: CharSequence?) { packageName = c }
    fun getContentDescription(): CharSequence? = contentDescription
    fun setContentDescription(c: CharSequence?) { contentDescription = c }
    fun getText(): CharSequence? = text
    fun setText(c: CharSequence?) { text = c }
    fun getStateDescription(): CharSequence? = stateDescription
    fun setStateDescription(c: CharSequence?) { stateDescription = c }
    fun getRangeInfo(): RangeInfo? = rangeInfo
    fun setRangeInfo(r: RangeInfo?) { rangeInfo = r }
    fun getCollectionInfo(): CollectionInfo? = collectionInfo
    fun setCollectionInfo(c: CollectionInfo?) { collectionInfo = c }
    fun getCollectionItemInfo(): CollectionItemInfo? = collectionItemInfo
    fun setCollectionItemInfo(c: CollectionItemInfo?) { collectionItemInfo = c }
    fun isEnabled(): Boolean = isEnabled
    fun setEnabled(v: Boolean) { isEnabled = v }
    fun isClickable(): Boolean = isClickable
    fun setClickable(v: Boolean) { isClickable = v }
    fun isLongClickable(): Boolean = isLongClickable
    fun setLongClickable(v: Boolean) { isLongClickable = v }
    fun isFocusable(): Boolean = isFocusable
    fun setFocusable(v: Boolean) { isFocusable = v }
    fun isFocused(): Boolean = isFocused
    fun setFocused(v: Boolean) { isFocused = v }
    fun isSelected(): Boolean = isSelected
    fun setSelected(v: Boolean) { isSelected = v }
    fun isChecked(): Boolean = isChecked
    fun setChecked(v: Boolean) { isChecked = v }
    fun isCheckable(): Boolean = isCheckable
    fun setCheckable(v: Boolean) { isCheckable = v }
    fun isScrollable(): Boolean = isScrollable
    fun setScrollable(v: Boolean) { isScrollable = v }
    fun isVisibleToUser(): Boolean = isVisibleToUser
    fun setVisibleToUser(v: Boolean) { isVisibleToUser = v }
    fun isAccessibilityFocused(): Boolean = isAccessibilityFocused
    fun setAccessibilityFocused(v: Boolean) { isAccessibilityFocused = v }
    fun isScreenReaderFocusable(): Boolean = isScreenReaderFocusable
    fun setScreenReaderFocusable(v: Boolean) { isScreenReaderFocusable = v }
    fun isHeading(): Boolean = isHeading
    fun setHeading(v: Boolean) { isHeading = v }
    fun setImportantForAccessibility(v: Boolean) { isImportantForAccessibility = v }
    fun setLiveRegion(v: Int) { liveRegion = v }
    fun getLiveRegion(): Int = liveRegion
    fun recycle() {}

    companion object {
        const val ACTION_FOCUS = 1
        const val ACTION_CLEAR_FOCUS = 2
        const val ACTION_SELECT = 4
        const val ACTION_CLEAR_SELECTION = 8
        const val ACTION_CLICK = 16
        const val ACTION_LONG_CLICK = 32
        const val ACTION_ACCESSIBILITY_FOCUS = 64
        const val ACTION_CLEAR_ACCESSIBILITY_FOCUS = 128
        const val ACTION_NEXT_AT_MOVEMENT_GRANULARITY = 256
        const val ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY = 512
        const val ACTION_SCROLL_FORWARD = 4096
        const val ACTION_SCROLL_BACKWARD = 8192
        const val ACTION_COPY = 16384
        const val ACTION_PASTE = 32768
        const val ACTION_CUT = 65536
        const val ACTION_SET_SELECTION = 131072
        const val ACTION_EXPAND = 262144
        const val ACTION_COLLAPSE = 524288
        const val ACTION_DISMISS = 1048576
        const val ACTION_SET_TEXT = 2097152
        const val ACTION_ARGUMENT_SELECTION_START_INT = "ACTION_ARGUMENT_SELECTION_START_INT"
        const val ACTION_ARGUMENT_SELECTION_END_INT = "ACTION_ARGUMENT_SELECTION_END_INT"
        const val ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE = "ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE"
        const val ACTION_ARGUMENT_PROGRESS_VALUE = "android.view.accessibility.action.ARGUMENT_PROGRESS_VALUE"
        const val ACTION_ARGUMENT_SCROLL_AMOUNT_FLOAT = "android.view.accessibility.action.ARGUMENT_SCROLL_AMOUNT_FLOAT"
        const val FOCUS_INPUT = 1
        const val FOCUS_ACCESSIBILITY = 2
        fun obtain(): AccessibilityNodeInfo = AccessibilityNodeInfo()
        fun obtain(view: View): AccessibilityNodeInfo = AccessibilityNodeInfo().also { it.setSource(view) }
        fun obtain(root: View, virtualDescendantId: Int): AccessibilityNodeInfo = AccessibilityNodeInfo().also { it.setSource(root, virtualDescendantId) }
        fun obtain(info: AccessibilityNodeInfo): AccessibilityNodeInfo = info
    }
}

/** What a view with items of its own (not views) shows the accessibility service: a tree built on demand. */
abstract class AccessibilityNodeProvider {
    open fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? = null
    open fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean = false
    open fun findAccessibilityNodeInfosByText(text: String?, virtualViewId: Int): List<AccessibilityNodeInfo>? = null
    open fun findFocus(focus: Int): AccessibilityNodeInfo? = null
    open fun addExtraDataToAccessibilityNodeInfo(virtualViewId: Int, info: AccessibilityNodeInfo, extraDataKey: String, arguments: Bundle?) {}

    companion object {
        const val HOST_VIEW_ID = -1
    }
}

class AccessibilityEvent(type: Int = 0) {
    var eventType: Int = type
    var className: CharSequence? = null
    var packageName: CharSequence? = null
    var contentDescription: CharSequence? = null
    var isEnabled = true
    var source: View? = null
    var contentChangeTypes = 0
    var eventTime = android.os.SystemClock.uptimeMillis()
    val text: MutableList<CharSequence?> = ArrayList()
    var scrollX = 0
    var scrollY = 0
    var maxScrollX = 0
    var maxScrollY = 0
    var itemCount = -1
    var fromIndex = -1
    var toIndex = -1
    var action = 0
    var windowChanges = 0
    var isChecked = false
    var isPassword = false
    var isScrollable = false
    var currentItemIndex = -1
    /** Which item of the source view's provider the event is about ([AccessibilityNodeProvider.HOST_VIEW_ID]: the view). */
    var sourceVirtualId = AccessibilityNodeProvider.HOST_VIEW_ID

    fun getSource(): View? = source
    fun getClassName(): CharSequence? = className
    fun getPackageName(): CharSequence? = packageName
    fun getContentDescription(): CharSequence? = contentDescription
    fun getEventTime(): Long = eventTime
    fun setChecked(v: Boolean) { isChecked = v }
    fun setPassword(v: Boolean) { isPassword = v }
    fun setScrollable(v: Boolean) { isScrollable = v }
    fun setItemCount(v: Int) { itemCount = v }
    fun setFromIndex(v: Int) { fromIndex = v }
    fun setToIndex(v: Int) { toIndex = v }
    fun setCurrentItemIndex(v: Int) { currentItemIndex = v }
    fun getEventType(): Int = eventType
    fun setEventType(t: Int) { eventType = t }
    fun getText(): MutableList<CharSequence?> = text
    fun setClassName(c: CharSequence?) { className = c }
    fun setPackageName(c: CharSequence?) { packageName = c }
    fun setContentDescription(c: CharSequence?) { contentDescription = c }
    fun setSource(v: View?) { source = v; sourceVirtualId = AccessibilityNodeProvider.HOST_VIEW_ID }
    fun setSource(root: View, virtualDescendantId: Int) { source = root; sourceVirtualId = virtualDescendantId }
    fun setContentChangeTypes(t: Int) { contentChangeTypes = t }
    fun getContentChangeTypes(): Int = contentChangeTypes
    fun setScrollX(v: Int) { scrollX = v }
    fun setScrollY(v: Int) { scrollY = v }
    fun setEnabled(v: Boolean) { isEnabled = v }
    fun recycle() {}

    companion object {
        const val TYPE_VIEW_CLICKED = 1
        const val TYPE_VIEW_LONG_CLICKED = 2
        const val TYPE_VIEW_SELECTED = 4
        const val TYPE_VIEW_FOCUSED = 8
        const val TYPE_VIEW_TEXT_CHANGED = 16
        const val TYPE_WINDOW_STATE_CHANGED = 32
        const val TYPE_NOTIFICATION_STATE_CHANGED = 64
        const val TYPE_VIEW_HOVER_ENTER = 128
        const val TYPE_VIEW_HOVER_EXIT = 256
        const val TYPE_TOUCH_EXPLORATION_GESTURE_START = 512
        const val TYPE_TOUCH_EXPLORATION_GESTURE_END = 1024
        const val TYPE_WINDOW_CONTENT_CHANGED = 2048
        const val TYPE_VIEW_SCROLLED = 4096
        const val TYPE_VIEW_TEXT_SELECTION_CHANGED = 8192
        const val TYPE_ANNOUNCEMENT = 16384
        const val TYPE_VIEW_ACCESSIBILITY_FOCUSED = 32768
        const val TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED = 65536
        const val TYPE_WINDOWS_CHANGED = 4194304
        const val CONTENT_CHANGE_TYPE_SUBTREE = 1
        const val CONTENT_CHANGE_TYPE_TEXT = 2
        const val CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION = 4
        const val CONTENT_CHANGE_TYPE_STATE_DESCRIPTION = 64
        const val CONTENT_CHANGE_TYPE_PANE_TITLE = 8
        fun obtain(eventType: Int): AccessibilityEvent = AccessibilityEvent(eventType)
        fun obtain(): AccessibilityEvent = AccessibilityEvent()
    }
}

/** Whether a screen reader is running (VoiceOver) and who listens for that to change. */
class AccessibilityManager internal constructor() {
    fun interface AccessibilityStateChangeListener { fun onAccessibilityStateChanged(enabled: Boolean) }
    fun interface TouchExplorationStateChangeListener { fun onTouchExplorationStateChanged(enabled: Boolean) }

    /** Who the host tells about events and changes (the bridge to UIKit, one per window). */
    internal interface Sink {
        fun onEvent(source: View?, event: AccessibilityEvent)
        fun onChanged(view: View, changeType: Int)
    }

    private val stateListeners = ArrayList<AccessibilityStateChangeListener>()
    private val touchListeners = ArrayList<TouchExplorationStateChangeListener>()
    private val sinks = ArrayList<Sink>()
    private var last = false
    private var voiceOverToken: Any? = null

    /** Set by tests; null reads the system (VoiceOver). */
    internal var override: Boolean? = null
    internal val events = ArrayList<AccessibilityEvent>()

    init {
        last = isEnabled()
        voiceOverToken = NSNotificationCenter.defaultCenter.addObserverForName(UIAccessibilityVoiceOverStatusDidChangeNotification, null, NSOperationQueue.mainQueue) { voiceOverChanged() }
    }

    internal fun addSink(s: Sink) { if (s !in sinks) sinks.add(s) }
    internal fun removeSink(s: Sink) { sinks.remove(s) }

    fun isEnabled(): Boolean = override ?: UIAccessibilityIsVoiceOverRunning()
    val isEnabled: Boolean get() = isEnabled()
    fun isTouchExplorationEnabled(): Boolean = isEnabled()
    val isTouchExplorationEnabled: Boolean get() = isEnabled()

    fun addAccessibilityStateChangeListener(l: AccessibilityStateChangeListener): Boolean { stateListeners.add(l); return true }
    fun removeAccessibilityStateChangeListener(l: AccessibilityStateChangeListener): Boolean = stateListeners.remove(l)
    fun addTouchExplorationStateChangeListener(l: TouchExplorationStateChangeListener): Boolean { touchListeners.add(l); return true }
    fun removeTouchExplorationStateChangeListener(l: TouchExplorationStateChangeListener): Boolean = touchListeners.remove(l)

    fun sendAccessibilityEvent(event: AccessibilityEvent) {
        events.add(event)
        if (events.size > 64) events.removeAt(0)
        if (isEnabled()) for (s in ArrayList(sinks)) s.onEvent(event.source, event)
    }
    fun getRecommendedTimeoutMillis(originalTimeout: Int, uiContentFlags: Int): Int = originalTimeout
    fun getEnabledAccessibilityServiceList(feedbackTypeFlags: Int): List<Any> = emptyList()

    /** The host calls this when VoiceOver starts or stops. */
    internal fun voiceOverChanged() {
        val now = isEnabled()
        if (now == last) return
        last = now
        for (l in ArrayList(stateListeners)) l.onAccessibilityStateChanged(now)
        for (l in ArrayList(touchListeners)) l.onTouchExplorationStateChanged(now)
    }

    companion object {
        const val FLAG_CONTENT_ICONS = 1
        const val FLAG_CONTENT_TEXT = 2
        const val FLAG_CONTENT_CONTROLS = 4
        const val FEEDBACK_SPOKEN = 1
        const val FEEDBACK_ALL_MASK = -1

        private val instance = AccessibilityManager()
        internal fun shared(): AccessibilityManager = instance
        fun getInstance(context: Context): AccessibilityManager = instance
        internal fun deliver(context: Context, source: View, event: AccessibilityEvent) {
            if (event.source == null) event.source = source
            instance.sendAccessibilityEvent(event)
        }
        /** A property of `view` that a screen reader shows changed (a no-op while none runs). */
        internal fun contentChanged(view: View, changeType: Int) {
            if (instance.sinks.isEmpty() || !instance.isEnabled()) return
            for (s in ArrayList(instance.sinks)) s.onChanged(view, changeType)
        }
    }
}
