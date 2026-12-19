package android.graphics

import android.view.Surface

/**
 * Android 13's off-screen renderer, which Baker uses only below API 34. droid presents API 36, so Baker draws with
 * HardwareBufferRenderer and nothing here is called; each member says so if it ever is.
 */
class HardwareRenderer {
    var isOpaque: Boolean = true

    fun setSurface(surface: Surface?): Unit = belowApi34()
    fun setContentRoot(content: RenderNode?): Unit = belowApi34()
    fun createRenderRequest(): FrameRenderRequest = belowApi34()
    fun clearContent(): Unit = belowApi34()
    fun destroy(): Unit = belowApi34()

    class FrameRenderRequest internal constructor() {
        fun setVsyncTime(vsyncTime: Long): FrameRenderRequest = this
        fun setWaitForPresent(shouldWait: Boolean): FrameRenderRequest = this
        fun syncAndDraw(): Int = belowApi34()
    }

    companion object {
        const val SYNC_OK = 0
        const val SYNC_REDRAW_REQUESTED = 1 shl 1
    }
}

/** For an API the app reaches only below API 34, which droid never presents. */
internal fun belowApi34(): Nothing = throw UnsupportedOperationException("An API below 34 only; droid presents API 36")
