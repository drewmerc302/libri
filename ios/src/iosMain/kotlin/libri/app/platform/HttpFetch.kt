@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.platform

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import libri.core.Updates
import libri.core.dict.FetchLike
import libri.core.dict.FetchResult
import libri.core.port.InterruptedIOException
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableData
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.setHTTPMethod
import platform.Foundation.setHTTPShouldHandleCookies
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.appendData
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setValue
import platform.Foundation.NSOperationQueue
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import platform.darwin.DISPATCH_TIME_NOW
import java.io.IOException

/**
 * Libri's only network: a plain GET to look up a selected word (while that setting is on), and to ask GitHub for the
 * newest release ([libri.core.Updates.LATEST], no other address there) when the reader taps Check for updates. No
 * cookies, no referrer; a User-Agent naming Libri, as Wikimedia asks of API clients. Every status comes back with its
 * body; an unreachable site throws IOException, a timeout InterruptedIOException. Blocks: off the main thread.
 * NSURLSession runs the request; this thread waits on a semaphore for it.
 */
object HttpFetch : FetchLike {
    private val allowed = Regex("^https://([a-z-]+\\.)?(wiktionary\\.org|dexonline\\.ro)/")

    /**
     * Redirects are followed here, each address through the same check, never by the session itself: it would follow
     * one to any host.
     */
    override fun get(url: String, headers: Map<String, String>, timeoutMs: Long): FetchResult {
        var address = url
        repeat(MOST_REDIRECTS + 1) {
            if (address != Updates.LATEST && !allowed.containsMatchIn(address)) throw IOException("Libri only asks the dictionaries and its releases.")
            val reply = once(address, headers, timeoutMs)
            val to = reply.location
            if (reply.status in 300..399 && to != null) {
                address = resolve(address, to)
                return@repeat
            }
            return FetchResult(reply.status, reply.body)
        }
        throw IOException("Too many redirects.")
    }

    private class Reply(val status: Int, val body: String, val location: String?)

    private fun resolve(base: String, to: String): String {
        val b = NSURL.URLWithString(base)
        return NSURL.URLWithString(to, relativeToURL = b)?.absoluteURL?.absoluteString ?: throw IOException("Bad redirect.")
    }

    /** One request, no redirects, its answer read to MOST_BYTES at most. */
    private fun once(address: String, headers: Map<String, String>, timeoutMs: Long): Reply {
        val url = NSURL.URLWithString(address) ?: throw IOException("Bad address.")
        val request = NSMutableURLRequest.requestWithURL(url)
        request.setHTTPMethod("GET")
        request.setTimeoutInterval(timeoutMs / 1000.0)
        request.setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
        request.setHTTPShouldHandleCookies(false)
        request.setValue("Libri (an ebook reader for iOS)", forHTTPHeaderField = "User-Agent")
        for ((k, v) in headers) request.setValue(v, forHTTPHeaderField = k)

        val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration()
        configuration.HTTPShouldSetCookies = false
        configuration.HTTPCookieStorage = null
        configuration.URLCache = null
        configuration.timeoutIntervalForRequest = timeoutMs / 1000.0
        // Per-read idle timeout as on Android; the resource timeout is only a generous cap on the whole transfer.
        val capMs = maxOf(timeoutMs * 10, 120_000L)
        configuration.timeoutIntervalForResource = capMs / 1000.0
        val job = Job()
        val session = NSURLSession.sessionWithConfiguration(configuration, job, NSOperationQueue())
        val task = session.dataTaskWithRequest(request)
        task.resume()
        // The session's own timeouts end the task; this wait is only the backstop against one that never reports.
        val waited = dispatch_semaphore_wait(job.done, dispatch_time(DISPATCH_TIME_NOW, (capMs + 5_000) * 1_000_000L))
        if (waited != 0L) task.cancel()
        session.finishTasksAndInvalidate()
        if (waited != 0L) throw InterruptedIOException("No answer in ${capMs} ms.")
        val failure = job.error
        if (failure != null) {
            if (failure.code == NSURLErrorTimedOut) throw InterruptedIOException(failure.localizedDescription)
            throw IOException(failure.localizedDescription)
        }
        if (job.tooLarge) throw IOException("The answer is too large.")
        val bytes = job.body.toByteArray()
        return Reply(job.status, bytes.decodeToString(), job.location)
    }

    /** One request's state and its session delegate: refuses redirects, counts the body, and signals when it ends. */
    private class Job : NSObject(), NSURLSessionDataDelegateProtocol {
        val done = dispatch_semaphore_create(0)
        val body = NSMutableData()
        var status = 0
        var location: String? = null
        var error: NSError? = null
        var tooLarge = false

        override fun URLSession(
            session: NSURLSession,
            task: NSURLSessionTask,
            willPerformHTTPRedirection: NSHTTPURLResponse,
            newRequest: NSURLRequest,
            completionHandler: (NSURLRequest?) -> Unit,
        ) {
            completionHandler(null)
        }

        override fun URLSession(
            session: NSURLSession,
            dataTask: NSURLSessionDataTask,
            didReceiveResponse: NSURLResponse,
            completionHandler: (NSURLSessionResponseDisposition) -> Unit,
        ) {
            val http = didReceiveResponse as? NSHTTPURLResponse
            if (http != null) {
                status = http.statusCode.toInt()
                location = http.allHeaderFields["Location"] as? String ?: http.allHeaderFields["location"] as? String
            }
            completionHandler(NSURLSessionResponseAllow)
        }

        override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
            // At most MOST_BYTES, so a huge reply cannot fill the memory; a dictionary's page is far under it.
            if (body.length.toLong() + didReceiveData.length.toLong() > MOST_BYTES) {
                tooLarge = true
                dataTask.cancel()
                return
            }
            body.appendData(didReceiveData)
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            if (!tooLarge) error = didCompleteWithError
            dispatch_semaphore_signal(done)
        }
    }

    private fun NSData.toByteArray(): ByteArray {
        val n = length.toInt()
        if (n == 0) return ByteArray(0)
        val out = ByteArray(n)
        out.usePinned { platform.posix.memcpy(it.addressOf(0), bytes, n.convert()) }
        return out
    }

    private const val MOST_REDIRECTS = 5

    /** The largest reply read: a Wiktionary page of a long entry is some hundreds of KB. */
    private const val MOST_BYTES = 8 * 1024 * 1024
}
