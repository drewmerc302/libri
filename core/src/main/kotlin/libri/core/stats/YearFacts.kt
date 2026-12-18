package libri.core.stats

import libri.core.library.countAuthors
import libri.core.port.*
import libri.engine.port.*

/* The Year board's line of facts, an icon each. */

object YearFactKind {
    const val READ = "read"
    const val LISTENED = "listened"
    const val AVERAGE = "average"
    const val AUTHORS = "authors"
}

data class YearFact(
    /** A YearFactKind. */
    val kind: String,
    val value: String,
    val label: String,
)

/** An average of fewer ratings than this says nothing (one five-star book among 57 is not "5.0 average"). */
private const val AVERAGE_FROM = 3

/** "4", "3.8". */
private fun jsNumber(n: Double): String = if (n == Math.rint(n)) n.toLong().toString() else n.toString()

/** Read, listened (when any), average (from AVERAGE_FROM ratings), authors. */
fun yearFacts(items: List<FinishedItem>): List<YearFact> {
    val audio = items.count { it.kind == FinishedKind.AUDIO }
    val rated = items.filter { it.stars > 0 }
    val facts = arrayListOf(YearFact(YearFactKind.READ, (items.size - audio).toString(), "read"))
    if (audio > 0) facts += YearFact(YearFactKind.LISTENED, audio.toString(), "listened")
    if (rated.size >= AVERAGE_FROM) {
        val average = Math.round(rated.sumOf { it.stars } / rated.size * 10) / 10.0
        facts += YearFact(YearFactKind.AVERAGE, jsNumber(average), "average")
    }
    facts += YearFact(YearFactKind.AUTHORS, countAuthors(items) { it.author }.toString(), "authors")
    return facts
}
