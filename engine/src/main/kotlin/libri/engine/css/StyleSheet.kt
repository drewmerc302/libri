package libri.engine.css

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.util.IntList

/**
 * A selector with its declarations. A sheet's rules are shared by every [StyleSet] that holds the sheet, so a rule
 * keeps nothing about where it stands: its place in the cascade is its number in the set ([StyleSet.rules]).
 */
class Rule(@JvmField val selector: Selector, @JvmField val decls: Array<Decl>, @JvmField val origin: Int)

/** One parsed sheet: its rules in order, the fonts it declares, the sheets it imports (paths inside the book). */
class StyleSheet(@JvmField val origin: Int) {
    @JvmField val rules = ArrayList<Rule>()
    @JvmField val fontFaces = ArrayList<FontFaceRule>()
    @JvmField val imports = ArrayList<String>()

    companion object {
        /** Where a sheet comes from, lowest first: the engine's own, the reader's settings, the book. */
        const val ENGINE = 0
        const val READER = 1
        const val BOOK = 2
    }
}

/**
 * The sheets that apply to one chapter, merged and indexed by what a rule's subject needs (its id, else
 * its first class, else its tag), so styling an element looks only at rules that could match it.
 * Built once for each distinct list of sheets and kept by the session.
 */
class StyleSet(sheets: List<StyleSheet>) {
    @JvmField val rules = ArrayList<Rule>()
    private val byId = HashMap<Int, IntList>()
    private val byClass = HashMap<Int, IntList>()
    private val byTag = HashMap<Int, IntList>()
    private val anywhere = IntList()

    init {
        for (sheet in sheets) for (rule in sheet.rules) {
            val subject = rule.selector.parts[0]
            val bucket = when {
                subject.id >= 0 -> byId.getOrPut(subject.id) { IntList(4) }
                subject.classes.isNotEmpty() -> byClass.getOrPut(subject.classes[0]) { IntList(4) }
                subject.tag >= 0 -> byTag.getOrPut(subject.tag) { IntList(4) }
                else -> anywhere
            }
            bucket.add(rules.size)
            rules.add(rule)
        }
    }

    /** Adds to `out` the rules whose subject could match an element with this tag, id and these classes. */
    fun candidates(tag: Int, id: Int, classes: IntArray, c0: Int, c1: Int, out: IntList) {
        byTag[tag]?.let { append(it, out) }
        if (id >= 0) byId[id]?.let { append(it, out) }
        for (i in c0 until c1) byClass[classes[i]]?.let { append(it, out) }
        append(anywhere, out)
    }

    private fun append(from: IntList, out: IntList) {
        for (i in 0 until from.size) out.add(from.data[i])
    }
}
