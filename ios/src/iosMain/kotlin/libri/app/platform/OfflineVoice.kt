package libri.app.platform

import android.content.Context
import android.os.SystemClock
import android.speech.tts.Voice
import java.io.File
import libri.ios.platform.SpeechWriter

/**
 * The phone's own text-to-speech, for reading and listening at one place: its offline voices for a language, and one
 * sentence read into memory ([speak]) with AVSpeechSynthesizer's `writeUtterance`. Every voice AVSpeechSynthesizer lists is
 * on the device, so text never leaves the phone; nothing is played aloud. Made on the main thread; `ready` is told there.
 * A [Voice]'s `name` is the voice's identifier.
 */
class OfflineVoice(context: Context, ready: (Boolean) -> Unit) {
    private val writer = SpeechWriter()

    init {
        ready(true)
    }

    /** The offline voices for `language` (ISO 639), best first: quality, then latency, then name. */
    fun offlineVoices(language: String): List<Voice> = writer.voices()
        .filter { it.language.substringBefore('-').substringBefore('_').lowercase() == language }
        .map { v ->
            val tag = v.language.replace('_', '-')
            Voice(v.identifier, Locale(tag.substringBefore('-'), tag.substringAfter('-', "")), v.quality, Voice.LATENCY_NORMAL, false, emptySet())
        }
        .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.latency }.thenBy { it.name })

    /** The voice the last [speak] used. */
    private var said = 0

    /** How the sentences given to [speak] went, for the Sync log; the characters read and the ms they took. */
    class Said(val read: Int, val blank: Int, val tooLong: Int, val failed: Int, val timedOut: Int, val chars: Long, val ms: Long)

    private var read = 0
    private var blank = 0
    private var tooLong = 0
    private var failed = 0
    private var timedOut = 0
    private var readChars = 0L
    private var readMs = 0L

    fun said(): Said = synchronized(this) { Said(read, blank, tooLong, failed, timedOut, readChars, readMs) }

    private fun count(text: String, samples: ShortArray?, waited: Boolean, startedMs: Long): ShortArray? = synchronized(this) {
        when {
            samples != null && samples.isNotEmpty() -> { read++; readChars += text.length; readMs += SystemClock.elapsedRealtime() - startedMs }
            !waited -> timedOut++
            else -> failed++
        }
        samples?.takeIf { it.isNotEmpty() }
    }

    /**
     * One sentence read by `voice` into memory at 16 kHz mono (`folder` is not used: no file is made). Empty when there was
     * nothing to read (blank, too long for the engine); null when the engine failed, [stop] came first, or it did not answer
     * in time, and then the engine is stopped so the hung sentence does not stay queued. Blocks; never on the main thread.
     */
    fun speak(voice: Voice, text: String, folder: File): ShortArray? {
        if (text.isBlank()) { synchronized(this) { blank++ }; return ShortArray(0) }
        if (text.length > SpeechWriter.MAX_LENGTH) { synchronized(this) { tooLong++ }; return ShortArray(0) }
        val startedMs = SystemClock.elapsedRealtime()
        said++
        val spoken = writer.speak(voice.name, text, SPEAK_LIMIT_MS)
        return count(text, spoken.samples, spoken.answered, startedMs)
    }

    /** Ends what the voice is reading now: a [speak] waiting on it returns empty. */
    fun stop() {
        writer.stop()
    }

    fun close() {
        writer.close()
    }

    companion object {
        /** The longest one sentence may take to read before it is given up as failed. */
        private const val SPEAK_LIMIT_MS = 30_000L

        /** `x` at `rate` brought to 16 kHz by straight lines between its samples, as numpy's interp does. */
        fun resample(x: FloatArray, rate: Int): ShortArray = SpeechWriter.resampleTo16k(x, rate)
    }
}
