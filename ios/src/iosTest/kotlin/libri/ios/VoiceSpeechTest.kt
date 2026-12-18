@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package libri.ios

import android.content.DroidContext
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import libri.app.platform.OfflineVoice
import libri.ios.platform.SpeechWriter
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.Foundation.timeIntervalSince1970

class VoiceSpeechTest {
    /** Runs `body` on a thread of its own while this one keeps the main run loop going (the synthesizer is the main thread's). */
    private fun <T> offMain(body: () -> T): T {
        val box = arrayOfNulls<Result<T>>(1)
        val thread = Thread({ box[0] = runCatching(body) }, "voice-test")
        thread.start()
        val until = NSDate.dateWithTimeIntervalSinceNow(120.0)
        while (box[0] == null && NSDate().timeIntervalSince1970 < until.timeIntervalSince1970) NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
        return assertNotNull(box[0], "the speech did not finish in time").getOrThrow()
    }

    @Test fun resamplingKeepsALineAndTheRightLength() {
        // A ramp at 8 kHz becomes a ramp at 16 kHz: twice as many samples, straight lines between.
        val x = FloatArray(800) { it * 10f }
        val out = SpeechWriter.resampleTo16k(x, 8000)
        assertEquals(1600, out.size)
        assertEquals(0, out[0].toInt())
        assertEquals(5, out[1].toInt())
        assertEquals(10, out[2].toInt())
        assertEquals(OfflineVoice.resample(x, 8000).toList(), out.toList())
        assertEquals(0, SpeechWriter.resampleTo16k(FloatArray(0), 22050).size)
    }

    @Test fun anUtteranceIsWrittenToMemoryAt16kHzMono() {
        val voices = SpeechWriter().voices().filter { it.language.startsWith("en") }
        if (voices.isEmpty()) {
            println("VoiceSpeechTest: this simulator has no English voice; nothing to synthesize")
            return
        }
        var said: OfflineVoice.Said? = null
        val samples = offMain {
            val engine = OfflineVoice(DroidContext()) { }
            val voice = engine.offlineVoices("en").first()
            val out = engine.speak(voice, "Hello there, this is a short test.", File("."))
            said = engine.said()
            engine.close()
            out
        }
        val s = assertNotNull(samples, "synthesis answered null: ${said?.let { "read=${it.read} failed=${it.failed} timedOut=${it.timedOut}" }}")
        // Some seconds of speech at 16 kHz: at least a third of a second, at most 20 s.
        assertTrue(s.size in 5_000..320_000, "samples ${s.size}")
        assertTrue(s.any { it.toInt() != 0 }, "not silence")
        val peak = s.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue(peak in 500..32767, "peak $peak")
        assertEquals(1, said!!.read)
        assertEquals("Hello there, this is a short test.".length.toLong(), said!!.chars)
    }

    @Test fun blankAndTooLongSentencesAreEmptyNotFailed() {
        val engine = OfflineVoice(DroidContext()) { }
        val voice = android.speech.tts.Voice("none", Locale("en", "US"), 300, 300, false, emptySet())
        assertEquals(0, engine.speak(voice, "   ", File("."))!!.size)
        assertEquals(0, engine.speak(voice, "x".repeat(SpeechWriter.MAX_LENGTH + 1), File("."))!!.size)
        val said = engine.said()
        assertEquals(1, said.blank)
        assertEquals(1, said.tooLong)
        assertEquals(0, said.failed)
        engine.close()
    }
}
