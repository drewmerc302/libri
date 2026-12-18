package libri.app.platform

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * On Android a ContentProvider that lets another app read one file the reader chose to share. On iOS the share sheet takes
 * file URLs directly, so there is no provider: only the folder the shared copies are made in, the address of one, and the
 * tidying the shared code calls (SharePrep). The folder is in the caches, as AndroidFiles' `appFolder("share")`.
 */
class ShareProvider {
    companion object {
        /** The share folder: what is put there may be handed out, and nothing else. */
        fun folder(context: Context): File = File(context.cacheDir, "share")

        /** The `file://` address of a file in the share folder. */
        fun uriFor(context: Context, name: String): Uri {
            require(plain(name)) { "not a plain file name" }
            return Uri.fromFile(File(folder(context), name))
        }

        /** Lets go of share-folder files older than an hour, `keep` aside. Background thread. */
        fun tidy(context: Context, keep: String) {
            val before = System.currentTimeMillis() - KEEP_MS
            folder(context).listFiles()?.forEach { if (it.name != keep && it.lastModified() < before) it.delete() }
        }

        private const val KEEP_MS = 60 * 60 * 1000L

        /** The kind of a shared file, by its ending. */
        fun typeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "json" -> "application/json"
            "md" -> "text/markdown"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }

        private fun plain(name: String): Boolean = name.isNotEmpty() && !name.startsWith(".") && '/' !in name && '\\' !in name
    }
}
