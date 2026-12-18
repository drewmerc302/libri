package libri.engine.render

import libri.engine.port.*

/**
 * A picture's size from its first bytes, without decoding it: PNG, JPEG, GIF, WebP, BMP, AVIF and HEIC (a picture whose
 * size is not found here gets no row at all).
 */
object PictureProbe {
    /** Writes width and height into `into` and returns true, or false when the bytes are none of the kinds read here. */
    fun size(b: ByteArray, into: IntArray): Boolean {
        val n = b.size
        fun u8(i: Int) = b[i].toInt() and 0xFF
        fun be16(i: Int) = (u8(i) shl 8) or u8(i + 1)
        fun be32(i: Int) = (be16(i) shl 16) or be16(i + 2)
        fun le16(i: Int) = u8(i) or (u8(i + 1) shl 8)
        fun le32(i: Int) = le16(i) or (le16(i + 2) shl 16)
        fun at(i: Int, what: String) = i + what.length <= n && what.indices.all { b[i + it] == what[it].code.toByte() }
        // BMP: a header of 12 bytes is the OS/2 form, with 16-bit sides; a negative height is stored top down.
        if (n >= 26 && at(0, "BM")) {
            if (le32(14) == 12) { into[0] = le16(18); into[1] = le16(20) } else { into[0] = le32(18); into[1] = Math.abs(le32(22)) }
            return into[0] > 0 && into[1] > 0
        }
        // AVIF and HEIC (ISO's box format): the "ispe" box holds the picture's width and height after its version and flags.
        if (n >= 16 && at(4, "ftyp") && BMFF_BRANDS.any { at(8, it) }) {
            val until = minOf(n - 16, 1 shl 16)
            for (i in 12..until) if (at(i, "ispe")) {
                into[0] = (be16(i + 8) shl 16) or be16(i + 10); into[1] = (be16(i + 12) shl 16) or be16(i + 14)
                return into[0] > 0 && into[1] > 0
            }
            return false
        }
        if (n >= 24 && u8(0) == 0x89 && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) {
            into[0] = be32(16); into[1] = be32(20); return true
        }
        if (n >= 10 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte()) {
            into[0] = le16(6); into[1] = le16(8); return true
        }
        if (n >= 30 && b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() && b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte()) {
            when (b[15].toInt().toChar()) {
                ' ' -> { into[0] = le16(26) and 0x3FFF; into[1] = le16(28) and 0x3FFF; return true }
                'X' -> { into[0] = 1 + (u8(24) or (u8(25) shl 8) or (u8(26) shl 16)); into[1] = 1 + (u8(27) or (u8(28) shl 8) or (u8(29) shl 16)); return true }
                'L' -> { val v = u8(21) or (u8(22) shl 8) or (u8(23) shl 16) or (u8(24) shl 24); into[0] = 1 + (v and 0x3FFF); into[1] = 1 + ((v shr 14) and 0x3FFF); return true }
            }
            return false
        }
        if (n >= 4 && u8(0) == 0xFF && u8(1) == 0xD8) {
            var i = 2
            while (i + 9 < n) {
                if (u8(i) != 0xFF) { i++; continue }
                val marker = u8(i + 1)
                if (marker == 0xFF) { i++; continue }
                if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    into[1] = be16(i + 5); into[0] = be16(i + 7); return true
                }
                if (marker == 0xD8 || (marker in 0xD0..0xD7) || marker == 0x01) { i += 2; continue }
                i += 2 + be16(i + 2)
            }
        }
        return false
    }

    /** The major brands of AVIF and HEIC files (and of HEIF ones that hold either). */
    private val BMFF_BRANDS = listOf("avif", "avis", "heic", "heix", "hevc", "hevx", "mif1", "msf1")
}
