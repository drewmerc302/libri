package android.text

/** Text whose ranges carry markup objects (spans). */
interface Spanned : CharSequence {
    /** The spans overlapping [start, end) whose class is `type` (null: all), ordered by priority then insertion. */
    fun <T : Any> getSpans(start: Int, end: Int, type: Class<T>?): Array<T>
    fun getSpanStart(tag: Any?): Int
    fun getSpanEnd(tag: Any?): Int
    fun getSpanFlags(tag: Any?): Int
    /** The next offset after `start` (not past `limit`) where a span of class `type` (null: any) begins or ends. */
    fun nextSpanTransition(start: Int, limit: Int, type: Class<*>?): Int

    companion object {
        const val SPAN_POINT_MARK_MASK = 0x33
        const val SPAN_MARK_MARK = 0x11
        const val SPAN_MARK_POINT = 0x12
        const val SPAN_POINT_MARK = 0x21
        const val SPAN_POINT_POINT = 0x22
        const val SPAN_PARAGRAPH = 0x33
        const val SPAN_INCLUSIVE_EXCLUSIVE = SPAN_MARK_MARK
        const val SPAN_INCLUSIVE_INCLUSIVE = SPAN_MARK_POINT
        const val SPAN_EXCLUSIVE_EXCLUSIVE = SPAN_POINT_MARK
        const val SPAN_EXCLUSIVE_INCLUSIVE = SPAN_POINT_POINT
        const val SPAN_COMPOSING = 0x100
        const val SPAN_INTERMEDIATE = 0x200
        const val SPAN_USER_SHIFT = 24
        const val SPAN_USER = 0xFF shl SPAN_USER_SHIFT
        const val SPAN_PRIORITY_SHIFT = 16
        const val SPAN_PRIORITY = 0xFF shl SPAN_PRIORITY_SHIFT
    }
}

interface Spannable : Spanned {
    fun setSpan(what: Any?, start: Int, end: Int, flags: Int)
    fun removeSpan(what: Any?)

    open class Factory {
        open fun newSpannable(source: CharSequence): Spannable = SpannableString(source)

        companion object {
            private val instance = Factory()
            fun getInstance(): Factory = instance
        }
    }
}

/** Observes edits to an [Editable]; the watcher is a span of the editable (EditText adds them that way). */
interface TextWatcher {
    fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int)
    fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int)
    fun afterTextChanged(s: Editable?)
}

/** Vets a replacement before an [Editable] takes it: null keeps it as is, else the text to use in its place. */
interface InputFilter {
    fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int): CharSequence?

    class LengthFilter(private val max: Int) : InputFilter {
        fun getMax(): Int = max
        override fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int): CharSequence? {
            var keep = max - (dest.length - (dend - dstart))
            if (keep <= 0) return ""
            if (keep >= end - start) return null
            keep += start
            if (source[keep - 1].isHighSurrogate()) {
                --keep
                if (keep == start) return ""
            }
            return source.subSequence(start, keep)
        }
    }
}

interface Editable : CharSequence, Spannable {
    fun replace(st: Int, en: Int, source: CharSequence, start: Int, end: Int): Editable
    fun replace(st: Int, en: Int, text: CharSequence): Editable
    fun insert(where: Int, text: CharSequence, start: Int, end: Int): Editable
    fun insert(where: Int, text: CharSequence): Editable
    fun delete(st: Int, en: Int): Editable
    fun append(text: CharSequence): Editable
    fun append(text: CharSequence, start: Int, end: Int): Editable
    fun append(text: Char): Editable
    fun clear()
    fun clearSpans()
    fun setFilters(filters: Array<InputFilter>)
    fun getFilters(): Array<InputFilter>

    open class Factory {
        open fun newEditable(source: CharSequence): Editable = SpannableStringBuilder(source)

        companion object {
            private val instance = Factory()
            fun getInstance(): Factory = instance
        }
    }
}

/** android.text.InputType: only the constants. */
class InputType private constructor() {
    companion object {
        const val TYPE_MASK_CLASS = 0x0000000f
        const val TYPE_MASK_VARIATION = 0x00000ff0
        const val TYPE_MASK_FLAGS = 0x00fff000
        const val TYPE_NULL = 0
        const val TYPE_CLASS_TEXT = 1
        const val TYPE_TEXT_FLAG_CAP_CHARACTERS = 0x00001000
        const val TYPE_TEXT_FLAG_CAP_WORDS = 0x00002000
        const val TYPE_TEXT_FLAG_CAP_SENTENCES = 0x00004000
        const val TYPE_TEXT_FLAG_AUTO_CORRECT = 0x00008000
        const val TYPE_TEXT_FLAG_AUTO_COMPLETE = 0x00010000
        const val TYPE_TEXT_FLAG_MULTI_LINE = 0x00020000
        const val TYPE_TEXT_FLAG_IME_MULTI_LINE = 0x00040000
        const val TYPE_TEXT_FLAG_NO_SUGGESTIONS = 0x00080000
        const val TYPE_TEXT_VARIATION_NORMAL = 0
        const val TYPE_TEXT_VARIATION_URI = 0x10
        const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x20
        const val TYPE_TEXT_VARIATION_EMAIL_SUBJECT = 0x30
        const val TYPE_TEXT_VARIATION_SHORT_MESSAGE = 0x40
        const val TYPE_TEXT_VARIATION_LONG_MESSAGE = 0x50
        const val TYPE_TEXT_VARIATION_PERSON_NAME = 0x60
        const val TYPE_TEXT_VARIATION_POSTAL_ADDRESS = 0x70
        const val TYPE_TEXT_VARIATION_PASSWORD = 0x80
        const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x90
        const val TYPE_TEXT_VARIATION_WEB_EDIT_TEXT = 0xa0
        const val TYPE_TEXT_VARIATION_FILTER = 0xb0
        const val TYPE_TEXT_VARIATION_PHONETIC = 0xc0
        const val TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0xd0
        const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0xe0
        const val TYPE_CLASS_NUMBER = 2
        const val TYPE_NUMBER_FLAG_SIGNED = 0x1000
        const val TYPE_NUMBER_FLAG_DECIMAL = 0x2000
        const val TYPE_NUMBER_VARIATION_NORMAL = 0
        const val TYPE_NUMBER_VARIATION_PASSWORD = 0x10
        const val TYPE_CLASS_PHONE = 3
        const val TYPE_CLASS_DATETIME = 4
        const val TYPE_DATETIME_VARIATION_NORMAL = 0
        const val TYPE_DATETIME_VARIATION_DATE = 0x10
        const val TYPE_DATETIME_VARIATION_TIME = 0x20
    }
}
