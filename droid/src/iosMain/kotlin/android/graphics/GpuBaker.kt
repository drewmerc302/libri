@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package android.graphics

import kotlin.concurrent.Volatile
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.objcPtr
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import platform.Foundation.NSNotificationCenter
import platform.Metal.MTLCommandBufferStatusCompleted
import platform.Metal.MTLCommandQueueProtocol
import platform.Metal.MTLCreateSystemDefaultDevice
import platform.Metal.MTLDeviceProtocol
import platform.Metal.MTLPixelFormat
import platform.Metal.MTLPixelFormatBGRA8Unorm
import platform.Metal.MTLPixelFormatRGBA8Unorm
import platform.Metal.MTLRegionMake2D
import platform.Metal.MTLStorageModeShared
import platform.Metal.MTLTextureDescriptor
import platform.Metal.MTLTextureProtocol
import platform.Metal.MTLTextureUsageRenderTarget
import platform.Metal.MTLTextureUsageShaderRead
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.QOS_CLASS_UTILITY

/**
 * Draws a RenderNode off screen on the graphics chip, through a Skia Metal context of its own (the screen's belongs to
 * the host and the main thread) into a texture both chips see, and copies the pixels into a raster bitmap. The ink runs
 * a heavy shader over every pixel of a page: on the CPU that takes long enough to hold a page turn up.
 *
 * The wait for the chip is Metal's own call and never Skia's (readPixels, a flush that waits): in a call into Skia this
 * thread counts as running Kotlin, so the garbage collector waits for it, while Metal's answer waits behind the screen's
 * own handler of finished frames, which is Kotlin and waits for the collector. The three hung the app for good.
 *
 * iOS refuses graphics work from an app in the background, so nothing is drawn here then, and a picture whose drawing met
 * the background is not trusted: [draw] says false and the caller draws on the CPU.
 */
internal object GpuBaker {
    private val lock = Any()
    // The context borrows these two: they live as long as it does.
    private var device: MTLDeviceProtocol? = null
    private var queue: MTLCommandQueueProtocol? = null
    private var context: DirectContext? = null
    /** The last picture's texture, for the next of its size. */
    private var texture: MTLTextureProtocol? = null
    private var tried = false

    @Volatile private var inBackground = false
    /** How many times the app went to the background: a change during a drawing means it may have been refused. */
    @Volatile private var departures = 0

    init {
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, null) { _ ->
            inBackground = true
            departures++
            // Its caches (some page-sized textures) are let go of, off the main thread: an app playing a book in the
            // background is the likelier to be ended the more it holds. Made again at the next drawing.
            dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY.toLong(), 0u)) { if (inBackground) drop() }
        }
        center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, null) { _ -> inBackground = false }
    }

    private fun drop() = synchronized(lock) {
        context?.close()
        context = null
        texture = null
        queue = null
        device = null
        tried = false
    }

    private fun contextOrNull(): DirectContext? {
        if (tried) return context
        tried = true
        val d = MTLCreateSystemDefaultDevice() ?: return null
        val q = d.newCommandQueue() ?: return null
        device = d
        queue = q
        context = DirectContext.makeMetal(d.objcPtr(), q.objcPtr())
        return context
    }

    private fun textureOf(width: Int, height: Int, format: MTLPixelFormat): MTLTextureProtocol? {
        texture?.let { if (it.width.toInt() == width && it.height.toInt() == height && it.pixelFormat == format) return it }
        val wanted = MTLTextureDescriptor.texture2DDescriptorWithPixelFormat(format, width.convert(), height.convert(), false)
        wanted.usage = MTLTextureUsageRenderTarget or MTLTextureUsageShaderRead
        wanted.storageMode = MTLStorageModeShared
        return device?.newTextureWithDescriptor(wanted).also { texture = it }
    }

    /** Draws `node` on clear pixels into `into`; false when it could not be done here, `into` then being unspecified. */
    fun draw(node: RenderNode, into: Bitmap): Boolean = synchronized(lock) {
        val left = departures
        if (inBackground) return@synchronized false
        try {
            autoreleasepool {
                val gpu = contextOrNull() ?: return@autoreleasepool false
                val commands = queue ?: return@autoreleasepool false
                // The pixels are copied as they are, so the texture has the bitmap's own order of colors.
                val pixels = into.sk.peekPixels() ?: return@autoreleasepool false
                val (format, colors) = when (into.sk.colorType) {
                    ColorType.BGRA_8888 -> MTLPixelFormatBGRA8Unorm to SurfaceColorFormat.BGRA_8888
                    ColorType.RGBA_8888 -> MTLPixelFormatRGBA8Unorm to SurfaceColorFormat.RGBA_8888
                    else -> return@autoreleasepool false
                }
                val on = textureOf(into.width, into.height, format) ?: return@autoreleasepool false
                val target = BackendRenderTarget.makeMetal(into.width, into.height, on.objcPtr())
                try {
                    val surface = Surface.makeFromBackendRenderTarget(gpu, target, SurfaceOrigin.TOP_LEFT, colors, null) ?: return@autoreleasepool false
                    try {
                        surface.canvas.clear(0)
                        Canvas(surface.canvas, into.width, into.height).drawRenderNode(node)
                        surface.flushAndSubmit(false)
                        // Empty, and behind the drawing in the same queue: done once the drawing is.
                        val last = commands.commandBuffer() ?: return@autoreleasepool false
                        last.commit()
                        last.waitUntilCompleted()
                        if (last.status != MTLCommandBufferStatusCompleted || inBackground || departures != left) return@autoreleasepool false
                        on.getBytes(interpretCPointer<ByteVar>(pixels.addr), into.rowBytes.convert(), MTLRegionMake2D(0u, 0u, into.width.convert(), into.height.convert()), 0u)
                        into.touched()
                        true
                    } finally {
                        surface.close()
                    }
                } finally {
                    target.close()
                }
            }
        } catch (e: Exception) {
            false
        }
    }
}
