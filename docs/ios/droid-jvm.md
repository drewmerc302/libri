# droid: the Java / Kotlin-JVM API layer

`droid` depends on `:core` and `:engine`. A java.* type that either already stands in for is the same type here (a
typealias), so a value passes between app code, core and engine without conversion. Where the port type lacks members the
app uses, the class is droid's own and no value of it crosses into core or engine (or it is a subtype of the port type).

Names the app uses with no import live in the default-imported packages `kotlin`, `kotlin.text` and `kotlin.collections`
(`-Xallow-kotlin-package`), because the app's imports name classes only: statics, extension properties and top-level
functions can only be reached without import from there.

## Same type as core / engine (typealias)

| Name | Backing | Differences |
| --- | --- | --- |
| java.io.File | core `File` | getter style (`getName()`); `name`, `path`, `listFiles()`, `readText()`, `lastModified()`... are extensions in `kotlin/FileExt.kt` |
| java.io.IOException, Closeable | engine | none |
| java.nio.ByteOrder | core | none |
| java.nio.channels.FileChannel | core | `read(java.nio.ByteBuffer)` bridges in `kotlin/NioExt.kt` wrap core's ByteBuffer around the same array |
| java.util.Calendar, TimeZone, Locale | core | `Calendar.add`, `getActualMaximum`, `time`, month constants, `Locale.US/UK/...`, `Locale(lang, country)`, `language`, `country` are extensions (`kotlin/UtilExt.kt`); `Locale.ROOT` formats as en_US_POSIX |
| java.util.TreeMap | core | none |
| java.util.concurrent.locks.ReentrantLock, Condition | core | none |
| java.util.zip.CRC32 | engine | none |
| java.net.URLDecoder | core | none |
| java.text.Collator, CollationKey | core | none |
| Runnable | engine (`libri.engine.port.Runnable`) | none |
| Math, System, Integer | engine objects | members the app uses are extensions in `kotlin/Jvm.kt` (floor, sin, pow, currentTimeMillis, identityHashCode, parseInt, toHexString, ...) |
| Object | core `Object` | `wait()`, `wait(ms)`, `notify()`, `notifyAll()` in `kotlin/Jvm.kt` |
| Charsets | engine `Charsets` | `String(bytes, charset)`, `toByteArray(charset)` in `kotlin/text/TextExt.kt` |
| @Volatile | kotlin.concurrent.Volatile | none |

## Own classes

| Name | Backing | Differences |
| --- | --- | --- |
| java.nio.ByteBuffer, IntBuffer, ShortBuffer, FloatBuffer | byte array | core's ByteBuffer lacks absolute access, order and views; `duplicate()` resets the order to big endian as Java's; views snapshot the order at creation |
| java.io.OutputStream | abstract, subtype of core's OutputStream (the JDK's own on the JVM) | values flow into core |
| java.io.DataInputStream, DataOutputStream, BufferedInputStream, BufferedOutputStream, EOFException, RandomAccessFile | core's port streams, by alias | InputStream extends core's, and FileInputStream reads the file as it goes, not whole |
| java.util.EnumMap, java.util.concurrent.Semaphore, kotlin.concurrent.thread | own | Semaphore over the same `Gate` |
| java.io.InputStream, ByteArrayInputStream, ByteArrayOutputStream, FileInputStream, FileOutputStream, Writer, StringWriter, PrintWriter, FileNotFoundException | own | ByteArrayOutputStream is not the engine's (that one is not an OutputStream) |
| java.util.Date | own | millisecond instant; `time` and `getTime()` |
| java.util.Collections | object | synchronized* wrappers lock on the wrapper through the engine's per-object monitors |
| java.util.Random | Java's 48-bit LCG | same sequence as Java for the same seed |
| java.util.concurrent.TimeUnit, Callable, Future, FutureTask, ThreadFactory, ExecutorService, Executors, ThreadPoolExecutor, SynchronousQueue, LinkedBlockingQueue, CountDownLatch | NSThread plus a pthread `Gate` | ThreadPoolExecutor follows Java's core/queue/max/reject rules and keep-alive; SynchronousQueue is direct hand-off; CountDownLatch has the timed `await` core's lacks |
| ConcurrentHashMap | HashMap under `synchronized` | iteration is a snapshot, not weakly consistent; `newKeySet()` |
| AtomicInteger, AtomicLong, AtomicBoolean, AtomicReference | `kotlin.concurrent.atomics` | AtomicInteger/AtomicLong extend Number |
| java.text.DateFormat, SimpleDateFormat | NSDateFormatter | Java pattern letters pass through ICU, which accepts the app's; text such as month names follows the OS's CLDR (en_GB gives "Sept" on some versions); style constants map FULL..SHORT to NS styles |
| java.net.URLEncoder | own | UTF-8 only; space is `+` |
| Thread | NSThread, 8 MB stack | `interrupt()` only sets the flag, checked by `sleep` and `join`; priorities map to `threadPriority`; `daemon` is recorded only; sleep wakes in 20 ms slices to see interrupts |
| ThreadLocal | engine `perThread` | `ThreadLocal<T>()` is a function because K/N's `kotlin.native.ThreadLocal` annotation wins the constructor name |
| Character | own object over the engine's | `UnicodeScript.of` is by Unicode block |
| Runtime | object | `maxMemory` is physical memory / 2 |
| StackTraceElement, `Throwable.stackTrace` | parsed from `stackTraceToString()` | best effort; top-level functions give the package as the class; no line numbers |
| `javaClass`, `Class` | `kotlin/Class.kt` | as layer 1 |
| LinkedHashMap(cap, lf, accessOrder) | own, over HashMap | `removeEldestEntry` is called after each put; access order moves a key on get/put |
| SecurityException, InterruptedException | own | none |
| @JvmField, @JvmStatic, @JvmOverloads, @JvmName, @Synchronized | own annotation classes | no-ops (the real ones are optional-expectation and cannot be aliased) |

## Language level

| Name | Backing | Differences |
| --- | --- | --- |
| `synchronized(lock) {}` | engine's per-object monitor | never a global lock |
| `String.format`, `String.Companion.format` | own Java printf in `kotlin/text/Format.kt` | conversions d s S b c x X f % n; flags - + space 0 , ( #; separators are always `.` and `,`; `%f` rounds HALF_UP on the shortest decimal text, as Java |
| `String.codePointAt`, `uppercase(Locale)`, `lowercase(Locale)` | engine Character / core | none |
| `File.lastModified()` | NSFileManager | 0 for a missing file |

## Not covered here

android.text widgets (TextView, EditText, Button: see droid-widgets.md), the app's `R` (generated by `:ios`), the `platform/` forks
(`libri.engine.io.ChannelSource` is engine jvm-only; droid declares one for iOS in `libri/engine/io/ChannelSource.kt`), app-side
`top`/`left` clashes with View members.
