package libri.ios.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.toKString
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy
import platform.posix.pread
import android.os.ParcelFileDescriptor

/** NSData and ByteArray, both ways, copying. */
@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val n = length.toInt()
    val out = ByteArray(n)
    if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, n.convert()) }
    return out
}

@OptIn(ExperimentalForeignApi::class)
internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

/** Percent-encoding of a path segment's UTF-8 bytes: everything but letters, digits and `-._~ ` is escaped (a space too). */
internal fun escapeSegment(s: String): String {
    val sb = StringBuilder()
    for (b in s.encodeToByteArray()) {
        val c = b.toInt() and 0xFF
        val plain = (c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code) || c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
        if (plain) sb.append(c.toChar()) else { sb.append('%'); sb.append(HEX[c shr 4]); sb.append(HEX[c and 15]) }
    }
    return sb.toString()
}

internal fun unescapeSegment(s: String): String {
    var n = 0
    var i = 0
    val bytes = s.encodeToByteArray()
    val buf = ByteArray(bytes.size)
    while (i < bytes.size) {
        val c = bytes[i].toInt()
        if (c == '%'.code && i + 2 < bytes.size) {
            val hi = HEX.indexOf(bytes[i + 1].toInt().toChar().uppercaseChar())
            val lo = HEX.indexOf(bytes[i + 2].toInt().toChar().uppercaseChar())
            if (hi >= 0 && lo >= 0) { buf[n++] = ((hi shl 4) or lo).toByte(); i += 3; continue }
        }
        buf[n++] = bytes[i]
        i++
    }
    return buf.decodeToString(0, n)
}

private const val HEX = "0123456789ABCDEF"

/** The path an open descriptor names (fcntl F_GETPATH), or null where it has none (a pipe, a deleted file). */
@OptIn(ExperimentalForeignApi::class)
internal fun pathOfFd(fd: Int): String? = kotlinx.cinterop.memScoped {
    val buf = allocArray<kotlinx.cinterop.ByteVar>(1024)
    if (platform.posix.fcntl(fd, 50 /* F_GETPATH */, buf) == -1) null else buf.toKString().takeIf { it.startsWith("/") }
}

/** The whole file behind a descriptor, read with pread (the descriptor's own position is not moved). */
@OptIn(ExperimentalForeignApi::class)
internal fun readAll(d: ParcelFileDescriptor): ByteArray {
    val size = d.getStatSize().toInt()
    val out = ByteArray(maxOf(size, 0))
    var at = 0
    while (at < out.size) {
        val n = out.usePinned { pread(d.getFd(), it.addressOf(at), (out.size - at).convert(), at.toLong()) }
        if (n <= 0L) break
        at += n.toInt()
    }
    return if (at == out.size) out else out.copyOf(at)
}
