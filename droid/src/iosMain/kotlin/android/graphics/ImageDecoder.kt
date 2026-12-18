package android.graphics

import android.util.Size
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint as SkPaint

/**
 * android.graphics.ImageDecoder on Skia's codecs. The header is read first (size, after the EXIF turn) and handed to the
 * listener, which may set a target size or sample size and may stop the decode by throwing; only then are pixels made.
 * The picture is decoded whole and then scaled to the target: a very large picture costs its full size while it is made.
 */
class ImageDecoder private constructor(private val bytes: ByteArray, private val codec: Codec) {
    class DecodeException(message: String?) : IOException(message)

    /** Where the encoded bytes come from. */
    class Source internal constructor(internal val read: () -> ByteArray)

    class ImageInfo internal constructor(val size: Size, val mimeType: String, val isAnimated: Boolean) {
        fun getSize(): Size = size
        fun getMimeType(): String = mimeType
    }

    fun interface OnHeaderDecodedListener {
        fun onHeaderDecoded(decoder: ImageDecoder, info: ImageInfo, source: Source)
    }

    /** ALLOCATOR_DEFAULT, _SOFTWARE or _HARDWARE: all make an ordinary bitmap here (pictures are drawn by Skia either way). */
    var allocator: Int = ALLOCATOR_DEFAULT
    var isMutableRequired: Boolean = false
    private var targetW = 0
    private var targetH = 0

    fun setTargetSize(width: Int, height: Int) { require(width > 0 && height > 0) { "Dimensions must be positive" }; targetW = width; targetH = height }
    fun setTargetSampleSize(sampleSize: Int) {
        require(sampleSize >= 1) { "sampleSize must be positive" }
        targetW = (codecWidth() + sampleSize - 1) / sampleSize
        targetH = (codecHeight() + sampleSize - 1) / sampleSize
    }
    fun setMutableRequired(required: Boolean) { isMutableRequired = required }
    fun setAllocator(a: Int) { allocator = a }

    private val origin: EncodedOrigin = codec.encodedOrigin
    private val turned: Boolean get() = origin.ordinal >= EncodedOrigin.LEFT_TOP.ordinal
    private fun codecWidth(): Int = if (turned) codec.height else codec.width
    private fun codecHeight(): Int = if (turned) codec.width else codec.height

    private fun pixels(): Bitmap {
        val image = Image.makeFromEncoded(bytes)
        val w = codecWidth()
        val h = codecHeight()
        val out = Bitmap.create(w, h, Bitmap.Config.ARGB_8888, true) ?: throw IOException("out of memory")
        val canvas = org.jetbrains.skia.Canvas(out.sk, org.jetbrains.skia.SurfaceProps())
        canvas.concat(orientation(origin, image.width, image.height))
        canvas.drawImage(image, 0f, 0f, SkPaint().also { it.blendMode = org.jetbrains.skia.BlendMode.SRC })
        image.close()
        val scaled = if (targetW > 0 && (targetW != w || targetH != h)) Bitmap.createScaledBitmap(out, targetW, targetH, true).also { if (it !== out) out.recycle() } else out
        return if (isMutableRequired) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false)?.also { if (it !== scaled) scaled.recycle() } ?: scaled
    }

    companion object {
        const val ALLOCATOR_DEFAULT = 0
        const val ALLOCATOR_SOFTWARE = 1
        const val ALLOCATOR_SHARED_MEMORY = 2
        const val ALLOCATOR_HARDWARE = 3

        fun createSource(buffer: ByteBuffer): Source = Source {
            val b = buffer.duplicate()
            ByteArray(b.remaining()).also { out -> b.get(out) }
        }
        fun createSource(bytes: ByteArray): Source = Source { bytes }
        fun createSource(file: File): Source = Source { file.readBytes() }

        fun decodeBitmap(source: Source): Bitmap = decodeBitmap(source, null)

        /** Throws DecodeException (an IOException) for bytes that are no picture; what the listener throws passes through. */
        fun decodeBitmap(source: Source, listener: OnHeaderDecodedListener?): Bitmap {
            val bytes = source.read()
            val codec = try { Codec.makeFromData(Data.makeFromBytes(bytes)) } catch (e: Exception) { throw DecodeException("Failed to create image decoder: ${e.message}") }
            val d = ImageDecoder(bytes, codec)
            listener?.onHeaderDecoded(d, ImageInfo(Size(d.codecWidth(), d.codecHeight()), mimeOf(bytes), false), source)
            return d.pixels()
        }

        private fun mimeOf(b: ByteArray): String = when {
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
            b.size > 12 && b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte() -> "image/webp"
            b.size > 3 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() -> "image/gif"
            else -> "application/octet-stream"
        }

        /** The matrix drawing an image stored with `origin` upright in a canvas of its turned size. */
        internal fun orientation(origin: EncodedOrigin, w: Int, h: Int): org.jetbrains.skia.Matrix33 {
            val fw = w.toFloat(); val fh = h.toFloat()
            return when (origin) {
                EncodedOrigin.TOP_RIGHT -> org.jetbrains.skia.Matrix33(-1f, 0f, fw, 0f, 1f, 0f, 0f, 0f, 1f)
                EncodedOrigin.BOTTOM_RIGHT -> org.jetbrains.skia.Matrix33(-1f, 0f, fw, 0f, -1f, fh, 0f, 0f, 1f)
                EncodedOrigin.BOTTOM_LEFT -> org.jetbrains.skia.Matrix33(1f, 0f, 0f, 0f, -1f, fh, 0f, 0f, 1f)
                EncodedOrigin.LEFT_TOP -> org.jetbrains.skia.Matrix33(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
                EncodedOrigin.RIGHT_TOP -> org.jetbrains.skia.Matrix33(0f, -1f, fh, 1f, 0f, 0f, 0f, 0f, 1f)
                EncodedOrigin.RIGHT_BOTTOM -> org.jetbrains.skia.Matrix33(0f, -1f, fh, -1f, 0f, fw, 0f, 0f, 1f)
                EncodedOrigin.LEFT_BOTTOM -> org.jetbrains.skia.Matrix33(0f, 1f, 0f, -1f, 0f, fw, 0f, 0f, 1f)
                else -> org.jetbrains.skia.Matrix33.IDENTITY
            }
        }
    }
}

