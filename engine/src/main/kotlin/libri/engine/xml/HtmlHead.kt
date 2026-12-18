package libri.engine.xml

import libri.engine.port.*

import libri.engine.xml.HtmlParser.Companion.AFTER_HEAD
import libri.engine.xml.HtmlParser.Companion.BEFORE_HEAD
import libri.engine.xml.HtmlParser.Companion.BEFORE_HTML
import libri.engine.xml.HtmlParser.Companion.CHARS
import libri.engine.xml.HtmlParser.Companion.COMMENT
import libri.engine.xml.HtmlParser.Companion.DOCTYPE
import libri.engine.xml.HtmlParser.Companion.END
import libri.engine.xml.HtmlParser.Companion.HTML
import libri.engine.xml.HtmlParser.Companion.IN_BODY
import libri.engine.xml.HtmlParser.Companion.IN_HEAD
import libri.engine.xml.HtmlParser.Companion.IN_HEAD_NOSCRIPT
import libri.engine.xml.HtmlParser.Companion.RAWTEXT
import libri.engine.xml.HtmlParser.Companion.RCDATA
import libri.engine.xml.HtmlParser.Companion.START

/* The insertion modes before the body, as the HTML standard has them: the document's start, then its head. */

internal fun HtmlParser.initial(type: Int) {
    when (type) {
        CHARS -> { val i = leadingSpace(); cFrom = i; if (i < cTo) { quirks = true; reprocess(BEFORE_HTML) } }
        COMMENT -> {}
        DOCTYPE -> { quirks = quirksFromDoctype; mode = BEFORE_HTML }
        else -> { quirks = true; reprocess(BEFORE_HTML) }
    }
}

internal fun HtmlParser.beforeHtml(type: Int) {
    when (type) {
        DOCTYPE, COMMENT -> {}
        CHARS -> { val i = leadingSpace(); cFrom = i; if (i < cTo) { root(); reprocess(BEFORE_HEAD) } }
        START -> if (tName == Name.HTML) { val e = element(Name.HTML, HTML, true); append(0, e); push(e); mode = BEFORE_HEAD } else { root(); reprocess(BEFORE_HEAD) }
        END -> if (tName == Name.HEAD || tName == Name.BODY || tName == Name.HTML || tName == Name.BR) { root(); reprocess(BEFORE_HEAD) }
        else -> { root(); reprocess(BEFORE_HEAD) }
    }
}

private fun HtmlParser.root() { val e = element(Name.HTML, HTML, false); append(0, e); push(e) }

internal fun HtmlParser.beforeHead(type: Int) {
    when (type) {
        CHARS -> { val i = leadingSpace(); cFrom = i; if (i < cTo) { head = insertPlain(Name.HEAD); reprocess(IN_HEAD) } }
        COMMENT, DOCTYPE -> {}
        START -> when (tName) {
            Name.HTML -> inBody(type)
            Name.HEAD -> { head = insert(Name.HEAD); mode = IN_HEAD }
            else -> { head = insertPlain(Name.HEAD); reprocess(IN_HEAD) }
        }
        END -> if (tName == Name.HEAD || tName == Name.BODY || tName == Name.HTML || tName == Name.BR) { head = insertPlain(Name.HEAD); reprocess(IN_HEAD) }
        else -> { head = insertPlain(Name.HEAD); reprocess(IN_HEAD) }
    }
}

internal fun HtmlParser.inHead(type: Int) {
    when (type) {
        CHARS -> {
            val i = leadingSpace()
            if (i > cFrom) { val to = cTo; cTo = i; insertChars(); cTo = to; cFrom = i }
            if (cFrom < cTo) { pop(); reprocess(AFTER_HEAD) }
        }
        COMMENT, DOCTYPE -> {}
        START -> when {
            tName == Name.HTML -> inBody(type)
            tName == base || tName == basefont || tName == bgsound || tName == Name.LINK || tName == Name.META -> { insert(tName); pop() }
            tName == Name.TITLE -> raw(RCDATA)
            tName == noframes || tName == Name.STYLE -> raw(RAWTEXT)
            tName == noscript -> { insert(tName); mode = IN_HEAD_NOSCRIPT }
            tName == Name.SCRIPT -> raw(RAWTEXT)
            tName == Name.TEMPLATE -> insert(tName)
            tName == Name.HEAD -> {}
            else -> { pop(); reprocess(AFTER_HEAD) }
        }
        END -> when (tName) {
            Name.HEAD -> { pop(); mode = AFTER_HEAD }
            Name.BODY, Name.HTML, Name.BR -> { pop(); reprocess(AFTER_HEAD) }
            Name.TEMPLATE -> if (inStack(Name.TEMPLATE)) { impliedEnds(-1); popUntil(Name.TEMPLATE) }
            else -> {}
        }
        else -> { pop(); reprocess(AFTER_HEAD) }
    }
}

internal fun HtmlParser.inHeadNoscript(type: Int) {
    when (type) {
        CHARS -> {
            val i = leadingSpace()
            if (i > cFrom) { val to = cTo; cTo = i; insertChars(); cTo = to; cFrom = i }
            if (cFrom < cTo) { pop(); reprocess(IN_HEAD) }
        }
        COMMENT, DOCTYPE -> {}
        START -> when (tName) {
            Name.HTML -> inBody(type)
            basefont, bgsound, Name.LINK, Name.META, noframes, Name.STYLE -> inHead(type)
            Name.HEAD, noscript -> {}
            else -> { pop(); reprocess(IN_HEAD) }
        }
        END -> when (tName) {
            noscript -> { pop(); mode = IN_HEAD }
            Name.BR -> { pop(); reprocess(IN_HEAD) }
            else -> {}
        }
        else -> { pop(); reprocess(IN_HEAD) }
    }
}

internal fun HtmlParser.afterHead(type: Int) {
    when (type) {
        CHARS -> {
            val i = leadingSpace()
            if (i > cFrom) { val to = cTo; cTo = i; insertChars(); cTo = to; cFrom = i }
            if (cFrom < cTo) { insertPlain(Name.BODY); reprocess(IN_BODY) }
        }
        COMMENT, DOCTYPE -> {}
        START -> when {
            tName == Name.HTML -> inBody(type)
            tName == Name.BODY -> { insert(Name.BODY); mode = IN_BODY }
            has(inHeadTags, tName) -> { push(head); inHead(type); removeFromStack(head) }
            tName == Name.HEAD -> {}
            else -> { insertPlain(Name.BODY); reprocess(IN_BODY) }
        }
        END -> when (tName) {
            Name.TEMPLATE -> inHead(type)
            Name.BODY, Name.HTML, Name.BR -> { insertPlain(Name.BODY); reprocess(IN_BODY) }
            else -> {}
        }
        else -> { insertPlain(Name.BODY); reprocess(IN_BODY) }
    }
}
