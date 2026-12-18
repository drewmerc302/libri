package android.content

import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import platform.Foundation.NSUserDefaults

/**
 * android.content.ContentResolver for the addresses iOS has: `file:` and bare paths open the file; any other scheme
 * (a picked document, `app://`) is opened by an [Opener] the platform layer registers for it.
 */
class ContentResolver internal constructor() {
    /** How the platform layer opens an address of a scheme that is not a plain file. */
    fun interface Opener {
        /** The descriptor for `uri` in `mode` ("r", "w", "rw", "wt"), or null where it cannot be opened. */
        fun open(uri: Uri, mode: String): ParcelFileDescriptor?
    }

    private val openers = HashMap<String, Opener>()

    /** Makes `opener` answer for `scheme` ("content", "app", ...). */
    fun register(scheme: String, opener: Opener) { openers[scheme] = opener }

    /** Null where the address cannot be opened, as Android's for a provider that returns none. */
    fun openFileDescriptor(uri: Uri, mode: String): ParcelFileDescriptor? {
        val scheme = uri.scheme
        openers[scheme]?.let { return it.open(uri, mode) }
        if (scheme == null || scheme == "file") {
            val path = uri.path ?: return null
            return try { ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.parseMode(mode)) } catch (e: FileNotFoundException) { null }
        }
        return null
    }

    companion object { internal val shared = ContentResolver() }
}

/** android.content.SharedPreferences over NSUserDefaults, one suite per name. */
class SharedPreferences private constructor(private val name: String) {
    private val defaults: NSUserDefaults get() = NSUserDefaults(suiteName = "droid.$name")

    fun contains(key: String): Boolean = defaults.objectForKey(key) != null
    fun getString(key: String, defValue: String?): String? = defaults.stringForKey(key) ?: defValue
    fun getInt(key: String, defValue: Int): Int = if (contains(key)) defaults.integerForKey(key).toInt() else defValue
    fun getLong(key: String, defValue: Long): Long = if (contains(key)) defaults.integerForKey(key) else defValue
    fun getFloat(key: String, defValue: Float): Float = if (contains(key)) defaults.floatForKey(key) else defValue
    fun getBoolean(key: String, defValue: Boolean): Boolean = if (contains(key)) defaults.boolForKey(key) else defValue
    fun getAll(): Map<String, Any?> = defaults.dictionaryRepresentation().entries.mapNotNull { (k, v) -> (k as? String)?.let { it to v } }.toMap()
    fun edit(): Editor = Editor()

    inner class Editor internal constructor() {
        private val puts = LinkedHashMap<String, Any?>()
        private var clear = false

        fun putString(key: String, value: String?): Editor { puts[key] = value; return this }
        fun putInt(key: String, value: Int): Editor { puts[key] = value; return this }
        fun putLong(key: String, value: Long): Editor { puts[key] = value; return this }
        fun putFloat(key: String, value: Float): Editor { puts[key] = value; return this }
        fun putBoolean(key: String, value: Boolean): Editor { puts[key] = value; return this }
        fun remove(key: String): Editor { puts[key] = null; return this }
        fun clear(): Editor { clear = true; puts.clear(); return this }

        fun apply() { commit() }
        fun commit(): Boolean {
            val d = defaults
            if (clear) for (k in d.dictionaryRepresentation().keys) d.removeObjectForKey(k as String)
            for ((k, v) in puts) when (v) {
                null -> d.removeObjectForKey(k)
                is String -> d.setObject(v, k)
                is Int -> d.setInteger(v.toLong(), k)
                is Long -> d.setInteger(v, k)
                is Float -> d.setFloat(v, k)
                is Boolean -> d.setBool(v, k)
            }
            puts.clear(); clear = false
            return true
        }
    }

    companion object {
        internal fun named(name: String) = SharedPreferences(name)
        internal fun delete(name: String) { NSUserDefaults.standardUserDefaults.removePersistentDomainForName("droid.$name") }
    }
}
