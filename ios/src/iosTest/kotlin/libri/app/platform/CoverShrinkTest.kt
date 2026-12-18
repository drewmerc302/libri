package libri.app.platform

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import libri.app.shell.Threads
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The cover kept for a book: a comic's first picture reaches the shelf as a smaller JPEG, and is read back from its file. */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class CoverShrinkTest {
    private fun png(): ByteArray {
        val b = Bitmap.createBitmap(800, 1200, Bitmap.Config.ARGB_8888)
        Canvas(b).drawColor(Color.RED)
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun dir() = File(platform.Foundation.NSTemporaryDirectory() + "cover-shrink").also { it.mkdirs() }

    @Test
    fun aPngBecomesASmallerJpeg() {
        val out = Pictures(Threads(), dir()).shrink(png())
        assertNotNull(out)
        assertTrue(out[0] == 0xFF.toByte() && out[1] == 0xD8.toByte())
    }

    @Test
    fun aKeptCoverIsDecodedForTheShelf() {
        val covers = File(dir(), "shelf").also { it.mkdirs() }
        val pictures = Pictures(Threads(), covers)
        File(covers, "abc.jpg").writeBytes(pictures.shrink(png())!!)
        var got: Bitmap? = null
        var done = false
        pictures.cover("abc", 200) { got = it; done = true }
        val until = platform.Foundation.NSDate().timeIntervalSinceReferenceDate + 10
        while (!done && platform.Foundation.NSDate().timeIntervalSinceReferenceDate < until) {
            platform.CoreFoundation.CFRunLoopRunInMode(platform.CoreFoundation.kCFRunLoopDefaultMode, 0.05, false)
        }
        assertTrue(done)
        assertNotNull(got)
        assertEquals(200, got!!.width)
    }

    @Test
    fun aKeptCoverFileIsReadBackAtShelfSize() {
        val jpeg = Pictures(Threads(), dir()).shrink(png())!!
        val file = File(dir(), "kept.jpg")
        file.writeBytes(jpeg)
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.setTargetSize(info.size.width / 2, info.size.height / 2)
            decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
        }
        assertEquals(200, bitmap.width)
        assertEquals(300, bitmap.height)
    }
}
