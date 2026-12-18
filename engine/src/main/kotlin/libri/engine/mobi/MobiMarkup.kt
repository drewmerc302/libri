package libri.engine.mobi

import libri.engine.port.*

/**
 * One chapter of a MOBI's text as the HTML the engine reads: an empty `<a id="fileposN">` before every filepos target
 * (before decoding, as the old app did, so the trees match), page breaks taken out, and Mobipocket's `filepos`,
 * `recindex` and paragraph `width`/`height` said as `href`, `src` and `style`. Added attributes go first and add no node.
 */
internal object MobiMarkup {
    fun chapter(book: MobiBook, index: Int): ByteArray {
        val text = book.textBytes
        val start = book.chapterStart(index)
        val end = book.chapterEnd(index)
        val raw = ByteBuilder(end - start + 256)
        var from = start
        var a = firstAnchor(book, start)
        while (a < book.anchorCount && book.anchorAt(a) < end) {
            val at = book.anchorAt(a)
            raw.add(text, from, at - from)
            val tag = "<a id=\"filepos${book.anchorText(a)}\"></a>".toByteArray(Charsets.ISO_8859_1)
            raw.add(tag, 0, tag.size)
            from = at
            a++
        }
        raw.add(text, from, end - from)
        val decoded = String(raw.data, 0, raw.size, book.textCharset)
        var html = rewrite(book, decoded)
        if (index == 0) book.coverToShow?.let { cover -> if (nothingToRead(html)) html = withCover(html, cover) }
        return html.toByteArray(Charsets.UTF_8)
    }

    /** Whether HTML has no word and no picture past its head: only tags, white space and entities like `&nbsp;`. */
    fun nothingToRead(html: String): Boolean {
        var inTag = false
        var inEntity = false
        var i = html.indexOf("</head", ignoreCase = true).coerceAtLeast(0)
        while (i < html.length) {
            val c = html[i]
            when {
                inTag -> if (c == '>') inTag = false
                c == '<' -> {
                    inTag = true
                    if (html.regionMatches(i + 1, "img", 0, 3, ignoreCase = true) || html.regionMatches(i + 1, "svg", 0, 3, ignoreCase = true)) return false
                }
                inEntity -> if (c == ';' || c.isWhitespace()) inEntity = false
                c == '&' -> inEntity = true
                c.isLetterOrDigit() -> return false
            }
            i++
        }
        return true
    }

    /** The cover's picture put right after `<body>` (or first, with no body tag), on a page of its own. */
    private fun withCover(html: String, cover: String): String {
        val tag = "<img src=\"$cover\" alt=\"\"/>"
        val body = Regex("<body[^>]*>", RegexOption.IGNORE_CASE).find(html)
        val at = body?.range?.last?.plus(1) ?: 0
        return html.substring(0, at) + tag + html.substring(at)
    }

