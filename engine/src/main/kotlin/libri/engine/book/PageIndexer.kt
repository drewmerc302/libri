package libri.engine.book

import libri.engine.port.*
import kotlin.concurrent.Volatile

import libri.engine.cache.PageIndex
import libri.engine.io.BookError
import libri.engine.layout.ChapterLayout
import libri.engine.layout.Halt
import libri.engine.layout.LayoutSpec
import libri.engine.layout.LayoutStopped
import libri.engine.text.Hyphenator
import libri.engine.xml.Name

/**
 * Lays out the chapters a page index lacks on the background threads, each worker a [BookSession] of its own, and hands
 * each chapter's page starts to the reading thread. A worker keeps its thread for about [SLICE_NS]; chapters laid out at
 * once hold at most [MOST_IN_FLIGHT] bytes. A chapter that cannot be laid out comes as [FAILED] (no pages, so the index
 * completes), one out of memory as [TOO_LARGE], one whose file could not be read as null. [stop] ends a run.
 */
internal class PageIndexer(
    private val book: TextBook,
    private val spec: LayoutSpec,
    private val text: SharedText,
    /** The book's pictures' sizes, shared by all its sessions. */
    private val pictureSizes: MutableMap<String, Long>,
    private val defaultFamily: String,
    private val hyphenator: Hyphenator,
    private val work: Work,
    /** The chapters to lay out, in the order they are begun. */
    private val chapters: IntArray,
    /** On the reading thread, for each chapter: its page starts ([PageIndex.startsOf]), or null when it could not be laid out. */
    private val done: (chapter: Int, starts: IntArray?) -> Unit,
) {
    @Volatile private var stopped = false

    // Under `this`.
    private var next = 0
    private var running = 0
    private var inFlight = 0L
    private var parked = 0
    private val idle = ArrayList<Worker>()

    // One worker at a time while the platform shapes one word at a time and chapters need many shaped.
    @Volatile private var alone = !text.parallel

    fun start() {
        repeat(maxOf(1, minOf(work.spare, chapters.size))) { work.background(::turn) }
    }

    fun stop() {
        stopped = true
    }

    /** One worker's turn on a background thread: chapters until the slice is used up, then back in the queue. */
    private fun turn() {
        val until = System.nanoTime() + SLICE_NS
        while (!stopped) {
            val chapter: Int
            val cost: Long
            val worker: Worker
            synchronized(this) {
                if (next >= chapters.size) return
                chapter = chapters[next]
                cost = book.chapterSize(chapter).coerceAtLeast(1L)
                if (running > 0 && (alone || inFlight + cost > MOST_IN_FLIGHT)) { parked++; return }
                next++
                running++
                inFlight += cost
                worker = if (idle.isEmpty()) Worker() else idle.removeAt(idle.size - 1)
            }
            val shapedBefore = text.shapes
            var lost = false
            val starts = try {
                worker.starts(chapter, cost)
            } catch (e: LayoutStopped) {
                if (e.tooLong) FAILED else null
            } catch (e: OutOfMemoryError) {
                // The worker goes with what it held, not back to the idle ones.
                lost = true
                TOO_LARGE
            } catch (e: Throwable) {
                val error = BookError.from(e) ?: throw e
                if (error.cause is IOException) null else FAILED
            }
            val again: Int
            synchronized(this) {
                running--
                inFlight -= cost
                if (!lost) idle.add(worker)
                // A chapter of a few words (a cover, a title page) says nothing about the rest.
                if (worker.words >= TELLING) alone = !text.parallel && (text.shapes - shapedBefore) * NEW_WORDS > worker.words
                again = if (alone) 0 else parked
                parked -= again
            }
            work.reading { if (!stopped) done(chapter, starts) }
            repeat(again) { work.background(::turn) }
            if (System.nanoTime() > until) { work.background(::turn); return }
        }
    }

    /** A session and a layout for one thread at a time. */
    private inner class Worker {
        private val session = BookSession(book, Name.interner(), text.workers, text.workers, defaultFamily, hyphenator, pictureSizes)
        private var layout = ChapterLayout()

        /** How many words the last chapter laid out has. */
        var words = 0

        fun starts(chapter: Int, cost: Long): IntArray {
            words = 0
            try {
                val until = System.nanoTime() + Halt.MOST_NS
                session.layout(chapter, spec, layout, halt = Halt { if (stopped) Halt.UNWANTED else if (System.nanoTime() > until) Halt.TOO_LONG else Halt.GO })
                words = layout.segCount
                return PageIndex.startsOf(layout)
            } finally {
                layout.clear() // lets go of the chapter's tree
                if (cost > BIG) layout = ChapterLayout() // and of the arrays a huge chapter grew
            }
        }
    }

    companion object {
        /** A chapter that cannot be laid out, handed over as a chapter of no pages (compared by identity). */
        val FAILED = IntArray(0)
        /** A chapter that ran out of memory as it was laid out: as [FAILED], and the reader tells the app its size. */
        val TOO_LARGE = IntArray(0)

        /** How long a worker keeps a background thread before letting other work have it. */
        private const val SLICE_NS = 50_000_000L

        /** The most chapter bytes laid out at once. */
        private const val MOST_IN_FLIGHT = 2L * 1024 * 1024

        /** A chapter whose layout is not kept for the next one. */
        private const val BIG = 512L * 1024

        /** One word in this many of a chapter newly shaped, and the next chapters are laid out by one worker. */
        private const val NEW_WORDS = 50

        /** The fewest words a chapter has for its count of new ones to decide how many workers lay out the next. */
        private const val TELLING = 200
    }
}
