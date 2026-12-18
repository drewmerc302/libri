package libri.engine.text

import libri.engine.port.*

/**
 * What a font file says of itself, read from its tables without loading it: its substitution features (`smcp`) and a
 * variation axis's range (`opsz`). A file it cannot read says it has nothing.
 */
object FontTables {
    /** Whether the font's substitutions (GSUB) list feature `tag`, four letters. */
    fun hasFeature(bytes: ByteArray, tag: String): Boolean = try {
        val gsub = table(bytes, "GSUB")
        if (gsub < 0) false else {
            val list = gsub + u16(bytes, gsub + 6)
            val count = u16(bytes, list)
            var found = false
            for (i in 0 until count) if (tagAt(bytes, list + 2 + i * 6) == tag) { found = true; break }
            found
        }
    } catch (e: IndexOutOfBoundsException) {
        false
    }

    /** Axis `tag`'s least, default and most value, or null when the font has no such axis. */
    fun axis(bytes: ByteArray, tag: String): FloatArray? = try {
        val fvar = table(bytes, "fvar")
        var found: FloatArray? = null
        if (fvar >= 0) {
            val axes = fvar + u16(bytes, fvar + 4)
            val count = u16(bytes, fvar + 8)
            val size = u16(bytes, fvar + 10)
            for (i in 0 until count) {
                val at = axes + i * size
                if (tagAt(bytes, at) == tag) { found = floatArrayOf(fixed(bytes, at + 4), fixed(bytes, at + 8), fixed(bytes, at + 12)); break }
            }
        }
        found
    } catch (e: IndexOutOfBoundsException) {
        null
    }

    /** Where table `tag` starts in the file, or -1 when it has none. */
    private fun table(b: ByteArray, tag: String): Int {
        val n = u16(b, 4)
        for (i in 0 until n) {
            val r = 12 + i * 16
            if (tagAt(b, r) == tag) return s32(b, r + 8)
        }
        return -1
    }

    private fun u16(b: ByteArray, at: Int): Int = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
    private fun s32(b: ByteArray, at: Int): Int = (u16(b, at) shl 16) or u16(b, at + 2)
    private fun fixed(b: ByteArray, at: Int): Float = s32(b, at) / 65536f
    private fun tagAt(b: ByteArray, at: Int): String = String(CharArray(4) { (b[at + it].toInt() and 0xFF).toChar() })
}
