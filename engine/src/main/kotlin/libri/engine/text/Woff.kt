package libri.engine.text

import libri.engine.port.*


/**
 * WOFF 1.0 unpacked into the plain font (an sfnt) inside it, written from the WOFF 1.0 specification. WOFF2 is not read:
 * such a file gives nothing and the book shows in the reader's font.
 */
object Woff {
    /** A plain font as it is, a WOFF unpacked; null for a WOFF2 or a WOFF that does not hold together. */
    fun sfnt(bytes: ByteArray): ByteArray? {
        if (bytes.size < 4) return bytes
        return when (u32(bytes, 0)) {
            WOFF -> unpack(bytes)
            WOFF2 -> null
            else -> bytes
        }
    }

    private fun unpack(b: ByteArray): ByteArray? {
        if (b.size < HEADER) return null
        val flavor = u32(b, 4)
        val count = u16(b, 12)
        if (count == 0 || HEADER + count * ENTRY > b.size) return null
        // The font's size once unpacked: its own header and directory, then each table padded to four bytes.
        var size = 12L + 16L * count
        for (t in 0 until count) {
            size += (u32(b, HEADER + t * ENTRY + 12) + 3) and 3L.inv()
            if (size > MAX_BYTES) return null
        }
        val out = ByteArray(size.toInt())
        var power = 1
        var log = 0
        while (power * 2 <= count) { power *= 2; log++ }
        put32(out, 0, flavor)
        put16(out, 4, count)
        put16(out, 6, power * 16)
        put16(out, 8, log)
        put16(out, 10, count * 16 - power * 16)
        var offset = 12 + 16 * count
        val inflater = Inflater()
        try {
            for (t in 0 until count) {
                val entry = HEADER + t * ENTRY
                val from = u32(b, entry + 4)
                val packed = u32(b, entry + 8)
                val length = u32(b, entry + 12).toInt()
                if (from + packed > b.size || packed > length) return null
                val record = 12 + 16 * t
                put32(out, record, u32(b, entry)) // tag
                put32(out, record + 4, u32(b, entry + 16)) // the table's checksum, as the original font had it
                put32(out, record + 8, offset.toLong())
                put32(out, record + 12, length.toLong())
                if (packed.toInt() == length) System.arraycopy(b, from.toInt(), out, offset, length)
                else {
                    inflater.reset()
                    inflater.setInput(b, from.toInt(), packed.toInt())
                    var got = 0
                    while (got < length && !inflater.finished()) {
                        val n = inflater.inflate(out, offset + got, length - got)
                        if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                        got += n
                    }
                    if (got != length) return null
                }
                offset += (length + 3) and 3.inv()
            }
        } catch (e: DataFormatException) {
            return null
        } finally {
            inflater.end()
        }
        return out
    }

    private fun u16(b: ByteArray, at: Int): Int = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
    private fun u32(b: ByteArray, at: Int): Long = (u16(b, at).toLong() shl 16) or u16(b, at + 2).toLong()

    private fun put16(b: ByteArray, at: Int, v: Int) { b[at] = (v shr 8).toByte(); b[at + 1] = v.toByte() }
    private fun put32(b: ByteArray, at: Int, v: Long) { put16(b, at, (v shr 16).toInt()); put16(b, at + 2, v.toInt()) }

    private const val WOFF = 0x774F4646L // 'wOFF'
    private const val WOFF2 = 0x774F4632L // 'wOF2'
    private const val HEADER = 44
    private const val ENTRY = 20

    /** The most a font may unpack to: more than any real font. */
    private const val MAX_BYTES = 64L * 1024 * 1024
}
