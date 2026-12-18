package kotlin

import libri.engine.port.PerThread
import libri.engine.port.perThread

/** java.lang.ThreadLocal on the engine's per-thread slots: a value of its own for each thread, made by the supplier on first use (null without one). */
@Suppress("UNCHECKED_CAST")
class ThreadLocal<T> internal constructor(supplier: (() -> T)?) {
    private val slot: PerThread<Any?> = perThread { supplier?.invoke() }

    fun get(): T = slot.get() as T
    fun set(value: T) = slot.set(value)

    companion object {
        fun <S> withInitial(supplier: () -> S): ThreadLocal<S> = ThreadLocal(supplier)
    }
}

/**
 * `ThreadLocal<T>()`: Kotlin/Native default-imports an annotation named ThreadLocal (kotlin.native) that wins the name for
 * constructor calls, so the no-argument form is this function instead.
 */
fun <T> ThreadLocal(): ThreadLocal<T> = ThreadLocal(null)
