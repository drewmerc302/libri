package android.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.text.LineBreaker
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.MovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The text widget: text (and a hint) laid out by droid's [StaticLayout] and drawn with it, with Android's measure rules
 * (wrap_content to the widest line, `maxLines`/`minLines`, ellipsize, gravity inside a larger box), compound drawables,
 * state-dependent colors and clickable spans through a [MovementMethod]. [EditText] adds the editing.
 */
open class TextView(context: Context) : View(context) {
    enum class BufferType { NORMAL, SPANNABLE, EDITABLE }

    fun interface OnEditorActionListener {
        fun onEditorAction(v: TextView, actionId: Int, event: KeyEvent?): Boolean
    }

    // ------------------------------------------------------------------------------------------------ state

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var buffer: CharSequence = ""
    private var bufferTypeValue = BufferType.NORMAL
    private var hintValue: CharSequence? = null

    private var textColorList: ColorStateList = ColorStateList.valueOf(DEFAULT_TEXT_COLOR)
    private var hintColorList: ColorStateList? = null
    private var linkColorList: ColorStateList? = null
    private var curTextColor = DEFAULT_TEXT_COLOR
    private var curHintColor = DEFAULT_HINT_COLOR
    private var curLinkColor = DEFAULT_LINK_COLOR
    private var highlightColorValue = DEFAULT_HIGHLIGHT

    private var gravityValue = Gravity.TOP or Gravity.START
    private var maxMode = LINES
    private var maxValue = Int.MAX_VALUE
    private var minMode = LINES
    private var minValue = 0
    private var maxWidthMode = PIXELS
    private var maxWidthValue = Int.MAX_VALUE
    private var minWidthMode = PIXELS
    private var minWidthValue = 0
    private var singleLineValue = false
    private var horizontallyScrolling = false
    private var ellipsizeValue: TextUtils.TruncateAt? = null
    private var includePadValue = true
    private var spacingMult = 1f
    private var spacingAdd = 0f
    private var breakStrategyValue = LineBreaker.BREAK_STRATEGY_SIMPLE
    private var hyphenationValue = LineBreaker.HYPHENATION_FREQUENCY_NONE
    private var movement: MovementMethod? = null
    private var linksClickableValue = true
    private var selectable = false
    private var filtersValue: Array<InputFilter> = emptyArray()
    private var inputTypeValue = InputType.TYPE_NULL
    private var imeOptionsValue = EditorInfo.IME_NULL
    private var editorListener: OnEditorActionListener? = null
    private val watchers = ArrayList<TextWatcher>()

    private var textLayout: Layout? = null
    private var hintLayout: Layout? = null
    private var layoutKey = 0
    private var layoutText: CharSequence? = null

    private class Drawables {
        val shown = arrayOfNulls<Drawable>(4) // left, top, right, bottom
        var padding = 0
    }
    private var drawables: Drawables? = null

