package android.graphics

import java.io.File
import java.io.InputStream
import org.jetbrains.skia.Image

/** Decodes png, jpeg, webp, gif and the rest of what Skia's codecs read, to 32-bit premultiplied bitmaps. */
object BitmapFactory {
    class Options {
        var inJustDecodeBounds = false
        var inSampleSize = 1
        var inMutable = false
        var inPreferredConfig: Bitmap.Config? = Bitmap.Config.ARGB_8888
        var inScaled = true
        var inDensity = 0
        var inTargetDensity = 0
        var outWidth = 0
        var outHeight = 0
        var outMimeType: String? = null
        var outConfig: Bitmap.Config? = null
    }

    fun decodeByteArray(data: ByteArray, offset: Int, length: Int): Bitmap? = decodeByteArray(data, offset, length, null)

    fun decodeByteArray(data: ByteArray, offset: Int, length: Int, opts: Options?): Bitmap? {
        val bytes = if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)
        val image = try { Image.makeFromEncoded(bytes) } catch (e: Exception) { return null }
        opts?.let { it.outWidth = image.width; it.outHeight = image.height; it.outMimeType = mimeOf(bytes); it.outConfig = Bitmap.Config.ARGB_8888 }
        if (opts != null && opts.inJustDecodeBounds) return null
        val sample = opts?.inSampleSize?.coerceAtLeast(1) ?: 1
        val full = Bitmap.fromImage(image, opts?.inMutable == true) ?: return null
        if (sample == 1) return full
        // A sample size takes every n-th pixel (rounded down to a power of two by Android): drawn smaller, filtered.
        val n = Integer_highestOneBit(sample)
        val w = (full.width + n - 1) / n
        val h = (full.height + n - 1) / n
        return Bitmap.createScaledBitmap(full, w, h, true).let { if (opts?.inMutable == true && !it.isMutable) it.copy(Bitmap.Config.ARGB_8888, true) else it }
    }

    private fun Integer_highestOneBit(v: Int): Int { var r = 1; while (r * 2 <= v) r *= 2; return r }

    fun decodeStream(stream: InputStream?): Bitmap? = decodeStream(stream, null, null)

    fun decodeStream(stream: InputStream?, outPadding: Rect?, opts: Options?): Bitmap? {
        if (stream == null) return null
        val bytes = try { stream.readBytes() } catch (e: Exception) { return null }
        return decodeByteArray(bytes, 0, bytes.size, opts)
    }

    fun decodeFile(pathName: String): Bitmap? = decodeFile(pathName, null)

    fun decodeFile(pathName: String, opts: Options?): Bitmap? {
        val bytes = try { File(pathName).readBytes() } catch (e: Exception) { return null }
        return decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun mimeOf(b: ByteArray): String? = when {
        b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
        b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
        b.size > 12 && b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte() -> "image/webp"
        b.size > 3 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() -> "image/gif"
        else -> null
    }
}
