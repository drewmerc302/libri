package android.animation

import android.view.Choreographer
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.roundToInt

fun interface TimeInterpolator {
    fun getInterpolation(input: Float): Float
}

fun interface TypeEvaluator<T> {
    fun evaluate(fraction: Float, startValue: T, endValue: T): T
}

class FloatEvaluator : TypeEvaluator<Number> {
    override fun evaluate(fraction: Float, startValue: Number, endValue: Number): Number {
        val s = startValue.toFloat()
        return s + fraction * (endValue.toFloat() - s)
    }
}

class IntEvaluator : TypeEvaluator<Int> {
    override fun evaluate(fraction: Float, startValue: Int, endValue: Int): Int = (startValue + fraction * (endValue - startValue)).toInt()
}

class ArgbEvaluator : TypeEvaluator<Any> {
    override fun evaluate(fraction: Float, startValue: Any, endValue: Any): Any {
        val s = startValue as Int
        val e = endValue as Int
        fun ch(shift: Int): Int {
            val a = (s ushr shift) and 0xFF
            val b = (e ushr shift) and 0xFF
            return (a + fraction * (b - a)).roundToInt().coerceIn(0, 255)
        }
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    companion object {
        private val instance = ArgbEvaluator()
        fun getInstance(): ArgbEvaluator = instance
    }
}

/** Something that runs for a time and tells listeners as it goes. */
abstract class Animator {
    interface AnimatorListener {
        fun onAnimationStart(animation: Animator)
        fun onAnimationEnd(animation: Animator)
        fun onAnimationCancel(animation: Animator)
        fun onAnimationRepeat(animation: Animator)

        fun onAnimationStart(animation: Animator, isReverse: Boolean) = onAnimationStart(animation)
        fun onAnimationEnd(animation: Animator, isReverse: Boolean) = onAnimationEnd(animation)
    }

    interface AnimatorPauseListener {
        fun onAnimationPause(animation: Animator)
        fun onAnimationResume(animation: Animator)
    }

    internal val listeners = ArrayList<AnimatorListener>()
    private val pauseListeners = ArrayList<AnimatorPauseListener>()

    abstract fun start()
    abstract fun cancel()
    abstract fun end()
    abstract fun isRunning(): Boolean
    open fun isStarted(): Boolean = isRunning()
    abstract fun getDuration(): Long
    abstract fun setDuration(duration: Long): Animator
    abstract fun getStartDelay(): Long
    abstract fun setStartDelay(startDelay: Long)
    abstract fun setInterpolator(value: TimeInterpolator?)
    open fun getInterpolator(): TimeInterpolator? = null
    open fun pause() {}
    open fun resume() {}
    open fun isPaused(): Boolean = false
    open fun setTarget(target: Any?) {}

    val isRunning: Boolean get() = isRunning()
    val isStarted: Boolean get() = isStarted()
    val isPaused: Boolean get() = isPaused()
    var duration: Long
        get() = getDuration()
        set(value) { setDuration(value) }
    var startDelay: Long
        get() = getStartDelay()
        set(value) { setStartDelay(value) }
    var interpolator: TimeInterpolator?
        get() = getInterpolator()
        set(value) { setInterpolator(value) }

    open fun addListener(listener: AnimatorListener) { listeners.add(listener) }
    open fun removeListener(listener: AnimatorListener) { listeners.remove(listener) }
    open fun getListeners(): ArrayList<AnimatorListener> = ArrayList(listeners)
    open fun removeAllListeners() { listeners.clear(); pauseListeners.clear() }
    open fun addPauseListener(listener: AnimatorPauseListener) { pauseListeners.add(listener) }
    open fun removePauseListener(listener: AnimatorPauseListener) { pauseListeners.remove(listener) }

    internal fun firePause(paused: Boolean) {
        for (l in ArrayList(pauseListeners)) if (paused) l.onAnimationPause(this) else l.onAnimationResume(this)
    }

    internal fun fireStart(reverse: Boolean) { for (l in ArrayList(listeners)) l.onAnimationStart(this, reverse) }
    internal fun fireEnd(reverse: Boolean) { for (l in ArrayList(listeners)) l.onAnimationEnd(this, reverse) }
    internal fun fireCancel() { for (l in ArrayList(listeners)) l.onAnimationCancel(this) }
    internal fun fireRepeat() { for (l in ArrayList(listeners)) l.onAnimationRepeat(this) }

    companion object {
        const val DURATION_INFINITE = -1L
    }
}

/** An AnimatorListener with nothing in every method: override the ones that matter. */
abstract class AnimatorListenerAdapter : Animator.AnimatorListener, Animator.AnimatorPauseListener {
    override fun onAnimationCancel(animation: Animator) {}
    override fun onAnimationEnd(animation: Animator) {}
    override fun onAnimationRepeat(animation: Animator) {}
    override fun onAnimationStart(animation: Animator) {}
    override fun onAnimationPause(animation: Animator) {}
    override fun onAnimationResume(animation: Animator) {}
}

/** A value moving from one to another over a duration, one step per frame of the Choreographer. */
open class ValueAnimator : Animator() {
    fun interface AnimatorUpdateListener {
        fun onAnimationUpdate(animation: ValueAnimator)
    }

