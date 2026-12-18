package libri.droid.host

import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityNodeProvider

/** What a node is: a view, or one item of its provider. Views have no `equals`, so this is by identity. */
internal data class A11yKey(val view: View, val virtualId: Int)

/**
 * The accessibility tree of a window, built the way Android builds the node tree a screen reader walks: views that are
 * not shown, or that hide their subtree, are left out; a view is a node when it is important (as it says, or by what it
 * holds); a clickable container with no label of its own speaks the words of the views inside it, as TalkBack does, and
 * those views are not nodes of their own; a view with an [AccessibilityNodeProvider] adds its virtual items.
 * Nodes read their view live (a snapshot is kept for one tree generation, and at most 100 ms), so a text or a state that
 * changed is what VoiceOver gets asked for next.
 */
internal class A11yTree {
    /** Bumped by the bridge when what nodes read may have changed; a node asks its view again after that. */
    var generation = 0
    val nodes = ArrayList<A11yNode>()
    /** The shown views that have a pane title (a sheet, a drawer). */
    val panes = ArrayList<View>()
    /** The shown views that are live regions. */
    val liveViews = ArrayList<View>()

    fun build(root: View) {
        generation++
        nodes.clear()
        panes.clear()
        liveViews.clear()
        walk(root, null)
    }

    private fun walk(v: View, merger: A11yNode?) {
        if (nodes.size >= MAX_NODES) return
        if (v.visibility != View.VISIBLE || v.alpha <= 0f) return
        val imp = v.importantForAccessibility
        if (imp == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) return
        if (v.accessibilityPaneTitle != null) panes.add(v)
        if (v.accessibilityLiveRegion != View.ACCESSIBILITY_LIVE_REGION_NONE) liveViews.add(v)

        val node = A11yNode(this, v, AccessibilityNodeProvider.HOST_VIEW_ID, null)
        val info = node.info()
        val provider = v.getAccessibilityNodeProvider()
        val important = isImportant(v, imp, info)
        val actionable = A11yNode.actionable(info)

        if (merger != null && !actionable) {
            // Inside a clickable container: its words are the container's, and this view is not a stop of its own.
            if (important && node.ownLabel() != null) merger.merged.add(node)
            walkChildren(v, merger)
            return
        }

        var next = merger
        val virtualIds = if (provider == null) emptyList() else info.childRefs.filter { it.first === v && it.second != AccessibilityNodeProvider.HOST_VIEW_ID }.map { it.second }
        // A host with items is itself a stop only when it has words of its own (the page's label); one without is its items.
        val hostStop = important && node.ownLabel() != null || (important && virtualIds.isEmpty() && qualifies(node, info))
        if (hostStop && node.frame() != null) {
            nodes.add(node)
            if (actionable) next = node
        }
        for (id in virtualIds) walkVirtual(v, provider!!, id, node, HashSet())
        walkChildren(v, next)
    }

    private fun walkChildren(v: View, merger: A11yNode?) {
        if (v !is ViewGroup) return
        for (i in 0 until v.childCount) walk(v.getChildAt(i), merger)
    }

    private fun walkVirtual(v: View, provider: AccessibilityNodeProvider, id: Int, host: A11yNode, seen: HashSet<Int>) {
        if (!seen.add(id) || nodes.size >= MAX_NODES) return
        val node = A11yNode(this, v, id, host)
        val info = node.info()
        if (!info.isVisibleToUser) return
        if (qualifies(node, info) && node.frame() != null) nodes.add(node)
        for (c in info.childRefs) if (c.first === v && c.second != AccessibilityNodeProvider.HOST_VIEW_ID) walkVirtual(v, provider, c.second, node, seen)
    }

    private fun isImportant(v: View, imp: Int, info: AccessibilityNodeInfo): Boolean = when (imp) {
        View.IMPORTANT_FOR_ACCESSIBILITY_YES -> true
        View.IMPORTANT_FOR_ACCESSIBILITY_AUTO -> v.isImportantForAccessibility() || A11yNode.words(info.text) != null || A11yNode.words(info.contentDescription) != null || A11yNode.actionable(info)
        else -> false
    }

    /** Whether a node has anything to say or do: words, an action, a heading, a range or a field. */
    private fun qualifies(node: A11yNode, info: AccessibilityNodeInfo): Boolean =
        node.ownLabel() != null || node.merged.isNotEmpty() || A11yNode.actionable(info) || info.isHeading || info.isEditable || info.rangeInfo != null

    /** The words of everything shown inside `v` (a live region says its whole subtree). */
    fun spokenText(v: View): String? {
        val parts = ArrayList<String>()
        collectText(v, parts, 0)
        return parts.joinToString(", ").ifEmpty { null }
    }

    private fun collectText(v: View, out: MutableList<String>, depth: Int) {
        if (depth > 40 || v.visibility != View.VISIBLE) return
        if (v.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) return
        val info = v.createAccessibilityNodeInfo()
        val own = A11yNode.words(info.contentDescription) ?: A11yNode.words(info.text)
        if (own != null) out.add(own)
        if (v is ViewGroup) for (i in 0 until v.childCount) collectText(v.getChildAt(i), out, depth + 1)
    }

    companion object {
        const val MAX_NODES = 3000
    }
}

/** One stop of the tree: a view, or an item of the view's provider. */
internal class A11yNode(val tree: A11yTree, val view: View, val virtualId: Int, val parent: A11yNode?) {
    val key = A11yKey(view, virtualId)
    /** Views inside this one's clickable container that have no stop of their own: their words are this node's. */
    val merged = ArrayList<A11yNode>()

    private var snapshot: AccessibilityNodeInfo? = null
    private var stamp = -1
    private var at = 0L

    val isVirtual: Boolean get() = virtualId != AccessibilityNodeProvider.HOST_VIEW_ID

