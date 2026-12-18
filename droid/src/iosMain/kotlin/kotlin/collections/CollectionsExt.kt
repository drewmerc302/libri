// What Kotlin on the JVM gets from java.util.LinkedHashMap and the JVM-only extensions in kotlin.collections, declared in the
// default-imported package. See docs/ios/droid-jvm.md.
package kotlin.collections

import libri.core.port.TreeMap

/**
 * java.util.LinkedHashMap with Java's three-argument constructor and `removeEldestEntry`: with `accessOrder` a get or put
 * moves the entry last, so the first entry is the one used least recently, and after each insertion the subclass may
 * say the eldest should go. (Native's own LinkedHashMap is a final class with neither.) Not safe for concurrent use.
 */
open class LinkedHashMap<K, V>(@Suppress("UNUSED_PARAMETER") initialCapacity: Int, @Suppress("UNUSED_PARAMETER") loadFactor: Float, private val accessOrder: Boolean) : AbstractMutableMap<K, V>() {
    constructor() : this(16, 0.75f, false)
    constructor(initialCapacity: Int) : this(initialCapacity, 0.75f, false)
    constructor(initialCapacity: Int, loadFactor: Float) : this(initialCapacity, loadFactor, false)
    constructor(original: Map<out K, V>) : this(16, 0.75f, false) { putAll(original) }

    // The platform's HashMap keeps insertion order, which a remove followed by a put moves to the end.
    private val map = HashMap<K, V>()

    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = false

    override val size: Int get() = map.size
    override fun containsKey(key: K): Boolean = map.containsKey(key)
    override fun containsValue(value: V): Boolean = map.containsValue(value)

    override fun get(key: K): V? {
        val v = map[key]
        if (accessOrder && v != null) { map.remove(key); map[key] = v }
        return v
    }

    override fun put(key: K, value: V): V? {
        val old: V?
        if (map.containsKey(key)) {
            old = map[key]
            if (accessOrder) map.remove(key)
            map[key] = value
            return old
        }
        map[key] = value
        val eldest = map.entries.firstOrNull()
        if (eldest != null && removeEldestEntry(eldest)) map.remove(eldest.key)
        return null
    }

    override fun remove(key: K): V? = map.remove(key)
    override fun clear() = map.clear()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries
}

/** Map.putIfAbsent as a member of java.util.Map. */
fun <K, V> MutableMap<K, V>.putIfAbsent(key: K, value: V): V? = get(key) ?: run { put(key, value); null }

/** The entries in key order, as `toSortedMap()` (a java.util.SortedMap there; core's TreeMap here). */
fun <K : Comparable<K>, V> Map<out K, V>.toSortedMap(): MutableMap<K, V> = TreeMap<K, V>().also { it.putAll(this) }
