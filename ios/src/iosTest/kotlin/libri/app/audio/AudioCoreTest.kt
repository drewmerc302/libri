@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import libri.core.platform.AudioItem
import libri.core.platform.ChapterMark
import libri.core.platform.OpenRequest
import libri.core.platform.PlayerState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A clock the tests move by hand. */
internal class FakeClock : Clock {
    var now = 1_000L
    var wall = 1_800_000_000_000L
    var day = "2026-11-21"
    var hour = 9
    override fun elapsedMs() = now
    override fun wallMs() = wall
    override fun day() = day
    override fun hour() = hour
}

internal class MapStore : Store {
    val map = HashMap<String, Any>()
    override fun getString(key: String) = map[key] as? String
    override fun putString(key: String, value: String) { map[key] = value }
    override fun getLong(key: String) = map[key] as? Long ?: 0L
    override fun putLong(key: String, value: Long) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}

/**
 * A player that plays as fast as the test says ([advance]): files of given lengths, a place, rate, boundaries, the
 * end of a file and of the book, an interruption: what AVQueuePlayer does, without a sound device.
 */
internal class FakeTransport(private val lengths: Map<String, Long>) : Transport {
    override var events: TransportEvents? = null
    private var files: List<String> = emptyList()
    override var index = 0
    private var pos = 0L
    private var wanted = false
    private var suppressed = false
    private var over = false
    private var rate = 1f
    private var vol = 1f
    private var watchIndex = -1
    private var watchAt = -1L
    var checked = 0

    private fun length(i: Int) = lengths[files[i]] ?: -1L
    override val itemCount get() = files.size
    override val positionMs get() = pos
    override val durationMs get() = if (files.isEmpty()) -1L else length(index)
    override val playWhenReady get() = wanted
    override val isPlaying get() = wanted && !suppressed && !over && files.isNotEmpty()
    override val ended get() = over
    override val buffering get() = false
    override val speed get() = rate
    override val volume get() = vol
    override fun setSpeed(value: Float) { rate = value }
    override fun setVolume(value: Float) { vol = value }
    override fun load(uris: List<String>, index: Int, positionMs: Long) {
        files = uris; this.index = index; pos = positionMs; wanted = false; suppressed = false; over = false
    }
    override fun play() {
        wanted = true; suppressed = false
        if (over) { over = false; index = 0; pos = 0 }
    }
    override fun pause() { wanted = false; suppressed = false }
    override fun seekTo(index: Int, positionMs: Long) { this.index = index; pos = positionMs; over = false }
    override fun clear() { files = emptyList(); wanted = false; index = 0; pos = 0; over = false }
    override fun watch(index: Int, ms: Long) { watchIndex = index; watchAt = ms }
    override fun check() { checked++ }
    override fun release() {}

    /** The player plays on for `realMs`, as the real one would: at `rate` times real time. */
    fun advance(realMs: Long) {
        var left = (realMs * rate).toLong()
        while (left > 0 && isPlaying) {
            val len = length(index)
            val room = len - pos
            val step = minOf(left, room)
            if (watchIndex == index && watchAt >= pos && watchAt < pos + step) {
                left -= watchAt - pos
                pos = watchAt
                watchAt = -1
                events?.boundary()
                continue
            }
            if (left < room) {
                pos += left
                left = 0
            } else {
                left -= room
                pos = len
                if (index < files.size - 1) {
                    index++
                    pos = 0
                    events?.itemChanged(true)
                } else {
                    over = true
                    events?.ended()
                }
            }
        }
    }

    fun interrupt() { if (wanted && !suppressed) { suppressed = true; events?.suppressedChanged(true) } }
    fun resumeAfterInterruption() { if (suppressed) { suppressed = false; events?.suppressedChanged(false) } }
    fun unplug() { if (wanted) { wanted = false; events?.noisy() } }
    fun fail(notThere: Boolean) { events?.failed(notThere, false) }
}

internal class RecordingKeeper : Keeper {
    val playing = ArrayList<Place>()
    val stopped = ArrayList<Place?>()
    val speeds = ArrayList<Pair<String, Float>>()
    override fun playing(place: Place) { playing += place }
    override fun stopped(place: Place?) { stopped += place }
    override fun speed(id: String, speed: Float) { speeds += id to speed }
}

