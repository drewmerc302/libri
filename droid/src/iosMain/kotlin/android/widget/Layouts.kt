package android.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

// ---------------------------------------------------------------------------------------------------- FrameLayout

/** Children stacked on top of each other, each placed in the frame by its gravity. */
open class FrameLayout(context: Context) : ViewGroup(context) {
    open class LayoutParams : MarginLayoutParams {
        var gravity: Int = UNSPECIFIED_GRAVITY

        constructor(width: Int, height: Int) : super(width, height)
        constructor(width: Int, height: Int, gravity: Int) : super(width, height) { this.gravity = gravity }
        constructor(source: ViewGroup.LayoutParams) : super(source)
        constructor(source: MarginLayoutParams) : super(source)
        constructor(source: LayoutParams) : super(source as MarginLayoutParams) { gravity = source.gravity }

        companion object {
            const val UNSPECIFIED_GRAVITY = -1
            const val MATCH_PARENT = -1
            const val WRAP_CONTENT = -2
        }
    }

    var measureAllChildren: Boolean = false
    fun getMeasureAllChildren(): Boolean = measureAllChildren
    fun setMeasureAllChildren(v: Boolean) { measureAllChildren = v }
    var foregroundGravity: Int = Gravity.FILL
    fun getForegroundGravity(): Int = foregroundGravity
    fun setForegroundGravity(g: Int) { foregroundGravity = g }

    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    override fun generateLayoutParams(p: ViewGroup.LayoutParams): ViewGroup.LayoutParams = if (p is LayoutParams) p else if (p is MarginLayoutParams) LayoutParams(p) else LayoutParams(p)
    override fun checkLayoutParams(p: ViewGroup.LayoutParams?): Boolean = p is LayoutParams

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val count = childCount
        val measureMatchParent = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY || MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY
        val matchParentChildren = ArrayList<View>()
        var maxHeight = 0
        var maxWidth = 0
        var childState = 0
        for (i in 0 until count) {
            val child = getChildAt(i)!!
            if (measureAllChildren || child.visibility != GONE) {
                measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0)
                val lp = child.layoutParams as MarginLayoutParams
                maxWidth = max(maxWidth, child.measuredWidth + lp.leftMargin + lp.rightMargin)
                maxHeight = max(maxHeight, child.measuredHeight + lp.topMargin + lp.bottomMargin)
                childState = combineMeasuredStates(childState, child.getMeasuredState())
                if (measureMatchParent && (lp.width == ViewGroup.LayoutParams.MATCH_PARENT || lp.height == ViewGroup.LayoutParams.MATCH_PARENT)) matchParentChildren.add(child)
            }
        }
        maxWidth += paddingLeft + paddingRight
        maxHeight += paddingTop + paddingBottom
        maxHeight = max(maxHeight, getSuggestedMinimumHeight())
        maxWidth = max(maxWidth, getSuggestedMinimumWidth())
        setMeasuredDimension(
            resolveSizeAndState(maxWidth, widthMeasureSpec, childState),
            resolveSizeAndState(maxHeight, heightMeasureSpec, childState shl MEASURED_HEIGHT_STATE_SHIFT),
        )
        // Children that fill the parent are measured again once the frame's own size is known.
        if (matchParentChildren.size > 1) {
            for (child in matchParentChildren) {
                val lp = child.layoutParams as MarginLayoutParams
                val w = if (lp.width == ViewGroup.LayoutParams.MATCH_PARENT) {
                    MeasureSpec.makeMeasureSpec(max(0, measuredWidth - paddingLeft - paddingRight - lp.leftMargin - lp.rightMargin), MeasureSpec.EXACTLY)
                } else getChildMeasureSpec(widthMeasureSpec, paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin, lp.width)
                val h = if (lp.height == ViewGroup.LayoutParams.MATCH_PARENT) {
                    MeasureSpec.makeMeasureSpec(max(0, measuredHeight - paddingTop - paddingBottom - lp.topMargin - lp.bottomMargin), MeasureSpec.EXACTLY)
                } else getChildMeasureSpec(heightMeasureSpec, paddingTop + paddingBottom + lp.topMargin + lp.bottomMargin, lp.height)
                child.measure(w, h)
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        layoutChildren(left, top, right, bottom)
    }

    internal fun layoutChildren(left: Int, top: Int, right: Int, bottom: Int) {
        val parentLeft = paddingLeft
        val parentRight = right - left - paddingRight
        val parentTop = paddingTop
        val parentBottom = bottom - top - paddingBottom
        for (i in 0 until childCount) {
            val child = getChildAt(i)!!
            if (child.visibility == GONE) continue
            val lp = child.layoutParams as LayoutParams
            val w = child.measuredWidth
            val h = child.measuredHeight
            var gravity = lp.gravity
            if (gravity == -1) gravity = DEFAULT_CHILD_GRAVITY
            val abs = Gravity.getAbsoluteGravity(gravity, getLayoutDirection())
            val vertical = gravity and Gravity.VERTICAL_GRAVITY_MASK
            val childLeft = when (abs and Gravity.HORIZONTAL_GRAVITY_MASK) {
                Gravity.CENTER_HORIZONTAL -> parentLeft + (parentRight - parentLeft - w) / 2 + lp.leftMargin - lp.rightMargin
                Gravity.RIGHT -> parentRight - w - lp.rightMargin
                else -> parentLeft + lp.leftMargin
            }
            val childTop = when (vertical) {
                Gravity.TOP -> parentTop + lp.topMargin
                Gravity.CENTER_VERTICAL -> parentTop + (parentBottom - parentTop - h) / 2 + lp.topMargin - lp.bottomMargin
                Gravity.BOTTOM -> parentBottom - h - lp.bottomMargin
                else -> parentTop + lp.topMargin
            }
            child.layout(childLeft, childTop, childLeft + w, childTop + h)
        }
    }

    companion object {
        private const val DEFAULT_CHILD_GRAVITY = Gravity.TOP or Gravity.START
    }
}

