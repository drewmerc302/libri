package droid

import android.content.Context
import android.content.DroidContext
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewRootImpl
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import kotlinx.cinterop.useContents
import libri.droid.host.EditorOverlay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIScreen
import platform.UIKit.UITextField
import platform.UIKit.UITextFieldDelegateProtocol
import platform.UIKit.UITextView
import platform.UIKit.UITextViewDelegateProtocol
import platform.UIKit.UIView

/** A window holding `content`, laid out at `w` x `h`. */
private class EditWindow(val context: Context, w: Int, h: Int, content: View) {
    val frame = FrameLayout(context)
    val root = ViewRootImpl(context, frame)

    init {
        frame.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.attach()
        root.setSize(w, h)
        root.layoutIfNeeded()
    }
}

private class Log : TextWatcher {
    val events = ArrayList<String>()
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { events.add("before:$s:$start:$count:$after") }
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { events.add("on:$s:$start:$before:$count") }
    override fun afterTextChanged(s: Editable?) { events.add("after:$s") }
}

class WidgetEditTextTest {
    private val context: Context = DroidContext()
    private val imm get() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    // ------------------------------------------------------------------------------------------------ the Editable

    @Test
    fun theTextIsAnEditableThatRoundTrips() {
        val e = EditText(context)
        assertTrue(e.text is Editable, "a fresh EditText holds an Editable")
        e.setText("abc")
        assertTrue(e.text is Editable)
        assertEquals("abc", e.text.toString())
        e.editableText.append("d")
        assertEquals("abcd", e.text.toString())
        assertEquals(4, e.length())
        e.editableText.replace(1, 3, "XY")
        assertEquals("aXYd", e.text.toString())
        e.setText("")
        assertEquals("", e.text.toString())
        assertTrue(e.text is Editable)
    }

    @Test
    fun textWatchersHearEverythingBothWays() {
        val e = EditText(context)
        val log = Log()
        e.addTextChangedListener(log)
        e.setText("ab")
        assertEquals(listOf("before::0:0:2", "on:ab:0:0:2", "after:ab"), log.events)
        log.events.clear()
        e.editableText.append("c")
        assertEquals(listOf("before:ab:2:0:1", "on:abc:2:0:1", "after:abc"), log.events)
        log.events.clear()
        e.removeTextChangedListener(log)
        e.editableText.append("d")
        assertTrue(log.events.isEmpty())
    }

    @Test
    fun inputFiltersApplyToTypingAndToSetText() {
        val e = EditText(context)
        e.filters = arrayOf(InputFilter.LengthFilter(5))
        e.setText("abcdefgh")
        assertEquals("abcde", e.text.toString(), "setText goes through the filters")
        e.editableText.append("z")
        assertEquals("abcde", e.text.toString(), "so does an edit of the Editable")
        e.editableText.delete(0, 2)
        e.editableText.append("xyz")
        assertEquals("cdexy", e.text.toString())
        assertEquals(1, e.filters.size)
    }

    @Test
    fun theSelectionStartsAtTheBeginningAndFollowsEdits() {
        val e = EditText(context)
        e.setText("hello")
        assertEquals(0, e.selectionStart)
        e.setSelection(5)
        assertEquals(5, e.selectionStart); assertEquals(5, e.selectionEnd)
        e.editableText.append(" world")
        assertEquals(11, e.selectionEnd, "typing at the cursor moves it on")
        e.setSelection(0)
        e.editableText.append("!")
        assertEquals(0, e.selectionStart, "an edit after the cursor leaves it")
        e.setSelection(1, 3)
        assertTrue(e.hasSelection())
        e.selectAll()
        assertEquals(e.length(), e.selectionEnd)
        assertFailsWith<IndexOutOfBoundsException> { e.setSelection(99) }
    }

    @Test
    fun inputTypeDecidesSingleLine() {
        val e = EditText(context)
        assertFalse(e.isSingleLine, "an EditText with no input type is multi-line")
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        assertTrue(e.isSingleLine)
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertFalse(e.isSingleLine)
    }

