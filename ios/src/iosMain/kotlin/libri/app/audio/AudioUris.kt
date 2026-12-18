@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import platform.Foundation.NSURL

/**
 * Turns the URI strings of an audiobook's files (AudioItem.uri, the file layer's) into URLs for AVFoundation.
 * `file://...` URLs and absolute paths are read directly. Anything else (the iOS file layer's security-scoped bookmark
 * strings, "bookmark:..." or whatever it chooses) goes to [bookmarkResolver], which the file layer sets once at startup:
 * it resolves the bookmark to a URL and keeps its security scope open (startAccessingSecurityScopedResource) for as long
 * as the app runs, or until the file layer forgets the file. Without a resolver such a string gives null (the file then
 * fails to play as one that is not there).
 */
object AudioUris {
    var bookmarkResolver: ((String) -> NSURL?)? = null

    fun url(uri: String): NSURL? = when {
        uri.startsWith("file://") -> NSURL.URLWithString(uri)
        uri.startsWith("/") -> NSURL.fileURLWithPath(uri)
        else -> bookmarkResolver?.invoke(uri)
    }
}
