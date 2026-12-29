// iOS port: the JVM side, each piece the java.* original core always used, so JVM behavior is unchanged.
package libri.core.port

import libri.engine.port.Closeable
import libri.engine.port.IOException
import libri.engine.port.Runnable
import kotlin.io.readBytes as ioReadBytes
import kotlin.io.writeBytes as ioWriteBytes

// ---- System, Locale ----

internal actual fun currentEpochMillis(): Long = java.lang.System.currentTimeMillis()
internal actual fun writeError(line: String) = java.lang.System.err.println(line)

actual class Locale internal constructor(internal val jvm: java.util.Locale) {
    actual fun getDisplayLanguage(inLocale: Locale): String = jvm.getDisplayLanguage(inLocale.jvm)
    override fun equals(other: Any?): Boolean = other is Locale && other.jvm == jvm
    override fun hashCode(): Int = jvm.hashCode()
    override fun toString(): String = jvm.toString()

    actual companion object {
        actual val ROOT: Locale = Locale(java.util.Locale.ROOT)
        actual val ENGLISH: Locale = Locale(java.util.Locale.ENGLISH)
        actual fun forLanguageTag(tag: String): Locale = Locale(java.util.Locale.forLanguageTag(tag))
        actual fun getDefault(): Locale = Locale(java.util.Locale.getDefault())
    }
}

internal actual fun upperCaseIn(s: String, locale: Locale): String = s.uppercase(locale.jvm)
internal actual fun lowerCaseIn(s: String, locale: Locale): String = s.lowercase(locale.jvm)
internal actual fun formatFixed(locale: Locale, format: String, value: Double): String = java.lang.String.format(locale.jvm, format, value)

actual object URLDecoder {
    actual fun decode(s: String, enc: String): String = java.net.URLDecoder.decode(s, enc)
}

// ---- Time ----

actual class TimeZone internal constructor(internal val jvm: java.util.TimeZone) {
    override fun equals(other: Any?): Boolean = other is TimeZone && other.jvm == jvm
    override fun hashCode(): Int = jvm.hashCode()
    override fun toString(): String = jvm.toString()

    actual companion object {
        actual fun getDefault(): TimeZone = TimeZone(java.util.TimeZone.getDefault())
        actual fun getTimeZone(id: String): TimeZone = TimeZone(java.util.TimeZone.getTimeZone(id))
    }
}

private class JvmCalendar(zone: TimeZone) : CalendarCore {
    private val c = java.util.Calendar.getInstance(zone.jvm)
    override var timeInMillis: Long
        get() = c.timeInMillis
        set(value) { c.timeInMillis = value }
    override fun get(field: Int): Int = c.get(field)
    override fun set(field: Int, value: Int) = c.set(field, value)
    override fun set(year: Int, month: Int, day: Int) = c.set(year, month, day)
    override fun clear() = c.clear()
}

internal actual fun newCalendarCore(zone: TimeZone): CalendarCore = JvmCalendar(zone)

// ---- Collation ----

private class JvmCollator(locale: Locale) : CollatorCore {
    private val c = java.text.Collator.getInstance(locale.jvm)
    private var strength = -1
    private var decomposition = -1

    private fun set(strength: Int, decomposition: Int) {
        if (strength != this.strength) { c.strength = strength; this.strength = strength }
        if (decomposition != this.decomposition) { c.decomposition = decomposition; this.decomposition = decomposition }
    }

    override fun compare(a: String, b: String, strength: Int, decomposition: Int): Int { set(strength, decomposition); return c.compare(a, b) }
    override fun key(s: String, strength: Int, decomposition: Int): Any { set(strength, decomposition); return c.getCollationKey(s) }
    override fun compareKeys(a: Any, b: Any): Int = (a as java.text.CollationKey).compareTo(b as java.text.CollationKey)
}

internal actual fun newCollatorCore(locale: Locale): CollatorCore = JvmCollator(locale)

// ---- BigDecimal, TreeMap ----

actual class BigDecimal private constructor(private val v: java.math.BigDecimal) {
    actual constructor(value: Double) : this(java.math.BigDecimal(value))
    actual constructor(value: String) : this(java.math.BigDecimal(value))
    actual fun setScale(digits: Int, mode: RoundingMode): BigDecimal = BigDecimal(v.setScale(digits, java.math.RoundingMode.valueOf(mode.name)))
    actual fun movePointLeft(n: Int): BigDecimal = BigDecimal(v.movePointLeft(n))
    actual fun stripTrailingZeros(): BigDecimal = BigDecimal(v.stripTrailingZeros())
    actual fun toPlainString(): String = v.toPlainString()

    actual companion object {
        actual fun valueOf(value: Long): BigDecimal = BigDecimal(java.math.BigDecimal.valueOf(value))
    }
}

