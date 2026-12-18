@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package libri.ios

import java.io.File
import libri.core.platform.FileRef
import libri.core.platform.FolderRef
import libri.core.port.ByteBuffers
import libri.core.util.Hash
import libri.ios.platform.BookmarkCodec
import libri.ios.platform.BookmarkStore
import libri.ios.platform.Bookmarks
import libri.ios.platform.FileThreads
import libri.ios.platform.IosFiles
import libri.ios.platform.Pickers
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A scratch folder per test, removed after: shared by the Files, Pdf and Decode tests. */
internal object Scratch {
    private val made = ArrayList<String>()

    fun dir(): File {
        val path = NSTemporaryDirectory().trimEnd('/') + "/libri-f3-" + NSUUID().UUIDString
        NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)
        made.add(path)
        return File(path)
    }

    fun write(file: File, text: String): File {
        file.getParentFile().mkdirs()
        file.writeBytes(text.encodeToByteArray())
        return file
    }

    fun cleanUp() {
        for (p in made) NSFileManager.defaultManager.removeItemAtPath(p, null)
        made.clear()
    }
}

/** Pickers that answer with what the test says, and note what they were asked. */
internal class FakePickers : Pickers {
    var files: List<NSURL> = emptyList()
    var folder: NSURL? = null
    var startedAt: NSURL? = null
    var asked: List<String> = emptyList()
    var exportOk = true
    var exported: NSURL? = null
    var exportedBytes: ByteArray? = null
    var shared: List<NSURL> = emptyList()

    override fun openFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<NSURL>) -> Unit) { asked = mimeTypes; done(files) }
    override fun openFolder(startAt: NSURL?, done: (NSURL?) -> Unit) { startedAt = startAt; done(folder) }
    override fun export(file: NSURL, done: (Boolean) -> Unit) {
        exported = file
        exportedBytes = file.path?.let { File(it).readBytes() }
        done(exportOk)
    }
    override fun share(files: List<NSURL>) { shared = files }
}

/** Both threads run the task in place: the test is single threaded. */
internal object InPlace : FileThreads {
    override fun main(task: () -> Unit) = task()
    override fun background(task: () -> Unit) = task()
}

class FilesTest {
    @AfterTest fun clean() = Scratch.cleanUp()

    private fun files(pickers: FakePickers = FakePickers(), support: File = Scratch.dir(), caches: File = Scratch.dir(), root: File = Scratch.dir()): IosFiles =
        IosFiles(support, caches, root, InPlace, Bookmarks(BookmarkStore(File(support, "bookmarks.txt"))), pickers)

    private fun read(files: IosFiles, uri: String): String {
        val channel = assertNotNull(files.open(uri), "open $uri")
        try {
            val buffer = ByteBuffers.allocate(channel.size().toInt())
            assertEquals(buffer.remaining(), channel.read(buffer, 0))
            return buffer.array().decodeToString()
        } finally {
            channel.close()
        }
    }

    // ---- Bookmarks ----

    @Test fun bookmarkRoundTripOnATempFile() {
        val dir = Scratch.dir()
        val file = Scratch.write(File(dir, "Book One.epub"), "epub bytes")
        val store = File(dir, "grants.txt")
        val bookmarks = Bookmarks(BookmarkStore(store))
        val uri = assertNotNull(bookmarks.keep(NSURL.fileURLWithPath(file.getPath())))
        assertTrue(uri.startsWith("content://io.github.sadsnake1.libri.files/b/"), uri)
        assertTrue(BookmarkCodec.parse(uri)!!.isRoot)
        assertEquals(1, bookmarks.kept())
        // The bookmark names the same file again.
        val back = assertNotNull(bookmarks.resolve(uri))
        assertEquals("Book One.epub", back.lastPathComponent)
        assertTrue(File(back.path!!).exists())
        // A file under a bookmarked folder is the folder's bookmark and its path.
        val folderUri = assertNotNull(bookmarks.keep(NSURL.fileURLWithPath(dir.getPath())))
        val childUri = assertNotNull(BookmarkCodec.child(folderUri, listOf("Book One.epub")))
        assertEquals(file.getName(), File(bookmarks.resolve(childUri)!!.path!!).getName())
        assertEquals(2, bookmarks.kept())
        // The grants outlive the object that made them.
        assertEquals(2, Bookmarks(BookmarkStore(store)).kept())
        assertTrue(Bookmarks(BookmarkStore(store)).isKept(uri))
        bookmarks.forget(uri)
        assertEquals(1, bookmarks.kept())
        assertEquals(1, Bookmarks(BookmarkStore(store)).kept())
        // A name that is not a bookmark resolves to nothing.
        assertNull(bookmarks.resolve("content://x/y"))
        assertNull(bookmarks.resolve("bookmark:!!not base64!!"))
    }

