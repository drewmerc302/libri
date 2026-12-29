@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package libri.app.audio

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import libri.core.sync.beads.BeadRows
import libri.core.sync.beads.Beads
import libri.core.sync.beads.PlainRows
import libri.ios.beads.libri_fits
import libri.ios.beads.libri_lay
import java.util.Random

/**
 * The search's inner loops in Libri's own C, eight beads at a time: the same file as Android's (app: cpp/bead_rows.c), built
 * into the app (beads.def), so there is no library to load.
 */
object FastRows : BeadRows {
    override fun fits(cost: ShortArray, n: Int, kind: ByteArray, pass: ShortArray, half: Int, out: IntArray) {
        if (out.isEmpty()) return
        cost.usePinned { c -> kind.usePinned { k -> pass.usePinned { p -> out.usePinned { o ->
            answered(libri_fits(c.addressOf(0), cost.size, n, k.addressOf(0), kind.size, p.addressOf(0), pass.size, half, o.addressOf(0), out.size))
        } } } }
    }

    override fun lay(cost: ShortArray, n: Int, kind: ByteArray, pass: ShortArray, half: Int, pieces: IntArray, out: IntArray) {
        if (pieces.isEmpty()) return
        cost.usePinned { c -> kind.usePinned { k -> pass.usePinned { p -> pieces.usePinned { w -> out.usePinned { o ->
            val to: CPointer<IntVar> = o.addressOf(0)
            answered(libri_lay(c.addressOf(0), cost.size, n, k.addressOf(0), kind.size, p.addressOf(0), pass.size, half, w.addressOf(0), pieces.size, to, out.size))
        } } } } }
    }

    private fun answered(wrong: Int) {
        if (wrong == 1) throw IndexOutOfBoundsException("bead rows")
        if (wrong != 0) throw OutOfMemoryError("bead rows")
    }

    /** These where they give the plain ones' numbers on a small clip, else the plain ones, as on Android. */
    val orPlain: BeadRows by lazy { if (agrees()) this else PlainRows }

    /** Both on a made clip over a made text, its last piece a short one: a few milliseconds. */
    internal fun agrees(): Boolean {
        val made = Random(1)
        val half = 61
        val n = 200
        val kind = ByteArray(5 * half + 13) { made.nextInt(Beads.KINDS).toByte() }
        val cost = ShortArray(n * Beads.KINDS) { made.nextInt(2000).toShort() }
        val pass = ShortArray(Beads.KINDS) { made.nextInt(800).toShort() }
        val pieces = IntArray(5) { it }
        fun of(rows: BeadRows) = listOf(
            IntArray(pieces.size).also { rows.fits(cost, n, kind, pass, half, it) },
            IntArray(4 * pieces.size).also { rows.lay(cost, n, kind, pass, half, pieces, it) },
        )
        return of(this).zip(of(PlainRows)).all { (a, b) -> a.contentEquals(b) }
    }
}
