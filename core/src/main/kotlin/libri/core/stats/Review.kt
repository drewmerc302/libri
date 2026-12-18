package libri.core.stats

import libri.core.model.Review
import libri.core.util.jsTrim
import libri.core.port.*
import libri.engine.port.*

/*
 * A review (libri.core.model.Review), kept on the book's or audiobook's record so a backup carries it:
 *   stars       0.5 to 5 in halves; 0 when only a line or a day was given.
 *   finishedOn  local midnight, ms.
 *   line        at most REVIEW_LINE_MAX characters; still stored and kept as it is, but shown nowhere.
 */

const val REVIEW_LINE_MAX = 200

fun halfStars(v: Double): Double {
    if (!v.isFinite()) return 0.0
    return minOf(5.0, maxOf(0.0, Math.round(v * 2) / 2.0))
}

/** Local midnight of the day `at` falls on. */
fun dayOf(at: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    val d = Calendar.getInstance(zone)
    d.timeInMillis = at
    d.set(Calendar.HOUR_OF_DAY, 0)
    d.set(Calendar.MINUTE, 0)
    d.set(Calendar.SECOND, 0)
    d.set(Calendar.MILLISECOND, 0)
    return d.timeInMillis
}

/** A tap on star `n` (1 to 5): that many stars; tapped again, half of it; a third time, the one below. */
fun tapStar(current: Double, n: Int): Double {
    if (current == n.toDouble()) return n - 0.5
    if (current == n - 0.5) return n - 1.0
    return n.toDouble()
}

/** Null when there is nothing worth keeping. */
fun parseReview(v: Any?): Review? {
    val r = v as? Map<*, *> ?: return null
    val stars = (r["stars"] as? Number)?.let { halfStars(it.toDouble()) } ?: 0.0
    val line = (r["line"] as? String)?.let(::jsTrim)?.take(REVIEW_LINE_MAX) ?: ""
    val finishedOn = (r["finishedOn"] as? Number)?.toDouble()?.takeIf { it.isFinite() }?.toLong() ?: 0L
    if (stars == 0.0 && line.isEmpty() && finishedOn <= 0) return null
    return Review(stars, finishedOn, line)
}

fun reviewFields(review: Review): Map<String, Any?> =
    linkedMapOf("stars" to review.stars, "finishedOn" to review.finishedOn, "line" to review.line)

/** "4.5", "4", or "" for no stars. */
fun starsLabel(stars: Double): String {
    if (stars <= 0) return ""
    return if (stars == Math.floor(stars) && stars.isFinite()) stars.toLong().toString() else String.format(Locale.ROOT, "%.1f", stars)
}
