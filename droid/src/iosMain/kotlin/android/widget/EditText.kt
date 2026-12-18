package android.widget

import android.content.Context
import android.graphics.Rect
import android.text.Editable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import libri.droid.host.EditorOverlay

/**
 * An editable TextView. Its text is an [Editable] (with the InputFilters and TextWatchers of Android); typing goes through
 * a real UITextField or UITextView laid over its content box while the keyboard is up (see [EditorOverlay]), and every
 * change either way reaches the other. Not focused or with the keyboard down, the EditText draws its own text and hint.
 *
 * `text` is typed CharSequence (Kotlin cannot narrow a var's type); it always holds an Editable: [editableText].
 */
open class EditText(context: Context) : TextView(context) {
    private var selA = 0
    private var selB = 0
    private var fromNative = false
    private var cursorVisible = true
    private var showSoftInputOnFocus = true
    private var selectAllOnFocus = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        isLongClickable = true
        setGravity(Gravity.CENTER_VERTICAL or Gravity.START)
        setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        setText("", BufferType.EDITABLE)
    }

    val editableText: Editable get() = text as Editable
    fun getEditableText(): Editable = text as Editable

    override fun setText(text: CharSequence?, type: BufferType) = super.setText(text, BufferType.EDITABLE)

    // ------------------------------------------------------------------------------------------------ selection

    val selectionStart: Int get() = selA
    val selectionEnd: Int get() = selB
    fun getSelectionStart(): Int = selA
    fun getSelectionEnd(): Int = selB
    fun hasSelection(): Boolean = selA != selB

    fun setSelection(index: Int) = setSelection(index, index)

    fun setSelection(start: Int, stop: Int) {
        val n = text.length
        if (start < 0 || stop < 0 || start > n || stop > n) throw IndexOutOfBoundsException("setSpan ($start ... $stop) ends beyond length $n")
        selA = start
        selB = stop
        EditorOverlay.editableChanged(this)
    }

    fun selectAll() = setSelection(0, text.length)
    fun extendSelection(index: Int) = setSelection(selA, index)

    fun setCursorVisible(visible: Boolean) { cursorVisible = visible }
    fun isCursorVisible(): Boolean = cursorVisible
    fun setShowSoftInputOnFocus(show: Boolean) { showSoftInputOnFocus = show }
    fun getShowSoftInputOnFocus(): Boolean = showSoftInputOnFocus
    fun setSelectAllOnFocus(on: Boolean) { selectAllOnFocus = on }

    // ------------------------------------------------------------------------------------------------ native field sync

    /** The buffer was replaced by setText: the cursor starts at the beginning, as Android's movement method puts it. */
    override fun onTextSet(newText: CharSequence) {
        selA = 0
        selB = 0
        EditorOverlay.editableChanged(this)
    }

    /** The Editable was edited (from the app or from the native field): the cursor keeps its place in the text. */
    override fun onTextEdited(s: CharSequence?, start: Int, before: Int, count: Int) {
        val delta = count - before
        fun move(p: Int): Int = if (p >= start + before) p + delta else if (p > start) minOf(p, start + count) else p
        val n = text.length
        selA = move(selA).coerceIn(0, n)
        selB = move(selB).coerceIn(0, n)
        if (!fromNative) EditorOverlay.editableChanged(this)
    }


    /**
     * UIKit's field now holds `newText` with its cursor at [a, b]: the Editable takes the difference as one replace (so
     * its filters and watchers run) and the cursor follows. True when the Editable ended up different from `newText`
     * (a filter cut or refused it) and the field has to be rewritten; the cursor is then where the accepted text ends.
     */
    internal fun applyNativeText(newText: String, a: Int, b: Int): Boolean {
        val e = editableText
        val old = e.toString()
        if (old == newText) { applyNativeSelection(a, b); return false }
        var prefix = 0
        val limit = minOf(old.length, newText.length)
        while (prefix < limit && old[prefix] == newText[prefix]) prefix++
        var suffix = 0
        while (suffix < limit - prefix && old[old.length - 1 - suffix] == newText[newText.length - 1 - suffix]) suffix++
        // Never split a surrogate pair.
        if (prefix > 0 && prefix < old.length && old[prefix - 1].isHighSurrogate()) prefix--
        if (suffix > 0 && old.length - suffix < old.length && old[old.length - suffix].isLowSurrogate()) suffix--
        val oldEnd = old.length - suffix
        val replacement = newText.substring(prefix, newText.length - suffix)
        fromNative = true
        try {
            e.replace(prefix, oldEnd, replacement)
        } finally {
            fromNative = false
        }
        val result = e.toString()
        if (result == newText) {
            applyNativeSelection(a, b)
            return false
        }
        val inserted = result.length - (old.length - (oldEnd - prefix))
        val cursor = (prefix + maxOf(0, inserted)).coerceIn(0, result.length)
        selA = cursor
        selB = cursor
        return true
    }

    internal fun applyNativeSelection(a: Int, b: Int) {
        val n = text.length
        selA = a.coerceIn(0, n)
        selB = b.coerceIn(0, n)
    }

    override fun drawsOwnText(): Boolean = !EditorOverlay.isShowing(this)

    override fun onInputOptionsChanged() { EditorOverlay.optionsChanged(this) }

    // ------------------------------------------------------------------------------------------------ focus, keyboard, touch

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) EditorOverlay.blur(this)
        else if (selectAllOnFocus) selectAll()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        EditorOverlay.blur(this)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) EditorOverlay.blur(this)
    }

    override fun setEnabled(e: Boolean) {
        super.setEnabled(e)
        if (!e) EditorOverlay.blur(this) else EditorOverlay.optionsChanged(this)
    }

    /** A tap takes the focus and brings the keyboard up, as an Android EditText does. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val result = super.onTouchEvent(event)
        if (isEnabled && event.actionMasked == MotionEvent.ACTION_UP && event.x >= 0 && event.y >= 0 && event.x < width && event.y < height) {
            if (!isFocused) requestFocus()
            if (showSoftInputOnFocus) (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(this, 0)
        }
        return result || isEnabled
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.EditText"

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isEditable = true
    }
}
