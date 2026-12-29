package java.util

/** java.util.EnumMap: a map by an enum's constants, its entries always in their order. */
class EnumMap<K : Enum<K>, V>(@Suppress("UNUSED_PARAMETER") keys: Class<K>) : AbstractMutableMap<K, V>() {
    private val map = kotlin.collections.HashMap<K, V>()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries

    override fun put(key: K, value: V): V? {
        if (map.containsKey(key)) return map.put(key, value)
        val all = (map.entries.map { it.key to it.value } + (key to value)).sortedBy { it.first.ordinal }
        // The platform's HashMap keeps the order things were put in.
        map.clear()
        for ((k, v) in all) map[k] = v
        return null
    }

    /** The value put, or added to the one there; `f` answering null takes the key out. */
    fun merge(key: K, value: V, f: (V, V) -> V?): V? {
        val old = map[key]
        val next = if (old == null) value else f(old, value)
        if (next == null) remove(key) else put(key, next)
        return next
    }
}
