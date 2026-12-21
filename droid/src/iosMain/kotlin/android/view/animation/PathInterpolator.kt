package android.view.animation

import kotlin.math.abs

/**
 * An easing along a Bézier curve from (0, 0) to (1, 1): cubic through two control points, or quadratic through one, as
 * on Android. The curve's x is solved for the input (Newton's method, then halving), and its y is the output.
 */
class PathInterpolator(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) : Interpolator {
    /** The quadratic curve through one control point, as the cubic that draws it. */
    constructor(controlX: Float, controlY: Float) : this(controlX * 2f / 3f, controlY * 2f / 3f, 1f / 3f + controlX * 2f / 3f, 1f / 3f + controlY * 2f / 3f)

    private fun curve(t: Float, p1: Float, p2: Float): Float {
        val u = 1f - t
        return 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t
    }

    private fun slope(t: Float, p1: Float, p2: Float): Float {
        val u = 1f - t
        return 3f * u * u * p1 + 6f * u * t * (p2 - p1) + 3f * t * t * (1f - p2)
    }

    override fun getInterpolation(input: Float): Float {
        if (input <= 0f) return 0f
        if (input >= 1f) return 1f
        var t = input
        repeat(8) {
            val err = curve(t, x1, x2) - input
            if (abs(err) < 1e-6f) return curve(t, y1, y2)
            val d = slope(t, x1, x2)
            if (abs(d) < 1e-6f) return@repeat
            t -= err / d
        }
        var lo = 0f
        var hi = 1f
        t = input
        repeat(30) {
            val x = curve(t, x1, x2)
            if (abs(x - input) < 1e-6f) return curve(t, y1, y2)
            if (x < input) lo = t else hi = t
            t = (lo + hi) / 2f
        }
        return curve(t, y1, y2)
    }
}
