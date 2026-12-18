package libri.engine.css

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.io.Limits
import libri.engine.util.Interner
import libri.engine.xml.Dom
import libri.engine.xml.Name

/** One step of a selector: `p.note#x[lang=en]:first-child`. Names are numbers from the book's interner. */
class Compound {
    @JvmField var tag = -1
    @JvmField var id = -1
    @JvmField var classes = NO_INTS
    @JvmField var attrs: Array<AttrTest>? = null
    @JvmField var firstChild = false
    @JvmField var lastChild = false
    @JvmField var firstOfType = false
    @JvmField var lastOfType = false
    /** `:link`: an element with an address (a link), not every element. */
    @JvmField var link = false
    /** `:not(x)`: each of these must not match. */
    @JvmField var not: Array<Compound>? = null
    /** `:nth-child(an+b)`: a and b, the element's place among its siblings counted from 1. */
    @JvmField var nth: IntArray? = null

    /** Set for what the engine never matches (`:hover`, `::before`, a pseudo-class it does not know). */
    @JvmField var never = false

    fun matches(dom: Dom, node: Int): Boolean {
        if (never) return false
        if (tag >= 0 && dom.tag[node] != tag) return false
        if (id >= 0 && dom.idOf[node] != id) return false
        for (c in classes) if (!dom.hasClass(node, c)) return false
        val tests = attrs
        if (tests != null) for (t in tests) if (!t.matches(dom, node)) return false
        if (firstChild && dom.prevElement(node) != 0) return false
        if (link && dom.attr(node, Name.HREF) < 0) return false
        not?.let { for (c in it) if (c.matches(dom, node)) return false }
        nth?.let { (a, b) -> if (!nthMatches(a, b, place(dom, node))) return false }
        if (firstOfType) { var p = dom.prevElement(node); while (p != 0) { if (dom.tag[p] == dom.tag[node]) return false; p = dom.prevElement(p) } }
        if (lastOfType) { var n = dom.next[node]; while (n != 0) { if (dom.isElement(n) && dom.tag[n] == dom.tag[node]) return false; n = dom.next[n] } }
        if (lastChild) {
            var n = dom.next[node]
            while (n != 0) {
                if (dom.isElement(n)) return false
                n = dom.next[n]
            }
        }
        return true
    }

    companion object {
        @JvmField val NO_INTS = IntArray(0)
        /** The element's place among its parent's elements, from 1. */
        private fun place(dom: Dom, node: Int): Int { var n = 1; var p = dom.prevElement(node); while (p != 0) { n++; p = dom.prevElement(p) }; return n }

        /** Whether place `n` is a*k + b for some k of 0 or more. */
        fun nthMatches(a: Int, b: Int, n: Int): Boolean = if (a == 0) n == b else (n - b) % a == 0 && (n - b) / a >= 0
    }
}

/** `[name]`, `[name=value]`, `[name~=word]`, `[name|=en]`, `[name^=a]`, `[name$=a]`, `[name*=a]`. */
class AttrTest(private val name: Int, private val op: Char, private val value: String) {
    fun matches(dom: Dom, node: Int): Boolean {
        val have = dom.attrText(node, name) ?: return false
        return when (op) {
            '=' -> have == value
            '~' -> have.split(' ', '\t', '\n').contains(value)
            '|' -> have == value || have.startsWith("$value-")
            '^' -> value.isNotEmpty() && have.startsWith(value)
            '$' -> value.isNotEmpty() && have.endsWith(value)
            '*' -> value.isNotEmpty() && have.contains(value)
            else -> true
        }
    }
}

/**
 * A selector, its subject first. `links[i]` says how part i hangs on part i + 1: descendant, child, next sibling or later
 * sibling. Matching walks from the element outward, so an element that fails its own step costs one comparison.
 */
class Selector(@JvmField val parts: Array<Compound>, @JvmField val links: ByteArray, @JvmField val specificity: Int) {
    fun matches(dom: Dom, node: Int): Boolean {
        dom.steps = 0
        return matchesFrom(dom, node, 0)
    }

    private fun matchesFrom(dom: Dom, node: Int, i: Int): Boolean {
        // A selector written to be tried every way gives up: no sheet of a real book comes near.
        if (++dom.steps > MOST_STEPS) return false
        if (!parts[i].matches(dom, node)) return false
        if (i + 1 == parts.size) return true
        when (links[i]) {
            CHILD -> {
                val p = dom.parent[node]
                return p != 0 && matchesFrom(dom, p, i + 1)
            }
            NEXT -> {
                val p = dom.prevElement(node)
                return p != 0 && matchesFrom(dom, p, i + 1)
            }
            LATER -> {
                var p = dom.prevElement(node)
                while (p != 0) {
                    if (matchesFrom(dom, p, i + 1)) return true
                    p = dom.prevElement(p)
                }
                return false
            }
            else -> {
                var p = dom.parent[node]
                while (p != 0) {
                    if (matchesFrom(dom, p, i + 1)) return true
                    p = dom.parent[p]
                }
                return false
            }
        }
    }

