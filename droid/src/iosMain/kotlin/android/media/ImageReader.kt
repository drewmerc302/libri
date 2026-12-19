package android.media

import android.graphics.belowApi34
import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import android.view.Surface

/**
 * The frames a HardwareRenderer draws, which Baker reads only below API 34. droid presents API 36, so nothing here is
 * called; each member says so if it ever is.
 */
class ImageReader private constructor() : AutoCloseable {
    val surface: Surface get() = belowApi34()
    fun acquireLatestImage(): Image? = belowApi34()
    override fun close(): Unit = belowApi34()

    class Builder(width: Int, height: Int) {
        fun setMaxImages(maxImages: Int): Builder = this
        fun setDefaultHardwareBufferFormat(format: Int): Builder = this
        fun setDefaultDataSpace(dataSpace: Int): Builder = this
        fun setUsage(usage: Long): Builder = this
        fun build(): ImageReader = belowApi34()
    }

    companion object {
        fun newInstance(width: Int, height: Int, format: Int, maxImages: Int, usage: Long): ImageReader = belowApi34()
    }
}

/** One frame of an ImageReader; as unreachable as the reader. */
class Image private constructor() : AutoCloseable {
    val fence: SyncFence get() = belowApi34()
    val hardwareBuffer: HardwareBuffer? get() = belowApi34()
    override fun close(): Unit = belowApi34()
}
