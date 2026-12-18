package libri.engine.layout

import libri.engine.port.*

import libri.engine.css.Key
import libri.engine.css.Style
import libri.engine.layout.Layouter.Companion.NO_BREAK_SPACE
import libri.engine.layout.Layouter.Companion.OPENING_UNDER
import libri.engine.layout.Layouter.Companion.OPEN_IN
import libri.engine.layout.Layouter.Companion.OPEN_NONE
import libri.engine.xml.Name

/* Drop caps: a book's own (a floating element of a few letters) and Libri's (a paragraph's first letter, small capitals after it). */

/** A drop cap: a floating element of one to three letters opening a paragraph. False when it is not one. */
internal fun Layouter.dropCap(node: Int, st: Style): Boolean {
    val block = blockStyle ?: return false
    if (!paragraph.isEmpty || (st.float != Key.LEFT && st.float != Key.RIGHT)) return false
    var letters = 0
    for (n in node + 1..lastNodeOf(node)) {
        if (dom.isText(n)) { for (i in dom.a0[n] until dom.a1[n]) if (dom.chars[i] > ' ') letters++; continue }
        // Letters with a picture are no drop cap: rows would come out of order, and parts would count paragraphs otherwise.
        val tag = dom.tag[n]
        if (tag == Name.IMG || tag == Name.IMAGE || tag == Name.SVG) return false
    }
    if (letters !in 1..3 || holdsBlock(node, st)) return false
    return setCap(st, block, lastNodeOf(node)) { cap -> inline(node, cap, blockWidth, caps = false) }
}

/** Whether element `node` holds an element [inline] lays out as a block: such letters are no drop cap, as in [dropCap]. */
private fun Layouter.holdsBlock(node: Int, st: Style): Boolean {
    var child = dom.first[node]
    while (child != 0) {
        if (dom.isElement(child)) {
            val cs = styler.style(dom, child, st, blockWidth)
            if (cs.display != Key.NONE) {
                if (dom.tag[child] != Name.BR && (cs.display == Key.BLOCK || cs.display == Key.LIST_ITEM || cs.display == Key.TABLE)) return true
                if (holdsBlock(child, cs)) return true
            }
        }
        child = dom.next[child]
    }
    return false
}

/** Sets a drop cap in style `st` beside its paragraph, `content` giving its letters. True once set or passed over. */
private inline fun Layouter.setCap(st: Style, block: Style, last: Int, content: (Style) -> Unit): Boolean {
    val index = paragraphIndex++
    val under = opening == OPEN_IN
    if (opening != OPEN_NONE) opening = OPEN_NONE
    if (before(index, last)) { passedFloat(index, st.float); return true }
    if (index == startParagraph && startParagraph > 0) { y = 0f; pendingMargin = 0f; floatBefore = -1 }
    setting(last)
    val bm = fonts.metrics(faceOf(block))
    val lineHeight = block.lineHeight(bm.ascent, bm.descent, bm.lineGap)
    // Under Libri's opening the cap and its paragraph stand two lines down together.
    if (under && !floatOpened && !(index == startParagraph && startParagraph > 0)) pendingMargin = OPENING_UNDER * lineHeight
    floatOpened = false
    val baseline = (lineHeight - (bm.ascent + bm.descent) * block.size) / 2f + bm.ascent * block.size
    val cm = fonts.metrics(faceOf(st))
    // The lines it spans, by its capital's height (not its font's whole height, which would set it too low).
    val lines = maxOf(2, Math.round((cm.capHeight * st.size - bm.capHeight * block.size) / lineHeight) + 1)
    // Fitted from the first line's capitals to the last line's baseline, unless far from the book's size.
    val fitted = ((lines - 1) * lineHeight + bm.capHeight * block.size) / maxOf(cm.capHeight, 0.3f)
    val cap = if (fitted in st.size * 0.6f..st.size * 1.6f) st.child().also { it.size = fitted; it.face = -1 } else st
    val descent = cm.descent * cap.size
    val top = y + pendingMargin
    val capBase = top + (lines - 1) * lineHeight + baseline
    clear(Key.BOTH)
    paragraph.begin()
    content(cap)
    paragraph.rtl = false
    val row = out.rowCount
    // Its row from the paragraph's top, however far down its capital stands, so it never comes after the first line.
    paragraph.layout(out, blockX, top, WIDE, capBase - top + descent, capBase - top, cap.size, 0f, Key.LEFT, 0f, index, blockNode, breakNext)
    paragraph.begin()
    if (out.rowCount == row) return true
    breakNext = false
    afterCap = true
    val w = out.rowWidth[row]
    val gap = maxOf(block.size * 0.25f, 3f)
    floatSide = st.float
    if (st.float == Key.RIGHT) { out.rowX[row] = blockX + blockWidth - w; floatX0 = out.rowX[row] - gap; floatX1 = blockX + blockWidth }
    else { floatX0 = blockX; floatX1 = blockX + w + gap }
    floatBottom = top + lines * lineHeight
    return true
}

/**
 * The paragraph Libri's drop cap opens: the first long `<p>` of a chapter with four, outside front and back matter; or
 * -1. Also -1 when a picture and then long text outside a `<p>` open the chapter: the book's own picture initial.
 */
