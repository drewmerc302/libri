package android.util

import android.content.res.Resources
import platform.Foundation.NSLock
import kotlinx.cinterop.useContents
import platform.UIKit.UIScreen

object Log {
    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6
    const val ASSERT = 7

    /** Where lines go; tests replace it. */
    var sink: (priority: Int, tag: String?, message: String) -> Unit = ::nslog

    /**
     * NSLog is variadic and Kotlin/Native does not turn a String passed as a variadic argument into an NSString, so
     * `NSLog("%@", text)` made the formatter read a Kotlin string as an Objective-C object and crashed (SIGSEGV). The line
     * goes in as the format itself (a regular, converted parameter) with its `%` escaped.
     */
    internal fun nslog(priority: Int, tag: String?, message: String) {
        platform.Foundation.NSLog("${letter(priority)}/$tag: $message".replace("%", "%%"))
    }

    private fun letter(p: Int) = when (p) { VERBOSE -> "V"; DEBUG -> "D"; INFO -> "I"; WARN -> "W"; ERROR -> "E"; else -> "A" }

    private fun out(priority: Int, tag: String?, msg: String?, tr: Throwable?): Int {
        val text = (msg ?: "") + if (tr != null) "\n" + getStackTraceString(tr) else ""
        sink(priority, tag, text)
        return text.length
    }

    fun v(tag: String?, msg: String?): Int = out(VERBOSE, tag, msg, null)
    fun v(tag: String?, msg: String?, tr: Throwable?): Int = out(VERBOSE, tag, msg, tr)
    fun d(tag: String?, msg: String?): Int = out(DEBUG, tag, msg, null)
    fun d(tag: String?, msg: String?, tr: Throwable?): Int = out(DEBUG, tag, msg, tr)
    fun i(tag: String?, msg: String?): Int = out(INFO, tag, msg, null)
    fun i(tag: String?, msg: String?, tr: Throwable?): Int = out(INFO, tag, msg, tr)
    fun w(tag: String?, msg: String?): Int = out(WARN, tag, msg, null)
    fun w(tag: String?, msg: String?, tr: Throwable?): Int = out(WARN, tag, msg, tr)
    fun w(tag: String?, tr: Throwable?): Int = out(WARN, tag, null, tr)
    fun e(tag: String?, msg: String?): Int = out(ERROR, tag, msg, null)
    fun e(tag: String?, msg: String?, tr: Throwable?): Int = out(ERROR, tag, msg, tr)
    fun wtf(tag: String?, msg: String?): Int = out(ASSERT, tag, msg, null)
    fun wtf(tag: String?, msg: String?, tr: Throwable?): Int = out(ASSERT, tag, msg, tr)
    fun println(priority: Int, tag: String?, msg: String): Int = out(priority, tag, msg, null)
    fun isLoggable(tag: String?, level: Int): Boolean = true
    fun getStackTraceString(tr: Throwable?): String = tr?.stackTraceToString() ?: ""
}

/** A cache of at most `maxSize` units (sizeOf says how many an entry is; the default is 1), least recently used out first. */
open class LruCache<K : Any, V : Any>(maxSize: Int) {
    private val map = LinkedHashMap<K, V>()
    private val lock = NSLock()
    private var max = maxSize
    private var sizeNow = 0
    private var puts = 0
    private var evictions = 0
    private var hits = 0
    private var misses = 0
    private var creates = 0

    init { require(maxSize > 0) { "maxSize <= 0" } }

    protected open fun sizeOf(key: K, value: V): Int = 1
    protected open fun create(key: K): V? = null
    protected open fun entryRemoved(evicted: Boolean, key: K, oldValue: V, newValue: V?) {}

    private fun safeSize(key: K, value: V): Int = sizeOf(key, value).also { check(it >= 0) { "Negative size: $key=$value" } }

    private inline fun <T> locked(block: () -> T): T { lock.lock(); try { return block() } finally { lock.unlock() } }

