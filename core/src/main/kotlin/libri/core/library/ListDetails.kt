package libri.core.library

import libri.core.util.shortDate
import libri.core.port.*
import libri.engine.port.*

/* The shelf rows' details line: the file's kind tag, its size, and when it was last read or added. */

/** The kind tints of the Add sheet. */
object KindTint {
    const val BOOK = "book"
    const val PDF = "pdf"
    const val MOBI = "mobi"
    const val COMIC = "comic"
    const val AUDIO = "audio"
    const val OTHER = "other"
}

/** The extension in capitals and its KindTint. */
data class KindTag(val text: String, val tint: String)

private val TEXT_TYPES = setOf("epub", "mobi", "azw", "azw3", "fb2", "fbz", "txt", "rtf", "docx", "html", "htm")
private val COMIC_TYPES = setOf("cbz", "cbr", "cb7", "cbt")
private val KINDLE_TYPES = setOf("mobi", "azw", "azw3")

/** An audiobook has the audio tint whatever its files are. */
fun kindTag(ext: String, audio: Boolean = false): KindTag {
    val type = ext.lowercase()
    if (audio) return KindTag(type.ifEmpty { "audio" }.uppercase(), KindTint.AUDIO)
    val tint = when {
        type == "pdf" -> KindTint.PDF
        type in KINDLE_TYPES -> KindTint.MOBI
        type in COMIC_TYPES -> KindTint.COMIC
        type in TEXT_TYPES -> KindTint.BOOK
        else -> KindTint.OTHER
    }
    return KindTag(type.ifEmpty { "file" }.uppercase(), tint)
}

/** Lower case, or "" when there is none. */
fun extOf(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0 && dot < name.length - 1) name.substring(dot + 1).lowercase() else ""
}

private fun startOfDay(at: Long, zone: TimeZone): Long = Calendar.getInstance(zone).run {
    timeInMillis = at
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}

/** "14 Nov", or "14 Nov 2025" in another year than `now`'s. */
fun dayWords(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
    fun year(t: Long) = Calendar.getInstance(zone).apply { timeInMillis = t }.get(Calendar.YEAR)
    return shortDate(at, withYear = year(at) != year(now), zone = zone)
}

/** "just now", "12 min ago", "2 h ago" (today), "yesterday", or the day. */
fun agoWords(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val today = startOfDay(now, zone)
    if (at >= today) {
        val minutes = maxOf(0L, Math.floorDiv(now - at, 60_000L))
        if (minutes < 1) return "just now"
        if (minutes < 60) return "$minutes min ago"
        return "${minutes / 60} h ago"
    }
    if (at >= startOfDay(today - 1, zone)) return "yesterday"
    return dayWords(at, now, zone)
}

/** "Added today", "Added yesterday" or "Added 3 Nov". */
fun addedWords(added: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val today = startOfDay(now, zone)
    if (added >= today) return "Added today"
    if (added >= startOfDay(today - 1, zone)) return "Added yesterday"
    return "Added ${dayWords(added, now, zone)}"
}

/**
 * "Read 2 h ago" ("Played …" for an audiobook), or "Added 3 Nov" when never opened or sorted by Recently added
 * (`byAdded`). Null when finished: its progress line says when.
 */
fun whenWords(
    opened: Long?,
    added: Long,
    finished: Boolean,
    listening: Boolean,
    byAdded: Boolean,
    now: Long,
    zone: TimeZone = TimeZone.getDefault(),
): String? {
    if (finished) return null
    if (byAdded || opened == null || opened <= 0) return addedWords(added, now, zone)
    return "${if (listening) "Played" else "Read"} ${agoWords(opened, now, zone)}"
}