    private fun firstAnchor(book: MobiBook, start: Int): Int {
        var lo = 0
        var hi = book.anchorCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (book.anchorAt(mid) < start) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** The end of a page break tag (`<mbp:pagebreak/>`, `< pagebreak>`) starting at `at`, or -1 when none starts there. */
    fun pageBreakEnd(b: ByteArray, at: Int, size: Int): Int {
        var i = at + 1
        while (i < size && b[i].toInt().toChar().isWhitespace()) i++
        if (startsWith(b, i, size, "mbp:")) i += 4
        if (!startsWith(b, i, size, "pagebreak")) return -1
        i += 9
        while (i < size && b[i] != '>'.code.toByte()) { if (b[i] == '<'.code.toByte()) return -1; i++ }
        return if (i < size) i + 1 else -1
    }

    private fun startsWith(b: ByteArray, at: Int, size: Int, what: String): Boolean {
        if (at + what.length > size) return false
        for (k in what.indices) {
            var c = b[at + k].toInt()
            if (c in 'A'.code..'Z'.code) c += 32
            if (c != what[k].code) return false
        }
        return true
    }

    private fun rewrite(book: MobiBook, s: String): String {
        val out = StringBuilder(s.length + 256)
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            if (c != '<') { out.append(c); i++; continue }
            val breakEnd = pageBreakEnd(s, i)
            if (breakEnd > 0) { i = breakEnd; continue }
            var j = i + 1
            while (j < n && (s[j].isLetterOrDigit() || s[j] == ':')) j++
            // A "<" no ">" ends ("if i<p and p<q") is written as "&lt;", or the parser would swallow the next tag.
            val close = if (j > i + 1) tagEnd(s, j) else 0
            if (close < 0) { out.append("&lt;"); i++; continue }
            val name = s.substring(i + 1, j).lowercase()
            if (name != "a" && name != "img" && name != "p") { out.append(c); i++; continue }
            val inside = s.substring(j, close)
            out.append('<').append(s, i + 1, j)
            when (name) {
                "a" -> value(inside, "filepos")?.let { v ->
                    val digits = v.takeWhile { it in '0'..'9' }
                    if (digits.isNotEmpty() && digits.length < 11) {
                        val chapter = book.chapterAt(digits.toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                        out.append(" href=\"part").append(chapter).append(".html#filepos").append(digits).append('"')
                    }
                }
                "img" -> value(inside, "recindex")?.let { v ->
                    val number = v.trim().toIntOrNull()
                    if (number != null) out.append(" src=\"rec/").append(number).append('"')
                }
                "p" -> if (value(inside, "style") == null) {
                    val width = value(inside, "width")?.let { length(it) }
                    val height = value(inside, "height")?.let { length(it) }
                    if (width != null || height != null) {
                        out.append(" style=\"")
                        if (width != null) out.append("text-indent:").append(width).append(';')
                        if (height != null) out.append("margin-top:").append(height).append(';')
                        out.append('"')
                    }
                }
            }
            out.append(inside).append('>')
            i = close + 1
        }
        return out.toString()
    }

    private fun pageBreakEnd(s: String, at: Int): Int {
        var i = at + 1
        val n = s.length
        while (i < n && s[i].isWhitespace()) i++
        if (s.regionMatches(i, "mbp:", 0, 4, ignoreCase = true)) i += 4
        if (!s.regionMatches(i, "pagebreak", 0, 9, ignoreCase = true)) return -1
        i += 9
        while (i < n && s[i] != '>') { if (s[i] == '<') return -1; i++ }
        return if (i < n) i + 1 else -1
    }

    /** The `>` that ends a tag whose attributes start at `from`, quotes respected; -1 when the text ends first. */
    private fun tagEnd(s: String, from: Int): Int {
        var i = from
        var quote = 0.toChar()
        while (i < s.length) {
            val c = s[i]
            if (quote != 0.toChar()) { if (c == quote) quote = 0.toChar() }
            else if ((c == '"' || c == '\'') && afterEquals(s, i)) quote = c
            else if (c == '>') return i
            else if (c == '<') return -1
            i++
        }
        return -1
    }

    /** Whether the last char before `i` that is not white space is `=`: a quote there opens a value. */
    private fun afterEquals(s: String, i: Int): Boolean {
        var k = i - 1
        while (k >= 0 && s[k].isWhitespace()) k--
        return k >= 0 && s[k] == '='
    }

    /** An attribute's value in a tag's attribute text, quoted or not; null when it has none. */
    private fun value(inside: String, name: String): String? {
        var i = 0
        val n = inside.length
        while (i < n) {
            val at = inside.indexOf(name, i, ignoreCase = true)
            if (at < 0) return null
            val before = if (at > 0) inside[at - 1] else ' '
            var j = at + name.length
            while (j < n && inside[j].isWhitespace()) j++
            if ((before.isWhitespace() || before == '"' || before == '\'') && j < n && inside[j] == '=') {
                j++
                while (j < n && inside[j].isWhitespace()) j++
                if (j < n && (inside[j] == '"' || inside[j] == '\'')) {
                    val end = inside.indexOf(inside[j], j + 1)
                    return if (end > j) inside.substring(j + 1, end) else inside.substring(j + 1)
                }
                var e = j
                while (e < n && !inside[e].isWhitespace() && inside[e] != '/' && inside[e] != '>') e++
                return inside.substring(j, e)
            }
            i = at + name.length
        }
        return null
    }

    /** A Mobipocket length as CSS: a bare number is in px; anything that is not a length is dropped. */
    private fun length(v: String): String? {
        val t = v.trim().lowercase()
        if (t.isEmpty()) return null
        var k = 0
        if (k < t.length && (t[k] == '-' || t[k] == '+')) k++
        val digits = k
        while (k < t.length && (t[k].isDigit() || t[k] == '.')) k++
        if (k == digits) return null
        val unit = t.substring(k)
        return when (unit) {
            "" -> t + "px"
            "px", "pt", "em", "ex", "%", "in", "cm", "mm", "pc" -> t
            else -> null
        }
    }
}
