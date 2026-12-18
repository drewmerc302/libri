package libri.app.platform

import android.content.Context
import android.os.Handler
import android.os.Looper
import libri.ios.BridgeCallback
import libri.ios.TranslationBridges

/**
 * Translation on the phone with Apple's Translation framework, through the bridge the Swift side registers (see
 * libri.ios.TranslationBridge): the language of some words, a translation between two languages whose files are on the phone,
 * those files downloaded. Nothing translated leaves the phone. Every answer arrives on the main thread.
 */
class Translation(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())

    private fun bridge() = TranslationBridges.current

    /** The languages the system translates, as BCP 47 codes. */
    fun languages(): List<String> = oneEach(bridge()?.languages() ?: throw IllegalStateException("Translation is not available"))

    companion object {
        /**
         * Apple lists regional and script variants (en, en-GB, en-AU; zh-Hans, zh-Hant) where Android's list has one entry per
         * language, and the menu names them all alike. One code per language: the bare one when there is one, else the first.
         */
        internal fun oneEach(codes: List<String>): List<String> {
            val first = LinkedHashMap<String, String>()
            for (c in codes) {
                val base = c.substringBefore('-').substringBefore('_')
                val kept = first[base]
                if (kept == null || (c == base && kept != base)) first[base] = c
            }
            return first.values.toList()
        }
    }

    private fun ask(bad: (String) -> Unit, call: (libri.ios.TranslationBridge, BridgeCallback) -> Unit, good: (List<String>) -> Unit) {
        val b = bridge()
        if (b == null) { main.post { bad("Translation is not available") }; return }
        call(b, object : BridgeCallback {
            override fun done(values: List<String>) { main.post { good(values) } }
            override fun failed(message: String) { main.post { bad(message) } }
        })
    }

    /** The most likely language of `text` and how sure it is (0–1); "und" when none. */
    fun detect(text: String, done: (language: String, confidence: Float) -> Unit, failed: (String) -> Unit) {
        ask(failed, { b, c -> b.detect(text, c) }) { v -> done(v.getOrNull(0) ?: "und", v.getOrNull(1)?.toFloatOrNull() ?: 0f) }
    }

    /** The languages whose files are on the phone (English always is). */
    fun downloaded(done: (List<String>) -> Unit, failed: (String) -> Unit) {
        ask(failed, { b, c -> b.downloaded(c) }, done)
    }

    /** Downloads a language's file: the system shows its own sheet. */
    fun download(language: String, done: () -> Unit, failed: (String) -> Unit) {
        ask(failed, { b, c -> b.download(language, c) }) { done() }
    }

    /** Deletes a language's file. Apple has no call for it, so this says so (the reader deletes it in Settings). */
    fun remove(language: String, done: () -> Unit, failed: (String) -> Unit) {
        ask(failed, { b, c -> b.remove(language, c) }) { done() }
    }

    /** Translates `text` from one language to another; both files must be on the phone. */
    fun translate(text: String, from: String, to: String, done: (String) -> Unit, failed: (String) -> Unit) {
        ask(failed, { b, c -> b.translate(text, from, to, c) }) { v -> done(v.firstOrNull() ?: "") }
    }

    /** iOS has no app that takes words to translate (no intent for it). */
    fun hasTranslatorApp(): Boolean = false

    fun openTranslatorApp(text: String): Boolean = false

    /** Nothing is held open here: the Swift side keeps its sessions. */
    fun close() {}
}
