@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package libri.ios

import android.net.Uri
import java.io.File
import libri.core.library.folderPath
import libri.core.platform.FileRef
import libri.core.platform.FolderRef
import libri.ios.platform.BookmarkCodec
import libri.ios.platform.BookmarkStore
import libri.ios.platform.Bookmarks
import libri.ios.platform.IosFiles
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The addresses of picks read the way the shared app reads Android's: BookAccess.lost wants "content:", BookAccess.ask
 * looks for "/tree/" and the segment after "tree" (folderName below is its code), the Folders screen prints folderPath.
 */
class AddressFormTest {
    @AfterTest fun clean() = Scratch.cleanUp()

    /** BookAccess.folderName, as written there. */
    private fun folderName(uri: String): String {
        val segments = Uri.parse(uri).pathSegments
        val i = segments.indexOf("tree")
        return if (i >= 0 && i + 1 < segments.size) segments[i + 1].substringAfter(':') else ""
    }

    private fun files(pickers: FakePickers): IosFiles {
        val support = Scratch.dir()
        return IosFiles(support, Scratch.dir(), Scratch.dir(), InPlace, Bookmarks(BookmarkStore(File(support, "bookmarks.txt"))), pickers)
    }

    private fun pickFolder(io: IosFiles, pickers: FakePickers, dir: File): FolderRef {
        pickers.folder = NSURL.fileURLWithPath(dir.getPath())
        var got: FolderRef? = null
        io.pickFolder { got = it }
        return assertNotNull(got)
    }

    @Test fun aPickedFolderReadsAsATreeUri() {
        val dir = File(Scratch.dir(), "Series: 100%")
        Scratch.write(File(dir, "Book 1.epub"), "ONE")
        val pickers = FakePickers()
        val io = files(pickers)
        val folder = pickFolder(io, pickers, dir)
        assertEquals("Series: 100%", folder.name)
        val uri = Uri.parse(folder.uri)
        assertEquals("content", uri.scheme)
        assertEquals(listOf("b", "tree"), listOf(uri.pathSegments[0], uri.pathSegments[2]))
        assertEquals(4, uri.pathSegments.size)
        assertEquals("Files/Series- 100%", folderName(folder.uri))
        assertEquals("Files › Series- 100%", folderPath(folder.uri))
        // The folder, and a file inside it, are in the form BookAccess.ask checks for.
        val book = io.scan(folder, listOf("epub")).single()
        assertTrue(book.uri.startsWith("content:") && book.uri.contains("/tree/"), book.uri)
        assertEquals("Files/Series- 100%", folderName(book.uri))
        assertEquals(listOf("tree", "Files/Series- 100%", "document", "Files/Series- 100%/Book 1.epub"), Uri.parse(book.uri).pathSegments.drop(2))
        assertEquals("Book 1.epub", Uri.parse(book.uri).lastPathSegment!!.substringAfterLast('/'))
        assertEquals(listOf(true), io.canRead(listOf(book.uri)).toList())
        // An address read back names the same pick and path.
        val parts = assertNotNull(BookmarkCodec.parse(book.uri))
        assertEquals(listOf("Book 1.epub"), parts.path)
        assertEquals(book.uri, parts.uri())
    }

    @Test fun aPickedFileReadsAsADocumentUriWithNoTree() {
        val file = Scratch.write(File(Scratch.dir(), "One Book.epub"), "ONE")
        val pickers = FakePickers().also { it.files = listOf(NSURL.fileURLWithPath(file.getPath())) }
        val io = files(pickers)
        var got: List<FileRef> = emptyList()
        io.pickFiles(false, listOf("*/*")) { got = it }
        val ref = got.single()
        assertTrue(ref.uri.startsWith("content:"), ref.uri)
        assertTrue(!ref.uri.contains("/tree/"))
        assertEquals(listOf("document", "One Book.epub"), Uri.parse(ref.uri).pathSegments.drop(2))
        assertEquals("", folderName(ref.uri))
    }

