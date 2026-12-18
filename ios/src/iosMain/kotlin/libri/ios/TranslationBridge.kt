package libri.ios

/**
 * What the Swift side of the app answers for Translation (the work of libri.app.platform.Translation): Apple's Translation
 * framework is Swift-only (its session comes from SwiftUI or an async initializer), so Swift implements this and registers it
 * at startup ([registerTranslationBridge]). Every answer goes through a [BridgeCallback], on any thread.
 */
interface BridgeCallback {
    /** The answer: language lists for [TranslationBridge.downloaded], a language and its confidence in text for detect, the translation for translate, empty for the rest. */
    fun done(values: List<String>)

    fun failed(message: String)
}

interface TranslationBridge {
    /** The languages the system translates, as BCP 47 codes ("en", "zh-Hans"). */
    fun languages(): List<String>

    /** The most likely language of `text` and how sure it is: done([code, confidence from 0 to 1 as text]); "und" when none. */
    fun detect(text: String, callback: BridgeCallback)

    /** The languages whose translation to English is on the device (English always is). */
    fun downloaded(callback: BridgeCallback)

    /** Asks the system to download a language; the system shows its own sheet. */
    fun download(language: String, callback: BridgeCallback)

    /** Apple gives no way to delete a language: always failed, with words that send the reader to Settings. */
    fun remove(language: String, callback: BridgeCallback)

    /** done([the translation]); both languages must be on the device. */
    fun translate(text: String, from: String, to: String, callback: BridgeCallback)
}

/** The bridge Swift registered, or null before it has (a build without it, a test). */
object TranslationBridges {
    var current: TranslationBridge? = null
}

fun registerTranslationBridge(bridge: TranslationBridge) {
    TranslationBridges.current = bridge
}