    @Test fun addressesKeepTheirPathsWhateverTheirNames() {
        val uri = BookmarkCodec.PREFIX + "abc_-" 
        val child = BookmarkCodec.child(uri, listOf("Séries 100%", "a b/c.epub".replace('/', '_')))!!
        val parts = BookmarkCodec.parse(child)!!
        assertEquals("abc_-", parts.key)
        assertEquals(listOf("Séries 100%", "a b_c.epub"), parts.path)
        assertEquals(child, parts.uri())
        assertNull(BookmarkCodec.parse("content://x"))
        assertNull(BookmarkCodec.parse("bookmark:"))
        val bytes = byteArrayOf(0, 1, 2, -1, -128, 127, 33)
        assertEquals(bytes.toList(), BookmarkCodec.decode(BookmarkCodec.encode(bytes))!!.toList())
    }

    // ---- Picking ----

    @Test fun pickedFilesAreKeptAndDescribed() {
        val dir = Scratch.dir()
        val one = Scratch.write(File(dir, "a.epub"), "12345")
        val two = Scratch.write(File(dir, "b.pdf"), "123")
        val pickers = FakePickers().also { it.files = listOf(NSURL.fileURLWithPath(one.getPath()), NSURL.fileURLWithPath(two.getPath())) }
        val io = files(pickers)
        var got: List<FileRef>? = null
        io.pickFiles(true, listOf("application/epub+zip", "*/*")) { got = it }
        assertEquals(listOf("application/epub+zip", "*/*"), pickers.asked)
        val refs = assertNotNull(got)
        assertEquals(listOf("a.epub", "b.pdf"), refs.map { it.name })
        assertEquals(listOf(5L, 3L), refs.map { it.size })
        assertEquals(listOf("application/epub+zip", "application/pdf"), refs.map { it.mime })
        assertTrue(refs.all { it.id == Hash.of(it.uri) && it.uri.contains("/document/") && it.modified > 0 })
        assertEquals(2, io.keptGrants())
        assertEquals("12345", read(io, refs[0].uri))
        assertEquals(listOf(true, true), io.canRead(refs.map { it.uri }).toList())
        // Letting go of a file drops its grant, not the file.
        io.forget(refs[0].uri)
        assertEquals(1, io.keptGrants())
        assertTrue(one.exists())
    }

    @Test fun aCanceledPickAnswersEmptyAndNull() {
        val io = files()
        var got: List<FileRef>? = null
        io.pickFiles(false, listOf("*/*")) { got = it }
        assertEquals(emptyList(), got)
        var folder: FolderRef? = FolderRef("x", "y", "z")
        io.pickFolder { folder = it }
        assertNull(folder)
    }

    // ---- Scanning ----

    private fun tree(): Pair<File, FolderRef> {
        val root = Scratch.dir()
        Scratch.write(File(root, "a.epub"), "AAA")
        Scratch.write(File(root, "Series/Book 1.epub"), "BOOK1")
        Scratch.write(File(root, "Series/notes.txt"), "note")
        Scratch.write(File(root, "Series/deep/Z.PDF"), "ZZZZ")
        Scratch.write(File(root, ".hidden/x.epub"), "x")
        Scratch.write(File(root, ".dot.epub"), "x")
        Scratch.write(File(root, "k.sdr/y.epub"), "y")
        return root to FolderRef("", "", "")
    }

    private fun pick(io: IosFiles, pickers: FakePickers, dir: File): FolderRef {
        pickers.folder = NSURL.fileURLWithPath(dir.getPath())
        var got: FolderRef? = null
        io.pickFolder { got = it }
        return assertNotNull(got)
    }

