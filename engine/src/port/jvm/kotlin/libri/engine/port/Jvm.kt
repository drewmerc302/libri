// iOS port: the JVM side of the port, each piece the java.* original the engine always used.
package libri.engine.port

import kotlin.text.toByteArray as jvmBytes

actual fun codePointType(cp: Int): Int = java.lang.Character.getType(cp)
actual fun codePointIsLetterOrDigit(cp: Int): Boolean = java.lang.Character.isLetterOrDigit(cp)
actual fun codePointIsLowerCase(cp: Int): Boolean = java.lang.Character.isLowerCase(cp)
actual fun codePointDigit(cp: Int, radix: Int): Int = java.lang.Character.digit(cp, radix)
actual fun codePointToLowerCase(cp: Int): Int = java.lang.Character.toLowerCase(cp)

actual typealias IOException = java.io.IOException
actual typealias Closeable = java.io.Closeable
actual typealias Runnable = java.lang.Runnable
actual typealias StackOverflowError = java.lang.StackOverflowError

actual fun availableProcessors(): Int = java.lang.Runtime.getRuntime().availableProcessors()

actual inline fun <R> withLock(lock: Any, block: () -> R): R = kotlin.synchronized(lock, block)

@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
actual fun monitorWait(lock: Any) = (lock as java.lang.Object).wait()

@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
actual fun monitorNotifyAll(lock: Any) = (lock as java.lang.Object).notifyAll()

actual open class QuietRuntimeException actual constructor(message: String?) : RuntimeException(message, null, false, false)
actual open class QuietException actual constructor(message: String?) : Exception(message, null, false, false)

actual fun <K, V> lruMap(capacity: Int): MutableMap<K, V> = java.util.LinkedHashMap(capacity, 0.75f, true)

actual fun <T> perThread(initial: () -> T): PerThread<T> = object : PerThread<T> {
    private val local = java.lang.ThreadLocal.withInitial(initial)
    override fun get(): T = local.get()
    override fun set(value: T) = local.set(value)
}

// A wrapper, not a typealias: java.nio.charset.Charset has final equals/hashCode, which an expect class cannot declare.
actual abstract class Charset(internal val jvm: java.nio.charset.Charset) {
    actual fun name(): String = jvm.name()
    override fun equals(other: Any?): Boolean = other is Charset && other.jvm == jvm
    override fun hashCode(): Int = jvm.hashCode()
    override fun toString(): String = jvm.toString()
}

private class JvmCharset(jvm: java.nio.charset.Charset) : Charset(jvm)

actual fun charsetForName(name: String): Charset = JvmCharset(java.nio.charset.Charset.forName(name))
actual fun decodeBytes(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String = kotlin.text.String(bytes, offset, length, charset.jvm)
actual fun encodeString(s: String, charset: Charset): ByteArray = s.jvmBytes(charset.jvm)

actual fun normalizeText(s: String, form: Normalizer.Form): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.valueOf(form.name))

actual class LineBreaker actual constructor() {
    private val iterator = java.text.BreakIterator.getLineInstance()
    private val view = CharsView()

    actual fun breaks(text: CharArray, length: Int, found: (Int) -> Unit) {
        view.set(text, length)
        iterator.setText(view)
        iterator.first()
        var b = iterator.next()
        while (b != java.text.BreakIterator.DONE && b < length) { found(b); b = iterator.next() }
    }

    /** A CharacterIterator over a char array, so the platform's breaker reads the buffer in place. */
    private class CharsView : java.text.CharacterIterator {
        private var chars = CharArray(0)
        private var end = 0
        private var pos = 0
        fun set(c: CharArray, n: Int) { chars = c; end = n; pos = 0 }
        override fun first(): Char { pos = 0; return current() }
        override fun last(): Char { pos = if (end > 0) end - 1 else 0; return current() }
        override fun current(): Char = if (pos in 0 until end) chars[pos] else java.text.CharacterIterator.DONE
        override fun next(): Char { if (pos < end - 1) { pos++; return chars[pos] }; pos = end; return java.text.CharacterIterator.DONE }
        override fun previous(): Char { if (pos > 0) { pos--; return chars[pos] }; return java.text.CharacterIterator.DONE }
        override fun setIndex(position: Int): Char { pos = position; return current() }
        override fun getBeginIndex(): Int = 0
        override fun getEndIndex(): Int = end
        override fun getIndex(): Int = pos
        override fun clone(): Any = CharsView().also { it.set(chars, end); it.pos = pos }
    }
}

actual class BidiLevels actual constructor(text: CharArray, length: Int, rtl: Boolean) {
    private val b = java.text.Bidi(text, 0, null, 0, length, if (rtl) java.text.Bidi.DIRECTION_RIGHT_TO_LEFT else java.text.Bidi.DIRECTION_LEFT_TO_RIGHT)
    actual fun levelAt(i: Int): Int = b.getLevelAt(i)
}

actual typealias IdentityHashMap<K, V> = java.util.IdentityHashMap<K, V>

actual class ConcurrentHashMap<K, V> private constructor(private val inner: java.util.concurrent.ConcurrentHashMap<K, V>) : MutableMap<K, V> by inner {
    actual constructor() : this(java.util.concurrent.ConcurrentHashMap())
    actual fun putIfAbsent(key: K, value: V): V? = inner.putIfAbsent(key, value)
}
actual typealias DataFormatException = java.util.zip.DataFormatException
actual typealias Inflater = java.util.zip.Inflater
