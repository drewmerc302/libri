@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package android.graphics.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.IOException
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGAffineTransformMake
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextClipToRect
import platform.CoreGraphics.CGContextConcatCTM
import platform.CoreGraphics.CGContextDrawPDFPage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGDataProviderCreateWithCFData
import platform.CoreGraphics.CGDataProviderRelease
import platform.CoreGraphics.CGPDFDocumentCreateWithProvider
import platform.CoreGraphics.CGPDFDocumentGetNumberOfPages
import platform.CoreGraphics.CGPDFDocumentGetPage
import platform.CoreGraphics.CGPDFDocumentIsEncrypted
import platform.CoreGraphics.CGPDFDocumentIsUnlocked
import platform.CoreGraphics.CGPDFDocumentRef
import platform.CoreGraphics.CGPDFDocumentRelease
import platform.CoreGraphics.CGPDFDocumentUnlockWithPassword
import platform.CoreGraphics.CGPDFPageGetBoxRect
import platform.CoreGraphics.CGPDFPageGetDrawingTransform
import platform.CoreGraphics.CGPDFPageGetRotationAngle
import platform.CoreGraphics.CGPDFPageRef
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.kCGPDFCropBox
import platform.posix.fstat
import platform.posix.pread
import platform.posix.stat
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * android.graphics.pdf.PdfRenderer on CoreGraphics: pages of a PDF given as a descriptor, drawn into a Bitmap. The file is
 * read into memory when the renderer is made. A file that asks for a password throws SecurityException, as Android's;
 * bytes that are no PDF throw IOException. Pages are opened one at a time (Android's rule), here only checked on close.
 */
class PdfRenderer(input: ParcelFileDescriptor) : Closeable {
    private var doc: CGPDFDocumentRef?

    init {
        val bytes = readAll(input)
        val data = bytes.usePinned { platform.CoreFoundation.CFDataCreate(null, it.addressOf(0).reinterpret(), bytes.size.convert()) }
        val provider = CGDataProviderCreateWithCFData(data)
        val made = CGPDFDocumentCreateWithProvider(provider)
        CGDataProviderRelease(provider)
        if (data != null) CFRelease(data)
        if (made == null) throw IOException("file not in PDF format or corrupted")
        if (CGPDFDocumentIsEncrypted(made) && !CGPDFDocumentIsUnlocked(made) && !CGPDFDocumentUnlockWithPassword(made, "")) {
            CGPDFDocumentRelease(made)
            throw SecurityException("password required or incorrect password")
        }
        doc = made
    }

    private fun readAll(fd: ParcelFileDescriptor): ByteArray {
        val n = fd.getStatSize()
        if (n <= 0) throw IOException("file not in PDF format or corrupted")
        val out = ByteArray(n.toInt())
        var at = 0
        out.usePinned { p ->
            while (at < out.size) {
                val got = pread(fd.getFd(), p.addressOf(at), (out.size - at).convert(), at.toLong())
                if (got <= 0) throw IOException("cannot read the file")
                at += got.toInt()
            }
        }
        return out
    }

    val pageCount: Int get() = doc?.let { CGPDFDocumentGetNumberOfPages(it).toInt() } ?: throw IllegalStateException("Already closed")
    fun getPageCount(): Int = pageCount

    fun openPage(index: Int): Page {
        val d = doc ?: throw IllegalStateException("Already closed")
        if (index < 0 || index >= pageCount) throw IllegalArgumentException("Invalid page index")
        return Page(CGPDFDocumentGetPage(d, (index + 1).convert()) ?: throw IllegalArgumentException("Invalid page index"))
    }

    override fun close() {
        doc?.let { CGPDFDocumentRelease(it) }
        doc = null
    }

    class Page internal constructor(private val page: CGPDFPageRef) : Closeable {
        private val rotated: Boolean = CGPDFPageGetRotationAngle(page).let { it == 90 || it == 270 }
        private val box = CGPDFPageGetBoxRect(page, kCGPDFCropBox)
        private val boxW: Double = box.useContents { size.width }
        private val boxH: Double = box.useContents { size.height }
        private val pageW: Double = if (rotated) boxH else boxW
        private val pageH: Double = if (rotated) boxW else boxH

        /** The page's size in points (1/72 inch): its crop box, turned by its rotation. */
        val width: Int get() = pageW.toInt()
        val height: Int get() = pageH.toInt()
        fun getWidth(): Int = width
        fun getHeight(): Int = height

        /**
         * Draws the page into `destination`: `transform` takes page points (from the top left) to its pixels; with none
         * the page is stretched over all of it. `destClip` limits the drawing. Drawn over what is there.
         */
        fun render(destination: Bitmap, destClip: Rect?, transform: Matrix?, renderMode: Int) {
            val w = destination.width
            val h = destination.height
            val space = CGColorSpaceCreateDeviceRGB()
            val rowBytes = w * 4
            val buffer = nativeHeap.allocArray<ByteVar>(rowBytes * h)
            try {
                val ctx = CGBitmapContextCreate(buffer, w.convert(), h.convert(), 8.convert(), rowBytes.convert(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little)
                    ?: throw IOException("cannot make a bitmap context")
                try {
                    if (destClip != null) CGContextClipToRect(ctx, CGRectMake(destClip.left.toDouble(), (h - destClip.bottom).toDouble(), destClip.width().toDouble(), destClip.height().toDouble()))
                    // Top-left pixels to CoreGraphics' bottom-left.
                    CGContextTranslateCTM(ctx, 0.0, h.toDouble())
                    CGContextScaleCTM(ctx, 1.0, -1.0)
                    if (transform != null) {
                        val v = FloatArray(9)
                        transform.getValues(v)
                        CGContextConcatCTM(ctx, CGAffineTransformMake(v[0].toDouble(), v[3].toDouble(), v[1].toDouble(), v[4].toDouble(), v[2].toDouble(), v[5].toDouble()))
                    } else CGContextScaleCTM(ctx, w / pageW, h / pageH)
                    // The page's own bottom-left space to top-left points.
                    CGContextTranslateCTM(ctx, 0.0, pageH)
                    CGContextScaleCTM(ctx, 1.0, -1.0)
                    CGContextConcatCTM(ctx, CGPDFPageGetDrawingTransform(page, kCGPDFCropBox, CGRectMake(0.0, 0.0, pageW, pageH), 0, false))
                    CGContextDrawPDFPage(ctx, page)
                } finally {
                    CGContextRelease(ctx)
                }
                val pixels = buffer.readBytes(rowBytes * h)
                val image = Image.makeRaster(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL), pixels, rowBytes)
                val canvas = android.graphics.Canvas(destination)
                canvas.sk.drawImage(image, 0f, 0f)
                image.close()
            } finally {
                nativeHeap.free(buffer)
                CGColorSpaceRelease(space)
            }
        }

        override fun close() {}

        companion object {
            const val RENDER_MODE_FOR_DISPLAY = 1
            const val RENDER_MODE_FOR_PRINT = 2
        }
    }
}
