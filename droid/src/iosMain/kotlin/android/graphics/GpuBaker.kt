@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package android.graphics

import kotlin.concurrent.Volatile
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.objcPtr
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import platform.Foundation.NSNotificationCenter
import platform.Metal.MTLCommandQueueProtocol
import platform.Metal.MTLCreateSystemDefaultDevice
import platform.Metal.MTLDeviceProtocol
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.QOS_CLASS_UTILITY

/**
 * Draws a RenderNode off screen on the graphics chip, through a Skia Metal context of its own (the screen's belongs to
 * the host and the main thread), and reads the pixels back into a raster bitmap. The ink runs a heavy shader over every
 * pixel of a page: on the CPU that takes long enough to hold a page turn up.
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

    /** Draws `node` on clear pixels into `into`; false when it could not be done here, `into` then being unspecified. */
    fun draw(node: RenderNode, into: Bitmap): Boolean = synchronized(lock) {
        val left = departures
        if (inBackground) return@synchronized false
        try {
            autoreleasepool {
                val gpu = contextOrNull() ?: return@autoreleasepool false
                val info = ImageInfo(into.width, into.height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
                val surface = Surface.makeRenderTarget(gpu, true, info)
                try {
                    surface.canvas.clear(0)
                    Canvas(surface.canvas, into.width, into.height).drawRenderNode(node)
                    val read = surface.readPixels(into.sk, 0, 0)
                    if (read) into.touched()
                    read && !inBackground && departures == left
                } finally {
                    surface.close()
                }
            }
        } catch (e: Exception) {
            false
        }
    }
}