    private var values: Array<Any> = arrayOf(0f, 1f)
    private var evaluator: TypeEvaluator<Any>? = null
    private var kind = 0 // 0 float, 1 int, 2 argb, 3 object
    private var durationMs = 300L
    private var startDelayMs = 0L
    private var interpolatorValue: TimeInterpolator? = AccelerateDecelerateInterpolator()
    private var repeatCountValue = 0
    private var repeatModeValue = RESTART
    private val updateListeners = ArrayList<AnimatorUpdateListener>()

    private var running = false
    private var started = false
    private var paused = false
    private var reversing = false
    private var startTimeNanos = -1L
    private var pausedAt = 0L
    private var playedRepeats = 0
    private var fraction = 0f
    private var lastPlay = 0f
    private var currentValue: Any = 0f
    private var delayDone = false
    private var seeked = -1L
    private val callback = Choreographer.FrameCallback { step(it) }

    // ---- values ----
    open fun setFloatValues(vararg v: Float) { values = Array(v.size) { v[it] }; kind = 0; currentValue = v.firstOrNull() ?: 0f }
    open fun setIntValues(vararg v: Int) { values = Array(v.size) { v[it] }; kind = 1; currentValue = v.firstOrNull() ?: 0 }
    open fun setObjectValues(vararg v: Any) { values = arrayOf(*v); kind = 3; currentValue = v.firstOrNull() ?: 0 }
    open fun setEvaluator(e: TypeEvaluator<*>?) { @Suppress("UNCHECKED_CAST") run { evaluator = e as TypeEvaluator<Any>? } }

    // ---- configuration ----
    override fun getDuration(): Long = durationMs
    override fun setDuration(duration: Long): ValueAnimator {
        require(duration >= 0) { "Animators cannot have negative duration: $duration" }
        durationMs = duration
        return this
    }
    override fun getStartDelay(): Long = startDelayMs
    override fun setStartDelay(startDelay: Long) { startDelayMs = startDelay }
    override fun setInterpolator(value: TimeInterpolator?) { interpolatorValue = value ?: LinearInterpolator() }
    override fun getInterpolator(): TimeInterpolator? = interpolatorValue

    fun getRepeatCount(): Int = repeatCountValue
    fun setRepeatCount(value: Int) { repeatCountValue = value }
    fun getRepeatMode(): Int = repeatModeValue
    fun setRepeatMode(value: Int) { repeatModeValue = value }
    var repeatCount: Int
        get() = repeatCountValue
        set(value) { repeatCountValue = value }
    var repeatMode: Int
        get() = repeatModeValue
        set(value) { repeatModeValue = value }

    fun addUpdateListener(listener: AnimatorUpdateListener) { updateListeners.add(listener) }
    fun removeUpdateListener(listener: AnimatorUpdateListener) { updateListeners.remove(listener) }
    fun removeAllUpdateListeners() { updateListeners.clear() }
    override fun removeAllListeners() { super.removeAllListeners(); updateListeners.clear() }

    fun getAnimatedValue(): Any = currentValue
    val animatedValue: Any get() = currentValue
    fun getAnimatedFraction(): Float = fraction
    val animatedFraction: Float get() = fraction

    fun getCurrentPlayTime(): Long = (fractionTimeNow() * durationMs).toLong()
    fun setCurrentPlayTime(playTime: Long) {
        seeked = playTime
        if (running) startTimeNanos = -1L else apply((playTime.toFloat() / maxOf(1L, durationMs)).coerceIn(0f, 1f))
    }
    private fun fractionTimeNow(): Float = cycleFraction()

    // ---- running ----
    override fun isRunning(): Boolean = running
    override fun isStarted(): Boolean = started
    override fun isPaused(): Boolean = paused

    override fun start() = start(false)

    private fun start(playReverse: Boolean) {
        if (running || started) endInternal(canceled = false, silent = true)
        reversing = playReverse
        started = true
        running = true
        paused = false
        playedRepeats = 0
        startTimeNanos = -1L
        delayDone = startDelayMs == 0L
        if (!areAnimatorsEnabled()) {
            // Animators off (a setting): the end at once, with the notices a run would have given.
            fireStart(reversing)
            apply(if (reversing) 0f else 1f)
            endInternal(canceled = false, silent = false, atEnd = false)
            return
        }
        if (delayDone) {
            fireStart(reversing)
            apply(if (reversing) 1f else 0f)
        }
        Choreographer.getInstance().postFrameCallback(callback)
    }

    fun reverse() {
        if (running) {
            // From where it is, back the other way.
            reversing = !reversing
            startTimeNanos = -1L
            playedRepeats = 0
            seeked = (cycleFraction() * durationMs).toLong()
            return
        }
        start(true)
    }