    @Test fun aBookWhoseFileIsGoneIsLostAsOnAndroid() {
        // BookAccess.lost: a content: address that canRead answers false for.
        val dir = Scratch.dir()
        val loose = Scratch.write(File(dir, "loose.epub"), "L")
        val inside = Scratch.write(File(dir, "Shelf/inside.epub"), "I")
        val pickers = FakePickers().also { it.files = listOf(NSURL.fileURLWithPath(loose.getPath())) }
        val io = files(pickers)
        var got: List<FileRef> = emptyList()
        io.pickFiles(false, listOf("*/*")) { got = it }
        val pickedFile = got.single().uri
        val folder = pickFolder(io, pickers, File(dir, "Shelf"))
        val pickedInside = io.scan(folder, listOf("epub")).single().uri
        for (uri in listOf(pickedFile, pickedInside)) {
            assertTrue(uri.startsWith("content:"))
            assertEquals(listOf(true), io.canRead(listOf(uri)).toList(), uri)
        }
        NSFileManager.defaultManager.removeItemAtPath(loose.getPath(), null)
        NSFileManager.defaultManager.removeItemAtPath(inside.getPath(), null)
        for (uri in listOf(pickedFile, pickedInside)) assertEquals(listOf(false), io.canRead(listOf(uri)).toList(), uri)
    }

    @Test fun theOlderBookmarkAddressesStillResolve() {
        val dir = Scratch.dir()
        val file = Scratch.write(File(dir, "old.epub"), "OLD")
        val pickers = FakePickers().also { it.files = listOf(NSURL.fileURLWithPath(file.getPath())) }
        val io = files(pickers)
        var got: List<FileRef> = emptyList()
        io.pickFiles(false, listOf("*/*")) { got = it }
        val key = assertNotNull(BookmarkCodec.parse(got.single().uri)).key
        val old = BookmarkCodec.PREFIX + key
        assertEquals(listOf(true), io.canRead(listOf(old)).toList())
        assertEquals(file.getName(), File(assertNotNull(io.pathOf(old))).getName())
        // And a file in an older folder address.
        val folder = pickFolder(io, pickers, dir)
        val folderKey = assertNotNull(BookmarkCodec.parse(folder.uri)).key
        val oldChild = BookmarkCodec.PREFIX + folderKey + "/old.epub"
        assertEquals(listOf(true), io.canRead(listOf(oldChild)).toList())
        assertEquals("old.epub", File(assertNotNull(io.pathOf(oldChild))).getName())
        assertEquals(oldChild, assertNotNull(BookmarkCodec.parse(oldChild)).uri())
        // A scan of an older folder address writes older addresses for its files.
        val scanned = io.scan(FolderRef("1", BookmarkCodec.PREFIX + folderKey, "x"), listOf("epub"))
        assertTrue(scanned.all { it.uri.startsWith("bookmark:") })
    }

    @Test fun addressesWithOddNamesRoundTrip() {
        val data = byteArrayOf(1, 2, 3, -4, 5)
        val tree = BookmarkCodec.address(data, "Files/a b/ü%/x?y#z", true)
        val parts = assertNotNull(BookmarkCodec.parse(tree))
        assertEquals("Files/a b/ü%/x?y#z", parts.label)
        assertTrue(parts.tree && parts.isRoot)
        val child = assertNotNull(BookmarkCodec.child(tree, listOf("s p", "é#.epub")))
        assertEquals(listOf("s p", "é#.epub"), assertNotNull(BookmarkCodec.parse(child)).path)
        assertEquals(listOf(1, 2, 3, -4, 5), BookmarkCodec.decode(parts.key)!!.map { it.toInt() })
        assertEquals(null, BookmarkCodec.parse("content://io.github.sadsnake1.libri.files/tree/x"))
        assertEquals(null, BookmarkCodec.parse("content://com.android.providers/b/abc/tree/x"))
    }

    /** A folder address made on another device: a bookmark this one cannot resolve, under the same display name. */
    private fun elsewhere(name: String, vararg path: String): String {
        val folder = "content://org.example.libri.files/b/${BookmarkCodec.encode(byteArrayOf(1, 2, 3, 4))}/tree/Files%2F$name"
        return if (path.isEmpty()) folder else assertNotNull(BookmarkCodec.child(folder, path.toList()))
    }

