@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionOptionShouldResume
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.setActive
import platform.AVFoundation.AVAudioTimePitchAlgorithmSpectral
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.volume
import platform.AVFoundation.setVolume
import platform.AVFoundation.automaticallyWaitsToMinimizeStalling
import platform.AVFoundation.setAutomaticallyWaitsToMinimizeStalling
import platform.AVFoundation.audioTimePitchAlgorithm
import platform.AVFoundation.setAudioTimePitchAlgorithm
import platform.AVFoundation.valueWithCMTime
import kotlinx.cinterop.readValue
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusUnknown
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.AVQueuePlayer
import platform.AVFoundation.addBoundaryTimeObserverForTimes
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.defaultRate
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.removeTimeObserver
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setDefaultRate
import platform.AVFoundation.setRate
import platform.AVFoundation.timeControlStatus
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.kCMTimeZero
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSValue
import platform.darwin.NSObjectProtocol
import platform.darwin.dispatch_get_main_queue

/**
 * The AVFoundation player under [PlayerCore]: an AVQueuePlayer over the files (the next file is prepared while one plays,
 * so a book goes on without a gap), rate = speed with the spectral time-pitch algorithm, the audio session set for spoken
 * audio, interruptions and route changes turned into [TransportEvents]. Main thread only.
 */
internal class AvTransport : Transport {
    override var events: TransportEvents? = null

    private val player = AVQueuePlayer()
    private var urls: List<NSURL> = emptyList()
    /** The files from [base] on, as the queue holds them; the queue drops each one the player is done with. */
    private var queue: List<AVPlayerItem> = emptyList()
    private var base = 0
    override var index = 0
        private set
    private var seeking = -1L
    private var wanted = false
    private var suppressed = false
    private var finished = false
    private var broken = false
    private var rate = 1f
    private var volumeNow = 1f
    private val lengths = HashMap<Int, Long>()
    private var lastPosition = 0L
    private var watchIndex = -1
    private var watchMs = -1L
    private var boundary: Any? = null
    private val tokens = ArrayList<NSObjectProtocol>()