    fun get(key: K): V? {
        val found = locked {
            val v = map.remove(key)
            if (v != null) { map[key] = v; hits++ } else misses++
            v
        }
        if (found != null) return found
        val made = create(key) ?: return null
        var previous: V? = null
        locked {
            creates++
            previous = map.put(key, made)
            if (previous != null) map[key] = previous!! else sizeNow += safeSize(key, made)
        }
        val prev = previous
        if (prev != null) { entryRemoved(false, key, made, prev); return prev }
        trimToSize(max)
        return made
    }

    fun put(key: K, value: V): V? {
        var previous: V? = null
        locked {
            puts++
            sizeNow += safeSize(key, value)
            previous = map.remove(key)
            map[key] = value
            previous?.let { sizeNow -= safeSize(key, it) }
        }
        previous?.let { entryRemoved(false, key, it, value) }
        trimToSize(max)
        return previous
    }

    fun remove(key: K): V? {
        val previous = locked { map.remove(key)?.also { sizeNow -= safeSize(key, it) } }
        previous?.let { entryRemoved(false, key, it, null) }
        return previous
    }

    fun trimToSize(maxSize: Int) {
        while (true) {
            var evictedKey: K? = null
            var evictedValue: V? = null
            locked {
                if (sizeNow < 0 || (map.isEmpty() && sizeNow != 0)) throw IllegalStateException("sizeOf() is reporting inconsistent results!")
                if (sizeNow > maxSize && map.isNotEmpty()) {
                    val eldest = map.entries.first()
                    val k = eldest.key
                    val v = eldest.value
                    evictedKey = k; evictedValue = v
                    map.remove(k)
                    sizeNow -= safeSize(k, v)
                    evictions++
                }
            }
            val k = evictedKey ?: break
            entryRemoved(true, k, evictedValue!!, null)
        }
    }

    fun evictAll() { trimToSize(-1) }
    fun resize(maxSize: Int) { require(maxSize > 0) { "maxSize <= 0" }; locked { max = maxSize }; trimToSize(maxSize) }
    fun size(): Int = locked { sizeNow }
    fun maxSize(): Int = locked { max }
    fun hitCount(): Int = locked { hits }
    fun missCount(): Int = locked { misses }
    fun createCount(): Int = locked { creates }
    fun putCount(): Int = locked { puts }
    fun evictionCount(): Int = locked { evictions }
    fun snapshot(): Map<K, V> = locked { LinkedHashMap(map) }
}

class DisplayMetrics {
    @Suppress("MemberVisibilityCanBePrivate")
    var widthPixels = 0
    var heightPixels = 0
    var density = 1f
    var densityDpi = DENSITY_DEFAULT
    var scaledDensity = 1f
    var xdpi = 160f
    var ydpi = 160f

    fun setTo(o: DisplayMetrics) {
        widthPixels = o.widthPixels; heightPixels = o.heightPixels; density = o.density; densityDpi = o.densityDpi
        scaledDensity = o.scaledDensity; xdpi = o.xdpi; ydpi = o.ydpi
    }

    fun setToDefaults() {
        widthPixels = 0; heightPixels = 0; density = 1f; densityDpi = DENSITY_DEFAULT; scaledDensity = 1f; xdpi = 160f; ydpi = 160f
    }

    companion object {
        const val DENSITY_DEFAULT = 160
        const val DENSITY_LOW = 120
        const val DENSITY_MEDIUM = 160
        const val DENSITY_HIGH = 240
        const val DENSITY_XHIGH = 320
        const val DENSITY_XXHIGH = 480
        const val DENSITY_XXXHIGH = 640

        /** The main screen as a phone's metrics: pixels, and density = UIScreen scale (so a dp is a point). */
        fun ofScreen(): DisplayMetrics {
            val screen = UIScreen.mainScreen
            val scale = screen.scale.toFloat()
            return DisplayMetrics().also {
                it.density = scale
                it.scaledDensity = scale
                it.densityDpi = (scale * DENSITY_DEFAULT).toInt()
                it.xdpi = scale * 160f
                it.ydpi = scale * 160f
                it.widthPixels = ((screen.bounds.useContents { size.width }.takeIf { it > 0 } ?: 390.0) * scale).toInt()
                it.heightPixels = ((screen.bounds.useContents { size.height }.takeIf { it > 0 } ?: 844.0) * scale).toInt()
            }
        }
    }
}

