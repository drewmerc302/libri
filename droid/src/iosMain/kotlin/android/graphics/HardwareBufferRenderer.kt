package android.graphics

import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import java.util.concurrent.Executor
import java.util.function.Consumer

/**
 * Renders a RenderNode into a HardwareBuffer. Skia draws it through Metal (GpuBaker) and the pixels are read back, all
 * before the call returns; the callback is run
 * through the executor as Android's is, with a fence that is already signaled. Minimal: only what Baker needs.
 */
class HardwareBufferRenderer(private val buffer: HardwareBuffer) : AutoCloseable {
    class RenderResult internal constructor(val status: Int, val fence: SyncFence) {
        fun getStatus(): Int = status
        fun getFence(): SyncFence = fence

        companion object {
            const val SUCCESS = 0
            const val ERROR_UNKNOWN = 1
        }
    }

    inner class RenderRequest internal constructor() {
        private var space: ColorSpace? = null

        fun setColorSpace(colorSpace: ColorSpace?): RenderRequest { space = colorSpace; return this }
        fun setBufferTransform(transform: Int): RenderRequest = this

        fun draw(executor: Executor, callback: Consumer<RenderResult>) {
            val root = content
            val result = try {
                check(!buffer.isClosed) { "The buffer is closed" }
                // On the graphics chip, as Android's; on the CPU where that cannot be (in the background, no Metal).
                if (root != null && !GpuBaker.draw(root, buffer.raster)) {
                    buffer.raster.eraseColor(0)
                    Canvas(buffer.raster).drawRenderNode(root)
                }
                RenderResult(RenderResult.SUCCESS, SyncFence())
            } catch (e: Exception) {
                RenderResult(RenderResult.ERROR_UNKNOWN, SyncFence())
            }
            executor.execute { callback.accept(result) }
        }
    }

    private var content: RenderNode? = null
    private var closed = false

    fun setContentRoot(content: RenderNode) { this.content = content }
    fun obtainRenderRequest(): RenderRequest = RenderRequest()
    fun isClosed(): Boolean = closed
    override fun close() { closed = true }
}
