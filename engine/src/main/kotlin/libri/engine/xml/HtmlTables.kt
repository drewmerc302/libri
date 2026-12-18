package libri.engine.xml

import libri.engine.port.*

import libri.engine.xml.HtmlParser.Companion.BODY_CONTEXT
import libri.engine.xml.HtmlParser.Companion.CHARS
import libri.engine.xml.HtmlParser.Companion.COMMENT
import libri.engine.xml.HtmlParser.Companion.DOCTYPE
import libri.engine.xml.HtmlParser.Companion.END
import libri.engine.xml.HtmlParser.Companion.EOF
import libri.engine.xml.HtmlParser.Companion.HTML
import libri.engine.xml.HtmlParser.Companion.IN_CAPTION
import libri.engine.xml.HtmlParser.Companion.IN_CELL
import libri.engine.xml.HtmlParser.Companion.IN_COLUMN_GROUP
import libri.engine.xml.HtmlParser.Companion.IN_ROW
import libri.engine.xml.HtmlParser.Companion.IN_TABLE
import libri.engine.xml.HtmlParser.Companion.IN_TABLE_BODY
import libri.engine.xml.HtmlParser.Companion.ROW_CONTEXT
import libri.engine.xml.HtmlParser.Companion.START
import libri.engine.xml.HtmlParser.Companion.TABLE_CONTEXT
import libri.engine.xml.HtmlParser.Companion.TABLE_SCOPE

/* The insertion modes inside a table, as the HTML standard has them: the table, its caption, column groups, sections, rows and cells. */

internal fun HtmlParser.inTable(type: Int) {
    when (type) {
        CHARS -> {
            if (!has(tableish, tagOf[current()]) && tagOf[current()] != Name.TEMPLATE) { tableAnything(type); return }
            val i = leadingSpace()
            if (i >= cTo) { insertChars(); return }
            stripNul()
            foster = true; inBody(CHARS); foster = false
        }
        COMMENT, DOCTYPE -> {}
        START -> when {
            tName == Name.CAPTION -> { clearTo(TABLE_CONTEXT); pushMarker(); insert(tName); mode = IN_CAPTION }
            tName == Name.COLGROUP -> { clearTo(TABLE_CONTEXT); insert(tName); mode = IN_COLUMN_GROUP }
            tName == Name.COL -> { clearTo(TABLE_CONTEXT); insertPlain(Name.COLGROUP); reprocess(IN_COLUMN_GROUP) }
            has(tableSections, tName) -> { clearTo(TABLE_CONTEXT); insert(tName); mode = IN_TABLE_BODY }
            tName == Name.TD || tName == Name.TH || tName == Name.TR -> { clearTo(TABLE_CONTEXT); insertPlain(Name.TBODY); reprocess(IN_TABLE_BODY) }
            tName == Name.TABLE -> if (inScope(Name.TABLE, TABLE_SCOPE)) { popUntil(Name.TABLE); resetMode(); again = true }
            tName == Name.STYLE || tName == Name.SCRIPT || tName == Name.TEMPLATE -> inHead(type)
            tName == input && !hidden() -> tableAnything(type)
            tName == input -> { insert(tName); pop() }
            tName == Name.FORM -> if (form == 0 && !inStack(Name.TEMPLATE)) { form = insert(tName); pop() }
            else -> tableAnything(type)
        }
        END -> when {
            tName == Name.TABLE -> if (inScope(Name.TABLE, TABLE_SCOPE)) { popUntil(Name.TABLE); resetMode() }
            tName == Name.BODY || tName == Name.HTML || has(cellOrRow, tName) -> {}
            tName == Name.TEMPLATE -> inHead(type)
            else -> tableAnything(type)
        }
        else -> inBody(type)
    }
}

private fun HtmlParser.tableAnything(type: Int) { foster = true; inBody(type); foster = false }

private fun HtmlParser.hidden(): Boolean {
    for (k in 0 until tCount) if (tAttrName[k] == Name.TYPE) return String(pool, tV0[k], tV1[k] - tV0[k]).equals("hidden", ignoreCase = true)
    return false
}

internal fun HtmlParser.inCaption(type: Int) {
    if (type == END && tName == Name.CAPTION) {
        if (inScope(Name.CAPTION, TABLE_SCOPE)) { impliedEnds(-1); popUntil(Name.CAPTION); clearToMarker(); mode = IN_TABLE }
        return
    }
    if ((type == START && has(cellOrRow, tName)) || (type == END && tName == Name.TABLE)) {
        if (inScope(Name.CAPTION, TABLE_SCOPE)) { impliedEnds(-1); popUntil(Name.CAPTION); clearToMarker(); reprocess(IN_TABLE) }
        return
    }
    if (type == END && (tName == Name.BODY || tName == Name.HTML || (has(cellOrRow, tName) && tName != Name.CAPTION))) return
    inBody(type)
}

