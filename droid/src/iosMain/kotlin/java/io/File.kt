package java.io

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.O_APPEND
import platform.posix.O_CREAT
import platform.posix.O_RDONLY
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.close
import platform.posix.fsync
import platform.posix.open
import platform.posix.read
import platform.posix.write

/**
 * java.io.File is core's File (one type, so a path made here is the path core's `Files` takes); its Kotlin-side members the
 * app calls (path, listFiles, renameTo, writeText...) are in package kotlin (kotlin/FileExt.kt), which every file sees.
 */
typealias File = libri.core.port.File

/** A file read as it is asked for (POSIX read), so a large one is never held whole. FileNotFoundException where it cannot be opened. */
@OptIn(ExperimentalForeignApi::class)
class FileInputStream(private val file: File) : InputStream() {
    constructor(path: String) : this(File(path))

    private var at: Int = if (file.isDirectory()) -1 else open(file.getPath(), O_RDONLY)
    private var gone = 0L
    private val one = ByteArray(1)

    init {
        if (at < 0) throw FileNotFoundException("${file.getPath()} (cannot be opened for reading)")
    }

    override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (at < 0) throw IOException("Stream Closed")
        if (off < 0 || len < 0 || off > b.size - len) throw IndexOutOfBoundsException()
        if (len == 0) return 0
        val n = b.usePinned { read(at, it.addressOf(off), len.convert()) }.toInt()
        if (n < 0) throw IOException("Read failed")
        gone += n
        return if (n == 0) -1 else n
    }

    override fun available(): Int = (file.length() - gone).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    override fun close() {
        if (at >= 0) { close(at); at = -1 }
    }
}

/** A file written through POSIX write; created if missing, emptied unless `append`. FileNotFoundException where it cannot be opened. */
@OptIn(ExperimentalForeignApi::class)
class FileOutputStream(path: String, append: Boolean = false) : OutputStream() {
    constructor(file: File) : this(file.path)
    constructor(file: File, append: Boolean) : this(file.path, append)

    private var at: Int = open(path, O_WRONLY or O_CREAT or (if (append) O_APPEND else O_TRUNC), 420 /* 0644 */)

    /** `getFD()`, for its `sync()`. */
    val fd: FileDescriptor = FileDescriptor { sync() }

    init {
        if (at < 0) throw FileNotFoundException("$path (cannot be opened for writing)")
    }

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (at < 0) throw IOException("Stream Closed")
        var from = offset
        val end = offset + length
        while (from < end) {
            val n = bytes.usePinned { write(at, it.addressOf(from), (end - from).convert()) }
            if (n < 0) throw IOException("Write failed")
            from += n.toInt()
        }
    }

    /** Out to the disk, as `getFD().sync()`. */
    fun sync() { if (at >= 0) fsync(at) }

    override fun close() {
        if (at >= 0) { close(at); at = -1 }
    }
}

/** java.io.FileDescriptor, for what the app asks of one: that what was written is on the disk. */
class FileDescriptor internal constructor(private val out: () -> Unit) {
    fun sync() = out()
}
