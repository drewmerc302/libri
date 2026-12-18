package libri.engine.io

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import libri.core.port.RandomAccessFile

/**
 * The engine's ChannelSource for iOS (the engine's own is JVM only): a channel the caller opened, read in place by
 * position. It lives in droid because the app's shared sources name it, and the engine module is not part of this port
 * step; moving it next to the engine's FileSource would change nothing for callers. Closing this closes the channel.
 */
class ChannelSource(private val channel: FileChannel) : ByteSource {
    override val size: Long = channel.size()

    override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        val n = channel.read(libri.core.port.ByteBuffers.wrap(into, offset, length), position)
        return if (n < 0) 0 else n
    }

    /** The file's size now, not the [size] it had when opened; -1 when closed. A system call: off the main thread. */
    fun sizeNow(): Long = try { channel.size() } catch (e: IOException) { -1L }

    override fun close() = channel.close()

    companion object {
        fun of(file: File): ChannelSource = ChannelSource(RandomAccessFile(file, "r").channel)
    }
}
