package java.util.concurrent

import libri.engine.port.synchronized

/**
 * java.util.concurrent.ConcurrentHashMap: a HashMap behind the map's own monitor (the engine's per-object monitors). Each
 * call is atomic, including the compound ones; iteration works on a snapshot, so it never fails for a concurrent change
 * (Java's iterators are weakly consistent, which a snapshot satisfies). Null keys and values are refused, as Java's.
 * Not the engine's ConcurrentHashMap, which has no key sets and no compute functions.
 */
class ConcurrentHashMap<K : Any, V : Any>(initialCapacity: Int = 16) : AbstractMutableMap<K, V>() {
    constructor(initialCapacity: Int, loadFactor: Float) : this(initialCapacity)
    constructor(initialCapacity: Int, loadFactor: Float, concurrencyLevel: Int) : this(initialCapacity)

    private val map = HashMap<K, V>(initialCapacity)
    private val mutex: Any = map

    override val size: Int get() = synchronized(mutex) { map.size }
    override fun isEmpty(): Boolean = synchronized(mutex) { map.isEmpty() }
    override fun containsKey(key: K): Boolean = synchronized(mutex) { map.containsKey(key) }
    override fun containsValue(value: V): Boolean = synchronized(mutex) { map.containsValue(value) }
    override fun get(key: K): V? = synchronized(mutex) { map[key] }
    override fun put(key: K, value: V): V? = synchronized(mutex) { map.put(key, value) }
    override fun remove(key: K): V? = synchronized(mutex) { map.remove(key) }
    override fun clear() = synchronized(mutex) { map.clear() }

    fun putIfAbsent(key: K, value: V): V? = synchronized(mutex) { map[key] ?: run { map[key] = value; null } }

    fun computeIfAbsent(key: K, f: (K) -> V?): V? = synchronized(mutex) {
        map[key] ?: f(key)?.also { map[key] = it }
    }

    fun computeIfPresent(key: K, f: (K, V) -> V?): V? = synchronized(mutex) {
        val old = map[key] ?: return@synchronized null
        val next = f(key, old)
        if (next == null) map.remove(key) else map[key] = next
        next
    }

    fun compute(key: K, f: (K, V?) -> V?): V? = synchronized(mutex) {
        val next = f(key, map[key])
        if (next == null) map.remove(key) else map[key] = next
        next
    }

    fun merge(key: K, value: V, f: (V, V) -> V?): V? = synchronized(mutex) {
        val old = map[key]
        val next = if (old == null) value else f(old, value)
        if (next == null) map.remove(key) else map[key] = next
        next
    }

    fun remove(key: K, value: V): Boolean = synchronized(mutex) {
        if (map[key] == value) { map.remove(key); true } else false
    }

    fun replace(key: K, value: V): V? = synchronized(mutex) { if (map.containsKey(key)) map.put(key, value) else null }

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
        get() = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
            override val size: Int get() = this@ConcurrentHashMap.size
            override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = put(element.key, element.value) != element.value
            override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> {
                val snapshot = synchronized(mutex) { map.entries.map { Pair(it.key, it.value) } }
                return object : MutableIterator<MutableMap.MutableEntry<K, V>> {
                    private var at = 0
                    override fun hasNext(): Boolean = at < snapshot.size
                    override fun next(): MutableMap.MutableEntry<K, V> {
                        val (k, v) = snapshot[at++]
                        return object : MutableMap.MutableEntry<K, V> {
                            override val key: K = k
                            override val value: V = v
                            override fun setValue(newValue: V): V = put(k, newValue) ?: v
                        }
                    }

                    override fun remove() { this@ConcurrentHashMap.remove(snapshot[at - 1].first) }
                }
            }
        }

    companion object {
        /** A set of keys backed by a concurrent map, as `ConcurrentHashMap.newKeySet()`. */
        fun <T : Any> newKeySet(): MutableSet<T> = KeySet(ConcurrentHashMap<T, Boolean>())
    }

    private class KeySet<T : Any>(private val map: ConcurrentHashMap<T, Boolean>) : AbstractMutableSet<T>() {
        override val size: Int get() = map.size
        override fun add(element: T): Boolean = map.putIfAbsent(element, true) == null
        override fun contains(element: T): Boolean = map.containsKey(element)
        override fun remove(element: T): Boolean = map.remove(element) != null
        override fun clear() = map.clear()
        override fun iterator(): MutableIterator<T> {
            val it = map.entries.iterator()
            return object : MutableIterator<T> {
                override fun hasNext(): Boolean = it.hasNext()
                override fun next(): T = it.next().key
                override fun remove() = it.remove()
            }
        }
    }
}
