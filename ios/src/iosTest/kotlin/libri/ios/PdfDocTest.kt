@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.ios

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import java.io.File
import kotlinx.cinterop.useContents
import libri.app.platform.PdfDoc
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSMutableData
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.PDFKit.PDFDocument
import platform.UIKit.NSFontAttributeName
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsBeginPDFContextToData
import platform.UIKit.UIGraphicsBeginPDFPageWithInfo
import platform.UIKit.UIGraphicsEndPDFContext
import platform.UIKit.UIGraphicsGetCurrentContext
import platform.UIKit.UIGraphicsSetPDFContextURLForRect
import platform.UIKit.drawAtPoint
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import libri.ios.platform.toByteArray

class PdfDocTest {
    @AfterTest fun clean() = Scratch.cleanUp()

    /**
     * A two page PDF made now: page 1 is 612 x 792 with a red box at (50,50)-(150,100) from the top left, the words "Hello
     * libri world" at (72,200) and a link to a web address over the box; page 2 is 300 x 400 and has the words "Second page".
     */
    private fun makePdf(): File {
        val data = NSMutableData()
        UIGraphicsBeginPDFContextToData(data, CGRectMake(0.0, 0.0, 612.0, 792.0), null)
        UIGraphicsBeginPDFPageWithInfo(CGRectMake(0.0, 0.0, 612.0, 792.0), null)
        val context = UIGraphicsGetCurrentContext()
        CGContextSetRGBFillColor(context, 1.0, 0.0, 0.0, 1.0)
        CGContextFillRect(context, CGRectMake(50.0, 50.0, 100.0, 50.0))
        // The link rectangle is in PDF page space (y up), unlike the drawing calls: the box is 50..100 from the top of a 792 high page.
        UIGraphicsSetPDFContextURLForRect(NSURL.URLWithString("https://example.com/")!!, CGRectMake(50.0, 692.0, 100.0, 50.0))
        CGContextSetRGBFillColor(context, 0.0, 0.0, 0.0, 1.0)
        (("Hello libri world") as NSString).drawAtPoint(CGPointMake(72.0, 200.0), withAttributes = mapOf<Any?, Any?>(NSFontAttributeName to UIFont.systemFontOfSize(24.0)))
        UIGraphicsBeginPDFPageWithInfo(CGRectMake(0.0, 0.0, 300.0, 400.0), null)
        (("Second page") as NSString).drawAtPoint(CGPointMake(20.0, 20.0), withAttributes = mapOf<Any?, Any?>(NSFontAttributeName to UIFont.systemFontOfSize(18.0)))
        UIGraphicsEndPDFContext()
        val file = File(Scratch.dir(), "test.pdf")
        file.writeBytes(data.toByteArray())
        return file
    }

