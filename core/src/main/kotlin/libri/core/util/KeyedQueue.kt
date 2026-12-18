package libri.core.util

import libri.core.port.*
import libri.engine.port.*

/**
 * One change at a time per key, so two read-change-write updates of a record cannot undo each other. Calls block: a
 * change runs on the calling thread, after earlier ones under its key (a fair lock); other keys run alongside.
 */
class KeyedQueue internal constructor() {
    private class Tail {
        val lock = ReentrantLock(true)
        /** Changes running or waiting under its key; the key is dropped at zero. */
        var users = 0
    }

    private val tails = HashMap<String, Tail>()

    operator fun <T> invoke(key: String, run: () -> T): T {
        val tail = synchronized(tails) { tails.getOrPut(key) { Tail() }.also { it.users++ } }
        tail.lock.lock()
        try {
            return run()
        } finally {
            tail.lock.unlock()
            synchronized(tails) { if (--tail.users == 0) tails.remove(key) }
        }
    }
}

fun keyedQueue(): KeyedQueue = KeyedQueue()
