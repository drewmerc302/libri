package android.view

import android.graphics.Insets

/**
 * What the window leaves out of the app's room: per kind of bar, the edge sizes. On iOS the status bar and the home
 * indicator are the safe area's top and bottom (system bars), a notch or island is the cutout, the keyboard is the ime.
 */
class WindowInsets private constructor(
    private val visible: Map<Int, Insets>,
    private val ignoringVisibility: Map<Int, Insets>,
    private val shown: Int,
    private val consumed: Boolean,
) {
    constructor(src: WindowInsets) : this(src.visible, src.ignoringVisibility, src.shown, src.consumed)

    object Type {
        const val STATUS_BARS = 1
        const val NAVIGATION_BARS = 2
        const val CAPTION_BAR = 4
        const val IME = 8
        const val SYSTEM_GESTURES = 16
        const val MANDATORY_SYSTEM_GESTURES = 32
        const val TAPPABLE_ELEMENT = 64
        const val DISPLAY_CUTOUT = 128
        const val WINDOW_DECOR = 256
        const val ALL = 0x1FF

        fun statusBars(): Int = STATUS_BARS
        fun navigationBars(): Int = NAVIGATION_BARS
        fun captionBar(): Int = CAPTION_BAR
        fun ime(): Int = IME
        fun systemGestures(): Int = SYSTEM_GESTURES
        fun mandatorySystemGestures(): Int = MANDATORY_SYSTEM_GESTURES
        fun tappableElement(): Int = TAPPABLE_ELEMENT
        fun displayCutout(): Int = DISPLAY_CUTOUT
        fun systemBars(): Int = STATUS_BARS or NAVIGATION_BARS or CAPTION_BAR
    }

    private fun merge(map: Map<Int, Insets>, mask: Int): Insets {
        var r = Insets.NONE
        var bit = 1
        while (bit <= Type.WINDOW_DECOR) {
            if (mask and bit != 0) map[bit]?.let { r = Insets.max(r, it) }
            bit = bit shl 1
        }
        return r
    }

    fun getInsets(typeMask: Int): Insets = merge(visible, typeMask)
    fun getInsetsIgnoringVisibility(typeMask: Int): Insets = merge(ignoringVisibility, typeMask)
    fun isVisible(typeMask: Int): Boolean = typeMask and shown == typeMask
    fun isConsumed(): Boolean = consumed

    /** The camera or sensor housing, when the host knows it (null otherwise, as on a screen with none). */
    internal var cutoutValue: DisplayCutout? = null
    val displayCutout: DisplayCutout? get() = cutoutValue
    fun getDisplayCutout(): DisplayCutout? = cutoutValue

    @Deprecated("Use getInsets(Type.systemBars() | displayCutout())")
    fun getSystemWindowInsetLeft(): Int = getInsets(SYSTEM_AND_CUTOUT).left
    fun getSystemWindowInsetTop(): Int = getInsets(SYSTEM_AND_CUTOUT).top
    fun getSystemWindowInsetRight(): Int = getInsets(SYSTEM_AND_CUTOUT).right
    fun getSystemWindowInsetBottom(): Int = maxOf(getInsets(SYSTEM_AND_CUTOUT).bottom, getInsets(Type.IME).bottom)
    fun getStableInsetLeft(): Int = getInsetsIgnoringVisibility(SYSTEM_AND_CUTOUT).left
    fun getStableInsetTop(): Int = getInsetsIgnoringVisibility(SYSTEM_AND_CUTOUT).top
    fun getStableInsetRight(): Int = getInsetsIgnoringVisibility(SYSTEM_AND_CUTOUT).right
    fun getStableInsetBottom(): Int = getInsetsIgnoringVisibility(SYSTEM_AND_CUTOUT).bottom
    fun hasSystemWindowInsets(): Boolean = getInsets(SYSTEM_AND_CUTOUT) != Insets.NONE
    fun hasInsets(): Boolean = visible.values.any { it != Insets.NONE }

    fun consumeSystemWindowInsets(): WindowInsets = CONSUMED
    fun consumeStableInsets(): WindowInsets = this
    fun consumeDisplayCutout(): WindowInsets = this

    /** The insets with each edge made smaller by the given amounts (a view that took that much room). */
    fun inset(left: Int, top: Int, right: Int, bottom: Int): WindowInsets {
        fun shrink(i: Insets) = Insets.of(maxOf(0, i.left - left), maxOf(0, i.top - top), maxOf(0, i.right - right), maxOf(0, i.bottom - bottom))
        return WindowInsets(visible.mapValues { shrink(it.value) }, ignoringVisibility.mapValues { shrink(it.value) }, shown, false)
    }

    override fun equals(other: Any?): Boolean =
        other is WindowInsets && other.visible == visible && other.ignoringVisibility == ignoringVisibility && other.shown == shown && other.consumed == consumed

    override fun hashCode(): Int = visible.hashCode() * 31 + shown
    override fun toString(): String = "WindowInsets{systemBars=${getInsets(Type.systemBars())}, ime=${getInsets(Type.IME)}, cutout=${getInsets(Type.DISPLAY_CUTOUT)}}"

    class Builder() {
        private val visible = HashMap<Int, Insets>()
        private val ignoring = HashMap<Int, Insets>()
        private var shown = Type.ALL and Type.IME.inv()

        constructor(src: WindowInsets) : this() { visible.putAll(src.visible); ignoring.putAll(src.ignoringVisibility); shown = src.shown; cutout = src.cutoutValue }

        fun setInsets(typeMask: Int, insets: Insets): Builder { eachBit(typeMask) { visible[it] = insets }; return this }
        fun setInsetsIgnoringVisibility(typeMask: Int, insets: Insets): Builder { eachBit(typeMask) { ignoring[it] = insets }; return this }
        fun setVisible(typeMask: Int, v: Boolean): Builder { shown = if (v) shown or typeMask else shown and typeMask.inv(); return this }
        private var cutout: DisplayCutout? = null
        fun setDisplayCutout(c: DisplayCutout?): Builder { cutout = c; return this }
        fun build(): WindowInsets = WindowInsets(HashMap(visible), HashMap(ignoring), shown, false).also { it.cutoutValue = cutout }
        private fun eachBit(mask: Int, f: (Int) -> Unit) { var bit = 1; while (bit <= Type.WINDOW_DECOR) { if (mask and bit != 0) f(bit); bit = bit shl 1 } }
    }

    companion object {
        private val SYSTEM_AND_CUTOUT = Type.STATUS_BARS or Type.NAVIGATION_BARS or Type.CAPTION_BAR or Type.DISPLAY_CUTOUT
        val CONSUMED = WindowInsets(emptyMap(), emptyMap(), Type.ALL and Type.IME.inv(), true)
    }
}

