package libri.core.dict

import libri.core.util.jsTrim
import libri.core.port.*
import libri.engine.port.*

/* Translating a selection: its language, the target, the missing language files. ML Kit does the translating. */

/** The languages ML Kit translates, by name. */
private val LANGUAGE_NAMES: Map<String, String> = mapOf(
    "af" to "Afrikaans", "ar" to "Arabic", "be" to "Belarusian", "bg" to "Bulgarian", "bn" to "Bengali", "ca" to "Catalan",
    "cs" to "Czech", "cy" to "Welsh", "da" to "Danish", "de" to "German", "el" to "Greek", "en" to "English",
    "eo" to "Esperanto", "es" to "Spanish", "et" to "Estonian", "fa" to "Persian", "fi" to "Finnish", "fr" to "French",
    "ga" to "Irish", "gl" to "Galician", "gu" to "Gujarati", "he" to "Hebrew", "hi" to "Hindi", "hr" to "Croatian",
    "ht" to "Haitian Creole", "hu" to "Hungarian", "id" to "Indonesian", "is" to "Icelandic", "it" to "Italian",
    "ja" to "Japanese", "ka" to "Georgian", "kn" to "Kannada", "ko" to "Korean", "lt" to "Lithuanian", "lv" to "Latvian",
    "mk" to "Macedonian", "mr" to "Marathi", "ms" to "Malay", "mt" to "Maltese", "nl" to "Dutch", "no" to "Norwegian",
    "pl" to "Polish", "pt" to "Portuguese", "ro" to "Romanian", "ru" to "Russian", "sk" to "Slovak", "sl" to "Slovenian",
    "sq" to "Albanian", "sv" to "Swedish", "sw" to "Swahili", "ta" to "Tamil", "te" to "Telugu", "th" to "Thai",
    "tl" to "Tagalog", "tr" to "Turkish", "uk" to "Ukrainian", "ur" to "Urdu", "vi" to "Vietnamese", "zh" to "Chinese",
)

/** A language's name in English, by its ML Kit code; one not in the table is named by `fallback`. */
fun translationLanguageName(code: String, fallback: (String) -> String): String = LANGUAGE_NAMES[code] ?: fallback(code)

/** A selection longer than this is not translated. */
const val TRANSLATE_MAX = 1000
private const val DETECT_CONFIDENT = 0.5
/** English is inside ML Kit: never downloaded, never deleted. */
const val BUILT_IN_LANGUAGE = "en"

private val TAG_PARTS = Regex("[-_]")

/** A language's ML Kit code from a BCP 47 tag ("pt-BR" is "pt", "iw" is "he"), or "" when ML Kit has none. */
fun translationCode(tag: String, languages: List<String>): String {
    val base = jsTrim(tag).lowercase().split(TAG_PARTS)[0]
    val code = when (base) {
        "iw" -> "he"
        "in" -> "id"
        "nb", "nn" -> "no"
        "fil" -> "tl"
        else -> base
    }
    return if (code in languages) code else ""
}

/** The language-id's answer: a language code, and how sure it is (0 to 1). */
class DetectedLanguage(val language: String, val confidence: Double)

/** The language to translate from: the detected one when sure, else the book's, else the one given before; null: ask. */
fun sourceLanguage(detected: DetectedLanguage?, bookLanguage: String, remembered: String?, languages: List<String>): String? {
    if (detected != null && detected.language.isNotEmpty() && detected.confidence >= DETECT_CONFIDENT && detected.language in languages) return detected.language
    val fromBook = translationCode(bookLanguage, languages)
    if (fromBook.isNotEmpty()) return fromBook
    return if (!remembered.isNullOrEmpty() && remembered in languages) remembered else null
}

/** The languages whose files must come before `from` can be put into `to`, in that order. */
fun missingLanguages(from: String, to: String, downloaded: List<String>): List<String> =
    LinkedHashSet(listOf(from, to)).filter { it != BUILT_IN_LANGUAGE && it !in downloaded }

/** The languages as offered in a list: the phone's own first, then by their names. */
fun languageChoices(languages: List<String>, phoneTag: String, nameOf: (String) -> String): List<String> {
    val phone = translationCode(phoneTag, languages)
    val names = Collator.getInstance(Locale.ENGLISH)
    val byName = languages.sortedWith { a, b -> names.compare(nameOf(a), nameOf(b)) }
    return if (phone.isNotEmpty()) listOf(phone) + byName.filter { it != phone } else byName
}
