package libri.engine.text

import libri.engine.port.*

import libri.engine.util.IntList

/**
 * Where a word may be split with a hyphen: the platform's own hyphenation, so no pattern files ship; [None] answers
 * nothing. The engine asks only for words of letters alone, five or more, and keeps each answer for the session.
 *
 * Layout runs on several threads at once, each with its own session: an implementation must be safe for that.
 */
interface Hyphenator {
    /**
     * Adds to `into`, rising, each place the word text[start, end) may break before, as an offset from `start`.
     * `language` is the book's language tag (`en`, `ro`, `de-DE`), empty when the book names none.
     */
    fun points(text: CharArray, start: Int, end: Int, language: String, into: IntList)

    object None : Hyphenator {
        override fun points(text: CharArray, start: Int, end: Int, language: String, into: IntList) {}
    }
}