/**
 * android.graphics.BitmapRegionDecoder: the picture decoded once on first use and kept, regions cut from it and reduced
 * by a sample size. Recycle lets the pixels go.
 */
class BitmapRegionDecoder private constructor(private val bytes: ByteArray, val width: Int, val height: Int) {
    private var raster: Bitmap? = null
    private var recycled = false

    fun getWidth(): Int = width
    fun getHeight(): Int = height
    val isRecycled: Boolean get() = recycled
    fun isRecycled(): Boolean = recycled

    /** The part of the picture in `rect` as a bitmap, each `inSampleSize` pixels reduced to one; null for a rect outside it. */
    fun decodeRegion(rect: Rect, options: BitmapFactory.Options?): Bitmap? {
        check(!recycled) { "Cannot call decodeRegion on a recycled BitmapRegionDecoder" }
        val r = Rect(rect.left.coerceAtLeast(0), rect.top.coerceAtLeast(0), rect.right.coerceAtMost(width), rect.bottom.coerceAtMost(height))
        if (r.width() <= 0 || r.height() <= 0) throw IllegalArgumentException("rectangle is outside the image")
        val sample = (options?.inSampleSize ?: 1).coerceAtLeast(1)
        val src = (raster ?: Bitmap.fromImage(Image.makeFromEncoded(bytes), false)?.also { raster = it } ?: return null).image()
        val w = (r.width() + sample - 1) / sample
        val h = (r.height() + sample - 1) / sample
        val out = Bitmap.create(w, h, Bitmap.Config.ARGB_8888, options?.inMutable == true) ?: return null
        val canvas = org.jetbrains.skia.Canvas(out.sk, org.jetbrains.skia.SurfaceProps())
        canvas.drawImageRect(
            src, org.jetbrains.skia.Rect.makeLTRB(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()),
            org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), org.jetbrains.skia.SamplingMode.LINEAR, SkPaint().also { it.blendMode = org.jetbrains.skia.BlendMode.SRC }, true,
        )
        return out
    }

    fun recycle() { recycled = true; raster?.recycle(); raster = null }

    companion object {
        /** Throws IOException for bytes that are no picture. */
        fun newInstance(data: ByteArray, offset: Int, length: Int): BitmapRegionDecoder {
            val b = if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)
            val codec = try { Codec.makeFromData(Data.makeFromBytes(b)) } catch (e: Exception) { throw IOException("Image format not supported or image is corrupt") }
            // The size as stored: no EXIF turn is applied (Android's region decoder reads the raw picture).
            return BitmapRegionDecoder(b, codec.width, codec.height).also { codec.close() }
        }
    }
}