// --------------------------------------------------------------------------------------------------- LinearLayout

/** Children in a row or a column, the leftover room shared out by weight. */
open class LinearLayout(context: Context) : ViewGroup(context) {
    open class LayoutParams : MarginLayoutParams {
        var weight: Float = 0f
        var gravity: Int = -1

        constructor(width: Int, height: Int) : super(width, height)
        constructor(width: Int, height: Int, weight: Float) : super(width, height) { this.weight = weight }
        constructor(source: ViewGroup.LayoutParams) : super(source)
        constructor(source: MarginLayoutParams) : super(source)
        constructor(source: LayoutParams) : super(source as MarginLayoutParams) { weight = source.weight; gravity = source.gravity }

        companion object {
            const val MATCH_PARENT = -1
            const val WRAP_CONTENT = -2
        }
    }

    private var orientationValue = HORIZONTAL
    private var gravityValue = Gravity.START or Gravity.TOP
    private var weightSumValue = -1f
    private var totalLength = 0
    private var dividerValue: Drawable? = null
    private var showDividersValue = SHOW_DIVIDER_NONE
    private var dividerPaddingValue = 0
    var isBaselineAligned: Boolean = true
    var isMeasureWithLargestChildEnabled: Boolean = false

    var orientation: Int
        get() = orientationValue
        set(value) { if (orientationValue != value) { orientationValue = value; requestLayout() } }
    fun getOrientation(): Int = orientationValue
    fun setOrientation(o: Int) { orientation = o }
    var gravity: Int
        get() = gravityValue
        set(value) { setGravity(value) }
    fun getGravity(): Int = gravityValue
    fun setGravity(g: Int) {
        var v = g
        if (v and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK == 0) v = v or Gravity.START
        if (v and Gravity.VERTICAL_GRAVITY_MASK == 0) v = v or Gravity.TOP
        if (gravityValue != v) { gravityValue = v; requestLayout() }
    }
    fun setHorizontalGravity(h: Int) { val g = h and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK; setGravity((gravityValue and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK.inv()) or g) }
    fun setVerticalGravity(v: Int) { val g = v and Gravity.VERTICAL_GRAVITY_MASK; setGravity((gravityValue and Gravity.VERTICAL_GRAVITY_MASK.inv()) or g) }
    var weightSum: Float
        get() = weightSumValue
        set(value) { weightSumValue = max(0f, value) }
    fun getWeightSum(): Float = weightSumValue
    fun setWeightSum(v: Float) { weightSum = v }
    fun isBaselineAligned(): Boolean = isBaselineAligned
    fun setBaselineAligned(v: Boolean) { isBaselineAligned = v }
    var dividerDrawable: Drawable?
        get() = dividerValue
        set(value) { dividerValue = value; requestLayout() }
    fun getDividerDrawable(): Drawable? = dividerValue
    fun setDividerDrawable(d: Drawable?) { dividerDrawable = d }
    var showDividers: Int
        get() = showDividersValue
        set(value) { showDividersValue = value; requestLayout() }
    fun getShowDividers(): Int = showDividersValue
    fun setShowDividers(v: Int) { showDividers = v }
    var dividerPadding: Int
        get() = dividerPaddingValue
        set(value) { dividerPaddingValue = value }

    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = when (orientationValue) {
        HORIZONTAL -> LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        else -> LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    override fun generateLayoutParams(p: ViewGroup.LayoutParams): ViewGroup.LayoutParams = if (p is LayoutParams) p else if (p is MarginLayoutParams) LayoutParams(p) else LayoutParams(p)
    override fun checkLayoutParams(p: ViewGroup.LayoutParams?): Boolean = p is LayoutParams

    private val vertical: Boolean get() = orientationValue == VERTICAL
    private fun hasDividerBefore(index: Int): Boolean {
        if (dividerValue == null) return false
        return when {
            index == childCount -> showDividersValue and SHOW_DIVIDER_END != 0
            index == 0 -> showDividersValue and SHOW_DIVIDER_BEGINNING != 0
            else -> showDividersValue and SHOW_DIVIDER_MIDDLE != 0 && (0 until index).any { getChildAt(it)!!.visibility != GONE }
        }
    }
    private fun dividerSize(): Int = if (vertical) (dividerValue?.intrinsicHeight ?: 0).coerceAtLeast(0) else (dividerValue?.intrinsicWidth ?: 0).coerceAtLeast(0)

    // The measure and layout below are written once over a "major" axis (the one children are stacked along) and a
    // "minor" one, so a row and a column share the same code.
    private fun majorSize(v: View) = if (vertical) v.measuredHeight else v.measuredWidth
    private fun minorSize(v: View) = if (vertical) v.measuredWidth else v.measuredHeight
    private fun majorAsk(lp: LayoutParams) = if (vertical) lp.height else lp.width
    private fun minorAsk(lp: LayoutParams) = if (vertical) lp.width else lp.height
    private fun setMajorAsk(lp: LayoutParams, v: Int) { if (vertical) lp.height = v else lp.width = v }
    private fun majorMargins(lp: LayoutParams) = if (vertical) lp.topMargin + lp.bottomMargin else lp.leftMargin + lp.rightMargin
    private fun minorMargins(lp: LayoutParams) = if (vertical) lp.leftMargin + lp.rightMargin else lp.topMargin + lp.bottomMargin
    private fun majorPadding() = if (vertical) paddingTop + paddingBottom else paddingLeft + paddingRight
    private fun minorPadding() = if (vertical) paddingLeft + paddingRight else paddingTop + paddingBottom

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val majorSpec = if (vertical) heightMeasureSpec else widthMeasureSpec
        val minorSpec = if (vertical) widthMeasureSpec else heightMeasureSpec
        val majorMode = MeasureSpec.getMode(majorSpec)
        val minorMode = MeasureSpec.getMode(minorSpec)
        val count = childCount
        var length = 0
        var maxMinor = 0
        var childState = 0
        var altMaxMinor = 0
        var weightedMaxMinor = 0
        var allFillMinor = true
        var totalWeight = 0f
        var matchMinor = false
        var skipped = false
        var usedByZeroWeighted = 0
        val dividerSize = dividerSize()
        for (i in 0 until count) {
            val child = getChildAt(i)!!
            if (child.visibility == GONE) continue
            if (hasDividerBefore(i)) length += dividerSize
            val lp = child.layoutParams as LayoutParams
            totalWeight += lp.weight
            val takesExcess = majorAsk(lp) == 0 && lp.weight > 0f
            if (majorMode == MeasureSpec.EXACTLY && takesExcess) {
                // Measured later, once the room left is known: only its margins count now.
                length = max(length, length + majorMargins(lp))
                skipped = true
            } else {
                if (takesExcess) setMajorAsk(lp, ViewGroup.LayoutParams.WRAP_CONTENT)
                val used = if (totalWeight == 0f) length else 0
                if (vertical) measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, used)
                else measureChildWithMargins(child, widthMeasureSpec, used, heightMeasureSpec, 0)
                val size = majorSize(child)
                if (takesExcess) { setMajorAsk(lp, 0); usedByZeroWeighted += size }
                length = max(length, length + size + majorMargins(lp))
            }
            var matchLocally = false
            if (minorMode != MeasureSpec.EXACTLY && minorAsk(lp) == ViewGroup.LayoutParams.MATCH_PARENT) { matchMinor = true; matchLocally = true }
            val margin = minorMargins(lp)
            val minor = minorSize(child) + margin
            maxMinor = max(maxMinor, minor)
            childState = combineMeasuredStates(childState, child.getMeasuredState())
            allFillMinor = allFillMinor && minorAsk(lp) == ViewGroup.LayoutParams.MATCH_PARENT
            val use = if (matchLocally) margin else minor
            if (lp.weight > 0f) weightedMaxMinor = max(weightedMaxMinor, use) else altMaxMinor = max(altMaxMinor, use)
        }
        if (hasDividerBefore(count)) length += dividerSize
        length += majorPadding()
        var majorSize = max(length, if (vertical) getSuggestedMinimumHeight() else getSuggestedMinimumWidth())
        val majorAndState = resolveSizeAndState(majorSize, majorSpec, 0)
        majorSize = majorAndState and MEASURED_SIZE_MASK
        // The room left over (or the room short) is shared by weight among the children that have one.
        var excess = majorSize - length + usedByZeroWeighted
        if (skipped || (totalWeight > 0f && excess != 0)) {
            var weightLeft = if (weightSumValue > 0f) weightSumValue else totalWeight
            length = 0
            for (i in 0 until count) {
                val child = getChildAt(i)!!
                if (child.visibility == GONE) continue
                if (hasDividerBefore(i)) length += dividerSize
                val lp = child.layoutParams as LayoutParams
                val w = lp.weight
                if (w > 0f) {
                    val share = (w * excess / weightLeft).toInt()
                    excess -= share
                    weightLeft -= w
                    val childMajor = if (majorAsk(lp) == 0 && majorMode == MeasureSpec.EXACTLY) share else majorSize(child) + share
                    val majorChildSpec = MeasureSpec.makeMeasureSpec(max(0, childMajor), MeasureSpec.EXACTLY)
                    val minorChildSpec = getChildMeasureSpec(minorSpec, minorPadding() + minorMargins(lp), minorAsk(lp))
                    if (vertical) child.measure(minorChildSpec, majorChildSpec) else child.measure(majorChildSpec, minorChildSpec)
                    childState = combineMeasuredStates(childState, child.getMeasuredState() and (MEASURED_STATE_MASK shr MEASURED_HEIGHT_STATE_SHIFT))
                }
                val margin = minorMargins(lp)
                val minor = minorSize(child) + margin
                maxMinor = max(maxMinor, minor)
                val matchLocally = minorMode != MeasureSpec.EXACTLY && minorAsk(lp) == ViewGroup.LayoutParams.MATCH_PARENT
                altMaxMinor = max(altMaxMinor, if (matchLocally) margin else minor)
                allFillMinor = allFillMinor && minorAsk(lp) == ViewGroup.LayoutParams.MATCH_PARENT
                length = max(length, length + majorSize(child) + majorMargins(lp))
            }
            if (hasDividerBefore(count)) length += dividerSize
            length += majorPadding()
        } else {
            altMaxMinor = max(altMaxMinor, weightedMaxMinor)
        }
        if (!allFillMinor && minorMode != MeasureSpec.EXACTLY) maxMinor = altMaxMinor
        maxMinor += minorPadding()
        maxMinor = max(maxMinor, if (vertical) getSuggestedMinimumWidth() else getSuggestedMinimumHeight())
        totalLength = length
        val minorAndState = resolveSizeAndState(maxMinor, minorSpec, childState)
        if (vertical) setMeasuredDimension(minorAndState, majorAndState) else setMeasuredDimension(majorAndState, minorAndState)
        // Children that asked to fill an unbounded minor axis are measured again at the size it came to.
        if (matchMinor) {
            val uniform = MeasureSpec.makeMeasureSpec(if (vertical) measuredWidth else measuredHeight, MeasureSpec.EXACTLY)
            for (i in 0 until count) {
                val child = getChildAt(i)!!
                if (child.visibility == GONE) continue
                val lp = child.layoutParams as LayoutParams
                if (minorAsk(lp) == ViewGroup.LayoutParams.MATCH_PARENT) {
                    val old = majorAsk(lp)
                    setMajorAsk(lp, majorSize(child))
                    if (vertical) measureChildWithMargins(child, uniform, 0, heightMeasureSpec, 0) else measureChildWithMargins(child, widthMeasureSpec, 0, uniform, 0)
                    setMajorAsk(lp, old)
                }
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val count = childCount
        val dividerSize = dividerSize()
        val minorSpace = if (vertical) (right - left) - paddingLeft - paddingRight else (bottom - top) - paddingTop - paddingBottom
        val abs = Gravity.getAbsoluteGravity(gravityValue, getLayoutDirection())
        var pos: Int
        if (vertical) {
            pos = when (gravityValue and Gravity.VERTICAL_GRAVITY_MASK) {
                Gravity.BOTTOM -> paddingTop + bottom - top - totalLength
                Gravity.CENTER_VERTICAL -> paddingTop + (bottom - top - totalLength) / 2
                else -> paddingTop
            }
        } else {
            pos = when (abs and Gravity.HORIZONTAL_GRAVITY_MASK) {
                Gravity.RIGHT -> paddingLeft + right - left - totalLength
                Gravity.CENTER_HORIZONTAL -> paddingLeft + (right - left - totalLength) / 2
                else -> paddingLeft
            }
        }
        val defaultMinor = if (vertical) (abs and Gravity.HORIZONTAL_GRAVITY_MASK) else (gravityValue and Gravity.VERTICAL_GRAVITY_MASK)
        for (i in 0 until count) {
            val child = getChildAt(i)!!
            if (child.visibility == GONE) continue
            if (hasDividerBefore(i)) pos += dividerSize
            val w = child.measuredWidth
            val h = child.measuredHeight
            val lp = child.layoutParams as LayoutParams
            val lg = lp.gravity
            if (vertical) {
                val g = Gravity.getAbsoluteGravity(if (lg < 0) defaultMinor else lg, getLayoutDirection()) and Gravity.HORIZONTAL_GRAVITY_MASK
                val childLeft = when (g) {
                    Gravity.CENTER_HORIZONTAL -> paddingLeft + (minorSpace - w) / 2 + lp.leftMargin - lp.rightMargin
                    Gravity.RIGHT -> (right - left) - paddingRight - w - lp.rightMargin
                    else -> paddingLeft + lp.leftMargin
                }
                pos += lp.topMargin
                child.layout(childLeft, pos, childLeft + w, pos + h)
                pos += h + lp.bottomMargin
            } else {
                val g = (if (lg < 0) defaultMinor else lg) and Gravity.VERTICAL_GRAVITY_MASK
                val childTop = when (g) {
                    Gravity.CENTER_VERTICAL -> paddingTop + (minorSpace - h) / 2 + lp.topMargin - lp.bottomMargin
                    Gravity.BOTTOM -> (bottom - top) - paddingBottom - h - lp.bottomMargin
                    else -> paddingTop + lp.topMargin
                }
                pos += lp.leftMargin
                child.layout(pos, childTop, pos + w, childTop + h)
                pos += w + lp.rightMargin
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val d = dividerValue ?: return
        for (i in 0..childCount) {
            if (!hasDividerBefore(i)) continue
            val size = dividerSize()
            val at = when {
                i == childCount -> getChildAt(childCount - 1)?.let { if (vertical) it.bottom else it.right } ?: 0
                else -> getChildAt(i)!!.let { if (vertical) it.top - size else it.left - size }
            }
            if (vertical) d.setBounds(paddingLeft + dividerPaddingValue, at, width - paddingRight - dividerPaddingValue, at + size)
            else d.setBounds(at, paddingTop + dividerPaddingValue, at + size, height - paddingBottom - dividerPaddingValue)
            d.draw(canvas)
        }
    }

    companion object {
        const val HORIZONTAL = 0
        const val VERTICAL = 1
        const val SHOW_DIVIDER_NONE = 0
        const val SHOW_DIVIDER_BEGINNING = 1
        const val SHOW_DIVIDER_MIDDLE = 2
        const val SHOW_DIVIDER_END = 4
    }
}
