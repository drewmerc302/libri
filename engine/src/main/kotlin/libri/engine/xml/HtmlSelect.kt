package libri.engine.xml

import libri.engine.port.*

import libri.engine.xml.HtmlParser.Companion.CHARS
import libri.engine.xml.HtmlParser.Companion.COMMENT
import libri.engine.xml.HtmlParser.Companion.DOCTYPE
import libri.engine.xml.HtmlParser.Companion.END
import libri.engine.xml.HtmlParser.Companion.EOF
import libri.engine.xml.HtmlParser.Companion.SELECT_SCOPE
import libri.engine.xml.HtmlParser.Companion.START
import libri.engine.xml.HtmlParser.Companion.TABLE_SCOPE

/* The insertion modes inside a `<select>`, as the HTML standard has them, alone and inside a table. */

internal fun HtmlParser.inSelect(type: Int) {
    when (type) {
        CHARS -> { stripNul(); if (cFrom < cTo) insertChars() }
        COMMENT, DOCTYPE -> {}
        EOF -> inBody(type)
        START -> when (tName) {
            Name.HTML -> inBody(type)
            option -> { if (tagOf[current()] == option) pop(); insert(tName) }
            optgroup -> { if (tagOf[current()] == option) pop(); if (tagOf[current()] == optgroup) pop(); insert(tName) }
            select -> if (inScope(select, SELECT_SCOPE)) { popUntil(select); resetMode() }
            input, keygen, textarea -> if (inScope(select, SELECT_SCOPE)) { popUntil(select); resetMode(); again = true }
            Name.SCRIPT, Name.TEMPLATE -> inHead(type)
            else -> {}
        }
        END -> when (tName) {
            optgroup -> {
                if (tagOf[current()] == option && depth >= 2 && tagOf[stack[depth - 2]] == optgroup) pop()
                if (tagOf[current()] == optgroup) pop()
            }
            option -> if (tagOf[current()] == option) pop()
            select -> if (inScope(select, SELECT_SCOPE)) { popUntil(select); resetMode() }
            Name.TEMPLATE -> inHead(type)
            else -> {}
        }
    }
}

internal fun HtmlParser.inSelectInTable(type: Int) {
    val tableTag = tName == Name.CAPTION || tName == Name.TABLE || has(tableSections, tName) || tName == Name.TR || tName == Name.TD || tName == Name.TH
    if (type == START && tableTag) { popUntil(select); resetMode(); again = true; return }
    if (type == END && tableTag) { if (inScope(tName, TABLE_SCOPE)) { popUntil(select); resetMode(); again = true }; return }
    inSelect(type)
}
