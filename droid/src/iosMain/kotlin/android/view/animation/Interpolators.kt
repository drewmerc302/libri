package android.view.animation

import android.animation.TimeInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

interface Interpolator : TimeInterpolator

class LinearInterpolator : Interpolator {
    override fun getInterpolation(input: Float): Float = input
}

class DecelerateInterpolator(private val factor: Float = 1f) : Interpolator {
    override fun getInterpolation(input: Float): Float =
        if (factor == 1f) 1f - (1f - input) * (1f - input) else 1f - (1f - input).toDouble().pow(2.0 * factor).toFloat()
}

class AccelerateInterpolator(private val factor: Float = 1f) : Interpolator {
    override fun getInterpolation(input: Float): Float =
        if (factor == 1f) input * input else input.toDouble().pow(2.0 * factor).toFloat()
}

class AccelerateDecelerateInterpolator : Interpolator {
    override fun getInterpolation(input: Float): Float = (cos((input + 1f) * PI) / 2.0 + 0.5).toFloat()
}

class OvershootInterpolator(private val tension: Float = 2f) : Interpolator {
    override fun getInterpolation(input: Float): Float {
        val t = input - 1f
        return t * t * ((tension + 1f) * t + tension) + 1f
    }
}

class AnticipateInterpolator(private val tension: Float = 2f) : Interpolator {
    override fun getInterpolation(input: Float): Float = input * input * ((tension + 1f) * input - tension)
}

class AnticipateOvershootInterpolator(tension: Float = 2f, extraTension: Float = 1.5f) : Interpolator {
    private val tension = tension * extraTension
    private fun a(t: Float, s: Float) = t * t * ((s + 1f) * t - s)
    private fun o(t: Float, s: Float) = t * t * ((s + 1f) * t + s)
    override fun getInterpolation(input: Float): Float =
        if (input < 0.5f) 0.5f * a(input * 2f, tension) else 0.5f * (o(input * 2f - 2f, tension) + 2f)
}

class BounceInterpolator : Interpolator {
    private fun bounce(t: Float) = t * t * 8f
    override fun getInterpolation(input: Float): Float {
        val t = input * 1.1226f
        return when {
            t < 0.3535f -> bounce(t)
            t < 0.7408f -> bounce(t - 0.54719f) + 0.7f
            t < 0.9644f -> bounce(t - 0.8526f) + 0.9f
            else -> bounce(t - 1.0435f) + 0.95f
        }
    }
}

class CycleInterpolator(private val cycles: Float) : Interpolator {
    override fun getInterpolation(input: Float): Float = sin(2.0 * cycles * PI * input).toFloat()
}
