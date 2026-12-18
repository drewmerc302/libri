package libri.engine.pages

import libri.engine.port.*

import libri.engine.io.BookError
import libri.engine.io.ByteSource
import libri.engine.io.Limits
import libri.engine.io.Zip
import libri.engine.io.bytes
import libri.engine.util.NaturalOrder

/**
 * A CBZ: a zip of pictures, read in place. Pages are the pictures in natural order ([NaturalOrder]), whatever folders
 * they sit in; system junk and anything that is not a picture are passed over. `ComicInfo.xml` gives the title and
 * whether it reads right to left. `source` is the file `zip` reads: a stored page is read from it directly.
 *
 * The old app counted pages in foliate's order (lower-case picture extensions, numeric collation): [oldIndex] and
 * [fromOldIndex] translate its saved places; the page's file name is tried first, as it cannot be counted wrong.
 */
class Comic(private val source: ByteSource, private val zip: Zip) {
    /** The pages in reading order. */
    val pages: List<Zip.Entry> = zip.entries.filter { isPage(it.name) }.sortedWith { a, b -> NaturalOrder.compare(a.name, b.name) }
    /** From ComicInfo.xml: `Manga` = `YesAndRightToLeft`. */
    val rightToLeft: Boolean
    val title: String
    /** The old app's pages, by name: foliate's list. */
    private val oldOrder: List<String> = zip.entries.map { it.name }.filter { n -> FOLIATE_EXTS.any { n.endsWith(it) } }.sortedWith(NaturalOrder)
    private val dataAt = LongArray(pages.size) { -1L }

    init {
        if (pages.isEmpty()) throw BookError(BookError.Kind.Empty, "no pictures inside")
        val info = zip.entries.firstOrNull { it.name.substringAfterLast('/').equals("ComicInfo.xml", ignoreCase = true) }?.let { e ->
            try { String(synchronized(zip) { zip.read(e, 1L shl 20) }, Charsets.UTF_8) } catch (x: BookError) { null }
        }
        title = info?.let { field(it, "Title") } ?: ""
        rightToLeft = info?.let { field(it, "Manga") }.equals("YesAndRightToLeft", ignoreCase = true)
    }

    /** A page's bytes; a stored entry, the usual case, costs one read. Thread-safe. Refused past [Limits.ENTRY_BYTES]. */
    fun bytes(page: Int): ByteArray {
        val e = pages[page]
        if (e.method != 0) return synchronized(zip) { zip.read(e) }
        if (e.size > Limits.ENTRY_BYTES) throw BookError(BookError.Kind.TooLarge, "${e.name} is larger than allowed")
        return source.bytes(dataStart(page), e.size.toInt())
    }

    /** The first `most` bytes of a page (its header, for its size); the whole page when it is compressed. */
    fun head(page: Int, most: Int): ByteArray {
        val e = pages[page]
        if (e.method != 0) return bytes(page)
        return source.bytes(dataStart(page), minOf(e.size, most.toLong()).toInt())
    }

    private fun dataStart(page: Int): Long {
        val known = dataAt[page]
        if (known >= 0) return known
        val e = pages[page]
        if (e.locked) throw BookError(BookError.Kind.Locked, "the entry is encrypted")
        val head = source.bytes(e.headerAt, 30)
        if (Zip.u32(head, 0) != 0x04034b50L) throw BookError(BookError.Kind.Damaged, "bad entry header")
        val at = e.headerAt + 30 + Zip.u16(head, 26) + Zip.u16(head, 28)
        if (at + e.size > source.size) throw BookError(BookError.Kind.Damaged, "an entry runs past the end of the file")
        dataAt[page] = at
        return at
    }

    fun name(page: Int): String = pages[page].name
    fun indexOfName(name: String): Int = pages.indexOfFirst { it.name == name }

    /** The page's number as the old app counted (for its place), or -1 when the old app had no such page. */
    fun oldIndex(page: Int): Int = oldOrder.indexOf(pages[page].name)

    /** The page the old app's number `index` was, or -1. */
    fun fromOldIndex(index: Int): Int = oldOrder.getOrNull(index)?.let { indexOfName(it) } ?: -1

    /** Each page's stored size: what the old app's place fraction was counted in. */
    fun byteSizes(): LongArray = LongArray(pages.size) { pages[it].size }

    companion object {
        private val PICTURE = Regex("\\.(jpe?g|png|webp|gif|avif|bmp)$", RegexOption.IGNORE_CASE)
        private val JUNK = setOf("thumbs.db", ".ds_store", "desktop.ini")
        /** The names foliate's comic-book.js made pages of. */
        private val FOLIATE_EXTS = listOf(".jpg", ".jpeg", ".png", ".gif", ".bmp", ".webp", ".svg", ".jxl", ".avif")

        fun isPage(name: String): Boolean {
            val parts = name.split('/')
            if (parts.any { it.equals("__MACOSX", ignoreCase = true) || it.startsWith(".") }) return false
            if (parts.last().lowercase() in JUNK) return false
            return PICTURE.containsMatchIn(name)
        }

        /** A field of ComicInfo.xml, read as text (no DOCTYPE is ever parsed), its entities put back. */
        private fun field(xml: String, name: String): String? =
            Regex("<$name\\b[^>]*>([\\s\\S]*?)</$name>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.let(::unescape)?.trim()?.ifEmpty { null }

        private fun unescape(text: String): String {
            Regex("<!\\[CDATA\\[([\\s\\S]*?)]]>").find(text)?.let { return it.groupValues[1] }
            return Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);").replace(text) { m ->
                val c = m.groupValues[1]
                when {
                    c == "amp" -> "&"
                    c == "lt" -> "<"
                    c == "gt" -> ">"
                    c == "quot" -> "\""
                    c == "apos" -> "'"
                    else -> {
                        val code = if (c.startsWith("#x")) c.substring(2).toIntOrNull(16) else c.substring(1).toIntOrNull()
                        if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else m.value
                    }
                }
            }
        }
    }
}
