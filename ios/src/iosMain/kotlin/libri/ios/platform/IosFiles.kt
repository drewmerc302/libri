package libri.ios.platform

import java.io.File
import java.io.IOException
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.port.FileChannel
import libri.core.port.RandomAccessFile
import libri.core.util.Hash
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970

/** The two threads files work is split over: where answers go (the main thread), and where slow work runs. */
interface FileThreads {
    fun main(task: () -> Unit)
    fun background(task: () -> Unit)
}

/**
 * Files on iOS (the work of AndroidFiles): the system's document pickers, lasting access by security-scoped bookmarks
 * ([Bookmarks]), POSIX reads in place. The address of a FileRef or FolderRef is the bookmark's, written as an Android tree or document URI (see [BookmarkCodec]); `app://<path>`
 * is one of the app's own files (see [appFolder]), `file:` and a plain path are read directly.
 *
 * Folders: what the app keeps for good (covers, backups, books it made) is under `support` (Application Support), the
 * share folder, which is only ever scratch, under `caches`. `root` is where the Android app keeps all of them (its
 * files folder), looked in for an `app://` file that is not in either, so a path written for Android still opens.
 */
@OptIn(ExperimentalForeignApi::class)
class IosFiles(
    private val support: File,
    private val caches: File,
    private val root: File,
    private val threads: FileThreads,
    val bookmarks: Bookmarks,
    private val pickers: Pickers = SystemPickers(),
) : Files {
    private val fm get() = NSFileManager.defaultManager

    init {
        Addresses.files = this
    }

    override fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit) {
        pickers.openFiles(multiple, mimeTypes) { urls ->
            if (urls.isEmpty()) return@openFiles done(emptyList())
            threads.background {
                // A pick that cannot be bookmarked or described is left out, as Android leaves out one its provider cannot describe.
                val files = urls.mapNotNull { url -> scoped(url) { bookmarks.keep(url)?.let { describe(url, it, null) } } }
                threads.main { done(files) }
            }
        }
    }

    override fun pickFolder(startAt: String?, done: (FolderRef?) -> Unit) {
        // Opened at the folder to give access to again; an address that no longer resolves is passed over.
        val start = startAt?.let { runCatching { bookmarks.resolve(it) }.getOrNull() }
        pickers.openFolder(start) { url ->
            if (url == null) return@openFolder done(null)
            threads.background {
                val made = bookmarks.keep(url, tree = true)
                // The folder asked for again, picked: its old address is given back, as Android gives back the same tree
                // address for the same folder, so the library sees the folder it knows (each pick here makes a new
                // bookmark, so a new address). The old address reads through the new pick when its own bookmark does not
                // resolve on this device (same name, as Android's tree id is the folder's path); a new pick it does not need
                // is let go. Where the old one resolves, it must be the very folder.
                val again = startAt?.takeIf {
                    made != null && bookmarks.sameNamed(it, made) && (start == null || samePlace(start, url))
                }
                if (again != null && start != null && made != again) bookmarks.forget(made!!)
                val uri = again ?: made
                val folder = if (uri == null) null else FolderRef(Hash.of(uri), uri, url.lastPathComponent ?: "")
                threads.main { done(folder) }
            }
        }
    }

    override fun keptGrants(): Int = bookmarks.kept()

    /**
     * Every file under the folder at most 16 deep, found by extension, with its path under the folder. Hidden entries and
     * KOReader's `.sdr` folders are passed over. A folder that is not there or not a picked one throws IOException, never an
     * empty list, so the library does not take its books for deleted.
     */
    override fun scan(folder: FolderRef, extensions: List<String>): List<FileRef> {
        val keep = extensions.mapTo(HashSet()) { it.lowercase() }
        val base = bookmarks.resolve(folder.uri) ?: throw IOException("not a folder this app can read: ${folder.uri}")
        val basePath = base.path ?: throw IOException("the folder has no path: ${folder.uri}")
        if (!isDirectory(basePath)) throw IOException("the folder could not be read: ${folder.uri}")
        val out = ArrayList<FileRef>()
        walk(folder.uri, basePath, emptyList(), keep, out, 0, top = true)
        return out
    }

    private fun walk(folderUri: String, dir: String, path: List<String>, keep: Set<String>, out: MutableList<FileRef>, depth: Int, top: Boolean = false) {
        if (depth > 16) return
        val names = try {
            names(dir)
        } catch (e: IOException) {
            // The top folder unreadable is the caller's to know; a subfolder gone since its parent was listed is skipped.
            if (top) throw e else return
        }
        for (name in names.sorted()) {
            if (name.startsWith(".")) continue
            val full = "$dir/$name"
            if (isDirectory(full)) {
                if (name.endsWith(".sdr")) continue
                walk(folderUri, full, path + name, keep, out, depth + 1)
            } else if (keep.isEmpty() || extensionOf(name) in keep) {
                val rel = path + name
                val uri = BookmarkCodec.child(folderUri, rel) ?: continue
                out.add(refOf(uri, full, name, rel.joinToString("/")))
            }
        }
    }

    /**
     * A picked file or one of the app's own, by its address. A file the system keeps in iCloud only is not downloaded here:
     * it opens once the system has brought it down. Null on any failure.
     */
    override fun open(uri: String): FileChannel? = try {
        val path = pathOf(uri)
        if (path == null || !isFile(path)) null else RandomAccessFile(File(path), "r").channel
    } catch (e: Exception) {
        null
    }

    override fun canRead(uris: List<String>): BooleanArray = BooleanArray(uris.size) { readable(uris[it]) }

    override fun forget(uri: String) {
        bookmarks.forget(uri)
    }

    /** False when the file is not one Libri reached through the picker or keeps itself, or it cannot be removed. */
    override fun delete(uri: String): Boolean {
        // A picked folder's own address is the user's whole folder: the app never deletes that (IOException, as a refused provider call).
        val parts = BookmarkCodec.parse(uri)
        if (parts != null && parts.isRoot && (parts.tree || bookmarks.resolve(uri)?.path?.let { isDirectory(it) } == true)) {
            throw IOException("not deleting a picked folder: $uri")
        }
        return try {
            val path = if (uri.startsWith("file:") || uri.startsWith("/")) null else pathOf(uri)
            if (path == null) {
                false
            } else {
                val gone = !fm.fileExistsAtPath(path) || fm.removeItemAtPath(path, null)
                if (gone) forget(uri)
                gone
            }
        } catch (e: Exception) {
            false
        }
    }

    /** `kind` is one plain folder name ("covers"); anything that could lead out of the app's folders throws IllegalArgumentException. */
    override fun appFolder(kind: String): File {
        require(kind.isNotEmpty() && '/' !in kind && '\\' !in kind && kind != "." && kind != "..") { "not a folder name: $kind" }
        return File(if (kind == SHARE) caches else support, kind).also { it.mkdirs() }
    }

    /** The system's save dialog; the file is copied where the reader chooses. `done` runs on the main thread. */
    override fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit) {
        // The exported copy takes the file's own name: a file of another name is staged under the one asked for.
        var staged: String? = null
        val path = if (source.name == name) source.getPath() else {
            val dir = "${caches.getPath()}/export-${NSUUID().UUIDString}"
            fm.createDirectoryAtPath(dir, true, null, null)
            val target = "$dir/$name"
            if (!fm.copyItemAtPath(source.getPath(), target, null)) return done(false)
            staged = dir
            target
        }
        pickers.export(NSURL.fileURLWithPath(path)) { ok ->
            staged?.let { fm.removeItemAtPath(it, null) }
            done(ok)
        }
    }

    /**
     * Writes under "<name> (saving)" first and moves it over the file only once whole (one rename, which replaces the old
     * file in one step), so a write stopped midway never replaces a good file (FolderBackup.kt reads both). Blocks.
     */
    override fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String): Boolean {
        try {
            val base = bookmarks.resolve(folder.uri)?.path ?: return false
            if (name.isEmpty() || '/' in name || sub.split('/').any { it == ".." }) return false
            val dir = if (sub.isEmpty()) base else "$base/${sub.trim('/')}"
            if (!isDirectory(dir) && !fm.createDirectoryAtPath(dir, true, null, null)) return false
            val passing = "$dir/${tagged(name, "saving")}"
            if (fm.fileExistsAtPath(passing)) fm.removeItemAtPath(passing, null)
            if (!fm.copyItemAtPath(source.getPath(), passing, null)) return false
            if (platform.posix.rename(passing, "$dir/$name") != 0) {
                fm.removeItemAtPath(passing, null)
                return false
            }
            return true
        } catch (e: Exception) {
            return false
        }
    }

    private fun tagged(name: String, tag: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) "${name.substring(0, dot)} ($tag)${name.substring(dot)}" else "$name ($tag)"
    }

    override fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef> {
        val keep = extensions.mapTo(HashSet()) { it.lowercase() }
        val out = ArrayList<FileRef>()
        try {
            val base = bookmarks.resolve(folder.uri)?.path ?: return out
            val parts = sub.split('/').filter { it.isNotEmpty() }
            if (parts.any { it == ".." }) return out
            val dir = if (parts.isEmpty()) base else "$base/${parts.joinToString("/")}"
            if (!isDirectory(dir)) return out
            for (name in names(dir).sorted()) {
                val full = "$dir/$name"
                if (isDirectory(full) || !(keep.isEmpty() || extensionOf(name) in keep)) continue
                val rel = parts + name
                val uri = BookmarkCodec.child(folder.uri, rel) ?: continue
                out.add(refOf(uri, full, name, if (sub.isEmpty()) name else "$sub/$name"))
            }
        } catch (e: Exception) {
            // Gone, or no longer allowed: nothing listed.
        }
        return out
    }

    /** The share sheet on app files, anchored to the middle of the root view on an iPad. Main thread. */
    override fun share(files: List<File>, mime: String) {
        if (files.isEmpty()) return
        pickers.share(files.map { NSURL.fileURLWithPath(it.getPath()) })
    }

    /**
     * The address an "open in" URL is handed on as. The URL must be the live one the system gave (its security scope is
     * only good for that object, on the main thread, as the delegate runs): the scope is opened, a bookmark kept as a pick's
     * is, and the scope closed. The bookmark address then carries the grant to [fromIntent] on its background thread. A file
     * in the app's own container (an Inbox copy) has no scope; if no bookmark can be made, the URL's own text is returned.
     */
    fun openInAddress(url: NSURL): String {
        val address = scoped(url) { bookmarks.keep(url) }
        return address ?: (url.absoluteString ?: url.path.orEmpty())
    }

    /**
     * The file a "open in" hand-over points at, with a lasting grant. `uri` is a `file:` address or a path (a file another
     * app sent), or a bookmark address. Blocks: off the main thread. Null when the file cannot be described.
     */
    fun fromIntent(uri: String): FileRef? {
        val url = when {
            uri.startsWith("file:") -> NSURL.URLWithString(uri)
            uri.startsWith("/") -> NSURL.fileURLWithPath(uri)
            else -> bookmarks.resolve(uri)
        } ?: return null
        return scoped(url) {
            val address = if (BookmarkCodec.parse(uri) != null) uri else bookmarks.keep(url)
            address?.let { describe(url, it, null) }
        }
    }

    /** The file's path where it can be read directly (a descriptor can be opened on it); null for an address that names nothing. */
    fun pathOf(uri: String): String? = when {
        uri.startsWith(APP) -> appFile(uri.substring(APP.length))?.getPath()
        uri.startsWith("file:") -> NSURL.URLWithString(uri)?.path
        uri.startsWith("/") -> uri
        BookmarkCodec.parse(uri) != null -> bookmarks.resolve(uri)?.path
        else -> null
    }

    private fun readable(raw: String): Boolean = try {
        val path = pathOf(raw)
        when {
            path == null -> false
            BookmarkCodec.parse(raw)?.isRoot == true && bookmarks.isKept(raw) && isDirectory(path) -> fm.isReadableFileAtPath(path)
            else -> isFile(path) && fm.isReadableFileAtPath(path)
        }
    } catch (e: Exception) {
        false
    }

    /** One of the app's own files by its path after `app://`; null for a path that could lead out of the folders. */
    private fun appFile(path: String): File? {
        val parts = path.split('/')
        if (path.isEmpty() || path.startsWith("/") || parts.first() == "." || parts.any { it == ".." }) return null
        val clean = parts.filter { it.isNotEmpty() && it != "." }
        if (clean.isEmpty()) return null
        val first = if (clean[0] == SHARE) caches else support
        val here = File(first, clean.joinToString("/"))
        if (here.exists()) return here
        val old = File(root, clean.joinToString("/"))
        return if (old.exists()) old else here
    }

    private fun describe(url: NSURL, uri: String, rel: String?): FileRef? {
        val path = url.path ?: return null
        val (size, modified) = attributes(path) ?: return null
        val name = url.lastPathComponent ?: return null
        return FileRef(Hash.of(uri), uri, name, size, mimeOf(name), modified, rel)
    }

    private fun refOf(uri: String, full: String, name: String, rel: String): FileRef {
        val (size, modified) = attributes(full) ?: Pair(-1L, 0L)
        return FileRef(Hash.of(uri), uri, name, size, mimeOf(name), modified, rel)
    }

    /** Size in bytes and modified time in ms of a file; null when it cannot be read. */
    private fun attributes(path: String): Pair<Long, Long>? = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        val a = fm.attributesOfItemAtPath(path, error.ptr) ?: return@memScoped null
        val size = (a[NSFileSize] as? NSNumber)?.longLongValue ?: -1L
        val date = a[NSFileModificationDate] as? NSDate
        Pair(size, date?.let { (it.timeIntervalSince1970 * 1000).toLong() } ?: 0L)
    }

    /** Whether two URLs name the same place, their paths made standard (no trailing slash, no "/private" alias). */
    private fun samePlace(a: NSURL, b: NSURL): Boolean {
        fun of(u: NSURL) = (u.URLByStandardizingPath?.URLByResolvingSymlinksInPath?.path ?: u.path)?.trimEnd('/')
        return of(a) != null && of(a) == of(b)
    }

    private fun isDirectory(path: String): Boolean = memScoped {
        val dir = alloc<BooleanVar>()
        fm.fileExistsAtPath(path, dir.ptr) && dir.value
    }

    private fun isFile(path: String): Boolean = memScoped {
        val dir = alloc<BooleanVar>()
        fm.fileExistsAtPath(path, dir.ptr) && !dir.value
    }

    private fun names(dir: String): List<String> = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        val list = fm.contentsOfDirectoryAtPath(dir, error.ptr) ?: throw IOException("the folder could not be read: $dir")
        list.filterIsInstance<String>()
    }

    /** Runs `body` with a picked URL's security scope open (a no-op for a URL outside a scope), closed after. */
    private fun <T> scoped(url: NSURL, body: () -> T): T {
        val open = url.startAccessingSecurityScopedResource()
        try {
            return body()
        } finally {
            if (open) url.stopAccessingSecurityScopedResource()
        }
    }

    private fun extensionOf(name: String): String {
        val lower = name.lowercase()
        if (lower.endsWith(".fb2.zip")) return "fb2.zip"
        if (lower.endsWith(".dict.dz")) return "dict.dz"
        val dot = lower.lastIndexOf('.')
        return if (dot >= 0) lower.substring(dot + 1) else ""
    }

    /** What a provider would say a file is, by its ending; "" for an ending not known. */
    private fun mimeOf(name: String): String = MIMES[extensionOf(name)] ?: ""

    companion object {
        /** The address of the app's own files (`app://covers/...`). */
        const val APP = "app://"

        /** The one kind of app folder that lives in the caches: copies handed out to be shared, tidied by the system. */
        const val SHARE = "share"

        private val MIMES = mapOf(
            "epub" to "application/epub+zip", "pdf" to "application/pdf", "mobi" to "application/x-mobipocket-ebook",
            "azw3" to "application/vnd.amazon.ebook", "fb2" to "application/x-fictionbook+xml", "fb2.zip" to "application/zip",
            "cbz" to "application/vnd.comicbook+zip", "cbr" to "application/vnd.comicbook-rar", "txt" to "text/plain",
            "html" to "text/html", "htm" to "text/html", "json" to "application/json", "md" to "text/markdown",
            "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "m4b" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg",
            "opus" to "audio/ogg", "flac" to "audio/flac", "wav" to "audio/x-wav", "mp4" to "video/mp4",
            "ttf" to "font/ttf", "otf" to "font/otf", "ttc" to "font/collection", "woff" to "font/woff", "woff2" to "font/woff2",
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "zip" to "application/zip",
        )
    }
}