    @Test fun scanOfATempTreeFindsTheWantedExtensionsWithRelativePaths() {
        val (root, _) = tree()
        val pickers = FakePickers()
        val io = files(pickers)
        val folder = pick(io, pickers, root)
        assertEquals(root.getName(), folder.name)
        assertEquals(Hash.of(folder.uri), folder.id)
        val found = io.scan(folder, listOf("epub", "PDF"))
        // Hidden entries and .sdr folders are passed over; a name's case does not matter.
        assertEquals(listOf("Series/Book 1.epub", "Series/deep/Z.PDF", "a.epub"), found.map { it.path!! }.sorted())
        val book = found.first { it.name == "Book 1.epub" }
        assertEquals(5L, book.size)
        assertEquals("application/epub+zip", book.mime)
        assertEquals(Hash.of(book.uri), book.id)
        assertTrue(book.uri.contains("/document/"), book.uri)
        assertEquals("BOOK1", read(io, book.uri))
        assertEquals(listOf(true), io.canRead(listOf(book.uri)).toList())
        assertEquals(listOf(true), io.canRead(listOf(folder.uri)).toList())
        // No extensions asked: everything not hidden.
        assertEquals(4, io.scan(folder, emptyList()).size)
    }

    @Test fun scanOfAFolderThatIsGoneThrowsRatherThanAnswerEmpty() {
        val (root, _) = tree()
        val pickers = FakePickers()
        val io = files(pickers)
        val folder = pick(io, pickers, root)
        NSFileManager.defaultManager.removeItemAtPath(root.getPath(), null)
        assertFailsWith<java.io.IOException> { io.scan(folder, listOf("epub")) }
        assertFailsWith<java.io.IOException> { io.scan(FolderRef("1", "content://x/y", "y"), listOf("epub")) }
        assertEquals(listOf(false), io.canRead(listOf(folder.uri)).toList())
    }

    @Test fun openAndCanReadOnOtherAddresses() {
        val support = Scratch.dir()
        val root = Scratch.dir()
        val io = files(support = support, root = root)
        val covers = io.appFolder("covers")
        Scratch.write(File(covers, "c.jpg"), "JPG")
        assertEquals("JPG", read(io, "app://covers/c.jpg"))
        // An old Android-style path is looked for under `root` too.
        Scratch.write(File(root, "old/o.txt"), "OLD")
        assertEquals("OLD", read(io, "app://old/o.txt"))
        assertNull(io.open("app://../x"))
        assertNull(io.open("app://covers/missing.jpg"))
        assertNull(io.open("content://x/y"))
        assertEquals("JPG", read(io, "file://" + File(covers, "c.jpg").getPath()))
        assertEquals("JPG", read(io, File(covers, "c.jpg").getPath()))
        assertEquals(listOf(true, false, false, true), io.canRead(listOf("app://covers/c.jpg", "app://covers/nope", "content://a/b", File(covers, "c.jpg").getPath())).toList())
        // Only files Libri keeps itself are deleted by it; a bare path is not one.
        assertFalse(io.delete(File(covers, "c.jpg").getPath()))
        assertTrue(File(covers, "c.jpg").exists())
        assertTrue(io.delete("app://covers/c.jpg"))
        assertFalse(File(covers, "c.jpg").exists())
        assertTrue(io.delete("app://covers/c.jpg"), "gone already is gone")
    }

    @Test fun appFoldersAreInApplicationSupportAndTheShareFolderInTheCaches() {
        val support = Scratch.dir()
        val caches = Scratch.dir()
        val io = files(support = support, caches = caches)
        assertEquals(File(support, "backup").getPath(), io.appFolder("backup").getPath())
        assertEquals(File(caches, "share").getPath(), io.appFolder("share").getPath())
        assertTrue(File(support, "backup").isDirectory())
        for (bad in listOf("", ".", "..", "a/b", "a\\b")) assertFailsWith<IllegalArgumentException>(bad) { io.appFolder(bad) }
    }

    // ---- Writing and listing in a picked folder ----

