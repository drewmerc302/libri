package libri.core.reader

import libri.core.model.ReadingPosition
import libri.core.port.*
import libri.engine.port.*

/*
 * Where the reader is in a book, stored per book in `positions`: cfi (an EPUB CFI, for every format), fraction (0 to 1),
 * chapter (its label) and updated (epoch ms).
 */

fun parsePosition(value: Any?): ReadingPosition? {
    val v = value as? Map<*, *> ?: return null
    val cfi = v["cfi"] as? String ?: return null
    if (!cfi.startsWith("epubcfi(")) return null
    val fraction = (v["fraction"] as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: 0.0
    return ReadingPosition(
        cfi = cfi,
        fraction = minOf(1.0, maxOf(0.0, fraction)),
        chapter = v["chapter"] as? String ?: "",
        updated = (v["updated"] as? Number)?.toLong() ?: 0L,
    )
}

fun positionFields(position: ReadingPosition): Map<String, Any?> =
    linkedMapOf("cfi" to position.cfi, "fraction" to position.fraction, "chapter" to position.chapter, "updated" to position.updated)

/** Timers, passed in: core makes no thread of its own. A callback may block (it saves). */
interface Timers {
    /** Calls `callback` once, `ms` from now; returns an id for clearTimeout. */
    fun setTimeout(callback: () -> Unit, ms: Long): Int
    fun clearTimeout(id: Int)
}

/**
 * Saves the latest position at most once per `delayMs`, and at once on `flush()`. `update` never waits; `flush` blocks
 * until every save asked for so far has finished. Saves run one at a time, in order.
 */
class PositionSaver(
    private val save: (position: ReadingPosition) -> Unit,
    private val delayMs: Long = 1000,
    private val timers: Timers,
) {
    private val state = Any()
    /** Held while a save runs. */
    private val saving = Any()
    private var pending: ReadingPosition? = null
    private var timer: Int? = null

    fun update(position: ReadingPosition) {
        synchronized(state) {
            pending = position
            if (timer == null) {
                timer = timers.setTimeout({
                    synchronized(state) { timer = null }
                    flush()
                }, delayMs)
            }
        }
    }

    fun flush() {
        synchronized(saving) {
            val position = synchronized(state) {
                timer?.let { timers.clearTimeout(it) }
                timer = null
                pending.also { pending = null }
            } ?: return
            try {
                save(position)
            } catch (error: Exception) {
                System.err.println("Saving the reading position failed: $error")
            }
        }
    }
}
