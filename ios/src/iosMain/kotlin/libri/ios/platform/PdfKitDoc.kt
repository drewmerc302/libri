package libri.ios.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGAffineTransformInvert
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextConcatCTM
import platform.CoreGraphics.CGContextDrawPDFPage
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGPDFPageGetBoxRect
import platform.CoreGraphics.CGPDFPageGetDrawingTransform
import platform.CoreGraphics.CGPDFPageGetRotationAngle
import platform.CoreGraphics.CGPDFPageRef
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGInterpolationQuality
import platform.CoreGraphics.kCGPDFCropBox
import platform.Foundation.NSMakeRange
import platform.Foundation.NSURL
import platform.PDFKit.PDFActionGoTo
import platform.PDFKit.destination
import platform.PDFKit.URL
import platform.PDFKit.PDFActionURL
import platform.PDFKit.PDFDocument
import platform.PDFKit.PDFPage
import platform.PDFKit.PDFSelection

/** A rectangle in page points from the page's top left, as the app's PDF code works in. */
class PdfBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A search match or a selection: where its text starts in the page's text, its rectangles, its text. */
class PdfHit(val start: Int, val boxes: List<PdfBox>, val text: String)

/** A link on a page: to page `page` (0 or more), or to `url` (page -1); where it lies. */
class PdfRegion(val page: Int, val url: String?, val boxes: List<PdfBox>)

/**
 * A PDF through PDFKit and CoreGraphics (the work of PdfDoc): page count and size, a rectangle of a page drawn into pixels,
 * its text, search, the words between two points, links. Pages are shown as the viewer shows them: their crop box, turned by
 * their rotation, with coordinates in points from the top left. Not thread safe; the caller holds one thread at a time.
 */
@OptIn(ExperimentalForeignApi::class)
class PdfKitDoc private constructor(private val document: PDFDocument) {
    /** True when the file asks for a password; [unlock] must then succeed before anything else. */
    val locked: Boolean get() = document.isLocked()

    val pageCount: Int get() = document.pageCount.toInt()

    fun unlock(password: String): Boolean = document.unlockWithPassword(password)

    /** A page's turned crop box: width, height in points. */
    fun size(page: Int): FloatArray {
        val g = geometry(page)
        return floatArrayOf(g.width.toFloat(), g.height.toFloat())
    }