    init {
        // Spoken audio: the book is paused, not mixed, when another app speaks, and it is played on with the screen locked.
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, mode = AVAudioSessionModeSpokenAudio, options = 0uL, error = null)
        player.automaticallyWaitsToMinimizeStalling = false
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        tokens += center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, null, main) { n -> itemEnded(n) }
        tokens += center.addObserverForName(AVPlayerItemFailedToPlayToEndTimeNotification, null, main) { n -> itemFailed(n) }
        tokens += center.addObserverForName(AVAudioSessionInterruptionNotification, null, main) { n -> interruption(n) }
        tokens += center.addObserverForName(AVAudioSessionRouteChangeNotification, null, main) { n -> routeChanged(n) }
    }

    // ---------- The state ----------

    override val itemCount: Int get() = urls.size

    override val positionMs: Long
        get() {
            if (seeking >= 0) return seeking
            if (finished) return lengths[index] ?: lastPosition
            if (queue.isEmpty()) return lastPosition
            val s = CMTimeGetSeconds(player.currentTime())
            if (s.isNaN() || s.isInfinite() || s < 0) return lastPosition
            lastPosition = (s * 1000.0).toLong()
            return lastPosition
        }

    override val durationMs: Long
        get() {
            val item = currentItem()
            if (item != null) {
                val s = CMTimeGetSeconds(item.duration)
                if (!s.isNaN() && !s.isInfinite() && s > 0) lengths[index] = (s * 1000.0).toLong()
            }
            return lengths[index] ?: -1L
        }

    override val playWhenReady: Boolean get() = wanted
    override val isPlaying: Boolean get() = wanted && !suppressed && !finished && !broken && queue.isNotEmpty()
    override val ended: Boolean get() = finished
    override val buffering: Boolean
        get() = isPlaying && (currentItem()?.status == AVPlayerItemStatusUnknown ||
            player.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate)
    override val speed: Float get() = rate
    override val volume: Float get() = volumeNow

    /** The file of the current index, from our own queue: the player lets go of an item that failed. */
    private fun currentItem(): AVPlayerItem? = queue.getOrNull(index - base)

    // ---------- Commands ----------

    override fun setSpeed(value: Float) {
        rate = value
        player.defaultRate = value
        // Setting the rate starts the player: only while it plays.
        if (isPlaying) player.rate = value
    }

    override fun setVolume(value: Float) {
        volumeNow = value
        player.volume = value
    }

    override fun load(uris: List<String>, index: Int, positionMs: Long) {
        wanted = false
        suppressed = false
        finished = false
        broken = false
        lengths.clear()
        // A file that cannot be found is still an item (one that fails), so the files keep their numbers.
        urls = uris.map { AudioUris.url(it) ?: NSURL.fileURLWithPath("/libri-no-such-file") }
        rebuild(index.coerceIn(0, urls.size - 1), positionMs)
    }

    override fun play() {
        if (urls.isEmpty()) return
        // A player let go of its files by a failure or the end is made ready again where it stood.
        if (broken || finished || queue.isEmpty()) {
            val at = if (finished) 0L else positionMs
            wanted = true
            rebuild(index, at)
        }
        wanted = true
        suppressed = false
        activate()
        player.play()
    }

    override fun pause() {
        wanted = false
        suppressed = false
        player.pause()
    }

    override fun seekTo(index: Int, positionMs: Long) {
        if (urls.isEmpty()) return
        val target = index.coerceIn(0, urls.size - 1)
        if (target == this.index && queue.isNotEmpty() && !finished && !broken) {
            seekInPlace(positionMs)
        } else {
            rebuild(target, positionMs)
        }
    }

    override fun clear() {
        wanted = false
        suppressed = false
        finished = false
        broken = false
        player.pause()
        player.removeAllItems()
        removeBoundary()
        urls = emptyList()
        queue = emptyList()
        lengths.clear()
        seeking = -1L
        lastPosition = 0L
        index = 0
    }

    override fun watch(index: Int, ms: Long) {
        watchIndex = index
        watchMs = ms
        applyWatch()
    }

    override fun check() {
        if (broken || queue.isEmpty()) return
        val item = currentItem() ?: return
        if (item.status != AVPlayerItemStatusFailed) return
        fail(item.error)
    }

    override fun release() {
        val center = NSNotificationCenter.defaultCenter
        for (t in tokens) center.removeObserver(t)
        tokens.clear()
        clear()
    }

    // ---------- The queue ----------

    private fun makeItem(url: NSURL): AVPlayerItem = AVPlayerItem.playerItemWithURL(url).also {
        it.audioTimePitchAlgorithm = AVAudioTimePitchAlgorithmSpectral
    }

    /** The files from `from` on in a new queue, the first at `positionMs`; plays on when it was playing. */
    private fun rebuild(from: Int, positionMs: Long) {
        removeBoundary()
        player.removeAllItems()
        base = from
        index = from
        finished = false
        broken = false
        queue = urls.drop(from).map { makeItem(it) }
        var after: AVPlayerItem? = null
        for (item in queue) {
            player.insertItem(item, afterItem = after)
            after = item
        }
        player.defaultRate = rate
        player.volume = volumeNow
        lastPosition = positionMs
        seekInPlace(positionMs)
        applyWatch()
        if (wanted && !suppressed) {
            activate()
            player.play()
        }
    }

    private fun seekInPlace(positionMs: Long) {
        val at = maxOf(0L, positionMs)
        seeking = at
        lastPosition = at
        player.seekToTime(CMTimeMake(at, 1000), toleranceBefore = kCMTimeZero.readValue(), toleranceAfter = kCMTimeZero.readValue()) { _ ->
            // A seek that came after this one has put its own place in `seeking`.
            if (seeking == at) seeking = -1L
        }
    }

    private fun applyWatch() {
        removeBoundary()
        if (watchMs < 0 || watchIndex != index || queue.isEmpty()) return
        val time = NSValue.valueWithCMTime(CMTimeMake(watchMs, 1000))
        boundary = player.addBoundaryTimeObserverForTimes(listOf(time), dispatch_get_main_queue()) {
            // Only the file it was asked for: the next file's same place is not this chapter's end.
            if (watchIndex == index) events?.boundary()
        }
    }

    private fun removeBoundary() {
        boundary?.let { player.removeTimeObserver(it) }
        boundary = null
    }

    private fun activate() {
        AVAudioSession.sharedInstance().setActive(true, error = null)
    }

    // ---------- What the system tells ----------

    private fun itemEnded(n: NSNotification?) {
        val item = n?.`object` as? AVPlayerItem ?: return
        val at = queue.indexOf(item)
        if (at < 0) return
        val file = base + at
        if (file != index) return
        lengths[file] = lengths[file] ?: positionMs
        if (file < urls.size - 1) {
            index = file + 1
            lastPosition = 0L
            applyWatch()
            events?.itemChanged(true)
        } else {
            finished = true
            player.pause()
            events?.ended()
        }
    }

    private fun itemFailed(n: NSNotification?) {
        val item = n?.`object` as? AVPlayerItem ?: return
        if (broken || !queue.contains(item)) return
        fail(n.userInfo?.get("AVPlayerItemFailedToPlayToEndTimeErrorKey") as? NSError ?: item.error)
    }

    private fun fail(error: NSError?) {
        broken = true
        player.pause()
        val code = error?.code ?: 0L
        val domain = error?.domain ?: ""
        // AVPlayer reports a missing file as a generic -11800 with the cause buried; the file itself is asked (not there, or no
        // leave to read it, as Android's file-not-found and no-permission), then the codes -1100, -1102 and Cocoa's.
        val path = urls.getOrNull(index)?.takeIf { it.fileURL }?.path
        val unreadable = path != null && !NSFileManager.defaultManager.isReadableFileAtPath(path)
        val notThere = unreadable ||
            (domain == "NSURLErrorDomain" && (code == -1100L || code == -1102L)) ||
            (domain == "NSCocoaErrorDomain" && (code == 260L || code == 257L || code == 4L))
        // AVErrorFileFormatNotRecognized, AVErrorFileFailedToParse, AVErrorDecoderNotFound, AVErrorDecoderTemporarilyUnavailable.
        val unsupported = domain == "AVFoundationErrorDomain" && (code == -11828L || code == -11829L || code == -11833L || code == -11834L)
        events?.failed(notThere, unsupported)
    }

    private fun interruption(n: NSNotification?) {
        val info = n?.userInfo ?: return
        val type = (info[AVAudioSessionInterruptionTypeKey] as? NSNumber)?.unsignedLongValue ?: return
        if (type == AVAudioSessionInterruptionTypeBegan) {
            // Another app took the audio: the system has paused the player; playing is still wanted.
            if (wanted && !suppressed) {
                suppressed = true
                player.pause()
                events?.suppressedChanged(true)
            }
        } else if (suppressed) {
            val options = (info[AVAudioSessionInterruptionOptionKey] as? NSNumber)?.unsignedLongValue ?: 0uL
            suppressed = false
            if (options and AVAudioSessionInterruptionOptionShouldResume != 0uL) {
                activate()
                if (!finished && !broken) player.play()
            } else {
                // Given back with no leave to go on: paused, as when the audio focus is lost for good.
                wanted = false
                player.pause()
            }
            events?.suppressedChanged(false)
        }
    }

    /** Headphones or a Bluetooth speaker gone: pause, as Android's becoming noisy. */
    private fun routeChanged(n: NSNotification?) {
        val reason = (n?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedLongValue ?: return
        if (reason == AVAudioSessionRouteChangeReasonOldDeviceUnavailable && wanted) {
            wanted = false
            player.pause()
            events?.noisy()
        }
    }
}
