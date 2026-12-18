package android.text

object TextUtils {
    /** Pixels of width over `avail` that `ellipsize` still takes for fitting (float rounding of a text scaled to fill it). */
    private const val FIT_SLACK = 0.001f

    enum class TruncateAt { START, MIDDLE, END, MARQUEE, END_SMALL }

    private const val ELLIPSIS = "\u2026"

    fun isEmpty(str: CharSequence?): Boolean = str == null || str.isEmpty()

    fun equals(a: CharSequence?, b: CharSequence?): Boolean {
        if (a === b) return true
        if (a == null || b == null || a.length != b.length) return false
        if (a is String && b is String) return a == b
        for (i in 0 until a.length) if (a[i] != b[i]) return false
        return true
    }

    /** The length of `s` without the white space and control characters (<= U+0020) at both ends. */
    fun getTrimmedLength(s: CharSequence): Int {
        var start = 0
        var end = s.length - 1
        while (start <= end && s[start] <= ' ') start++
        while (end >= start && s[end] <= ' ') end--
        return end - start + 1
    }

    fun join(delimiter: CharSequence, tokens: Iterable<*>): String {
        val sb = StringBuilder()
        var first = true
        for (t in tokens) {
            if (first) first = false else sb.append(delimiter)
            sb.append(t)
        }
        return sb.toString()
    }

    fun join(delimiter: CharSequence, tokens: Array<out Any?>): String = join(delimiter, tokens.asIterable())

    fun htmlEncode(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            when (c) {
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '&' -> sb.append("&amp;")
                '\'' -> sb.append("&#39;")
                '"' -> sb.append("&quot;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /**
     * `text` itself when it fits `avail` pixels in `p`, else the text cut to fit with an ellipsis (U+2026) at the end,
     * the start or the middle, spans kept. The width is measured on `p` over the plain characters (spans that change
     * the size are not folded in). A width over `avail` by less than a thousandth of a pixel counts as fitting: a caller
     * that scaled its text to fill `avail` exactly (the kit's keys) lands a float rounding error over it, and the
     * words must not lose their last letters to it.
     */
    fun ellipsize(text: CharSequence, p: TextPaint, avail: Float, where: TruncateAt): CharSequence {
        val len = text.length
        if (len == 0) return text
        if (p.measureText(text, 0, len) <= avail + FIT_SLACK) return text
        val room = avail - p.measureText(ELLIPSIS)
        var left = 0
        var right = len
        if (room < 0f) {
            // All goes.
        } else when (where) {
            TruncateAt.START -> right = len - p.breakText(text, 0, len, false, room, null)
            TruncateAt.MIDDLE -> {
                right = len - p.breakText(text, 0, len, false, room / 2f, null)
                val used = p.measureText(text, right, len)
                left = p.breakText(text, 0, right, true, room - used, null)
            }
            else -> left = p.breakText(text, 0, len, true, room, null)
        }
        if (len - (right - left) == 0) return ""
        if (text !is Spanned) {
            val sb = StringBuilder(len + 1)
            sb.append(text, 0, left)
            sb.append(ELLIPSIS)
            sb.append(text, right, len)
            return sb.toString()
        }
        val out = SpannableStringBuilder()
        out.append(text, 0, left)
        out.append(ELLIPSIS)
        out.append(text, right, len)
        return out
    }
}