/** What the window's top view asks of the system bars (the iOS host keeps the values; UIKit has no switch for them). */
class WindowInsetsController internal constructor() {
    interface OnControllableInsetsChangedListener {
        fun onControllableInsetsChanged(controller: WindowInsetsController, typeMask: Int)
    }

    private var appearance = 0
    private var behaviorValue = BEHAVIOR_DEFAULT
    internal var hidden = 0

    fun setSystemBarsAppearance(appearance: Int, mask: Int) { this.appearance = (this.appearance and mask.inv()) or (appearance and mask) }
    fun getSystemBarsAppearance(): Int = appearance
    var systemBarsAppearance: Int
        get() = appearance
        set(value) { appearance = value }
    fun hide(types: Int) { hidden = hidden or types }
    fun show(types: Int) { hidden = hidden and types.inv() }
    fun setSystemBarsBehavior(behavior: Int) { behaviorValue = behavior }
    fun getSystemBarsBehavior(): Int = behaviorValue
    var systemBarsBehavior: Int
        get() = behaviorValue
        set(value) { behaviorValue = value }

    companion object {
        const val APPEARANCE_OPAQUE_STATUS_BARS = 1
        const val APPEARANCE_OPAQUE_NAVIGATION_BARS = 2
        const val APPEARANCE_LOW_PROFILE_BARS = 4
        const val APPEARANCE_LIGHT_STATUS_BARS = 8
        const val APPEARANCE_LIGHT_NAVIGATION_BARS = 16
        const val BEHAVIOR_DEFAULT = 1
        const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2
    }
}