    /**
     * The rectangle (page points from the top left) drawn into `width` x `height` pixels, white under it as on paper: one
     * Int per pixel, row by row from the top, as 0xAARRGGBB (opaque).
     */
    fun render(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int, height: Int): IntArray {
        val pixels = IntArray(width * height) { -1 }
        if (width <= 0 || height <= 0 || right <= left || bottom <= top) return pixels
        val g = geometry(page)
        val space = CGColorSpaceCreateDeviceRGB()
        try {
            pixels.usePinned { pinned ->
                // Little-endian 32-bit words, alpha first: a pixel reads as 0xAARRGGBB, an Android ARGB int.
                val info = CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little
                val context = CGBitmapContextCreate(pinned.addressOf(0), width.convert(), height.convert(), 8.convert(), (width * 4).convert(), space, info)
                    ?: return pixels
                try {
                    CGContextSetRGBFillColor(context, 1.0, 1.0, 1.0, 1.0)
                    CGContextFillRect(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
                    CGContextSetInterpolationQuality(context, platform.CoreGraphics.kCGInterpolationHigh)
                    // Pixel row 0 is the top: the context's y runs up, so flip it, then scale points to pixels, then put the
                    // wanted rectangle's corner at the origin; then turn y down inside the page, then into the box's space.
                    CGContextTranslateCTM(context, 0.0, height.toDouble())
                    CGContextScaleCTM(context, width.toDouble() / (right - left), -(height.toDouble() / (bottom - top)))
                    CGContextTranslateCTM(context, -left.toDouble(), -top.toDouble())
                    CGContextTranslateCTM(context, 0.0, g.height)
                    CGContextScaleCTM(context, 1.0, -1.0)
                    CGContextConcatCTM(context, g.drawing)
                    CGContextDrawPDFPage(context, g.ref)
                } finally {
                    CGContextRelease(context)
                }
            }
        } finally {
            CGColorSpaceRelease(space)
        }
        return pixels
    }

    /** The page's words, as the file's own text gives them. */
    fun text(page: Int): String = page(page).string ?: ""

    /** Every match of `query` in a page's text, ignoring case, in the page's order, non-overlapping. */
    fun matches(page: Int, query: String): List<PdfHit> {
        if (query.isEmpty()) return emptyList()
        val p = page(page)
        val g = geometry(page)
        val text = p.string ?: return emptyList()
        val out = ArrayList<PdfHit>()
        var from = 0
        while (true) {
            val at = text.indexOf(query, from, ignoreCase = true)
            if (at < 0) break
            val sel = p.selectionForRange(NSMakeRange(at.convert(), query.length.convert()))
            out.add(PdfHit(at, boxesOf(sel, p, g), text.substring(at, at + query.length)))
            from = at + query.length
        }
        return out
    }

    /** The words between two points (page points from the top left), or the word at a point when both are alike; null where there is no text. */
    fun select(page: Int, x0: Float, y0: Float, x1: Float, y1: Float): PdfHit? {
        val p = page(page)
        val g = geometry(page)
        val a = g.toPage(x0.toDouble(), y0.toDouble())
        val b = g.toPage(x1.toDouble(), y1.toDouble())
        val sel = (if (x0 == x1 && y0 == y1) p.selectionForWordAtPoint(CGPointMake(a.first, a.second)) else p.selectionFromPoint(CGPointMake(a.first, a.second), CGPointMake(b.first, b.second)))
            ?: return null
        val text = sel.string ?: return null
        if (text.isBlank()) return null
        return PdfHit(0, boxesOf(sel, p, g), text)
    }

    /** The page's links: to another page of the file, or out to an address. */
    fun links(page: Int): List<PdfRegion> {
        val p = page(page)
        val g = geometry(page)
        val out = ArrayList<PdfRegion>()
        for (a in p.annotations) {
            val annotation = a as? platform.PDFKit.PDFAnnotation ?: continue
            if (annotation.type?.removePrefix("/") != "Link") continue
            val box = annotation.bounds.useContents { g.fromPage(origin.x, origin.y, size.width, size.height) }
            val to = annotation.destination?.page ?: (annotation.action as? PDFActionGoTo)?.destination?.page
            val url = annotation.URL ?: (annotation.action as? PDFActionURL)?.URL
            when {
                to != null -> out.add(PdfRegion(document.indexForPage(to).toInt(), null, listOf(box)))
                url != null -> out.add(PdfRegion(-1, url.absoluteString, listOf(box)))
            }
        }
        return out
    }

    private fun page(index: Int): PDFPage =
        document.pageAtIndex(index.convert()) ?: throw IndexOutOfBoundsException("no page $index")

    private fun boxesOf(selection: PDFSelection?, page: PDFPage, g: Geometry): List<PdfBox> {
        if (selection == null) return emptyList()
        val lines = selection.selectionsByLine().filterIsInstance<PDFSelection>()
        return lines.map { line -> line.boundsForPage(page).useContents { g.fromPage(origin.x, origin.y, size.width, size.height) } }
    }

    private val geometries = HashMap<Int, Geometry>()

    private fun geometry(index: Int): Geometry = geometries.getOrPut(index) {
        val ref = page(index).pageRef ?: throw IllegalStateException("page $index has no content")
        val box = CGPDFPageGetBoxRect(ref, kCGPDFCropBox).useContents { doubleArrayOf(size.width, size.height) }
        val turned = ((CGPDFPageGetRotationAngle(ref) % 360) + 360) % 360
        val w = if (turned == 90 || turned == 270) box[1] else box[0]
        val h = if (turned == 90 || turned == 270) box[0] else box[1]
        val drawing = CGPDFPageGetDrawingTransform(ref, kCGPDFCropBox, CGRectMake(0.0, 0.0, w, h), 0, true)
        val m = drawing.useContents { doubleArrayOf(a, b, c, d, tx, ty) }
        val inverse = CGAffineTransformInvert(drawing).useContents { doubleArrayOf(a, b, c, d, tx, ty) }
        Geometry(ref, w, h, drawing, m, inverse)
    }

    /**
     * One page's way between PDF user space (y up, what PDFKit speaks) and the page as shown in points from the top left.
     * `drawing` maps user space into a `width` x `height` box with y up.
     */
    private class Geometry(
        val ref: CGPDFPageRef,
        val width: Double,
        val height: Double,
        val drawing: kotlinx.cinterop.CValue<platform.CoreGraphics.CGAffineTransform>,
        private val m: DoubleArray,
        private val inv: DoubleArray,
    ) {
        /** A point from the top left, in user space. */
        fun toPage(x: Double, y: Double): Pair<Double, Double> {
            val yUp = height - y
            return Pair(inv[0] * x + inv[2] * yUp + inv[4], inv[1] * x + inv[3] * yUp + inv[5])
        }

        /** A user-space rectangle (origin and size) as a box from the top left. */
        fun fromPage(x: Double, y: Double, w: Double, h: Double): PdfBox {
            val xs = DoubleArray(4)
            val ys = DoubleArray(4)
            val px = doubleArrayOf(x, x + w, x, x + w)
            val py = doubleArrayOf(y, y, y + h, y + h)
            for (i in 0 until 4) {
                xs[i] = m[0] * px[i] + m[2] * py[i] + m[4]
                ys[i] = height - (m[1] * px[i] + m[3] * py[i] + m[5])
            }
            return PdfBox(xs.min().toFloat(), ys.min().toFloat(), xs.max().toFloat(), ys.max().toFloat())
        }
    }

    companion object {
        /** The PDF at `url`; null when it cannot be read as one. */
        fun open(url: NSURL): PdfKitDoc? = made { PDFDocument(uRL = url) }

        fun open(data: platform.Foundation.NSData): PdfKitDoc? = made { PDFDocument(data = data) }

        /** The constructor of a file PDFKit cannot read answers null, which Kotlin turns into a NullPointerException. */
        private fun made(make: () -> PDFDocument): PdfKitDoc? = try {
            PdfKitDoc(make()).takeIf { it.document.pageCount > 0UL || it.locked }
        } catch (e: NullPointerException) {
            null
        }
    }
}