    companion object {
        const val DESCENDANT: Byte = 1
        const val CHILD: Byte = 2
        const val NEXT: Byte = 3
        const val LATER: Byte = 4

        /** An attribute's name as the book's tree holds it: CSS's namespaced `epub|type` is the tree's `epub:type`. */
        private fun attrName(raw: String): String {
            val n = raw.trim().lowercase()
            return when {
                n.startsWith("*|") -> n.substring(2)
                n.startsWith("|") -> n.substring(1)
                else -> n.replace('|', ':')
            }
        }

        /** `odd`, `even`, `3`, `2n+1`, `-n+3` as (a, b); null for what it is not. */
        private fun nthOf(text: String): IntArray? {
            val t = text.replace(" ", "").lowercase()
            if (t == "odd") return intArrayOf(2, 1)
            if (t == "even") return intArrayOf(2, 0)
            val at = t.indexOf('n')
            if (at < 0) return t.toIntOrNull()?.let { intArrayOf(0, it) }
            val a = when (val head = t.substring(0, at)) { "", "+" -> 1; "-" -> -1; else -> head.toIntOrNull() ?: return null }
            val tail = t.substring(at + 1)
            val b = if (tail.isEmpty()) 0 else tail.toIntOrNull() ?: return null
            return intArrayOf(a, b)
        }

        /** Parses one selector (no commas). Null when the engine cannot read it; its rule is then skipped for it. */
        fun parse(text: String, names: Interner): Selector? {
            val s = text.trim()
            val n = s.length
            val steps = ArrayList<Compound>()
            val combs = ArrayList<Byte>()
            var comb: Byte = 0
            var i = 0
            var ids = 0
            var classish = 0
            var tags = 0
            fun ident(): String {
                val from = i
                while (i < n && (s[i].isLetterOrDigit() || s[i] == '-' || s[i] == '_' || s[i] == '\\' || s[i].code >= 128)) i++
                return s.substring(from, i)
            }
            while (i < n) {
                var space = false
                while (i < n && s[i] <= ' ') { i++; space = true }
                if (i >= n) break
                when (s[i]) {
                    '>' -> { comb = CHILD; i++; continue }
                    '+' -> { comb = NEXT; i++; continue }
                    '~' -> { comb = LATER; i++; continue }
                }
                if (space && comb == 0.toByte() && steps.isNotEmpty()) comb = DESCENDANT
                val c = Compound()
                val start = i
                if (s[i] == '*') i++
                else if (s[i].isLetter()) { c.tag = names.intern(ident().lowercase()); tags++ }
                val classes = ArrayList<Int>()
                val attrs = ArrayList<AttrTest>()
                loop@ while (i < n) {
                    when (s[i]) {
                        '.' -> { i++; classes.add(names.intern(ident())); classish++ }
                        '#' -> { i++; c.id = names.intern(ident()); ids++ }
                        '[' -> {
                            val end = s.indexOf(']', i)
                            if (end < 0) return null
                            val inner = s.substring(i + 1, end)
                            i = end + 1
                            val eq = inner.indexOf('=')
                            if (eq < 0) attrs.add(AttrTest(names.intern(attrName(inner)), ' ', ""))
                            else {
                                var nameEnd = eq
                                var op = '='
                                if (eq > 0 && "~|^$*".indexOf(inner[eq - 1]) >= 0) { op = inner[eq - 1]; nameEnd = eq - 1 }
                                val value = inner.substring(eq + 1).trim().trim('"', '\'')
                                attrs.add(AttrTest(names.intern(attrName(inner.substring(0, nameEnd))), op, value))
                            }
                            classish++
                        }
                        ':' -> {
                            i++
                            if (i < n && s[i] == ':') { i++; c.never = true }
                            val name = ident().lowercase()
                            if (i < n && s[i] == '(') {
                                val end = s.indexOf(')', i)
                                if (end < 0) return null
                                val inner = s.substring(i + 1, end).trim()
                                i = end + 1
                                when (name) {
                                    // A simple selector inside; a list or a combinator inside is not read.
                                    "not" -> parse(inner, names)?.takeIf { it.parts.size == 1 }?.let { c.not = (c.not ?: emptyArray()) + it.parts[0] } ?: run { c.never = true }
                                    "nth-child" -> nthOf(inner)?.let { c.nth = it } ?: run { c.never = true }
                                    else -> c.never = true
                                }
                            } else when (name) {
                                "first-child" -> c.firstChild = true
                                "last-child" -> c.lastChild = true
                                "first-of-type" -> c.firstOfType = true
                                "last-of-type" -> c.lastOfType = true
                                // A link with an address only, or a bare :link would underline the whole book.
                                "link", "any-link" -> c.link = true
                                else -> c.never = true
                            }
                            classish++
                        }
                        else -> break@loop
                    }
                }
                if (i == start) return null
                if (classes.isNotEmpty()) c.classes = classes.toIntArray()
                if (attrs.isNotEmpty()) c.attrs = attrs.toTypedArray()
                // Matching recurses once per part: a selector of thousands is not read (as one the engine cannot read).
                if (steps.size >= Limits.SELECTOR_PARTS) return null
                steps.add(c)
                combs.add(if (steps.size == 1) 0 else if (comb == 0.toByte()) DESCENDANT else comb)
                comb = 0
            }
            if (steps.isEmpty()) return null
            // The subject first.
            val count = steps.size
            val parts = Array(count) { steps[count - 1 - it] }
            val links = ByteArray(count)
            for (k in 0 until count - 1) links[k] = combs[count - 1 - k]
            return Selector(parts, links, (ids shl 20) or (minOf(classish, 1023) shl 10) or minOf(tags, 1023))
        }
    }
}

/** The most steps one selector may take on one element before it is taken not to match. */
private const val MOST_STEPS = 10_000
