package libri.ios.platform

import java.io.File
import libri.core.port.readBytes
import libri.core.port.writeSynced

/**
 * What the bookmarks need to remember between launches, in one text file: the addresses held as lasting grants (a line
 * "K <address>") and bookmarks the system called stale, made again ("R <old key> <new key>"). Read once, written whole
 * (to a name of its own, then moved over) at each change; the file is small (a pick is about a kilobyte).
 */
class BookmarkStore(private val file: File) {
    private val grants = LinkedHashSet<String>()
    private val refreshed = HashMap<String, String>()

    init {
        if (file.exists()) {
            try {
                for (line in file.readBytes().decodeToString().lines()) {
                    when {
                        line.startsWith("K ") -> grants.add(line.substring(2))
                        line.startsWith("R ") -> line.substring(2).split(' ').takeIf { it.size == 2 }?.let { refreshed[it[0]] = it[1] }
                    }
                }
            } catch (e: Exception) {
                // An unreadable file starts the memory over: the bookmarks themselves are in the library's records.
            }
        }
    }

    fun kept(): Int = synchronized(grants) { grants.size }

    fun isKept(uri: String): Boolean = synchronized(grants) { uri in grants }

    /** The addresses held as lasting grants, oldest first. */
    fun keptAddresses(): List<String> = synchronized(grants) { grants.toList() }

    fun keep(uri: String) = synchronized(grants) { if (grants.add(uri)) save() }

    fun drop(uri: String) = synchronized(grants) {
        if (grants.remove(uri)) {
            BookmarkCodec.parse(uri)?.let { refreshed.remove(it.key) }
            save()
        }
    }

    fun refreshed(key: String): String? = synchronized(grants) { refreshed[key] }

    fun refresh(old: String, new: String) = synchronized(grants) { refreshed[old] = new; save() }

    private fun save() {
        val text = StringBuilder()
        for (g in grants) text.append("K ").append(g).append('\n')
        for ((k, v) in refreshed) text.append("R ").append(k).append(' ').append(v).append('\n')
        try {
            file.getParentFile().mkdirs()
            val part = File(file.getPath() + ".part")
            writeSynced(part, text.toString().encodeToByteArray())
            libri.core.port.moveReplacing(part, file)
        } catch (e: Exception) {
            // Not kept this time: the next change writes it again.
        }
    }
}
