@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPChangePlaybackRateCommandEvent
import platform.MediaPlayer.MPMediaItemArtwork
import platform.MediaPlayer.MPMediaItemPropertyAlbumTitle
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyArtwork
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyDefaultPlaybackRate
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPNowPlayingPlaybackStatePaused
import platform.MediaPlayer.MPNowPlayingPlaybackStatePlaying
import platform.MediaPlayer.MPNowPlayingPlaybackStateStopped
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.UIKit.UIImage
import kotlin.math.abs

/** What the lock screen's and the headset's buttons do; each runs on the main thread. */
internal interface RemoteHandler {
    fun play()
    fun pause()
    fun toggle()
    fun skip(deltaMs: Long)
    fun previous()
    fun next()
    /** A place in the current file, from the lock screen's scrubber. */
    fun seekInFile(positionMs: Long)
    fun speed(rate: Float)
}

/**
 * The lock screen, Control Center and headset: MPNowPlayingInfoCenter (title, author, chapter or file, elapsed, length,
 * rate, artwork) and MPRemoteCommandCenter (play, pause, toggle, skip 10 s back and on, previous and next, the scrubber,
 * the rate), where Android has a MediaSession and its notification. Main thread.
 */
internal class NowPlaying(private val handler: RemoteHandler) {
    /** The picture of an audiobook (its id), as the file layer keeps covers; null for none. */
    var artworkOf: ((String) -> ByteArray?)? = null

    private val center = MPNowPlayingInfoCenter.defaultCenter()
    private var shownKey = ""
    private var shownElapsed = 0.0
    private var shownAt = 0L
    private var shownPlaying = false
    private var shownRate = 1.0
    private var artworkId: String? = null
    private var artwork: MPMediaItemArtwork? = null
    private var attached = false

    private fun attach() {
        if (attached) return
        attached = true
        val c = MPRemoteCommandCenter.sharedCommandCenter()
        c.playCommand.addTargetWithHandler { _ -> handler.play(); MPRemoteCommandHandlerStatusSuccess }
        c.pauseCommand.addTargetWithHandler { _ -> handler.pause(); MPRemoteCommandHandlerStatusSuccess }
        c.togglePlayPauseCommand.addTargetWithHandler { _ -> handler.toggle(); MPRemoteCommandHandlerStatusSuccess }
        c.skipForwardCommand.preferredIntervals = listOf(PlayerCore.SEEK_STEP_MS / 1000.0)
        c.skipBackwardCommand.preferredIntervals = listOf(PlayerCore.SEEK_STEP_MS / 1000.0)
        c.skipForwardCommand.addTargetWithHandler { _ -> handler.skip(PlayerCore.SEEK_STEP_MS); MPRemoteCommandHandlerStatusSuccess }
        c.skipBackwardCommand.addTargetWithHandler { _ -> handler.skip(-PlayerCore.SEEK_STEP_MS); MPRemoteCommandHandlerStatusSuccess }
        c.nextTrackCommand.addTargetWithHandler { _ -> handler.next(); MPRemoteCommandHandlerStatusSuccess }
        c.previousTrackCommand.addTargetWithHandler { _ -> handler.previous(); MPRemoteCommandHandlerStatusSuccess }
        c.changePlaybackPositionCommand.addTargetWithHandler { e ->
            val at = (e as? MPChangePlaybackPositionCommandEvent)?.positionTime
            if (at != null) handler.seekInFile((at * 1000.0).toLong())
            MPRemoteCommandHandlerStatusSuccess
        }
        c.changePlaybackRateCommand.supportedPlaybackRates = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0)
        c.changePlaybackRateCommand.addTargetWithHandler { e ->
            val rate = (e as? MPChangePlaybackRateCommandEvent)?.playbackRate
            if (rate != null) handler.speed(rate)
            MPRemoteCommandHandlerStatusSuccess
        }
    }

    /** Puts the player's state on the lock screen; cheap to call often (it writes only what changed or drifted). */
    fun refresh(core: PlayerCore) {
        val s = core.stateOf()
        val request = core.request
        if (request == null || s.count == 0) {
            if (shownKey.isNotEmpty()) clear()
            return
        }
        attach()
        val file = request.items.getOrNull(s.index)
        val chapters = request.chapters
        val chapter = if (chapters.isEmpty()) null else chapters.lastOrNull { it.startMs <= s.positionMs } ?: chapters.first()
        val title = (chapter?.title ?: file?.title).orEmpty().ifEmpty { request.title }
        val duration = if (s.durationMs >= 0) s.durationMs / 1000.0 else 0.0
        val rate = s.speed.toDouble()
        val key = "${request.id}|$title|${s.index}|$duration|${s.playing}|$rate"
        val elapsed = s.positionMs / 1000.0
        val now = DeviceClock.elapsedMs()
        // The system moves the elapsed time on by itself while it plays: a write only when it has drifted (a seek).
        val expected = shownElapsed + if (shownPlaying) (now - shownAt) / 1000.0 * shownRate else 0.0
        if (key == shownKey && abs(expected - elapsed) < DRIFT_S) return
        shownKey = key
        shownElapsed = elapsed
        shownAt = now
        shownPlaying = s.playing
        shownRate = rate

        if (artworkId != request.id) {
            artworkId = request.id
            artwork = artworkOf?.invoke(request.id)?.let { artworkOfBytes(it) }
        }
        val info = HashMap<Any?, Any?>()
        info[MPMediaItemPropertyTitle] = title
        info[MPMediaItemPropertyArtist] = request.author
        info[MPMediaItemPropertyAlbumTitle] = request.title
        info[MPMediaItemPropertyPlaybackDuration] = duration
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = elapsed
        info[MPNowPlayingInfoPropertyPlaybackRate] = if (s.playing) rate else 0.0
        info[MPNowPlayingInfoPropertyDefaultPlaybackRate] = rate
        artwork?.let { info[MPMediaItemPropertyArtwork] = it }
        center.nowPlayingInfo = info
        center.playbackState = if (s.playing) MPNowPlayingPlaybackStatePlaying else MPNowPlayingPlaybackStatePaused
    }

    fun clear() {
        shownKey = ""
        artworkId = null
        artwork = null
        center.nowPlayingInfo = null
        center.playbackState = MPNowPlayingPlaybackStateStopped
    }

    private fun artworkOfBytes(bytes: ByteArray): MPMediaItemArtwork? {
        val image = UIImage.imageWithData(bytes.toNSData()) ?: return null
        return MPMediaItemArtwork(boundsSize = image.size) { _ -> image }
    }

    private companion object {
        const val DRIFT_S = 1.5
    }
}

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.toULong()) }
