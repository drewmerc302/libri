// iOS port: java.io.File and the file calls core makes, on POSIX and NSFileManager.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package libri.core.port

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import libri.engine.port.Closeable
import libri.engine.port.IOException
import platform.Foundation.NSFileManager
import platform.posix.O_CREAT
import platform.posix.O_RDONLY
import platform.posix.O_RDWR
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.close
import platform.posix.fstat
import platform.posix.fsync
import platform.posix.ftruncate
import platform.posix.mkstemps
import platform.posix.open
import platform.posix.pread
import platform.posix.pwrite
import platform.posix.remove
import platform.posix.rename
import platform.posix.stat
import platform.posix.write

actual class File actual constructor(path: String) {
    private val path: String = path

    actual constructor(parent: File, child: String) : this(if (parent.path.isEmpty()) "/$child" else parent.path.trimEnd('/') + "/" + child.trimStart('/'))

    actual fun getName(): String = path.substringAfterLast('/')
    actual fun getPath(): String = path
    actual fun isFile(): Boolean = mode()?.let { (it and S_IFMT.toInt()) == S_IFREG.toInt() } ?: false
    actual fun isDirectory(): Boolean = mode()?.let { (it and S_IFMT.toInt()) == S_IFDIR.toInt() } ?: false

    /** Java's null where there is none, which Kotlin sees as a File; here the file itself stands in for that. */
    actual fun getParentFile(): File {
        val at = path.lastIndexOf('/')
        return when {
            at < 0 -> this
            at == 0 -> if (path.length > 1) File("/") else this
            else -> File(path.substring(0, at))
        }
    }

    actual fun getAbsoluteFile(): File = if (path.startsWith("/")) this else File(NSFileManager.defaultManager.currentDirectoryPath.trimEnd('/') + "/" + path)
    actual fun exists(): Boolean = mode() != null
    actual fun mkdirs(): Boolean = !exists() && NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)
    actual fun delete(): Boolean = remove(path) == 0
    actual fun length(): Long = memScoped {
        val st = alloc<stat>()
        if (stat(path, st.ptr) != 0) 0L else st.st_size
    }

    actual fun lastModified(): Long = memScoped {
        val st = alloc<stat>()
        if (stat(path, st.ptr) != 0) 0L else st.st_mtimespec.tv_sec * 1000 + st.st_mtimespec.tv_nsec / 1_000_000
    }

    actual fun listFiles(): Array<File>? = list()?.let { names -> Array(names.size) { File(this, names[it]) } }

    actual fun list(): Array<String>? {
        if (!isDirectory()) return null
        val names = NSFileManager.defaultManager.contentsOfDirectoryAtPath(path, null) ?: return null
        return Array(names.size) { names[it] as String }
    }

    private fun mode(): Int? = memScoped {
        val st = alloc<stat>()
        if (stat(path, st.ptr) != 0) null else st.st_mode.toInt()
    }

    override fun equals(other: Any?): Boolean = other is File && other.path == path
    override fun hashCode(): Int = path.hashCode()
    override fun toString(): String = path
}

private fun writeAll(fd: Int, bytes: ByteArray, path: String) {
    var at = 0
    while (at < bytes.size) {
        val n = bytes.usePinned { write(fd, it.addressOf(at), (bytes.size - at).convert()) }
        if (n < 0) throw IOException("cannot write $path")
        at += n.toInt()
    }
}

actual fun File.readBytes(): ByteArray {
    val fd = open(getPath(), O_RDONLY)
    if (fd < 0) throw IOException("${getPath()} (cannot open)")
    try {
        val size = memScoped {
            val st = alloc<stat>()
            if (fstat(fd, st.ptr) != 0) throw IOException("cannot stat ${getPath()}")
            st.st_size
        }
        val out = ByteArray(size.toInt())
        var at = 0
        while (at < out.size) {
            val n = out.usePinned { pread(fd, it.addressOf(at), (out.size - at).convert(), at.toLong()) }
            if (n < 0) throw IOException("cannot read ${getPath()}")
            if (n == 0L) return out.copyOf(at)
            at += n.toInt()
        }
        return out
    } finally {
        close(fd)
    }
}

