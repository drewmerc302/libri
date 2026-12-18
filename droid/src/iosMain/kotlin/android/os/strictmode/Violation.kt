package android.os.strictmode

/** What a StrictMode listener is told of (droid never watches, so none is made). */
abstract class Violation internal constructor(message: String?) : Throwable(message)
