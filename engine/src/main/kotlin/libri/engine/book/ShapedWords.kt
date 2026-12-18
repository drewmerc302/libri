package libri.engine.book

import libri.engine.port.*

/** The words shaped for one book ([Reader.shapedWords]), handed to the next reader of the same book. */
class ShapedWords internal constructor(internal val text: SharedText) {
    /** About how much they hold. */
    val bytes: Long get() = text.wordsKept * BYTES_A_WORD

    private companion object {
        const val BYTES_A_WORD = 230L
    }
}
