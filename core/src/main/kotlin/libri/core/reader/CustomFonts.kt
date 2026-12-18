package libri.core.reader

import libri.core.platform.FileRef
import libri.core.port.*
import libri.engine.port.*

/* The reader's fonts folder: files grouped into families by their names. The app loads the faces. */

val FONT_EXTENSIONS: List<String> = listOf("ttf", "otf", "woff")

/** The family a fonts-folder family is loaded as. */
fun customFaceName(family: String): String = "BookSmith $family"

/** The font choice value for a family from the fonts folder. */
const val CUSTOM_PREFIX = "custom:"

object FontStyle {
    const val NORMAL = "normal"
    const val ITALIC = "italic"
}

data class FontFace(
    val file: FileRef,
    /** A CSS font-weight: one weight, or "100 900" for a variable font. */
    val weight: String,
    /** A FontStyle. */
    val style: String,
)

data class FontFamily(val family: String, val faces: List<FontFace>)

/** What a font's file name says: family, weight ("700", or "100 900" for a variable font) and FontStyle. */
data class FontName(val family: String, val weight: String, val style: String)

/** The weight a word in a file name means; the first match wins. */
private val WEIGHT_WORDS: List<Pair<Regex, Int>> = listOf(
    Regex("(extra|ultra)[-_ ]?light", RegexOption.IGNORE_CASE) to 200,
    Regex("(semi|demi)[-_ ]?bold", RegexOption.IGNORE_CASE) to 600,
    Regex("(extra|ultra)[-_ ]?bold", RegexOption.IGNORE_CASE) to 800,
    Regex("hairline|thin", RegexOption.IGNORE_CASE) to 100,
    Regex("light", RegexOption.IGNORE_CASE) to 300,
    Regex("medium", RegexOption.IGNORE_CASE) to 500,
    Regex("bold", RegexOption.IGNORE_CASE) to 700,
    Regex("black|heavy", RegexOption.IGNORE_CASE) to 900,
    Regex("regular|normal|book|roman", RegexOption.IGNORE_CASE) to 400,
)

private val STYLE_WORD = Regex(
    "^(?:(?:extra|ultra|semi|demi)?(?:hairline|thin|light|regular|normal|book|roman|medium|bold|black|heavy)|italic|oblique|it)+$",
    RegexOption.IGNORE_CASE,
)

private val ITALIC = Regex("italic|oblique", RegexOption.IGNORE_CASE)
private val VARIABLE = Regex("\\[|variablefont|[-_ ]variable$|[-_ ]vf$", RegexOption.IGNORE_CASE)
private val TRAILING_SEPARATORS = Regex("[-_ ]+$")
private val TRAILING_ITALIC = Regex("[-_ ]*(italic|oblique)$", RegexOption.IGNORE_CASE)

private fun weightOf(styleWord: String): Int = WEIGHT_WORDS.firstOrNull { (word) -> word.containsMatchIn(styleWord) }?.second ?: 400

private fun extensionOf(fileName: String): String {
    val dot = fileName.lastIndexOf('.')
    return if (dot > 0) fileName.substring(dot + 1).lowercase() else ""
}

/**
 * A font's family, weight and style from its file name: "Merriweather-BoldItalic.ttf", "EBGaramond_Regular.otf",
 * "Literata[opsz,wght].ttf", "Literata-Italic-VariableFont_opsz,wght.ttf".
 */
fun parseFontName(fileName: String): FontName? {
    if (extensionOf(fileName) !in FONT_EXTENSIONS) return null
    val base = fileName.substring(0, fileName.lastIndexOf('.')).trim()
    val style = if (ITALIC.containsMatchIn(base)) FontStyle.ITALIC else FontStyle.NORMAL
    val variable = VARIABLE.find(base)
    if (variable != null) {
        val family = base.substring(0, variable.range.first).replace(TRAILING_SEPARATORS, "").replace(TRAILING_ITALIC, "").replace(TRAILING_SEPARATORS, "")
        return if (family.isNotEmpty()) FontName(family, "100 900", style) else null
    }
    val cut = maxOf(base.lastIndexOf('-'), base.lastIndexOf('_'), base.lastIndexOf(' '))
    if (cut > 0) {
        val lastWord = base.substring(cut + 1)
        if (STYLE_WORD.matches(lastWord)) {
            val family = base.substring(0, cut).replace(TRAILING_SEPARATORS, "")
            if (family.isNotEmpty()) return FontName(family, weightOf(lastWord).toString(), style)
        }
    }
    return FontName(base, "400", FontStyle.NORMAL)
}

/** A weight's leading number ("100 900" is 100); 0 when it has none. */
private fun weightNumber(weight: String): Int {
    var n = 0
    for (c in weight) {
        if (c !in '0'..'9') break
        n = n * 10 + (c - '0')
    }
    return n
}

/** Groups font files into families, sorted by name; faces sorted by weight, upright first. */
fun groupFontFiles(files: List<FileRef>): List<FontFamily> {
    val families = LinkedHashMap<String, MutableList<FontFace>>()
    for (file in files) {
        val parsed = parseFontName(file.name) ?: continue
        val faces = families.getOrPut(parsed.family) { mutableListOf() }
        // A folder may hold the same font twice: one face per weight and style.
        if (faces.none { it.weight == parsed.weight && it.style == parsed.style }) {
            faces.add(FontFace(file, parsed.weight, parsed.style))
        }
    }
    val names = Collator.getInstance()
    return families.entries
        .map { (family, faces) ->
            FontFamily(
                family,
                faces.sortedWith { a, b ->
                    val byWeight = weightNumber(a.weight) - weightNumber(b.weight)
                    if (byWeight != 0) byWeight else if (a.style == FontStyle.ITALIC) 1 else -1
                },
            )
        }
        .sortedWith { a, b -> names.compare(a.family, b.family) }
}
