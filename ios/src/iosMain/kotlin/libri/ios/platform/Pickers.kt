package libri.ios.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPopoverArrowDirection
import platform.UIKit.popoverPresentationController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindowScene
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeAudio
import platform.UniformTypeIdentifiers.UTTypeData
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject

/**
 * What the file code asks of the screen: the system's pickers and share sheet. [SystemPickers] is the real one; a test gives
 * its own. Every answer arrives on the main thread.
 */
interface Pickers {
    /** Files to open in place (not copies); empty when canceled. `mimeTypes` as the Android picker takes them. */
    fun openFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<NSURL>) -> Unit)

    /** A folder, the picker opened at `startAt` when given; null when canceled. */
    fun openFolder(startAt: NSURL?, done: (NSURL?) -> Unit)

    /** The save dialog for a file: a copy is made where the reader chooses. False when canceled. */
    fun export(file: NSURL, done: (Boolean) -> Unit)

    /** The share sheet on files. */
    fun share(files: List<NSURL>)
}

/** The view controller a sheet should be shown from: the key window's root, then whatever it is already showing. */
@OptIn(ExperimentalForeignApi::class)
internal fun topViewController(): UIViewController? {
    val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
    val window = scenes.flatMap { s -> s.windows.filterIsInstance<platform.UIKit.UIWindow>() }.let { all -> all.firstOrNull { it.isKeyWindow() } ?: all.firstOrNull() }
    var top = window?.rootViewController ?: return null
    while (true) top = top.presentedViewController ?: return top
}

/** The UTTypes for the MIME types an Android picker takes: a wildcard for any file or any audio, others by their own type. */
internal fun contentTypes(mimeTypes: List<String>): List<UTType> {
    val out = ArrayList<UTType>()
    for (m in mimeTypes) {
        val t: UTType? = when (m) {
            "*/*" -> UTTypeItem
            "audio/*" -> UTTypeAudio
            "application/octet-stream" -> UTTypeData
            else -> UTType.typeWithMIMEType(m)
        }
        if (t != null && out.none { it.identifier == t.identifier }) out.add(t)
    }
    return if (out.isEmpty()) listOf(UTTypeItem!!) else out
}

/** UIDocumentPickerViewController for picks and saves, UIActivityViewController for sharing. */
@OptIn(ExperimentalForeignApi::class)
class SystemPickers : Pickers {
    /** A picker's delegate is held weakly by the picker: kept here until it answers. */
    private val slot = PickerSlot()

    override fun openFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<NSURL>) -> Unit) {
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = contentTypes(mimeTypes), asCopy = false)
        picker.allowsMultipleSelection = multiple
        show(picker, { urls -> done(urls) })
    }

    override fun openFolder(startAt: NSURL?, done: (NSURL?) -> Unit) {
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeFolder!!), asCopy = false)
        picker.allowsMultipleSelection = false
        if (startAt != null) picker.directoryURL = startAt
        show(picker, { urls -> done(urls.firstOrNull()) })
    }

    override fun export(file: NSURL, done: (Boolean) -> Unit) {
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(file), asCopy = true)
        show(picker, { urls -> done(urls.isNotEmpty()) })
    }

    private fun show(picker: UIDocumentPickerViewController, answered: (List<NSURL>) -> Unit) {
        // A picker still up when another is asked for is answered as canceled (its caller is never left waiting) and taken down.
        slot.cancelCurrent()
        val from = topViewController()
        if (from == null) {
            // No screen to show it on: the same answer as a canceled pick, posted so it still comes after this call.
            platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) { answered(emptyList()) }
            return
        }
        lateinit var answer: PickerAnswer
        answer = PickerAnswer { urls -> slot.release(answer); answered(urls) }
        slot.hold(answer) { picker.dismissViewControllerAnimated(false, completion = null) }
        picker.delegate = answer
        from.presentViewController(picker, animated = true, completion = null)
    }

    override fun share(files: List<NSURL>) = presentShare(files)
}

/** The share sheet on file URLs or text, from the topmost view controller; no-op for nothing or with no screen. Main thread. */
@OptIn(ExperimentalForeignApi::class)
fun presentShare(items: List<Any>) {
    if (items.isEmpty()) return
    val from = topViewController() ?: return
    val sheet = UIActivityViewController(activityItems = items, applicationActivities = null)
    // An iPad shows the sheet as a popover, which needs a place to point at: the middle of the root view, no arrow.
    sheet.popoverPresentationController?.let { p ->
        val view = from.view
        p.sourceView = view
        val (w, h) = view.bounds.useContents { size.width to size.height }
        p.sourceRect = CGRectMake(w / 2.0, h / 2.0, 0.0, 0.0)
        p.permittedArrowDirections = 0UL as UIPopoverArrowDirection
    }
    from.presentViewController(sheet, animated = true, completion = null)
}

/**
 * The one picker that may be up: asking for a second cancels the first (its callback runs with no URLs, once) and takes it
 * down, so no callback is ever dropped.
 */
internal class PickerSlot {
    private var answer: PickerAnswer? = null
    private var dismiss: (() -> Unit)? = null

    fun hold(answer: PickerAnswer, dismiss: () -> Unit) {
        this.answer = answer
        this.dismiss = dismiss
    }

    fun release(answer: PickerAnswer) {
        if (this.answer === answer) { this.answer = null; dismiss = null }
    }

    fun cancelCurrent() {
        val a = answer ?: return
        val d = dismiss
        answer = null
        dismiss = null
        a.cancel()
        d?.invoke()
    }
}

/** The delegate of one document picker: the URLs picked, or none. */
internal class PickerAnswer(private val answered: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    private var told = false

    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        tell(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        tell(emptyList())
    }

    fun cancel() = tell(emptyList())

    private fun tell(urls: List<NSURL>) {
        if (told) return
        told = true
        answered(urls)
    }
}
