package libri.engine.xml

import libri.engine.port.*

import libri.engine.util.grown
import libri.engine.xml.HtmlParser.Companion.HTML
import libri.engine.xml.HtmlParser.Companion.MARKER

// The list of active formatting elements; MARKER separates the ones inside a cell, a caption or an object.

internal fun HtmlParser.pushMarker() { fmt = fmt.grown(fmtCount + 1); fmt[fmtCount++] = MARKER }

internal fun HtmlParser.clearToMarker() { while (fmtCount > 0) { val e = fmt[--fmtCount]; if (e == MARKER) break } }

internal fun HtmlParser.fmtIndexOf(node: Int): Int { for (i in fmtCount - 1 downTo 0) if (fmt[i] == node) return i; return -1 }

internal fun HtmlParser.removeFormatting(i: Int) { System.arraycopy(fmt, i + 1, fmt, i, fmtCount - i - 1); fmtCount-- }

private fun HtmlParser.insertFormatting(at: Int, node: Int) {
    fmt = fmt.grown(fmtCount + 1)
    System.arraycopy(fmt, at, fmt, at + 1, fmtCount - at)
    fmt[at] = node
    fmtCount++
}

internal fun HtmlParser.formattingAfterMarker(tag: Int): Int {
    for (i in fmtCount - 1 downTo 0) { val e = fmt[i]; if (e == MARKER) return -1; if (tagOf[e] == tag) return i }
    return -1
}

/** Adds a formatting element; a fourth one just like three already there pushes the earliest out (the standard's "Noah's Ark"). */
internal fun HtmlParser.pushFormatting(node: Int) {
    var same = 0
    var earliest = -1
    for (i in fmtCount - 1 downTo 0) {
        val e = fmt[i]
        if (e == MARKER) break
        if (tagOf[e] == tagOf[node] && sameAttributes(e, node)) { same++; earliest = i }
    }
    if (same >= 3) removeFormatting(earliest)
    fmt = fmt.grown(fmtCount + 1)
    fmt[fmtCount++] = node
}

private fun HtmlParser.sameAttributes(a: Int, b: Int): Boolean {
    if (r1[a] - r0[a] != r1[b] - r0[b]) return false
    for (i in r0[a] until r1[a]) {
        var found = false
        for (j in r0[b] until r1[b]) if (an[i] == an[j] && sameChars(av0[i], av1[i], av0[j], av1[j])) { found = true; break }
        if (!found) return false
    }
    return true
}

private fun HtmlParser.sameChars(a0: Int, a1: Int, b0: Int, b1: Int): Boolean {
    if (a1 - a0 != b1 - b0) return false
    for (k in 0 until a1 - a0) if (pool[a0 + k] != pool[b0 + k]) return false
    return true
}

internal fun HtmlParser.reconstruct() {
    if (fmtCount == 0) return
    var i = fmtCount - 1
    if (fmt[i] == MARKER || stackIndexOf(fmt[i]) >= 0) return
    while (i > 0) { val e = fmt[i - 1]; if (e == MARKER || stackIndexOf(e) >= 0) break; i-- }
    while (i < fmtCount) {
        if (room() >= 0) i-- // the element closed to make room was one of these, and is gone from the list
        val clone = cloneOf(fmt[i])
        place(current())
        insertNode(clone)
        push(clone)
        fmt[i] = clone
        i++
    }
}

/** The adoption agency for a formatting element closed out of order; false when there is none to close. */
internal fun HtmlParser.adoption(subject: Int): Boolean {
    val cur = current()
    if (tagOf[cur] == subject && nsOf[cur] == HTML && fmtIndexOf(cur) < 0) { pop(); return true }
    for (outer in 0 until 8) {
        val fi = formattingAfterMarker(subject)
        if (fi < 0) return false
        val fe = fmt[fi]
        val si = stackIndexOf(fe)
        if (si < 0) { removeFormatting(fi); return true }
        if (!inScopeNode(fe)) return true
        var fbi = -1
        for (i in si + 1 until depth) if (isSpecial(stack[i])) { fbi = i; break }
        if (fbi < 0) { depth = si; removeFormatting(fi); return true }
        val furthest = stack[fbi]
        val common = stack[si - 1]
        var bookmark = fi
        var index = fbi
        var lastNode = furthest
        var inner = 0
        while (true) {
            inner++
            index--
            var node = stack[index]
            if (node == fe) break
            var ni = fmtIndexOf(node)
            if (inner > 3 && ni >= 0) { removeFormatting(ni); if (ni < bookmark) bookmark--; ni = -1 }
            if (ni < 0) {
                System.arraycopy(stack, index + 1, stack, index, depth - index - 1)
                depth--
                continue
            }
            val clone = cloneOf(node)
            fmt[ni] = clone
            stack[index] = clone
            node = clone
            if (lastNode == furthest) bookmark = ni + 1
            detach(lastNode)
            append(node, lastNode)
            lastNode = node
        }
        detach(lastNode)
        place(common)
        insertNode(lastNode)
        val clone = cloneOf(fe)
        var child = firstOf[furthest]
        while (child != 0) { val next = nextOf[child]; detach(child); append(clone, child); child = next }
        append(furthest, clone)
        val at = fmtIndexOf(fe)
        if (at >= 0) { removeFormatting(at); if (at < bookmark) bookmark-- }
        insertFormatting(bookmark.coerceIn(0, fmtCount), clone)
        removeFromStack(fe)
        insertInStack(stackIndexOf(furthest) + 1, clone)
    }
    return true
}
