package android.hardware

import android.graphics.Bitmap
import java.time.Duration

/**
 * A pixel buffer for HardwareBufferRenderer. Here it is a raster Skia bitmap: there is no separate GPU memory to share,
 * so USAGE_* flags are only kept, and rendering is done on the calling thread before the callback is told.
 */
class HardwareBuffer private constructor(
    val width: Int,
    val height: Int,
    val format: Int,
    val layers: Int,
    val usage: Long,
    internal val raster: Bitmap,
) : AutoCloseable {
    private var closed = false
    val isClosed: Boolean get() = closed
    fun isClosed(): Boolean = closed
    fun getWidth(): Int = width
    fun getHeight(): Int = height
    fun getFormat(): Int = format
    fun getLayers(): Int = layers
    fun getUsage(): Long = usage

    override fun close() { closed = true }

    internal val pixels: org.jetbrains.skia.Bitmap get() = raster.sk

    companion object {
        const val RGBA_8888 = 1
        const val RGBX_8888 = 2
        const val RGB_888 = 3
        const val RGB_565 = 4
        const val RGBA_FP16 = 0x16
        const val RGBA_1010102 = 0x2b
        const val BLOB = 0x21
        const val USAGE_CPU_READ_RARELY = 2L
        const val USAGE_CPU_READ_OFTEN = 3L
        const val USAGE_CPU_WRITE_RARELY = 0x20L
        const val USAGE_CPU_WRITE_OFTEN = 0x30L
        const val USAGE_GPU_SAMPLED_IMAGE = 0x100L
        const val USAGE_GPU_COLOR_OUTPUT = 0x200L
        const val USAGE_GPU_CUBE_MAP = 0x2000L
        const val USAGE_GPU_MIPMAP_COMPLETE = 0x4000L

        fun create(width: Int, height: Int, format: Int, layers: Int, usage: Long): HardwareBuffer {
            require(width > 0 && height > 0) { "Invalid buffer size" }
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            return HardwareBuffer(width, height, format, layers, usage, bmp)
        }
    }
}

/** What waits for a draw to finish: the draw is already finished, so waiting is immediate. */
class SyncFence internal constructor() : AutoCloseable {
    fun await(timeout: Duration): Boolean = true
    fun awaitForever(): Boolean = true
    val isValid: Boolean get() = true
    fun isValid(): Boolean = true
    override fun close() {}
}
