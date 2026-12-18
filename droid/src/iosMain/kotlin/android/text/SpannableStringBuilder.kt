package android.text

/**
 * Mutable text with spans. Span bookkeeping follows Android's documented rules: the start and end flags decide whether
 * text inserted exactly at an edge joins the span (INCLUSIVE) or not (EXCLUSIVE); a span emptied by a deletion goes if it
 * is EXCLUSIVE_EXCLUSIVE and stays (empty) otherwise; getSpans orders by priority (higher first) then insertion.
 */
class SpannableStringBuilder : CharSequence, Editable {
    private class Rec(val what: Any, var start: Int, var end: Int, var flags: Int, val order: Int)

    private val sb = StringBuilder()
    private val recs = ArrayList<Rec>()
    private var orderCounter = 0
    private var filters: Array<InputFilter> = emptyArray()

    constructor()
    constructor(text: CharSequence) : this(text, 0, text.length)
    constructor(text: CharSequence, start: Int, end: Int) {
        if (start < 0 || end > text.length || start > end) throw IndexOutOfBoundsException("$start..$end of ${text.length}")
        // Not text.subSequence: for a SpannableStringBuilder that is this constructor again.
        if (text is String) sb.append(text, start, end) else for (i in start until end) sb.append(text[i])
        if (text is Spanned) copySpans(text, start, end, 0)
    }

    override val length: Int get() = sb.length
    override fun get(index: Int): Char {
        if (index < 0 || index >= sb.length) throw IndexOutOfBoundsException("charAt: $index >= length ${sb.length}")
        return sb[index]
    }
    fun charAt(index: Int): Char = get(index)
    override fun toString(): String = sb.toString()
    override fun subSequence(startIndex: Int, endIndex: Int): SpannableStringBuilder {
        if (startIndex < 0 || endIndex > length || startIndex > endIndex) throw IndexOutOfBoundsException("$startIndex..$endIndex of $length")
        return SpannableStringBuilder(this, startIndex, endIndex)
    }

    // ---- Spans ----

    private fun startMark(flags: Int) = ((flags and 0x30) shr 4) == 1
    private fun endPoint(flags: Int) = (flags and 0x3) == 2

    private fun checkRange(what: String, start: Int, end: Int) {
        if (end < start) throw IndexOutOfBoundsException("$what $start > $end")
        val len = length
        if (start > len || end > len) throw IndexOutOfBoundsException("$what $start..$end ends beyond length $len")
        if (start < 0 || end < 0) throw IndexOutOfBoundsException("$what $start..$end starts before 0")
    }

    override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {
        if (what == null) throw NullPointerException("span")
        checkRange("setSpan", start, end)
        var f = flags
        if ((f and Spanned.SPAN_POINT_MARK_MASK) == Spanned.SPAN_PARAGRAPH) {
            if (start != 0 && start != length && get(start - 1) != '\n') throw RuntimeException("PARAGRAPH span must start at paragraph boundary")
            if (end != 0 && end != length && get(end - 1) != '\n') throw RuntimeException("PARAGRAPH span must end at paragraph boundary")
        }
        // An EXCLUSIVE_EXCLUSIVE span cannot have no length; Android drops it.
        if ((f and Spanned.SPAN_POINT_MARK_MASK) == Spanned.SPAN_EXCLUSIVE_EXCLUSIVE && start == end) return
        val existing = recs.indexOfFirst { it.what === what }
        if (existing >= 0) {
            val r = recs[existing]
            r.start = start; r.end = end; r.flags = f
            return
        }
        recs.add(Rec(what, start, end, f, orderCounter++))
    }

    override fun removeSpan(what: Any?) {
        val i = recs.indexOfFirst { it.what === what }
        if (i >= 0) recs.removeAt(i)
    }

    override fun getSpanStart(tag: Any?): Int = recs.firstOrNull { it.what === tag }?.start ?: -1
    override fun getSpanEnd(tag: Any?): Int = recs.firstOrNull { it.what === tag }?.end ?: -1
    override fun getSpanFlags(tag: Any?): Int = recs.firstOrNull { it.what === tag }?.flags ?: 0

