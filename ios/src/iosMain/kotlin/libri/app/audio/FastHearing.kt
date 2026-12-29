@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package libri.app.audio

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import libri.core.sync.SyncParallel
import libri.core.sync.beads.Hearing
import libri.core.sync.beads.HearingLoops
import libri.core.sync.beads.PlainHearing
import libri.ios.beads.libri_bands
import libri.ios.beads.libri_even
import libri.ios.beads.libri_model
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The hearing's inner loops in Libri's own C: the same file as Android's (app: cpp/hearing.c), built into the app (beads.def). */
object FastHearing : HearingLoops {
    override fun bands(x: ShortArray, a: Int, b: Int, weights: FloatArray, from: IntArray, to: IntArray, out: FloatArray) {
        if (a >= b) return
        x.usePinned { s -> weights.usePinned { w -> from.usePinned { f -> to.usePinned { t -> out.usePinned { o ->
            libri_bands(s.addressOf(0), a, b, w.addressOf(0), f.addressOf(0), t.addressOf(0), o.addressOf(0))
        } } } } }
    }

    override fun even(e: FloatArray, n: Int, band: Int, floor: Double, round: Int) {
        if (n > 0) e.usePinned { libri_even(it.addressOf(0), n, band, floor, round) }
    }

    override fun model(g: FloatArray, n: Int, from: Int, a: Int, b: Int, model: FloatArray, sizes: IntArray, out: ByteArray) {
        if (a >= b || n < 1) return
        g.usePinned { i -> model.usePinned { m -> sizes.usePinned { s -> out.usePinned { o ->
            libri_model(i.addressOf(0), n, from, a, b, m.addressOf(0), s.addressOf(0), sizes.size, o.addressOf(0))
        } } } }
    }

    /** These where they hear a small made sound as the plain ones do, to a step of a score; else the plain ones, as on Android. */
    val orPlain: HearingLoops by lazy { if (agrees()) this else PlainHearing }

    /** Both on three seconds of tones and hiss that come and go, and of nothing. */
    internal fun agrees(): Boolean {
        val made = Random(1)
        val x = ShortArray(48_000) { i ->
            val on = if (i / 4000 % 3 == 0) 0.0 else 1.0
            (on * (5000 * sin(2 * PI * (200 + i / 100) * i / 16_000) + 2000 * made.nextGaussian())).toInt().toShort()
        }
        val alone = SyncParallel { n, task -> for (i in 0 until n) task(i) }
        val count = Hearing.framesOf(x.size.toLong())
        fun of(loops: HearingLoops) = Hearing.SHIPPED.scores(x, 0, count, alone, loops)
        val plain = of(PlainHearing)
        return of(this).withIndex().all { (i, b) -> abs((b.toInt() and Hearing.ONE) - (plain[i].toInt() and Hearing.ONE)) <= 1 }
    }
}
