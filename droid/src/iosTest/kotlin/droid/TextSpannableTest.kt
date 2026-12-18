package droid

import android.text.Editable
import android.text.InputFilter
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TextSpannableTest {
    private class Tag(val name: String)

    private fun ssbWithFourFlavors(): Pair<SpannableStringBuilder, List<Tag>> {
        val s = SpannableStringBuilder("hello world")
        val tags = listOf(Tag("ee"), Tag("ie"), Tag("ei"), Tag("ii"))
        s.setSpan(tags[0], 1, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(tags[1], 1, 3, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        s.setSpan(tags[2], 1, 3, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        s.setSpan(tags[3], 1, 3, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        return s to tags
    }

    private fun range(s: Spanned, t: Any) = s.getSpanStart(t) to s.getSpanEnd(t)

    @Test fun insertAtSpanStartFollowsInclusiveFlags() {
        val (s, t) = ssbWithFourFlavors()
        s.insert(1, "XX")
        assertEquals(3 to 5, range(s, t[0]), "exclusive start moves past the text")
        assertEquals(1 to 5, range(s, t[1]), "inclusive start takes the text")
        assertEquals(3 to 5, range(s, t[2]))
        assertEquals(1 to 5, range(s, t[3]))
    }

    @Test fun insertAtSpanEndFollowsInclusiveFlags() {
        val (s, t) = ssbWithFourFlavors()
        s.insert(3, "XX")
        assertEquals(1 to 3, range(s, t[0]), "exclusive end stays")
        assertEquals(1 to 3, range(s, t[1]))
        assertEquals(1 to 5, range(s, t[2]), "inclusive end takes the text")
        assertEquals(1 to 5, range(s, t[3]))
    }

    @Test fun insertInsideGrowsAndBeforeShifts() {
        val (s, t) = ssbWithFourFlavors()
        s.insert(2, "XX")
        for (tag in t) assertEquals(1 to 5, range(s, tag))
        s.insert(0, "YYY")
        for (tag in t) assertEquals(4 to 8, range(s, tag))
        assertEquals("YYYheXXllo world", s.toString())
    }

    @Test fun deleteShrinksAndCollapsesExclusiveSpans() {
        val s = SpannableStringBuilder("0123456789")
        val e = Tag("excl")
        val i = Tag("incl")
        s.setSpan(e, 2, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(i, 2, 6, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        s.delete(3, 5)
        assertEquals(2 to 4, range(s, e))
        assertEquals(2 to 4, range(s, i))
        s.delete(2, 4)
        assertEquals(-1, s.getSpanStart(e), "an exclusive span emptied by a delete goes")
        assertEquals(2 to 2, range(s, i), "an inclusive one stays, empty")
        assertEquals("016789", s.toString())
    }

    @Test fun deleteBeforeShiftsSpans() {
        val s = SpannableStringBuilder("0123456789")
        val e = Tag("x")
        s.setSpan(e, 5, 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.delete(0, 3)
        assertEquals(2 to 5, range(s, e))
    }

    @Test fun replaceOverExactSpanDropsExclusiveSpan() {
        val s = SpannableStringBuilder("abcdef")
        val e = Tag("x")
        s.setSpan(e, 2, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.replace(2, 4, "ZZZ")
        assertEquals(-1, s.getSpanStart(e))
        assertEquals("abZZZef", s.toString())
    }

    @Test fun zeroLengthExclusiveSpanIsIgnored() {
        val s = SpannableStringBuilder("abc")
        val e = Tag("x")
        s.setSpan(e, 1, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        assertEquals(-1, s.getSpanStart(e))
        s.setSpan(e, 1, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        assertEquals(1, s.getSpanStart(e))
    }

    @Test fun setSpanChecksRange() {
        val s = SpannableStringBuilder("abc")
        assertFailsWith<IndexOutOfBoundsException> { s.setSpan(Tag("x"), 2, 9, 0) }
        assertFailsWith<IndexOutOfBoundsException> { s.setSpan(Tag("x"), 3, 1, 0) }
    }

    @Test fun getSpansOrdersByInsertionThenPriority() {
        val s = SpannableStringBuilder("0123456789")
        val a = Tag("a"); val b = Tag("b"); val c = Tag("c")
        s.setSpan(a, 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(b, 2, 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(c, 1, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val all = s.getSpans(0, 10, Tag::class.java)
        assertEquals(listOf("a", "b", "c"), all.map { it.name })
        // A higher priority comes first.
        s.setSpan(c, 1, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (3 shl Spanned.SPAN_PRIORITY_SHIFT))
        assertEquals(listOf("c", "a", "b"), s.getSpans(0, 10, Tag::class.java).map { it.name })
        // Re-setting a span keeps its insertion slot; the type filter works.
        assertEquals(0, s.getSpans(0, 10, String::class.java).size)
        assertEquals(3, s.getSpans(0, 10, Any::class.java).size)
    }

    @Test fun getSpansRangeRules() {
        val s = SpannableStringBuilder("0123456789")
        val a = Tag("a")
        s.setSpan(a, 2, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        assertEquals(1, s.getSpans(3, 6, Tag::class.java).size)
        assertEquals(0, s.getSpans(4, 6, Tag::class.java).size, "touching at the end of a non-empty query is not an overlap")
        assertEquals(0, s.getSpans(0, 2, Tag::class.java).size)
        assertEquals(1, s.getSpans(4, 4, Tag::class.java).size, "an empty query at an edge sees the span")
        assertEquals(1, s.getSpans(3, 3, Tag::class.java).size)
        assertEquals(0, s.getSpans(5, 5, Tag::class.java).size)
    }

    @Test fun nextSpanTransitionWalksStartsAndEnds() {
        val s = SpannableStringBuilder("0123456789")
        s.setSpan(Tag("a"), 2, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(Tag("b"), 7, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan("other", 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val seen = ArrayList<Int>()
        var p = 0
        while (p < 10) { p = s.nextSpanTransition(p, 10, Tag::class.java); seen.add(p) }
        assertEquals(listOf(2, 5, 7, 9, 10), seen)
        assertEquals(3, s.nextSpanTransition(2, 10, null), "any type sees the String span at 3")
        assertEquals(6, s.nextSpanTransition(5, 6, Tag::class.java), "never past the limit")
    }

    @Test fun subSequenceKeepsClippedSpans() {
        val s = SpannableStringBuilder("abcdef")
        val a = Tag("a")
        s.setSpan(a, 1, 5, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        val sub = s.subSequence(2, 4)
        assertEquals("cd", sub.toString())
        assertEquals(0 to 2, range(sub, a))
        assertEquals(Spanned.SPAN_INCLUSIVE_EXCLUSIVE, sub.getSpanFlags(a))
    }

    @Test fun appendCopiesSpansOfASpannedSource() {
        val src = SpannableString("bold")
        val a = Tag("a")
        src.setSpan(a, 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val s = SpannableStringBuilder("one ")
        s.append(src)
        assertEquals(4 to 8, range(s, a))
        s.append(" two", Tag("t"), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        assertEquals("one bold two", s.toString())
        assertEquals(1, s.getSpans(8, 12, Tag::class.java).count { it.name == "t" })
    }

    @Test fun removeSpanAndClear() {
        val s = SpannableStringBuilder("abc")
        val a = Tag("a")
        s.setSpan(a, 0, 2, 0)
        s.removeSpan(a)
        assertEquals(-1, s.getSpanEnd(a))
        s.setSpan(a, 0, 2, 0)
        s.clear()
        assertEquals(0, s.length)
        assertEquals(0, s.getSpans(0, 0, Any::class.java).size)
    }

    @Test fun spannableStringReadsAndMarks() {
        val s = SpannableString("hello")
        val a = Tag("a")
        s.setSpan(a, 1, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        assertEquals(5, s.length)
        assertEquals('e', s[1])
        assertEquals("ell", s.subSequence(1, 4).toString())
        assertEquals(1 to 3, range(s, a))
    }

    @Test fun lengthFilterCapsAnEditable() {
        val s = SpannableStringBuilder()
        s.setFilters(arrayOf(InputFilter.LengthFilter(5)))
        s.append("abc")
        s.append("defgh")
        assertEquals("abcde", s.toString())
        s.append("zz")
        assertEquals("abcde", s.toString())
        s.replace(0, 2, "XYZ")
        assertEquals("XYcde", s.toString())
    }

    @Test fun textWatcherSeesBeforeOnAfter() {
        val s = SpannableStringBuilder("hello")
        val log = ArrayList<String>()
        s.setSpan(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { log.add("before $start $count $after") }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { log.add("on $start $before $count") }
            override fun afterTextChanged(s: Editable?) { log.add("after ${s.toString()}") }
        }, 0, 5, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        s.replace(1, 3, "XYZ")
        assertEquals(listOf("before 1 2 3", "on 1 2 3", "after hXYZlo"), log)
    }

    @Test fun editableFactoryMakesAnEditable() {
        val e = Editable.Factory.getInstance().newEditable("abc")
        e.append('d')
        assertEquals("abcd", e.toString())
        assertTrue(e is SpannableStringBuilder)
        assertSame(Editable.Factory.getInstance(), Editable.Factory.getInstance())
    }
}