internal fun Layouter.capParagraphIn(body: Int): Int {
    var long = 0
    var first = -1
    var picture = false
    val last = lastNodeOf(body)
    var n = body + 1
    while (n <= last && (long < 4 || first < 0)) {
        if (first < 0 && dom.isElement(n) && dom.tag[n].let { it == Name.IMG || it == Name.IMAGE || it == Name.SVG }) picture = true
        if (first < 0 && picture && dom.isText(n) && textLetters(n) >= LONG_PARAGRAPH) return -1
        if (dom.isElement(n) && dom.tag[n] != Name.P && marksMatter(n)) {
            n = lastNodeOf(n) + 1
            continue
        }
        if (dom.isElement(n) && dom.tag[n] == Name.P) {
            val end = lastNodeOf(n)
            var count = 0
            var lead = ' '
            for (m in n + 1..end) if (dom.isText(m)) for (i in dom.a0[m] until dom.a1[m]) {
                val c = dom.chars[i]
                if (c > ' ') { if (lead == ' ') lead = c; count++ }
            }
            if (count >= LONG_PARAGRAPH) {
                if (first < 0 && (lead.isLetterOrDigit() || Paragraph.opensWithQuote(lead) || lead == '(')) first = n
                long++
            }
            n = end + 1
        } else n++
    }
    return if (long >= 4) first else -1
}

/** The letters (not spaces) in text node `text`. */
private fun Layouter.textLetters(text: Int): Int {
    var count = 0
    for (i in dom.a0[text] until dom.a1[text]) if (dom.chars[i] > ' ') count++
    return count
}

/** Libri's drop cap from text node `node`'s first letter (and quotes before it); returns where the node's text goes on. */
internal fun Layouter.madeCap(node: Int, from: Int, to: Int): Int {
    val block = blockStyle ?: return from
    var at = from
    while (at < to && dom.chars[at] <= ' ') at++
    if (at == to) return from
    capParagraph = -1
    if (block.align == Key.CENTER) return from
    var end = at
    while (end < to && (Paragraph.opensWithQuote(dom.chars[end]) || dom.chars[end] == '(')) end++
    if (end >= to || !Character.isLetterOrDigit(Character.codePointAt(dom.chars, end))) return from
    // Opening in lower case or after a picture, its initial is a picture: only the small capitals.
    if (Character.isLowerCase(Character.codePointAt(dom.chars, end)) || pictureBefore(blockNode, node)) { openingWords = OPENING_WORDS; openingLetters = 0; return from }
    end += Character.charCount(Character.codePointAt(dom.chars, end))
    // Semibold, at the left; setCap fits it to the lines it reaches down.
    val cap = block.child().also { it.size = block.size * MADE_CAP; it.weight = maxOf(block.weight, 600); it.face = -1; it.float = Key.LEFT }
    val letterEnd = end
    setCap(cap, block, node) { c -> paragraph.text(dom, node, faceOf(c), c, Paragraph.PLAIN, at, letterEnd) }
    openingWords = OPENING_WORDS
    openingLetters = 1
    return end
}

/** Whether element `n` is marked as a book's front or back matter (epub:type), where no chapter opens. */
private fun Layouter.marksMatter(n: Int): Boolean {
    val type = dom.attrText(n, Name.EPUB_TYPE) ?: return false
    for (t in type.split(' ')) if (t in MATTER) return true
    return false
}

private fun Layouter.pictureBefore(block: Int, node: Int): Boolean {
    for (n in block + 1 until node) {
        if (!dom.isElement(n)) continue
        val tag = dom.tag[n]
        if (tag == Name.IMG || tag == Name.IMAGE || tag == Name.SVG) return true
    }
    return false
}

/** Sets the words after a made drop cap in small capitals, up to [openingWords] or a clause's end; returns where the rest goes on. */
internal fun Layouter.opening(node: Int, st: Style, from: Int, to: Int): Int {
    var i = from
    var inWord = false
    var left = openingWords
    while (i < to) {
        val c = dom.chars[i]
        if (c <= ' ' || c == NO_BREAK_SPACE) {
            if (inWord) { inWord = false; openingLetters = 0; if (--left == 0) { i++; break } }
        } else {
            inWord = true
            // A clause's end stops them; not an abbreviation's full stop ("Mr.").
            if (CLAUSE_ENDS.indexOf(c) >= 0 && (c != '.' || openingLetters > 3)) { left = 0; i++; break }
            openingLetters++
        }
        i++
    }
    openingWords = left
    val face = faceOf(st)
    val own = fonts.smallCaps(face)
    if (own >= 0) paragraph.text(dom, node, own, st, Paragraph.PLAIN, from, i)
    else paragraph.text(dom, node, face, st, Paragraph.SMALL, from, i)
    return i
}

/** Libri's own drop cap's size, in em of its paragraph's text, before it is fitted to its lines. */
private const val MADE_CAP = 3.15f

/** The words after it set in small capitals, at most; a clause's end stops them sooner. */
private const val OPENING_WORDS = 4
private const val CLAUSE_ENDS = ",;:.!?—–"

/** The epub:type words of front and back matter. */
private val MATTER = setOf("frontmatter", "backmatter", "imprint", "colophon", "copyright-page", "titlepage", "halftitlepage", "dedication",
    "epigraph", "acknowledgments", "foreword", "preface", "loi", "lot", "toc", "index", "glossary", "bibliography", "endnotes", "footnotes")

/** A paragraph long enough to count when choosing where the drop cap goes, in letters (not spaces). */
private const val LONG_PARAGRAPH = 50

/** A width no drop cap reaches: it is set on one line. */
private const val WIDE = 100_000f
