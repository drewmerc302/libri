package libri.ios.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/**
 * Where the address of a picked or kept file leads, for the classes that are not given the files object (AudioDecode,
 * AudioFacts, PdfDoc's openers): whichever [IosFiles] was made last registers itself here. Null before one is made.
 */
object Addresses {
    @kotlin.concurrent.Volatile
    var files: IosFiles? = null

    /** The path a file address reads from now (its bookmark resolved, its scope open); null for an address that names nothing. */
    fun pathOf(uri: String): String? = files?.pathOf(uri)
}

/** The app's own Application Support folder ("libri" in it), made when missing. */
@OptIn(ExperimentalForeignApi::class)
internal fun applicationSupport(): java.io.File {
    val base = (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String) ?: "."
    return java.io.File(java.io.File(base), "libri").also { it.mkdirs() }
}
