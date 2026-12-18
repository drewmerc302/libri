package libri.engine.book

import libri.engine.port.*
import kotlin.concurrent.Volatile

import libri.engine.text.FaceMetrics
import libri.engine.text.Fonts
import libri.engine.text.GlyphBuffer
import libri.engine.text.Shaper

/**
 * The platform's fonts and shaper as every session of one open book shares them. The platform is asked one thing at a
 * time unless [Shaper.parallel]; a font file is loaded once; each word is shaped once for all, kept until [forgetWords];
 * workers queue among themselves, so the reading thread does not queue behind them.
 */
internal class SharedText(private val fonts: Fonts, private val shaper: Shaper) {
    val reader: Side = Side(false)
    val workers: Side = Side(true)

    val parallel: Boolean get() = shaper.parallel

    /** How many words the platform has shaped so far: the page index watches it to tell whether more workers would only wait. */
    @Volatile var shapes = 0
        private set

    // Words by their face and chars (the face as the key's first char), each in one array: the word's advance, its glyph
    // count, each glyph's id and face + 1 (as a float's bits), x and y, then each char's advance.
    private val words = ConcurrentHashMap<String, FloatArray>()

    /** Lets go of every word kept; each is shaped again when next asked for. Any thread. */
    fun forgetWords() = words.clear()

    val wordsKept: Int get() = words.size

    private fun copy(shaped: FloatArray, out: GlyphBuffer): Float {
        val n = shaped[1].toInt()
        for (i in 0 until n) {
            val at = 2 + i * 4
            out.add(shaped[at].toRawBits(), shaped[at + 2], shaped[at + 3], shaped[at + 1].toRawBits() - 1)
        }
        for (k in 2 + n * 4 until shaped.size) out.advance(shaped[k])
        return shaped[0]
    }

    // Monitors, not fair locks: a shape takes microseconds, about as long as a monitor spins.
    private val platform = Any()
    private val turn = Any()
    private val loaded = HashMap<String, Int>() // under `platform`
    private val named = HashMap<String, Int>() // under `platform`

    inner class Side(private val worker: Boolean) : Fonts, Shaper {
        override fun load(bytes: ByteArray, weight: Int, italic: Boolean): Int = asking { loadOnce(bytes, weight, italic) }
        override fun named(family: String, weight: Int, italic: Boolean): Int = asking { named.getOrPut("$family|$weight|$italic") { fonts.named(family, weight, italic) } }
        override fun metrics(face: Int, into: FaceMetrics) = asking { fonts.metrics(face, into) }
        override fun smallCaps(face: Int): Int = asking { fonts.smallCaps(face) }

        override fun shape(face: Int, text: CharArray, start: Int, end: Int, rtl: Boolean, out: GlyphBuffer): Float {
            val key = keyOf(face, text, start, end)
            words[key]?.let { return copy(it, out) }
            if (shaper.parallel) return keep(key, out, shaper.shape(face, text, start, end, rtl, out))
            return asking {
                // Another thread may have shaped it while this one waited.
                val known = words[key]
                if (known != null) copy(known, out) else keep(key, out, shaper.shape(face, text, start, end, rtl, out))
            }
        }

        /** Runs a call to the platform with no other running; a worker first waits for the other workers. */
        private inline fun <T> asking(call: () -> T): T =
            if (worker) synchronized(turn) { synchronized(platform) { call() } } else synchronized(platform) { call() }
    }

    private fun keyOf(face: Int, text: CharArray, start: Int, end: Int): String {
        val chars = CharArray(end - start + 1)
        chars[0] = Char(face and 0xFFFF)
        System.arraycopy(text, start, chars, 1, end - start)
        return String(chars)
    }

    private fun keep(key: String, shaped: GlyphBuffer, total: Float): Float {
        val n = shaped.count
        val packed = FloatArray(2 + n * 4 + shaped.chars)
        packed[0] = total
        packed[1] = n.toFloat()
        for (i in 0 until n) {
            val at = 2 + i * 4
            packed[at] = Float.fromBits(shaped.ids[i]); packed[at + 1] = Float.fromBits(shaped.faces[i] + 1)
            packed[at + 2] = shaped.xs[i]; packed[at + 3] = shaped.ys[i]
        }
        System.arraycopy(shaped.advances, 0, packed, 2 + n * 4, shaped.chars)
        words.putIfAbsent(key, packed)
        shapes++ // a count to watch, not to trust exactly: two threads shaping at once may count one
        return total
    }

    /** A book's font file, loaded the first time any session asks for it (by its bytes, weight and slant). */
    private fun loadOnce(bytes: ByteArray, weight: Int, italic: Boolean): Int {
        val crc = CRC32().also { it.update(bytes) }.value
        return loaded.getOrPut("${bytes.size}|$crc|${bytes.contentHashCode()}|$weight|$italic") { fonts.load(bytes, weight, italic) }
    }
}
