package libri.engine.port.bidi

/**
 * The Unicode Bidirectional Algorithm (UAX #9) for one text with a given paragraph level: explicit embeddings, overrides
 * and isolates (X1 to X10, isolating run sequences), weak types W1 to W7, brackets N0 (BD16), neutrals N1 and N2,
 * implicit levels I1 and I2, and L1. The paragraph level is given, so P2 and P3 are not run (FSI still looks at its own
 * content, X5c). A paragraph separator inside the text ends a paragraph; each is resolved on its own.
 */
internal object UnicodeBidi {
    const val L = 0
    const val R = 1
    const val AL = 2
    const val EN = 3
    const val ES = 4
    const val ET = 5
    const val AN = 6
    const val CS = 7
    const val NSM = 8
    const val BN = 9
    const val B = 10
    const val S = 11
    const val WS = 12
    const val ON = 13
    const val LRE = 14
    const val LRO = 15
    const val RLE = 16
    const val RLO = 17
    const val PDF = 18
    const val LRI = 19
    const val RLI = 20
    const val FSI = 21
    const val PDI = 22

    private const val MAX_DEPTH = 125
    private const val MAX_BRACKET_DEPTH = 63

    // java.text.Bidi (ICU) does not run the algorithm when the text is plainly one direction; it gives every char the
    // paragraph level. Same flags as ICU, so the levels (not just their parity) agree with the JVM.
    private const val MASK_RTL = (1 shl R) or (1 shl AL) or (1 shl RLE) or (1 shl RLO) or (1 shl RLI)
    private const val MASK_LTR = (1 shl L) or (1 shl EN) or (1 shl AN) or (1 shl LRE) or (1 shl LRO) or (1 shl LRI)
    private const val EXPLICIT_CLASSES = (1 shl LRE) or (1 shl LRO) or (1 shl RLE) or (1 shl RLO) or (1 shl PDF) or (1 shl LRI) or
        (1 shl RLI) or (1 shl FSI) or (1 shl PDI)
    private const val MASK_POSSIBLE_N = (1 shl CS) or (1 shl ES) or (1 shl ET) or (1 shl ON) or (1 shl B) or (1 shl S) or (1 shl WS) or
        (1 shl BN) or (1 shl LRE) or (1 shl RLE) or (1 shl LRO) or (1 shl RLO) or (1 shl PDF) or (1 shl LRI) or (1 shl RLI) or
        (1 shl FSI) or (1 shl PDI)

    private val low = ByteArray(0x250).also { for (i in it.indices) it[i] = search(i).toByte() }

