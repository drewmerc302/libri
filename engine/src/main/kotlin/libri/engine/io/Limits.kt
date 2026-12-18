package libri.engine.io

import libri.engine.port.*

import libri.engine.layout.LayoutStopped

/** The most the engine will read on a file's say-so: every count and length from a book is checked against these. */
object Limits {
    const val ZIP_ENTRIES = 20_000

    /** The most one zip entry may hold, counted while inflating: the zip-bomb guard, well under the app's memory. */
    const val ENTRY_BYTES = 64L * 1024 * 1024

    /** The most a chapter's text (or a package file) may hold inflated. */
    const val TEXT_ENTRY_BYTES = 16 * 1024 * 1024

    /** The most a MOBI's text may unpack to: the whole book's text in one stream. */
    const val MOBI_TEXT_BYTES = 64 * 1024 * 1024
    const val CONTENTS_DEPTH = 32

    /**
     * How deep elements may stand in a chapter's tree, so walks that recurse per level cannot overflow a stack. On Kotlin/Native
     * (iOS) a stack overflow is the end of the process, not an exception. The deepest walk (FB2 conversion) costs about 1 KB a
     * level there, so 256 levels need about 256 KB: within a default 512 KB background thread, and the iOS app runs the engine
     * on threads of its own with far larger stacks. Kept at Android's 256 so no book lays out differently on the two.
     */
    const val NESTING = 256

    /** How deep @media and @supports blocks may stand in one another; each level copies its body, so depth costs memory. */
    const val MEDIA_NESTING = 32

    /** How many tables may stand inside one another in a chapter; a deeper one is laid out as a plain block. */
    const val TABLES = 16

    /** The most parts (`a > b + c`) a CSS selector may have: matching it recurses once per part, past this it is not read. */
    const val SELECTOR_PARTS = 256

    /** How deep a PDF's arrays and dictionaries, its page tree, outline and name trees may nest, as the file says. */
    const val PDF_NESTING = 64

    /** How many objects deep one PDF object's reading may lead to the reading of another (a stream's /Length, an object stream). */
    const val PDF_REFERENCES = 32

    /** The most an FB2 may be: opening one costs the file once plus its text three times over. */
    const val FB2_BYTES = 64 * 1024 * 1024

    /** The most an FB2 in UTF-16 may be: it is held some five times over while it opens. */
    const val FB2_WIDE_BYTES = 32 * 1024 * 1024
}

/** Why a book could not be opened, in the kinds the reader is told about (see docs/ENGINE.md, "Refused"). */
class BookError(val kind: Kind, detail: String) : Exception(detail) {
    /** Empty: read, but nothing in it to show (a comic with no pictures). */
    enum class Kind { Protected, Unsupported, Locked, Damaged, TooLarge, Empty }

    companion object {
        /**
         * What a fault met while reading a book comes to: Damaged, with the fault as its cause; null for what no book is to
         * blame for, which must go on up (out of memory, a layout no longer wanted).
         */
        fun from(e: Throwable): BookError? = when (e) {
            is BookError -> e
            is LayoutStopped -> if (e.tooLong) BookError(Kind.Damaged, e.toString()).also { it.initCause(e) } else null
            is Exception -> BookError(Kind.Damaged, e.toString()).also { it.initCause(e) }
            is StackOverflowError -> BookError(Kind.Damaged, "the book nests too deeply").also { it.initCause(e) }
            else -> null
        }
    }
}
