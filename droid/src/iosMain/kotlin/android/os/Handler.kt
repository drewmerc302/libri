package android.os

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSLock
import platform.Foundation.NSThread
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_queue_t
import platform.darwin.dispatch_time

/**
 * A message queue on a dispatch queue: the main looper is the UIKit main queue, a HandlerThread's is a serial queue of
 * its own. Handlers post to it with `dispatch_async` / `dispatch_after`; each post is a record the handler can cancel
 * (the dispatched block checks it before it runs).
 */
class Looper internal constructor(internal val queue: dispatch_queue_t, private val main: Boolean) {
    /** True on the UIKit main thread for the main looper; a HandlerThread's queue has no thread of its own to ask. */
    fun isCurrentThread(): Boolean = main && NSThread.isMainThread
    val isMain: Boolean get() = main
    fun quit() {}
    fun quitSafely() {}

    companion object {
        private val mainLooper: Looper by lazy { Looper(dispatch_get_main_queue(), true) }

        fun getMainLooper(): Looper = mainLooper

        /** The looper of the calling thread: the main one on the UIKit main thread, else none. */
        fun myLooper(): Looper? = if (NSThread.isMainThread) mainLooper else null
        fun prepare() {}
        fun prepareMainLooper() {}
        fun loop() {}
    }
}

/** A thread with a looper of its own: a serial dispatch queue. */
open class HandlerThread(private val name: String) {
    private var looperValue: Looper? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        looperValue = Looper(dispatch_queue_create("droid.$name", null), false)
        onLooperPrepared()
    }

    protected open fun onLooperPrepared() {}
    fun getLooper(): Looper? = looperValue
    val looper: Looper get() = looperValue ?: throw IllegalStateException("The thread is not started")
    fun quit(): Boolean = true
    fun quitSafely(): Boolean = true
    fun getName(): String = name
}

open class Handler {
    fun interface Callback {
        fun handleMessage(msg: Message): Boolean
    }

    private val looper: Looper
    private val callback: Callback?
    private val lock = NSLock()
    private val pending = ArrayList<Post>()

    private class Post(val action: Runnable?, val message: Message?, val token: Any?, val at: Long) {
        var cancelled = false
    }

    constructor() : this(Looper.myLooper() ?: Looper.getMainLooper())
    constructor(looper: Looper) { this.looper = looper; this.callback = null }
    constructor(looper: Looper, callback: Callback?) { this.looper = looper; this.callback = callback }
    constructor(callback: Callback?) { this.looper = Looper.myLooper() ?: Looper.getMainLooper(); this.callback = callback }

    fun getLooper(): Looper = looper
    open fun handleMessage(msg: Message) {}
    open fun dispatchMessage(msg: Message) {
        val r = msg.callback
        if (r != null) { r.run(); return }
        if (callback != null && callback.handleMessage(msg)) return
        handleMessage(msg)
    }

    fun post(r: Runnable): Boolean = postAtTime(r, null, SystemClock.uptimeMillis())
    fun postDelayed(r: Runnable, delayMillis: Long): Boolean = postAtTime(r, null, SystemClock.uptimeMillis() + maxOf(0L, delayMillis))
    fun postDelayed(r: Runnable, token: Any?, delayMillis: Long): Boolean = postAtTime(r, token, SystemClock.uptimeMillis() + maxOf(0L, delayMillis))
    fun postAtTime(r: Runnable, uptimeMillis: Long): Boolean = postAtTime(r, null, uptimeMillis)
    fun postAtFrontOfQueue(r: Runnable): Boolean = postAtTime(r, null, 0L)

    fun postAtTime(r: Runnable, token: Any?, uptimeMillis: Long): Boolean = enqueue(Post(r, null, token, uptimeMillis))

    fun obtainMessage(): Message = Message.obtain(this)
    fun obtainMessage(what: Int): Message = Message.obtain(this).also { it.what = what }
    fun obtainMessage(what: Int, obj: Any?): Message = Message.obtain(this).also { it.what = what; it.obj = obj }
    fun obtainMessage(what: Int, arg1: Int, arg2: Int): Message = Message.obtain(this).also { it.what = what; it.arg1 = arg1; it.arg2 = arg2 }

    fun sendMessage(msg: Message): Boolean = sendMessageAtTime(msg, SystemClock.uptimeMillis())
    fun sendEmptyMessage(what: Int): Boolean = sendMessage(obtainMessage(what))
    fun sendMessageDelayed(msg: Message, delayMillis: Long): Boolean = sendMessageAtTime(msg, SystemClock.uptimeMillis() + maxOf(0L, delayMillis))
    fun sendEmptyMessageDelayed(what: Int, delayMillis: Long): Boolean = sendMessageDelayed(obtainMessage(what), delayMillis)
    fun sendMessageAtTime(msg: Message, uptimeMillis: Long): Boolean { msg.target = this; return enqueue(Post(null, msg, msg.obj, uptimeMillis)) }

    fun hasCallbacks(r: Runnable): Boolean = locked { pending.any { !it.cancelled && it.action === r } }
    fun hasMessages(what: Int): Boolean = locked { pending.any { !it.cancelled && it.message?.what == what } }

    fun removeCallbacks(r: Runnable) { cancel { it.action === r } }
    fun removeCallbacks(r: Runnable, token: Any?) { cancel { it.action === r && (token == null || it.token === token) } }
    fun removeMessages(what: Int) { cancel { it.message?.what == what } }

    /** With a null token, every callback and message of this handler; else those posted with that token. */
    fun removeCallbacksAndMessages(token: Any?) { cancel { token == null || it.token === token } }

    private inline fun <T> locked(block: () -> T): T { lock.lock(); try { return block() } finally { lock.unlock() } }

    private inline fun cancel(match: (Post) -> Boolean) = locked {
        val it = pending.iterator()
        while (it.hasNext()) { val p = it.next(); if (match(p)) { p.cancelled = true; it.remove() } }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun enqueue(post: Post): Boolean {
        locked { pending.add(post) }
        val run: () -> Unit = {
            val go = locked { if (post.cancelled) false else { pending.remove(post); true } }
            if (go) {
                if (post.action != null) post.action.run() else post.message?.let { dispatchMessage(it) }
            }
        }
        val delayMs = post.at - SystemClock.uptimeMillis()
        if (post.at == 0L || delayMs <= 0L) {
            dispatch_async(looper.queue, run)
        } else {
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMs * 1_000_000L), looper.queue, run)
        }
        return true
    }
}

class Message private constructor() {
    var what = 0
    var arg1 = 0
    var arg2 = 0
    var obj: Any? = null
    internal var callback: Runnable? = null
    internal var target: Handler? = null

    fun getTarget(): Handler? = target
    fun sendToTarget() { target?.sendMessage(this) }
    fun recycle() {}

    companion object {
        fun obtain(): Message = Message()
        fun obtain(h: Handler?): Message = Message().also { it.target = h }
        fun obtain(h: Handler?, what: Int): Message = obtain(h).also { it.what = what }
        fun obtain(h: Handler?, callback: Runnable): Message = obtain(h).also { it.callback = callback }
    }
}
