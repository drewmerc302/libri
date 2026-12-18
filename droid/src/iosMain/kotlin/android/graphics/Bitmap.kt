package android.graphics

import android.hardware.HardwareBuffer
import java.io.OutputStream
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.SurfaceProps

/**
 * Pixels in memory (Skia raster bitmap, premultiplied, 32-bit unless asked otherwise). A HARDWARE bitmap is a raster
 * one here, immutable.
 */
class Bitmap internal constructor(
    internal val sk: org.jetbrains.skia.Bitmap,
    config: Config,
    private val mutable: Boolean,
) {
    enum class Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888, RGBA_F16, HARDWARE }
    enum class CompressFormat { JPEG, PNG, WEBP, WEBP_LOSSY, WEBP_LOSSLESS }

    private var cfg = config
    private var recycled = false
    private var cached: Image? = null
    private var cachedGen = -1
    private var drawnOn = 0

    val config: Config get() = cfg
    val width: Int get() = sk.width
    val height: Int get() = sk.height
    val isRecycled: Boolean get() = recycled
    val isMutable: Boolean get() = mutable
    val rowBytes: Int get() = sk.rowBytes
    val byteCount: Int get() = sk.rowBytes * sk.height
    val allocationByteCount: Int get() = byteCount
    var density: Int = 160
    var hasAlpha: Boolean = true
    var isPremultiplied: Boolean = true
    val colorSpace: ColorSpace get() = ColorSpace.get(ColorSpace.Named.SRGB)
    val generationId: Int get() = sk.generationId

    fun getWidth(): Int = width
    fun getHeight(): Int = height
    fun getConfig(): Config = cfg
    fun hasAlpha(): Boolean = hasAlpha
    fun setHasAlpha(has: Boolean) { hasAlpha = has }
    fun isMutable(): Boolean = mutable
    fun isRecycled(): Boolean = recycled
    fun getRowBytes(): Int = rowBytes
    fun getByteCount(): Int = byteCount
    fun getAllocationByteCount(): Int = allocationByteCount
    fun getDensity(): Int = density
    fun setDensity(d: Int) { density = d }
    fun getColorSpace(): ColorSpace = colorSpace
    fun getGenerationId(): Int = generationId
    fun setPremultiplied(p: Boolean) { isPremultiplied = p }
    fun isPremultiplied(): Boolean = isPremultiplied
    fun prepareToDraw() { if (!recycled) image() }
    fun asShared(): Bitmap = this

    fun recycle() {
        if (recycled) return
        recycled = true
        cached = null
        sk.reset()
    }

    private fun check() { check(!recycled) { "Can't call on a recycled bitmap" } }

    /** Called by a Canvas drawing into this bitmap: the picture of it is stale. */
    internal fun touched() { drawnOn++ }

    /** An immutable picture of the pixels now (kept while nothing changes them). */
    internal fun image(): Image {
        check()
        val gen = sk.generationId * 31 + drawnOn
        cached?.let { if (gen == cachedGen) return it }
        val img = Image.makeFromBitmap(sk)
        cached = img
        cachedGen = gen
        return img
    }

    fun eraseColor(c: Int) {
        check(); requireMutable()
        sk.erase(c)
        touched()
    }

    fun eraseColor(c: Long) = eraseColor(Color4(c))
    private fun Color4(c: Long): Int = (c ushr 32).toInt()

    fun getPixel(x: Int, y: Int): Int {
        check()
        require(x >= 0 && x < width && y >= 0 && y < height) { "x/y must be < bitmap's width/height" }
        syncPixels()
        return sk.getColor(x, y)
    }

    private fun syncPixels() {}

    fun setPixel(x: Int, y: Int, color: Int) {
        check(); requireMutable()
        require(x >= 0 && x < width && y >= 0 && y < height) { "x/y must be < bitmap's width/height" }
        sk.erase(color, IRect.makeXYWH(x, y, 1, 1))
        touched()
    }

    fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        check()
        if (w == 0 || h == 0) return
        require(x >= 0 && y >= 0 && x + w <= width && y + h <= height) { "x, y, width, height must be within the bitmap" }
        val sub = org.jetbrains.skia.Bitmap()
        require(sk.extractSubset(sub, IRect.makeXYWH(x, y, w, h))) { "could not read the region" }
        val bytes = sub.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)) ?: throw IllegalStateException("could not read pixels")
        for (row in 0 until h) {
            for (col in 0 until w) {
                val i = (row * w + col) * 4
                val b = bytes[i].toInt() and 0xFF; val g = bytes[i + 1].toInt() and 0xFF; val r = bytes[i + 2].toInt() and 0xFF; val a = bytes[i + 3].toInt() and 0xFF
                pixels[offset + row * stride + col] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    fun setPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        check(); requireMutable()
        if (w == 0 || h == 0) return
        val src = fromArgb(pixels, offset, stride, w, h)
        val canvas = org.jetbrains.skia.Canvas(sk, SurfaceProps())
        val paint = org.jetbrains.skia.Paint().also { it.blendMode = org.jetbrains.skia.BlendMode.SRC }
        canvas.drawImage(Image.makeFromBitmap(src.sk), x.toFloat(), y.toFloat(), paint)
        touched()
    }

    private fun requireMutable() { if (!mutable) throw IllegalStateException("cannot modify an immutable bitmap") }

    fun copy(config: Config, isMutable: Boolean): Bitmap? {
        check()
        val dst = create(width, height, config, isMutable) ?: return null
        val canvas = org.jetbrains.skia.Canvas(dst.sk, SurfaceProps())
        canvas.drawImage(image(), 0f, 0f, org.jetbrains.skia.Paint().also { it.blendMode = org.jetbrains.skia.BlendMode.SRC })
        return dst
    }

    fun extractAlpha(): Bitmap {
        check()
        val dst = create(width, height, Config.ALPHA_8, true)!!
        sk.extractAlpha(dst.sk)
        return dst
    }

    fun sameAs(other: Bitmap?): Boolean {
        if (other == null || width != other.width || height != other.height) return false
        val a = IntArray(width * height); val b = IntArray(width * height)
        getPixels(a, 0, width, 0, 0, width, height); other.getPixels(b, 0, width, 0, 0, width, height)
        return a.contentEquals(b)
    }

    fun compress(format: CompressFormat, quality: Int, stream: OutputStream): Boolean {
        check()
        val f = when (format) {
            CompressFormat.JPEG -> EncodedImageFormat.JPEG
            CompressFormat.PNG -> EncodedImageFormat.PNG
            else -> EncodedImageFormat.WEBP
        }
        val data = image().encodeToData(f, if (format == CompressFormat.PNG) 100 else quality.coerceIn(0, 100)) ?: return false
        stream.write(data.bytes)
        return true
    }

    override fun toString(): String = "Bitmap(${width}x$height $cfg)"

    companion object {
        private fun colorType(c: Config) = when (c) {
            Config.ALPHA_8 -> ColorType.ALPHA_8
            Config.RGB_565 -> ColorType.RGB_565
            Config.ARGB_4444 -> ColorType.ARGB_4444
            Config.RGBA_F16 -> ColorType.RGBA_F16
            else -> ColorType.BGRA_8888
        }

        internal fun create(width: Int, height: Int, config: Config, mutable: Boolean): Bitmap? {
            require(width > 0 && height > 0) { "width and height must be > 0" }
            val sk = org.jetbrains.skia.Bitmap()
            val alpha = if (config == Config.RGB_565) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL
            if (!sk.allocPixels(ImageInfo(width, height, colorType(config), alpha))) return null
            sk.erase(0)
            return Bitmap(sk, config, mutable)
        }

        /** Wraps an image's pixels (decoded pictures), as a 32-bit bitmap. */
        internal fun fromImage(image: Image, mutable: Boolean): Bitmap? {
            val dst = create(image.width, image.height, Config.ARGB_8888, mutable) ?: return null
            val canvas = org.jetbrains.skia.Canvas(dst.sk, SurfaceProps())
            canvas.drawImage(image, 0f, 0f, org.jetbrains.skia.Paint().also { it.blendMode = org.jetbrains.skia.BlendMode.SRC })
            return dst
        }

        internal fun fromArgb(colors: IntArray, offset: Int, stride: Int, width: Int, height: Int): Bitmap {
            val bytes = ByteArray(width * height * 4)
            for (row in 0 until height) {
                for (col in 0 until width) {
                    val c = colors[offset + row * stride + col]
                    val a = c ushr 24
                    val i = (row * width + col) * 4
                    // Premultiplied, BGRA.
                    bytes[i] = ((c and 0xFF) * a / 255).toByte()
                    bytes[i + 1] = (((c shr 8) and 0xFF) * a / 255).toByte()
                    bytes[i + 2] = (((c shr 16) and 0xFF) * a / 255).toByte()
                    bytes[i + 3] = a.toByte()
                }
            }
            val sk = org.jetbrains.skia.Bitmap()
            val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
            check(sk.installPixels(info, bytes, width * 4)) { "could not make the bitmap" }
            return Bitmap(sk, Config.ARGB_8888, true)
        }

        fun createBitmap(width: Int, height: Int, config: Config): Bitmap =
            create(width, height, config, true) ?: throw OutOfMemoryError("Bitmap too large to be uploaded into a texture")

        fun createBitmap(width: Int, height: Int, config: Config, hasAlpha: Boolean): Bitmap =
            createBitmap(width, height, config).also { it.hasAlpha = hasAlpha }

        fun createBitmap(colors: IntArray, offset: Int, stride: Int, width: Int, height: Int, config: Config): Bitmap {
            require(width > 0 && height > 0) { "width and height must be > 0" }
            val b = fromArgb(colors, offset, stride, width, height)
            return if (config == Config.ARGB_8888) b else b.copy(config, true)!!
        }

        fun createBitmap(colors: IntArray, width: Int, height: Int, config: Config): Bitmap = createBitmap(colors, 0, width, width, height, config)

        fun createBitmap(src: Bitmap): Bitmap = createBitmap(src, 0, 0, src.width, src.height)

        fun createBitmap(source: Bitmap, x: Int, y: Int, width: Int, height: Int): Bitmap {
            require(x >= 0 && y >= 0 && width > 0 && height > 0 && x + width <= source.width && y + height <= source.height) { "x, y, width, height must be inside the source bitmap" }
            val dst = createBitmap(width, height, if (source.config == Config.HARDWARE) Config.ARGB_8888 else source.config)
            val canvas = org.jetbrains.skia.Canvas(dst.sk, SurfaceProps())
            canvas.drawImageRect(source.image(), org.jetbrains.skia.Rect.makeXYWH(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat()),
                org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()), org.jetbrains.skia.FilterMipmap(org.jetbrains.skia.FilterMode.NEAREST, org.jetbrains.skia.MipmapMode.NONE),
                org.jetbrains.skia.Paint().also { it.blendMode = org.jetbrains.skia.BlendMode.SRC }, true)
            return dst
        }

        fun createBitmap(source: Bitmap, x: Int, y: Int, width: Int, height: Int, m: Matrix?, filter: Boolean): Bitmap {
            if (m == null || m.isIdentity()) return createBitmap(source, x, y, width, height)
            val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val mapped = RectF()
            m.mapRect(mapped, bounds)
            val w = kotlin.math.ceil(mapped.width()).toInt().coerceAtLeast(1)
            val h = kotlin.math.ceil(mapped.height()).toInt().coerceAtLeast(1)
            val dst = createBitmap(w, h, Config.ARGB_8888)
            val canvas = Canvas(dst)
            canvas.translate(-mapped.left, -mapped.top)
            canvas.concat(m)
            canvas.drawBitmap(source, Rect(x, y, x + width, y + height), Rect(0, 0, width, height), Paint(if (filter) Paint.FILTER_BITMAP_FLAG else 0))
            return dst
        }

        fun createBitmap(source: Picture): Bitmap = createBitmap(source, source.width, source.height, Config.ARGB_8888)

        fun createBitmap(source: Picture, width: Int, height: Int, config: Config): Bitmap {
            val dst = createBitmap(width, height, config)
            val canvas = Canvas(dst)
            if (width != source.width || height != source.height) canvas.scale(width / source.width.toFloat(), height / source.height.toFloat())
            canvas.drawPicture(source)
            return dst
        }

        fun createScaledBitmap(src: Bitmap, dstWidth: Int, dstHeight: Int, filter: Boolean): Bitmap {
            if (src.width == dstWidth && src.height == dstHeight) return src
            val dst = createBitmap(dstWidth, dstHeight, if (src.config == Config.HARDWARE) Config.ARGB_8888 else src.config)
            val canvas = Canvas(dst)
            canvas.drawBitmap(src, null, Rect(0, 0, dstWidth, dstHeight), Paint(if (filter) Paint.FILTER_BITMAP_FLAG else 0))
            return dst
        }

        /** A hardware buffer's picture: here the buffer's own raster pixels, as an immutable HARDWARE bitmap. */
        fun wrapHardwareBuffer(buffer: HardwareBuffer, colorSpace: ColorSpace?): Bitmap? =
            Bitmap(buffer.pixels.makeClone(), Config.HARDWARE, false)
    }
}
