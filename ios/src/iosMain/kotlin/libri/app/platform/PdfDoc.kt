package libri.app.platform

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.os.ParcelFileDescriptor
import libri.engine.book.ContentsEntry
import libri.engine.io.ByteSource
import libri.engine.pages.PdfOutline
import libri.engine.pages.PdfPageLink
import libri.ios.platform.PdfKitDoc
import libri.ios.platform.pathOfFd
import libri.ios.platform.readAll
import libri.ios.platform.toNSData
import java.io.IOException
import platform.Foundation.NSURL

/**
 * A PDF through PDFKit and CoreGraphics (see libri.ios.platform.PdfKitDoc), which give page text, search, selection and
 * links; the contents list and most links come from the engine's own readers (PdfOutline, PdfLinks), as on Android. Every
 * call is made on the reading thread and holds this object's lock. `descriptor` is owned from here on. A file that asks for a
 * password opens with [locked] true; [unlock] opens it with one. `source` is Android's fallback text reader on Android
 * 13 and 14; PDFKit reads the text on every iOS, so it goes unused here.
 */
@Suppress("UNUSED_PARAMETER")
class PdfDoc(private val descriptor: ParcelFileDescriptor, source: ByteSource? = null) {
    private var doc: PdfKitDoc? = null
    private val sizes = HashMap<Int, FloatArray>()

    /** True when the file asks for a password; [unlock] must then succeed before anything else. */
    var locked: Boolean = false
        private set

    init {
        // File-backed where the descriptor names a path (nothing read into memory); the whole file only without one.
        // The descriptor is let go of on every way out that does not end in a PDF.
        val opened = try {
            val path = pathOfFd(descriptor.getFd())
            if (path != null) PdfKitDoc.open(NSURL.fileURLWithPath(path)) else PdfKitDoc.open(readAll(descriptor).toNSData())
        } catch (e: Throwable) {
            try { descriptor.close() } catch (_: Exception) { }
            throw e
        }
        if (opened == null) {
            try { descriptor.close() } catch (_: Exception) { }
            throw IOException("the PDF cannot be read")
        }
        doc = opened
        locked = opened.locked
    }

    val pageCount: Int get() = synchronized(this) { if (locked) 0 else doc?.pageCount ?: 0 }

    fun unlock(password: String): Boolean = synchronized(this) {
        if (!locked) return true
        val ok = doc?.unlock(password) ?: false
        if (ok) locked = false
        ok
    }

    /** A page's size in points (1/72 inch): width, height, as the viewer shows it (its crop box, turned by its rotation). */
    fun size(page: Int): FloatArray = synchronized(this) { sizes.getOrPut(page) { open().size(page) } }

    /**
     * Renders a rectangle of a page (page points, from its top left) into `into`, white under it as on paper. A night look
     * is a color filter applied when the picture is drawn (PicturePages), so switching it renders nothing again.
     */
    fun render(page: Int, left: Float, top: Float, right: Float, bottom: Float, into: Bitmap) = synchronized(this) {
        val w = into.width
        val h = into.height
        into.eraseColor(Color.WHITE)
        val pixels = open().render(page, left, top, right, bottom, w, h)
        into.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /** The page's words, as the file gives them. */
    fun text(page: Int): String = synchronized(this) { open().text(page) }

    /**
     * Every match of `query` on a page, in the page's order (ignoring case): where each starts in the page's text ([text])
     * and its rectangles, four numbers each, in page points.
     */
    fun matches(page: Int, query: String): List<PdfMatch> = synchronized(this) {
        open().matches(page, query).map { PdfMatch(it.start, boxes(it.boxes)) }
    }

    /**
     * The words between two points of a page (page points), or the word at a point when both are the same: their text and
     * rectangles. Null where there is no text (a scanned page) or nothing under the points.
     */
    fun select(page: Int, x0: Float, y0: Float, x1: Float, y1: Float): PdfMatch? = synchronized(this) {
        open().select(page, x0, y0, x1, y1)?.let { PdfMatch(0, boxes(it.boxes), it.text) }
    }

    private fun boxes(list: List<libri.ios.platform.PdfBox>): FloatArray {
        val out = FloatArray(list.size * 4)
        list.forEachIndexed { i, b -> out[i * 4] = b.left; out[i * 4 + 1] = b.top; out[i * 4 + 2] = b.right; out[i * 4 + 3] = b.bottom }
        return out
    }

    /** Whether the engine's own text reader could not read the page. PDFKit reads every page here, so never. */
    fun unread(page: Int): Boolean = false

    /** The page's links: where each lies (rectangles in page points) and where it goes. */
    fun links(page: Int): List<PdfLink> = synchronized(this) {
        open().links(page).map { l -> PdfLink(l.page, l.url, l.boxes.map { RectF(it.left, it.top, it.right, it.bottom) }) }
    }

    /** The contents list, read from the file by the engine. */
    fun contents(source: ByteSource): List<ContentsEntry> = PdfOutline.read(source)

    fun close() = synchronized(this) {
        doc = null
        try { descriptor.close() } catch (e: IOException) { /* let go either way */ }
    }

    private fun open(): PdfKitDoc = doc ?: throw IOException("the PDF is not open")

    companion object {
        /** Android's PDF module update (SDK extension S); none on iOS. */
        fun sExtension(): Int = 0

        /** Which way this device draws and reads a PDF, for Report a problem: PDFKit, its text too, as [WAY_PLATFORM]. */
        fun way(): Int = WAY_PLATFORM

        /** The platform draws the PDF and reads its text. */
        const val WAY_PLATFORM = 0
        /** Android 13 and 14 with the PDF module updated. */
        const val WAY_UPDATED = 1
        /** Android 13 and 14 without it: the text read by the engine. */
        const val WAY_ENGINE_TEXT = 2
    }
}

/**
 * A search's match on a PDF page, or a selection's words: where it starts in the page's text, its rectangles (left, top,
 * right, bottom in page points), and for a selection its words.
 */
class PdfMatch(val start: Int, val boxes: FloatArray, val text: String = "")

/** A link on a PDF page: to page `page` of the book (0 or more), or out to `url` (page -1); `bounds` in page points. */
class PdfLink(val page: Int, val url: String?, val bounds: List<RectF> = emptyList()) {
    companion object {
        /** A link the engine read from the file itself. */
        fun of(link: PdfPageLink) = PdfLink(link.page, link.url, listOf(RectF(link.box[0], link.box[1], link.box[2], link.box[3])))
    }
}