    /** A library brought from another device reads again once its folder is picked here, as on Android once access is given. */
    @Test fun aRestoredLibraryReadsOnceItsFolderIsPickedHere() {
        val dir = File(Scratch.dir(), "Calibre-Kindle")
        val book = Scratch.write(File(File(dir, "Author"), "a.epub"), "ONE")
        val pickers = FakePickers()
        val io = files(pickers)
        val old = elsewhere("Calibre-Kindle", "Author", "a.epub")
        assertEquals(listOf(false), io.canRead(listOf(old)).toList())
        pickFolder(io, pickers, dir)
        assertEquals(listOf(true), io.canRead(listOf(old)).toList())
        val path = assertNotNull(io.pathOf(old))
        assertTrue(path.endsWith("/Calibre-Kindle/Author/a.epub") && book.exists(), path)
    }

    /** Two folders held under the same name: which one an old address meant cannot be told, so it stays unread. */
    @Test fun twoHeldFoldersOfOneNameLeaveTheOldAddressUnread() {
        val pickers = FakePickers()
        val io = files(pickers)
        for (place in listOf("one", "two")) {
            val dir = File(File(Scratch.dir(), place), "Books")
            Scratch.write(File(dir, "a.epub"), place)
            pickFolder(io, pickers, dir)
        }
        assertEquals(listOf(false), io.canRead(listOf(elsewhere("Books", "a.epub"))).toList())
    }

    /** The folder asked for again comes back under its old address: the library sees the folder it knows, not a new one. */
    @Test fun theFolderAskedForAgainKeepsItsAddress() {
        val dir = File(Scratch.dir(), "Calibre-Kindle")
        Scratch.write(File(dir, "a.epub"), "ONE")
        val pickers = FakePickers()
        val io = files(pickers)
        val old = elsewhere("Calibre-Kindle")
        pickers.folder = NSURL.fileURLWithPath(dir.getPath())
        var got: FolderRef? = null
        io.pickFolder(old) { got = it }
        assertEquals(old, assertNotNull(got).uri)
        assertEquals(listOf(true), io.canRead(listOf(assertNotNull(BookmarkCodec.child(old, listOf("a.epub"))))).toList())

        // Here, the same folder picked again keeps its address and holds one grant; another folder of the same name does not.
        val first = pickFolder(io, pickers, dir)
        val held = io.keptGrants()
        pickers.folder = NSURL.fileURLWithPath(dir.getPath())
        io.pickFolder(first.uri) { got = it }
        assertEquals(first.uri, assertNotNull(got).uri)
        assertEquals(held, io.keptGrants())
        val other = File(File(Scratch.dir(), "elsewhere"), "Calibre-Kindle").also { Scratch.write(File(it, "b.epub"), "TWO") }
        pickers.folder = NSURL.fileURLWithPath(other.getPath())
        io.pickFolder(first.uri) { got = it }
        assertTrue(assertNotNull(got).uri != first.uri)
    }

    /** An address a build under another bundle id made (or its backup holds) is read, and its files keep its authority. */
    @Test fun anotherBuildsAddressesReadAndKeepTheirAuthority() {
        val key = BookmarkCodec.encode(byteArrayOf(9, 8, 7))
        val folder = "content://org.example.libri.files/b/$key/tree/Books"
        val parts = assertNotNull(BookmarkCodec.parse(folder))
        assertEquals("org.example.libri.files", parts.authority)
        assertEquals(folder, parts.uri())
        val child = assertNotNull(BookmarkCodec.child(folder, listOf("a.epub")))
        assertEquals("content://org.example.libri.files/b/$key/tree/Books/document/Books%2Fa.epub", child)
        assertEquals(listOf("a.epub"), assertNotNull(BookmarkCodec.parse(child)).path)
        // A pick made now has this build's authority.
        assertTrue(BookmarkCodec.address(byteArrayOf(1), "x", false).startsWith("content://${BookmarkCodec.AUTHORITY}/"))
    }
}
