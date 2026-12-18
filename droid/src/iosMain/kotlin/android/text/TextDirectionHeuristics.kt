package android.text

/** Decides whether a paragraph runs right to left. */
interface TextDirectionHeuristic {
    fun isRtl(array: CharArray, start: Int, count: Int): Boolean
    fun isRtl(cs: CharSequence, start: Int, count: Int): Boolean
}

object TextDirectionHeuristics {
    private class Fixed(private val rtl: Boolean) : TextDirectionHeuristic {
        override fun isRtl(array: CharArray, start: Int, count: Int) = rtl
        override fun isRtl(cs: CharSequence, start: Int, count: Int) = rtl
    }

    /** The first strongly directional character decides; `default` when there is none. */
    private class FirstStrong(private val default: Boolean) : TextDirectionHeuristic {
        override fun isRtl(array: CharArray, start: Int, count: Int) = isRtl(array.concatToString(), start, count)
        override fun isRtl(cs: CharSequence, start: Int, count: Int): Boolean {
            var i = start
            val end = start + count
            while (i < end) {
                val c = cs[i]
                var cp = c.code
                if (c.isHighSurrogate() && i + 1 < end && cs[i + 1].isLowSurrogate()) {
                    cp = 0x10000 + ((c.code - 0xD800) shl 10) + (cs[i + 1].code - 0xDC00)
                    i++
                }
                if (TextEngine.isStrongRtl(cp)) return true
                if (cp < 0x10000 && TextEngine.isStrongLtr(cp.toChar())) return false
                i++
            }
            return default
        }
    }

    private class AnyRtl(private val default: Boolean) : TextDirectionHeuristic {
        override fun isRtl(array: CharArray, start: Int, count: Int) = isRtl(array.concatToString(), start, count)
        override fun isRtl(cs: CharSequence, start: Int, count: Int): Boolean {
            for (i in start until start + count) if (TextEngine.isStrongRtl(cs[i].code)) return true
            return default
        }
    }

    val LTR: TextDirectionHeuristic = Fixed(false)
    val RTL: TextDirectionHeuristic = Fixed(true)
    val FIRSTSTRONG_LTR: TextDirectionHeuristic = FirstStrong(false)
    val FIRSTSTRONG_RTL: TextDirectionHeuristic = FirstStrong(true)
    val ANYRTL_LTR: TextDirectionHeuristic = AnyRtl(false)
    /** The device locale: left to right (the app's strings are left to right; a locale hook can replace it). */
    val LOCALE: TextDirectionHeuristic = FIRSTSTRONG_LTR
}
