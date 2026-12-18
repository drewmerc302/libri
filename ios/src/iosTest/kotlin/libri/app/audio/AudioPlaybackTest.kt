@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import android.content.DroidContext
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import libri.core.platform.AudioItem
import libri.core.platform.ChapterMark
import libri.core.platform.OpenRequest
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSRunLoop
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.dataWithBytes
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.Foundation.writeToFile
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Test sound: PCM WAV files written byte by byte, so no file is needed in the repository. */
internal object AudioWav {
    private const val RATE = 44100

    private fun le(v: Int, bytes: Int, out: MutableList<Byte>) {
        for (i in 0 until bytes) out += ((v shr (8 * i)) and 0xFF).toByte()
    }

    /** A mono 16-bit 8 kHz tone of `ms`; `title` goes in a RIFF INFO chunk when given. */
    fun bytes(ms: Int, title: String? = null): ByteArray {
        val samples = RATE * ms / 1000
        val info = ArrayList<Byte>()
        if (title != null) {
            val text = title.encodeToByteArray().toList() + 0.toByte()
            val padded = if (text.size % 2 == 1) text + 0.toByte() else text
            info += "INFO".encodeToByteArray().toList()
            info += "INAM".encodeToByteArray().toList()
            le(text.size, 4, info)
            info += padded
        }
        val out = ArrayList<Byte>()
        out += "RIFF".encodeToByteArray().toList()
        le(4 + 24 + (if (info.isEmpty()) 0 else 8 + info.size) + 8 + samples * 2, 4, out)
        out += "WAVE".encodeToByteArray().toList()
        out += "fmt ".encodeToByteArray().toList()
        le(16, 4, out); le(1, 2, out); le(1, 2, out); le(RATE, 4, out); le(RATE * 2, 4, out); le(2, 2, out); le(16, 2, out)
        if (info.isNotEmpty()) {
            out += "LIST".encodeToByteArray().toList()
            le(info.size, 4, out)
            out += info
        }
        out += "data".encodeToByteArray().toList()
        le(samples * 2, 4, out)
        for (i in 0 until samples) le((sin(2.0 * PI * 220.0 * i / RATE) * 6000.0).toInt(), 2, out)
        return out.toByteArray()
    }

    /**
     * A silent MP3 of `frames` frames (26 ms each: MPEG-1 layer III, 128 kbit/s, 44.1 kHz, empty frames) behind an ID3v2.3
     * tag with a title (TIT2), an artist (TPE1) and an album (TALB). AVFoundation reads tags of MP3, not of a WAV.
     */
    fun mp3Bytes(frames: Int, title: String, artist: String, album: String): ByteArray {
        fun frame(id: String, text: String): List<Byte> {
            val body = listOf(0.toByte()) + text.encodeToByteArray().toList()
            val out = ArrayList<Byte>()
            out += id.encodeToByteArray().toList()
            out += listOf((body.size shr 24).toByte(), (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte())
            out += listOf(0.toByte(), 0.toByte())
            out += body
            return out
        }
        val tag = frame("TIT2", title) + frame("TPE1", artist) + frame("TALB", album)
        val out = ArrayList<Byte>()
        out += "ID3".encodeToByteArray().toList()
        out += listOf(3.toByte(), 0.toByte(), 0.toByte())
        out += listOf((tag.size shr 21 and 0x7F).toByte(), (tag.size shr 14 and 0x7F).toByte(), (tag.size shr 7 and 0x7F).toByte(), (tag.size and 0x7F).toByte())
        out += tag
        repeat(frames) {
            out += listOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte())
            repeat(413) { out += 0.toByte() }
        }
        return out.toByteArray()
    }

    fun writeMp3(name: String, frames: Int, title: String, artist: String, album: String): String {
        val path = NSTemporaryDirectory() + name
        val data = mp3Bytes(frames, title, artist, album).let { b -> b.usePinned { NSData.dataWithBytes(it.addressOf(0), b.size.toULong()) } }
        check(data.writeToFile(path, atomically = true)) { "could not write $path" }
        return "file://$path"
    }

    /** Writes a WAV into the temporary folder and gives its `file://` URL string. */
    fun write(name: String, ms: Int, title: String? = null): String {
        val path = NSTemporaryDirectory() + name
        val data = bytes(ms, title).let { b -> b.usePinned { NSData.dataWithBytes(it.addressOf(0), b.size.toULong()) } }
        check(data.writeToFile(path, atomically = true)) { "could not write $path" }
        return "file://$path"
    }