    @Test fun writeIntoFolderReplacesWholeAndListInSeesIt() {
        val root = Scratch.dir()
        val pickers = FakePickers()
        val io = files(pickers)
        val folder = pick(io, pickers, root)
        val source = Scratch.write(File(Scratch.dir(), "src.json"), "first")
        assertTrue(io.writeIntoFolder(folder, source, "library.json", "application/json"))
        assertEquals("first", File(root, "library.json").readBytes().decodeToString())
        Scratch.write(source, "second")
        assertTrue(io.writeIntoFolder(folder, source, "library.json", "application/json"))
        assertEquals("second", File(root, "library.json").readBytes().decodeToString())
        // Into a subfolder, made when missing; no "(saving)" copy is left behind.
        assertTrue(io.writeIntoFolder(folder, source, "b.json", "application/json", sub = "Backups"))
        assertEquals(listOf("b.json"), File(root, "Backups").list()!!.toList())
        assertEquals(listOf("library.json"), root.list()!!.filter { it.endsWith(".json") })
        val top = io.listIn(folder, "", listOf("json"))
        assertEquals(listOf("library.json"), top.map { it.name })
        assertEquals(listOf("library.json"), top.map { it.path })
        assertEquals("second", read(io, top[0].uri))
        val sub = io.listIn(folder, "Backups", emptyList())
        assertEquals(listOf("Backups/b.json"), sub.map { it.path })
        assertEquals(emptyList(), io.listIn(folder, "Nope", emptyList()).map { it.name })
        // A subfolder that leads out of the folder is refused.
        assertFalse(io.writeIntoFolder(folder, source, "x.json", "application/json", sub = "../out"))
        // A source that is not there writes nothing, and the good file stays.
        assertFalse(io.writeIntoFolder(folder, File(root, "no-such-source"), "library.json", "application/json"))
        assertEquals("second", File(root, "library.json").readBytes().decodeToString())
    }

    // ---- Sheets ----

    @Test fun saveAsExportsACopyUnderTheNameAsked() {
        val pickers = FakePickers()
        val io = files(pickers)
        val source = Scratch.write(File(Scratch.dir(), "internal-name.tmp"), "export me")
        var ok: Boolean? = null
        io.saveAs(source, "Library.json", "application/json") { ok = it }
        assertEquals(true, ok)
        assertEquals("Library.json", pickers.exported!!.lastPathComponent)
        assertEquals("export me", pickers.exportedBytes!!.decodeToString())
        // The staged copy is gone once the sheet answers; the source is not touched.
        assertFalse(File(pickers.exported!!.path!!).exists())
        assertTrue(source.exists())
        pickers.exportOk = false
        io.saveAs(source, "Library.json", "application/json") { ok = it }
        assertEquals(false, ok)
    }

    @Test fun shareHandsFileUrlsToTheSheet() {
        val pickers = FakePickers()
        val io = files(pickers)
        val a = Scratch.write(File(Scratch.dir(), "a.png"), "a")
        io.share(listOf(a), "image/png")
        assertEquals(listOf(a.getPath()), pickers.shared.map { it.path })
        io.share(emptyList(), "image/png")
        assertEquals(1, pickers.shared.size)
    }

    @Test fun theAndroidNamedClassTakesTheAppsConstructorAndAddsDescriptors() {
        val root = Scratch.dir()
        val context = android.content.DroidContext()
        val files = libri.app.platform.AndroidFiles(context, libri.app.shell.Threads(), { null }, root)
        val covers = files.appFolder("covers")
        assertTrue(covers.isDirectory())
        assertTrue(covers.getPath().contains("/libri/covers"), covers.getPath())
        Scratch.write(File(covers, "d.bin"), "descriptor")
        val fd = assertNotNull(files.descriptor("app://covers/d.bin"))
        assertEquals("descriptor", libri.ios.platform.readAll(fd).decodeToString())
        assertEquals(10L, fd.statSize)
        fd.close()
        assertNull(files.descriptor("app://covers/none.bin"))
        // The share folder is in the caches, the same one ShareProvider names.
        assertEquals(libri.app.platform.ShareProvider.folder(context).getPath(), files.appFolder("share").getPath())
        val uri = libri.app.platform.ShareProvider.uriFor(context, "board.jpg")
        assertEquals("file", uri.scheme)
        assertEquals(File(libri.app.platform.ShareProvider.folder(context), "board.jpg").getPath(), uri.path)
        assertEquals("board.jpg", uri.lastPathSegment)
        files.delete("app://covers/d.bin")
    }

    @Test fun anOpenInHandOverGetsAGrant() {
        val file = Scratch.write(File(Scratch.dir(), "sent.epub"), "SENT")
        val io = files()
        val ref = assertNotNull(io.fromIntent("file://" + file.getPath()))
        assertEquals("sent.epub", ref.name)
        assertTrue(ref.uri.startsWith("content:"))
        assertEquals("SENT", read(io, ref.uri))
        assertEquals(1, io.keptGrants())
        assertNull(io.fromIntent("file:///no/such/file.epub"))
    }

