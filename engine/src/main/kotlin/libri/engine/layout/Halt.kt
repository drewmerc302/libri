package libri.engine.layout

import libri.engine.port.*
import kotlin.jvm.JvmField

/** Asked by a layout as it goes: why it should stop now, or [GO]. Must stay cheap (a volatile read and the clock). */
fun interface Halt {
    fun why(): Int

    companion object {
        const val GO = 0
        /** No longer wanted: dropped, and nothing is said. */
        const val UNWANTED = 1
        /** One chapter took longer than [MOST_NS]: passed over as one that cannot be laid out. */
        const val TOO_LONG = 2
        /** How long one chapter's layout may take: 20 s. */
        const val MOST_NS = 20_000_000_000L
        val NEVER: Halt = Halt { GO }
    }
}

/** A layout stopped where it was by its [Halt]: `tooLong` when its time ran out, else it is no longer wanted. No trace is kept. */
class LayoutStopped(@JvmField val tooLong: Boolean) :
    QuietRuntimeException(if (tooLong) "the chapter took too long to lay out" else "the layout is no longer wanted")
