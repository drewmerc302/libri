package libri.ios.platform

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSData
import platform.Foundation.NSURL
import platform.Foundation.NSURLBookmarkResolutionWithoutUI

/**
 * Lasting access to a file or folder the reader picked, as a string the library can store. The shared app reads these
 * strings as Android's tree and document URIs (`folderName` takes the segment after "tree", `lost()` wants "content:",
 * the Folders screen prints `folderPath`), so a pick is written in that form with the bookmark data in a query:
 *
 *  - a picked file: `content://io.github.sadsnake1.libri.files/b/<bookmark>/document/<name>`
 *  - a picked folder: `content://io.github.sadsnake1.libri.files/b/<bookmark>/tree/<place/name>`
 *  - a file in it: `.../b/<bookmark>/tree/<place/name>/document/<place/name/path/under/folder>`
 *
 * every display segment percent-encoded (so "/" in a display path stays inside its segment, as in Android's
 * `primary%3ABooks`), the bookmark in URL-safe base64. The bookmark comes first because the shared code reads what follows
 * "tree" up to the next "/" (core's folderPath, BookAccess.folderName), and a query there would be part of the name. The older form `bookmark:<base64>[/<seg>...]` is still read (and written back as it came).
 * So is an address whose authority is another one ending in ".files" (one made by a build under another bundle id, or
 * restored from its backup): the bookmark is the whole of what it needs, and it keeps its authority, so a book found
 * again in a folder has the same address as before.
 * A file found inside a picked folder is the folder's bookmark and a path: the folder's one permission reaches all its
 * files, as Android's tree URIs do, and nothing is made for each file.
 */
object BookmarkCodec {
    /** The older address form. */
    const val PREFIX = "bookmark:"

    const val AUTHORITY = "io.github.sadsnake1.libri.files"
    private const val CONTENT = "content://"

