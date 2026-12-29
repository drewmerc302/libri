@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import libri.core.audio.PlayerTick
import libri.core.audio.chapterStepTo
import libri.core.audio.heardInGap
import libri.core.audio.heardToEnd
import libri.core.audio.interruptionRewindMs
import libri.core.audio.nextChapterStart
import libri.core.audio.pauseRewindMs
import libri.core.platform.HeardTime
import libri.core.platform.OpenRequest
import libri.core.platform.PlayerState
import libri.core.platform.SavedPosition
import platform.Foundation.NSLock

/** "No chapter mark ahead": the chapter ends where the file does. */
internal const val END_OF_SOURCE = -1L

/**
 * The player under [PlayerCore], as ExoPlayer is under Android's PlaybackService: a playlist of files with a place in
 * it. Commands act at once on the main thread; what the player does by itself (a file ending, an interruption, a
 * boundary reached) comes back through [TransportEvents]. [AvTransport] is the AVFoundation one; tests use a fake.
 */
internal interface Transport {
    var events: TransportEvents?
    val itemCount: Int
    val index: Int
    val positionMs: Long
    /** Length of the current file, or -1 while unknown. */
    val durationMs: Long
    /** Playing is wanted (stays true through an interruption and at the end of the book, as ExoPlayer's playWhenReady). */
    val playWhenReady: Boolean
    /** Sound is coming out: wanted, and not interrupted, ended or failed. */
    val isPlaying: Boolean
    val ended: Boolean
    val buffering: Boolean
    val speed: Float
    val volume: Float
    fun setSpeed(value: Float)
    fun setVolume(value: Float)
    /** Loads the files ready but not playing, at a place; wanted-playing is off. */
    fun load(uris: List<String>, index: Int, positionMs: Long)
    fun play()
    fun pause()
    fun seekTo(index: Int, positionMs: Long)
    /** Lets go of the files (the book is closed). */
    fun clear()
    /** One boundary: [TransportEvents.boundary] once the place `ms` of file `index` is reached; ms below 0 for none. */
    fun watch(index: Int, ms: Long)
    /** Called on each tick: the transport looks for a file that would not play. */
    fun check()
    fun release()
}

internal interface TransportEvents {
    /** The player went on to the next file by itself. */
    fun itemChanged(auto: Boolean)
    /** The last file ended. */
    fun ended()
    /** Another app (a call, Siri) took the audio (true), or gave it back (false; playing wanted may have ended with it). */
    fun suppressedChanged(suppressed: Boolean)
    /** The headphones were pulled out: the player paused itself (Android's becoming noisy). */
    fun noisy()
    fun failed(notThere: Boolean, unsupported: Boolean)
    fun boundary()
}

/** Where the places, speeds and pauses are kept: Android's SharedPreferences "booksmith_audio". */
internal interface Store {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun getLong(key: String): Long
    fun putLong(key: String, value: Long)
    fun remove(key: String)
}

internal interface Clock {
    /** A monotonic ms clock that counts the time the device sleeps (Android's elapsedRealtime). */
    fun elapsedMs(): Long
    /** Wall clock, ms since 1970. */
    fun wallMs(): Long
    /** The local day, "2026-11-21". */
    fun day(): String
    /** The local hour, 0 to 23. */
    fun hour(): Int
}

/** Where an audiobook is: its file, the place in it, and the file's length (-1 while not known). */
internal class Place(val id: String, val index: Int, val positionMs: Long, val durationMs: Long)

/** The library's record of the audiobook playing, kept up to date as Android's ListenKeeper does. */
internal interface Keeper {
    fun playing(place: Place)
    fun stopped(place: Place?)
    fun speed(id: String, speed: Float)
}

/**
 * PlaybackService's behavior without Android or AVFoundation in it: places kept as "pos:<id>" = "index:positionMs:speed",
 * the step back after a pause or an interruption, the sleep timer with its fade-out and "end of chapter", chapter steps
 * of a one-file book, time heard by day and hour, and the book's record kept up to date. Main thread only, except
 * [takeHeard].
 */
