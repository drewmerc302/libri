@file:OptIn(ExperimentalAtomicApi::class)

package java.util.concurrent.atomic

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference as KAtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

// The java.util.concurrent.atomic classes on Kotlin's atomics. (The engine's AtomicInteger has only get/set/incrementAndGet,
// which the app outgrows, and no value of it crosses into the engine, so these are their own classes.)

class AtomicInteger(initial: Int = 0) : Number() {
    private val v = AtomicInt(initial)
    fun get(): Int = v.load()
    fun set(value: Int) = v.store(value)
    fun getAndSet(value: Int): Int = v.exchange(value)
    fun compareAndSet(expect: Int, update: Int): Boolean = v.compareAndSet(expect, update)
    fun incrementAndGet(): Int = v.addAndFetch(1)
    fun decrementAndGet(): Int = v.addAndFetch(-1)
    fun getAndIncrement(): Int = v.fetchAndAdd(1)
    fun getAndDecrement(): Int = v.fetchAndAdd(-1)
    fun addAndGet(delta: Int): Int = v.addAndFetch(delta)
    fun getAndAdd(delta: Int): Int = v.fetchAndAdd(delta)

    fun updateAndGet(f: (Int) -> Int): Int {
        while (true) {
            val old = v.load()
            val next = f(old)
            if (v.compareAndSet(old, next)) return next
        }
    }

    fun getAndUpdate(f: (Int) -> Int): Int {
        while (true) {
            val old = v.load()
            if (v.compareAndSet(old, f(old))) return old
        }
    }

    override fun toInt(): Int = get()
    override fun toLong(): Long = get().toLong()
    override fun toDouble(): Double = get().toDouble()
    override fun toFloat(): Float = get().toFloat()
    override fun toByte(): Byte = get().toByte()
    override fun toShort(): Short = get().toShort()
    fun intValue(): Int = get()
    override fun toString(): String = get().toString()
}

class AtomicLong(initial: Long = 0L) : Number() {
    private val v = AtomicLong(initial)
    fun get(): Long = v.load()
    fun set(value: Long) = v.store(value)
    fun getAndSet(value: Long): Long = v.exchange(value)
    fun compareAndSet(expect: Long, update: Long): Boolean = v.compareAndSet(expect, update)
    fun incrementAndGet(): Long = v.addAndFetch(1L)
    fun decrementAndGet(): Long = v.addAndFetch(-1L)
    fun getAndIncrement(): Long = v.fetchAndAdd(1L)
    fun getAndDecrement(): Long = v.fetchAndAdd(-1L)
    fun addAndGet(delta: Long): Long = v.addAndFetch(delta)
    fun getAndAdd(delta: Long): Long = v.fetchAndAdd(delta)

    override fun toInt(): Int = get().toInt()
    override fun toLong(): Long = get()
    override fun toDouble(): Double = get().toDouble()
    override fun toFloat(): Float = get().toFloat()
    override fun toByte(): Byte = get().toByte()
    override fun toShort(): Short = get().toShort()
    fun longValue(): Long = get()
    override fun toString(): String = get().toString()
}

class AtomicBoolean(initial: Boolean = false) {
    private val v = AtomicInt(if (initial) 1 else 0)
    fun get(): Boolean = v.load() != 0
    fun set(value: Boolean) = v.store(if (value) 1 else 0)
    fun getAndSet(value: Boolean): Boolean = v.exchange(if (value) 1 else 0) != 0
    fun compareAndSet(expect: Boolean, update: Boolean): Boolean = v.compareAndSet(if (expect) 1 else 0, if (update) 1 else 0)
    override fun toString(): String = get().toString()
}

/** Compares by identity, as Java's (a boxed Int is compared by value here because Kotlin/Native boxes small values alike). */
class AtomicReference<V>(initial: V? = null) {
    private val v = KAtomicReference<V?>(initial)
    fun get(): V? = v.load()
    fun set(value: V?) = v.store(value)
    fun getAndSet(value: V?): V? = v.exchange(value)
    fun compareAndSet(expect: V?, update: V?): Boolean = v.compareAndSet(expect, update)

    fun updateAndGet(f: (V?) -> V?): V? {
        while (true) {
            val old = v.load()
            val next = f(old)
            if (v.compareAndSet(old, next)) return next
        }
    }

    fun getAndUpdate(f: (V?) -> V?): V? {
        while (true) {
            val old = v.load()
            if (v.compareAndSet(old, f(old))) return old
        }
    }

    override fun toString(): String = get().toString()
}
