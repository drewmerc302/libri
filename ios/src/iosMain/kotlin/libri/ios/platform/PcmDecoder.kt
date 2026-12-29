package libri.ios.platform

import java.io.IOException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.pointed
import kotlinx.cinterop.usePinned
import libri.core.audio.Landing
import platform.AVFoundation.AVAssetReader
import platform.AVFoundation.AVAssetReaderStatusFailed
import platform.AVFoundation.AVAssetReaderStatusReading
import platform.AVFoundation.AVAssetReaderTrackOutput
import platform.AVFoundation.AVAssetTrack
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVLinearPCMBitDepthKey
import platform.AVFAudio.AVLinearPCMIsBigEndianKey
import platform.AVFAudio.AVLinearPCMIsFloatKey
import platform.AVFAudio.AVLinearPCMIsNonInterleaved
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVURLAssetPreferPreciseDurationAndTimingKey
import platform.AVFoundation.tracksWithMediaType
import platform.AVFoundation.tracks
import platform.AVFoundation.formatDescriptions
import platform.CoreAudioTypes.AudioStreamBasicDescription
import platform.CoreAudioTypes.kAudioFormatLinearPCM
import platform.CoreFoundation.CFRelease
import platform.CoreMedia.CMAudioFormatDescriptionGetStreamBasicDescription
import platform.CoreMedia.CMBlockBufferCopyDataBytes
import platform.CoreMedia.CMBlockBufferGetDataLength
import platform.CoreMedia.CMFormatDescriptionGetMediaSubType
import platform.CoreMedia.CMSampleBufferGetDataBuffer
import platform.CoreMedia.CMSampleBufferGetFormatDescription
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.CMTimeRangeMake
import platform.Foundation.NSNumber
import platform.Foundation.NSURL

/** What one stretch of decoding found: samples landed, the time the seek took (ms), the file's sound type, rate and channels. */
class Decoded(val samples: Int, val seekMs: Long, val mime: String, val rate: Int, val channels: Int)

/** A file with no audio track the platform reads. `tracks` is how many tracks it has. */
class NoAudioTrack(val tracks: Int) : Exception("No extractor finds sound in the file ($tracks tracks)")

/**
 * Audiobook sound as 16 kHz mono samples (the work of AudioDecode): AVAssetReader decodes a track to 16-bit linear PCM at
 * the file's own rate and channels (the platform's decoder, hardware where there is one), and core's [Landing] averages the
 * channels and resamples by straight lines into the caller's array, each buffer placed by its own time. Assets are kept by
 * address (opening reads a file's index) until [close]. Blocks; never on the main thread.
 */
@OptIn(ExperimentalForeignApi::class)
class PcmDecoder {
    private val assets = HashMap<String, AVURLAsset>()
    private val noSound = HashMap<String, Int>()

    private fun asset(key: String, url: NSURL): AVURLAsset = synchronized(assets) {
        assets.getOrPut(key) {
            // Precise timing: a seek lands on the second asked for, not the nearest index entry (MP3 and VBR files differ most).
            AVURLAsset.URLAssetWithURL(url, mapOf<Any?, Any?>(AVURLAssetPreferPreciseDurationAndTimingKey to true))
        }
    }

    /** Whether the file at `url` has an audio track (and so can be decoded). */
    fun hasSound(key: String, url: NSURL): Boolean = tracks(key, url).isNotEmpty()

    private fun tracks(key: String, url: NSURL): List<AVAssetTrack> =
        asset(key, url).tracksWithMediaType(AVMediaTypeAudio).filterIsInstance<AVAssetTrack>()

    /** The sound type of the file's audio track, as Android names it ("audio/mpeg"). */
    fun mimeOf(key: String, url: NSURL): String = tracks(key, url).firstOrNull()?.let { kindOf(it).first } ?: ""

    /** That type and the track's channels. Throws [NoAudioTrack]. */
    fun kindOf(key: String, url: NSURL): Pair<String, Int> =
        kindOf(tracks(key, url).firstOrNull() ?: throw NoAudioTrack(asset(key, url).tracks.size))

    private fun kindOf(track: AVAssetTrack): Pair<String, Int> {
        val desc = track.formatDescriptions.firstOrNull() ?: return "" to 0
        // The array holds Core Foundation objects, which Kotlin sees as plain Objective-C ones: bridged back to a reference.
        val retained = platform.Foundation.CFBridgingRetain(desc) ?: return "" to 0
        try {
            val channels = CMAudioFormatDescriptionGetStreamBasicDescription(retained.reinterpret())?.pointed?.mChannelsPerFrame?.toInt() ?: 0
            return mimeFor(CMFormatDescriptionGetMediaSubType(retained.reinterpret())) to channels
        } finally {
            CFRelease(retained)
        }
    }

