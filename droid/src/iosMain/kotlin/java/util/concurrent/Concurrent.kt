package java.util.concurrent

// java.util.concurrent on pthread mutexes (Gate.kt) and NSThread (kotlin/Thread.kt). The app builds its pools through
// Executors and ThreadPoolExecutor with its own ThreadFactory lambdas (shell/Threads.kt); those threads are NSThreads with
// large stacks. See docs/ios/droid-jvm.md.

enum class TimeUnit(private val nanos: Long) {
    NANOSECONDS(1L), MICROSECONDS(1_000L), MILLISECONDS(1_000_000L), SECONDS(1_000_000_000L),
    MINUTES(60_000_000_000L), HOURS(3_600_000_000_000L), DAYS(86_400_000_000_000L);

    fun toNanos(d: Long): Long = d * nanos
    fun toMicros(d: Long): Long = d * nanos / 1_000L
    fun toMillis(d: Long): Long = d * nanos / 1_000_000L
    fun toSeconds(d: Long): Long = d * nanos / 1_000_000_000L
    fun toMinutes(d: Long): Long = d * nanos / 60_000_000_000L
    fun toHours(d: Long): Long = d * nanos / 3_600_000_000_000L
    fun toDays(d: Long): Long = d * nanos / 86_400_000_000_000L
    fun convert(d: Long, from: TimeUnit): Long = d * from.nanos / nanos
    fun sleep(d: Long) = Thread.sleep(toMillis(d))
}

open class ExecutionException(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    constructor(cause: Throwable?) : this(cause?.toString(), cause)
}

open class TimeoutException(message: String? = null) : Exception(message)
open class CancellationException(message: String? = null) : IllegalStateException(message)
open class RejectedExecutionException(message: String? = null) : RuntimeException(message)

fun interface Callable<V> {
    fun call(): V
}

interface Future<V> {
    fun get(): V
    fun get(timeout: Long, unit: TimeUnit): V
    fun cancel(mayInterruptIfRunning: Boolean): Boolean
    fun isCancelled(): Boolean
    fun isDone(): Boolean
}

/** A task that runs once and keeps its result (or what it threw) for [get]. */
class FutureTask<V>(private val callable: Callable<V>) : Runnable, Future<V> {
    constructor(task: Runnable, result: V) : this(Callable { task.run(); result })

    private val gate = Gate()
    private var done = false
    private var cancelled = false
    private var started = false
    private var result: V? = null
    private var failure: Throwable? = null

    override fun run() {
        gate.locked {
            if (done || started) return
            started = true
        }
        var value: V? = null
        var thrown: Throwable? = null
        try { value = callable.call() } catch (e: Throwable) { thrown = e }
        gate.locked {
            if (!cancelled) { result = value; failure = thrown }
            done = true
            gate.signalAll()
        }
    }

    override fun get(): V = gate.locked {
        while (!done) gate.await()
        value()
    }

    override fun get(timeout: Long, unit: TimeUnit): V = gate.locked {
        val end = nowNanos() + unit.toNanos(timeout)
        while (!done) {
            val left = end - nowNanos()
            if (left <= 0) throw TimeoutException()
            gate.awaitNanos(left)
        }
        value()
    }

    @Suppress("UNCHECKED_CAST")
    private fun value(): V {
        if (cancelled) throw CancellationException()
        failure?.let { throw ExecutionException(it) }
        return result as V
    }

    override fun cancel(mayInterruptIfRunning: Boolean): Boolean = gate.locked {
        if (done) return@locked false
        if (started && !mayInterruptIfRunning) return@locked false
        cancelled = true
        done = true
        gate.signalAll()
        true
    }

    override fun isCancelled(): Boolean = gate.locked { cancelled }
    override fun isDone(): Boolean = gate.locked { done }
}

fun interface ThreadFactory {
    fun newThread(r: Runnable): Thread
}

interface ExecutorService : Executor {
    fun submit(task: Runnable): Future<*>
    fun <T> submit(task: Callable<T>): Future<T>
    fun shutdown()
    fun shutdownNow(): List<Runnable>
    fun isShutdown(): Boolean
    fun isTerminated(): Boolean
    fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean
}

/**
 * What a ThreadPoolExecutor hands tasks over through. Only its kind is read: a [SynchronousQueue] means a task goes to an
 * idle thread or to a new one (never waits), any other queue holds tasks without limit.
 */
interface BlockingQueue<E>

class SynchronousQueue<E> : BlockingQueue<E>
class LinkedBlockingQueue<E> : BlockingQueue<E>

/**
 * java.util.concurrent.ThreadPoolExecutor with Java's rules: below `corePoolSize` a task starts a thread; then it goes to the
 * queue (a SynchronousQueue accepts only when a thread is idle, so the next rule applies); then up to `maximumPoolSize` a
 * task starts a thread; then it is rejected. Threads past the core size end after `keepAliveTime` idle. A task that throws
 * ends its thread, whose uncaught-exception handler hears it, and the pool starts another when it needs one.
 */
