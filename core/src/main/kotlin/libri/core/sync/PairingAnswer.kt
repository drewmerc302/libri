package libri.core.sync

import libri.core.port.*
import libri.engine.port.*

/**
 * A pairing from its third place on, as its card follows it. At the third place nothing later refuses the pair, so it is
 * kept then ([answer]) while the search goes on for the last places; the card stays until that search ends. The pair
 * kept at the answer stands whatever ends the search after it; only a failed save leaves no pair, and then the search
 * stops ([stops]). Told from the sync thread, the store's and the main thread.
 */
class PairingAnswer {
    enum class Card {
        /** As before the answer, also while the pair is on its way to the store: its key calls the pairing off. */
        MATCHING,
        /** Paired, and finding the last places: its key calls the rest off. */
        FINISHING,
        /** Paired, for a few seconds, then the card leaves. */
        PAIRED,
        /** The pair could not be kept, for a few seconds, then the card leaves. */
        WENT_WRONG,
        /** The card leaves and says nothing: called off before the answer, or unpaired since it. */
        GONE,
    }

    /** How the search after the answer ended. */
    enum class End {
        /** Ran its course, or to its minute, and the pair was kept again with all it found. */
        KEPT,
        /** Stopped before its end, or its last save failed: the pair stands as kept at the answer. */
        STANDS,
        /** Unpaired or removed between the answer and the end: nothing is kept. */
        UNPAIRED,
    }

    private var answered = false
    private var calledOff = false
    private var saved: Boolean? = null
    private var end: End? = null

    /** The third place is found. False when called off before: nothing is kept. */
    fun answer(): Boolean = synchronized(this) {
        if (calledOff) return false
        answered = true
        return true
    }

    /**
     * True when the answer had come: the pair stands, and only the rest of the search is called off. One of this and
     * [answer] comes first, so a pairing is never both called off unanswered and kept.
     */
    fun callOff(): Boolean = synchronized(this) {
        calledOff = true
        return answered
    }

    /** Whether the pair was kept at the answer. The first word stands. */
    fun saved(ok: Boolean) = synchronized(this) {
        if (saved == null) saved = ok
    }

    fun ended(how: End) = synchronized(this) {
        end = how
    }

    val kept: Boolean get() = synchronized(this) { saved == true }

    /** Called off, or the pair could not be kept at the answer. */
    val stops: Boolean get() = synchronized(this) { calledOff || saved == false }

    val card: Card
        get() = synchronized(this) {
            when {
                !answered -> if (calledOff) Card.GONE else Card.MATCHING
                saved == null -> Card.MATCHING
                saved == false -> Card.WENT_WRONG
                end == End.UNPAIRED -> Card.GONE
                end != null || calledOff -> Card.PAIRED
                else -> Card.FINISHING
            }
        }
}
