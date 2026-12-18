// iOS port: a file read in place by path, the Apple counterpart of the JVM's ChannelSource.
@file:OptIn(ExperimentalForeignApi::class)

package libri.engine.io

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import libri.engine.port.IOException
import platform.posix.EINTR
import platform.posix.O_RDONLY
import platform.posix.errno
import platform.posix.fstat
import platform.posix.open
import platform.posix.pread
import platform.posix.stat

class FileSource(path: String) : ByteSource {
    // -1 once closed: a closed source throws, as a closed channel does, and never reads a number since reused by another file.
    private var fd: Int = open(path, O_RDONLY)

    init { if (fd < 0) throw IOException("cannot open $path") }

    override val size: Long = try {
        memScoped {
            val st = alloc<stat>()
            if (fstat(fd, st.ptr) != 0) throw IOException("cannot stat $path")
            st.st_size
        }
    } catch (e: Throwable) {
        close()
        throw e
    }

    override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        require(offset >= 0 && length >= 0 && offset + length <= into.size) { "range $offset+$length outside ${into.size}" }
        if (fd < 0) throw IOException("closed")
        if (length == 0) return 0
        while (true) {
            val n = into.usePinned { pread(fd, it.addressOf(offset), length.convert(), position) }
            if (n >= 0) return n.toInt()
            if (errno != EINTR) throw IOException("read failed at $position")
        }
    }

    override fun close() {
        if (fd < 0) return
        platform.posix.close(fd)
        fd = -1
    }
}
