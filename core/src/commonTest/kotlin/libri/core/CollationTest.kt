package libri.core

import libri.core.audio.chapterTitleFromFileName
import libri.core.library.ShelfSort
import libri.core.library.Sortable
import libri.core.library.indexLetter
import libri.core.library.sortShelf
import libri.core.port.Collator
import libri.core.port.Locale
import libri.core.stats.Arrange
import libri.core.stats.FinishedItem
import libri.core.stats.FinishedKind
import libri.core.stats.FinishedSort
import libri.core.stats.arrange
import libri.core.stats.sortFinished
import libri.engine.util.NaturalOrder
import kotlin.test.Test

/**
 * Sorting that goes through the platform's collator, on text that separates a plain code-point order from a locale one
 * (accents, case, a leading article's letters, digits). The expected orders were first established on the JVM with the
 * locale pinned to English (the jvm test task sets user.language), and the Apple targets must agree.
 */
class CollationTest {
    private class Item(
        override val title: String,
        override val author: String = "",
        override val added: Long = 0,
        override val opened: Long? = null,
        override val progress: Double = 0.0,
        override val bytes: Long? = null,
    ) : Sortable

    private val titles = listOf(
        "zebra", "Zebra", "apple", "Apple", "Äpfel", "éclair", "Eclair", "eclair", "Écrit", "Ostrich", "Æon",
        "Book 10", "Book 2", "Book 02", "book 1", "Book 100", "10 Things", "2 Things", "#hashtag", "Ștefan", "Stefan", "ångström", "Zoë", "Zoe",
    )

    private fun shelf(by: String) = sortShelf(titles.mapIndexed { i, t -> Item(t, added = i.toLong(), opened = if (i % 3 == 0) null else i * 10L) }, by) { it }
        .joinToString(" | ") { it.title }

    private val authors = listOf("Brontë, Emily", "Bronte, Anne", "de la Cruz", "Delacroix", "Émile Zola", "Emile Zola", "", "ÅSA Larsson", "Asa Larsson", "O'Brien", "OBrien", "Ōe Kenzaburō", "Oe Kenzaburo")

    @Test fun shelfOrdersByTitleAndAuthor() {
        val p = Pins(COLLATION_EXPECTED)
        p.eq("shelf title", shelf(ShelfSort.TITLE))
        p.eq("shelf recent", shelf(ShelfSort.RECENT))
        p.eq("shelf added", shelf(ShelfSort.ADDED))
        p.eq("shelf unread", shelf(ShelfSort.UNREAD))
        p.eq(
            "shelf author",
            sortShelf(authors.mapIndexed { i, a -> Item("t$i", author = a) }, ShelfSort.AUTHOR) { it }.joinToString(" | ") { it.author },
        )
        p.eq(
            "shelf progress then title",
            sortShelf(titles.take(8).mapIndexed { i, t -> Item(t, progress = (i % 3) / 3.0) }, ShelfSort.PROGRESS) { it }.joinToString(" | ") { it.title },
        )
        p.done()
    }

    @Test fun indexLettersFoldMarksAndAlphabets() {
        val p = Pins(COLLATION_EXPECTED)
        val samples = listOf("apple", "Éclair", "Ștefan", "Ørsted", "Æon", "ß", "ı", "Łódź", "Đorđe", "Þor", "42", "#x", "  lead", "日本語", "Ωmega", "", "ångström", "Zoë")
        p.eq("indexLetter", samples.joinToString(" ") { indexLetter(it) })
        p.done()
    }

    private fun finished(title: String, author: String, on: Long, stars: Double = 0.0) =
        FinishedItem("book:$title", FinishedKind.BOOK, title, title, author, "", on, stars, "", false)

    @Test fun finishedOrdersByTitleAuthorDateAndStars() {
        val p = Pins(COLLATION_EXPECTED)
        val items = titles.mapIndexed { i, t -> finished(t, authors[i % authors.size], on = (i % 4) * 86_400_000L, stars = (i % 5) * 0.5) }
        for (sort in listOf(FinishedSort.TITLE, FinishedSort.AUTHOR, FinishedSort.DATE, FinishedSort.STARS)) {
            p.eq("finished $sort", sortFinished(items, sort).joinToString(" | ") { it.title })
        }
        p.eq("arrange title", arrange(items, Arrange.TITLE).joinToString(" | ") { it.title })
        p.done()
    }

    @Test fun naturalOrderAndChapterTitles() {
        val p = Pins(COLLATION_EXPECTED)
        val names = listOf("Chapter 10.mp3", "Chapter 2.mp3", "chapter 1.mp3", "Chapter 100.mp3", "Chapter 02.mp3", "Éclair 3.mp3", "Eclair 3.mp3", "b.mp3", "B.mp3", "a10", "a9", "a010")
        p.eq("natural order", names.sortedWith(NaturalOrder).joinToString(" | "))
        val files = listOf("01 - The Beginning.mp3", "Chapter_03.mp3", "03.mp3", "Ünïcode_Tïtle.m4b", "07_Éclair.mp3", "countofmontecristo_001_dumas_64kb.mp3")
        p.eq("chapter titles", files.joinToString(" | ") { chapterTitleFromFileName(it) })
        p.done()
    }

    @Test fun collatorStrengthsAndKeys() {
        val p = Pins(COLLATION_EXPECTED)
        val pairs = listOf("a" to "A", "e" to "é", "e" to "E", "apple" to "Apple", "résumé" to "resume", "a" to "b", "b" to "a", "ab" to "a b", "Z" to "a", "ä" to "b", "o" to "ö")
        for ((label, strength) in listOf("primary" to Collator.PRIMARY, "secondary" to Collator.SECONDARY, "tertiary" to Collator.TERTIARY)) {
            val c = Collator.getInstance(Locale.ENGLISH)
            c.strength = strength
            p.eq("collator $label", pairs.joinToString(" ") { (a, b) -> Integer_sign(c.compare(a, b)).toString() })
            p.eq("keys $label", pairs.joinToString(" ") { (a, b) -> Integer_sign(c.getCollationKey(a).compareTo(c.getCollationKey(b))).toString() })
        }
        p.done()
    }

    private fun Integer_sign(n: Int) = if (n < 0) -1 else if (n > 0) 1 else 0
}
