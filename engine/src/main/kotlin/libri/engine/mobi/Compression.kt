package libri.engine.mobi

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.io.BookError

/** Bytes that grow as a MOBI's text is unpacked; what would pass `limit` is refused (TooLarge) before any room is made. */
internal class ByteBuilder(capacity: Int, private val limit: Int = Int.MAX_VALUE - 16) {
    @JvmField var data = ByteArray(minOf(capacity, limit).coerceAtLeast(0))
    @JvmField var size = 0

    fun add(b: Int) {
        if (size == data.size) reserve(1)
        data[size++] = b.toByte()
    }

    fun add(src: ByteArray, from: Int, count: Int) {
        reserve(count)
        System.arraycopy(src, from, data, size, count)
        size += count
    }

    /** Makes room for `count` more bytes, never past the limit. */
    fun reserve(count: Int) {
        if (count > limit - size) throw BookError(BookError.Kind.TooLarge, "the text unpacks past the limit")
        val needed = size + count
        if (needed > data.size) data = data.copyOf(minOf(limit.toLong(), maxOf(data.size * 2L, needed.toLong())).toInt())
    }
}

/**
 * PalmDOC's compression, from its public description: a byte 1 to 8 says that many bytes follow as they are; 9 to 0x7F
 * (and 0) stand for themselves; 0x80 to 0xBF start a pair that copies 3 to 10 bytes from up to 2,047 bytes back; 0xC0
 * and up are a space followed by the byte less 0x80.
 */
internal object PalmDoc {
    fun unpack(src: ByteArray, length: Int, out: ByteBuilder) {
        var i = 0
        while (i < length) {
            val c = src[i++].toInt() and 0xFF
            when {
                c in 1..8 -> {
                    val n = minOf(c, length - i)
                    out.add(src, i, n)
                    i += n
                }
                c < 0x80 -> out.add(c)
                c < 0xC0 -> {
                    if (i >= length) return
                    val pair = (c shl 8) or (src[i++].toInt() and 0xFF)
                    val back = (pair shr 3) and 0x7FF
                    val n = (pair and 7) + 3
                    var from = out.size - back
                    if (back == 0 || from < 0) continue // a pair pointing before the text: a damaged record, skipped
                    out.reserve(n)
                    // Byte by byte: a copy may overlap what it writes (a run repeated).
                    for (k in 0 until n) out.data[out.size++] = out.data[from++]
                }
                else -> { out.add(' '.code); out.add(c xor 0x80) }
            }
        }
    }
}

/** Mobipocket's Huffman compression (HUFF and CDIC records), from its public description. */
internal class Huffman(huff: ByteArray, cdics: List<ByteArray>) {
    private val length1 = IntArray(256)
    private val term1 = BooleanArray(256)
    private val max1 = LongArray(256)
    private val minCode = LongArray(33)
    private val maxCode = LongArray(33)
    private val phrases: Array<ByteArray?>
    private val plain: BooleanArray

    // Bytes the unpacked phrases may still take between them: phrases made of each other could unpack without end.
    private var phraseRoom = PHRASE_BYTES

    init {
        if (huff.size < 24 || String(huff, 0, 4, Charsets.ISO_8859_1) != "HUFF") throw BookError(BookError.Kind.Damaged, "no HUFF record")
        val offset1 = u32(huff, 8).toInt()
        val offset2 = u32(huff, 12).toInt()
        if (offset1 < 0 || offset2 < 0 || offset1 > huff.size - 1024 || offset2 > huff.size - 256) throw BookError(BookError.Kind.Damaged, "a short HUFF record")
        for (i in 0 until 256) {
            val v = u32(huff, offset1 + i * 4)
            val len = (v and 0x1F).toInt()
            length1[i] = len
            term1[i] = v and 0x80 != 0L
            max1[i] = (((v ushr 8) + 1) shl (32 - len)) - 1
        }
        for (len in 1..32) {
            minCode[len] = u32(huff, offset2 + (len - 1) * 8) shl (32 - len)
            maxCode[len] = ((u32(huff, offset2 + (len - 1) * 8 + 4) + 1) shl (32 - len)) - 1
        }
        val list = ArrayList<ByteArray>()
        val flags = ArrayList<Boolean>()
        for (cdic in cdics) {
            if (cdic.size < 16 || String(cdic, 0, 4, Charsets.ISO_8859_1) != "CDIC") throw BookError(BookError.Kind.Damaged, "no CDIC record")
            val total = u32(cdic, 8).toInt()
            val bits = u32(cdic, 12).toInt()
            val n = minOf(1 shl bits.coerceIn(0, 20), total - list.size)
            for (j in 0 until n) {
                val at = 16 + j * 2
                if (at + 2 > cdic.size) break
                val off = u16(cdic, at)
                if (16 + off + 2 > cdic.size) { list.add(ByteArray(0)); flags.add(true); continue }
                val word = u16(cdic, 16 + off)
                val size = minOf(word and 0x7FFF, cdic.size - (18 + off))
                list.add(cdic.copyOfRange(18 + off, 18 + off + size))
                flags.add(word and 0x8000 != 0)
            }
        }
        phrases = list.toTypedArray()
        plain = BooleanArray(flags.size) { flags[it] }
    }

    fun unpack(src: ByteArray, length: Int, out: ByteBuilder, depth: Int = 0) {
        var bitsLeft = length.toLong() * 8
        var pos = 0
        var x = read64(src, length, pos)
        var n = 32
        while (true) {
            if (n <= 0) { pos += 4; x = read64(src, length, pos); n += 32 }
            val code = (x ushr n) and 0xFFFFFFFFL
            val top = (code ushr 24).toInt()
            var len = length1[top]
            var max = max1[top]
            if (!term1[top]) {
                while (len < 32 && code < minCode[len]) len++
                max = maxCode[len]
            }
            if (len == 0) return
            n -= len
            bitsLeft -= len
            if (bitsLeft < 0) return
            val r = ((max - code) ushr (32 - len)).toInt()
            if (r < 0 || r >= phrases.size) return
            var phrase = phrases[r] ?: continue
            if (!plain[r]) {
                if (depth > 32) return
                // Unpacked once, the first time it is met, and kept so; marked first, so a phrase that names itself ends.
                phrases[r] = null
                // Half the room left is lent to this phrase while it unpacks, and what it did not need is given back.
                val grant = phraseRoom / 2
                phraseRoom -= grant
                val inner = ByteBuilder(minOf(phrase.size * 2 + 16, grant), grant)
                unpack(phrase, phrase.size, inner, depth + 1)
                phrase = inner.data.copyOf(inner.size)
                phraseRoom += grant - phrase.size
                phrases[r] = phrase
                plain[r] = true
            }
            out.add(phrase, 0, phrase.size)
        }
    }

    private fun read64(b: ByteArray, length: Int, at: Int): Long {
        var v = 0L
        for (k in 0 until 8) v = (v shl 8) or (if (at + k < length) (b[at + k].toLong() and 0xFF) else 0L)
        return v
    }

    companion object {
        /** The most the dictionary's phrases may take unpacked, all together. */
        const val PHRASE_BYTES = 16 * 1024 * 1024

        fun u32(b: ByteArray, at: Int): Long =
            ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

        fun u16(b: ByteArray, at: Int): Int = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
    }
}
