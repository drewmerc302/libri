package android.view.inputmethod

import android.view.View
import libri.droid.host.EditorOverlay

/** What an editor asks of the keyboard (declared for the text widgets of a later layer; stored only). */
class EditorInfo {
    var inputType: Int = 0
    var imeOptions: Int = 0
    var privateImeOptions: String? = null
    var actionId: Int = 0
    var actionLabel: CharSequence? = null
    var initialSelStart: Int = -1
    var initialSelEnd: Int = -1
    var hintText: CharSequence? = null
    var label: CharSequence? = null

    companion object {
        const val IME_NULL = 0
        const val IME_ACTION_NONE = 1
        const val IME_ACTION_GO = 2
        const val IME_ACTION_SEARCH = 3
        const val IME_ACTION_SEND = 4
        const val IME_ACTION_NEXT = 5
        const val IME_ACTION_DONE = 6
        const val IME_FLAG_NO_EXTRACT_UI = 0x10000000
        const val IME_FLAG_NO_FULLSCREEN = 0x2000000
    }
}

/**
 * The keyboard: showing it for an [android.widget.EditText] puts a native UITextField or UITextView over that view and
 * makes it first responder (see libri.droid.host.EditorOverlay); hiding takes it down. The view keeps the focus, as on Android.
 */
class InputMethodManager internal constructor() {
    fun showSoftInput(view: View, flags: Int): Boolean = (view as? android.widget.EditText)?.let { EditorOverlay.show(it) } ?: false
    fun hideSoftInputFromWindow(windowToken: Any?, flags: Int): Boolean = EditorOverlay.hide()
    fun toggleSoftInput(showFlags: Int, hideFlags: Int) {
        if (EditorOverlay.isActive) EditorOverlay.hide()
        else (focusedEditor())?.let { EditorOverlay.show(it) }
    }
    fun restartInput(view: View) { (view as? android.widget.EditText)?.let { EditorOverlay.optionsChanged(it) } }
    fun isActive(): Boolean = EditorOverlay.isActive
    fun isActive(view: View): Boolean = (view as? android.widget.EditText)?.let { EditorOverlay.isShowing(it) } ?: false
    fun isAcceptingText(): Boolean = EditorOverlay.isActive
    fun updateSelection(view: View, selStart: Int, selEnd: Int, candidatesStart: Int, candidatesEnd: Int) {}

    private fun focusedEditor(): android.widget.EditText? = null

    companion object {
        const val SHOW_IMPLICIT = 1
        const val SHOW_FORCED = 2
        const val HIDE_IMPLICIT_ONLY = 1
        const val HIDE_NOT_ALWAYS = 2
        private val instance = InputMethodManager()
        internal fun shared() = instance
    }
}
