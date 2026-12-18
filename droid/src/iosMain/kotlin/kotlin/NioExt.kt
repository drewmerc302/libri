// java.nio.channels.FileChannel is core's interface, whose read and write take core's own ByteBuffer; the app holds a
// java.nio.ByteBuffer (droid's, with the members the app uses). These overloads move bytes between the two without a
// copy: core reads straight into the same array at the same place.
package kotlin

import libri.core.port.FileChannel

private fun core(buffer: java.nio.ByteBuffer): libri.core.port.ByteBuffer =
    libri.core.port.ByteBuffers.wrap(buffer.array(), buffer.position(), buffer.remaining())

/** Bytes read from the channel's own position into the buffer's remaining space; -1 at the end. */
fun FileChannel.read(dst: java.nio.ByteBuffer): Int {
    if (!dst.hasRemaining()) return 0
    val n = read(core(dst))
    if (n > 0) dst.position(dst.position() + n)
    return n
}

/** Bytes read from `position` into the buffer's remaining space; -1 at the end. */
fun FileChannel.read(dst: java.nio.ByteBuffer, position: Long): Int {
    if (!dst.hasRemaining()) return 0
    val n = read(core(dst), position)
    if (n > 0) dst.position(dst.position() + n)
    return n
}

/** The buffer's remaining bytes written at `position`. */
fun FileChannel.write(src: java.nio.ByteBuffer, position: Long): Int {
    val n = write(core(src), position)
    if (n > 0) src.position(src.position() + n)
    return n
}