class AudioCoreTest {
    private val clock = FakeClock()
    private val store = MapStore()
    private val lengths = mapOf("a" to 60_000L, "b" to 40_000L, "c" to 30_000L, "one" to 120_000L, "short" to 20_000L)
    private val transport = FakeTransport(lengths)
    private val keeper = RecordingKeeper()
    private val core = PlayerCore(transport, store, clock).also { it.keeper = keeper }

    private fun request(
        files: List<String>,
        id: String = "book",
        chapters: List<ChapterMark> = emptyList(),
        index: Int = 0,
        startMs: Long = 0,
        speed: Float = 1f,
        chosen: Boolean = false,
    ) = OpenRequest(id, "Title", "Author", files.map { AudioItem(it, "File $it") }, chapters, index, startMs, speed, chosen)

    /** Plays `ms` of real time in half-second steps, with the owner's tick after each. */
    private fun playFor(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(500L, left)
            clock.now += step
            clock.wall += step
            transport.advance(step)
            core.tick()
            left -= step
        }
    }

    private fun idle(ms: Long) {
        clock.now += ms
        clock.wall += ms
    }

    @Test fun openLoadsReadyButNotPlaying() {
        val s = core.open(request(listOf("a", "b"), index = 1, startMs = 5_000, speed = 1.5f))
        assertEquals("book", s.id)
        assertFalse(s.playing)
        assertEquals(1, s.index)
        assertEquals(2, s.count)
        assertEquals(5_000L, s.positionMs)
        assertEquals(40_000L, s.durationMs)
        assertEquals(1.5f, s.speed)
        // The place is written down at once, with the speed.
        assertEquals("1:5000:1.5", store.getString("pos:book"))
    }

    @Test fun playAdvancesAndPauseKeepsThePlace() {
        core.open(request(listOf("a", "b")))
        assertTrue(core.play().playing)
        playFor(10_000)
        assertEquals(10_000L, core.stateOf().positionMs)
        val paused = core.pause()
        assertFalse(paused.playing)
        playFor(5_000)
        assertEquals(10_000L, core.stateOf().positionMs)
        assertEquals("0:10000:1.0", store.getString("pos:book"))
        // The record was told of the place at the stop, and each half minute while playing.
        assertEquals(10_000L, keeper.stopped.last()?.positionMs)
    }

    @Test fun playGoesOnIntoTheNextFile() {
        core.open(request(listOf("a", "b")))
        core.play()
        playFor(65_000)
        val s = core.stateOf()
        assertEquals(1, s.index)
        assertEquals(5_000L, s.positionMs)
        assertTrue(s.playing)
    }

    @Test fun savedPositionRoundTripAfterStopAndNewInstance() {
        core.open(request(listOf("a", "b"), speed = 1.25f))
        core.play()
        playFor(70_000)
        core.stop()
        assertEquals(0, core.stateOf().count)
        val other = PlayerCore(FakeTransport(lengths), store, clock)
        val saved = assertNotNull(other.savedPosition("book"))
        assertEquals(1, saved.index)
        assertEquals(27_500L, saved.positionMs)
        assertEquals(1.25f, saved.speed)
        assertNull(other.savedPosition("another"))
        other.forget("book")
        assertNull(other.savedPosition("book"))
    }

    @Test fun flushWhilePlayingSavesTheExactPlaceForANewInstance() {
        core.open(request(listOf("a", "b")))
        core.play()
        playFor(20_000)
        // Only the open wrote a place so far: the minute's save has not come.
        assertEquals(0L, assertNotNull(core.savedPosition("book")).positionMs)
        core.flush()
        assertEquals(20_000L, assertNotNull(core.savedPosition("book")).positionMs)
        assertEquals(20_000L, keeper.playing.last().positionMs)
        val other = PlayerCore(FakeTransport(lengths), store, clock)
        val saved = assertNotNull(other.savedPosition("book"))
        assertEquals(0, saved.index)
        assertEquals(20_000L, saved.positionMs)
    }

    @Test fun seekWithinAndAcrossFiles() {
        core.open(request(listOf("a", "b", "c")))
        assertEquals(12_000L, core.seek(12_000, -1).positionMs)
        val s = core.seek(3_000, 2)
        assertEquals(2, s.index)
        assertEquals(3_000L, s.positionMs)
        assertEquals(0L, core.seek(-5, -1).positionMs)
    }

    @Test fun skipWithinAndAcrossFiles() {
        core.open(request(listOf("a", "b", "c"), index = 1, startMs = 10_000))
        assertEquals(20_000L, core.skip(10_000, -1).positionMs)
        assertEquals(10_000L, core.skip(-10_000, -1).positionMs)
        // Back across this file's start: 4 s before the end of the file before (60 s long) when 6 s were left to skip.
        core.seek(2_000, -1)
        val back = core.skip(-8_000, 60_000)
        assertEquals(0, back.index)
        assertEquals(54_000L, back.positionMs)
        // Without the length of the file before: to this file's start.
        core.seek(2_000, 1)
        val start = core.skip(-8_000, -1)
        assertEquals(1, start.index)
        assertEquals(0L, start.positionMs)
        // Forward past the end of this file: into the next, by what was left.
        core.seek(38_000, 1)
        val on = core.skip(10_000, -1)
        assertEquals(2, on.index)
        assertEquals(8_000L, on.positionMs)
        // Past the end of the last file: to its end.
        core.seek(25_000, 2)
        val end = core.skip(10_000, -1)
        assertEquals(2, end.index)
        assertEquals(30_000L, end.positionMs)
    }

    @Test fun speedChangeMovesFasterAndIsKept() {
        core.open(request(listOf("a")))
        core.play()
        val s = core.setSpeed(2f)
        assertEquals(2f, s.speed)
        playFor(10_000)
        assertEquals(20_000L, core.stateOf().positionMs)
        assertEquals(0.5f, core.setSpeed(0.1f).speed)
        assertEquals(3f, core.setSpeed(9f).speed)
        core.setSpeed(1.5f)
        assertEquals(1.5f, assertNotNull(core.savedPosition("book")).speed)
        assertEquals("book" to 1.5f, keeper.speeds.last())
    }

    @Test fun rememberSpeedKeepsThePlaceAndNeedsOne() {
        core.rememberSpeed("nobody", 2f)
        assertNull(core.savedPosition("nobody"))
        store.putString("pos:other", "3:4500:1.0")
        core.rememberSpeed("other", 1.75f)
        val saved = assertNotNull(core.savedPosition("other"))
        assertEquals(3, saved.index)
        assertEquals(4500L, saved.positionMs)
        assertEquals(1.75f, saved.speed)
    }

    @Test fun stepBackAfterAPauseGrowsWithThePause() {
        core.open(request(listOf("a")))
        core.play()
        playFor(30_000)
        core.pause()
        // Five seconds: no step back.
        idle(5_000)
        core.play()
        assertEquals(30_000L, core.stateOf().positionMs)
        core.pause()
        // Two minutes: eight seconds back (core's pauseRewindMs).
        idle(120_000)
        core.play()
        assertEquals(22_000L, core.stateOf().positionMs)
    }

    @Test fun aPlaceChosenWhilePausedStartsThereWithNoStepBack() {
        core.open(request(listOf("a")))
        core.play()
        playFor(30_000)
        core.pause()
        idle(10 * 60_000)
        core.seek(40_000, -1)
        core.play()
        assertEquals(40_000L, core.stateOf().positionMs)
    }

    @Test fun theStepBackOutlivesThePlayer() {
        core.open(request(listOf("a")))
        core.play()
        playFor(30_000)
        core.pause()
        idle(10 * 60_000)
        // A new player, the same store: the pause is remembered by the book.
        val other = PlayerCore(FakeTransport(lengths), store, clock)
        other.open(request(listOf("a"), startMs = 30_000))
        other.play()
        assertEquals(15_000L, other.stateOf().positionMs)
        // Chosen by the reader before loading: no step back.
        core.pause()
        idle(10 * 60_000)
        val third = PlayerCore(FakeTransport(lengths), store, clock)
        third.open(request(listOf("a"), startMs = 15_000, chosen = true))
        third.play()
        assertEquals(15_000L, third.stateOf().positionMs)
    }

    @Test fun interruptionGivesTheBookBackWithAShortStepBack() {
        core.open(request(listOf("a")))
        core.play()
        playFor(30_000)
        transport.interrupt()
        assertFalse(core.stateOf().playing)
        idle(30_000)
        transport.resumeAfterInterruption()
        // Away half a minute: eight seconds back.
        assertEquals(22_000L, core.stateOf().positionMs)
        assertTrue(core.stateOf().playing)
        // A moment's interruption, under a second and a half: none.
        playFor(5_000)
        transport.interrupt()
        idle(1_000)
        transport.resumeAfterInterruption()
        assertEquals(27_000L, core.stateOf().positionMs)
    }

    @Test fun headphonesPulledOutPause() {
        core.open(request(listOf("a")))
        core.play()
        playFor(3_000)
        transport.unplug()
        assertFalse(core.stateOf().playing)
        assertEquals("0:3000:1.0", store.getString("pos:book"))
    }

    @Test fun sleepTimerPausesAfterItsMinutesWithAFadeAtTheEnd() {
        core.open(request(listOf("one")))
        core.play()
        val set = core.setSleepTimer(1, false)
        assertTrue(set.sleepMs in 59_000..60_000)
        playFor(40_000)
        assertTrue(core.stateOf().playing)
        assertEquals(1f, transport.volume)
        // The last ten seconds fade out.
        playFor(15_000)
        assertTrue(transport.volume < 1f && transport.volume >= 0.05f, "volume ${transport.volume}")
        playFor(5_500)
        val s = core.stateOf()
        assertFalse(s.playing)
        assertEquals(-1L, s.sleepMs)
        assertEquals(1f, transport.volume)
    }

    @Test fun sleepTimerCanBeClearedAndAnExpiredOneDoesNotPauseTheNextPlay() {
        core.open(request(listOf("one")))
        core.play()
        core.setSleepTimer(1, false)
        assertEquals(-1L, core.setSleepTimer(0, false).sleepMs)
        playFor(70_000)
        assertTrue(core.stateOf().playing)
        // Set, then paused by hand while it runs out: the next play clears it instead of stopping at once.
        core.setSleepTimer(1, false)
        core.pause()
        idle(90_000)
        assertTrue(core.play().playing)
        assertEquals(-1L, core.stateOf().sleepMs)
    }

    @Test fun endOfChapterStopsAtTheNextChapterMarkOfAOneFileBook() {
        val chapters = listOf(ChapterMark("One", 0), ChapterMark("Two", 20_000), ChapterMark("Three", 50_000))
        core.open(request(listOf("one"), chapters = chapters, startMs = 5_000))
        core.play()
        assertTrue(core.setSleepTimer(0, true).sleepEndOfChapter)
        playFor(30_000)
        val s = core.stateOf()
        assertFalse(s.playing)
        assertEquals(20_000L, s.positionMs)
        assertFalse(s.sleepEndOfChapter)
        // Play goes on from the mark, with no step back for the pause.
        idle(10 * 60_000)
        core.play()
        assertEquals(20_000L, core.stateOf().positionMs)
        assertTrue(core.stateOf().playing)
    }

    @Test fun endOfChapterInAPlaylistStopsAtTheEndOfTheFile() {
        core.open(request(listOf("short", "b")))
        core.play()
        playFor(5_000)
        core.setSleepTimer(0, true)
        playFor(30_000)
        val s = core.stateOf()
        assertFalse(s.playing)
        assertEquals(0, s.index)
        assertTrue(s.positionMs in 19_900..20_000, "stopped at ${s.positionMs}")
        assertFalse(s.sleepEndOfChapter)
    }

    @Test fun chapterStopIsArmedAgainAfterASeek() {
        val chapters = listOf(ChapterMark("One", 0), ChapterMark("Two", 20_000), ChapterMark("Three", 50_000))
        core.open(request(listOf("one"), chapters = chapters))
        core.play()
        core.setSleepTimer(0, true)
        core.seek(30_000, -1)
        playFor(30_000)
        assertEquals(50_000L, core.stateOf().positionMs)
        assertFalse(core.stateOf().playing)
    }

    @Test fun previousAndNextStepByChapterInAOneFileBook() {
        val chapters = listOf(ChapterMark("One", 0), ChapterMark("Two", 20_000), ChapterMark("Three", 50_000))
        core.open(request(listOf("one"), chapters = chapters, startMs = 30_000))
        core.next()
        assertEquals(50_000L, core.stateOf().positionMs)
        // At a mark: the one before.
        core.previous()
        assertEquals(20_000L, core.stateOf().positionMs)
        // More than three seconds into a chapter: its own start.
        core.seek(30_000, -1)
        core.previous()
        assertEquals(20_000L, core.stateOf().positionMs)
        // Within three seconds of a mark: the one before.
        core.seek(21_000, -1)
        core.previous()
        assertEquals(0L, core.stateOf().positionMs)
    }

    @Test fun previousAndNextStepByFileInAPlaylist() {
        core.open(request(listOf("a", "b", "c"), index = 1, startMs = 10_000))
        core.previous()
        assertEquals(1, core.stateOf().index)
        assertEquals(0L, core.stateOf().positionMs)
        core.previous()
        assertEquals(0, core.stateOf().index)
        core.next()
        assertEquals(1, core.stateOf().index)
        core.next()
        core.next()
        assertEquals(2, core.stateOf().index)
    }

    @Test fun takeHeardCountsTheTimePlayedByDayHourAndBook() {
        core.open(request(listOf("a")))
        core.play()
        playFor(10_000)
        core.pause()
        clock.hour = 10
        core.play()
        playFor(4_000)
        val heard = core.takeHeard(true).sortedBy { it.hour }
        assertEquals(2, heard.size)
        assertEquals("2026-11-21", heard[0].day)
        assertEquals(9, heard[0].hour)
        assertEquals("book", heard[0].id)
        assertEquals(10_000L, heard[0].ms)
        assertEquals(10, heard[1].hour)
        assertEquals(4_000L, heard[1].ms)
        // Given once.
        assertTrue(core.takeHeard(true).isEmpty())
    }

    @Test fun playingAnEndedBookPlaysItsLastHalfMinuteAgain() {
        core.open(request(listOf("a", "b")))
        core.seek(30_000, 1)
        core.play()
        playFor(20_000)
        val s = core.stateOf()
        assertTrue(s.ended)
        assertFalse(s.playing)
        core.play()
        val again = core.stateOf()
        assertEquals(1, again.index)
        assertEquals(10_000L, again.positionMs)
        assertTrue(again.playing)
        assertFalse(again.ended)
    }

    @Test fun theBookIsOverClearsTheSleepTimer() {
        core.open(request(listOf("short")))
        core.play()
        core.setSleepTimer(30, false)
        playFor(21_000)
        assertTrue(core.stateOf().ended)
        assertEquals(-1L, core.stateOf().sleepMs)
    }

    @Test fun aFileThatWillNotPlayIsToldAndTheOwnerIsToldToo() {
        var told: List<Any?>? = null
        core.onFailure = { id, index, notThere, unsupported -> told = listOf(id, index, notThere, unsupported) }
        core.open(request(listOf("a", "b"), index = 1))
        core.play()
        transport.fail(true)
        assertEquals(listOf<Any?>("book", 1, true, false), told)
        // The place stays.
        assertEquals("1:0:1.0", store.getString("pos:book"))
    }

    @Test fun openingAnotherBookPausesTheFirstAtItsPlaceAndKeepsBothPlaces() {
        core.open(request(listOf("a"), id = "first"))
        core.play()
        playFor(12_000)
        core.open(request(listOf("b"), id = "second", startMs = 3_000))
        assertEquals("second", core.stateOf().id)
        assertFalse(core.stateOf().playing)
        assertEquals("0:12000:1.0", store.getString("pos:first"))
        assertEquals("0:3000:1.0", store.getString("pos:second"))
        assertEquals("first", keeper.stopped.last()?.id)
        // The twelve seconds are the first book's.
        assertEquals(listOf("first" to 12_000L), core.takeHeard(true).map { it.id to it.ms })
    }

    @Test fun theTickPollsThePlayerAndPlacesAreSavedEveryMinute() {
        core.open(request(listOf("one")))
        core.play()
        playFor(61_000)
        assertTrue(transport.checked > 100)
        // Written when a minute had passed since the last write.
        assertEquals("0:60000:1.0", store.getString("pos:book"))
        assertTrue(keeper.playing.isNotEmpty())
    }

    @Test fun stateFactsAreTheOnesTheScreensRead() {
        val s: PlayerState = core.open(request(listOf("a")))
        assertEquals(-1L, s.sleepMs)
        assertFalse(s.sleepEndOfChapter)
        assertFalse(s.ended)
        assertFalse(s.buffering)
        assertFalse(core.wantsTicks())
        core.play()
        assertTrue(core.wantsTicks())
    }
}
