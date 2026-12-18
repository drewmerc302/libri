package libri.engine.pages

import libri.engine.port.*

import libri.engine.book.ContentsEntry
import libri.engine.io.ByteSource
import libri.engine.io.Limits

/**
 * A PDF's outline as [ContentsEntry]s, its page (from 0, -1 for nowhere) as `chapter`. Broken parts are passed over,
 * never an error. From ISO 32000-1, 7.9.2, 7.9.6, 12.3.2, 12.3.3 and Annex D.
 */
object PdfOutline {
    fun read(source: ByteSource): List<ContentsEntry> {
        val out = ArrayList<ContentsEntry>()
        try {
            val file = PdfFile(source)
            if (file.encrypted) return emptyList()
            OutlineReader(file, out).read()
        } catch (e: Exception) {
            // A broken part, or the file gone from under it: what was read stays.
        } catch (e: StackOverflowError) {
        }
        return out
    }

    /** A PDF text string as words (UTF-16, UTF-8 or PDFDocEncoding), language marks left out, white space folded. */
    internal fun textString(b: ByteArray): String {
        val raw = when {
            b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> utf16(b, true)
            b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> utf16(b, false)
            b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(b, 3, b.size - 3, Charsets.UTF_8)
            else -> pdfDoc(b)
        }
        val out = StringBuilder(raw.length)
        var inMark = false
        for (c in raw) {
            if (c == '\u001B') { inMark = !inMark; continue }
            if (inMark) continue
            val space = c < ' ' || c == '\u007F' || c == '\u0085' || c == ' ' || c == ' ' || c == ' ' || c == '﻿' || Character.isWhitespace(c)
            if (space) { if (out.isNotEmpty() && out[out.length - 1] != ' ') out.append(' ') } else out.append(c)
        }
        return out.toString().trim()
    }

    private fun utf16(b: ByteArray, big: Boolean): String {
        val n = (b.size - 2) / 2
        val chars = CharArray(n)
        for (i in 0 until n) {
            val hi = b[2 + i * 2].toInt() and 0xFF
            val lo = b[3 + i * 2].toInt() and 0xFF
            chars[i] = (if (big) (hi shl 8) or lo else (lo shl 8) or hi).toChar()
        }
        return String(chars)
    }

    private fun pdfDoc(b: ByteArray): String {
        val chars = CharArray(b.size)
        for (i in b.indices) {
            val v = b[i].toInt() and 0xFF
            chars[i] = when (v) {
                in 0x18..0x1F -> LOW[v - 0x18]
                in 0x80..0xA0 -> HIGH[v - 0x80]
                else -> v.toChar()
            }
        }
        return String(chars)
    }

    /** PDFDocEncoding where it is not Latin-1 (the specification's Annex D): 0x18 to 0x1F, the accents alone. */
    private val LOW = charArrayOf('˘', 'ˇ', 'ˆ', '˙', '˝', '˛', '˚', '˜')

    /** And 0x80 to 0xA0 (0x9F has no character: a space stands for it). */
    private val HIGH = charArrayOf(
        '•', '†', '‡', '…', '—', '–', 'ƒ', '⁄',
        '‹', '›', '−', '‰', '„', '“', '”', '‘',
        '’', '‚', '™', 'ﬁ', 'ﬂ', 'Ł', 'Œ', 'Š',
        'Ÿ', 'Ž', 'ı', 'ł', 'œ', 'š', 'ž', ' ',
        '€',
    )
}

/** One reading of one file's outline into `out`. Every step is guarded: a broken part leaves its entries out, or their page unknown. */
private class OutlineReader(private val f: PdfFile, private val out: MutableList<ContentsEntry>) {
    private val catalog: PdfDict? = f.dict(f.trailer["Root"])
    private val destinations = PdfDestinations(f)
    private var steps = 0

    fun read() {
        val outlines = f.dict(catalog?.get("Outlines")) ?: return
        items(outlines["First"], 0, HashSet())
    }

    /** An item, then its siblings through /Next, each followed by its children. `seen` holds the items met, so a loop ends. */
    private fun items(first: Any?, depth: Int, seen: HashSet<Int>) {
        var at = first
        while (at != null && out.size < MAX_ENTRIES && ++steps <= MAX_STEPS) {
            if (at is PdfRef && !seen.add(at.num)) return
            val item = guarded { f.dict(at) } ?: return
            val title = guarded { (f.resolve(item["Title"]) as? PdfString)?.let { PdfOutline.textString(it.bytes) } } ?: ""
            val page = guarded { destinations.target(item) } ?: -1
            out += ContentsEntry(title, page, null, depth)
            if (depth < MAX_DEPTH) items(item["First"], depth + 1, seen)
            at = item["Next"]
        }
    }

    private companion object {
        const val MAX_ENTRIES = 50_000
        const val MAX_DEPTH = Limits.PDF_NESTING
        const val MAX_STEPS = 4_000_000
    }
}