    /** Where in one cycle of the run the animation is, for the way it now runs. */
    private fun cycleFraction(): Float = if (reversing) 1f - lastPlay else lastPlay

    override fun pause() {
        if (running && !paused) { paused = true; pausedAt = Choreographer.getInstance().frameTimeNanos; Choreographer.getInstance().removeFrameCallback(callback); firePause(true) }
    }

    override fun resume() {
        if (paused) {
            paused = false
            startTimeNanos = -1L
            playedRepeats = 0
            seeked = (cycleFraction() * durationMs).toLong()
            Choreographer.getInstance().postFrameCallback(callback)
            firePause(false)
        }
    }

    override fun cancel() {
        if (!started && !running) return
        endInternal(canceled = true, silent = false)
    }

    /** Jumps to the end value (the start when reversing) and finishes. */
    override fun end() {
        if (!started && !running) return
        if (!delayDone) fireStart(reversing)
        apply(if (reversing) 0f else 1f)
        endInternal(canceled = false, silent = false)
    }

    private fun endInternal(canceled: Boolean, silent: Boolean, atEnd: Boolean = true) {
        val wasStarted = started
        val wasReverse = reversing
        running = false
        started = false
        paused = false
        Choreographer.getInstance().removeFrameCallback(callback)
        if (silent || !wasStarted) return
        if (canceled) fireCancel()
        fireEnd(wasReverse)
    }

    private fun step(frameTimeNanos: Long) {
        if (!running || paused) return
        if (startTimeNanos < 0) {
            val offset = if (seeked >= 0) seeked * 1_000_000L else 0L
            startTimeNanos = frameTimeNanos - offset
            seeked = -1L
            if (!delayDone) startTimeNanos += startDelayMs * 1_000_000L
        }
        val elapsed = frameTimeNanos - startTimeNanos
        if (!delayDone) {
            if (elapsed < 0) { Choreographer.getInstance().postFrameCallback(callback); return }
            delayDone = true
            fireStart(reversing)
        }
        val durNanos = durationMs * 1_000_000L
        val cycles = if (durNanos <= 0L) Double.MAX_VALUE else elapsed.toDouble() / durNanos.toDouble()
        val cycle = cycles.toInt()
        var frac = cycles - cycle
        if (repeatCountValue != INFINITE && cycle > repeatCountValue) {
            apply(if (reversing) 0f else 1f)
            endInternal(canceled = false, silent = false)
            return
        }
        while (playedRepeats < cycle && (repeatCountValue == INFINITE || playedRepeats < repeatCountValue)) {
            playedRepeats++
            fireRepeat()
        }
        var f = frac.toFloat()
        val odd = cycle % 2 == 1
        if (repeatModeValue == REVERSE && odd) f = 1f - f
        if (reversing) f = 1f - f
        apply(f)
        Choreographer.getInstance().postFrameCallback(callback)
    }

    /** Sets the animated value for a play fraction (before the interpolator) and tells the update listeners. */
    private fun apply(playFraction: Float) {
        lastPlay = playFraction
        val f = (interpolatorValue?.getInterpolation(playFraction) ?: playFraction)
        fraction = f
        currentValue = valueAt(f)
        for (l in ArrayList(updateListeners)) l.onAnimationUpdate(this)
    }

    private fun valueAt(f: Float): Any {
        if (values.size == 1) return values[0]
        // Which pair of values the fraction is between (equal parts).
        val spans = values.size - 1
        val scaled = f * spans
        val i = scaled.toInt().coerceIn(0, spans - 1)
        val local = scaled - i
        val a = values[i]
        val b = values[i + 1]
        return when (kind) {
            0 -> (a as Float) + local * ((b as Float) - a)
            1 -> ((a as Int) + local * ((b as Int) - a)).toInt()
            2 -> ArgbEvaluator.getInstance().evaluate(local, a, b)
            else -> evaluator?.evaluate(local, a, b) ?: b
        }
    }

    internal fun setArgb() { kind = 2 }

    companion object {
        const val RESTART = 1
        const val REVERSE = 2
        const val INFINITE = -1

        private var enabled = true
        fun areAnimatorsEnabled(): Boolean = enabled
        /** Android's animator duration scale (a developer setting); none on iOS, so 1. */
        fun getDurationScale(): Float = 1f
        /** Test hook; Android has this switch in the system settings. */
        fun setAnimatorsEnabled(on: Boolean) { enabled = on }

        fun ofFloat(vararg values: Float): ValueAnimator = ValueAnimator().also { it.setFloatValues(*values) }
        fun ofInt(vararg values: Int): ValueAnimator = ValueAnimator().also { it.setIntValues(*values) }
        fun ofArgb(vararg values: Int): ValueAnimator = ValueAnimator().also { it.setIntValues(*values); it.setArgb() }
        fun ofObject(evaluator: TypeEvaluator<*>, vararg values: Any): ValueAnimator =
            ValueAnimator().also { it.setObjectValues(*values); it.setEvaluator(evaluator) }
    }
}
