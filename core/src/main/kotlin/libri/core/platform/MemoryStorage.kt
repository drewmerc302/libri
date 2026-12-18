package libri.core.platform

import libri.core.util.Json
import libri.core.port.*
import libri.engine.port.*

/**
 * Storage in memory (tests and the desk tool). Records are kept as JSON text, as the database keeps them, so a read
 * gives a fresh copy in the database's shapes (numbers as Double). Calls may come from several threads.
 */
class MemoryStorage : Storage {
    private val stores = HashMap<String, TreeMap<String, String>>()

    private fun records(store: String): TreeMap<String, String> = stores.getOrPut(store) { TreeMap() }

    private fun copies(store: String, prefix: String = ""): List<Pair<String, Any?>> =
        records(store).entries.filter { it.key.startsWith(prefix) }.map { it.key to Json.parse(it.value) }

    override fun get(store: String, key: String): Any? = synchronized(this) { records(store)[key]?.let { Json.parse(it) } }

    override fun put(store: String, key: String, value: Any?) = synchronized(this) {
        records(store)[key] = Json.write(value)
    }

    override fun putMany(store: String, entries: List<Pair<String, Any?>>) = synchronized(this) {
        for ((key, value) in entries) records(store)[key] = Json.write(value)
    }

    override fun delete(store: String, key: String) = synchronized(this) {
        records(store).remove(key)
        Unit
    }

    override fun deletePrefix(store: String, prefix: String) = synchronized(this) {
        records(store).keys.removeAll { it.startsWith(prefix) }
        Unit
    }

    override fun keys(store: String): List<String> = synchronized(this) { records(store).keys.toList() }

    override fun entries(store: String): List<Pair<String, Any?>> = synchronized(this) { copies(store) }

    override fun all(store: String, prefix: String): List<Any?> = synchronized(this) { copies(store, prefix).map { it.second } }
}
