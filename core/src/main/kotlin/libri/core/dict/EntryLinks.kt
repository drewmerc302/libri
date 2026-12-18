package libri.core.dict

import libri.core.port.*
import libri.engine.port.*

/**
 * The word an entry's link leads to, so a tap looks it up: "/wiki/gemstone#English" or "./river" give the page name,
 * underscores as spaces. Null for another namespace ("/wiki/Appendix:Glossary"), another site, or a name too long.
 */
fun entryLinkWord(href: String): String? {
    val path = when {
        href.startsWith("/wiki/") -> href.substring(6)
        href.startsWith("./") -> href.substring(2)
        else -> return null
    }
    val page = path.substringBefore('#').substringBefore('?')
    if (page.isEmpty()) return null
    val word = percentDecoded(page)?.replace('_', ' ')?.trim() ?: return null
    if (word.isEmpty() || ':' in word || '/' in word || word.length > MOST_LETTERS) return null
    return word
}

/**
 * The word an entry is a form of ("fabrics": plural of fabric), from the form-of-definition-link in its first meaning;
 * null when it is no form. Used for the pronunciation a form's own page lacks.
 */
fun formBase(markup: String): String? {
    val all = Html.parse(markup).descendants()
    val sense = all.firstOrNull { it.tag == "li" && it.parent?.tag == "ol" } ?: all.firstOrNull { it.tag == "dd" } ?: return null
    // The meaning's own words: not its examples or the meanings under it.
    val own = sense.copy()
    for (extra in own.descendants().filter { it.tag in setOf("ul", "ol", "dl") }) extra.remove()
    val base = own.descendants().firstOrNull { it.hasClass("form-of-definition-link") } ?: return null
    return base.descendants().filter { it.tag == "a" }.firstNotNullOfOrNull { a -> a.attribute("href")?.let { entryLinkWord(it) } }
}

/** A page name with its %XX escapes read as UTF-8; null when an escape is broken. */
private fun percentDecoded(s: String): String? {
    if ('%' !in s) return s
    val bytes = ByteArrayOutputStream()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%') {
            if (i + 2 >= s.length) return null
            val v = s.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
            bytes.write(v)
            i += 3
        } else {
            bytes.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}

/** The dictionary looks up 60 letters at most. */
private const val MOST_LETTERS = 60