object TypedValue {
    const val COMPLEX_UNIT_PX = 0
    const val COMPLEX_UNIT_DIP = 1
    const val COMPLEX_UNIT_SP = 2
    const val COMPLEX_UNIT_PT = 3
    const val COMPLEX_UNIT_IN = 4
    const val COMPLEX_UNIT_MM = 5

    fun applyDimension(unit: Int, value: Float, metrics: DisplayMetrics): Float = when (unit) {
        COMPLEX_UNIT_PX -> value
        COMPLEX_UNIT_DIP -> value * metrics.density
        COMPLEX_UNIT_SP -> value * metrics.scaledDensity
        COMPLEX_UNIT_PT -> value * metrics.xdpi * (1.0f / 72)
        COMPLEX_UNIT_IN -> value * metrics.xdpi
        COMPLEX_UNIT_MM -> value * metrics.xdpi * (1.0f / 25.4f)
        else -> 0f
    }
}

/** A map from long keys to values, kept sorted by key as Android's. */
class LongSparseArray<E>(initialCapacity: Int = 10) {
    private var keys = LongArray(maxOf(initialCapacity, 4))
    private var values = arrayOfNulls<Any?>(maxOf(initialCapacity, 4))
    private var count = 0

    private fun find(key: Long): Int {
        var lo = 0
        var hi = count - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val k = keys[mid]
            if (k < key) lo = mid + 1 else if (k > key) hi = mid - 1 else return mid
        }
        return lo.inv()
    }

    @Suppress("UNCHECKED_CAST")
    fun get(key: Long): E? = find(key).let { if (it >= 0) values[it] as E? else null }

    @Suppress("UNCHECKED_CAST")
    fun get(key: Long, valueIfKeyNotFound: E): E = find(key).let { if (it >= 0) values[it] as E else valueIfKeyNotFound }

    fun put(key: Long, value: E) {
        val i = find(key)
        if (i >= 0) { values[i] = value; return }
        val at = i.inv()
        if (count == keys.size) { keys = keys.copyOf(count * 2); values = values.copyOf(count * 2) }
        keys.copyInto(keys, at + 1, at, count)
        values.copyInto(values, at + 1, at, count)
        keys[at] = key; values[at] = value
        count++
    }

    fun append(key: Long, value: E) = put(key, value)
    fun delete(key: Long) { val i = find(key); if (i >= 0) removeAt(i) }
    fun remove(key: Long) = delete(key)
    fun removeAt(index: Int) {
        keys.copyInto(keys, index, index + 1, count)
        values.copyInto(values, index, index + 1, count)
        count--
        values[count] = null
    }

    fun size(): Int = count
    fun keyAt(index: Int): Long = keys[index]
    @Suppress("UNCHECKED_CAST")
    fun valueAt(index: Int): E = values[index] as E
    fun setValueAt(index: Int, value: E) { values[index] = value }
    fun indexOfKey(key: Long): Int = find(key).let { if (it >= 0) it else -1 }
    fun indexOfValue(value: E): Int { for (i in 0 until count) if (values[i] === value) return i; return -1 }
    fun containsKey(key: Long): Boolean = find(key) >= 0
    fun clear() { values.fill(null, 0, count); count = 0 }
}

/** android.util.Size: a width and a height. */
class Size(val width: Int, val height: Int) {
    fun getWidth(): Int = width
    fun getHeight(): Int = height
    override fun equals(other: Any?): Boolean = other is Size && other.width == width && other.height == height
    override fun hashCode(): Int = width * 31 + height
    override fun toString(): String = "${width}x$height"
}
