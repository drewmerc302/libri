package libri.engine.xml

import libri.engine.port.*

import libri.engine.xml.HtmlParser.Companion.CHARS
import libri.engine.xml.HtmlParser.Companion.COMMENT
import libri.engine.xml.HtmlParser.Companion.DOCTYPE
import libri.engine.xml.HtmlParser.Companion.END
import libri.engine.xml.HtmlParser.Companion.EOF
import libri.engine.xml.HtmlParser.Companion.HTML
import libri.engine.xml.HtmlParser.Companion.MATH
import libri.engine.xml.HtmlParser.Companion.START
import libri.engine.xml.HtmlParser.Companion.SVG

/* Foreign content, as the HTML standard has it: what is inside `<svg>` or `<math>`, and where HTML takes over again. */

/** Foreign content (inside `<svg>` or `<math>`): the rules for it apply now. */
internal fun HtmlParser.foreign(type: Int): Boolean {
    if (depth == 0 || type == EOF) return false
    val cur = current()
    val ns = nsOf[cur]
    if (ns == HTML) return false
    val tag = tagOf[cur]
    if (ns == MATH && (tag == mi || tag == mo || tag == mn || tag == ms || tag == mtext)) {
        if (type == CHARS || (type == START && tName != mglyph && tName != malignmark)) return false
    }
    if (ns == MATH && tag == annotationXml && type == START && tName == Name.SVG) return false
    if (ns == SVG && (tag == foreignObject || tag == desc || tag == Name.TITLE) && (type == START || type == CHARS)) return false
    return true
}

internal fun HtmlParser.inForeign(type: Int) {
    when (type) {
        CHARS -> insertChars()
        COMMENT, DOCTYPE -> {}
        START -> {
            if (has(breakout, tName) || (tName == font && fontBreaksOut())) {
                while (depth > 1 && nsOf[current()] != HTML && !integrationPoint(current())) pop()
                again = true
                return
            }
            insert(tName, nsOf[current()])
            if (tSelfClosing) pop()
        }
        END -> {
            if (tName == Name.BR || tName == Name.P) {
                while (depth > 1 && nsOf[current()] != HTML && !integrationPoint(current())) pop()
                again = true
                return
            }
            var i = depth - 1
            while (i > 0) {
                val node = stack[i]
                if (tagOf[node] == tName) { while (depth > i) pop(); return }
                i--
                // Back at HTML: the end tag goes by the mode's own rules.
                if (nsOf[stack[i]] == HTML) { byMode(END); return }
            }
        }
    }
}

private fun HtmlParser.fontBreaksOut(): Boolean {
    for (k in 0 until tCount) { val n = names.text(tAttrName[k]); if (n == "color" || n == "face" || n == "size") return true }
    return false
}

internal fun HtmlParser.integrationPoint(node: Int): Boolean {
    val tag = tagOf[node]
    return when (nsOf[node]) {
        MATH -> tag == mi || tag == mo || tag == mn || tag == ms || tag == mtext || tag == annotationXml
        SVG -> tag == foreignObject || tag == desc || tag == Name.TITLE
        else -> true
    }
}
