package libri.core.dict

import libri.core.port.*
import libri.engine.port.*

/*
 * A word is looked up in its own (the book's) language, in the Wiktionary of the language the definitions are wanted in.
 * Each Wiktionary names a language's section in its own language ("Français" on French Wiktionary), which the phone's
 * language names give. The table holds what the page reader needs for each Wiktionary checked against real pages; any
 * other language's definitions come from English Wiktionary.
 */

private class Wiki(
    /** The site's own name, as shown under a definition. */
    val name: String,
    val etymology: String,
    val pronunciation: String,
    val sensesAfter: String? = null,
    /** The headings that hold the senses, where synonyms and the like carry numbered lists too (Russian "Значение"). */
    val parts: List<String>? = null,
    /** Headings with numbered lists that are not senses (references, idioms). */
    val skip: List<String>? = null,
    /** Language names where the site's differ from the phone's: Chinese Wiktionary's traditional characters, Japanese "朝鮮語". */
    val names: Map<String, String>? = null,
    /** Before every language's name: Polish "język angielski". */
    val namePrefix: String = "",
    /** Polish: the senses follow this field in the language's own section. */
    val fieldSenses: String? = null,
    /** Greek: a foreign word's senses are a bulleted list under its part of speech. */
    val bullets: Boolean = false,
    /** Headings and labels compared in one script (Chinese: traditional folded to simplified). */
    val fold: ((String) -> String)? = null,
)

/** The traditional characters in Chinese Wiktionary's language names and labels, to simplified. */
private val SIMPLIFIED: Map<Char, Char> = mapOf(
    '漢' to '汉', '語' to '语', '鮮' to '鲜', '蘭' to '兰', '羅' to '罗', '亞' to '亚', '烏' to '乌', '臘' to '腊', '詞' to '词',
    '發' to '发', '參' to '参', '資' to '资',
)

private fun toSimplified(s: String): String = buildString(s.length) { for (c in s) append(SIMPLIFIED[c] ?: c) }

private val ENGLISH_WIKI = Wiki(name = "Wiktionary", etymology = "Etymology", pronunciation = "Pronunciation")

private val WIKIS: Map<String, Wiki> = linkedMapOf(
    "en" to ENGLISH_WIKI,
    "fr" to Wiki(name = "Wiktionnaire", etymology = "Étymologie", pronunciation = "Prononciation"),
    "es" to Wiki(name = "Wikcionario", etymology = "Etimología", pronunciation = "Pronunciación"),
    "it" to Wiki(name = "Wikizionario", etymology = "Etimologia", pronunciation = "Pronuncia"),
    "pt" to Wiki(name = "Wikcionário", etymology = "Etimologia", pronunciation = "Pronúncia"),
    "de" to Wiki(name = "Wiktionary", etymology = "Herkunft", pronunciation = "Aussprache", sensesAfter = "Bedeutungen"),
    "nl" to Wiki(name = "WikiWoordenboek", etymology = "Etymologie", pronunciation = "Uitspraak"),
    "ro" to Wiki(name = "Wikționar", etymology = "Etimologie", pronunciation = "Pronunție"),
    "zh" to Wiki(
        name = "維基詞典", etymology = "詞源", pronunciation = "發音", skip = listOf("参考资料"), fold = ::toSimplified,
        names = mapOf(
            "zh" to "漢語", "en" to "英語", "ja" to "日語", "ko" to "朝鮮語", "fr" to "法語", "de" to "德語", "es" to "西班牙語",
            "it" to "意大利語", "pt" to "葡萄牙語", "nl" to "荷蘭語", "ro" to "羅馬尼亞語", "ru" to "俄語", "uk" to "烏克蘭語",
            "pl" to "波蘭語", "cs" to "捷克語", "sv" to "瑞典語", "fi" to "芬蘭語", "el" to "希臘語", "tr" to "土耳其語",
        ),
    ),
    "ja" to Wiki(name = "ウィクショナリー", etymology = "語源", pronunciation = "発音", names = mapOf("ko" to "朝鮮語")),
    "ko" to Wiki(name = "위키낱말사전", etymology = "어원", pronunciation = "발음", skip = listOf("참고")),
    "ru" to Wiki(name = "Викисловарь", etymology = "Этимология", pronunciation = "Произношение", parts = listOf("Значение")),
    "uk" to Wiki(name = "Вікісловник", etymology = "Етимологія", pronunciation = "Вимова", parts = listOf("Значення")),
    "pl" to Wiki(name = "Wikisłownik", etymology = "etymologia", pronunciation = "wymowa", namePrefix = "język ", fieldSenses = "znaczenia"),
    "cs" to Wiki(name = "Wikislovník", etymology = "etymologie", pronunciation = "výslovnost", parts = listOf("význam")),
    "sv" to Wiki(name = "Wiktionary", etymology = "Etymologi", pronunciation = "Uttal"),
    "fi" to Wiki(name = "Wikisanakirja", etymology = "Etymologia", pronunciation = "Ääntäminen", skip = listOf("Idiomit", "Sananlaskut")),
    // Greek headings carry the code ("Αγγλικά (en)"), and Greek itself is "Νέα ελληνικά".
    "el" to Wiki(
        name = "Βικιλεξικό", etymology = "Ετυμολογία", pronunciation = "Προφορά", names = mapOf("el" to "Νέα ελληνικά"), bullets = true,
        parts = listOf(
            "Ουσιαστικό", "Κύριο όνομα", "Ρήμα", "Επίθετο", "Επίρρημα", "Αντωνυμία", "Πρόθεση", "Σύνδεσμος", "Επιφώνημα", "Μετοχή",
            "Αριθμητικό", "Άρθρο", "Μόριο", "Έκφραση", "Φράση",
        ),
    ),
    "tr" to Wiki(name = "Vikisözlük", etymology = "Köken", pronunciation = "Söyleniş", skip = listOf("Kaynakça")),
)