    private fun matches(type: Class<*>?, what: Any) = type == null || type.kotlin.isInstance(what)

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getSpans(start: Int, end: Int, type: Class<T>?): Array<T> {
        val hit = ArrayList<Rec>()
        for (r in recs) {
            if (r.start > end || r.end < start) continue
            if (r.start != r.end && start != end) {
                if (r.start == end || r.end == start) continue
            }
            if (!matches(type, r.what)) continue
            hit.add(r)
        }
        if (hit.size > 1) {
            hit.sortWith { a, b ->
                val pa = (a.flags and Spanned.SPAN_PRIORITY) shr Spanned.SPAN_PRIORITY_SHIFT
                val pb = (b.flags and Spanned.SPAN_PRIORITY) shr Spanned.SPAN_PRIORITY_SHIFT
                if (pa != pb) pb - pa else a.order - b.order
            }
        }
        val out = arrayOfNulls<Any>(hit.size)
        for (i in hit.indices) out[i] = hit[i].what
        return out as Array<T>
    }

    override fun nextSpanTransition(start: Int, limit: Int, type: Class<*>?): Int {
        var l = limit
        for (r in recs) {
            if (!matches(type, r.what)) continue
            if (r.start > start && r.start < l) l = r.start
            if (r.end > start && r.end < l) l = r.end
        }
        return l
    }

    override fun clearSpans() { recs.clear() }

    private fun copySpans(src: Spanned, start: Int, end: Int, destOffset: Int) {
        for (what in src.getSpans(start, end, Any::class.java)) {
            var st = src.getSpanStart(what)
            var en = src.getSpanEnd(what)
            val fl = src.getSpanFlags(what)
            if (st < start) st = start
            if (en > end) en = end
            if (what is NoCopySpan) continue
            setSpan(what, st - start + destOffset, en - start + destOffset, fl)
        }
    }

    // ---- Editing ----

    override fun setFilters(filters: Array<InputFilter>) { this.filters = filters }
    override fun getFilters(): Array<InputFilter> = filters

    override fun replace(st: Int, en: Int, source: CharSequence, start: Int, end: Int): SpannableStringBuilder {
        var tb = source
        var tbStart = start
        var tbEnd = end
        for (f in filters) {
            val repl = f.filter(tb, tbStart, tbEnd, this, st, en)
            if (repl != null) { tb = repl; tbStart = 0; tbEnd = repl.length }
        }
        checkRange("replace", st, en)
        if (tbStart < 0 || tbEnd > tb.length || tbStart > tbEnd) throw IndexOutOfBoundsException("replace source $tbStart..$tbEnd of ${tb.length}")

        val watchers = if (recs.isEmpty()) emptyArray() else getSpans(0, length, TextWatcher::class.java)
        val newLen = tbEnd - tbStart
        for (w in watchers) w.beforeTextChanged(this, st, en - st, newLen)

        val removed = en - st
        // Spans that were not empty and may collapse.
        val wasNonEmpty = HashSet<Rec>()
        for (r in recs) if (r.start != r.end) wasNonEmpty.add(r)

        // Delete [st, en).
        if (removed > 0) {
            sb.deleteRange(st, en)
            for (r in recs) {
                r.start = afterDelete(r.start, st, en)
                r.end = afterDelete(r.end, st, en)
            }
        }
        // Insert at st.
        if (newLen > 0) {
            sb.insert(st, tb.subSequence(tbStart, tbEnd).toString())
            for (r in recs) {
                r.start = afterInsertStart(r, st, newLen)
                r.end = afterInsertEnd(r, st, newLen)
                if (r.start > r.end) r.start = r.end
            }
        }
        // EXCLUSIVE_EXCLUSIVE spans emptied by the edit go.
        val gone = recs.filter {
            it.start == it.end && it in wasNonEmpty && (it.flags and Spanned.SPAN_POINT_MARK_MASK) == Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        }
        recs.removeAll(gone.toSet())

        if (tb is Spanned && newLen > 0) copySpans(tb, tbStart, tbEnd, st)

        for (w in watchers) w.onTextChanged(this, st, removed, newLen)
        for (w in watchers) w.afterTextChanged(this)
        return this
    }