    private fun search(cp: Int): Int {
        val a = BidiTables.CLASS_RANGES
        var lo = 0
        var hi = a.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if ((a[mid] shr 5) <= cp) lo = mid else hi = mid - 1
        }
        return a[lo] and 31
    }

    fun classOf(cp: Int): Int = if (cp < low.size) low[cp].toInt() else search(cp)

    /** The levels of text[0 until length], one per char (both halves of a surrogate pair get the pair's level). */
    fun levels(text: CharArray, length: Int, paraLevel: Int): ByteArray {
        val out = ByteArray(length)
        if (length == 0) return out
        val orig = ByteArray(length)
        var mask = 0
        var i = 0
        while (i < length) {
            val c = text[i].code
            if (c in 0xD800..0xDBFF && i + 1 < length && text[i + 1].code in 0xDC00..0xDFFF) {
                val cls = classOf(((c - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000)
                orig[i] = cls.toByte(); orig[i + 1] = cls.toByte()
                mask = mask or (1 shl cls) or (1 shl BN) // ICU makes the trail surrogate a BN: counts as a possible neutral
                i += 2
            } else {
                val cls = classOf(c)
                orig[i] = cls.toByte()
                mask = mask or (1 shl cls)
                i++
            }
        }
        var r: Resolver? = null
        var flags = mask
        if (mask and EXPLICIT_CLASSES != 0) {
            r = Resolver(text, length, paraLevel, orig, out)
            flags = r.explicitAll() or (mask and (1 shl BN)) // the flags ICU sees once explicit levels and overrides are in
        }
        // ICU's direction from flags: plainly left to right or plainly right to left text gets one level throughout.
        if (paraLevel and 1 == 0) {
            if (flags and MASK_RTL == 0 && !(flags and (1 shl AN) != 0 && flags and MASK_POSSIBLE_N != 0)) return out
        } else if (flags and MASK_LTR == 0) { out.fill(paraLevel.toByte()); return out }
        if (r == null) r = Resolver(text, length, paraLevel, orig, out)
        var ps = 0
        while (ps < length) {
            var pe = ps
            while (pe < length && orig[pe].toInt() != B) pe++
            if (pe < length) pe++
            r.paragraph(ps, pe)
            ps = pe
        }
        return out
    }

    private fun closerOf(c: Int): Int { // canonical closing bracket if c opens a pair, else 0
        if (c < 0x28 || c > 0xFF63) return 0
        val a = BidiTables.BRACKET_OPEN
        var lo = 0
        var hi = a.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = a[mid]
            if (v < c) lo = mid + 1 else if (v > c) hi = mid - 1 else return BidiTables.BRACKET_OPEN_CLOSER[mid]
        }
        return 0
    }

    private fun closerId(c0: Int): Int { // canonical id if c closes a pair, else 0
        if (c0 < 0x28 || c0 > 0xFF63) return 0
        val c = if (c0 == 0x2329) 0x3008 else if (c0 == 0x232A) 0x3009 else c0
        val a = BidiTables.BRACKET_CLOSERS
        var lo = 0
        var hi = a.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = a[mid]
            if (v < c) lo = mid + 1 else if (v > c) hi = mid - 1 else return c
        }
        return 0
    }

    private class Resolver(val text: CharArray, val n: Int, val para: Int, val orig: ByteArray, val res: ByteArray) {
        val cur = ByteArray(n)
        val expl = ByteArray(n)
        val match = IntArray(n)
        val kept = IntArray(n)
        val runBegin = IntArray(n + 1)
        val runEnd = IntArray(n + 1)
        val runOf = IntArray(n)
        val seq = IntArray(n)
        val seqT = ByteArray(n)
        val pairClose = IntArray(n)
        val stk = IntArray(n)
        val sLevel = IntArray(MAX_DEPTH + 2)
        val sOver = IntArray(MAX_DEPTH + 2)
        val sIso = BooleanArray(MAX_DEPTH + 2)
        val brClose = IntArray(MAX_BRACKET_DEPTH)
        val brPos = IntArray(MAX_BRACKET_DEPTH)

        private fun removed(t: Int) = t == BN || t == LRE || t == RLE || t == LRO || t == RLO || t == PDF
        private fun initiator(t: Int) = t == LRI || t == RLI || t == FSI
        private fun isolate(t: Int) = t == LRI || t == RLI || t == FSI || t == PDI

        private var explicitDone = false

        /** X1 to X8 over every paragraph; returns ICU's direction flags for the text (classes after overrides). */
        fun explicitAll(): Int {
            var f = 0
            var ps = 0
            while (ps < n) {
                var pe = ps
                while (pe < n && orig[pe].toInt() != B) pe++
                if (pe < n) pe++
                matchIsolates(ps, pe)
                f = f or explicit(ps, pe)
                ps = pe
            }
            explicitDone = true
            return f
        }

        private fun lr(level: Int) = 1 shl (level and 1)

        /** ICU flags the direction of the level a char sits at, when that level is an embedding's (not an isolate's). */
        private fun lrIn(sp: Int) = if (sIso[sp]) 0 else lr(sLevel[sp])

        fun paragraph(s: Int, e: Int) {
            if (!explicitDone) { matchIsolates(s, e); explicit(s, e) }
            // X9: the kept chars, in level runs.
            var m = 0
            var runs = 0
            var prevLevel = -1
            for (i in s until e) {
                if (removed(orig[i].toInt())) continue
                val lv = expl[i].toInt()
                if (lv != prevLevel) {
                    if (runs > 0) runEnd[runs - 1] = m
                    runBegin[runs++] = m
                    prevLevel = lv
                }
                runOf[i] = runs - 1
                kept[m++] = i
            }
            if (runs > 0) runEnd[runs - 1] = m
            // X10: isolating run sequences.
            for (r0 in 0 until runs) {
                val first = kept[runBegin[r0]]
                if (orig[first].toInt() == PDI && match[first] >= 0) continue
                var len = 0
                var r = r0
                while (true) {
                    for (k in runBegin[r] until runEnd[r]) seq[len++] = kept[k]
                    val last = seq[len - 1]
                    if (initiator(orig[last].toInt()) && match[last] >= 0) r = runOf[match[last]] else break
                }
                val prevIdx = runBegin[r0] - 1
                val sPrev = if (prevIdx >= 0) expl[kept[prevIdx]].toInt() else para
                val last = seq[len - 1]
                val sNext = if (initiator(orig[last].toInt())) para else if (runEnd[r] < m) expl[kept[runEnd[r]]].toInt() else para
                sequence(len, expl[first].toInt(), sPrev, sNext)
            }
            // Chars removed by X9 take the level of the char after them (java.text.Bidi does; the paragraph's last char is
            // reset by L1 below).
            var i = e - 1
            while (i >= s) {
                if (removed(orig[i].toInt())) res[i] = if (i + 1 < e) res[i + 1] else para.toByte()
                i--
            }
            // L1: separators, and white space and isolate/removed chars before them or at the end, go to the paragraph level.
            var trailing = true
            i = e - 1
            while (i >= s) {
                val t = orig[i].toInt()
                if (t == B || t == S) { res[i] = para.toByte(); trailing = true }
                else if (t == WS || isolate(t) || removed(t)) { if (trailing) res[i] = para.toByte() }
                else trailing = false
                i--
            }
        }

        /** BD9: the matching PDI of each isolate initiator (and back). */
        private fun matchIsolates(s: Int, e: Int) {
            var sp = 0
            for (i in s until e) {
                match[i] = -1
                val t = orig[i].toInt()
                if (initiator(t)) stk[sp++] = i
                else if (t == PDI && sp > 0) { val o = stk[--sp]; match[o] = i; match[i] = o }
            }
        }

        /** X1 to X8. */
        private fun explicit(s: Int, e: Int): Int {
            var f = 0
            var sp = 0
            sLevel[0] = para; sOver[0] = -1; sIso[0] = false
            var overflowIsolate = 0
            var overflowEmbedding = 0
            var validIsolate = 0
            for (i in s until e) {
                val t = orig[i].toInt()
                cur[i] = orig[i]
                when (t) {
                    RLE, LRE, RLO, LRO -> {
                        expl[i] = sLevel[sp].toByte()
                        val rtl = t == RLE || t == RLO
                        val lv = sLevel[sp]
                        val nl = if (rtl) (lv + 1) or 1 else (lv + 2) and 1.inv()
                        f = f or (1 shl BN)
                        if (nl <= MAX_DEPTH && overflowIsolate == 0 && overflowEmbedding == 0) {
                            sp++
                            sLevel[sp] = nl; sOver[sp] = if (t == RLO) R else if (t == LRO) L else -1; sIso[sp] = false
                        } else if (overflowIsolate == 0) overflowEmbedding++
                    }
                    RLI, LRI, FSI -> {
                        expl[i] = sLevel[sp].toByte()
                        if (sOver[sp] >= 0) cur[i] = sOver[sp].toByte()
                        val st = if (t == FSI) firstStrong(i + 1, if (match[i] >= 0) match[i] else e) else -1
                        val rtl = if (t == FSI) st == 1 else t == RLI
                        val lv = sLevel[sp]
                        val nl = if (rtl) (lv + 1) or 1 else (lv + 2) and 1.inv()
                        f = f or (1 shl ON) or lrIn(sp)
                        if (nl <= MAX_DEPTH && overflowIsolate == 0 && overflowEmbedding == 0) {
                            validIsolate++
                            sp++
                            sLevel[sp] = nl; sOver[sp] = -1; sIso[sp] = true
                            if (!(t == FSI && st < 0 && match[i] < 0 && e < n)) f = f or (1 shl (if (rtl) RLI else LRI))
                        } else overflowIsolate++
                    }
                    PDI -> {
                        if (overflowIsolate > 0) overflowIsolate--
                        else if (validIsolate > 0) {
                            overflowEmbedding = 0
                            while (!sIso[sp]) sp--
                            sp--
                            validIsolate--
                        }
                        expl[i] = sLevel[sp].toByte()
                        if (sOver[sp] >= 0) cur[i] = sOver[sp].toByte()
                        f = f or (1 shl ON) or lrIn(sp)
                    }
                    PDF -> {
                        expl[i] = sLevel[sp].toByte()
                        f = f or (1 shl BN)
                        if (overflowIsolate > 0) { } else if (overflowEmbedding > 0) overflowEmbedding--
                        else if (!sIso[sp] && sp >= 1) sp--
                    }
                    B -> { expl[i] = para.toByte(); f = f or (1 shl B) }
                    BN -> { expl[i] = sLevel[sp].toByte(); f = f or (1 shl BN) }
                    else -> {
                        expl[i] = sLevel[sp].toByte()
                        if (sOver[sp] >= 0) { cur[i] = sOver[sp].toByte(); f = f or (1 shl sOver[sp]) } else f = f or (1 shl t) or lrIn(sp)
                    }
                }
            }
            return f
        }

        /** P2 and P3 on [from, to), skipping isolates. */
        private fun firstStrong(from: Int, to: Int): Int {
            var j = from
            while (j < to) {
                val t = orig[j].toInt()
                if (t == L) return 0
                if (t == R || t == AL) return 1
                if (initiator(t)) { if (match[j] < 0) return -1; j = match[j] }
                j++
            }
            return -1
        }

        private fun strongOf(t: Int): Int = when (t) { L -> L; R, EN, AN -> R; else -> -1 }

        /** One isolating run sequence: seq[0 until len] resolved into res. */
        private fun sequence(len: Int, level: Int, prevLevel: Int, nextLevel: Int) {
            val t = seqT
            for (k in 0 until len) t[k] = cur[seq[k]]
            val sos = if (maxOf(prevLevel, level) and 1 == 1) R else L
            val eos = if (maxOf(nextLevel, level) and 1 == 1) R else L
            val e = if (level and 1 == 1) R else L

            // W1 to W3
            var prev = sos
            var lastStrong = sos
            for (k in 0 until len) {
                var ty = t[k].toInt()
                if (ty == NSM) { ty = prev; t[k] = ty.toByte() }
                prev = if (isolate(ty)) ON else ty
                if (ty == L || ty == R || ty == AL) lastStrong = ty
                else if (ty == EN && lastStrong == AL) t[k] = AN.toByte()
            }
            for (k in 0 until len) if (t[k].toInt() == AL) t[k] = R.toByte()
            // W4
            for (k in 1 until len - 1) {
                val ty = t[k].toInt()
                if (ty == ES) { if (t[k - 1].toInt() == EN && t[k + 1].toInt() == EN) t[k] = EN.toByte() }
                else if (ty == CS) {
                    val a = t[k - 1].toInt()
                    if ((a == EN || a == AN) && a == t[k + 1].toInt()) t[k] = a.toByte()
                }
            }
            // W5, W6
            var k = 0
            while (k < len) {
                val ty = t[k].toInt()
                if (ty == ET) {
                    var b = k
                    while (b < len && t[b].toInt() == ET) b++
                    val en = (k > 0 && t[k - 1].toInt() == EN) || (b < len && t[b].toInt() == EN)
                    val v = if (en) EN else ON
                    for (j in k until b) t[j] = v.toByte()
                    k = b
                } else {
                    if (ty == ES || ty == CS) t[k] = ON.toByte()
                    k++
                }
            }
            // W7
            lastStrong = sos
            for (j in 0 until len) {
                val ty = t[j].toInt()
                if (ty == L || ty == R) lastStrong = ty
                else if (ty == EN && lastStrong == L) t[j] = L.toByte()
            }
            brackets(len, e, sos)
            // N1, N2
            k = 0
            while (k < len) {
                val ty = t[k].toInt()
                if (ty == B || ty == S || ty == WS || ty == ON || isolate(ty)) {
                    var b = k + 1
                    while (b < len) {
                        val u = t[b].toInt()
                        if (u == B || u == S || u == WS || u == ON || isolate(u)) b++ else break
                    }
                    val lead = if (k == 0) sos else strongOf(t[k - 1].toInt())
                    val trail = if (b == len) eos else strongOf(t[b].toInt())
                    val v = (if (lead == trail) lead else e).toByte()
                    for (j in k until b) t[j] = v
                    k = b
                } else k++
            }
            // I1, I2
            for (j in 0 until len) {
                val ty = t[j].toInt()
                var lv = level
                if (level and 1 == 0) { if (ty == R) lv += 1 else if (ty == AN || ty == EN) lv += 2 }
                else if (ty == L || ty == EN || ty == AN) lv += 1
                res[seq[j]] = lv.toByte()
            }
        }

        /** N0. */
        private fun brackets(len: Int, e: Int, sos: Int) {
            // BD16: pairs, recorded as pairClose[opening index] = closing index.
            var any = false
            var sp = 0
            var stopped = false
            for (k in 0 until len) pairClose[k] = -1
            for (k in 0 until len) {
                if (stopped) break
                if (seqT[k].toInt() != ON) continue
                val c = text[seq[k]].code
                val cl = closerOf(c)
                if (cl != 0) {
                    if (sp == MAX_BRACKET_DEPTH) { stopped = true; continue }
                    brClose[sp] = cl; brPos[sp] = k; sp++
                } else {
                    val id = closerId(c)
                    if (id == 0) continue
                    var d = sp - 1
                    while (d >= 0 && brClose[d] != id) d--
                    if (d >= 0) { pairClose[brPos[d]] = k; any = true; sp = d }
                }
            }
            if (!any) return
            val t = seqT
            val opp = if (e == L) R else L
            var ctxPos = 0 // t[0 until ctxPos] has been scanned for the last strong type
            var ctxStrong = sos
            for (o in 0 until len) {
                val c = pairClose[o]
                if (c < 0) continue
                var foundE = false
                var foundOpp = false
                for (j in o + 1 until c) {
                    val st = strongOf(t[j].toInt())
                    if (st == e) { foundE = true; break } else if (st >= 0) foundOpp = true
                }
                val dir: Int
                if (foundE) dir = e
                else if (foundOpp) {
                    while (ctxPos < o) { val st = strongOf(t[ctxPos].toInt()); if (st >= 0) ctxStrong = st; ctxPos++ }
                    dir = if (ctxStrong == opp) opp else e
                } else continue
                t[o] = dir.toByte(); t[c] = dir.toByte()
                var j = o + 1
                while (j < c && orig[seq[j]].toInt() == NSM) { t[j] = dir.toByte(); j++ }
                // UAX #9 also changes NSMs after the closing bracket; java.text.Bidi (ICU) does not, so neither do we.
            }
        }
    }
}
