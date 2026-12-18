package libri.engine.util

import libri.engine.port.*

/**
 * Gives every distinct piece of text one small number, without making a String to look it up, so the engine compares
 * names as numbers. Not thread-safe: one per book session.
 */
class Interner(capacity: Int = 512) {
    private var table = IntArray(tableSizeFor(capacity)) { -1 }
    private var starts = IntArray(capacity + 1)
    private var hashes = IntArray(capacity)
    private var pool = CharArray(capacity * 8)
    private var poolSize = 0

    /** How many distinct texts are held; their numbers are 0 until size. */
    var size = 0
        private set

    /** The number for chars[start, end), given a new one when not seen before. */
    fun intern(chars: CharArray, start: Int, end: Int): Int {
        val h = hashOf(chars, start, end)
        val slot = slotFor(chars, start, end, h)
        val found = table[slot]
        return if (found >= 0) found else add(chars, start, end, h, slot)
    }

    fun intern(text: String): Int {
        val chars = text.toCharArray()
        return intern(chars, 0, chars.size)
    }

    /** The number for chars[start, end), or -1 when it was never interned. */
    fun find(chars: CharArray, start: Int, end: Int): Int = table[slotFor(chars, start, end, hashOf(chars, start, end))]

    fun find(text: String): Int {
        val chars = text.toCharArray()
        return find(chars, 0, chars.size)
    }

    fun text(id: Int): String = String(pool, starts[id], starts[id + 1] - starts[id])

    private fun slotFor(chars: CharArray, start: Int, end: Int, h: Int): Int {
        val mask = table.size - 1
        var slot = h and mask
        while (true) {
            val id = table[slot]
            if (id < 0 || (hashes[id] == h && same(id, chars, start, end))) return slot
            slot = (slot + 1) and mask
        }
    }

    private fun same(id: Int, chars: CharArray, start: Int, end: Int): Boolean {
        val from = starts[id]
        if (starts[id + 1] - from != end - start) return false
        for (i in 0 until end - start) if (pool[from + i] != chars[start + i]) return false
        return true
    }

    private fun add(chars: CharArray, start: Int, end: Int, h: Int, slot: Int): Int {
        val id = size
        val length = end - start
        if (id >= hashes.size) {
            hashes = hashes.copyOf(hashes.size * 2)
            starts = starts.copyOf(hashes.size + 1)
        }
        if (poolSize + length > pool.size) pool = pool.copyOf(maxOf(pool.size * 2, poolSize + length))
        System.arraycopy(chars, start, pool, poolSize, length)
        starts[id] = poolSize
        poolSize += length
        starts[id + 1] = poolSize
        hashes[id] = h
        table[slot] = id
        size = id + 1
        if (size * 2 > table.size) rehash()
        return id
    }

    private fun rehash() {
        val bigger = IntArray(table.size * 2) { -1 }
        val mask = bigger.size - 1
        for (id in 0 until size) {
            var slot = hashes[id] and mask
            while (bigger[slot] >= 0) slot = (slot + 1) and mask
            bigger[slot] = id
        }
        table = bigger
    }

    companion object {
        /** FNV-1a over the chars; the same hash the app uses for ids. */
        fun hashOf(chars: CharArray, start: Int, end: Int): Int {
            var h = -0x7ee3623b // 2166136261
            for (i in start until end) h = (h xor chars[i].code) * 16777619
            return h
        }

        private fun tableSizeFor(capacity: Int): Int {
            var n = 16
            while (n < capacity * 2) n = n shl 1
            return n
        }
    }
}
