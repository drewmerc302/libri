package libri.core

import libri.core.library.BACKUP_FOLDER
import libri.core.library.FOLDER_BACKUPS_KEPT
import libri.core.library.FOLDER_BACKUP_RETRY_MS
import libri.core.library.FOLDER_BACKUP_EVERY_MS
import libri.core.library.FOLDER_BACKUP_NAME
import libri.core.library.findFolderBackup
import libri.core.library.folderBackupName
import libri.core.library.folderBackupWritten
import libri.core.library.importLibrary
import libri.core.library.writeFolderBackup
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.platform.MemoryStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.channels.FileChannel
import libri.core.port.Calendar
import libri.core.port.TimeZone
import java.util.concurrent.ConcurrentHashMap

/*
 * test/folder-backup.test.ts. The clock's zone is passed in (UTC here) where the old tests took the machine's. The old
 * "phone without the write (a browser)" case is a phone whose write throws: natively every phone has the call.
 */

private val UTC: TimeZone = TimeZone.getTimeZone("UTC")

/** A time on a day, as `new Date(y, m, d, h, min)` wrote it (the month from 0), in UTC. */
private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
    Calendar.getInstance(UTC).apply { clear(); set(year, month, day, hour, minute) }.timeInMillis

private val folder = FolderRef("f", "content://tree/books", "Books")

/** Files that keep what is written into folders, by folder and name; `spoil` cuts a written file short. */
private class FolderFiles(private val root: File, private val writable: Boolean = true, private val spoil: Boolean = false, private val throws: Boolean = false) : Files {
    val inFolders: MutableMap<String, ByteArray> = ConcurrentHashMap()

    override fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit) = done(emptyList())
    override fun pickFolder(startAt: String?, done: (FolderRef?) -> Unit) = done(null)
    override fun scan(folder: FolderRef, extensions: List<String>): List<FileRef> =
        inFolders.keys.filter { it.startsWith(folder.uri) }.map { FileRef(it, it, it.substringAfterLast('/'), 1, "application/json", 5) }
    override fun open(uri: String): FileChannel? = inFolders[uri]?.let { BytesChannel(it, ArrayList()) }
    override fun canRead(uris: List<String>): BooleanArray = BooleanArray(uris.size) { uris[it] in inFolders }
    override fun forget(uri: String) {}
    override fun delete(uri: String): Boolean = inFolders.remove(uri) != null
    override fun appFolder(kind: String): File = File(root, kind).also { it.mkdirs() }
    override fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit) = done(false)
    override fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String): Boolean {
        if (throws) throw UnsupportedOperationException("no folders here")
        if (!writable || !source.isFile) return false
        val data = source.readBytes()
        inFolders[place(folder, sub) + name] = if (spoil) data.copyOf(20) else data
        return true
    }
    override fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef> {
        val start = place(folder, sub)
        return inFolders.keys.filter { it.startsWith(start) && '/' !in it.substring(start.length) }.map { FileRef(it, it, it.substringAfterLast('/'), 1, "application/json", 5) }
    }
    private fun place(folder: FolderRef, sub: String) = if (sub.isEmpty()) "${folder.uri}/" else "${folder.uri}/$sub/"
    override fun share(files: List<File>, mime: String) {}

    fun names(): List<String> = inFolders.keys.map { it.substringAfterLast('/') }.sorted()
}

/** A library with one book and a highlight. */
private fun library(title: String = "The Iliad"): MemoryStorage {
    val storage = MemoryStorage()
    storage.put("books", "b", mapOf("id" to "b", "title" to title))
    storage.put("highlights", "b:1", mapOf("cfi" to "x", "text" to "Sing, goddess", "color" to "yellow"))
    return storage
}

class FolderBackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun files(writable: Boolean = true, spoil: Boolean = false, throws: Boolean = false) = FolderFiles(tmp.newFolder(), writable, spoil, throws)

    @Test fun writesADatedLibraryFileIntoTheFolderNotAgainWithinSixHoursAndBringsItBackOnAFreshInstall() {
        val storage = library()
        val files = files()
        val then = at(2026, 10, 21, 18, 30)
        assertTrue(writeFolderBackup(files, storage, listOf(folder), then, zone = UTC))
        assertEquals("Libri backup 2026-11-21 1830.json", folderBackupName(then, UTC))
        assertEquals(listOf("Libri backup 2026-11-21 1830.json"), files.names())
        // Too soon: not written again; later, or forced, it is.
        assertFalse(writeFolderBackup(files, storage, listOf(folder), then + FOLDER_BACKUP_EVERY_MS - 1, zone = UTC))
        assertTrue(writeFolderBackup(files, storage, listOf(folder), then + FOLDER_BACKUP_EVERY_MS, zone = UTC))
        assertTrue(writeFolderBackup(files, storage, listOf(folder), then + FOLDER_BACKUP_EVERY_MS + 60_000, force = true, zone = UTC))
        // A fresh install finds the newest, with when it was made, and the import brings the highlight back.
        val found = findFolderBackup(files, folder)
        assertEquals(then + FOLDER_BACKUP_EVERY_MS + 60_000, found?.savedAt)
        val fresh = MemoryStorage()
        if (found != null) importLibrary(fresh, files, found.bytes)
        assertEquals("Sing, goddess", (fresh.get("highlights", "b:1") as Map<*, *>)["text"])
    }

    @Test fun keepsThisInstallsNewestFourAndNeverDeletesOrWritesOverAnotherInstallsBackups() {
        val files = files()
        // An earlier install's backups: the old single name and one of its own.
        val before = library("Before")
        assertTrue(writeFolderBackup(files, before, listOf(folder), at(2026, 10, 1, 9), zone = UTC))
        files.inFolders["${folder.uri}/$FOLDER_BACKUP_NAME"] = files.inFolders["${folder.uri}/$BACKUP_FOLDER/Libri backup 2026-11-01 0900.json"] ?: ByteArray(0)
        // A reinstall writes six times: each a new file, its own newest four kept; the earlier install's two left alone.
        val now = library("After")
        assertFalse(folderBackupWritten(now))
        for (i in 0 until 6) assertTrue(writeFolderBackup(files, now, listOf(folder), at(2026, 10, 21, 8 + i), force = true, zone = UTC))
        assertTrue(folderBackupWritten(now))
        assertEquals(
            listOf(
                FOLDER_BACKUP_NAME,
                "Libri backup 2026-11-01 0900.json",
                "Libri backup 2026-11-21 1000.json",
                "Libri backup 2026-11-21 1100.json",
                "Libri backup 2026-11-21 1200.json",
                "Libri backup 2026-11-21 1300.json",
            ).sorted(),
            files.names(),
        )
        assertEquals(4, FOLDER_BACKUPS_KEPT)
        assertTrue(String(files.inFolders.getValue("${folder.uri}/$FOLDER_BACKUP_NAME"), Charsets.UTF_8).contains("Before"))
    }

    @Test fun aBackupDatedAheadByAClockThatRanAheadDoesNotBlockTheNext() {
        // The phone's clock set ten days ahead, a backup written, the clock put right: the next must not wait until the
        // ten days have passed.
        val storage = library()
        val files = files()
        val now = at(2026, 10, 21, 18, 30)
        assertTrue(writeFolderBackup(files, storage, listOf(folder), now + 10 * 86_400_000L, zone = UTC))
        assertTrue(writeFolderBackup(files, storage, listOf(folder), now, zone = UTC))
    }

    @Test fun anOlderVersionsOwnBackupIsKnownByItsNameInTheZoneItWasNamedIn() {
        // An install from before the own names were kept knows its last backup by the name of when it was written.
        // That name is made in the zone the backup was named in, not the phone's default, or its own would be taken
        // for another install's and kept.
        val zone = TimeZone.getTimeZone("Pacific/Kiritimati")
        val storage = library()
        val then = at(2026, 10, 21, 18, 30)
        storage.put("settings", "folderBackupAt", then)
        // Its backup, where older versions put them: at the folder's top.
        val made = files()
        assertTrue(writeFolderBackup(made, library(), listOf(folder), then, zone = zone))
        val files = files()
        files.inFolders["${folder.uri}/${folderBackupName(then, zone)}"] = made.inFolders.values.first()
        assertTrue(writeFolderBackup(files, storage, listOf(folder), then + FOLDER_BACKUP_EVERY_MS, zone = zone))
        assertEquals(listOf(folderBackupName(then + FOLDER_BACKUP_EVERY_MS, zone)), files.listIn(folder, BACKUP_FOLDER, listOf("json")).map { it.name })
    }

    @Test fun writesNothingForAnEmptyShelf() {
        val files = files()
        val empty = MemoryStorage()
        empty.put("highlights", "b:1", mapOf("cfi" to "x", "text" to "Sing, goddess", "color" to "yellow"))
        assertFalse(writeFolderBackup(files, empty, listOf(folder), 1000, zone = UTC))
        assertEquals(0, files.inFolders.size)
    }

    @Test fun removesABackupThatDoesNotReadBackWholeAndCountsItAsNotWritten() {
        val files = files(spoil = true)
        assertFalse(writeFolderBackup(files, library(), listOf(folder), 1000, zone = UTC))
        assertEquals(0, files.inFolders.size)
    }

    @Test fun findsTheOldSingleBackupAndOneLeftUnderThePassingNameWhenThereIsNoDatedOne() {
        val files = files()
        val storage = library()
        assertTrue(writeFolderBackup(files, storage, listOf(folder), 1000, zone = UTC))
        val whole = files.inFolders["${folder.uri}/$BACKUP_FOLDER/${folderBackupName(1000, UTC)}"] ?: error("not written")
        files.inFolders.clear()
        // Stopped between putting the old one aside and the new one in place: only the passing name holds it.
        files.inFolders["${folder.uri}/$FOLDER_BACKUP_NAME"] = "{\"kind\": \"libri-libr".toByteArray()
        files.inFolders["${folder.uri}/Libri backup (saving).json"] = whole
        assertEquals(1000L, findFolderBackup(files, folder)?.savedAt)
    }

    @Test fun doesNothingWithoutAFolderOrAPhoneThatCanWriteIntoOneAndIgnoresAFileThatIsNotALibrary() {
        val storage = library()
        assertFalse(writeFolderBackup(files(), storage, emptyList(), 1, zone = UTC))
        assertFalse(writeFolderBackup(files(writable = false), storage, listOf(folder), 1, zone = UTC))
        // A phone whose write fails outright.
        assertFalse(writeFolderBackup(files(throws = true), storage, listOf(folder), 1, zone = UTC))
        val files = files()
        files.inFolders["${folder.uri}/$FOLDER_BACKUP_NAME"] = "{\"hello\": 1}".toByteArray()
        assertNull(findFolderBackup(files, folder))
    }

    @Test fun keepsOutABookCoverReadFromTheBookAndKeepsACoverTheReaderChose() {
        val files = files()
        val storage = MemoryStorage()
        storage.put("books", "own", mapOf("id" to "own", "title" to "Own cover"))
        storage.put("books", "chosen", mapOf("id" to "chosen", "title" to "Chosen cover", "coverSet" to 5))
        putCover(files, "own", "cover-of-own".toByteArray())
        putCover(files, "chosen", "cover-chosen".toByteArray())
        assertTrue(writeFolderBackup(files, storage, listOf(folder), at(2026, 10, 27, 9), zone = UTC))
        val text = String(files.inFolders.values.first(), Charsets.UTF_8)
        // Covers are written as base64 pictures: the chosen one is there, the book's own is not.
        assertFalse(text.contains(java.util.Base64.getEncoder().encodeToString("cover-of-own".toByteArray())))
        assertTrue(text.contains(java.util.Base64.getEncoder().encodeToString("cover-chosen".toByteArray())))
    }

    @Test fun writesIntoTheHiddenFolderAndTakesTheOldOnesAtTheTopIntoIt() {
        // The backups go into a hidden .libri folder, not among the books and audiobooks.
        val files = files()
        val other = files()
        assertTrue(writeFolderBackup(other, library("Elsewhere"), listOf(folder), at(2026, 10, 20, 8), zone = UTC))
        val elsewhere = other.inFolders.values.first()
        files.inFolders["${folder.uri}/Libri backup 2026-11-20 0800.json"] = elsewhere
        files.inFolders["${folder.uri}/Libri backup 2026-11-20 0900 (saving).json"] = "{\"kind\": \"libri-li".toByteArray()
        files.inFolders["${folder.uri}/$FOLDER_BACKUP_NAME"] = elsewhere
        files.inFolders["${folder.uri}/notes.json"] = "{}".toByteArray()
        assertTrue(writeFolderBackup(files, library(), listOf(folder), at(2026, 10, 21, 18, 30), zone = UTC))
        assertEquals(
            "the book folder keeps only what is not this version's backup",
            listOf("${folder.uri}/$FOLDER_BACKUP_NAME", "${folder.uri}/notes.json"),
            files.inFolders.keys.filter { !it.contains("/$BACKUP_FOLDER/") }.sorted(),
        )
        assertEquals(
            listOf("Libri backup 2026-11-20 0800.json", "Libri backup 2026-11-21 1830.json"),
            files.listIn(folder, BACKUP_FOLDER, listOf("json")).map { it.name }.sorted(),
        )
        assertEquals(at(2026, 10, 21, 18, 30), findFolderBackup(files, folder)?.savedAt)
    }

    @Test fun aWriteThatFailedIsTriedAgainAnHourLaterAndWritesThatNeverReadBackAreCutToFour() {
        val storage = library()
        val then = at(2026, 10, 21, 9)
        assertFalse(writeFolderBackup(files(writable = false), storage, listOf(folder), then, zone = UTC))
        val files = files()
        assertFalse("not again at once", writeFolderBackup(files, storage, listOf(folder), then + 60_000, zone = UTC))
        // Ten written by a phone whose reading back failed: not this install's as far as it knows.
        for (i in 0 until 10) files.inFolders["${folder.uri}/$BACKUP_FOLDER/Libri backup 2026-11-20 ${(10 + i).toString().padStart(2, '0')}00.json"] = "{}".toByteArray()
        assertTrue(writeFolderBackup(files, storage, listOf(folder), then + FOLDER_BACKUP_RETRY_MS, zone = UTC))
        assertEquals(1 + FOLDER_BACKUPS_KEPT, files.listIn(folder, BACKUP_FOLDER, listOf("json")).size)
    }

}
