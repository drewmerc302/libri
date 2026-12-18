package libri.engine.io

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

// iOS port: moved here unchanged from ByteSource.kt, as FileChannel is JVM only. The app and desk use it as before.

/** A channel the caller opened (on Android: from the file descriptor of a picked file). Closing this closes it. */
class ChannelSource(private val channel: FileChannel) : ByteSource {
    override val size: Long = channel.size()

    override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        val n = channel.read(ByteBuffer.wrap(into, offset, length), position)
        return if (n < 0) 0 else n
    }

    /** The file's size now, not the [size] it had when opened; -1 when closed. A system call: off the main thread. */
    fun sizeNow(): Long = try { channel.size() } catch (e: IOException) { -1L }

    override fun close() = channel.close()

    companion object {
        fun of(file: File): ChannelSource = ChannelSource(RandomAccessFile(file, "r").channel)
    }
}