    @Test fun anOpenInUrlIsKeptAsABookmarkAddressThatOpensTheFile() {
        val file = Scratch.write(File(Scratch.dir(), "inplace.epub"), "INPLACE")
        val io = files()
        val address = io.openInAddress(NSURL.fileURLWithPath(file.getPath()))
        assertTrue(address.startsWith("content://io.github.sadsnake1.libri.files/b/"), address)
        assertTrue(assertNotNull(BookmarkCodec.parse(address)).isRoot)
        assertEquals(file.getName(), File(assertNotNull(io.pathOf(address))).getName())
        // fromIntent takes that address as it is, on any thread, and describes the file.
        val ref = assertNotNull(io.fromIntent(address))
        assertEquals(address, ref.uri)
        assertEquals("inplace.epub", ref.name)
        assertEquals("INPLACE", read(io, ref.uri))
    }

    @Test fun deletingAPickedFolderRootThrowsAndKeepsTheFolder() {
        val (root, _) = tree()
        val pickers = FakePickers()
        val io = files(pickers)
        val folder = pick(io, pickers, root)
        assertFailsWith<java.io.IOException> { io.delete(folder.uri) }
        assertTrue(File(root, "a.epub").exists())
        // A file inside it is still deletable.
        val inside = assertNotNull(BookmarkCodec.child(folder.uri, listOf("a.epub")))
        assertTrue(io.delete(inside))
        assertFalse(File(root, "a.epub").exists())
        // The older folder form is refused too.
        val old = BookmarkCodec.PREFIX + assertNotNull(BookmarkCodec.parse(folder.uri)).key
        assertFailsWith<java.io.IOException> { io.delete(old) }
        assertTrue(File(root, "Series").exists())
    }

    @Test fun dotDotSegmentsAreNotAddresses() {
        val key = BookmarkCodec.encode(byteArrayOf(1, 2, 3))
        assertNull(BookmarkCodec.parse(BookmarkCodec.PREFIX + key + "/a/../b"))
        assertNull(BookmarkCodec.parse(BookmarkCodec.PREFIX + key + "/%2E%2E/b"))
        val tree = BookmarkCodec.address(byteArrayOf(1, 2, 3), "Files/x", true)
        assertNull(BookmarkCodec.parse(BookmarkCodec.Parts(key, listOf("a", ".."), "Files/x", true).uri()))
        assertNotNull(BookmarkCodec.parse(BookmarkCodec.Parts(key, listOf("a", "b"), "Files/x", true).uri()))
        assertNull(BookmarkCodec.child(tree, listOf(".."))?.let { BookmarkCodec.parse(it) })
        // listIn will not climb out of the folder either.
        val (root, _) = tree()
        val pickers = FakePickers()
        val io = files(pickers)
        val folder = pick(io, pickers, root)
        assertEquals(listOf("a.epub"), io.listIn(folder, "", listOf("epub")).map { it.name }.filter { !it.startsWith(".") })
        assertEquals(emptyList(), io.listIn(folder, "Series/../..", listOf("epub")))
        assertEquals(emptyList(), io.listIn(folder, "..", listOf()))
    }

    @Test fun aSecondPickerCancelsTheFirstOnesCallback() {
        val slot = libri.ios.platform.PickerSlot()
        val got = ArrayList<String>()
        var dismissed = 0
        lateinit var first: libri.ios.platform.PickerAnswer
        first = libri.ios.platform.PickerAnswer { urls -> slot.release(first); got.add("first:${urls.size}") }
        slot.hold(first) { dismissed++ }
        slot.cancelCurrent()
        assertEquals(listOf("first:0"), got)
        assertEquals(1, dismissed)
        // Answered once: a late answer from the taken-down picker does nothing.
        first.documentPickerWasCancelled(platform.UIKit.UIDocumentPickerViewController(forOpeningContentTypes = listOf(platform.UniformTypeIdentifiers.UTTypeItem!!)))
        assertEquals(listOf("first:0"), got)
        // Nothing up: nothing to cancel.
        slot.cancelCurrent()
        assertEquals(1, got.size)
        // A picker that answered for itself is no longer held.
        lateinit var second: libri.ios.platform.PickerAnswer
        second = libri.ios.platform.PickerAnswer { urls -> slot.release(second); got.add("second:${urls.size}") }
        slot.hold(second) { dismissed++ }
        second.cancel()
        slot.cancelCurrent()
        assertEquals(listOf("first:0", "second:0"), got)
        assertEquals(1, dismissed)
    }
}