    fun info(): AccessibilityNodeInfo {
        val now = SystemClock.uptimeMillis()
        val s = snapshot
        if (s != null && stamp == tree.generation && now - at < TTL) return s
        val fresh = if (!isVirtual) view.createAccessibilityNodeInfo()
        else view.getAccessibilityNodeProvider()?.createAccessibilityNodeInfo(virtualId) ?: s ?: AccessibilityNodeInfo(view, virtualId)
        snapshot = fresh
        stamp = tree.generation
        at = now
        return fresh
    }

    /** The text this node has on its own: its description, or its words; a field has its hint (its text is its value). */
    fun ownLabel(): String? {
        val i = info()
        words(i.contentDescription)?.let { return it }
        if (i.isEditable) return words(i.hintText)
        return words(i.text)
    }

    /** What VoiceOver reads: the node's own words, else the words of the views it merges. */
    fun label(): String? = ownLabel() ?: merged.mapNotNull { it.ownLabel() }.joinToString(", ").ifEmpty { null }

    /** The state or content VoiceOver reads after the label. */
    fun value(): String? {
        val i = info()
        words(i.stateDescription)?.let { return it }
        i.rangeInfo?.let { return rangeText(it) }
        if (i.isEditable) return words(i.text)
        if (i.isCheckable && !i.isSelected && i.collectionItemInfo == null) {
            // (A checkable that is selected is a tab or a choice: the Selected trait says it.)
            val cls = i.className?.toString().orEmpty()
            val toggle = cls.contains("Switch") || cls.contains("Toggle")
            return if (toggle) (if (i.isChecked) "On" else "Off") else (if (i.isChecked) "Checked" else "Not checked")
        }
        return null
    }

    /** A hint is what the field says when it has text: the hint is its label then, and there is nothing more to say. */
    fun hint(): String? = null

    /** The node's visible frame in the window's pixels, or null when none of it is shown. */
    fun frame(): Rect? {
        val b = Rect()
        info().getBoundsInScreen(b)
        if (b.isEmpty()) return null
        val vis = Rect()
        if (!view.getGlobalVisibleRect(vis)) return null
        return if (b.intersect(vis)) b else null
    }

    /** Performs `action` on the view or on its provider's item; false when nobody takes it. */
    fun perform(action: Int, args: Bundle? = null): Boolean {
        val p = view.getAccessibilityNodeProvider()
        if (p != null) return p.performAction(virtualId, action, args)
        return if (isVirtual) false else view.performAccessibilityAction(action, args)
    }

    fun has(actionId: Int): Boolean = info().getActionList().any { it.id == actionId }

    /** The actions VoiceOver lists besides its own gestures: the app's own, and the ones iOS has no gesture for. */
    fun customActions(): List<AccessibilityAction> {
        val out = ArrayList<AccessibilityAction>()
        for (a in info().getActionList()) {
            val name = when (a.id) {
                AccessibilityNodeInfo.ACTION_LONG_CLICK -> a.label ?: "Long press"
                AccessibilityNodeInfo.ACTION_DISMISS -> a.label ?: "Dismiss"
                AccessibilityNodeInfo.ACTION_EXPAND -> a.label ?: "Expand"
                AccessibilityNodeInfo.ACTION_COLLAPSE -> a.label ?: "Collapse"
                AccessibilityAction.ACTION_CONTEXT_CLICK.id -> a.label ?: "More"
                else -> if (a.id in STANDARD) null else a.label
            }
            if (name != null) out.add(AccessibilityAction(a.id, name))
        }
        return out
    }

    companion object {
        /** Cheap enough to ask again for a focus and its value, short enough that a change by the app shows. */
        const val TTL = 100L

        /** The ids VoiceOver's own gestures cover, or that mean nothing to it. */
        val STANDARD = setOf(
            AccessibilityNodeInfo.ACTION_FOCUS, AccessibilityNodeInfo.ACTION_CLEAR_FOCUS, AccessibilityNodeInfo.ACTION_SELECT,
            AccessibilityNodeInfo.ACTION_CLEAR_SELECTION, AccessibilityNodeInfo.ACTION_CLICK, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
            AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY,
            AccessibilityNodeInfo.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_COPY, AccessibilityNodeInfo.ACTION_PASTE,
            AccessibilityNodeInfo.ACTION_CUT, AccessibilityNodeInfo.ACTION_SET_SELECTION, AccessibilityNodeInfo.ACTION_SET_TEXT,
            AccessibilityAction.ACTION_SHOW_ON_SCREEN.id, AccessibilityAction.ACTION_SCROLL_TO_POSITION.id,
            AccessibilityAction.ACTION_SCROLL_UP.id, AccessibilityAction.ACTION_SCROLL_DOWN.id, AccessibilityAction.ACTION_SCROLL_LEFT.id,
            AccessibilityAction.ACTION_SCROLL_RIGHT.id, AccessibilityAction.ACTION_SET_PROGRESS.id,
        )

        fun words(c: CharSequence?): String? = c?.toString()?.trim()?.takeIf { it.isNotEmpty() }

        /** A node you can act on: it takes taps, presses, toggles or slides. */
        fun actionable(i: AccessibilityNodeInfo): Boolean =
            i.isClickable || i.isLongClickable || i.isCheckable || i.isEditable || i.rangeInfo != null ||
                i.getActionList().any { it.id == AccessibilityNodeInfo.ACTION_CLICK || it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK || it.id == AccessibilityAction.ACTION_SET_PROGRESS.id }

        fun rangeText(r: AccessibilityNodeInfo.RangeInfo): String {
            return when (r.type) {
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT -> "${r.current.toInt()}%"
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT -> r.current.toInt().toString()
                else -> r.current.toString()
            }
        }
    }
}
