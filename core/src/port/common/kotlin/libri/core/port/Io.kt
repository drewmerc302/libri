// iOS port: java.io.File and the file calls core makes. On the JVM `File` is java.io.File itself; the members that
// are properties in Kotlin (name, isFile...) are Java getters, so the stand-in declares them as the getters and the
// properties below are extensions that the JVM's real property syntax outranks.
package libri.core.port

import libri.engine.port.Closeable

expect class File {
    constructor(path: String)
    constructor(parent: File, child: String)

    fun getName(): String
    fun getPath(): String
    fun isFile(): Boolean
    fun isDirectory(): Boolean
    fun getParentFile(): File
    fun getAbsoluteFile(): File
    fun exists(): Boolean
    fun mkdirs(): Boolean
    fun delete(): Boolean
    fun length(): Long
    /** Milliseconds since 1970; 0 where there is no file. */
    fun lastModified(): Long
    /** The names in a folder, null where it is none or cannot be read. */
    fun list(): Array<String>?
    fun listFiles(): Array<File>?
}

val File.name: String get() = getName()
val File.isFile: Boolean get() = isFile()
val File.parentFile: File get() = getParentFile()
val File.absoluteFile: File get() = getAbsoluteFile()

/** The whole file; IOException where it cannot be read. */
expect fun File.readBytes(): ByteArray

/** Replaces the file's content, creating it. */
expect fun File.writeBytes(bytes: ByteArray)

/** The file as UTF-8 text by lines, and text as the whole file, as kotlin.io's on the JVM. */
fun File.readLines(): List<String> = readBytes().decodeToString().lines().let { if (it.last().isEmpty()) it.dropLast(1) else it }
fun File.writeText(text: String) = writeBytes(text.encodeToByteArray())

/** File.createTempFile(prefix, suffix, dir): a new empty file in `dir` with a name of its own. */
expect fun createTempFile(prefix: String, suffix: String, dir: File): File

/** `bytes` into `file` and out to the disk (FileOutputStream, then fd.sync()); the file is made if missing. */
expect fun writeSynced(file: File, bytes: ByteArray)

/** `from` over `to` in one step (Files.move, REPLACE_EXISTING and ATOMIC_MOVE). */
expect fun moveReplacing(from: File, to: File)

/** java.io.RandomAccessFile: a file read and written at positions, through [channel]. */
expect class RandomAccessFile : Closeable {
    constructor(file: File?, mode: String)
    val channel: FileChannel
    fun setLength(newLength: Long)
    override fun close()
}
