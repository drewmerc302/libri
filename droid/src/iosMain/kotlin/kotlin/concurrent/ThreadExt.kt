package kotlin.concurrent

/** kotlin.concurrent.thread of the JVM, on droid's Thread. */
fun thread(start: Boolean = true, isDaemon: Boolean = false, name: String? = null, priority: Int = -1, block: () -> Unit): Thread {
    val made = Thread(Runnable { block() })
    if (isDaemon) made.isDaemon = true
    if (priority > 0) made.priority = priority
    if (name != null) made.name = name
    if (start) made.start()
    return made
}