    fun delete(uri: String) {
        NSFileManager.defaultManager.removeItemAtPath(uri.removePrefix("file://"), error = null)
    }
}

/** Runs the main run loop, where AVFoundation and the timers do their work, for `seconds`. */
internal fun spin(seconds: Double) {
    NSRunLoop.currentRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(seconds))
}

/** Spins until `done` or `seconds` pass. */
internal fun spinUntil(seconds: Double, done: () -> Boolean): Boolean {
    var waited = 0.0
    while (waited < seconds) {
        if (done()) return true
        spin(0.05)
        waited += 0.05
    }
    return done()
}

/**
 * Whether AVFoundation can play a file in this test runner. The simulator's test process (started by simctl, with no app
 * and no audio hardware route) can read a file (its length, its tags) but an AVPlayerItem fails to play with
 * AVFoundationErrorDomain -11800 / OSStatus -12746; then the tests that need sound say so and stop (the state machine is
 * covered by AudioCoreTest against a fake player).
 */
internal val audioWorks: Boolean by lazy {
    val uri = AudioWav.write("probe-${NSDate().hashCode()}.wav", 1000)
    val item = platform.AVFoundation.AVPlayerItem.playerItemWithURL(platform.Foundation.NSURL.URLWithString(uri)!!)
    val player = platform.AVFoundation.AVQueuePlayer()
    player.insertItem(item, afterItem = null)
    player.play()
    val ok = spinUntil(3.0) { item.status != platform.AVFoundation.AVPlayerItemStatusUnknown } &&
        item.status == platform.AVFoundation.AVPlayerItemStatusReadyToPlay
    player.pause()
    AudioWav.delete(uri)
    if (!ok) println("AUDIO PROBE: AVPlayer cannot play in this runner (status ${item.status}: ${item.error?.localizedDescription}); playback tests are skipped")
    ok
}

/** True, after saying so, when the runner cannot play sound. */
private fun noSound(test: String): Boolean {
    if (audioWorks) return false
    println("SKIPPED (no audio in the simulator test runner): $test")
    return true
}

/**
 * The real AVQueuePlayer behind AndroidAudio, on the simulator: what runs without sound (open, seek, skip, speed, saved
 * places, a file that is not there) always runs; what needs sound runs when [audioWorks]. The state machine itself is
 * covered by AudioCoreTest against a fake player.
 */
class AudioPlaybackTest {
    private val id = "playback-test-${NSDate().hashCode()}"
    private val made = ArrayList<String>()

    private fun file(name: String, ms: Int): String = AudioWav.write("$id-$name.wav", ms).also { made += it }

    private fun request(items: List<String>, chapters: List<ChapterMark> = emptyList(), startIndex: Int = 0, startMs: Long = 0, speed: Float = 1f) =
        OpenRequest(id, "A test book", "Test Author", items.mapIndexed { i, u -> AudioItem(u, "File ${i + 1}") }, chapters, startIndex, startMs, speed, chosen = true)

    private fun cleanup(audio: AndroidAudio) {
        audio.stop()
        audio.forget(id)
        for (m in made) AudioWav.delete(m)
    }

    @Test fun playbackRunsOnTheMainThread() {
        assertTrue(NSThread.isMainThread, "the test runner is expected to run tests on the main thread")
    }

    @Test fun openThenPlayAdvancesThePosition() {
        if (noSound("openThenPlayAdvancesThePosition")) return
        val audio = AndroidAudio(DroidContext())
        try {
            val a = file("a", 4000)
            val opened = audio.open(request(listOf(a)))
            assertEquals(false, opened.playing)
            assertEquals(1, opened.count)
            audio.play()
            val moved = spinUntil(4.0) { audio.state().positionMs >= 500 }
            val s = audio.state()
            assertTrue(moved, "position did not advance: ${s.positionMs} ms (playing=${s.playing})")
            assertTrue(s.playing)
            assertTrue(s.durationMs in 3900..4100, "duration ${s.durationMs}")
        } finally {
            cleanup(audio)
        }
    }