    private fun open(file: File) = PdfDoc(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))

    private fun red(argb: Int) = (argb ushr 16 and 255) > 200 && (argb ushr 8 and 255) < 60 && (argb and 255) < 60
    private fun white(argb: Int) = argb == -1

    @Test fun pageCountAndSizeInPoints() {
        val doc = open(makePdf())
        assertEquals(false, doc.locked)
        assertEquals(2, doc.pageCount)
        assertEquals(listOf(612f, 792f), doc.size(0).toList())
        assertEquals(listOf(300f, 400f), doc.size(1).toList())
        doc.close()
    }

    @Test fun page1RendersToABitmapWithItsPixelsInPlace() {
        val doc = open(makePdf())
        // The whole page at one pixel a point.
        val bitmap = Bitmap.createBitmap(612, 792, Bitmap.Config.ARGB_8888)
        doc.render(0, 0f, 0f, 612f, 792f, bitmap)
        val pixels = IntArray(612 * 792)
        bitmap.getPixels(pixels, 0, 612, 0, 0, 612, 792)
        assertTrue(pixels.any { !white(it) }, "not blank")
        assertTrue(red(bitmap.getPixel(100, 75)), "red box at its place from the top left: ${bitmap.getPixel(100, 75).toString(16)}")
        assertTrue(white(bitmap.getPixel(100, 400)), "white elsewhere")
        assertTrue(white(bitmap.getPixel(500, 75)), "white right of the box")
        assertTrue(white(bitmap.getPixel(100, 700)), "white below: the box is not flipped to the bottom")
        // The words are drawn (dark pixels near (72,200)).
        var dark = 0
        for (y in 195..235) for (x in 70..250) if ((pixels[y * 612 + x] and 255) < 100) dark++
        assertTrue(dark > 100, "text pixels $dark")
        // A rectangle of the page at twice the size: the same box, twice as big.
        val zoom = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        doc.render(0, 0f, 25f, 200f, 125f, zoom)
        assertTrue(red(zoom.getPixel(200, 100)), "box centre at (100,75)-(0,25) x2")
        assertTrue(red(zoom.getPixel(110, 60)), "box inside at its corner")
        assertTrue(white(zoom.getPixel(90, 60)), "left of the box")
        assertTrue(white(zoom.getPixel(200, 10)), "above the box")
        // Page 2 renders at its own size.
        val second = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        doc.render(1, 0f, 0f, 300f, 400f, second)
        assertTrue(white(second.getPixel(290, 390)))
        doc.close()
    }

    @Test fun textSearchSelectionAndLinks() {
        val doc = open(makePdf())
        val text = doc.text(0)
        assertTrue(text.contains("Hello libri world"), "text: $text")
        assertTrue(doc.text(1).contains("Second page"))
        // Search ignores case and says where in the page's text each match starts, with rectangles.
        val found = doc.matches(0, "LIBRI")
        assertEquals(1, found.size)
        assertEquals(text.indexOf("libri"), found[0].start)
        assertEquals(4, found[0].boxes.size)
        val (l, t, r, b) = found[0].boxes.toList()
        assertTrue(l in 100f..170f && r > l && r < 260f, "match x $l..$r")
        assertTrue(t in 190f..225f && b > t && b < 250f, "match y $t..$b")
        assertEquals(emptyList(), doc.matches(0, "absent"))
        assertEquals(emptyList(), doc.matches(0, ""))
        // The word at a point, and the words between two.
        val word = assertNotNull(doc.select(0, 80f, 215f, 80f, 215f))
        assertEquals("Hello", word.text.trim())
        val span = assertNotNull(doc.select(0, 75f, 215f, 200f, 215f))
        assertTrue(span.text.contains("Hello") && span.text.contains("libri"), span.text)
        assertTrue(span.boxes.size >= 4)
        // Where there is no text.
        assertNull(doc.select(0, 400f, 600f, 410f, 610f))
        // The link: a web address over the box, in page points from the top left.
        val links = doc.links(0)
        assertEquals(1, links.size)
        assertEquals(-1, links[0].page)
        assertEquals("https://example.com/", links[0].url)
        val box = links[0].bounds[0]
        assertTrue(box.left in 45f..55f && box.top in 45f..55f && box.right in 145f..155f && box.bottom in 95f..105f, "link box ${box.left},${box.top},${box.right},${box.bottom}")
        assertEquals(emptyList(), doc.links(1))
        doc.close()
    }

    @Test fun aRotatedPageIsShownTurned() {
        val file = makePdf()
        val source = PDFDocument(uRL = NSURL.fileURLWithPath(file.getPath()))
        source.pageAtIndex(0u)!!.rotation = 90
        val turned = File(file.getParentFile(), "turned.pdf")
        turned.writeBytes(source.dataRepresentation()!!.toByteArray())
        val doc = open(turned)
        assertEquals(listOf(792f, 612f), doc.size(0).toList())
        val bitmap = Bitmap.createBitmap(792, 612, Bitmap.Config.ARGB_8888)
        doc.render(0, 0f, 0f, 792f, 612f, bitmap)
        // Turned a quarter clockwise, the box that was at the top left is at the top right: x from 792-100 to 792-50, y from 50 to 150.
        assertTrue(red(bitmap.getPixel(717, 100)), "box moved to the top right: ${bitmap.getPixel(717, 100).toString(16)}")
        assertTrue(white(bitmap.getPixel(100, 75)))
        // A link's box follows the page.
        val box = doc.links(0)[0].bounds[0]
        assertTrue(box.left in 685f..700f && box.right in 735f..745f && box.top in 45f..55f && box.bottom in 145f..155f, "turned link ${box.left},${box.top},${box.right},${box.bottom}")
        doc.close()
    }

    @Test fun aFileThatIsNotAPdfThrows() {
        val file = Scratch.write(File(Scratch.dir(), "nope.pdf"), "this is not a pdf")
        assertFailsWith<java.io.IOException> { open(file) }
    }

    @Test fun aPdfOpensThroughTheDescriptorsPath() {
        val file = makePdf()
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val path = libri.ios.platform.pathOfFd(fd.getFd())
        assertNotNull(path)
        assertTrue(path.endsWith("/test.pdf"), path)
        val doc = PdfDoc(fd)
        assertEquals(2, doc.pageCount)
        assertTrue(doc.text(0).contains("Hello libri world"))
        doc.close()
    }

    @Test fun aNonPdfClosesItsDescriptor() {
        val file = Scratch.write(File(Scratch.dir(), "nope2.pdf"), "this is not a pdf")
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val n = fd.getFd()
        assertFailsWith<java.io.IOException> { PdfDoc(fd) }
        assertEquals(-1, platform.posix.fcntl(n, platform.posix.F_GETFD))
    }
}