internal class PlayerCore(
    private val t: Transport,
    private val store: Store,
    private val clock: Clock,
) : TransportEvents {
    var keeper: Keeper? = null
    /** Something changed by itself (an event or a tick): the owner pushes the state, updates the lock screen, the timer. */
    var onChanged: (() -> Unit)? = null
    /** The player stopped on a file that would not open or play. */
    var onFailure: ((id: String?, index: Int, notThere: Boolean, unsupported: Boolean) -> Unit)? = null

    var bookId: String? = null
        private set
    /** The request the book was loaded with, for the names on the lock screen. */
    var request: OpenRequest? = null
        private set
    /** Chapter start times inside a single-file audiobook (M4B); empty for a playlist of files. */
    var chapterStarts = LongArray(0)
        private set
    private var sleepDeadline = 0L
    var sleepEndOfChapter = false
        private set
    /** The chapter stop armed: the file it is in, where it ends ([END_OF_SOURCE] for the file's end), where it is watched (-1: not). */
    private var armedIndex = -1
    private var armedEnd = END_OF_SOURCE
    private var armedAt = -1L
    private var lastSave = 0L
    private var interruptedAt = 0L
    private var pausedAt = 0L
    private var countedAt = 0L
    private var countedIndex = -1
    private var countedPositionMs = 0L
    private var played = false
    private var seenWhenReady = false
    private var seenPlaying = false

    private val heardLock = NSLock()
    private val heard = HashMap<String, Long>()

    init {
        t.events = this
    }

    // ---------- The state ----------

    fun stateOf(): PlayerState = PlayerState(
        id = bookId,
        playing = t.isPlaying,
        index = t.index,
        count = t.itemCount,
        positionMs = t.positionMs,
        durationMs = t.durationMs,
        speed = t.speed,
        sleepMs = sleepRemaining(),
        sleepEndOfChapter = sleepEndOfChapter,
        ended = t.ended,
        buffering = t.buffering,
    )

    /** Remaining sleep-timer time in ms, or -1 when no timer runs. */
    fun sleepRemaining(): Long = if (sleepDeadline == 0L) -1L else maxOf(0L, sleepDeadline - clock.elapsedMs())

    /** Whether the owner's timer should run: something moves, or a timer or a loading file wants a look. */
    fun wantsTicks(): Boolean = t.isPlaying || sleepDeadline > 0L || t.buffering

    private fun placeNow(): Place? {
        val id = bookId ?: return null
        if (t.itemCount == 0) return null
        return Place(id, t.index, t.positionMs, t.durationMs)
    }

    // ---------- Commands ----------

    fun open(request: OpenRequest): PlayerState {
        if (request.items.isEmpty()) throw IllegalArgumentException("This audiobook has no audio files.")
        val speed = request.speed.coerceIn(0.5f, 3f)
        // The book before is paused at once, while still the player's, so its place, pause and time heard are its own.
        count()
        pauseNow()
        savePosition()
        setBook(request.id, LongArray(request.chapters.size) { request.chapters[it].startMs })
        if (request.chosen) forgetPause()
        this.request = request
        val index = request.startIndex.coerceIn(0, request.items.size - 1)
        t.load(request.items.map { it.uri }, index, maxOf(0L, request.startMs))
        t.setSpeed(speed)
        armChapterStop()
        // A new file in the player is a transition for Android's service: the place is written down.
        savePosition()
        changed()
        return stateOf()
    }

    fun play(): PlayerState {
        if (t.itemCount == 0) return stateOf()
        backFromTheEnd()
        t.play()
        changed()
        return stateOf()
    }

    fun pause(): PlayerState {
        pauseNow()
        savePosition()
        return stateOf()
    }

    fun seek(positionMs: Long, index: Int): PlayerState {
        if (t.itemCount == 0) return stateOf()
        seekTo(if (index >= 0) index.coerceAtMost(t.itemCount - 1) else t.index, maxOf(0L, positionMs))
        return stateOf()
    }

    /** ±ms within the current file, moving into the next or previous file of a playlist at the edges. */
    fun skip(deltaMs: Long, previousMs: Long): PlayerState {
        if (t.itemCount == 0) return stateOf()
        val index = t.index
        val target = t.positionMs + deltaMs
        val duration = t.durationMs
        when {
            // Back across this file's start: as far before the previous file's end as the skip had left.
            target < 0 && index > 0 && previousMs > 0 -> seekTo(index - 1, maxOf(0L, previousMs + target))
            target < 0 -> seekTo(index, 0)
            duration >= 0 && target > duration && index < t.itemCount - 1 -> seekTo(index + 1, target - duration)
            duration >= 0 && target > duration -> seekTo(index, duration)
            else -> seekTo(index, target)
        }
        return stateOf()
    }

    fun setSpeed(rate: Float): PlayerState {
        val speed = rate.coerceIn(0.5f, 3f)
        t.setSpeed(speed)
        // Kept at once, with the book's record too.
        savePosition(speed)
        bookId?.let { keeper?.speed(it, speed) }
        return stateOf()
    }

    fun setSleepTimer(minutes: Int, endOfChapter: Boolean): PlayerState {
        if (minutes <= 0 && !endOfChapter) clearSleep() else setSleep(minutes.toFloat(), endOfChapter)
        return stateOf()
    }

    fun stop(): PlayerState {
        savePosition()
        // Paused first, while the files are still there: the record gets the place it stopped at.
        pauseNow()
        t.clear()
        armedIndex = -1
        changed()
        return stateOf()
    }

    /** The previous button of the lock screen: a chapter back in a one-file book with chapters, 10 s back in one file, else the file's start or the file before. */
    fun previous() {
        if (t.itemCount == 0) return
        when {
            chapterStarts.isNotEmpty() -> stepChapter(-1)
            t.itemCount == 1 -> skip(-SEEK_STEP_MS, -1)
            t.positionMs > MAX_SEEK_TO_PREVIOUS_MS || t.index == 0 -> seekTo(t.index, 0)
            else -> seekTo(t.index - 1, 0)
        }
    }

    fun next() {
        if (t.itemCount == 0) return
        when {
            chapterStarts.isNotEmpty() -> stepChapter(1)
            t.itemCount == 1 -> skip(SEEK_STEP_MS, -1)
            t.index < t.itemCount - 1 -> seekTo(t.index + 1, 0)
        }
    }

    // ---------- Places, speeds, time heard ----------

    fun savedPosition(id: String): SavedPosition? {
        val raw = store.getString("pos:$id") ?: return null
        val parts = raw.split(':')
        if (parts.size < 2) return null
        val index = parts[0].toIntOrNull() ?: return null
        val pos = parts[1].toLongOrNull() ?: return null
        val speed = parts.getOrNull(2)?.toFloatOrNull() ?: 1f
        return SavedPosition(index, pos, speed)
    }

    /** A speed for an audiobook the player does not hold now, kept with its remembered place (none: nothing). */
    fun rememberSpeed(id: String, speed: Float) {
        val saved = savedPosition(id) ?: return
        store.putString("pos:$id", "${saved.index}:${saved.positionMs}:$speed")
    }

    /** An audiobook has more files: its saved place goes with its own file. Any thread, the player not holding it. */
    fun moved(id: String, to: (Int) -> Int) {
        val saved = savedPosition(id) ?: return
        if (to(saved.index) != saved.index) store.putString("pos:$id", "${to(saved.index)}:${saved.positionMs}:${saved.speed}")
    }

    /** The audiobook is gone from Libri: its place and its pause forgotten, and the player, holding it still, writes it no more. */
    fun forget(id: String) {
        dropBook(id)
        store.remove("pos:$id")
        store.remove("paused:$id")
    }

    /** The time heard since the last ask, by day, hour and audiobook; any thread, the main one counts up to now first. */
    fun takeHeard(onMain: Boolean): List<HeardTime> {
        if (onMain) count()
        val taken = HashMap<String, Long>()
        heardLock.lock()
        try {
            taken.putAll(heard)
            heard.clear()
        } finally {
            heardLock.unlock()
        }
        val out = ArrayList<HeardTime>()
        for ((key, ms) in taken) {
            val parts = key.split('|', limit = 3)
            if (parts.size < 3) continue
            out += HeardTime(parts[0], parts[1].toIntOrNull() ?: 0, parts[2], ms)
        }
        return out
    }

    /** The place in the player's own memory, with `speed` (the one playing unless a new one was just chosen). */
    fun savePosition(speed: Float = t.speed) {
        val id = bookId ?: return
        if (t.itemCount == 0) return
        lastSave = clock.elapsedMs()
        store.putString("pos:$id", "${t.index}:${t.positionMs}:$speed")
    }

    private fun count() {
        val now = clock.elapsedMs()
        val id = bookId
        if (countedAt > 0L && id != null) {
            val gap = now - countedAt
            val ms = heardInGap(gap, t.isPlaying, t.index == countedIndex, t.positionMs - countedPositionMs, t.speed)
            if (ms > 0) {
                val key = "${clock.day()}|${clock.hour()}|$id"
                heardLock.lock()
                try {
                    heard[key] = (heard[key] ?: 0L) + ms
                } finally {
                    heardLock.unlock()
                }
            }
        }
        countedAt = if (t.isPlaying) now else 0L
        countedIndex = t.index
        countedPositionMs = t.positionMs
    }

    private fun setBook(id: String, starts: LongArray) {
        // The time played so far is the book before's.
        count()
        if (bookId != id) {
            played = false
            interruptedAt = 0L
            pausedAt = store.getLong("paused:$id")
            // A minutes timer is the listener's and runs on; the end of a chapter was the book before's.
            if (sleepEndOfChapter) {
                sleepEndOfChapter = false
                cancelChapterStop()
            }
        }
        bookId = id
        chapterStarts = starts.sortedArray()
    }

    private fun dropBook(id: String) {
        if (bookId != id) return
        count()
        bookId = null
        pausedAt = 0L
    }

    // ---------- Pause, the step back ----------

    private fun pauseNow() {
        if (t.playWhenReady) t.pause()
        changed()
    }

    private fun notePause() {
        val id = bookId ?: return
        pausedAt = clock.wallMs()
        store.putLong("paused:$id", pausedAt)
    }

    private fun forgetPause() {
        if (pausedAt == 0L) return
        pausedAt = 0L
        bookId?.let { store.remove("paused:$it") }
    }

    /** Going back a little after a pause or an interruption. */
    private fun rewind(ms: Long) {
        if (ms <= 0 || t.itemCount == 0) return
        seekTo(t.index, (t.positionMs - ms).coerceAtLeast(0L))
    }

    /**
     * The book was heard to its end: the place moved back to its last half minute, and true. Else nothing, and false.
     */
    private fun backFromTheEnd(): Boolean {
        if (!heardToEnd(stateOf())) return false
        val length = t.durationMs
        seekTo(t.index, if (length < 0) 0L else maxOf(0L, length - AndroidAudio.REPLAY_END_MS))
        return true
    }

    /** A seek of any kind: a place chosen while paused is kept and starts with no step back; the chapter to stop at is re-armed. */
    private fun seekTo(index: Int, positionMs: Long) {
        t.seekTo(index, positionMs)
        if (!t.playWhenReady) {
            forgetPause()
            savePosition()
        }
        armChapterStop()
        changed()
    }

    // ---------- What the player does by itself, as PlaybackService's listener ----------

    /** Compares what the player is doing with what was last seen, and acts on each change (PlaybackService.PlayerListener). */
    private fun changed() {
        val wanted = t.playWhenReady
        if (wanted != seenWhenReady) {
            seenWhenReady = wanted
            whenReadyChanged(wanted)
        }
        val playing = t.isPlaying
        if (playing != seenPlaying) {
            seenPlaying = playing
            playingChanged(playing)
        }
    }

    private fun whenReadyChanged(wanted: Boolean) {
        // A sleep timer that ran out while paused is over before this play starts.
        if (wanted && sleepDeadline > 0L && sleepDeadline <= clock.elapsedMs()) clearSleep()
        if (!wanted) {
            notePause()
        } else if (pausedAt > 0) {
            val away = clock.wallMs() - pausedAt
            forgetPause()
            if (away > 0) rewind(pauseRewindMs(away))
        }
    }

    private fun playingChanged(playing: Boolean) {
        count()
        savePosition()
        if (playing) {
            played = true
            rememberLast()
        } else if (played) {
            // Paused, ended, stopped, failed: the record has the place it stopped at, and the time heard goes into the history.
            keeper?.stopped(placeNow())
        }
    }

    private fun rememberLast() {
        val id = bookId ?: return
        if (store.getString("last") != id) store.putString("last", id)
    }

    override fun itemChanged(auto: Boolean) {
        if (sleepEndOfChapter && chapterStarts.isEmpty() && auto) {
            // A file of the playlist ended: that was the chapter (should its boundary not have come first).
            pauseNow()
            clearSleep()
        } else {
            armChapterStop()
        }
        savePosition()
        changed()
        onChanged?.invoke()
    }

    override fun ended() {
        // The book is over: no timer and no chapter end left waiting.
        clearSleep()
        changed()
        onChanged?.invoke()
    }

    override fun suppressedChanged(suppressed: Boolean) {
        if (suppressed) {
            interruptedAt = clock.elapsedMs()
        } else if (interruptedAt > 0) {
            val away = clock.elapsedMs() - interruptedAt
            interruptedAt = 0
            if (t.playWhenReady) rewind(interruptionRewindMs(away))
        }
        changed()
        onChanged?.invoke()
    }

    override fun noisy() {
        pauseNow()
        savePosition()
        onChanged?.invoke()
    }

    override fun failed(notThere: Boolean, unsupported: Boolean) {
        // A file that would not open stops the player; the owner tells the screens. The place stays.
        count()
        savePosition()
        changed()
        onChanged?.invoke()
        onFailure?.invoke(bookId, t.index, notThere, unsupported)
    }

    override fun boundary() {
        if (armedIndex == t.index && armedAt >= 0) chapterEnded(armedEnd)
        onChanged?.invoke()
    }

    // ---------- The sleep timer ----------

    /** minutes > 0 starts a timer; endOfChapter stops at the chapter's end; neither turns it off. */
    private fun setSleep(minutes: Float, endOfChapter: Boolean) {
        t.setVolume(1f)
        sleepEndOfChapter = endOfChapter
        sleepDeadline = if (!endOfChapter && minutes > 0f) clock.elapsedMs() + (minutes * 60_000).toLong() else 0L
        armChapterStop()
    }

    private fun clearSleep() {
        sleepDeadline = 0L
        sleepEndOfChapter = false
        cancelChapterStop()
        t.setVolume(1f)
    }

    private fun cancelChapterStop() {
        armedIndex = -1
        armedAt = -1L
        t.watch(-1, -1L)
    }

    /**
     * With "end of chapter": the player is asked to say when the chapter playing now ends (the next chapter mark in a
     * one-file book, else a moment before the file's end), armed again whenever the place moves or the file changes.
     */
    private fun armChapterStop() {
        cancelChapterStop()
        if (!sleepEndOfChapter || t.itemCount == 0) return
        val index = t.index
        val mark = if (chapterStarts.isNotEmpty()) nextChapterStart(chapterStarts, t.positionMs) else null
        val duration = t.durationMs
        armedIndex = index
        armedEnd = mark ?: END_OF_SOURCE
        // A file whose length is not known yet is armed at the next tick that knows it; a file's end that is not watched
        // is caught as the player goes on to the next file (itemChanged).
        armedAt = mark ?: if (duration > END_WATCH_BEFORE_MS * 2) duration - END_WATCH_BEFORE_MS else -1L
        if (armedAt >= 0) t.watch(index, armedAt)
    }

    /** Paused at the chapter's end, where Play goes on with no step back for the pause. */
    private fun chapterEnded(end: Long) {
        if (!sleepEndOfChapter) return
        pauseNow()
        forgetPause()
        clearSleep()
        if (end != END_OF_SOURCE && t.positionMs > end) seekTo(t.index, end)
    }

    /** A chapter back or on in a one-file audiobook (chapterStepTo). */
    private fun stepChapter(direction: Int) {
        chapterStepTo(chapterStarts, t.positionMs, direction)?.let { seekTo(t.index, it) }
    }

    // ---------- The tick ----------

    /** Every half second while [wantsTicks]: time heard, the place, the sleep timer and its fade, a file that would not play. */
    fun tick() {
        val now = clock.elapsedMs()
        t.check()
        count()
        if (t.isPlaying) {
            if (now - lastSave >= SAVE_EVERY_MS) savePosition()
            placeNow()?.let { keeper?.playing(it) }
        }
        if (sleepDeadline > 0L) {
            val left = sleepDeadline - now
            if (left <= 0L) {
                pauseNow()
                clearSleep()
            } else if (left < PlayerTick.FADE_MS) {
                t.setVolume((left.toFloat() / PlayerTick.FADE_MS).coerceIn(0.05f, 1f))
            }
        } else if (sleepEndOfChapter && armedAt < 0) {
            armChapterStop()
        }
        changed()
    }

    /**
     * The app is leaving the screen or being ended: the time heard so far is counted, the exact place written, and the
     * record told of it while playing (Android does this in PlaybackService.onTaskRemoved/onDestroy).
     */
    fun flush() {
        count()
        savePosition()
        if (t.isPlaying) placeNow()?.let { keeper?.playing(it) }
    }

    fun release() {
        count()
        savePosition()
        t.release()
    }

    companion object {
        /** The place saved this often while playing, and at every pause, file and stop. */
        const val SAVE_EVERY_MS = 60_000L
        /** Media3's previous goes to the file's start past this, else to the file before. */
        const val MAX_SEEK_TO_PREVIOUS_MS = 3_000L
        /** The seek back and on of the lock screen. */
        const val SEEK_STEP_MS = 10_000L
        /** A file's end is watched this long before it, as the player cannot always be told of its very end. */
        const val END_WATCH_BEFORE_MS = 80L
    }
}
