@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import android.content.DroidContext
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.port.ByteBuffer
import libri.core.port.File
import libri.core.port.FileChannel
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A folder of files held in memory, for the pictures beside an audiobook's files. */
private class FolderOfPictures(val pictures: Map<String, ByteArray>) : Files {
    override fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit) = error("not used")
    override fun pickFolder(startAt: String?, done: (FolderRef?) -> Unit) = error("not used")
    override fun scan(folder: FolderRef, extensions: List<String>): List<FileRef> =
        pictures.keys.map { FileRef(it, "mem://$it", it.substringAfterLast('/'), pictures.getValue(it).size.toLong(), "image/jpeg", 0, it) }
    override fun open(uri: String): FileChannel? {
        val bytes = pictures[uri.removePrefix("mem://")] ?: return null
        return object : FileChannel() {
            var at = 0
            override fun read(dst: ByteBuffer): Int {
                if (at >= bytes.size) return -1
                val n = minOf(dst.remaining(), bytes.size - at)
                for (i in 0 until n) dst.array()[dst.position() + i] = bytes[at + i]
                dst.position(dst.position() + n)
                at += n
                return n
            }
            override fun read(dst: ByteBuffer, position: Long): Int = error("not used")
            override fun write(src: ByteBuffer, position: Long): Int = error("not used")
            override fun size(): Long = bytes.size.toLong()
            override fun implCloseChannel() {}
        }
    }
    override fun canRead(uris: List<String>): BooleanArray = BooleanArray(uris.size) { true }
    override fun forget(uri: String) {}
    override fun delete(uri: String): Boolean = false
    override fun appFolder(kind: String): File = error("not used")
    override fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit) = error("not used")
    override fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String): Boolean = false
    override fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef> = emptyList()
    override fun share(files: List<File>, mime: String) = error("not used")
}

class AudioFactsTest {
    private val none = FolderOfPictures(emptyMap())
    private val facts = AudioFacts(DroidContext(), none)

    @Test fun readsTheDurationOfAFile() {
        val uri = AudioWav.write("facts-length-${uri()}.wav", 2500)
        try {
            val ms = facts.durationOf(uri)
            assertTrue(ms in 2400..2600, "duration $ms")
        } finally {
            AudioWav.delete(uri)
        }
    }

    @Test fun durationOfAFileThatIsNotThereIsMinusOne() {
        assertEquals(-1L, facts.durationOf("file:///no/such/file.mp3"))
        assertEquals(-1L, facts.durationOf("not-a-path-or-url"))
    }

    @Test fun readsTheTitleOfAFile() {
        // 100 frames of 26.1 ms: 2.61 s, behind an ID3 tag.
        val uri = AudioWav.writeMp3("facts-title-${uri()}.mp3", 100, "The Test Title", "Some Author", "Some Album")
        try {
            val meta = assertNotNull(facts.metadataOf(uri))
            assertTrue(meta.durationMs in 2400..2800, "duration ${meta.durationMs}")
            assertEquals("The Test Title", meta.title)
            assertEquals("Some Author", meta.artist)
            assertEquals("Some Album", meta.album)
            assertTrue(meta.chapters.isEmpty())
            assertNull(meta.picture)
            assertNull(facts.pictureOf(FileRef("x", uri, "x.mp3", -1, "audio/mpeg", 0)))
        } finally {
            AudioWav.delete(uri)
        }
    }

    @Test fun anAbsolutePathWorksAsWellAsAFileUrl() {
        val uri = AudioWav.write("facts-path-${uri()}.wav", 1000)
        try {
            assertTrue(facts.durationOf(uri.removePrefix("file://")) in 900..1100)
        } finally {
            AudioWav.delete(uri)
        }
    }

    @Test fun aBookmarkStringGoesToTheFileLayersResolver() {
        val uri = AudioWav.write("facts-bookmark-${uri()}.wav", 1000)
        try {
            assertEquals(-1L, facts.durationOf("bookmark:abc"))
            AudioUris.bookmarkResolver = { s -> if (s == "bookmark:abc") platform.Foundation.NSURL.URLWithString(uri) else null }
            assertTrue(facts.durationOf("bookmark:abc") in 900..1100)
        } finally {
            AudioUris.bookmarkResolver = null
            AudioWav.delete(uri)
        }
    }

    @Test fun aPictureBesideTheFilesIsTheOneNamedCoverOrTheOnlyOne() {
        val folder = FolderRef("f", "mem://", "Book")
        val cover = byteArrayOf(1, 2, 3, 4)
        val other = byteArrayOf(9, 9)
        val named = AudioFacts(DroidContext(), FolderOfPictures(mapOf("Cover.jpg" to cover, "scan.png" to other)))
        assertContentEquals(cover, named.pictureNear(folder, ""))
        val only = AudioFacts(DroidContext(), FolderOfPictures(mapOf("art/front-page.jpg" to other)))
        assertContentEquals(other, only.pictureNear(folder, "art"))
        val two = AudioFacts(DroidContext(), FolderOfPictures(mapOf("a.jpg" to cover, "b.jpg" to other)))
        assertNull(two.pictureNear(folder, ""))
        assertNull(none.let { AudioFacts(DroidContext(), it) }.pictureNear(folder, ""))
    }

    private fun uri(): Int = platform.Foundation.NSDate().hashCode()
}
