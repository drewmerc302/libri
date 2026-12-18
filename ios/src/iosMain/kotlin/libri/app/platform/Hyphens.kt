@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.platform

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import libri.engine.port.synchronized
import libri.engine.text.Hyphenator
import libri.engine.util.IntList
import platform.CoreFoundation.CFRangeMake
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCharacters
import platform.CoreFoundation.CFStringGetHyphenationLocationBeforeIndex
import platform.CoreFoundation.CFStringIsHyphenationAvailableForLocale
import platform.CoreFoundation.kCFNotFound
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

/**
 * Hyphenation from the system's own patterns (Core Foundation), with none shipped: the word's break points are asked
 * from its end, each next one before the last found. A language the system has no patterns for gives no points. Cached
 * per word and language. Called from several layout threads: the caches are shared under one monitor, the Core
 * Foundation calls themselves run outside it.
 */
class Hyphens : Hyphenator {
    private val lock = Any()
    private val cache = HashMap<String, IntArray>()

    /** A language's locale, or null when the system has no hyphenation for it. Created once, kept for the life of the app. */
    private val locales = HashMap<String, COpaquePointer?>()

    override fun points(text: CharArray, start: Int, end: Int, language: String, into: IntList) {
        if (end - start < 2) return
        val word = text.concatToString(start, end)
        val key = "$language|$word"
        val known = synchronized(lock) { cache[key] }
        val found = known ?: find(word, language).also { found ->
            synchronized(lock) {
                // Held to a size, or it would keep every word of every book read for the life of the app. Past it, it starts again.
                if (cache.size > MOST_WORDS) cache.clear()
                cache[key] = found
            }
        }
        for (p in found) into.add(p)
    }

    private fun localeFor(language: String): COpaquePointer? = synchronized(lock) {
        if (locales.containsKey(language)) return@synchronized locales[language]
        val ns = if (language.isEmpty()) NSLocale.currentLocale else NSLocale(localeIdentifier = language)
        val cf = CFBridgingRetain(ns)
        val usable = if (cf != null && CFStringIsHyphenationAvailableForLocale(cf.reinterpret())) cf else null
        if (usable == null && cf != null) CFRelease(cf)
        locales[language] = usable
        usable
    }

    private fun find(word: String, language: String): IntArray {
        val locale = localeFor(language) ?: return NONE
        val chars = UShortArray(word.length) { word[it].code.toUShort() }
        val n = chars.size
        val string = chars.usePinned { CFStringCreateWithCharacters(null, it.addressOf(0), n.toLong()) } ?: return NONE
        try {
            // From the end: the last point before n, then the last before that, until none; reversed, they rise.
            val points = ArrayList<Int>()
            var before = n.toLong()
            while (before > 1) {
                val at = CFStringGetHyphenationLocationBeforeIndex(string, before, CFRangeMake(0, n.toLong()), 0u, locale.reinterpret(), null)
                if (at == kCFNotFound || at <= 0 || at >= before) break
                points.add(at.toInt())
                before = at
            }
            return IntArray(points.size) { points[points.size - 1 - it] }
        } finally {
            CFRelease(string)
        }
    }

    private companion object {
        val NONE = IntArray(0)

        /** The words whose breaks are kept, some hundreds of chapters' long words. */
        const val MOST_WORDS = 50_000
    }
}
