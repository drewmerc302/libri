package libri.app.platform

import android.content.Context
import android.os.ParcelFileDescriptor
import libri.app.shell.MainActivity
import libri.app.shell.Threads
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.ios.platform.BookmarkStore
import libri.ios.platform.Bookmarks
import libri.ios.platform.FileThreads
import libri.ios.platform.IosFiles
import libri.ios.platform.applicationSupport
import java.io.File

/**
 * Files on iOS (the same class and constructor as Android's, which uses the Storage Access Framework): the system's
 * document pickers, lasting access by security-scoped bookmarks, POSIX reads in place. The work is libri.ios.platform.IosFiles;
 * this class only adapts the app's [Threads] to it and adds the two calls shared code makes that are not part of core's Files.
 * `activity` is not used: pickers and the share sheet are shown from the topmost view controller. `context.cacheDir` is where
 * the share folder lives, the rest of the app's folders are in Application Support/libri (`root`, Android's files folder, is only
 * looked in for `app://` files not found there).
 */
class AndroidFiles private constructor(private val io: IosFiles) : Files by io {
    constructor(context: Context, threads: Threads, activity: () -> MainActivity?, root: File) : this(make(context, threads, root))

    /**
     * The file an "open in" hand-over points at (a `file:` address or a path), with a lasting grant. Blocks: call it off the
     * main thread. Null when the file cannot be described.
     */
    fun fromIntent(uri: String): FileRef? = io.fromIntent(uri)

    /** A descriptor on the file an address names, to read it in place (PDFs); null when it cannot be opened. */
    fun descriptor(uri: String): ParcelFileDescriptor? = try {
        io.pathOf(uri)?.let { ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY) }
    } catch (e: Exception) {
        null
    }

    private companion object {
        fun make(context: Context, threads: Threads, root: File): IosFiles {
            val support = applicationSupport()
            val work = object : FileThreads {
                override fun main(task: () -> Unit) = threads.main { task() }
                override fun background(task: () -> Unit) = threads.background { task() }
            }
            return IosFiles(support, context.cacheDir, root, work, Bookmarks(BookmarkStore(File(support, "bookmarks.txt"))))
        }
    }
}
