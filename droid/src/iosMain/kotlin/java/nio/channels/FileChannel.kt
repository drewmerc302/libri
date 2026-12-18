package java.nio.channels

/**
 * Core's FileChannel: the one `Files.open` returns, so the channel the app holds is the channel core made. Reading into
 * a java.nio.ByteBuffer is the extension in kotlin/NioExt.kt (default-imported, so `channel.read(buffer)` compiles).
 */
typealias FileChannel = libri.core.port.FileChannel