    private fun afterDelete(p: Int, st: Int, en: Int): Int = when {
        p >= en -> p - (en - st)
        p > st -> st
        else -> p
    }

    private fun afterInsertStart(r: Rec, at: Int, n: Int): Int = when {
        r.start > at -> r.start + n
        r.start == at -> if (startMark(r.flags)) r.start else r.start + n
        else -> r.start
    }

    private fun afterInsertEnd(r: Rec, at: Int, n: Int): Int = when {
        r.end > at -> r.end + n
        r.end == at -> if (endPoint(r.flags)) r.end + n else r.end
        else -> r.end
    }

    override fun replace(st: Int, en: Int, text: CharSequence): SpannableStringBuilder = replace(st, en, text, 0, text.length)
    override fun insert(where: Int, text: CharSequence, start: Int, end: Int): SpannableStringBuilder = replace(where, where, text, start, end)
    override fun insert(where: Int, text: CharSequence): SpannableStringBuilder = replace(where, where, text, 0, text.length)
    override fun delete(st: Int, en: Int): SpannableStringBuilder = replace(st, en, "", 0, 0)
    override fun append(text: CharSequence): SpannableStringBuilder = replace(length, length, text, 0, text.length)
    override fun append(text: CharSequence, start: Int, end: Int): SpannableStringBuilder = replace(length, length, text, start, end)
    override fun append(text: Char): SpannableStringBuilder = append(text.toString())

    /** Appends `text` and puts `what` over it (API 21). */
    fun append(text: CharSequence, what: Any?, flags: Int): SpannableStringBuilder {
        val start = length
        append(text)
        setSpan(what, start, length, flags)
        return this
    }

    override fun clear() {
        replace(0, length, "", 0, 0)
        clearSpans()
    }

    fun getChars(start: Int, end: Int, dest: CharArray, destoff: Int) {
        checkRange("getChars", start, end)
        for (i in start until end) dest[destoff + i - start] = sb[i]
    }

    fun length(): Int = length
    fun isEmpty(): Boolean = length == 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Spanned || other.length != length) return false
        if (other.toString() != toString()) return false
        val mine = getSpans(0, length, Any::class.java)
        val theirs = other.getSpans(0, length, Any::class.java)
        if (mine.size != theirs.size) return false
        for (m in mine) {
            if (other.getSpanStart(m) != getSpanStart(m) || other.getSpanEnd(m) != getSpanEnd(m) || other.getSpanFlags(m) != getSpanFlags(m)) return false
        }
        return true
    }

    override fun hashCode(): Int {
        var h = toString().hashCode()
        h = h * 31 + recs.size
        return h
    }
}

/** Marker for spans that are not copied when text is copied. */
interface NoCopySpan

/** Immutable text with spans; the text cannot change, the spans can. */
class SpannableString(source: CharSequence) : CharSequence, Spannable {
    private val inner = SpannableStringBuilder(source)

    override val length: Int get() = inner.length
    override fun get(index: Int): Char = inner[index]
    fun charAt(index: Int): Char = inner[index]
    override fun toString(): String = inner.toString()
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
        if (startIndex < 0 || endIndex > length || startIndex > endIndex) throw IndexOutOfBoundsException("$startIndex..$endIndex of $length")
        return SpannableString(inner.subSequence(startIndex, endIndex))
    }
    fun length(): Int = length

    override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) = inner.setSpan(what, start, end, flags)
    override fun removeSpan(what: Any?) = inner.removeSpan(what)
    override fun <T : Any> getSpans(start: Int, end: Int, type: Class<T>?): Array<T> = inner.getSpans(start, end, type)
    override fun getSpanStart(tag: Any?): Int = inner.getSpanStart(tag)
    override fun getSpanEnd(tag: Any?): Int = inner.getSpanEnd(tag)
    override fun getSpanFlags(tag: Any?): Int = inner.getSpanFlags(tag)
    override fun nextSpanTransition(start: Int, limit: Int, type: Class<*>?): Int = inner.nextSpanTransition(start, limit, type)
}
