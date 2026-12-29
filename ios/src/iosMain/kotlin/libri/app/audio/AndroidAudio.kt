@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import android.content.Context
import libri.core.platform.Audio
import libri.core.platform.HeardTime
import libri.core.platform.OpenRequest
import libri.core.platform.PlayerState
import libri.core.platform.SavedPosition
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSThread
import platform.Foundation.NSTimer
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIApplicationWillTerminateNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * The Audio interface for the screens on iOS: [PlayerCore] (what Android's PlaybackService does) over an AVQueuePlayer
 * ([AvTransport]), with the lock screen and headset buttons ([NowPlaying]). Same class, constructor and public members as
 * the Android one (app/.../audio/AndroidAudio.kt, which is not compiled for iOS). Android keeps the player in a service
 * of its own; here it lives in the process, which keeps playing with the screen locked through the `audio` background
 * mode. Commands act at once on the main thread; from another thread they are passed to the main thread and answer with
 * the state as last known.
 */
class AndroidAudio internal constructor(
    @Suppress("unused") private val context: Context?,
    private val core: PlayerCore,
    makeNowPlaying: ((RemoteHandler) -> NowPlaying?)?,
) : Audio {
    constructor(context: Context) : this(context, PlayerCore(AvTransport(), UserDefaultsStore(), DeviceClock), { NowPlaying(it) })

    private val listeners = ArrayList<(PlayerState) -> Unit>()
    @kotlin.concurrent.Volatile private var last: PlayerState = IDLE
    /** The last state sent: nothing is sent again while it stays the same (paused, stopped). */
    private var lastSent = ""
    /** The app is in the background: nothing is sent to the screens until it is back. */
    private var away = false
    private var timer: NSTimer? = null
    private var ticks = 0

    /** The lock screen's picture of an audiobook (its id), as the file layer keeps covers; null for none. Hook for the file layer. */
    var artworkOf: ((String) -> ByteArray?)?
        get() = media?.artworkOf
        set(value) { media?.artworkOf = value }

    /** The library's record of the audiobook playing (Android's ListenKeeper): its place, speed and the time heard. Hook for the shared sources. */
    internal var keeper: Keeper?
        get() = core.keeper
        set(value) { core.keeper = value }

    /** Said when a file would not play and no screen listens ([onTrouble] is null): Android shows the app's message. Hook for the shared sources. */
    internal var sayStopped: ((bookTitle: String) -> Unit)? = null

    private val media: NowPlaying? = makeNowPlaying?.invoke(object : RemoteHandler {
        override fun play() = onMain { play() }
        override fun pause() = onMain { pause() }
        override fun toggle() = onMain { if (core.stateOf().playing) pause() else play() }
        override fun skip(deltaMs: Long) = onMain { skip(deltaMs, -1) }
        override fun previous() = onMain { core.previous(); afterCommand() }
        override fun next() = onMain { core.next(); afterCommand() }
        override fun seekInFile(positionMs: Long) = onMain { seek(positionMs, -1) }
        override fun speed(rate: Float) = onMain { setSpeed(rate) }
    })

    init {
        PlaybackService.instance = this
        core.onChanged = { afterCommand() }
        core.onFailure = { id, index, notThere, unsupported -> troubled(id, index, notThere, unsupported) }
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        // Where the listener was is written when the app leaves the screen or ends, not only each minute.
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, main) { _ ->
            away = true
            core.flush()
        }
        center.addObserverForName(UIApplicationWillResignActiveNotification, null, main) { _ -> core.flush() }
        center.addObserverForName(UIApplicationWillTerminateNotification, null, main) { _ -> core.flush() }
        center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, main) { _ ->
            away = false
            lastSent = ""
            afterCommand()
        }
    }

    private fun onMain(block: AndroidAudio.() -> Unit) {
        if (NSThread.isMainThread) block() else dispatch_async(dispatch_get_main_queue()) { block() }
    }

    /** Runs a command on the player: the state after it when on the main thread, else it is passed there and the answer is `guess`. */
    private fun command(guess: () -> PlayerState = { last }, block: () -> PlayerState): PlayerState {
        if (NSThread.isMainThread) {
            val state = block()
            last = state
            afterCommand()
            return state
        }
        dispatch_async(dispatch_get_main_queue()) {
            last = block()
            afterCommand()
        }
        return guess()
    }

    /** After anything that moved the player: the timer, the lock screen, the screens. */
    private fun afterCommand() {
        updateTimer()
        media?.refresh(core)
        push()
    }

    /** The core's tick (time heard, saves, sleep timer) and the screens' state, twice a second while something moves. */
    private fun updateTimer() {
        val wanted = core.wantsTicks()
        if (wanted && timer == null) {
            val t = NSTimer.timerWithTimeInterval(0.5, true) { _ ->
                core.tick()
                afterCommand()
            }
            NSRunLoop.mainRunLoop.addTimer(t, NSRunLoopCommonModes)
            timer = t
        } else if (!wanted && timer != null) {
            timer?.invalidate()
            timer = null
        }
    }

    private fun keyOf(s: PlayerState): String =
        "${s.id}|${s.playing}|${s.index}|${s.count}|${s.positionMs}|${s.durationMs}|${s.speed}|${s.sleepMs}|${s.sleepEndOfChapter}|${s.ended}|${s.buffering}"

    private fun push() {
        if (away || listeners.isEmpty()) return
        val state = core.stateOf()
        last = state
        val key = keyOf(state)
        if (key == lastSent) return
        lastSent = key
        for (l in listeners.toList()) l(state)
    }

    override fun open(request: OpenRequest): PlayerState {
        if (request.items.isEmpty()) throw IllegalArgumentException("This audiobook has no audio files.")
        val guess = PlayerState(request.id, false, request.startIndex.coerceIn(0, request.items.size - 1), request.items.size,
            maxOf(0L, request.startMs), -1, request.speed.coerceIn(0.5f, 3f), -1, false, false, true)
        last = guess
        trouble = null
        return command({ guess }) { core.open(request) }
    }

    override fun play(): PlayerState = command { core.play() }

    override fun pause(): PlayerState = command { core.pause() }

    override fun seek(positionMs: Long, index: Int): PlayerState = command { core.seek(positionMs, index) }

    /** ±ms within the current file, moving into the next or previous file of a playlist at the edges. */
    override fun skip(deltaMs: Long, previousMs: Long): PlayerState = command { core.skip(deltaMs, previousMs) }

    override fun setSpeed(rate: Float): PlayerState = command { core.setSpeed(rate) }

    override fun setSleepTimer(minutes: Int, endOfChapter: Boolean): PlayerState = command { core.setSleepTimer(minutes, endOfChapter) }

    override fun savedPosition(audiobookId: String): SavedPosition? = core.savedPosition(audiobookId)

    override fun rememberSpeed(audiobookId: String, speed: Float) = core.rememberSpeed(audiobookId, speed)

    override fun forget(audiobookId: String) = onMain { core.forget(audiobookId) }

    /** The audiobook the player holds, any thread. */
    val bookId: String? get() = core.request?.id

    /** An audiobook has more files: its saved place goes with its own file. Any thread. */
    fun moved(audiobookId: String, to: (Int) -> Int) = core.moved(audiobookId, to)

    /** The time heard since the last ask, by day, hour and audiobook. */
    override fun takeHeard(): List<HeardTime> = core.takeHeard(NSThread.isMainThread)

    override fun state(): PlayerState {
        if (NSThread.isMainThread) return core.stateOf().also { last = it }
        return last
    }

    override fun stop(): PlayerState = command {
        core.stop().also { media?.clear() }
    }

    /** Main thread. The state at once, then each change. */
    override fun onState(listener: (PlayerState) -> Unit): () -> Unit {
        listeners += listener
        lastSent = ""
        dispatch_async(dispatch_get_main_queue()) { push() }
        return {
            listeners -= listener
        }
    }

    /** The test hook: one tick of the player, as the timer's. */
    internal fun tickNow() {
        core.tick()
        afterCommand()
    }

    // ---------- A file that would not play ----------

    /** The player stopped on a file that would not open or play: the reader is told rather than left in silence. */
    class Trouble(val id: String?, val index: Int, val notThere: Boolean, val unsupported: Boolean = false)

    /** The last trouble, until another book is loaded. */
    @kotlin.concurrent.Volatile var trouble: Trouble? = null
        private set

    /** Told of each trouble, on the main thread, while the player screen shows; else a message says it. */
    var onTrouble: ((Trouble) -> Unit)? = null

    private fun troubled(id: String?, index: Int, notThere: Boolean, unsupported: Boolean) {
        val t = Trouble(id, index, notThere, unsupported)
        trouble = t
        val told = onTrouble
        if (told != null) told(t) else sayStopped?.invoke(core.request?.title ?: "")
    }

    internal companion object {
        private val IDLE = PlayerState(null, false, 0, 0, 0, -1, 1f, -1, false, false, false)
        /** Play on a book that is over plays this much of its end again. */
        const val REPLAY_END_MS = 30_000L
    }
}