actual fun File.writeBytes(bytes: ByteArray) {
    val fd = open(getPath(), O_WRONLY or O_CREAT or O_TRUNC, 420)
    if (fd < 0) throw IOException("${getPath()} (cannot open)")
    try { writeAll(fd, bytes, getPath()) } finally { close(fd) }
}

actual fun createTempFile(prefix: String, suffix: String, dir: File): File {
    val template = (dir.getPath().trimEnd('/') + "/" + prefix + "XXXXXX" + suffix).encodeToByteArray()
    return memScoped {
        val buffer = allocArray<ByteVar>(template.size + 1)
        for (i in template.indices) buffer[i] = template[i]
        buffer[template.size] = 0
        val fd = mkstemps(buffer, suffix.encodeToByteArray().size)
        if (fd < 0) throw IOException("cannot make a file in ${dir.getPath()}")
        close(fd)
        File(buffer.toKString())
    }
}

actual fun writeSynced(file: File, bytes: ByteArray) {
    val fd = open(file.getPath(), O_WRONLY or O_CREAT or O_TRUNC, 420)
    if (fd < 0) throw IOException("${file.getPath()} (cannot open)")
    try {
        writeAll(fd, bytes, file.getPath())
        // Apple's fsync stops at the drive's cache; F_FULLFSYNC reaches the medium, as Linux's (Android's) fsync does.
        // Some file systems refuse F_FULLFSYNC: fall back to fsync there.
        if (platform.posix.fcntl(fd, platform.posix.F_FULLFSYNC) != 0 && fsync(fd) != 0) throw IOException("cannot sync ${file.getPath()}")
    } finally {
        close(fd)
    }
}

actual fun moveReplacing(from: File, to: File) {
    if (rename(from.getPath(), to.getPath()) != 0) throw IOException("cannot move ${from.getPath()} to ${to.getPath()}")
}

/** A file read and written by position (pread, pwrite), never by the descriptor's own offset. */
private class PosixChannel(private val fd: Int) : FileChannel() {
    private var at = 0L

    override fun read(dst: ByteBuffer): Int = read(dst, at).also { if (it > 0) at += it }

    override fun read(dst: ByteBuffer, position: Long): Int {
        val room = dst.remaining()
        if (room == 0) return 0
        val n = dst.bytes.usePinned { pread(fd, it.addressOf(dst.position()), room.convert(), position) }
        if (n < 0) throw IOException("read failed at $position")
        if (n == 0L) return -1
        dst.advance(n.toInt())
        return n.toInt()
    }

    override fun write(src: ByteBuffer, position: Long): Int {
        val room = src.remaining()
        if (room == 0) return 0
        val n = src.bytes.usePinned { pwrite(fd, it.addressOf(src.position()), room.convert(), position) }
        if (n < 0) throw IOException("write failed at $position")
        src.advance(n.toInt())
        return n.toInt()
    }

    override fun size(): Long = memScoped {
        val st = alloc<stat>()
        if (fstat(fd, st.ptr) != 0) throw IOException("cannot stat")
        st.st_size
    }

    override fun implCloseChannel() {
        close(fd)
    }
}

actual class RandomAccessFile actual constructor(file: File?, mode: String) : Closeable {
    private val fd = open(file!!.getPath(), if (mode.contains('w')) O_RDWR or O_CREAT else O_RDONLY, 420)
        .also { if (it < 0) throw IOException("${file.getPath()} (cannot open)") }
    private val posix = PosixChannel(fd)
    actual val channel: FileChannel get() = posix
    actual fun setLength(newLength: Long) { if (ftruncate(fd, newLength) != 0) throw IOException("cannot set the length") }
    actual override fun close() = posix.close()
}