    private val changeWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { sendBefore(s, start, count, after) }
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { handleTextChanged(s, start, before, count); sendOn(s, start, before, count) }
        override fun afterTextChanged(s: Editable?) { sendAfter(s) }
    }

    init {
        val dm = resources.displayMetrics
        textPaint.density = dm.density
        textPaint.textSize = 14f * dm.scaledDensity
        textPaint.color = curTextColor
        textPaint.linkColor = curLinkColor
    }

    // ------------------------------------------------------------------------------------------------ text

    var text: CharSequence
        get() = buffer
        set(value) { setText(value, bufferTypeValue) }
    fun getText(): CharSequence = buffer
    fun length(): Int = buffer.length

    fun setText(text: CharSequence?) = setText(text, bufferTypeValue)
    fun setText(resid: Int) = setText(resources.getString(resid))
    fun setText(chars: CharArray, start: Int, len: Int) = setText(chars.concatToString(start, start + len))

    open fun setText(text: CharSequence?, type: BufferType) {
        var t: CharSequence = text ?: ""
        for (f in filtersValue) f.filter(t, 0, t.length, EMPTY, 0, 0)?.let { t = it }
        val old = buffer
        val oldLength = old.length
        val needEditable = type == BufferType.EDITABLE || this is EditText || watchers.isNotEmpty()
        sendBefore(old, 0, oldLength, t.length)
        (old as? Spannable)?.removeSpan(changeWatcher)
        val made: CharSequence = when {
            needEditable -> makeEditable(t)
            type == BufferType.SPANNABLE || movement != null -> if (t is Spannable) t else SpannableString(t)
            else -> t
        }
        buffer = made
        bufferTypeValue = when {
            made is Editable -> BufferType.EDITABLE
            made is Spannable && (type == BufferType.SPANNABLE || movement != null) -> BufferType.SPANNABLE
            else -> BufferType.NORMAL
        }
        if (made is Spannable) made.setSpan(changeWatcher, 0, made.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        movement?.let { m -> (made as? Spannable)?.let { m.initialize(this, it) } }
        nullLayouts()
        requestLayout()
        invalidate()
        onTextSet(made)
        sendOn(made, 0, oldLength, made.length)
        onTextChanged(made, 0, oldLength, made.length)
        if (made is Editable) sendAfter(made)
    }

    /** The buffer a new text is stored in when it has to be editable: the Editable with the text's filters on it. */
    private fun makeEditable(t: CharSequence): Editable {
        val e = Editable.Factory.getInstance().newEditable(t)
        e.setFilters(filtersValue)
        return e
    }

    /** After the buffer was replaced (EditText syncs its native field here). */
    internal open fun onTextSet(newText: CharSequence) {}

    protected open fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {}

    private fun handleTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
        nullLayouts()
        requestLayout()
        invalidate()
        onTextEdited(s, start, before, count)
        onTextChanged(s, start, before, count)
    }

    /** The Editable was edited from the app side or from the native field. */
    internal open fun onTextEdited(s: CharSequence?, start: Int, before: Int, count: Int) {}

    private fun sendBefore(s: CharSequence?, start: Int, count: Int, after: Int) {
        if (watchers.isEmpty()) return
        for (w in ArrayList(watchers)) w.beforeTextChanged(s, start, count, after)
    }
    private fun sendOn(s: CharSequence?, start: Int, before: Int, count: Int) {
        if (watchers.isEmpty()) return
        for (w in ArrayList(watchers)) w.onTextChanged(s, start, before, count)
    }
    private fun sendAfter(s: Editable?) {
        if (watchers.isEmpty()) return
        for (w in ArrayList(watchers)) w.afterTextChanged(s)
    }

    fun addTextChangedListener(watcher: TextWatcher) {
        watchers.add(watcher)
        // A plain text turns editable once someone listens: the buffer is the one the watchers see.
        if (buffer !is Editable) setText(buffer, bufferTypeValue)
    }
    fun removeTextChangedListener(watcher: TextWatcher) { watchers.remove(watcher) }

    fun append(text: CharSequence) {
        val b = buffer
        if (b is Editable) b.append(text) else setText(SpannableStringBuilder(b).append(text), bufferTypeValue)
    }

    /** The locale the text is in (hyphenation and font choice follow it on Android; here it is kept for the app to read). */
    var textLocale: java.util.Locale = java.util.Locale.getDefault()
    fun getTextLocale(): java.util.Locale = textLocale
    fun setTextLocale(locale: java.util.Locale) { textLocale = locale }

    var hint: CharSequence?
        get() = hintValue
        set(value) { setHint(value) }
    fun getHint(): CharSequence? = hintValue
    open fun setHint(hint: CharSequence?) {
        hintValue = hint
        hintLayout = null
        requestLayout()
        invalidate()
    }
    fun setHint(resid: Int) = setHint(resources.getString(resid))

    // ------------------------------------------------------------------------------------------------ paint and look

    val paint: TextPaint get() = textPaint
    fun getPaint(): TextPaint = textPaint

    var typeface: Typeface?
        get() = textPaint.typeface
        set(value) { setTypeface(value) }
    fun getTypeface(): Typeface? = textPaint.typeface
    fun setTypeface(tf: Typeface?) {
        if (textPaint.typeface !== tf) { textPaint.typeface = tf; restyled() }
    }
    fun setTypeface(tf: Typeface?, style: Int) {
        setTypeface(if (style == 0) tf else Typeface.create(tf ?: Typeface.DEFAULT, style))
    }

    /** The size in pixels (as Android's getTextSize); assigning it sets scaled pixels, as setTextSize(float). */
    var textSize: Float
        get() = textPaint.textSize
        set(value) { setTextSize(TypedValue.COMPLEX_UNIT_SP, value) }
    fun getTextSize(): Float = textPaint.textSize
    fun setTextSize(size: Float) = setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    fun setTextSize(unit: Int, size: Float) {
        val px = TypedValue.applyDimension(unit, size, resources.displayMetrics)
        if (px != textPaint.textSize) { textPaint.textSize = px; restyled() }
    }

    var letterSpacing: Float
        get() = textPaint.letterSpacing
        set(value) { setLetterSpacing(value) }
    fun getLetterSpacing(): Float = textPaint.letterSpacing
    fun setLetterSpacing(v: Float) { if (v != textPaint.letterSpacing) { textPaint.letterSpacing = v; restyled() } }

    var fontFeatureSettings: String?
        get() = textPaint.fontFeatureSettings
        set(value) { setFontFeatureSettings(value) }
    fun getFontFeatureSettings(): String? = textPaint.fontFeatureSettings
    fun setFontFeatureSettings(s: String?) { if (s != textPaint.fontFeatureSettings) { textPaint.fontFeatureSettings = s; restyled() } }

    var fontVariationSettings: String?
        get() = textPaint.fontVariationSettings
        set(value) { setFontVariationSettings(value) }
    fun getFontVariationSettings(): String? = textPaint.fontVariationSettings
    fun setFontVariationSettings(s: String?): Boolean { textPaint.fontVariationSettings = s; restyled(); return true }

    var textScaleX: Float
        get() = textPaint.textScaleX
        set(value) { if (value != textPaint.textScaleX) { textPaint.textScaleX = value; restyled() } }
    fun getTextScaleX(): Float = textPaint.textScaleX
    fun setTextScaleX(v: Float) { textScaleX = v }

    private fun restyled() {
        nullLayouts()
        requestLayout()
        invalidate()
    }

    var includeFontPadding: Boolean
        get() = includePadValue
        set(value) { setIncludeFontPadding(value) }
    fun getIncludeFontPadding(): Boolean = includePadValue
    fun setIncludeFontPadding(on: Boolean) { if (includePadValue != on) { includePadValue = on; restyled() } }

    var breakStrategy: Int
        get() = breakStrategyValue
        set(value) { setBreakStrategy(value) }
    fun getBreakStrategy(): Int = breakStrategyValue
    fun setBreakStrategy(v: Int) { if (v != breakStrategyValue) { breakStrategyValue = v; restyled() } }

    var hyphenationFrequency: Int
        get() = hyphenationValue
        set(value) { setHyphenationFrequency(value) }
    fun getHyphenationFrequency(): Int = hyphenationValue
    fun setHyphenationFrequency(v: Int) { if (v != hyphenationValue) { hyphenationValue = v; restyled() } }

    val lineSpacingExtra: Float get() = spacingAdd
    val lineSpacingMultiplier: Float get() = spacingMult
    fun getLineSpacingExtra(): Float = spacingAdd
    fun getLineSpacingMultiplier(): Float = spacingMult
    fun setLineSpacing(add: Float, mult: Float) {
        if (spacingAdd != add || spacingMult != mult) { spacingAdd = add; spacingMult = mult; restyled() }
    }

    /** The line height in pixels: the font's height times the multiplier plus the extra (as Android's getLineHeight). */
    var lineHeight: Int
        get() = getLineHeight()
        set(value) { setLineHeight(value) }
    fun getLineHeight(): Int = Math_round_(textPaint.getFontMetricsInt(null) * spacingMult + spacingAdd)
    fun setLineHeight(px: Int) {
        val fontHeight = textPaint.getFontMetricsInt(null)
        if (px != fontHeight) setLineSpacing((px - fontHeight).toFloat(), 1f) else setLineSpacing(0f, 1f)
    }
    private fun Math_round_(f: Float): Int = kotlin.math.floor(f + 0.5f).toInt()

    var gravity: Int
        get() = gravityValue
        set(value) { setGravity(value) }
    fun getGravity(): Int = gravityValue
    open fun setGravity(g: Int) {
        var gr = g
        if (gr and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK == 0) gr = gr or Gravity.START
        if (gr and Gravity.VERTICAL_GRAVITY_MASK == 0) gr = gr or Gravity.TOP
        if (gr != gravityValue) { gravityValue = gr; nullLayouts(); requestLayout(); invalidate() }
    }

    // ---- colors

    fun setTextColor(color: Int) = setTextColor(ColorStateList.valueOf(color))
    fun setTextColor(colors: ColorStateList) { textColorList = colors; updateColors() }
    val textColors: ColorStateList get() = textColorList
    fun getTextColors(): ColorStateList = textColorList
    val currentTextColor: Int get() = curTextColor
    fun getCurrentTextColor(): Int = curTextColor

    fun setHintTextColor(color: Int) = setHintTextColor(ColorStateList.valueOf(color))
    fun setHintTextColor(colors: ColorStateList?) { hintColorList = colors; updateColors() }
    val hintTextColors: ColorStateList? get() = hintColorList
    fun getHintTextColors(): ColorStateList? = hintColorList
    val currentHintTextColor: Int get() = curHintColor
    fun getCurrentHintTextColor(): Int = curHintColor

    fun setLinkTextColor(color: Int) = setLinkTextColor(ColorStateList.valueOf(color))
    fun setLinkTextColor(colors: ColorStateList?) { linkColorList = colors; updateColors() }
    val linkTextColors: ColorStateList? get() = linkColorList
    fun getLinkTextColors(): ColorStateList? = linkColorList

    var highlightColor: Int
        get() = highlightColorValue
        set(value) { setHighlightColor(value) }
    fun getHighlightColor(): Int = highlightColorValue
    fun setHighlightColor(c: Int) { if (c != highlightColorValue) { highlightColorValue = c; invalidate() } }

    private fun updateColors() {
        val state = getDrawableState()
        curTextColor = textColorList.getColorForState(state, textColorList.defaultColor)
        val h = hintColorList
        curHintColor = if (h != null) h.getColorForState(state, h.defaultColor) else (curTextColor and 0x00FFFFFF) or (0x80 shl 24)
        val l = linkColorList
        curLinkColor = if (l != null) l.getColorForState(state, l.defaultColor) else DEFAULT_LINK_COLOR
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (textColorList.isStateful() || hintColorList?.isStateful() == true || linkColorList?.isStateful() == true) updateColors()
        drawables?.shown?.forEach { d -> if (d != null && d.isStateful()) invalidate() }
    }

    // ---- lines and widths

    var maxLines: Int
        get() = if (maxMode == LINES) maxValue else -1
        set(value) { setMaxLines(value) }
    fun getMaxLines(): Int = if (maxMode == LINES) maxValue else -1
    fun setMaxLines(n: Int) { maxMode = LINES; maxValue = n; restyled() }
    var minLines: Int
        get() = if (minMode == LINES) minValue else -1
        set(value) { setMinLines(value) }
    fun getMinLines(): Int = if (minMode == LINES) minValue else -1
    fun setMinLines(n: Int) { minMode = LINES; minValue = n; restyled() }
    fun setLines(n: Int) { maxMode = LINES; maxValue = n; minMode = LINES; minValue = n; restyled() }
    fun setMaxHeight(px: Int) { maxMode = PIXELS; maxValue = px; restyled() }
    fun setMinHeight(px: Int) { minMode = PIXELS; minValue = px; restyled() }
    fun setHeight(px: Int) { maxMode = PIXELS; minMode = PIXELS; maxValue = px; minValue = px; restyled() }
    var maxHeight: Int
        get() = if (maxMode == PIXELS) maxValue else -1
        set(value) { setMaxHeight(value) }
    fun getMaxHeight(): Int = if (maxMode == PIXELS) maxValue else -1
    var minHeight: Int
        get() = if (minMode == PIXELS) minValue else -1
        set(value) { setMinHeight(value) }
    fun getMinHeight(): Int = if (minMode == PIXELS) minValue else -1
    var maxWidth: Int
        get() = if (maxWidthMode == PIXELS) maxWidthValue else -1
        set(value) { setMaxWidth(value) }
    fun getMaxWidth(): Int = if (maxWidthMode == PIXELS) maxWidthValue else -1
    fun setMaxWidth(px: Int) { maxWidthMode = PIXELS; maxWidthValue = px; restyled() }
    var minWidth: Int
        get() = if (minWidthMode == PIXELS) minWidthValue else -1
        set(value) { setMinWidth(value) }
    fun getMinWidth(): Int = if (minWidthMode == PIXELS) minWidthValue else -1
    fun setMinWidth(px: Int) { minWidthMode = PIXELS; minWidthValue = px; restyled() }
    fun setWidth(px: Int) { maxWidthMode = PIXELS; minWidthMode = PIXELS; maxWidthValue = px; minWidthValue = px; restyled() }

    var ellipsize: TextUtils.TruncateAt?
        get() = ellipsizeValue
        set(value) { setEllipsize(value) }
    fun getEllipsize(): TextUtils.TruncateAt? = ellipsizeValue
    fun setEllipsize(where: TextUtils.TruncateAt?) { if (where != ellipsizeValue) { ellipsizeValue = where; restyled() } }

    var isSingleLine: Boolean
        get() = singleLineValue
        set(value) { setSingleLine(value) }
    fun isSingleLine(): Boolean = singleLineValue
    fun setSingleLine() = setSingleLine(true)
    open fun setSingleLine(single: Boolean) { applySingleLine(single) }
    internal fun applySingleLine(single: Boolean) {
        if (singleLineValue == single && horizontallyScrolling == single) return
        singleLineValue = single
        horizontallyScrolling = single
        if (single) setLines(1) else { maxMode = LINES; maxValue = Int.MAX_VALUE; minMode = LINES; minValue = 0 }
        restyled()
    }
    fun setHorizontallyScrolling(whether: Boolean) { if (horizontallyScrolling != whether) { horizontallyScrolling = whether; restyled() } }
    fun getHorizontallyScrolling(): Boolean = horizontallyScrolling

    // ---- compound drawables

    fun setCompoundDrawables(left: Drawable?, top: Drawable?, right: Drawable?, bottom: Drawable?) {
        val d = drawables ?: Drawables().also { drawables = it }
        val old = d.shown.toList()
        val now = listOf(left, top, right, bottom)
        for (i in 0 until 4) {
            if (old[i] != null && old[i] !== now[i]) old[i]!!.setCallback(null)
            d.shown[i] = now[i]
            now[i]?.setCallback(this)
        }
        requestLayout()
        invalidate()
    }
    fun setCompoundDrawablesWithIntrinsicBounds(left: Drawable?, top: Drawable?, right: Drawable?, bottom: Drawable?) {
        for (d in listOf(left, top, right, bottom)) d?.setBounds(0, 0, max(0, d.intrinsicWidth), max(0, d.intrinsicHeight))
        setCompoundDrawables(left, top, right, bottom)
    }
    fun setCompoundDrawablesWithIntrinsicBounds(left: Int, top: Int, right: Int, bottom: Int) =
        setCompoundDrawablesWithIntrinsicBounds(
            if (left != 0) context.getDrawable(left) else null, if (top != 0) context.getDrawable(top) else null,
            if (right != 0) context.getDrawable(right) else null, if (bottom != 0) context.getDrawable(bottom) else null,
        )
    val compoundDrawables: Array<Drawable?> get() = drawables?.shown?.copyOf() ?: arrayOfNulls(4)
    fun getCompoundDrawables(): Array<Drawable?> = compoundDrawables
    var compoundDrawablePadding: Int
        get() = drawables?.padding ?: 0
        set(value) { setCompoundDrawablePadding(value) }
    fun getCompoundDrawablePadding(): Int = drawables?.padding ?: 0
    fun setCompoundDrawablePadding(p: Int) {
        val d = drawables ?: Drawables().also { drawables = it }
        d.padding = p
        requestLayout()
        invalidate()
    }

    private fun drawableW(i: Int): Int = drawables?.shown?.get(i)?.bounds?.width() ?: 0
    private fun drawableH(i: Int): Int = drawables?.shown?.get(i)?.bounds?.height() ?: 0
    private fun has(i: Int) = drawables?.shown?.get(i) != null

    val compoundPaddingLeft: Int get() = paddingLeft + if (has(0)) drawableW(0) + (drawables?.padding ?: 0) else 0
    val compoundPaddingRight: Int get() = paddingRight + if (has(2)) drawableW(2) + (drawables?.padding ?: 0) else 0
    val compoundPaddingTop: Int get() = paddingTop + if (has(1)) drawableH(1) + (drawables?.padding ?: 0) else 0
    val compoundPaddingBottom: Int get() = paddingBottom + if (has(3)) drawableH(3) + (drawables?.padding ?: 0) else 0
    fun getCompoundPaddingLeft(): Int = compoundPaddingLeft
    fun getCompoundPaddingRight(): Int = compoundPaddingRight
    fun getCompoundPaddingTop(): Int = compoundPaddingTop
    fun getCompoundPaddingBottom(): Int = compoundPaddingBottom
    val totalPaddingLeft: Int get() = compoundPaddingLeft
    val totalPaddingRight: Int get() = compoundPaddingRight
    val totalPaddingTop: Int get() = compoundPaddingTop
    val totalPaddingBottom: Int get() = compoundPaddingBottom
    fun getTotalPaddingLeft(): Int = compoundPaddingLeft
    fun getTotalPaddingRight(): Int = compoundPaddingRight
    fun getTotalPaddingTop(): Int = compoundPaddingTop
    fun getTotalPaddingBottom(): Int = compoundPaddingBottom

    // ---- links, selection, input

    var movementMethod: MovementMethod?
        get() = movement
        set(value) { setMovementMethod(value) }
    fun getMovementMethod(): MovementMethod? = movement
    open fun setMovementMethod(method: MovementMethod?) {
        if (movement === method) return
        movement = method
        if (method != null && buffer !is Spannable) setText(buffer, BufferType.SPANNABLE)
        (buffer as? Spannable)?.let { s -> method?.initialize(this, s) }
        fixFocusableAndClickable()
    }
    internal open fun fixFocusableAndClickable() {
        val on = movement != null
        isFocusable = on
        isClickable = on
        isLongClickable = on
    }

    var linksClickable: Boolean
        get() = linksClickableValue
        set(value) { linksClickableValue = value }
    fun getLinksClickable(): Boolean = linksClickableValue
    fun setLinksClickable(on: Boolean) { linksClickableValue = on }

    fun setTextIsSelectable(selectable: Boolean) { this.selectable = selectable }
    fun isTextSelectable(): Boolean = selectable

    var filters: Array<InputFilter>
        get() = filtersValue
        set(value) { setFilters(value) }
    fun getFilters(): Array<InputFilter> = filtersValue
    open fun setFilters(filters: Array<InputFilter>) {
        filtersValue = filters
        (buffer as? Editable)?.setFilters(filters)
    }

    var inputType: Int
        get() = inputTypeValue
        set(value) { setInputType(value) }
    fun getInputType(): Int = inputTypeValue
    open fun setInputType(type: Int) {
        inputTypeValue = type
        val multi = type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        if (type != InputType.TYPE_NULL) applySingleLine(!multi)
        onInputOptionsChanged()
    }
    fun setRawInputType(type: Int) { inputTypeValue = type; onInputOptionsChanged() }

    var imeOptions: Int
        get() = imeOptionsValue
        set(value) { setImeOptions(value) }
    fun getImeOptions(): Int = imeOptionsValue
    fun setImeOptions(o: Int) { imeOptionsValue = o; onInputOptionsChanged() }

    internal open fun onInputOptionsChanged() {}

    fun setOnEditorActionListener(l: OnEditorActionListener?) { editorListener = l }

    /** The keyboard's action key (or its Return) was pressed: the listener first, then the default for the action. */
    open fun onEditorAction(actionCode: Int) {
        if (editorListener?.onEditorAction(this, actionCode, null) == true) return
        if (actionCode == EditorInfo.IME_ACTION_DONE || actionCode == EditorInfo.IME_ACTION_SEARCH ||
            actionCode == EditorInfo.IME_ACTION_GO || actionCode == EditorInfo.IME_ACTION_SEND
        ) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(windowToken, 0)
        }
    }

    // ------------------------------------------------------------------------------------------------ layout

    val layout: Layout? get() = textLayout
    fun getLayout(): Layout? = textLayout

    val lineCount: Int get() = textLayout?.lineCount ?: 0
    fun getLineCount(): Int = lineCount
    fun getLineBounds(line: Int, bounds: android.graphics.Rect?): Int {
        val l = textLayout ?: return 0
        val baseline = l.getLineBounds(line, bounds)
        val top = extendedPaddingTop() + textOffsetY()
        bounds?.offset(compoundPaddingLeft, top)
        return baseline + top
    }

    override fun getBaseline(): Int {
        val l = textLayout ?: return super.getBaseline()
        return extendedPaddingTop() + textOffsetY() + l.getLineBaseline(0)
    }

    private fun nullLayouts() { textLayout = null; hintLayout = null }

    private fun displayText(): CharSequence {
        val t = buffer
        if (!singleLineValue) return t
        var has = false
        for (i in 0 until t.length) if (t[i] == '\n') { has = true; break }
        if (!has) return t
        val b = SpannableStringBuilder(t)
        for (i in 0 until b.length) if (b[i] == '\n') b.replace(i, i + 1, " ")
        return b
    }

    private fun alignment(): Layout.Alignment {
        val g = Gravity.getAbsoluteGravity(gravityValue, 0) and Gravity.HORIZONTAL_GRAVITY_MASK
        return when (g) {
            Gravity.LEFT -> Layout.Alignment.ALIGN_NORMAL
            Gravity.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
            0, Gravity.CENTER_HORIZONTAL -> Layout.Alignment.ALIGN_CENTER
            else -> Layout.Alignment.ALIGN_NORMAL
        }
    }

    private fun styleKey(): Int {
        var h = textPaint.textSize.toBits()
        h = h * 31 + (textPaint.typeface?.hashCode() ?: 0)
        h = h * 31 + textPaint.letterSpacing.toBits()
        h = h * 31 + textPaint.wordSpacing.toBits()
        h = h * 31 + textPaint.textScaleX.toBits()
        h = h * 31 + (textPaint.fontFeatureSettings?.hashCode() ?: 0)
        h = h * 31 + (textPaint.fontVariationSettings?.hashCode() ?: 0)
        return h
    }

    private fun build(source: CharSequence, width: Int, ellipsisWidth: Int): Layout {
        val b = StaticLayout.Builder.obtain(source, 0, source.length, textPaint, max(0, width))
            .setAlignment(alignment())
            .setLineSpacing(spacingAdd, spacingMult)
            .setIncludePad(includePadValue)
            .setBreakStrategy(breakStrategyValue)
            .setHyphenationFrequency(hyphenationValue)
            .setMaxLines(if (maxMode == LINES) maxValue else Int.MAX_VALUE)
        if (ellipsizeValue != null) b.setEllipsize(ellipsizeValue).setEllipsizedWidth(max(0, ellipsisWidth))
        return b.build()
    }

    private fun makeLayouts(want: Int, ellipsisWidth: Int) {
        val shown = displayText()
        textLayout = build(shown, want, ellipsisWidth)
        layoutText = shown
        layoutKey = styleKey()
        val h = hintValue
        hintLayout = if (h != null && shown.isEmpty()) build(h, want, ellipsisWidth) else null
    }

    private fun desiredWidth(source: CharSequence): Float {
        if (source.isEmpty()) return 0f
        if (source is Spanned && source.getSpans(0, source.length, Any::class.java).isNotEmpty()) {
            val l = StaticLayout.Builder.obtain(source, 0, source.length, textPaint, VERY_WIDE).setIncludePad(includePadValue).build()
            var w = 0f
            for (i in 0 until l.lineCount) w = max(w, l.getLineWidth(i))
            return w
        }
        return Layout.getDesiredWidth(source, textPaint)
    }

    private fun cap(mode: Int, value: Int, spacing: Int): Int = if (mode == PIXELS) value else value * spacing

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        val shown = displayText()

        var width: Int
        if (widthMode == MeasureSpec.EXACTLY) {
            width = widthSize
        } else {
            var des = ceil(desiredWidth(shown)).toInt()
            val h = hintValue
            if (h != null && shown.isEmpty()) des = max(des, ceil(desiredWidth(h)).toInt())
            width = des + compoundPaddingLeft + compoundPaddingRight
            val dw = max(drawableW(1), drawableW(3))
            width = max(width, dw + paddingLeft + paddingRight)
            if (maxWidthMode == PIXELS) width = min(width, maxWidthValue)
            if (minWidthMode == PIXELS) width = max(width, minWidthValue)
            width = max(width, suggestedMinimumWidth())
            if (widthMode == MeasureSpec.AT_MOST) width = min(widthSize, width)
        }
        val avail = max(0, width - compoundPaddingLeft - compoundPaddingRight)
        val want = if (horizontallyScrolling) VERY_WIDE else avail
        val l = textLayout
        // Rebuilt when the text, the width or anything the text is drawn from changed (the app's fit-to-one-line moves the size on the paint).
        if (l == null || l.width != want || layoutText !== shown ||layoutKey != styleKey() || l.getEllipsizedWidth() != avail && ellipsizeValue != null) {
            makeLayouts(want, avail)
        }

        val height: Int
        if (heightMode == MeasureSpec.EXACTLY) {
            height = heightSize
        } else {
            val desired = desiredHeight()
            height = if (heightMode == MeasureSpec.AT_MOST) min(desired, heightSize) else desired
        }
        setMeasuredDimension(width, height)
    }

    private fun suggestedMinimumWidth(): Int = getSuggestedMinimumWidth()

    private fun desiredHeight(): Int {
        val layout = textLayout ?: return compoundPaddingTop + compoundPaddingBottom
        var lines = layout.lineCount
        val padding = compoundPaddingTop + compoundPaddingBottom
        var desired = layout.height
        desired = max(desired, max(drawableH(0), drawableH(2)))
        desired += padding
        if (maxMode == LINES) {
            if (lines > maxValue) {
                desired = layout.getLineTop(maxValue)
                desired = max(desired, max(drawableH(0), drawableH(2))) + padding
                lines = maxValue
            }
        } else {
            desired = min(desired, maxValue)
        }
        if (minMode == LINES) {
            if (lines < minValue) desired += getLineHeight() * (minValue - lines)
        } else {
            desired = max(desired, minValue)
        }
        return max(desired, getSuggestedMinimumHeight())
    }

    private fun extendedPaddingTop(): Int = compoundPaddingTop
    private fun extendedPaddingBottom(): Int = compoundPaddingBottom

    /** How far the text block sits below its padding top: the vertical gravity inside a box taller than the text. */
    internal fun textOffsetY(): Int {
        val l = textActiveLayout() ?: return 0
        val v = gravityValue and Gravity.VERTICAL_GRAVITY_MASK
        if (v == Gravity.TOP) return 0
        var layoutHeight = l.height
        if (maxMode == LINES && l.lineCount > maxValue) layoutHeight = l.getLineTop(maxValue)
        val box = height - extendedPaddingTop() - extendedPaddingBottom()
        if (layoutHeight >= box) return 0
        return if (v == Gravity.BOTTOM) box - layoutHeight else (box - layoutHeight) shr 1
    }

    private fun textActiveLayout(): Layout? = if (buffer.isEmpty() && hintLayout != null) hintLayout else textLayout

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // A box laid out to another width than it was measured at (a parent that re-lays) gets the layout for its real width.
        val avail = max(0, w - compoundPaddingLeft - compoundPaddingRight)
        val l = textLayout
        if (l != null && !horizontallyScrolling && l.width != avail) makeLayouts(avail, avail)
    }

    // ------------------------------------------------------------------------------------------------ draw

    /** Whether the owner draws the text itself (EditText while its native field is up). */
    internal open fun drawsOwnText(): Boolean = true

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawCompounds(canvas)
        if (!drawsOwnText()) return
        if (textLayout == null) {
            val avail = max(0, width - compoundPaddingLeft - compoundPaddingRight)
            makeLayouts(if (horizontallyScrolling) VERY_WIDE else avail, avail)
        }
        val showHint = buffer.isEmpty() && hintLayout != null
        val l = (if (showHint) hintLayout else textLayout) ?: return
        textPaint.color = if (showHint) curHintColor else curTextColor
        textPaint.linkColor = curLinkColor
        textPaint.drawableState = getDrawableState()
        val save = canvas.save()
        val sx = scrollX
        val sy = scrollY
        canvas.clipRect(
            (compoundPaddingLeft + sx).toFloat(), (if (sy == 0) 0 else extendedPaddingTop() + sy).toFloat(),
            (width - compoundPaddingRight + sx).toFloat(), (height + sy - (if (sy == 0) 0 else extendedPaddingBottom())).toFloat(),
        )
        canvas.translate((compoundPaddingLeft).toFloat(), (extendedPaddingTop() + textOffsetY()).toFloat())
        l.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawCompounds(canvas: Canvas) {
        val d = drawables ?: return
        val l = d.shown[0]; val t = d.shown[1]; val r = d.shown[2]; val b = d.shown[3]
        val cLeft = compoundPaddingLeft; val cRight = compoundPaddingRight
        val cTop = compoundPaddingTop; val cBottom = compoundPaddingBottom
        val vspace = height - cBottom - cTop
        val hspace = width - cRight - cLeft
        if (l != null) {
            canvas.save()
            canvas.translate((paddingLeft + scrollX).toFloat(), (scrollY + cTop + (vspace - l.bounds.height()) / 2).toFloat())
            l.draw(canvas)
            canvas.restore()
        }
        if (r != null) {
            canvas.save()
            canvas.translate((scrollX + width - paddingRight - r.bounds.width()).toFloat(), (scrollY + cTop + (vspace - r.bounds.height()) / 2).toFloat())
            r.draw(canvas)
            canvas.restore()
        }
        if (t != null) {
            canvas.save()
            canvas.translate((scrollX + cLeft + (hspace - t.bounds.width()) / 2).toFloat(), (paddingTop + scrollY).toFloat())
            t.draw(canvas)
            canvas.restore()
        }
        if (b != null) {
            canvas.save()
            canvas.translate((scrollX + cLeft + (hspace - b.bounds.width()) / 2).toFloat(), (scrollY + height - paddingBottom - b.bounds.height()).toFloat())
            b.draw(canvas)
            canvas.restore()
        }
    }

    override fun invalidateDrawable(who: Drawable) {
        if (drawables?.shown?.any { it === who } == true) invalidate() else super.invalidateDrawable(who)
    }

    // ------------------------------------------------------------------------------------------------ touch

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val result = super.onTouchEvent(event)
        val m = movement
        val b = buffer
        if (m != null && b is Spannable && textLayout != null && isEnabled) {
            if (m.onTouchEvent(this, b, event)) return true
        }
        return result
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.TextView"

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (info.text == null) info.text = buffer
        info.hintText = hintValue
    }

    companion object {
        private const val LINES = 1
        private const val PIXELS = 2
        private const val VERY_WIDE = 1024 * 1024
        private const val DEFAULT_TEXT_COLOR = 0xFF000000.toInt()
        private const val DEFAULT_HINT_COLOR = 0x80000000.toInt()
        private const val DEFAULT_LINK_COLOR = 0xFF1A73E8.toInt()
        private const val DEFAULT_HIGHLIGHT = 0x6633B5E5
        private val EMPTY: Spanned = SpannableString("")
    }
}

/** A TextView that takes taps: centered text, clickable and focusable. */
open class Button(context: Context) : TextView(context) {
    init {
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
}
