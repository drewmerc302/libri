package java.io

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.O_APPEND
import platform.posix.O_CREAT
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.close
import platform.posix.fsync
import platform.posix.open
import platform.posix.write

/**
 * java.io.File is core's File (one type, so a path made here is the path core's `Files` takes); its Kotlin-side members the
 * app calls (path, listFiles, renameTo, writeText...) are in package kotlin (kotlin/FileExt.kt), which every file sees.
 */
typealias File = libri.core.port.File

class FileInputStream(file: File) : InputStream() {
    constructor(path: String) : this(File(path))

    private val inner = ByteArrayInputStream(file.readBytes())
    override fun read(): Int = inner.read()
    override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)
    override fun available(): Int = inner.available()
    override fun readBytes(): ByteArray = inner.readBytes()
}

/** A file written through POSIX write; created if missing, emptied unless `append`. FileNotFoundException where it cannot be opened. */
@OptIn(ExperimentalForeignApi::class)
class FileOutputStream(path: String, append: Boolean = false) : OutputStream() {
    constructor(file: File) : this(file.path)
    constructor(file: File, append: Boolean) : this(file.path, append)

    private var fd: Int = open(path, O_WRONLY or O_CREAT or (if (append) O_APPEND else O_TRUNC), 420 /* 0644 */)

    init {
        if (fd < 0) throw FileNotFoundException("$path (cannot be opened for writing)")
    }

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (fd < 0) throw IOException("Stream Closed")
        var at = offset
        val end = offset + length
        while (at < end) {
            val n = bytes.usePinned { write(fd, it.addressOf(at), (end - at).convert()) }
            if (n < 0) throw IOException("Write failed")
            at += n.toInt()
        }
    }

    /** Out to the disk, as `getFD().sync()`. */
    fun sync() { if (fd >= 0) fsync(fd) }

    override fun close() {
        if (fd >= 0) { close(fd); fd = -1 }
    }
}
