package libri.engine.io

import libri.engine.port.*
import kotlin.jvm.JvmField


/**
 * Reads a zip straight from a [ByteSource]: the directory once, then any entry by name, nothing unpacked to disk. Names
 * are looked up forgivingly: exact, then percent-decoded, then composed and ignoring case.
 *
 * Nothing changes after the directory is read, so entries may be read from several threads at once. Each read is held
 * to its entry's limit while it inflates; there is no count across reads.
 */
class Zip(private val source: ByteSource) {
    class Entry(
        @JvmField val name: String,
        @JvmField val method: Int,
        @JvmField val packedSize: Long,
        @JvmField val size: Long,
        @JvmField val headerAt: Long,
        @JvmField val locked: Boolean,
    )

    val entries: List<Entry>
    private val byName = HashMap<String, Entry>()
    private val byFoldedName = HashMap<String, Entry>()

    init {
        entries = readDirectory()
        for (e in entries) { // a repeated name: the last one wins, as unzip tools do
            byName[e.name] = e
            byFoldedName[fold(e.name)] = e
        }
    }

    /** The entry for a path inside the book, or null. `path` is already cleaned (see [Paths]). */
    fun find(path: String): Entry? {
        byName[path]?.let { return it }
        val decoded = Paths.percentDecode(path)
        byName[decoded]?.let { return it }
        return byFoldedName[fold(decoded)]
    }

    /** The entry's bytes, inflated. `limit` is the most this entry may hold, counted while inflating. */
    fun read(entry: Entry, limit: Long = Limits.ENTRY_BYTES): ByteArray {
        if (entry.locked) throw BookError(BookError.Kind.Locked, "the entry is encrypted")
        if (entry.size > limit) throw BookError(BookError.Kind.TooLarge, "${entry.name} is larger than allowed")
        val head = source.bytes(entry.headerAt, 30)
        if (u32(head, 0) != 0x04034b50L) throw BookError(BookError.Kind.Damaged, "bad entry header")
        val dataAt = entry.headerAt + 30 + u16(head, 26) + u16(head, 28)
        if (entry.packedSize > Int.MAX_VALUE || dataAt + entry.packedSize > source.size) throw BookError(BookError.Kind.Damaged, "an entry runs past the end of the file")
        if (entry.method == 0 && entry.packedSize > limit) throw BookError(BookError.Kind.TooLarge, "${entry.name} is larger than allowed")
        val packed = source.bytes(dataAt, entry.packedSize.toInt())
        return when (entry.method) {
            0 -> packed
            8 -> inflate(packed, entry.size, limit)
            else -> throw BookError(BookError.Kind.Unsupported, "compression method ${entry.method}")
        }
    }

    fun read(path: String, limit: Long = Limits.ENTRY_BYTES): ByteArray? = find(path)?.let { read(it, limit) }

