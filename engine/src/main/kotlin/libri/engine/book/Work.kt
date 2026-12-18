package libri.engine.book

import libri.engine.port.*

/**
 * Where work runs. The engine never makes a thread itself: the app hands it these, and a test hands it one that runs
 * everything at once, in order. The main thread draws what is ready and nothing else.
 */
interface Work {
    /** The reading thread: one task at a time, in order. The open book's [BookSession] lives on it. */
    fun reading(task: Runnable)

    /** Background threads: the page index, covers, a search. */
    fun background(task: Runnable)

    /** How many [background] threads there are: every core but the two left to the screen and the reading thread, at least two. */
    val spare: Int get() = maxOf(2, availableProcessors() - 2)

    /** The main thread: only to hand a finished result to the screen. */
    fun main(task: Runnable)

    /** The app's thread for drawing pictures of pages, one at a time, in order; the engine does not use it. */
    fun ink(task: Runnable) = background(task)
}
