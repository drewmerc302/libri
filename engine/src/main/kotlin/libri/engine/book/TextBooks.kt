package libri.engine.book

import libri.engine.port.*

import libri.engine.epub.EpubBook
import libri.engine.fb2.Fb2Book
import libri.engine.io.BookError
import libri.engine.io.ByteSource
import libri.engine.io.Limits
import libri.engine.io.Zip
import libri.engine.io.bytes
import libri.engine.mobi.MobiBook
import libri.engine.util.Interner

/** Opens a book of text by what its first bytes say it is, whatever its name: EPUB, FB2, FBZ, or MOBI and AZW. */
object TextBooks {
    /**
     * The book in `source`, read in place (an EPUB, a MOBI) or whole (an FB2). Throws a [BookError]: Unsupported (AZW3
     * among them), Protected, Damaged, TooLarge.
     */
    fun open(source: ByteSource, names: Interner): TextBook = try {
        opened(source, names)
    } catch (e: Throwable) {
        // Whatever a broken file made a reader trip over is a damaged book; only what no book can be blamed for goes on up.
        throw BookError.from(e) ?: e
    }

    private fun opened(source: ByteSource, names: Interner): TextBook {
        val head = source.bytes(0, minOf(source.size, 1024L).toInt())
        if (head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2].toInt() == 3 && head[3].toInt() == 4) {
            val zip = Zip(source)
            val epub = zip.find("META-INF/container.xml") != null || zip.find("mimetype") != null
            if (!epub && zip.entries.any { it.name.lowercase().endsWith(".fb2") }) return Fb2Book.fromZip(zip, names)
            return EpubBook(zip, names)
        }
        if (head.size >= 68 && String(head, 60, 8, Charsets.ISO_8859_1) == "BOOKMOBI") return MobiBook(source, names)
        if (isFictionBook(head)) {
            if (source.size > Limits.FB2_BYTES) throw BookError(BookError.Kind.TooLarge, "the file is too large")
            return Fb2Book(source.bytes(0, source.size.toInt()), names)
        }
        throw BookError(BookError.Kind.Unsupported, "not a book of text Libri reads")
    }

    /** `<FictionBook` in the first bytes, in a one-byte encoding or UTF-8, or in UTF-16. */
    private fun isFictionBook(head: ByteArray): Boolean {
        val one = String(head, Charsets.ISO_8859_1)
        if (one.contains("<FictionBook")) return true
        val two = StringBuilder()
        for (b in head) if (b.toInt() != 0) two.append(b.toInt().toChar())
        return two.contains("<FictionBook")
    }
}
