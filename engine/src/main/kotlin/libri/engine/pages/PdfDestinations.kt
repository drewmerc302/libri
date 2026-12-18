package libri.engine.pages

import libri.engine.io.Limits
import libri.engine.port.*

/**
 * Where a PDF's destinations lead, as a page from 0, or -1 when nowhere in this file: a direct destination, a
 * dictionary holding one, or a name looked up in the /Names /Dests tree or the older /Dests dictionary. Loops and broken
 * parts lead nowhere, never to an error. From ISO 32000-1, 7.9.6 and 12.3.2.
 */
internal class PdfDestinations(private val f: PdfFile) {
    private val catalog: PdfDict? = guarded { f.dict(f.trailer["Root"]) }
    /** Each page's object number and its index, read from the page tree the first time a page is asked for. */
    private var pageIndex: HashMap<Int, Int>? = null
    private var pageCount = 0
    /** Every name in the /Dests name tree, made only when a name is not where the tree's limits say. */
    private var everyName: HashMap<String, Any?>? = null
    private var steps = 0

    /** Where an item (an outline's entry, a link) leads: its /Dest, else its action's when that is a GoTo. */
    fun target(item: PdfDict): Int {
        if (item["Dest"] != null) return destination(item["Dest"], 0)
        val action = f.dict(item["A"]) ?: return -1
        if (f.name(action["S"]) != "GoTo") return -1
        return destination(action["D"], 0)
    }

    /** A destination's page: an array [page …], a dictionary with /D, or a name or a string looked up. */
    private fun destination(v: Any?, hops: Int): Int {
        if (hops > MAX_HOPS) return -1
        return when (val d = f.resolve(v)) {
            is List<*> -> pageOf(d.firstOrNull())
            is PdfDict -> destination(d["D"], hops + 1)
            // A name is the older dictionary's; a string is the name tree's. Files mix them up, so each looks in both.
            is PdfName -> destination(oldDests(d.name) ?: named(d.name), hops + 1)
            is PdfString -> latin1(d.bytes).let { key -> destination(named(key) ?: oldDests(key), hops + 1) }
            else -> -1
        }
    }

    /** A destination's page: a reference to a page's dictionary; a number, which some files write for a page here too. */
    private fun pageOf(v: Any?): Int {
        val pages = pages()
        return when (v) {
            is PdfRef -> pages[v.num] ?: -1
            is Number -> v.toInt().takeIf { it in 0 until pageCount } ?: -1
            else -> -1
        }
    }

    /** The page tree walked in order once, leaf by leaf, by [PdfFile.page]'s rule for a leaf. */
    private fun pages(): Map<Int, Int> {
        pageIndex?.let { return it }
        val map = HashMap<Int, Int>()
        pageIndex = map
        val stack = ArrayList<Any?>()
        stack += catalog?.get("Pages") ?: return map
        val seen = HashSet<Int>()
        var n = 0
        var walked = 0
        while (stack.isNotEmpty() && ++walked <= MAX_NODES) {
            val node = stack.removeAt(stack.size - 1)
            val num = (node as? PdfRef)?.num
            if (num != null && !seen.add(num)) continue
            val d = guarded { f.dict(node) } ?: continue
            if (f.name(d["Type"]) == "Page" || d["Kids"] == null) {
                if (num != null) map[num] = n
                n++
                continue
            }
            val kids = guarded { f.array(d["Kids"]) } ?: continue
            for (i in kids.indices.reversed()) stack += kids[i]
        }
        pageCount = n
        return map
    }

    private fun oldDests(key: String): Any? = guarded { f.dict(catalog?.get("Dests"))?.get(key) }

    /** A name in the /Names /Dests tree: by the limits each branch gives, else, when that fails, from every name in it. */
    private fun named(key: String): Any? {
        val root = guarded { f.dict(f.dict(catalog?.get("Names"))?.get("Dests")) } ?: return null
        guarded { find(root, key, 0, HashSet()) }?.let { return it }
        val all = everyName ?: HashMap<String, Any?>().also { everyName = it; guarded { collect(root, 0, HashSet(), it) } }
        return all[key]
    }

    private fun find(node: Any?, key: String, depth: Int, seen: HashSet<Int>): Any? {
        if (depth > MAX_DEPTH || ++steps > MAX_STEPS) return null
        if (node is PdfRef && !seen.add(node.num)) return null
        val d = f.dict(node) ?: return null
        f.array(d["Names"])?.let { names ->
            var i = 0
            while (i + 1 < names.size) {
                if (keyOf(names[i]) == key) return names[i + 1]
                i += 2
            }
            return null
        }
        for (kid in f.array(d["Kids"]) ?: return null) {
            val limits = guarded { f.array(f.dict(kid)?.get("Limits")) }
            if (limits != null && limits.size >= 2) {
                val low = keyOf(limits[0])
                val high = keyOf(limits[1])
                // Keys are ordered by their bytes: a string's chars here are its bytes, so compareTo orders them alike.
                if (low != null && high != null && (key < low || key > high)) continue
            }
            guarded { find(kid, key, depth + 1, seen) }?.let { return it }
        }
        return null
    }

    private fun collect(node: Any?, depth: Int, seen: HashSet<Int>, into: HashMap<String, Any?>) {
        if (depth > MAX_DEPTH || ++steps > MAX_STEPS || into.size >= MAX_NAMES) return
        if (node is PdfRef && !seen.add(node.num)) return
        val d = f.dict(node) ?: return
        f.array(d["Names"])?.let { names ->
            var i = 0
            while (i + 1 < names.size) {
                keyOf(names[i])?.let { if (!into.containsKey(it)) into[it] = names[i + 1] }
                i += 2
            }
        }
        for (kid in f.array(d["Kids"]) ?: return) guarded { collect(kid, depth + 1, seen, into) }
    }

    private fun keyOf(v: Any?): String? = when (val k = f.resolve(v)) {
        is PdfString -> latin1(k.bytes)
        is PdfName -> k.name
        else -> null
    }

    private fun latin1(b: ByteArray): String = String(b, Charsets.ISO_8859_1)

    private companion object {
        const val MAX_DEPTH = Limits.PDF_NESTING
        /** Named destinations pointing at other names: a few hops at most. */
        const val MAX_HOPS = 8
        const val MAX_NODES = 2_000_000
        const val MAX_NAMES = 1_000_000
        const val MAX_STEPS = 4_000_000
    }
}

/** A step that may meet a broken part: null then, and the reading goes on. */
internal inline fun <T> guarded(work: () -> T?): T? = try { work() } catch (e: PdfBroken) { null } catch (e: RuntimeException) { null }
