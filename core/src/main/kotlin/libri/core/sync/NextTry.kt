package libri.core.sync

import libri.core.port.*
import libri.engine.port.*
import kotlin.concurrent.Volatile

/**
 * What a pairing stopped at its minute kept (Search.Kept), held for the next pairing of the same book, audiobook and
 * voice (the one it began with), which goes on from there with the voice that one went on with ([goesOnWith]). One at a
 * time, in memory only; asking for another book, audiobook or voice drops it ([of]).
 */
class NextTry {
    enum class Ending { PAIRED, OUT_OF_TIME, CANT_MATCH }

    private class Held(val book: String, val audio: String, val voice: String, val kept: Search.Kept, val goesOnWith: String)

    @Volatile private var held: Held? = null

    /** What the last pairing of these three kept, or null; what was held for any other is dropped. */
    fun of(book: String, audio: String, voice: String): Search.Kept? {
        val h = held ?: return null
        if (h.book == book && h.audio == audio && h.voice == voice) return h.kept
        held = null
        return null
    }

    /** The voice the try held for these three went on with, or null. Drops nothing. */
    fun goesOnWith(book: String, audio: String, voice: String): String? {
        val h = held ?: return null
        return if (h.book == book && h.audio == audio && h.voice == voice) h.goesOnWith else null
    }

    /**
     * How a pairing that began from `earlier` (what [of] gave it) ends, and what is held after it: what it kept, only
     * when it stopped at its minute with fewer than three places. One that kept exactly what it was given got no
     * further, and a next try would only repeat it, so it ends as can't match.
     */
    fun after(book: String, audio: String, voice: String, earlier: Search.Kept?, paired: Search.Paired, goesOnWith: String = voice): Ending {
        val kept = paired.kept
        held = null
        if (paired.accepted) return Ending.PAIRED
        if (kept == null || (earlier != null && same(kept, earlier))) return Ending.CANT_MATCH
        held = Held(book, audio, voice, kept, goesOnWith)
        return Ending.OUT_OF_TIME
    }

    /** For a pairing that can't match before its search (the book too short). */
    fun drop() {
        held = null
    }

    private companion object {
        fun same(a: Search.Kept, b: Search.Kept): Boolean = a.alpha == b.alpha && a.looks == b.looks &&
            a.places.size == b.places.size && a.places.indices.all { a.places[it].ch == b.places[it].ch && a.places[it].t == b.places[it].t }
    }
}