actual class TreeMap<K, V> private constructor(private val inner: java.util.TreeMap<K, V>) : MutableMap<K, V> by inner {
    actual constructor() : this(java.util.TreeMap())
}

// ---- Files ----

actual typealias File = java.io.File

actual fun File.readBytes(): ByteArray = ioReadBytes()
actual fun File.writeBytes(bytes: ByteArray) = ioWriteBytes(bytes)
actual fun createTempFile(prefix: String, suffix: String, dir: File): File = java.io.File.createTempFile(prefix, suffix, dir)

actual fun writeSynced(file: File, bytes: ByteArray) {
    java.io.FileOutputStream(file).use { out ->
        out.write(bytes)
        out.fd.sync()
    }
}

actual fun moveReplacing(from: File, to: File) {
    java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
}

// ---- java.nio and java.io: the JDK's own ----

actual typealias ByteOrder = java.nio.ByteOrder
actual typealias ByteBuffer = java.nio.ByteBuffer
actual typealias ShortBuffer = java.nio.ShortBuffer
actual typealias FileChannel = java.nio.channels.FileChannel
actual typealias OutputStream = java.io.OutputStream

actual object ByteOrders {
    actual val BIG_ENDIAN: ByteOrder get() = java.nio.ByteOrder.BIG_ENDIAN
    actual val LITTLE_ENDIAN: ByteOrder get() = java.nio.ByteOrder.LITTLE_ENDIAN
}

actual object ByteBuffers {
    actual fun allocate(capacity: Int): ByteBuffer = java.nio.ByteBuffer.allocate(capacity)
    actual fun wrap(bytes: ByteArray, offset: Int, length: Int): ByteBuffer = java.nio.ByteBuffer.wrap(bytes, offset, length)
    actual fun wrap(bytes: ByteArray): ByteBuffer = java.nio.ByteBuffer.wrap(bytes)
}

actual class RandomAccessFile actual constructor(file: File?, mode: String) : Closeable {
    private val raf = java.io.RandomAccessFile(file, mode)
    actual val channel: FileChannel = raf.channel
    actual fun setLength(newLength: Long) = raf.setLength(newLength)
    actual override fun close() = raf.close()
}

// ---- Locks and threads ----

actual typealias Condition = java.util.concurrent.locks.Condition
actual typealias ReentrantLock = java.util.concurrent.locks.ReentrantLock
actual typealias CountDownLatch = java.util.concurrent.CountDownLatch

actual class Thread actual constructor(task: Runnable, name: String) {
    internal val jthread = java.lang.Thread(task, name)
    actual var isDaemon: Boolean
        get() = jthread.isDaemon
        set(value) { jthread.isDaemon = value }
    actual fun start() = jthread.start()
    actual fun join(millis: Long) = jthread.join(millis)
}

internal actual fun singleThreadExecutor(factory: ThreadFactory): ExecutorService {
    val service = java.util.concurrent.Executors.newSingleThreadExecutor { task -> factory.newThread(Runnable { task.run() }).jthread }
    return object : ExecutorService {
        override fun execute(task: Runnable) = service.execute(task)
        override fun shutdownNow() { service.shutdownNow() }
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = service.awaitTermination(timeout * unit.millis, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
}

actual fun wordSegments(text: String, each: (start: Int, end: Int) -> Unit) {
    val breaks = java.text.BreakIterator.getWordInstance()
    breaks.setText(text)
    var start = breaks.first()
    var end = breaks.next()
    while (end != java.text.BreakIterator.DONE) {
        each(start, end)
        start = end
        end = breaks.next()
    }
}

// ---- Streams, tasks, and core's own files: the JDK's ----

actual typealias InputStream = java.io.InputStream
actual typealias BufferedInputStream = java.io.BufferedInputStream
actual typealias BufferedOutputStream = java.io.BufferedOutputStream
actual typealias DataInputStream = java.io.DataInputStream
actual typealias DataOutputStream = java.io.DataOutputStream
actual typealias GZIPInputStream = java.util.zip.GZIPInputStream
actual typealias GZIPOutputStream = java.util.zip.GZIPOutputStream
actual typealias EOFException = java.io.EOFException
actual typealias Callable<V> = java.util.concurrent.Callable<V>
actual typealias FutureTask<V> = java.util.concurrent.FutureTask<V>
actual typealias ExecutionException = java.util.concurrent.ExecutionException

actual fun coreResource(path: String): InputStream? = BigDecimal::class.java.getResourceAsStream(path)
