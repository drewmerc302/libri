package libri.droid.host

import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.EditText
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CValue
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.interpretObjCPointerOrNull
import platform.Foundation.NSMutableArray
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import platform.CoreGraphics.CGRect
import platform.UIKit.UIAccessibilityCustomAction
import platform.UIKit.UIAccessibilityElement
import platform.UIKit.UIAccessibilityTraitAdjustable
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIAccessibilityTraitHeader
import platform.UIKit.UIAccessibilityTraitImage
import platform.UIKit.UIAccessibilityTraitNotEnabled
import platform.UIKit.UIAccessibilityTraitSearchField
import platform.UIKit.UIAccessibilityTraitSelected
import platform.UIKit.UIAccessibilityTraitStaticText
import platform.UIKit.UIView
import platform.UIKit.isAccessibilityElement
import platform.UIKit.setAccessibilityCustomActionsBlock
import platform.objc.class_addMethod
import platform.objc.object_getClass
import platform.objc.sel_registerName

/**
 * Adds to a Kotlin subclass the Objective-C methods that UIKit declares on NSObject (a category, which Kotlin cannot
 * override): VoiceOver finds them by selector, so the class gets them from the runtime. Once per class.
 */
internal object A11yObjC {
    private var elementDone = false
    private var rootDone = false

    private fun add(instance: Any, selector: String, types: String, imp: COpaquePointer) {
        val cls = object_getClass(instance) ?: return
        class_addMethod(cls, sel_registerName(selector), imp.reinterpret(), types)
    }

    fun installElement(instance: A11yElement) {
        if (elementDone) return
        elementDone = true
        add(instance, "accessibilityActivate", "B@:", staticCFunction<COpaquePointer?, COpaquePointer?, Boolean> { self, _ ->
            runCatching { element(self)?.activate() }.getOrNull() ?: false
        })
        add(instance, "accessibilityIncrement", "v@:", staticCFunction<COpaquePointer?, COpaquePointer?, Unit> { self, _ ->
            runCatching { element(self)?.adjust(1) }
        })
        add(instance, "accessibilityDecrement", "v@:", staticCFunction<COpaquePointer?, COpaquePointer?, Unit> { self, _ ->
            runCatching { element(self)?.adjust(-1) }
        })
        add(instance, "accessibilityScroll:", "B@:q", staticCFunction<COpaquePointer?, COpaquePointer?, Long, Boolean> { self, _, direction ->
            runCatching { element(self)?.scroll(direction) }.getOrNull() ?: false
        })
        add(instance, "accessibilityElementDidBecomeFocused", "v@:", staticCFunction<COpaquePointer?, COpaquePointer?, Unit> { self, _ ->
            runCatching { element(self)?.focusChanged(true) }
        })
        add(instance, "accessibilityElementDidLoseFocus", "v@:", staticCFunction<COpaquePointer?, COpaquePointer?, Unit> { self, _ ->
            runCatching { element(self)?.focusChanged(false) }
        })
    }

    fun installRoot(instance: A11yRootView) {
        if (rootDone) return
        rootDone = true
        add(instance, "accessibilityElements", "@@:", staticCFunction<COpaquePointer?, COpaquePointer?, COpaquePointer?> { self, _ ->
            runCatching { root(self)?.elementsArray()?.objcPtr()?.let { interpretCPointer<COpaque>(it) } }.getOrNull()
        })
        add(instance, "accessibilityPerformEscape", "B@:", staticCFunction<COpaquePointer?, COpaquePointer?, Boolean> { self, _ ->
            runCatching { root(self)?.escape() }.getOrNull() ?: false
        })
    }

    private fun element(self: COpaquePointer?): A11yElement? = self?.let { interpretObjCPointerOrNull<A11yElement>(it.rawValue) }
    private fun root(self: COpaquePointer?): A11yRootView? = self?.let { interpretObjCPointerOrNull<A11yRootView>(it.rawValue) }
}

/** The view that holds the window: its accessibility elements are the droid tree, and VoiceOver's two-finger Z is "back". */
internal class A11yRootView : UIView(frame = platform.CoreGraphics.CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    var bridge: A11yBridge? = null

    init {
        isAccessibilityElement = false
        A11yObjC.installRoot(this)
    }

    fun escape(): Boolean = bridge?.back() ?: false

    private var last: NSMutableArray? = null

    /** The elements as UIKit reads them, built when asked (kept until the next ask, so the autoreleased result stays valid). */
    fun elementsArray(): NSMutableArray? {
        val b = bridge ?: return null
        val a = NSMutableArray()
        for (e in b.elements()) a.addObject(e)
        last = a
        return a
    }
}

/** One stop VoiceOver can focus: reads its node from the droid view each time it is asked, and acts on it. */
internal class A11yElement(container: Any, var node: A11yNode, val bridge: A11yBridge) : UIAccessibilityElement(container) {
    init {
        A11yObjC.installElement(this)
        setAccessibilityCustomActionsBlock { customActions() }
    }

    override fun isAccessibilityElement(): Boolean = true
    override fun accessibilityLabel(): String? = node.label()
    override fun accessibilityValue(): String? = node.value()
    override fun accessibilityHint(): String? = node.hint()
    override fun accessibilityTraits(): ULong = traits(node)
    override fun accessibilityFrame(): CValue<CGRect> = bridge.screenFrame(node)

    fun activate(): Boolean = bridge.activate(this)
    fun adjust(direction: Int) { bridge.adjust(node, direction) }
    fun scroll(direction: Long): Boolean = bridge.scroll(node, direction)
    fun focusChanged(gained: Boolean) { bridge.focusChanged(node, gained) }

    fun customActions(): List<UIAccessibilityCustomAction> = node.customActions().map { a ->
        UIAccessibilityCustomAction(name = a.label.toString(), actionHandler = { _ -> bridge.performCustom(node, a.id) })
    }

    companion object {
        /** VoiceOver's traits for a node, from its role, state and actions. */
        fun traits(node: A11yNode): ULong {
            val i = node.info()
            val cls = i.className?.toString().orEmpty()
            var t = 0uL
            val adjustable = i.rangeInfo != null || node.has(AccessibilityAction.ACTION_SET_PROGRESS.id)
            val field = i.isEditable
            val acts = A11yNode.actionable(i)
            if (i.isHeading) t = t or UIAccessibilityTraitHeader
            if (adjustable) t = t or UIAccessibilityTraitAdjustable
            if (!i.isEnabled) t = t or UIAccessibilityTraitNotEnabled
            if (i.isSelected) t = t or UIAccessibilityTraitSelected
            if (field) {
                if ((node.view as? EditText)?.imeOptions == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) t = t or UIAccessibilityTraitSearchField
            } else if (!adjustable && (acts || cls.endsWith("Button") || i.isCheckable)) {
                t = t or UIAccessibilityTraitButton
            } else if (!adjustable && cls.endsWith("ImageView")) {
                t = t or UIAccessibilityTraitImage
            } else if (!adjustable && node.label() != null) {
                t = t or UIAccessibilityTraitStaticText
            }
            return t
        }
    }
}