internal fun HtmlParser.inColumnGroup(type: Int) {
    when {
        type == CHARS -> {
            val i = leadingSpace()
            if (i > cFrom) { val to = cTo; cTo = i; insertChars(); cTo = to; cFrom = i }
            if (cFrom < cTo) columnGroupOut()
        }
        type == COMMENT || type == DOCTYPE -> {}
        type == START && tName == Name.HTML -> inBody(type)
        type == START && tName == Name.COL -> { insert(tName); pop() }
        type == END && tName == Name.COLGROUP -> if (tagOf[current()] == Name.COLGROUP) { pop(); mode = IN_TABLE }
        type == END && tName == Name.COL -> {}
        (type == START || type == END) && tName == Name.TEMPLATE -> inHead(type)
        type == EOF -> inBody(type)
        else -> columnGroupOut()
    }
}

private fun HtmlParser.columnGroupOut() { if (tagOf[current()] == Name.COLGROUP) { pop(); reprocess(IN_TABLE) } }

internal fun HtmlParser.inTableBody(type: Int) {
    when {
        type == START && tName == Name.TR -> { clearTo(BODY_CONTEXT); insert(tName); mode = IN_ROW }
        type == START && (tName == Name.TH || tName == Name.TD) -> { clearTo(BODY_CONTEXT); insertPlain(Name.TR); reprocess(IN_ROW) }
        type == END && has(tableSections, tName) -> if (inScope(tName, TABLE_SCOPE)) { clearTo(BODY_CONTEXT); pop(); mode = IN_TABLE }
        (type == START && (tName == Name.CAPTION || tName == Name.COL || tName == Name.COLGROUP || has(tableSections, tName))) || (type == END && tName == Name.TABLE) ->
            if (sectionInTableScope()) { clearTo(BODY_CONTEXT); pop(); reprocess(IN_TABLE) }
        type == END && (tName == Name.BODY || tName == Name.CAPTION || tName == Name.COL || tName == Name.COLGROUP || tName == Name.HTML || tName == Name.TD || tName == Name.TH || tName == Name.TR) -> {}
        else -> inTable(type)
    }
}

internal fun HtmlParser.inRow(type: Int) {
    when {
        type == START && (tName == Name.TH || tName == Name.TD) -> { clearTo(ROW_CONTEXT); insert(tName); mode = IN_CELL; pushMarker() }
        type == END && tName == Name.TR -> if (inScope(Name.TR, TABLE_SCOPE)) { clearTo(ROW_CONTEXT); pop(); mode = IN_TABLE_BODY }
        (type == START && (tName == Name.CAPTION || tName == Name.COL || tName == Name.COLGROUP || has(tableSections, tName) || tName == Name.TR)) || (type == END && tName == Name.TABLE) ->
            if (inScope(Name.TR, TABLE_SCOPE)) { clearTo(ROW_CONTEXT); pop(); reprocess(IN_TABLE_BODY) }
        type == END && has(tableSections, tName) -> if (inScope(tName, TABLE_SCOPE) && inScope(Name.TR, TABLE_SCOPE)) { clearTo(ROW_CONTEXT); pop(); reprocess(IN_TABLE_BODY) }
        type == END && (tName == Name.BODY || tName == Name.CAPTION || tName == Name.COL || tName == Name.COLGROUP || tName == Name.HTML || tName == Name.TD || tName == Name.TH) -> {}
        else -> inTable(type)
    }
}

internal fun HtmlParser.inCell(type: Int) {
    when {
        type == END && (tName == Name.TD || tName == Name.TH) -> if (inScope(tName, TABLE_SCOPE)) { impliedEnds(-1); popUntil(tName); clearToMarker(); mode = IN_ROW }
        type == START && has(cellOrRow, tName) -> if (inScope(Name.TD, TABLE_SCOPE) || inScope(Name.TH, TABLE_SCOPE)) { closeCell(); again = true }
        type == END && (tName == Name.BODY || tName == Name.CAPTION || tName == Name.COL || tName == Name.COLGROUP || tName == Name.HTML) -> {}
        type == END && (tName == Name.TABLE || has(tableSections, tName) || tName == Name.TR) -> if (inScope(tName, TABLE_SCOPE)) { closeCell(); again = true }
        else -> inBody(type)
    }
}

private fun HtmlParser.closeCell() {
    impliedEnds(-1)
    while (depth > 0) { val n = pop(); if ((tagOf[n] == Name.TD || tagOf[n] == Name.TH) && nsOf[n] == HTML) break }
    clearToMarker()
    mode = IN_ROW
}
