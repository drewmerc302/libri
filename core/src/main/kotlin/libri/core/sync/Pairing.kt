package libri.core.sync

import libri.core.BookFormat
import libri.core.model.AudiobookRecord
import libri.core.model.BookRecord
import libri.core.platform.Storage
import libri.core.util.Record
import libri.core.port.*
import libri.engine.port.*

/**
 * A book and an audiobook read and heard at one place: what pairing found, so a jump starts quickly. The book's text is
 * not kept, only each section's length in characters, so a place leads to the one section whose text is needed.
 */
class Pairing(
    val audioId: String,
    val bookId: String,
    val made: Long,
    /** The band number taken for the narrator (Search.alpha). */
    val alpha: Double,
    /** The phone's voice it was matched with, by name, the language it read, and its characters a second. */
    val voice: String,
    val language: String,
    val cps: Double,
    /** Characters into the book against seconds into the audiobook: pairing's, and every jump's since. */
    val places: List<Known.Place>,
    /** Each section's characters as the search counts them (each sentence's length plus one). */
    val sections: List<Int>,
    /** The files as they were matched: when either changes, it is matched again. */
    val bookKey: String,
    val audioKey: String,
    /** The voice map learned at pairing's first place (81 numbers); null when none was. */
    val voiceMap: FloatArray? = null,
) {
    fun withPlaces(places: List<Known.Place>) = Pairing(audioId, bookId, made, alpha, voice, language, cps, places, sections, bookKey, audioKey, voiceMap)

    /**
     * The pair for the book under its new id. Its file key (BookRecord.fileKey: id, size and time) takes the new id, so
     * the same file renamed is still the one matched; one whose size or time changed too is matched again.
     */
    fun withBook(id: String) = Pairing(audioId, id, made, alpha, voice, language, cps, places, sections,
        if (bookKey.startsWith("$bookId-")) id + bookKey.substring(bookId.length) else bookKey, audioKey, voiceMap)
}

/**
 * The pairs, one book with one audiobook, kept in the settings store under one key. Calls block, on the store thread.
 * A pair with no voice (made another way) is not read.
 */
class Pairings(private val storage: Storage) {
    fun of(audioId: String): Pairing? = list().firstOrNull { it.audioId == audioId }

    fun forBook(bookId: String): Pairing? = list().firstOrNull { it.bookId == bookId }

    /** An audiobook has one book and a book one audiobook, so a pair either had before goes. */
    fun save(p: Pairing) {
        keep(list().filter { it.audioId != p.audioId && it.bookId != p.bookId } + p)
        keepBand(p.voice, p.alpha)
    }

    /**
     * The band number the voice's last pair was kept with, tried first by its next pairing (Search.pair's `last`). Kept
     * by the voice's name under a key of its own, so it outlives the pair.
     */
    fun lastBand(voice: String): Double? = (storage.get(Storage.SETTINGS, BANDS) as? Map<*, *>)?.let { (it[voice] as? Number)?.toDouble() }

    private fun keepBand(voice: String, alpha: Double) {
        try {
            val kept = (storage.get(Storage.SETTINGS, BANDS) as? Map<*, *>).orEmpty().mapNotNull { (k, v) -> if (k is String && v is Number) k to v.toDouble() else null }
            storage.put(Storage.SETTINGS, BANDS, linkedMapOf<String, Any?>().apply { putAll(kept); put(voice, alpha) })
        } catch (e: Exception) {
            // Silent on purpose: only a help to the next pairing; the pair itself is kept, and a failing store tells its
            // caller there.
        }
    }

    fun unpair(audioId: String) = keep(list().filter { it.audioId != audioId })

    /** The places known after a jump. */
    fun places(audioId: String, places: List<Known.Place>) {
        val p = of(audioId) ?: return
        keep(list().map { if (it.audioId == audioId) p.withPlaces(places) else it })
    }

    /**
     * A pairing answered at its third place has ended: the pair kept at the answer (made at `answered`) becomes `end`,
     * keeping its book's id and key (a rename since may have changed them). A pair unpaired or made anew since is left
     * as it is: false.
     */
    fun ended(answered: Long, end: Pairing): Boolean {
        val p = of(end.audioId)?.takeIf { it.made == answered } ?: return false
        val now = Pairing(p.audioId, p.bookId, end.made, end.alpha, end.voice, end.language, end.cps, end.places, end.sections, p.bookKey, end.audioKey,
            end.voiceMap)
        keep(list().map { if (it.audioId == p.audioId) now else it })
        keepBand(now.voice, now.alpha)
        return true
    }