open class ThreadPoolExecutor(
    private val corePoolSize: Int,
    private val maximumPoolSize: Int,
    keepAliveTime: Long,
    unit: TimeUnit,
    workQueue: BlockingQueue<Runnable>,
    private val factory: ThreadFactory = defaultFactory(),
) : ExecutorService {
    private val keepAliveNanos = unit.toNanos(keepAliveTime)
    private val direct = workQueue is SynchronousQueue<*>
    private val gate = Gate()
    private val tasks = ArrayDeque<Runnable>()
    private var workers = 0
    private var idle = 0
    private var shut = false

    override fun execute(command: Runnable) {
        gate.locked {
            if (shut) throw RejectedExecutionException("Task rejected: the pool was shut down")
            when {
                workers < corePoolSize -> start(command)
                direct && idle > tasks.size -> { tasks.addLast(command); gate.signalAll() }
                !direct -> { tasks.addLast(command); if (workers == 0) start(null) else gate.signalAll() }
                workers < maximumPoolSize -> start(command)
                else -> throw RejectedExecutionException("Task rejected: the pool is full")
            }
        }
    }

    /** The gate held. */
    private fun start(first: Runnable?) {
        workers++
        factory.newThread { work(first) }.start()
    }

    private fun work(first: Runnable?) {
        var task = first
        try {
            while (true) {
                val t = task ?: next() ?: break
                task = null
                t.run()
            }
        } finally {
            gate.locked {
                workers--
                // a thread that ended on a throw leaves its queue to the next one
                if (!shut && tasks.isNotEmpty() && workers < maxOf(corePoolSize, 1)) start(null)
                gate.signalAll()
            }
        }
    }

    /** The next task, waiting for one; null when this thread should end (shut down and idle, or idle past its keep-alive). */
    private fun next(): Runnable? {
        gate.lock()
        try {
            while (true) {
                if (tasks.isNotEmpty()) return tasks.removeFirst()
                if (shut) return null
                val timed = workers > corePoolSize
                idle++
                val ranOut = if (timed) gate.awaitNanos(keepAliveNanos) else { gate.await(); false }
                idle--
                if (ranOut && tasks.isEmpty()) return null
            }
        } finally {
            gate.unlock()
        }
    }

    override fun submit(task: Runnable): Future<*> = FutureTask(task, null).also { execute(it) }
    override fun <T> submit(task: Callable<T>): Future<T> = FutureTask(task).also { execute(it) }

    override fun shutdown() { gate.locked { shut = true; gate.signalAll() } }

    override fun shutdownNow(): List<Runnable> = gate.locked {
        shut = true
        val left = tasks.toList()
        tasks.clear()
        gate.signalAll()
        left
    }

    override fun isShutdown(): Boolean = gate.locked { shut }
    override fun isTerminated(): Boolean = gate.locked { shut && workers == 0 }

    override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = gate.locked {
        val end = nowNanos() + unit.toNanos(timeout)
        while (!(shut && workers == 0)) {
            val left = end - nowNanos()
            if (left <= 0) return@locked false
            gate.awaitNanos(left)
        }
        true
    }

    /** Threads now alive. */
    val poolSize: Int get() = gate.locked { workers }

    private companion object {
        private var made = 0

        fun defaultFactory(): ThreadFactory {
            val pool = ++made
            var n = 0
            return ThreadFactory { r -> Thread(r, "pool-$pool-thread-${++n}") }
        }
    }
}

object Executors {
    fun newFixedThreadPool(threads: Int): ExecutorService = newFixedThreadPool(threads, ThreadFactory { r -> Thread(r) })
    fun newFixedThreadPool(threads: Int, factory: ThreadFactory): ExecutorService =
        ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(), factory)

    fun newSingleThreadExecutor(): ExecutorService = newFixedThreadPool(1)
    fun newSingleThreadExecutor(factory: ThreadFactory): ExecutorService = newFixedThreadPool(1, factory)

    fun newCachedThreadPool(): ExecutorService = newCachedThreadPool(ThreadFactory { r -> Thread(r) })
    fun newCachedThreadPool(factory: ThreadFactory): ExecutorService =
        ThreadPoolExecutor(0, Int.MAX_VALUE, 60L, TimeUnit.SECONDS, SynchronousQueue(), factory)
}

/** java.util.concurrent.CountDownLatch: waiters go on when the count reaches zero; a timed await says whether it did. */
class CountDownLatch(count: Int) {
    private val gate = Gate()
    private var left = count

    init { if (count < 0) throw IllegalArgumentException("count < 0") }

    fun countDown() {
        gate.locked {
            if (left > 0 && --left == 0) gate.signalAll()
        }
    }

    fun getCount(): Long = gate.locked { left.toLong() }
    val count: Long get() = getCount()

    fun await() {
        gate.locked { while (left > 0) gate.await() }
    }

    /** False when the time ran out first. */
    fun await(timeout: Long, unit: TimeUnit): Boolean = gate.locked {
        val end = nowNanos() + unit.toNanos(timeout)
        while (left > 0) {
            val remaining = end - nowNanos()
            if (remaining <= 0) return@locked false
            gate.awaitNanos(remaining)
        }
        true
    }
}