/** The languages definitions can be had in: English first, the rest by their English names. */
val DEFINITION_LANGUAGES: List<String> = run {
    val names = Collator.getInstance()
    listOf("en") + WIKIS.keys.filter { it != "en" }.sortedWith { a, b -> names.compare(languageName(a, "en"), languageName(b, "en")) }
}

private val BASE_LANGUAGE = Regex("^([a-z]{2,3})(?:[-_]|$)", RegexOption.IGNORE_CASE)

/** "fr-CA" → "fr"; "" for nothing usable. */
fun baseLanguage(tag: String?): String = BASE_LANGUAGE.find((tag ?: "").trim())?.groupValues?.get(1)?.lowercase() ?: ""

/** A language's name in another language, capitalized as a heading ("français" → "Français"); an unknown code as is. */
fun languageName(code: String, inLanguage: String): String {
    val inLocale = Locale.forLanguageTag(inLanguage)
    val name = Locale.forLanguageTag(code).getDisplayLanguage(inLocale).ifEmpty { code }
    if (name.isEmpty()) return name
    return name.substring(0, 1).uppercase(inLocale) + name.substring(1)
}

fun wikiOrigin(wiki: String): String = "https://$wiki.wiktionary.org"

/** "Wiktionnaire (CC BY-SA)". */
fun wikiName(wiki: String): String = "${(WIKIS[wiki] ?: ENGLISH_WIKI).name} (CC BY-SA)"

/** How to read the words of `language` on `wiki`'s pages (both by their codes). */
fun pageLanguage(wiki: String, language: String): PageLanguage {
    if (wiki == "ro" && language == "ro") return ROMANIAN
    if (wiki == "en") return ENGLISH.copy(heading = languageName(language, wiki))
    val w = WIKIS[wiki] ?: ENGLISH_WIKI
    return PageLanguage(
        heading = w.names?.get(language) ?: (w.namePrefix + languageName(language, wiki)),
        etymology = w.etymology,
        pronunciation = w.pronunciation,
        parts = w.parts?.toSet(),
        originLabel = w.etymology,
        pronunciationLabel = w.pronunciation,
        sensesAfter = w.sensesAfter,
        skip = w.skip?.toSet(),
        fieldSenses = w.fieldSenses,
        bullets = w.bullets,
        fold = w.fold,
    )
}

/** The Wiktionary to ask, by the setting ("auto": the book's language); English for one without a readable Wiktionary. */
fun definitionsWiki(setting: String, bookLanguage: String): String {
    val book = baseLanguage(bookLanguage).ifEmpty { "en" }
    val wanted = if (setting == "auto") book else baseLanguage(setting)
    return if (wanted in WIKIS) wanted else "en"
}