    /** A book renamed or moved in its folder, which gives it a new id: its pair follows it. */
    fun relinked(from: String, to: String) {
        val pairs = list()
        if (pairs.none { it.bookId == from }) return
        keep(pairs.filter { it.bookId != to }.map { if (it.bookId == from) it.withBook(to) else it })
    }

    /** A book or an audiobook removed: its pair goes. A missing file keeps its pair. */
    fun removed(bookId: String?, audioId: String?) = keep(list().filter { it.bookId != bookId && it.audioId != audioId })

    fun list(): List<Pairing> = (storage.get(Storage.SETTINGS, KEY) as? List<*>)?.mapNotNull(::parse) ?: emptyList()

    private fun keep(pairs: List<Pairing>) = storage.put(Storage.SETTINGS, KEY, pairs.map(::fields))

    private companion object {
        const val KEY = "pairs"
        const val BANDS = "pairBands"

        fun fields(p: Pairing): Map<String, Any?> = linkedMapOf(
            "audioId" to p.audioId, "bookId" to p.bookId, "made" to p.made, "alpha" to p.alpha, "voice" to p.voice,
            "language" to p.language, "cps" to p.cps,
            "places" to p.places.map { linkedMapOf("ch" to it.ch, "t" to it.t) },
            "sections" to p.sections, "bookKey" to p.bookKey, "audioKey" to p.audioKey,
        ).apply { p.voiceMap?.let { m -> put("voiceMap", m.map { it.toDouble() }) } }

        fun parse(value: Any?): Pairing? {
            val r = Record.of(value) ?: return null
            val audioId = r.string("audioId")
            val bookId = r.string("bookId")
            val voice = r.string("voice")
            if (audioId.isEmpty() || bookId.isEmpty() || voice.isEmpty()) return null
            val places = r.list("places").mapNotNull { v ->
                val place = Record.of(v) ?: return@mapNotNull null
                if (!place.has("ch") || !place.has("t")) return@mapNotNull null
                Known.Place(place.number("ch"), place.number("t"))
            }
            val sections = r.list("sections").mapNotNull { (it as? Number)?.toInt()?.takeIf { n -> n >= 0 } }
            if (sections.isEmpty()) return null
            // 81 numbers, else none.
            val map = r.list("voiceMap").mapNotNull { (it as? Number)?.toFloat() }.takeIf { it.size == 81 }?.toFloatArray()
            return Pairing(audioId, bookId, r.long("made"), r.number("alpha", 1.0), voice, r.string("language"), r.number("cps", SYNC_CPS),
                places, sections, r.string("bookKey"), r.string("audioKey"), map)
        }
    }
}

/**
 * More of the book's characters to a second of the recording than any reading of the whole book goes at (a fast one
 * reads some 20): such an audiobook holds a part of the book, and no pairing could match the two.
 */
const val MOST_CHARS_A_SECOND = 60.0

/** Whether a recording `seconds` long can be a reading of a whole book of `chars` characters (its notes left out). */
fun readsWholeBook(chars: Long, seconds: Double): Boolean = seconds <= 0.0 || chars / seconds <= MOST_CHARS_A_SECOND

/** Books of text: a PDF or a comic has no text to read aloud. */
val PAIRED_FORMATS = setOf(BookFormat.EPUB, BookFormat.FB2, BookFormat.FBZ, BookFormat.MOBI)

/**
 * The books an audiobook may be paired with: those sharing the most title and author words first, then by when last
 * opened. Only books of text, none removed.
 */
fun likelyBooks(audio: AudiobookRecord, books: List<BookRecord>): List<BookRecord> {
    val heard = titleWords(audio.title + " " + audio.author)
    val candidates = books.filter { it.format in PAIRED_FORMATS && !it.removed }
    val shared = candidates.associateWith { b -> titleWords(b.title + " " + b.author).count { it in heard } }
    return candidates.sortedWith(compareByDescending<BookRecord> { shared[it] ?: 0 }.thenByDescending { it.opened ?: 0L })
}

/** As [likelyBooks], the other way. */
fun likelyAudiobooks(book: BookRecord, all: List<AudiobookRecord>): List<AudiobookRecord> {
    val read = titleWords(book.title + " " + book.author)
    val candidates = all.filter { !it.removed }
    val shared = candidates.associateWith { a -> titleWords(a.title + " " + a.author).count { it in read } }
    return candidates.sortedWith(compareByDescending<AudiobookRecord> { shared[it] ?: 0 }.thenByDescending { it.opened ?: 0L })
}

/** Lowercased words of three letters or more. */
fun titleWords(text: String): Set<String> =
    text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{Nd}\\p{Nl}\\p{No}]+")).filter { it.length >= 3 }.toSet()
