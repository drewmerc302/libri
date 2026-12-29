package libri.app.platform

import android.content.Context
import libri.core.audio.pieces
import libri.ios.platform.Addresses
import libri.ios.platform.NoAudioTrack
import libri.ios.platform.PcmDecoder
import platform.Foundation.NSURL
import java.io.IOException

/**
 * An audiobook's sound as 16 kHz mono samples in memory, for reading and listening at one place: decoded by AVAssetReader
 * (see libri.ios.platform.PcmDecoder) into 16-bit PCM at the file's own rate, channels averaged and resampled by straight
 * lines (core's Landing). A stretch may be cut in pieces decoded side by side. Addresses are the ones AndroidFiles hands out.
 * Blocks: off the main thread.
 */
class AudioDecode(private val context: Context) {
    /** A file in which no track whose type begins with audio/ is found. */
    class NoSound(tracks: Int) : Exception("No extractor finds sound in the file ($tracks tracks)")

    private val decoder = PcmDecoder()

    /** Each file's kind of sound, its type and channels, by its address: found once. */
    private val kinds = HashMap<String, Pair<String, Int>>()

    private fun urlOf(uri: String): NSURL {
        val path = Addresses.pathOf(uri) ?: throw NoSound(0)
        return NSURL.fileURLWithPath(path)
    }

    /** The kind of sound in the file: its type and its channels. Throws [NoSound]. */
    fun kind(uri: String): Pair<String, Int> {
        synchronized(kinds) { kinds[uri]?.let { return it } }
        val found = try { decoder.kindOf(uri, urlOf(uri)) } catch (e: NoAudioTrack) { throw NoSound(e.tracks) }
        synchronized(kinds) { kinds[uri] = found }
        return found
    }

    /**
     * An MP3 is decoded in one piece: its seeks land only near the second asked at a varying bitrate, so pieces begun at
     * seeks of their own would not join.
     */
    private fun isMp3(uri: String): Boolean = kind(uri).first == "audio/mpeg"

    /** Lets go of the assets kept open: call when the decoding is over (a pairing, a jump, a check). */
    fun close() {
        decoder.close()
    }

    /** What one file gave: samples written, the slowest seek, its format, and whether a second extractor read it (never here). */
    class Part(val samples: Int, val seekMs: Long, val mime: String, val sampleRate: Int, val channels: Int, val media3: Boolean)

    /**
     * Decodes the file at `uri` from `fromS` seconds into `into` from index `at` until `until` or the file's end, in `pieces`
     * stretches side by side; `stop` true ends it early. Throws [NoSound] for a file with no sound track, and what the decoder
     * throws for one it cannot decode.
     */
    fun decode(uri: String, fromS: Double, into: ShortArray, at: Int, until: Int = into.size, pieces: Int = 1, stop: () -> Boolean = { false }): Part {
        val url = urlOf(uri)
        if (!decoder.hasSound(uri, url)) throw NoSound(0)
        val cut = pieces(at, until, if (isMp3(uri)) 1 else pieces)
        val results = arrayOfNulls<libri.ios.platform.Decoded>(cut.size)
        val failure = arrayOfNulls<Throwable>(1)
        val threads = cut.mapIndexed { k, p ->
            Thread({
                try {
                    results[k] = decoder.decode(uri, url, fromS + (p[0] - at).toDouble() / OUT_RATE, into, p[0], p[1], stop)
                } catch (e: Throwable) {
                    // Anything, an error too: on this thread nothing else would catch it, and it would end Libri.
                    synchronized(failure) { if (failure[0] == null) failure[0] = e }
                }
            }, "audio-decode-$k")
        }
        for (t in threads) t.start()
        for (t in threads) t.join()
        failure[0]?.let { throw handed(it) }
        val done = results.filterNotNull()
        val first = done.firstOrNull() ?: return Part(0, 0L, "", 0, 0, false)
        return Part(done.sumOf { it.samples }, done.maxOf { it.seekMs }, first.mime, first.rate, first.channels, false)
    }

    /** What a decoding threw, handed to its caller: a missing sound as [NoSound], an exception or out of memory as it is, any other error in an exception. */
    private fun handed(t: Throwable): Throwable = when (t) {
        is NoAudioTrack -> NoSound(t.tracks)
        is Exception, is OutOfMemoryError -> t
        else -> IllegalStateException(t.toString())
    }

    companion object {
        /**
         * Whether a stretch is decoded a piece to a decoder of its own (Android 15 and up), not by one pass of pooled
         * decoders: on iOS it is, each piece by an AVAssetReader of its own. For Report a problem.
         */
        val ownWay: Boolean get() = true

        /** The samples a second it makes. */
        const val OUT_RATE = PcmDecoder.OUT_RATE
    }
}