    /**
     * The bookmark part and the relative path ("" for a pick itself) of an address; `label` is the display path a content
     * address carries (null for an older `bookmark:` one), `tree` whether the pick is a folder.
     */
    class Parts(
        val key: String,
        val path: List<String>,
        val label: String? = null,
        val tree: Boolean = false,
        val authority: String = AUTHORITY,
    ) {
        val isRoot: Boolean get() = path.isEmpty()

        fun uri(): String {
            if (label == null) return PREFIX + key + path.joinToString("") { "/" + escapeSegment(it) }
            val id = escapeSegment(label)
            val where = when {
                tree && path.isEmpty() -> "tree/$id"
                tree -> "tree/$id/document/" + escapeSegment(label + "/" + path.joinToString("/"))
                else -> "document/$id"
            }
            return "content://$authority/b/$key/$where"
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun encode(data: ByteArray): String = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(data)

    @OptIn(ExperimentalEncodingApi::class)
    fun decode(key: String): ByteArray? = try {
        Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(key)
    } catch (e: IllegalArgumentException) {
        null
    }

    /** The address of a pick: a folder (`tree`) shown as `label`, or a file. `data` is its bookmark. */
    fun address(data: ByteArray, label: String, tree: Boolean): String = Parts(encode(data), emptyList(), shown(label), tree).uri()

    /** A display path as the address carries it: no ":" (a tree id's volume ends at one), no empty parts. */
    fun shown(label: String): String = label.replace(':', '-').split('/').filter { it.isNotEmpty() }.joinToString("/")

    fun parse(uri: String): Parts? {
        if (uri.startsWith(CONTENT)) return parseContent(uri)
        if (!uri.startsWith(PREFIX)) return null
        val rest = uri.substring(PREFIX.length)
        val cut = rest.indexOf('/')
        val key = if (cut < 0) rest else rest.substring(0, cut)
        if (key.isEmpty()) return null
        val path = if (cut < 0) emptyList() else rest.substring(cut + 1).split('/').filter { it.isNotEmpty() }.map { unescapeSegment(it) }
        if (path.any { it == ".." }) return null
        return Parts(key, path)
    }

    private fun parseContent(uri: String): Parts? {
        val all = uri.substring(CONTENT.length).split('/')
        val authority = all[0]
        if (!authority.endsWith(".files")) return null
        val segments = all.drop(1).filter { it.isNotEmpty() }
        if (segments.size < 4 || segments[0] != "b") return null
        val key = segments[1]
        val rest = segments.subList(2, segments.size)
        return when {
            rest.size == 2 && rest[0] == "document" -> Parts(key, emptyList(), unescapeSegment(rest[1]), false, authority)
            rest.size == 2 && rest[0] == "tree" -> Parts(key, emptyList(), unescapeSegment(rest[1]), true, authority)
            rest.size == 4 && rest[0] == "tree" && rest[2] == "document" -> {
                val label = unescapeSegment(rest[1])
                val id = unescapeSegment(rest[3])
                if (!id.startsWith("$label/")) return null
                val path = id.substring(label.length + 1).split('/').filter { it.isNotEmpty() }
                // A segment that climbs out of the folder is no address of a file in it.
                if (path.any { it == ".." }) return null
                Parts(key, path, label, true, authority)
            }
            else -> null
        }
    }

    /** The address of `name` (a path under it) inside the pick `uri` is a folder's. */
    fun child(folderUri: String, path: List<String>): String? = parse(folderUri)?.let { Parts(it.key, it.path + path, it.label, tree = it.label != null, authority = it.authority).uri() }
}

/** A bookmark made and read back: the URL (security scope open), and whether the system says the bookmark is stale. */
class Resolved(val url: NSURL, val stale: Boolean)

/**
 * Bookmarks of what was picked: made, resolved (security scope opened once and kept, as Android's persisted permissions
 * are kept), refreshed when the system calls one stale, and counted. The few facts that outlive a launch (the picks held,
 * the refreshed bookmarks) are in `store`, a plain text file.
 */
@OptIn(ExperimentalForeignApi::class)
class Bookmarks(private val store: BookmarkStore) {
    private class Held(val url: NSURL, val scoped: Boolean)

    private val held = HashMap<String, Held>()

    /** A bookmark for `url` (a pick, its scope open), as an address. Null when the system will not make one. */
    fun make(url: NSURL, tree: Boolean = false): String? {
        // A picked URL reads only inside its scope; the data made inside it carries the scope across launches.
        val scoped = url.startAccessingSecurityScopedResource()
        val data = try { bookmarkData(url) } finally { if (scoped) url.stopAccessingSecurityScopedResource() }
        return data?.let { BookmarkCodec.address(it.toByteArray(), displayOf(url, tree), tree) }
    }

    /** How the pick is named in its address: a folder as "iCloud Drive/Books" ("Files/Books" elsewhere), a file by its name. */
    private fun displayOf(url: NSURL, tree: Boolean): String {
        val name = url.lastPathComponent ?: ""
        if (!tree) return name
        val place = if ((url.path ?: "").contains("CloudDocs")) "iCloud Drive" else "Files"
        return "$place/$name"
    }

    /** `make`, and the address is remembered as a lasting grant (counted by [kept]). */
    fun keep(url: NSURL, tree: Boolean = false): String? = make(url, tree)?.also { store.keep(it) }

    fun kept(): Int = store.kept()

    /** Whether the address is one of the lasting grants. */
    fun isKept(uri: String): Boolean = store.isKept(uri)

    /**
     * The URL an address names, with its scope open (kept open for the life of the process). A stale bookmark is made again
     * and the new one remembered under the old key, so later opens use it. Null when the bookmark cannot be resolved.
     */
    fun resolve(uri: String): NSURL? {
        val parts = BookmarkCodec.parse(uri) ?: return null
        val base = base(parts.key) ?: sameFolder(parts) ?: return null
        var url = base
        for (segment in parts.path) url = url.URLByAppendingPathComponent(segment) ?: return null
        return url
    }

    private fun base(key: String): NSURL? = synchronized(held) {
        held[key]?.let { return it.url }
        val actual = store.refreshed(key) ?: key
        val data = BookmarkCodec.decode(actual)?.toNSData() ?: return null
        val resolved = resolveData(data) ?: return null
        val scoped = resolved.url.startAccessingSecurityScopedResource()
        if (resolved.stale) {
            // Made again from the resolved URL while its scope is open; the old address keeps working through the alias.
            bookmarkData(resolved.url)?.let { store.refresh(key, BookmarkCodec.encode(it.toByteArray())) }
        }
        held[key] = Held(resolved.url, scoped)
        resolved.url
    }

    /**
     * A folder whose bookmark does not resolve on this device (made on another one and brought in with its library, as a
     * restored backup brings them): read through the one folder held here under the same name, as Android reads a tree
     * address again once the same folder is given access. Not when two held folders share the name, as which one is meant
     * cannot be told; nor for a single picked file, which has only its name. Remembered for the life of the process only.
     */
    private fun sameFolder(parts: BookmarkCodec.Parts): NSURL? {
        if (!parts.tree) return null
        val label = parts.label ?: return null
        val matches = store.keptAddresses().mapNotNull { BookmarkCodec.parse(it) }
            .filter { it.tree && it.isRoot && it.label == label && it.key != parts.key }
            .distinctBy { it.key }
        val match = matches.singleOrNull() ?: return null
        val url = base(match.key) ?: return null
        // The match's own entry holds the scope open; this one only points at it.
        synchronized(held) { held[parts.key] = Held(url, false) }
        return url
    }

    /** Whether two addresses are picked folders (not files in them) shown under the same name ("Files/Books"). */
    fun sameNamed(a: String, b: String): Boolean {
        val x = BookmarkCodec.parse(a) ?: return false
        val y = BookmarkCodec.parse(b) ?: return false
        return x.tree && y.tree && x.isRoot && y.isRoot && x.label != null && x.label == y.label
    }

    /** Lets go of an address's scope and drops it from the grants. */
    fun forget(uri: String) {
        val parts = BookmarkCodec.parse(uri) ?: return
        if (!parts.isRoot) return
        synchronized(held) {
            val h = held.remove(parts.key)
            if (h != null && h.scoped) h.url.stopAccessingSecurityScopedResource()
        }
        store.drop(uri)
    }

    private fun bookmarkData(url: NSURL): NSData? = memScoped {
        val error = alloc<kotlinx.cinterop.ObjCObjectVar<platform.Foundation.NSError?>>()
        url.bookmarkDataWithOptions(0UL, null, null, error.ptr)
    }

    private fun resolveData(data: NSData): Resolved? = memScoped {
        val stale = alloc<BooleanVar>()
        val error = alloc<kotlinx.cinterop.ObjCObjectVar<platform.Foundation.NSError?>>()
        val url = NSURL.URLByResolvingBookmarkData(data, NSURLBookmarkResolutionWithoutUI, null, stale.ptr, error.ptr)
        if (url == null) null else Resolved(url, stale.value)
    }
}