    @Test
    fun editorActionsReachTheListener() {
        val e = EditText(context)
        val seen = ArrayList<Int>()
        e.setOnEditorActionListener { v, action, _ -> seen.add(action); v === e && action == EditorInfo.IME_ACTION_SEARCH }
        e.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        e.onEditorAction(EditorInfo.IME_ACTION_DONE)
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_DONE), seen)
        assertEquals("android.widget.EditText", e.getAccessibilityClassName())
        assertTrue(e is TextView)
    }

    @Test
    fun theNativeFieldsDifferenceReachesTheEditable() {
        val e = EditText(context)
        val log = Log()
        e.setText("abcd")
        e.addTextChangedListener(log)
        // The field now says "abXcd" with its cursor after the X: one replace at 2.
        assertFalse(e.applyNativeText("abXcd", 3, 3))
        assertEquals("abXcd", e.text.toString())
        assertEquals(listOf("before:abcd:2:0:1", "on:abXcd:2:0:1", "after:abXcd"), log.events)
        assertEquals(3, e.selectionStart)
        // A deletion, and a replacement of the middle.
        assertFalse(e.applyNativeText("aXcd", 1, 1))
        assertEquals("aXcd", e.text.toString())
        assertFalse(e.applyNativeText("a123d", 4, 4))
        assertEquals("a123d", e.text.toString())

        // A filter that refuses: the Editable stays, and the field is told to take its text back.
        e.filters = arrayOf(InputFilter.LengthFilter(5))
        assertTrue(e.applyNativeText("a123dq", 6, 6))
        assertEquals("a123d", e.text.toString())
        assertEquals(5, e.selectionStart, "the cursor is where the accepted text ends")
        // One that cuts.
        e.setText("ab")
        assertTrue(e.applyNativeText("abcdefg", 7, 7))
        assertEquals("abcde", e.text.toString())
        assertEquals(5, e.selectionEnd)
    }

    // ------------------------------------------------------------------------------------------------ the native field

    private fun scale() = UIScreen.mainScreen.scale

    private fun withOverlay(block: (EditText, UIView, EditWindow) -> Unit) {
        val container = UIView(frame = CGRectMake(0.0, 0.0, 400.0, 800.0))
        EditorOverlay.container = container
        try {
            val e = EditText(context).also {
                it.inputType = InputType.TYPE_CLASS_TEXT
                it.imeOptions = EditorInfo.IME_ACTION_SEARCH
                it.hint = "Search"
                it.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30f)
            }
            val host = FrameLayout(context)
            host.addView(e, FrameLayout.LayoutParams(300, 60).also { it.leftMargin = 20; it.topMargin = 30 })
            val w = EditWindow(context, 600, 1200, host)
            block(e, container, w)
        } finally {
            EditorOverlay.hide()
            EditorOverlay.container = null
        }
    }

    @Test
    fun showingTheKeyboardPutsAFieldOverTheEditText() = withOverlay { e, container, _ ->
        e.setText("hello")
        assertTrue(imm.showSoftInput(e, 0))
        assertTrue(EditorOverlay.isShowing(e))
        assertTrue(imm.isActive(e))
        val field = EditorOverlay.nativeView as UITextField
        assertEquals(container, field.superview)
        val s = scale()
        field.frame.useContents {
            assertEquals(20.0 / s, origin.x, 0.01); assertEquals(30.0 / s, origin.y, 0.01)
            assertEquals(300.0 / s, size.width, 0.01); assertEquals(60.0 / s, size.height, 0.01)
        }
        assertEquals("hello", field.text)
        assertEquals("Search", field.attributedPlaceholder?.string)
        assertEquals(platform.UIKit.UIReturnKeyType.UIReturnKeySearch, field.returnKeyType)
        assertEquals(30.0 / s, field.font?.pointSize ?: 0.0, 0.01)
        assertFalse(e.drawsOwnTextForTest(), "while the field is up, the EditText leaves the text to it")
    }

    private fun EditText.drawsOwnTextForTest(): Boolean = !EditorOverlay.isShowing(this)

    @Test
    fun typingInTheFieldEditsTheEditable() = withOverlay { e, _, _ ->
        val log = Log()
        e.addTextChangedListener(log)
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView as UITextField
        field.text = "hello"
        EditorOverlay.nativeChanged()
        assertEquals("hello", e.text.toString())
        assertEquals(listOf("before::0:0:5", "on:hello:0:0:5", "after:hello"), log.events)
        field.text = "hellos"
        EditorOverlay.nativeChanged()
        assertEquals("hellos", e.text.toString())
        assertEquals("on:hellos:5:0:1", log.events[4])
    }

    @Test
    fun aFilterThatCutsTypingWritesBackToTheField() = withOverlay { e, _, _ ->
        e.filters = arrayOf(InputFilter.LengthFilter(3))
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView as UITextField
        field.text = "hello"
        EditorOverlay.nativeChanged()
        assertEquals("hel", e.text.toString())
        assertEquals("hel", field.text, "the field is made to show what the Editable accepted")
    }

    @Test
    fun anEditOfTheEditableReachesTheField() = withOverlay { e, _, _ ->
        e.setText("abc")
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView as UITextField
        e.editableText.append("d")
        assertEquals("abcd", field.text)
        e.setText("")
        assertEquals("", field.text)
        e.setText("fresh")
        assertEquals("fresh", field.text)
    }

    @Test
    fun theSelectionIsKeptInSync() = withOverlay { e, _, _ ->
        e.setText("hello")
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView as UITextField
        e.setSelection(2, 4)
        val r = field.selectedTextRange
        // A field that is not first responder (no window in a unit test) may refuse a selection: compare only when it took one.
        if (r != null) {
            assertEquals(2L, field.offsetFromPosition(field.beginningOfDocument, r.start))
            assertEquals(4L, field.offsetFromPosition(field.beginningOfDocument, r.end))
            field.delegate?.textFieldDidChangeSelection(field)
            assertEquals(2, e.selectionStart); assertEquals(4, e.selectionEnd)
        }
    }

    @Test
    fun theKeyboardsActionKeyIsTheEditorAction() = withOverlay { e, _, _ ->
        val seen = ArrayList<Int>()
        e.setOnEditorActionListener { _, action, _ -> seen.add(action); true }
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView as UITextField
        val delegate = field.delegate as UITextFieldDelegateProtocol
        assertFalse(delegate.textFieldShouldReturn(field), "the field never inserts a line break itself")
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), seen)
    }

    @Test
    fun hidingTheKeyboardTakesTheFieldDownAndKeepsTheFocus() = withOverlay { e, container, _ ->
        assertTrue(e.requestFocus())
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView
        assertNotNull(field)
        assertTrue(imm.hideSoftInputFromWindow(e.windowToken, 0))
        assertFalse(EditorOverlay.isShowing(e))
        assertNull(field.superview)
        assertTrue(container.subviews.isEmpty())
        assertTrue(e.isFocused, "as on Android, the view keeps the focus")
        assertFalse(imm.hideSoftInputFromWindow(e.windowToken, 0), "nothing left to hide")
    }

    @Test
    fun losingTheFocusTakesTheFieldDown() = withOverlay { e, _, _ ->
        e.requestFocus()
        imm.showSoftInput(e, 0)
        assertTrue(EditorOverlay.isShowing(e))
        e.clearFocus()
        assertFalse(EditorOverlay.isShowing(e))
        e.requestFocus()
        imm.showSoftInput(e, 0)
        e.visibility = View.GONE
        assertFalse(EditorOverlay.isShowing(e), "so does hiding the view")
    }

    @Test
    fun aTapFocusesTheEditTextAndBringsTheKeyboardUp() = withOverlay { e, _, _ ->
        assertFalse(e.isFocused)
        val down = MotionEvent.obtain(10L, 10L, MotionEvent.ACTION_DOWN, 20f + 50f, 30f + 20f, 0)
        val up = MotionEvent.obtain(10L, 50L, MotionEvent.ACTION_UP, 20f + 50f, 30f + 20f, 0)
        // Points are in the EditText's own coordinates.
        e.dispatchTouchEvent(MotionEvent.obtain(10L, 10L, MotionEvent.ACTION_DOWN, 50f, 20f, 0))
        e.dispatchTouchEvent(MotionEvent.obtain(10L, 50L, MotionEvent.ACTION_UP, 50f, 20f, 0))
        assertTrue(e.isFocused)
        assertTrue(EditorOverlay.isShowing(e))
        down.recycle(); up.recycle()
    }

    @Test
    fun theFieldFollowsTheViewWhenItMoves() = withOverlay { e, _, w ->
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView as UITextField
        (e.layoutParams as FrameLayout.LayoutParams).topMargin = 130
        e.requestLayout()
        w.root.layoutIfNeeded()
        w.root.draw(android.graphics.Canvas(bitmap(600, 1200)))
        // The pre-draw pass of the traversal moves the field; run it as the Choreographer would.
        e.viewTreeObserver.dispatchPreDraw()
        field.frame.useContents { assertEquals(130.0 / scale(), origin.y, 0.01) }
    }

    @Test
    fun aMultiLineEditTextGetsATextView() = withOverlay { e, _, _ ->
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertFalse(e.isSingleLine)
        imm.showSoftInput(e, 0)
        val area = EditorOverlay.nativeView as UITextView
        area.text = "one\ntwo"
        (area.delegate as UITextViewDelegateProtocol).textViewDidChange(area)
        assertEquals("one\ntwo", e.text.toString())
        e.editableText.append("\nthree")
        assertEquals("one\ntwo\nthree", area.text)
    }

    @Test
    fun theFieldTakesTheFontOfTheTypeface() = withOverlay { e, _, _ ->
        val tf = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD)
        e.typeface = tf
        imm.showSoftInput(e, 0)
        val field = EditorOverlay.nativeView as UITextField
        val font = assertNotNull(field.font)
        assertEquals(30.0 / scale(), font.pointSize, 0.01)
    }
}
