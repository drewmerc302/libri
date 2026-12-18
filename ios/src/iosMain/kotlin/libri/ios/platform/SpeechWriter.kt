package libri.ios.platform

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.round
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPCMFormatInt16
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesisVoiceQualityEnhanced
import platform.AVFAudio.AVSpeechSynthesisVoiceQualityPremium
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** A voice the system has: its identifier (what names it), display name, BCP 47 language ("en-GB"), and a quality in Android's scale (100 to 500). */
class SpeechVoice(val identifier: String, val name: String, val language: String, val quality: Int)

/** What a sentence came to: its sound at 16 kHz mono, or null when the engine failed; whether the engine answered before the limit. */
class Spoken(val samples: ShortArray?, val answered: Boolean)

/**
 * The system's speech written to memory instead of played (the work of OfflineVoice): AVSpeechSynthesizer's
 * `writeUtterance` hands over the sound as PCM buffers, which are averaged to mono and brought to 16 kHz by straight lines.
 * Every voice AVSpeechSynthesizer lists is on the device (none needs the network). Made on the main thread, where the
 * synthesizer lives; [speak] blocks and must not be called from it.
 */
@OptIn(ExperimentalForeignApi::class)
class SpeechWriter {
    private val synthesizer = AVSpeechSynthesizer()

    @Volatile private var halted = false

    /** Every voice the device has, as Android's lists them: any language, quality in Android's scale. */
    fun voices(): List<SpeechVoice> = AVSpeechSynthesisVoice.speechVoices().filterIsInstance<AVSpeechSynthesisVoice>().map {
        SpeechVoice(it.identifier, it.name, it.language, qualityOf(it.quality))
    }

    private fun qualityOf(q: Long): Int = when (q) {
        AVSpeechSynthesisVoiceQualityPremium -> 500
        AVSpeechSynthesisVoiceQualityEnhanced -> 400
        else -> 300
    }

    /**
     * One sentence read by the voice `identifier` into memory at 16 kHz mono. `limitMs` is the longest it may take; `halted`
     * (here, or [stop]) ends the wait at its next step. Blocks.
     */
    fun speak(identifier: String, text: String, limitMs: Long): Spoken {
        val voice = AVSpeechSynthesisVoice.voiceWithIdentifier(identifier) ?: return Spoken(null, true)
        val utterance = AVSpeechUtterance.speechUtteranceWithString(text)
        utterance.voice = voice
        utterance.rate = AVSpeechUtteranceDefaultSpeechRate
        utterance.pitchMultiplier = 1f
        utterance.volume = 1f
        val collected = Collected()
        val over = CountDownLatch(1)
        // The synthesizer is the main thread's: the call is made there, the buffers come on a thread of its own.
        dispatch_async(dispatch_get_main_queue()) {
            synthesizer.writeUtterance(utterance) { buffer ->
                val pcm = buffer as? AVAudioPCMBuffer
                when {
                    pcm == null -> over.countDown()
                    pcm.frameLength == 0u -> over.countDown()
                    else -> collected.add(pcm)
                }
            }
        }
        // In quarter-second steps, so a stop reaches it at once.
        var answered = false
        var steps = 0L
        while (!answered && !halted && steps < limitMs / STEP_MS) {
            answered = over.await(STEP_MS, TimeUnit.MILLISECONDS)
            steps++
        }
        if (!answered) {
            // The engine still holds it: stopped, so the next sentence does not wait behind it.
            dispatch_async(dispatch_get_main_queue()) { synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate) }
            return Spoken(null, halted)
        }
        return Spoken(collected.finish(), true)
    }

    /** Ends what the voice is reading now: a [speak] waiting on it returns at its next step. */
    fun stop() {
        halted = true
        dispatch_async(dispatch_get_main_queue()) { synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate) }
    }

    fun close() {
        stop()
    }

    /** The buffers of one sentence, as they come: mono, kept in 16-bit sample units, at the rate the voice speaks at. */
    private class Collected {
        private var rate = 0
        private var mono = FloatArray(0)
        private var n = 0

        fun add(buffer: AVAudioPCMBuffer) = synchronized(this) {
            val frames = buffer.frameLength.toInt()
            val channels = buffer.format.channelCount.toInt()
            rate = buffer.format.sampleRate.toInt()
            if (mono.size < n + frames) mono = mono.copyOf(maxOf(n + frames, mono.size * 2))
            val ints = buffer.format.commonFormat == AVAudioPCMFormatInt16
            val floats = buffer.floatChannelData
            val shorts = buffer.int16ChannelData
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until channels) {
                    sum += if (ints) (shorts?.get(c)?.get(f)?.toFloat() ?: 0f) else (floats?.get(c)?.get(f)?.times(32768f) ?: 0f)
                }
                mono[n + f] = sum / channels
            }
            n += frames
        }

        fun finish(): ShortArray = synchronized(this) { if (n == 0 || rate <= 0) ShortArray(0) else resampleTo16k(mono.copyOf(n), rate) }
    }

    companion object {
        /** A long wait's step (ms). */
        private const val STEP_MS = 250L

        /** The most characters one sentence may have: the engine's own limit on Android is 4,000. */
        const val MAX_LENGTH = 4000

        /** `x` at `rate` brought to 16 kHz by straight lines between its samples, as numpy's interp does. */
        fun resampleTo16k(x: FloatArray, rate: Int): ShortArray {
            val n = (x.size.toDouble() * 16000 / rate).toInt()
            if (x.isEmpty()) return ShortArray(0)
            return ShortArray(n) { k ->
                val pos = k.toDouble() * rate / 16000
                val j = pos.toInt()
                val v = if (j >= x.size - 1) x[x.size - 1].toDouble() else x[j] + (pos - j) * (x[j + 1] - x[j])
                round(v).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }
}
