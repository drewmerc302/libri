@file:OptIn(ExperimentalForeignApi::class)

package android.os

import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.O_CREAT
import platform.posix.O_RDONLY
import platform.posix.O_RDWR
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.fstat
import platform.posix.stat

/**
 * android.os.ParcelFileDescriptor on a POSIX descriptor: a file opened by path, read or written through [getFd]. Closing
 * it closes the descriptor. A descriptor made by [adopt] is owned from then on.
 */
class ParcelFileDescriptor private constructor(private var fd: Int) : Closeable {
    private var closed = false

    /** The descriptor's number; it stays this object's until [close] or [detachFd]. */
    fun getFd(): Int { check(!closed) { "closed" }; return fd }
    val fileDescriptor: Int get() = getFd()

    /** The descriptor, given to the caller to close; this object is then closed. */
    fun detachFd(): Int { check(!closed) { "closed" }; closed = true; return fd }

    /** The file's size in bytes, -1 where it cannot be told. */
    fun getStatSize(): Long = memScoped {
        val st = alloc<stat>()
        if (closed || fstat(fd, st.ptr) != 0) -1L else st.st_size
    }
    val statSize: Long get() = getStatSize()

    override fun close() {
        if (closed) return
        closed = true
        platform.posix.close(fd)
    }

    companion object {
        const val MODE_READ_ONLY = 0x10000000
        const val MODE_WRITE_ONLY = 0x20000000
        const val MODE_READ_WRITE = 0x30000000
        const val MODE_CREATE = 0x08000000
        const val MODE_TRUNCATE = 0x04000000
        const val MODE_APPEND = 0x02000000

        /** The file opened in `mode` (MODE_ flags); FileNotFoundException where it cannot be. */
        fun open(file: File, mode: Int): ParcelFileDescriptor {
            val access = when (mode and MODE_READ_WRITE) {
                MODE_WRITE_ONLY -> O_WRONLY
                MODE_READ_WRITE -> O_RDWR
                else -> O_RDONLY
            }
            var flags = access
            if (mode and MODE_CREATE != 0) flags = flags or O_CREAT
            if (mode and MODE_TRUNCATE != 0) flags = flags or O_TRUNC
            val fd = platform.posix.open(file.getPath(), flags, 420)
            if (fd < 0) throw FileNotFoundException("${file.getPath()} (cannot open)")
            return ParcelFileDescriptor(fd)
        }

        /** The descriptor `fd`, owned by the result. */
        fun adoptFd(fd: Int): ParcelFileDescriptor = ParcelFileDescriptor(fd)

        /** The mode string "r", "w", "wt", "rw", "rwt" of ContentResolver as MODE_ flags. */
        fun parseMode(mode: String): Int = when (mode) {
            "r" -> MODE_READ_ONLY
            "w", "wt" -> MODE_WRITE_ONLY or MODE_CREATE or MODE_TRUNCATE
            "wa" -> MODE_WRITE_ONLY or MODE_CREATE or MODE_APPEND
            "rw" -> MODE_READ_WRITE or MODE_CREATE
            "rwt" -> MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE
            else -> throw IllegalArgumentException("Bad mode '$mode'")
        }
    }
}
