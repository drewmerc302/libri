package java.util

import libri.engine.port.synchronized

/**
 * java.util.Collections: the synchronized wrappers lock the wrapper's mutex (the engine's per-object monitor) on every call;
 * iteration is not locked, as in Java (the caller holds the wrapper's monitor around it). The unmodifiable ones are views.
 */
object Collections {
    fun <T> synchronizedList(list: MutableList<T>): MutableList<T> = SynchronizedList(list)
    fun <T> synchronizedSet(set: MutableSet<T>): MutableSet<T> = SynchronizedSet(set)
    fun <K, V> synchronizedMap(map: MutableMap<K, V>): MutableMap<K, V> = SynchronizedMap(map)

    fun <T> unmodifiableList(list: List<T>): List<T> = object : List<T> by list {}
    fun <T> unmodifiableSet(set: Set<T>): Set<T> = object : Set<T> by set {}
    fun <K, V> unmodifiableMap(map: Map<K, V>): Map<K, V> = object : Map<K, V> by map {}
    fun <T> unmodifiableCollection(c: Collection<T>): Collection<T> = object : Collection<T> by c {}

    fun <T> emptyList(): List<T> = kotlin.collections.emptyList()
    fun <T> emptySet(): Set<T> = kotlin.collections.emptySet()
    fun <K, V> emptyMap(): Map<K, V> = kotlin.collections.emptyMap()
    fun <T> singletonList(item: T): List<T> = listOf(item)
    fun <T> singleton(item: T): Set<T> = setOf(item)
    fun <K, V> singletonMap(key: K, value: V): Map<K, V> = mapOf(key to value)

    fun <T : Comparable<T>> sort(list: MutableList<T>) = list.sort()
    fun <T> sort(list: MutableList<T>, comparator: Comparator<in T>) = list.sortWith(comparator)
    fun reverse(list: MutableList<*>) { list.reverse() }
    fun <T> reverseOrder(): Comparator<T> where T : Comparable<T> = kotlin.comparisons.reverseOrder()
    fun shuffle(list: MutableList<*>) { list.shuffle() }
    fun <T : Comparable<T>> max(c: Collection<T>): T = c.max()
    fun <T : Comparable<T>> min(c: Collection<T>): T = c.min()
    fun <T> addAll(c: MutableCollection<in T>, vararg items: T): Boolean = c.addAll(items)
}

private class SynchronizedList<T>(private val list: MutableList<T>) : MutableList<T> {
    private val mutex: Any = this
    override val size: Int get() = synchronized(mutex) { list.size }
    override fun isEmpty(): Boolean = synchronized(mutex) { list.isEmpty() }
    override fun contains(element: T): Boolean = synchronized(mutex) { list.contains(element) }
    override fun containsAll(elements: Collection<T>): Boolean = synchronized(mutex) { list.containsAll(elements) }
    override fun get(index: Int): T = synchronized(mutex) { list[index] }
    override fun indexOf(element: T): Int = synchronized(mutex) { list.indexOf(element) }
    override fun lastIndexOf(element: T): Int = synchronized(mutex) { list.lastIndexOf(element) }
    override fun iterator(): MutableIterator<T> = list.iterator()
    override fun listIterator(): MutableListIterator<T> = list.listIterator()
    override fun listIterator(index: Int): MutableListIterator<T> = list.listIterator(index)
    override fun subList(fromIndex: Int, toIndex: Int): MutableList<T> = synchronized(mutex) { SynchronizedList(list.subList(fromIndex, toIndex)) }
    override fun add(element: T): Boolean = synchronized(mutex) { list.add(element) }
    override fun add(index: Int, element: T) = synchronized(mutex) { list.add(index, element) }
    override fun addAll(elements: Collection<T>): Boolean = synchronized(mutex) { list.addAll(elements) }
    override fun addAll(index: Int, elements: Collection<T>): Boolean = synchronized(mutex) { list.addAll(index, elements) }
    override fun clear() = synchronized(mutex) { list.clear() }
    override fun remove(element: T): Boolean = synchronized(mutex) { list.remove(element) }
    override fun removeAll(elements: Collection<T>): Boolean = synchronized(mutex) { list.removeAll(elements) }
    override fun removeAt(index: Int): T = synchronized(mutex) { list.removeAt(index) }
    override fun retainAll(elements: Collection<T>): Boolean = synchronized(mutex) { list.retainAll(elements) }
    override fun set(index: Int, element: T): T = synchronized(mutex) { list.set(index, element) }
    override fun equals(other: Any?): Boolean = this === other || synchronized(mutex) { list == other }
    override fun hashCode(): Int = synchronized(mutex) { list.hashCode() }
    override fun toString(): String = synchronized(mutex) { list.toString() }
}

private class SynchronizedSet<T>(private val set: MutableSet<T>) : MutableSet<T> {
    private val mutex: Any = this
    override val size: Int get() = synchronized(mutex) { set.size }
    override fun isEmpty(): Boolean = synchronized(mutex) { set.isEmpty() }
    override fun contains(element: T): Boolean = synchronized(mutex) { set.contains(element) }
    override fun containsAll(elements: Collection<T>): Boolean = synchronized(mutex) { set.containsAll(elements) }
    override fun iterator(): MutableIterator<T> = set.iterator()
    override fun add(element: T): Boolean = synchronized(mutex) { set.add(element) }
    override fun addAll(elements: Collection<T>): Boolean = synchronized(mutex) { set.addAll(elements) }
    override fun clear() = synchronized(mutex) { set.clear() }
    override fun remove(element: T): Boolean = synchronized(mutex) { set.remove(element) }
    override fun removeAll(elements: Collection<T>): Boolean = synchronized(mutex) { set.removeAll(elements) }
    override fun retainAll(elements: Collection<T>): Boolean = synchronized(mutex) { set.retainAll(elements) }
    override fun equals(other: Any?): Boolean = this === other || synchronized(mutex) { set == other }
    override fun hashCode(): Int = synchronized(mutex) { set.hashCode() }
    override fun toString(): String = synchronized(mutex) { set.toString() }
}

private class SynchronizedMap<K, V>(private val map: MutableMap<K, V>) : MutableMap<K, V> {
    private val mutex: Any = this
    override val size: Int get() = synchronized(mutex) { map.size }
    override fun isEmpty(): Boolean = synchronized(mutex) { map.isEmpty() }
    override fun containsKey(key: K): Boolean = synchronized(mutex) { map.containsKey(key) }
    override fun containsValue(value: V): Boolean = synchronized(mutex) { map.containsValue(value) }
    override fun get(key: K): V? = synchronized(mutex) { map[key] }
    override fun put(key: K, value: V): V? = synchronized(mutex) { map.put(key, value) }
    override fun putAll(from: Map<out K, V>) = synchronized(mutex) { map.putAll(from) }
    override fun remove(key: K): V? = synchronized(mutex) { map.remove(key) }
    override fun clear() = synchronized(mutex) { map.clear() }
    override val keys: MutableSet<K> get() = map.keys
    override val values: MutableCollection<V> get() = map.values
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries
    override fun equals(other: Any?): Boolean = this === other || synchronized(mutex) { map == other }
    override fun hashCode(): Int = synchronized(mutex) { map.hashCode() }
    override fun toString(): String = synchronized(mutex) { map.toString() }
}