    @Test fun pauseStopsThePositionAndSavesIt() {
        if (noSound("pauseStopsThePositionAndSavesIt")) return
        val audio = AndroidAudio(DroidContext())
        try {
            audio.open(request(listOf(file("a", 4000))))
            audio.play()
            spinUntil(4.0) { audio.state().positionMs >= 500 }
            val paused = audio.pause()
            assertEquals(false, paused.playing)
            val at = audio.state().positionMs
            spin(0.6)
            assertEquals(at, audio.state().positionMs)
            val saved = assertNotNull(audio.savedPosition(id))
            assertEquals(0, saved.index)
            assertTrue(saved.positionMs in 400..at + 50, "saved ${saved.positionMs}")
        } finally {
            cleanup(audio)
        }
    }

    @Test fun seekAndSkipAcrossFiles() {
        val audio = AndroidAudio(DroidContext())
        try {
            audio.open(request(listOf(file("a", 3000), file("b", 3000), file("c", 3000))))
            assertEquals(1000L, audio.seek(1000, -1).positionMs)
            val inTwo = audio.seek(500, 1)
            assertEquals(1, inTwo.index)
            assertEquals(500L, inTwo.positionMs)
            // Back 2 s from 0.5 s into the second file, the first being 3000 ms long: 1.5 s before its end.
            val back = audio.skip(-2000, 3000)
            assertEquals(0, back.index)
            assertEquals(1500L, back.positionMs)
        } finally {
            cleanup(audio)
        }
    }

    @Test fun speedIsKeptAndRemembered() {
        val audio = AndroidAudio(DroidContext())
        try {
            audio.open(request(listOf(file("a", 3000))))
            assertEquals(1.5f, audio.setSpeed(1.5f).speed)
            assertEquals(3f, audio.setSpeed(9f).speed)
            audio.setSpeed(1.5f)
            assertEquals(1.5f, assertNotNull(audio.savedPosition(id)).speed)
            audio.rememberSpeed(id, 1.25f)
            assertEquals(1.25f, assertNotNull(audio.savedPosition(id)).speed)
        } finally {
            cleanup(audio)
        }
    }

    @Test fun playsOnIntoTheNextFileAndPausesAtEndOfChapter() {
        if (noSound("playsOnIntoTheNextFileAndPausesAtEndOfChapter")) return
        val audio = AndroidAudio(DroidContext())
        try {
            val a = file("a", 1500)
            val b = file("b", 3000)
            audio.open(request(listOf(a, b)))
            audio.play()
            val crossed = spinUntil(6.0) { audio.state().index == 1 }
            assertTrue(crossed, "never went on to the second file: ${audio.state().index} at ${audio.state().positionMs}")
            // End of chapter in a playlist is the end of the file playing now.
            audio.setSleepTimer(0, true)
            val paused = spinUntil(6.0) { !audio.state().playing }
            assertTrue(paused, "did not pause at the file's end")
            assertTrue(audio.state().positionMs >= 2500, "paused at ${audio.state().positionMs}")
            assertEquals(false, audio.state().sleepEndOfChapter)
        } finally {
            cleanup(audio)
        }
    }

    @Test fun takeHeardCountsPlayedTime() {
        if (noSound("takeHeardCountsPlayedTime")) return
        val audio = AndroidAudio(DroidContext())
        try {
            audio.takeHeard()
            audio.open(request(listOf(file("a", 4000))))
            audio.play()
            spinUntil(4.0) { audio.state().positionMs >= 1500 }
            audio.pause()
            val heard = audio.takeHeard().filter { it.id == id }
            val ms = heard.sumOf { it.ms }
            assertTrue(ms in 1000..4000, "heard $ms ms: ${heard.map { it.day + "|" + it.hour }}")
            assertEquals(0, audio.takeHeard().count { it.id == id })
        } finally {
            cleanup(audio)
        }
    }

    @Test fun aFileThatIsNotThereIsTroubleNotACrash() {
        val audio = AndroidAudio(DroidContext())
        try {
            var told: AndroidAudio.Trouble? = null
            audio.onTrouble = { told = it }
            audio.open(request(listOf("file:///no/such/file.mp3")))
            audio.play()
            val failed = spinUntil(5.0) { told != null }
            assertTrue(failed, "no trouble was told")
            assertEquals(true, told?.notThere)
            assertEquals(false, audio.state().playing)
        } finally {
            cleanup(audio)
        }
    }
}
