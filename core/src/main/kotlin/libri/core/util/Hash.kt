package libri.core.util

import libri.core.port.*
import libri.engine.port.*

/**
 * A file's id: FNV-1a, 64 bit, over its address's UTF-16 code units, as 16 hex digits. Saved places, bookmarks and
 * highlights are filed under these ids, so the result must never change.
 */
object Hash {
    fun of(text: String): String {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (c in text) h = (h xor c.code.toLong()) * 0x100000001b3L
        return h.toULong().toString(16).padStart(16, '0')
    }
}
