package libri.engine.place

import libri.engine.port.*

import libri.engine.xml.Dom
import libri.engine.xml.Name

/** A chapter's text read from its tree alone, nothing styled: which elements stand apart as blocks, and which hold nothing to read. */
internal object TreeText {
    private val BLOCKS = BooleanArray(Name.COUNT).also {
        for (tag in intArrayOf(
            Name.BODY, Name.P, Name.DIV, Name.H1, Name.H2, Name.H3, Name.H4, Name.H5, Name.H6, Name.BLOCKQUOTE, Name.UL, Name.OL,
            Name.LI, Name.SECTION, Name.ARTICLE, Name.HEADER, Name.FOOTER, Name.NAV, Name.ASIDE, Name.FIGURE, Name.FIGCAPTION,
            Name.HR, Name.PRE, Name.TABLE, Name.TBODY, Name.THEAD, Name.TFOOT, Name.TR, Name.TD, Name.TH, Name.DL, Name.DT,
            Name.DD, Name.ADDRESS, Name.CENTER, Name.FORM, Name.MAIN, Name.CAPTION,
        )) it[tag] = true
    }

    private val UNREAD = BooleanArray(Name.COUNT).also {
        for (tag in intArrayOf(
            Name.HEAD, Name.TITLE, Name.META, Name.LINK, Name.STYLE, Name.SCRIPT, Name.TEMPLATE, Name.IMG, Name.IMAGE, Name.SVG,
            Name.MATH, Name.AUDIO, Name.VIDEO, Name.SOURCE, Name.OBJECT, Name.IFRAME, Name.RP,
        )) it[tag] = true
    }

    /** Whether an element of this tag stands apart from the text around it. */
    fun isBlock(tag: Int): Boolean = tag < Name.COUNT && BLOCKS[tag]

    /** Whether an element of this tag holds nothing to read (a script, a picture, a formula), its words included. */
    fun isUnread(tag: Int): Boolean = tag < Name.COUNT && UNREAD[tag]

    fun isSpace(c: Char): Boolean = c == ' ' || c == '\n' || c == '\t' || c == '\r' || c == '\u000C'

    /**
     * The words under `node` as plain text: white space folded, a line break between blocks and at each `<br>`, trimmed;
     * the elements `leaveOut` takes left out. At most `limit` chars, then "…".
     */
    fun of(dom: Dom, node: Int, limit: Int, leaveOut: (Int) -> Boolean): String {
        val out = StringBuilder()
        walk(dom, node, out, limit, leaveOut)
        var end = out.length
        while (end > 0 && (out[end - 1] == ' ' || out[end - 1] == '\n')) end--
        out.setLength(end)
        if (out.length > limit) { out.setLength(limit); out.append('…') }
        return out.toString()
    }

    private fun walk(dom: Dom, node: Int, out: StringBuilder, limit: Int, leaveOut: (Int) -> Boolean) {
        if (out.length > limit) return
        if (dom.isText(node)) {
            for (i in dom.a0[node] until dom.a1[node]) {
                val c = dom.chars[i]
                if (isSpace(c)) {
                    if (out.isNotEmpty() && out[out.length - 1] != ' ' && out[out.length - 1] != '\n') out.append(' ')
                } else if (c != '­') out.append(c)
            }
            return
        }
        val tag = dom.tag[node]
        if (isUnread(tag) || leaveOut(node)) return
        if (tag == Name.BR) { if (dom.attr(node, Name.CLOSES_BR) < 0) lineBreak(out); return }
        val block = isBlock(tag)
        if (block) lineBreak(out)
        var c = dom.first[node]
        while (c != 0) { walk(dom, c, out, limit, leaveOut); c = dom.next[c] }
        if (block) lineBreak(out)
    }

    private fun lineBreak(out: StringBuilder) {
        if (out.isEmpty()) return
        if (out[out.length - 1] == ' ') out.setLength(out.length - 1)
        if (out.isNotEmpty() && out[out.length - 1] != '\n') out.append('\n')
    }
}