    /**
     * Decodes the file from `fromS` seconds into `into[from until to]`; `stop` true ends it early. Throws [NoAudioTrack] for a
     * file with no sound and IOException for one the decoder cannot read.
     */
    fun decode(key: String, url: NSURL, fromS: Double, into: ShortArray, from: Int, to: Int, stop: () -> Boolean): Decoded {
        val began = nowMs()
        val tracks = tracks(key, url)
        val track = tracks.firstOrNull() ?: throw NoAudioTrack(
            // Counted as the asset itself counts them, all kinds.
            asset(key, url).tracks.size,
        )
        val reader = AVAssetReader.assetReaderWithAsset(asset(key, url), null) ?: throw IOException("the file cannot be read as sound")
        val settings = mapOf<Any?, Any?>(
            AVFormatIDKey to NSNumber(unsignedInt = kAudioFormatLinearPCM),
            AVLinearPCMBitDepthKey to NSNumber(int = 16),
            AVLinearPCMIsBigEndianKey to NSNumber(bool = false),
            AVLinearPCMIsFloatKey to NSNumber(bool = false),
            AVLinearPCMIsNonInterleaved to NSNumber(bool = false),
        )
        val output = AVAssetReaderTrackOutput(track = track, outputSettings = settings)
        output.alwaysCopiesSampleData = false
        reader.addOutput(output)
        // Begins a twentieth of a second early, as after a seek (Landing places by time), and ends a second after the last
        // sample wanted: the one past it is what the last sample is interpolated against.
        val begin = maxOf(0.0, fromS - 0.05)
        val span = (to - from).toDouble() / OUT_RATE + (fromS - begin) + 1.0
        reader.timeRange = CMTimeRangeMake(CMTimeMakeWithSeconds(begin, 600), CMTimeMakeWithSeconds(span, 600))
        if (!reader.startReading()) throw IOException("the decoder did not start: ${reader.error?.localizedDescription}")
        val seekMs = nowMs() - began
        val landing = Landing(into, from, to, fromS, OUT_RATE)
        var rate = 0
        var channels = 0
        var pcm = ShortArray(0)
        try {
            while (!landing.full && !stop() && reader.status == AVAssetReaderStatusReading) {
                val sample = output.copyNextSampleBuffer() ?: break
                try {
                    val desc = CMSampleBufferGetFormatDescription(sample)
                    val format = desc?.let { CMAudioFormatDescriptionGetStreamBasicDescription(it)?.pointed }
                    if (format != null) { rate = format.mSampleRate.toInt(); channels = maxOf(1, format.mChannelsPerFrame.toInt()) }
                    val block = CMSampleBufferGetDataBuffer(sample) ?: continue
                    val bytes = CMBlockBufferGetDataLength(block).toInt()
                    val values = bytes / 2
                    if (values == 0 || rate <= 0) continue
                    if (pcm.size < values) pcm = ShortArray(values)
                    pcm.usePinned { CMBlockBufferCopyDataBytes(block, 0.convert(), (values * 2).convert(), it.addressOf(0)) }
                    val timeUs = (CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sample)) * 1_000_000.0).toLong()
                    landing.take(pcm, values - values % channels, rate, channels, timeUs)
                } finally {
                    CFRelease(sample)
                }
            }
            if (reader.status == AVAssetReaderStatusFailed) throw IOException("the decoder failed: ${reader.error?.localizedDescription}")
        } finally {
            if (reader.status == AVAssetReaderStatusReading) reader.cancelReading()
        }
        return Decoded(landing.n - from, seekMs, mimeOf(key, url), rate, channels)
    }

    /** Lets go of the assets kept open: call when the decoding is over. */
    fun close() {
        synchronized(assets) { assets.clear(); noSound.clear() }
    }

    private fun nowMs(): Long = (platform.posix.clock_gettime_nsec_np(platform.posix.CLOCK_MONOTONIC_RAW.convert()) / 1_000_000UL).toLong()

    companion object {
        /** The samples a second it makes. */
        const val OUT_RATE = 16_000

        private fun mimeFor(subType: UInt): String = when (subType) {
            0x2e6d7033u, 0x2e6d7032u, 0x2e6d7031u -> "audio/mpeg"   // '.mp3', '.mp2', '.mp1'
            0x61616320u, 0x68616163u, 0x6561616cu -> "audio/mp4a-latm"   // 'aac ', 'haac', 'aacl'
            0x616c6163u -> "audio/alac"                                  // 'alac'
            0x666c6163u -> "audio/flac"                                  // 'flac'
            0x4f707573u -> "audio/opus"                                  // 'Opus'
            0x6c70636du -> "audio/raw"                                   // 'lpcm'
            else -> "audio/x-unknown"
        }
    }
}
