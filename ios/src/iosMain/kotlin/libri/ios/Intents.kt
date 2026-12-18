package libri.ios

import android.app.Activity
import android.app.ActivityHooks
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import libri.app.audio.AudioUris
import libri.ios.platform.Addresses
import libri.ios.platform.presentShare
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/**
 * The parts of Android's Intent world that the shared app code uses and iOS answers with its own screens:
 *  - `startActivity(ACTION_SEND / ACTION_SEND_MULTIPLE)` (also inside `Intent.createChooser`) shows the share sheet on the
 *    stream files (and text); a stream address is turned into a file path through [Addresses];
 *  - `startActivity(ACTION_VIEW)` of an http, https or mailto address opens it with the system;
 *  - `contentResolver.openFileDescriptor` answers for the addresses the iOS file layer makes (`content:`, older `bookmark:`, `app:`, `file:`).
 * Anything else throws ActivityNotFoundException, as Android does for an intent nothing answers; the app catches it.
 */
object Intents {
    private val SCHEMES = listOf("bookmark", "content", "app", "file")
    private const val LAUNCH = "android.intent.action.MAIN"

    /** Sets droid's hooks and registers the openers. Once, on the main thread, after the file layer exists or before: addresses are resolved on use. */
    fun install(context: Context) {
        ActivityHooks.onStartActivity = { activity, intent, _ -> start(activity, intent) }
        for (scheme in SCHEMES) context.contentResolver.register(scheme, opener)
        // AudioFacts and AndroidAudio open an audiobook's files by address: bookmarks are resolved by the file layer.
        AudioUris.bookmarkResolver = { address -> Addresses.pathOf(address)?.let { NSURL.fileURLWithPath(it) } }
    }

    /** Opens an address of the iOS file layer for reading (or writing, for a plain file) as `openFileDescriptor` asks. */
    val opener = ContentResolver.Opener { uri, mode ->
        val path = Addresses.pathOf(uri.toString()) ?: uri.path?.takeIf { uri.scheme == "file" } ?: return@Opener null
        try {
            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.parseMode(mode))
        } catch (e: java.io.FileNotFoundException) {
            null
        }
    }

    internal fun start(@Suppress("UNUSED_PARAMETER") from: Activity?, given: Intent) {
        val intent = given.chosen ?: given
        when (intent.action) {
            Intent.ACTION_SEND -> share(intent, listOfNotNull(intent.extraValue(Intent.EXTRA_STREAM) as? Uri), given)
            Intent.ACTION_SEND_MULTIPLE -> share(intent, (intent.extraValue(Intent.EXTRA_STREAM) as? List<*>).orEmpty().filterIsInstance<Uri>(), given)
            Intent.ACTION_VIEW -> view(intent)
            // App.restart asks for the launch intent, then ends the process: iOS has no relaunch, so the request is taken
            // as made and the process end closes the app (it was a crash, ActivityNotFoundException, after a backup import).
            LAUNCH -> Unit
            else -> throw ActivityNotFoundException("No Activity found to handle $given")
        }
    }

    private fun share(intent: Intent, streams: List<Uri>, given: Intent) {
        val items = ArrayList<Any>()
        for (uri in streams) Addresses.pathOf(uri.toString())?.let { items.add(NSURL.fileURLWithPath(it)) }
        if (items.isEmpty()) (intent.extraValue(Intent.EXTRA_TEXT) as? CharSequence)?.toString()?.takeIf { it.isNotEmpty() }?.let { items.add(it) }
        if (items.isEmpty()) throw ActivityNotFoundException("Nothing to share in $given")
        presentShare(items)
    }

    private fun view(intent: Intent) {
        val data = intent.data
        val scheme = data?.scheme?.lowercase()
        if (data == null || (scheme != "http" && scheme != "https" && scheme != "mailto")) throw ActivityNotFoundException("No Activity found to handle $intent")
        val url = NSURL.URLWithString(data.toString()) ?: throw ActivityNotFoundException("No Activity found to handle $intent")
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }
}
