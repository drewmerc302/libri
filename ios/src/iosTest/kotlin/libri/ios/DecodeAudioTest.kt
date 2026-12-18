@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package libri.ios

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import libri.app.platform.AudioDecode
import libri.ios.platform.BookmarkStore
import libri.ios.platform.Bookmarks
import libri.ios.platform.IosFiles
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DecodeAudioTest {
    @AfterTest fun clean() = Scratch.cleanUp()

    /** A 16-bit PCM WAV: `channels` interleaved, `frames` long, sample `value(frame, channel)`. */
    private fun wav(rate: Int, channels: Int, frames: Int, value: (Int, Int) -> Int): ByteArray {
        val data = frames * channels * 2
        val out = ByteArray(44 + data)
        fun put(at: Int, v: Int, n: Int) { for (i in 0 until n) out[at + i] = (v shr (8 * i)).toByte() }
        "RIFF".encodeToByteArray().copyInto(out, 0); put(4, 36 + data, 4)
        "WAVEfmt ".encodeToByteArray().copyInto(out, 8); put(16, 16, 4); put(20, 1, 2); put(22, channels, 2)
        put(24, rate, 4); put(28, rate * channels * 2, 4); put(32, channels * 2, 2); put(34, 16, 2)
        "data".encodeToByteArray().copyInto(out, 36); put(40, data, 4)
        var at = 44
        for (f in 0 until frames) for (c in 0 until channels) { put(at, value(f, c), 2); at += 2 }
        return out
    }

    private fun tone(rate: Int, f: Int, amplitude: Int = 10000): (Int, Int) -> Int = { i, _ -> (amplitude * sin(2 * PI * f * i / rate)).toInt() }

    private fun save(name: String, bytes: ByteArray): String {
        val file = File(Scratch.dir(), name)
        file.writeBytes(bytes)
        return file.getPath()
    }

    private fun decoder(): AudioDecode {
        // Making the files object is what lets the decoder resolve addresses (plain paths here).
        val dir = Scratch.dir()
        IosFiles(dir, dir, dir, InPlace, Bookmarks(BookmarkStore(File(dir, "b.txt"))), FakePickers())
        return AudioDecode(android.content.DroidContext())
    }

    private fun rms(x: ShortArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += x[i].toDouble() * x[i]
        return kotlin.math.sqrt(sum / (to - from))
    }

    @Test fun aThreeSecondWavDecodesToSixteenKilohertzMonoOfTheRightLength() {
        val path = save("tone.wav", wav(44100, 1, 44100 * 3, tone(44100, 440)))
        val d = decoder()
        val into = ShortArray(16000 * 5)
        val part = d.decode(path, 0.0, into, 0)
        // Each output sample lands once the file's sample after it has come: the last of 48,000 may wait.
        assertTrue(part.samples in 47_990..48_000, "samples ${part.samples}")
        assertEquals(44100, part.sampleRate)
        assertEquals(1, part.channels)
        assertEquals("audio/raw", part.mime)
        assertEquals(false, part.media3)
        // A 440 Hz sine of amplitude 10,000 keeps its level (rms 7,071) at the new rate.
        assertTrue(abs(rms(into, 100, 47_000) - 7071.0) < 150.0, "rms ${rms(into, 100, 47_000)}")
        // Nothing past the end.
        for (i in 48_000 until into.size) assertEquals(0, into[i].toInt())
        // And it is the same wave: the sample at 16 kHz time k is the sine at k / 16000 s.
        for (k in listOf(1000, 12_345, 30_000)) {
            val want = 10000 * sin(2 * PI * 440 * k / 16000.0)
            assertTrue(abs(into[k] - want) < 300, "sample $k ${into[k]} vs $want")
        }
        d.close()
    }

    @Test fun aStretchFromInsideTheFileLandsAtItsOwnTimes() {
        val path = save("tone.wav", wav(44100, 1, 44100 * 3, tone(44100, 440)))
        val d = decoder()
        val into = ShortArray(16000)
        val part = d.decode(path, 1.5, into, 0)
        assertTrue(part.samples in 15_990..16_000, "samples ${part.samples}")
        for (k in listOf(0, 500, 9_000)) {
            val want = 10000 * sin(2 * PI * 440 * (1.5 + k / 16000.0))
            assertTrue(abs(into[k] - want) < 400, "sample $k ${into[k]} vs $want")
        }
        d.close()
    }

    @Test fun stereoChannelsAreAveraged() {
        // Left a steady 10,000, right silent, at 48 kHz: the mono is 5,000.
        val path = save("stereo.wav", wav(48000, 2, 48000 * 2) { _, c -> if (c == 0) 10000 else 0 })
        val d = decoder()
        val into = ShortArray(16000)
        val part = d.decode(path, 0.0, into, 0)
        assertEquals(2, part.channels)
        assertEquals(48000, part.sampleRate)
        assertTrue(part.samples in 15_990..16_000)
        for (k in listOf(10, 4_000, 15_000)) assertTrue(abs(into[k] - 5000) <= 2, "sample $k ${into[k]}")
        d.close()
    }

    @Test fun pieceDecodedSideBySideJoinAsOneDecoding() {
        val path = save("tone.wav", wav(44100, 1, 44100 * 3, tone(44100, 440)))
        val d = decoder()
        val one = ShortArray(16000 * 2)
        val two = ShortArray(16000 * 2)
        d.decode(path, 0.0, one, 0, pieces = 1)
        val part = d.decode(path, 0.0, two, 0, pieces = 3)
        assertTrue(part.samples in 31_990..32_000, "samples ${part.samples}")
        var worst = 0
        for (i in 0 until 31_990) worst = maxOf(worst, abs(one[i] - two[i]))
        assertTrue(worst <= 2, "pieces differ by up to $worst")
        d.close()
    }

    @Test fun stoppingEndsTheDecodingEarly() {
        val path = save("tone.wav", wav(44100, 1, 44100 * 3, tone(44100, 440)))
        val d = decoder()
        val into = ShortArray(16000 * 3)
        val part = d.decode(path, 0.0, into, 0, stop = { true })
        assertEquals(0, part.samples)
        d.close()
    }

    @Test fun aFileWithNoSoundIsNoSound() {
        val path = save("not-audio.m4a", "this is not audio".encodeToByteArray())
        val d = decoder()
        assertFailsWith<AudioDecode.NoSound> { d.decode(path, 0.0, ShortArray(1600), 0) }
        assertFailsWith<AudioDecode.NoSound> { d.decode("content://nowhere/x", 0.0, ShortArray(1600), 0) }
        d.close()
    }
}
