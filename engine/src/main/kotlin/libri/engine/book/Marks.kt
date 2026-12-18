package libri.engine.book

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.place.Place

/**
 * Words selected on the page shown, `to` just past the last char. `rects` are left, top, right, bottom for each row they
 * touch, in px from the page's text area's top left; `cfi` is the range CFI a highlight is saved as.
 */
class Selection(
    @JvmField val from: Place,
    @JvmField val to: Place,
    @JvmField val text: String,
    @JvmField val rects: FloatArray,
    @JvmField val cfi: String,
)

/**
 * One find of a search, as a range CFI; `excerpt` holds the found words at [matchStart, matchEnd), "…" where cut;
 * `entry` the contents entry it is in (a file can hold many chapters), -1 where unknown.
 */
class SearchHit(
    @JvmField val cfi: String,
    @JvmField val chapter: Int,
    @JvmField val excerpt: String,
    @JvmField val matchStart: Int,
    @JvmField val matchEnd: Int,
    @JvmField val fraction: Double,
    @JvmField val entry: Int = -1,
)

/** A note a link's mark points to: the link's `href` as the book has it, and the note's words, a line per paragraph. */
class Footnote(@JvmField val href: String, @JvmField val text: String)