    private fun inflate(packed: ByteArray, sizeSaid: Long, limit: Long): ByteArray {
        val inflater = Inflater(true)
        try {
            inflater.setInput(packed)
            // Room for what the directory says, but never more on its word alone than the packed bytes could inflate to
            // (deflate gives at most 1,032 bytes for one).
            val most = minOf(limit, packed.size * 1032L + 64L)
            var out = ByteArray(sizeSaid.coerceIn(64, maxOf(64L, most)).toInt())
            var n = 0
            while (!inflater.finished()) {
                if (n == out.size) {
                    if (out.size >= limit) throw BookError(BookError.Kind.TooLarge, "an entry inflates past the limit")
                    out = out.copyOf(minOf(limit, out.size * 2L).toInt())
                }
                val got = inflater.inflate(out, n, out.size - n)
                if (got == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                n += got
            }
            return if (n == out.size) out else out.copyOf(n)
        } catch (e: DataFormatException) {
            throw BookError(BookError.Kind.Damaged, "an entry does not inflate")
        } finally {
            inflater.end()
        }
    }

    private fun readDirectory(): List<Entry> {
        val size = source.size
        if (size < 22) throw BookError(BookError.Kind.Damaged, "too short to be a zip")
        val tailLength = minOf(size, 65_557L).toInt()
        val tail = source.bytes(size - tailLength, tailLength)
        var end = tailLength - 22
        while (end >= 0 && u32(tail, end) != 0x06054b50L) end--
        if (end < 0) throw BookError(BookError.Kind.Damaged, "no zip directory")
        var count = u16(tail, end + 10).toLong()
        var dirSize = u32(tail, end + 12)
        var dirAt = u32(tail, end + 16)
        if (count == 0xFFFFL || dirSize == 0xFFFFFFFFL || dirAt == 0xFFFFFFFFL) { // zip64
            val locatorAt = end - 20
            if (locatorAt < 0 || u32(tail, locatorAt) != 0x07064b50L) throw BookError(BookError.Kind.Damaged, "zip64 directory missing")
            val record = source.bytes(u64(tail, locatorAt + 8), 56)
            if (u32(record, 0) != 0x06064b50L) throw BookError(BookError.Kind.Damaged, "zip64 directory damaged")
            count = u64(record, 32)
            dirSize = u64(record, 40)
            dirAt = u64(record, 48)
        }
        // A zip64 field with its top bit set reads as less than 0.
        if (count < 0 || dirSize < 0 || dirAt < 0) throw BookError(BookError.Kind.Damaged, "zip directory damaged")
        if (count > Limits.ZIP_ENTRIES) throw BookError(BookError.Kind.TooLarge, "too many files inside")
        if (dirAt + dirSize > size || dirSize > Int.MAX_VALUE) throw BookError(BookError.Kind.Damaged, "zip directory runs past the file")
        val dir = source.bytes(dirAt, dirSize.toInt())
        val out = ArrayList<Entry>(count.toInt())
        var p = 0
        for (i in 0 until count.toInt()) {
            if (p + 46 > dir.size || u32(dir, p) != 0x02014b50L) throw BookError(BookError.Kind.Damaged, "zip directory damaged")
            val flags = u16(dir, p + 8)
            val nameLength = u16(dir, p + 28)
            val extraLength = u16(dir, p + 30)
            val commentLength = u16(dir, p + 32)
            if (p + 46 + nameLength + extraLength + commentLength > dir.size) throw BookError(BookError.Kind.Damaged, "zip directory damaged")
            var packedSize = u32(dir, p + 20)
            var fullSize = u32(dir, p + 24)
            var headerAt = u32(dir, p + 42)
            var x = p + 46 + nameLength
            val extraEnd = x + extraLength
            while (x + 4 <= extraEnd) { // zip64 sizes, when the 32-bit fields are full
                val id = u16(dir, x)
                val length = u16(dir, x + 2)
                if (id == 1) {
                    var q = x + 4
                    if (fullSize == 0xFFFFFFFFL && q + 8 <= extraEnd) { fullSize = u64(dir, q); q += 8 }
                    if (packedSize == 0xFFFFFFFFL && q + 8 <= extraEnd) { packedSize = u64(dir, q); q += 8 }
                    if (headerAt == 0xFFFFFFFFL && q + 8 <= extraEnd) headerAt = u64(dir, q)
                }
                x += 4 + length
            }
            val name = decodeName(dir, p + 46, nameLength, flags and 0x800 != 0)
            if (!name.endsWith("/")) out.add(Entry(Paths.clean(name), u16(dir, p + 10), packedSize, fullSize, headerAt, flags and 1 != 0))
            p += 46 + nameLength + extraLength + commentLength
        }
        return out
    }

    private fun decodeName(bytes: ByteArray, at: Int, length: Int, utf8: Boolean): String {
        val asUtf8 = String(bytes, at, length, Charsets.UTF_8)
        return if (utf8 || !asUtf8.contains('�')) asUtf8 else String(bytes, at, length, Charsets.ISO_8859_1)
    }

    private fun fold(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase()

    companion object {
        fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
        fun u32(b: ByteArray, at: Int): Long = u16(b, at).toLong() or (u16(b, at + 2).toLong() shl 16)
        fun u64(b: ByteArray, at: Int): Long = u32(b, at) or (u32(b, at + 4) shl 32)
    }
}
