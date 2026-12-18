package libri.core.sync

import libri.core.port.*
import libri.engine.port.*
import libri.engine.xml.Dom
import libri.engine.xml.Name

/**
 * What a narrator does not read at a book's start, its front matter (TRIAL-guesses.md; the reference's phone_search.py
 * front_of and real.py front_chars). Spine files are front matter from the first while their own types ([ownTypes]) or
 * the guide's or landmarks' types for them ([marks]) are one of [FRONT] and none of [BODY], or while they are shorter
 * than [SHORT] of the median file. The last file never is.
 */
object SyncFront {
    /** One spine file that holds text, in reading order: its characters (each sentence's length and one) and its types. */
    class File(val chars: Int, val own: Set<String>, val marks: Set<String>)

    val FRONT = setOf(
        "cover", "titlepage", "title-page", "halftitlepage", "copyright-page", "copyright", "toc", "dedication", "frontmatter",
        "backmatter", "colophon", "imprint", "loi", "lot", "landmarks", "acknowledgments", "acknowledgements", "other-credits",
        "contributors", "errata", "seriespage", "adcard",
    )
    val BODY = setOf("chapter", "prologue", "epilogue", "part", "bodymatter", "volume", "division")
    const val SHORT = 0.25

    fun chars(files: List<File>): Double {
        if (files.isEmpty()) return 0.0
        val median = files.map { it.chars }.sorted()[files.size / 2]
        fun matter(f: File): Boolean = ((f.own + f.marks).any { it in FRONT } && f.own.none { it in BODY }) || f.chars < SHORT * median
        var i = 0
        while (i < files.size - 1 && matter(files[i])) i++
        return files.take(i).sumOf { it.chars.toDouble() }
    }

    /** A file's own types: the epub:type words of its body and of every element that opens before its first text. */
    fun ownTypes(dom: Dom): Set<String> {
        val body = find(dom, 0)
        val out = HashSet<String>()
        if (body < 0) return out
        var stop = false
        fun walk(n: Int) {
            if (dom.isText(n)) {
                for (i in dom.a0[n] until dom.a1[n]) if (!dom.chars[i].isWhitespace()) { stop = true; return }
                return
            }
            dom.attrText(n, Name.EPUB_TYPE)?.let { t -> out += words(t) }
            var c = dom.first[n]
            while (c != 0 && !stop) { walk(c); c = dom.next[c] }
        }
        walk(body)
        return out
    }

    /** The types the guide's references and the nav's landmarks give each file, by path; none for a non-EPUB. */
    fun marks(resource: (String) -> ByteArray?): Map<String, Set<String>> {
        val container = resource("META-INF/container.xml")?.let { String(it, Charsets.UTF_8) } ?: return emptyMap()
        val opfPath = Regex("full-path=\"([^\"]+)\"").find(container)?.groupValues?.get(1) ?: return emptyMap()
        val opf = resource(opfPath)?.let { String(it, Charsets.UTF_8) } ?: return emptyMap()
        val base = opfPath.substringBeforeLast('/', "")
        val out = HashMap<String, MutableSet<String>>()
        fun mark(dir: String, href: String, types: String) {
            out.getOrPut(normal(if (dir.isEmpty()) unescape(href) else "$dir/${unescape(href)}")) { HashSet() } += words(types)
        }
        for (ref in Regex("<reference\\b[^>]*>").findAll(opf)) {
            val t = attr(ref.value, "type")
            val h = Regex("\\bhref=\"([^\"#]+)").find(ref.value)?.groupValues?.get(1)
            if (t != null && h != null) mark(base, h, t)
        }
        val nav = Regex("<item\\b[^>]*>").findAll(opf).map { it.value }.firstOrNull { attr(it, "properties")?.split(' ')?.contains("nav") == true }
        val navHref = nav?.let { attr(it, "href") } ?: return out
        val navPath = normal(if (base.isEmpty()) unescape(navHref) else "$base/${unescape(navHref)}")
        val html = resource(navPath)?.let { String(it, Charsets.UTF_8) } ?: return out
        val landmarks = Regex("<nav\\b[^>]*epub:type=\"landmarks\".*?</nav>", RegexOption.DOT_MATCHES_ALL).find(html)?.value ?: return out
        for (a in Regex("<a\\b[^>]*>").findAll(landmarks)) {
            val t = Regex("epub:type=\"([^\"]+)\"").find(a.value)?.groupValues?.get(1)
            val h = Regex("\\bhref=\"([^\"#]+)").find(a.value)?.groupValues?.get(1)
            if (t != null && h != null) mark(navPath.substringBeforeLast('/', ""), h, t)
        }
        return out
    }

    /** Resolves `.` and `..` steps. */
    private fun normal(path: String): String {
        val out = ArrayList<String>()
        for (part in path.split('/')) when (part) {
            "", "." -> {}
            ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
            else -> out += part
        }
        return out.joinToString("/")
    }

    private fun find(dom: Dom, n: Int): Int {
        if (dom.isElement(n) && dom.tag[n] == Name.BODY) return n
        var c = dom.first[n]
        while (c != 0) {
            val b = find(dom, c)
            if (b >= 0) return b
            c = dom.next[c]
        }
        return -1
    }

    private fun words(types: String): List<String> = types.lowercase().split(' ', '\t', '\n', '\r').filter { it.isNotEmpty() }

    private fun attr(tag: String, name: String): String? = Regex("\\b$name=\"([^\"]+)\"").find(tag)?.groupValues?.get(1)

    /** An href's %-escapes undone (a file name with a space); a `+` stays a `+`. */
    private fun unescape(href: String): String =
        try { URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") } catch (e: IllegalArgumentException) { href }
}
