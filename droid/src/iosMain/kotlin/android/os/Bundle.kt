package android.os

/** A key-value map of the types Android's Bundle carries as plain values (no Parcelables). */
class Bundle() {
    private val map = LinkedHashMap<String, Any?>()

    constructor(src: Bundle) : this() { map.putAll(src.map) }

    fun size(): Int = map.size
    fun isEmpty(): Boolean = map.isEmpty()
    fun containsKey(key: String?): Boolean = map.containsKey(key)
    fun keySet(): Set<String> = map.keys
    fun remove(key: String?) { map.remove(key) }
    fun clear() { map.clear() }
    fun putAll(other: Bundle) { map.putAll(other.map) }
    fun get(key: String?): Any? = map[key]

    fun putString(key: String?, value: String?) { map[key ?: return] = value }
    fun putInt(key: String?, value: Int) { map[key ?: return] = value }
    fun putLong(key: String?, value: Long) { map[key ?: return] = value }
    fun putFloat(key: String?, value: Float) { map[key ?: return] = value }
    fun putDouble(key: String?, value: Double) { map[key ?: return] = value }
    fun putBoolean(key: String?, value: Boolean) { map[key ?: return] = value }
    fun putCharSequence(key: String?, value: CharSequence?) { map[key ?: return] = value }
    fun putBundle(key: String?, value: Bundle?) { map[key ?: return] = value }
    fun putIntArray(key: String?, value: IntArray?) { map[key ?: return] = value }
    fun putFloatArray(key: String?, value: FloatArray?) { map[key ?: return] = value }
    fun putStringArray(key: String?, value: Array<String?>?) { map[key ?: return] = value }

    fun getString(key: String?): String? = map[key] as? String
    fun getString(key: String?, defaultValue: String): String = map[key] as? String ?: defaultValue
    fun getInt(key: String?): Int = map[key] as? Int ?: 0
    fun getInt(key: String?, defaultValue: Int): Int = map[key] as? Int ?: defaultValue
    fun getLong(key: String?): Long = map[key] as? Long ?: 0L
    fun getLong(key: String?, defaultValue: Long): Long = map[key] as? Long ?: defaultValue
    fun getFloat(key: String?): Float = map[key] as? Float ?: 0f
    fun getFloat(key: String?, defaultValue: Float): Float = map[key] as? Float ?: defaultValue
    fun getDouble(key: String?): Double = map[key] as? Double ?: 0.0
    fun getDouble(key: String?, defaultValue: Double): Double = map[key] as? Double ?: defaultValue
    fun getBoolean(key: String?): Boolean = map[key] as? Boolean ?: false
    fun getBoolean(key: String?, defaultValue: Boolean): Boolean = map[key] as? Boolean ?: defaultValue
    fun getCharSequence(key: String?): CharSequence? = map[key] as? CharSequence
    fun getBundle(key: String?): Bundle? = map[key] as? Bundle
    fun getIntArray(key: String?): IntArray? = map[key] as? IntArray
    fun getFloatArray(key: String?): FloatArray? = map[key] as? FloatArray

    override fun toString(): String = "Bundle$map"
}
