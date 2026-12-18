package libri.engine.fb2

import libri.engine.port.*

/**
 * An FB2's own style sheet made to fit the chapters [Fb2Book] writes: each element written keeps its FB2 tag as a
 * class, so a type selector becomes a class selector (`section title` to `.section .title`). The rest is left as it is.
 */
internal object Fb2Sheet {
    fun convert(css: String): String {
        val out = StringBuilder(css.length + 64)
        var i = 0
        val n = css.length
        var inBlock = 0
        var compoundStart = true
        while (i < n) {
            val c = css[i]
            when {
                c == '/' && i + 1 < n && css[i + 1] == '*' -> {
                    val end = css.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    i = end
                    continue
                }
                c == '{' -> { inBlock++; out.append(c); i++; continue }
                c == '}' -> { inBlock = maxOf(0, inBlock - 1); out.append(c); compoundStart = true; i++; continue }
                inBlock > 0 -> { out.append(c); i++; continue }
                c == '@' -> {
                    // An at-rule's head goes through as it is.
                    val stop = css.indexOfAny(charArrayOf('{', ';'), i).let { if (it < 0) n else it }
                    out.append(css, i, stop)
                    if (stop < n && css[stop] == ';') { out.append(';'); i = stop + 1 } else i = stop
                    compoundStart = true
                    continue
                }
                c.isLetter() && compoundStart -> {
                    var j = i
                    while (j < n && (css[j].isLetterOrDigit() || css[j] == '-' || css[j] == '_')) j++
                    out.append('.').append(css, i, j)
                    compoundStart = false
                    i = j
                    continue
                }
                c <= ' ' || c == ',' || c == '>' || c == '+' || c == '~' -> compoundStart = true
                else -> compoundStart = false
            }
            out.append(c)
            i++
        }
        return out.toString()
    }
}
