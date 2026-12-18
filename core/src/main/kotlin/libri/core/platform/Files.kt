package libri.core.platform

import libri.core.port.*
import libri.engine.port.*

/** A file the reader picked or a scan found, read in place under a lasting permission. `uri` is the platform's. */
class FileRef(
    /** The hash of `uri` (libri.core.util.Hash); every record about the file is filed under it. */
    val id: String,
    val uri: String,
    /** Display name, with its extension. */
    val name: String,
    /** Bytes, or -1 when unknown. */
    val size: Long,
    val mime: String,
    /** Ms since 1970, or 0 when unknown. */
    val modified: Long,
    /** Path inside the scanned folder ("Series/Book 1.epub"), for files a scan found. */
    val path: String? = null,
)

class FolderRef(val id: String, val uri: String, val name: String)

/** Picking files and reaching their bytes. All but the pickers, saveAs and share may block, off the main thread. */
interface Files {
    /** `done` gets the picks, empty when canceled. Main thread. */
    fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit)

    /** Opened at `startAt` when given (to grant it again). `done` gets null when canceled. Main thread. */
    fun pickFolder(startAt: String? = null, done: (FolderRef?) -> Unit)

    /** Lasting permissions held now (Android keeps only so many: Grants). */
    fun keptGrants(): Int = 0

    /** Files under a folder at any depth, with the given extensions (lower case, no dot). */
    fun scan(folder: FolderRef, extensions: List<String>): List<FileRef>

    /** A channel the caller closes; null when the file cannot be read. */
    fun open(uri: String): FileChannel?

    /** Whether each file can still be read, in order. */
    fun canRead(uris: List<String>): BooleanArray

    /** Lets go of the lasting permission. */
    fun forget(uri: String)

    /** True when the file is gone. */
    fun delete(uri: String): Boolean

    /** The app's own folder for a kind of file ("covers", "backup", "made", "share"), created when missing. */
    fun appFolder(kind: String): File

    /** The system save dialog. `done` gets false when canceled. Main thread. */
    fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit)

    /** Writes over any file of that name, into subfolder `sub` (made when missing) when named. True when written. */
    fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String = ""): Boolean

    /**
     * The files directly in a picked folder (or its subfolder `sub`) with the given extensions (none given: all); empty
     * when the folder is missing or unreadable.
     */
    fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef>

    /** Main thread. */
    fun share(files: List<File>, mime: String)
}
