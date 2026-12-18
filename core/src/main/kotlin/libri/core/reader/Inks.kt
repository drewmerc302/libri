package libri.core.reader

import libri.core.port.*
import libri.engine.port.*

/*
 * Fine print: printed-looking ink drawn by a shader (app/ink/Shaders.kt) with these numbers; inkFilter is the same
 * steps as SVG markup, the reference the shader follows. Only the letters' alpha changes, so the text keeps its color.
 * Tuned at a 16.5 CSS px font; `k` (font size / 16.5) scales it.
 */

/** An InkKind: "press", "carbon" or "faded". */
typealias FineInk = String

data class FineInkParams(
    /** The rough edge: its noise's frequency (one value, or x and y) and how far it moves the edge (px). */
    val roughF: List<Double>,
    val rough: Double,
    /** The soft edge before the alpha table (px). */
    val blur: Double,
    /** The alpha table: ink gain, the darker rim, the lighter middle. */
    val table: List<Double>,
    /** Density drifting across words: its noise's frequency, and alpha = noise × mul + add. */
    val densF: List<Double>,
    val densMul: Double,
    val densAdd: Double,
    /** Small breaks: frequency, and alpha = noise × mul + add (a steep step: mostly 1, a few 0). */
    val holesF: List<Double>,
    val holesMul: Double,
    val holesAdd: Double,
    /** The hairline below the letters, on a light page only. */
    val hairline: Boolean,
    /** How strong the hairline is, 0..1 (1 when not given). */
    val hairStrength: Double? = null,
    /** A very slight blue: the letters' color moved a hair toward blue-black. */
    val cool: Boolean = false,
    /** The body weight on a light page and on a dark one (only with a variable reading font). */
    val weight: Int,
    val weightDark: Int,
    /** Opacity, 0..1. */
    val strength: Double,
    /**
     * What is done to the worn letters last: "carved" (a three-tone edge: top 55%, body 90%, foot 100%), "specked"
     * (every stroke's middle kept, so wear never cuts a letter through) or null.
     */
    val finish: String? = null,
    /** Above 0 a dry ink, landing on the paper's peaks and breaking in its valleys by this much; 0 lies flat. */
    val grip: Double = 0.0,
)

/** The inks on a light page. */
val FINE_INKS: Map<FineInk, FineInkParams> = linkedMapOf(
    // Letterpress: a darker rim with a lighter middle in each stroke, a little unevenness from word to word.
    InkKind.PRESS to FineInkParams(
        roughF = listOf(0.9), rough = 0.32, blur = 0.24, table = listOf(0.0, 0.14, 0.82, 1.0, 1.0, 0.92, 0.86),
        densF = listOf(0.03, 0.045), densMul = 0.34, densAdd = 0.84,
        holesF = listOf(0.8), holesMul = -10.0, holesAdd = 9.6,
        hairline = true, weight = 392, weightDark = 372, strength = 1.0, grip = 0.30,
    ),
    // A carbon copy: thinner and lighter, a fine grain and a fibrous edge, no rim; Press's hairline at half.
    InkKind.CARBON to FineInkParams(
        roughF = listOf(1.8), rough = 0.5, blur = 0.12, table = listOf(0.0, 0.1, 0.62, 0.96, 1.0, 1.0, 1.0),
        densF = listOf(1.6, 2.2), densMul = 0.6, densAdd = 0.76,
        holesF = listOf(1.4), holesMul = -10.0, holesAdd = 9.4,
        hairline = true, hairStrength = 0.5, cool = true, weight = 386, weightDark = 374, strength = 0.93, grip = 0.60,
    ),
    // Aged: a rough, soft edge, the breaks stretched across the letters so they read as cracks.
    InkKind.FADED to FineInkParams(
        roughF = listOf(0.8), rough = 0.55, blur = 0.2, table = listOf(0.0, 0.1, 0.65, 0.98, 1.0, 0.98, 0.94),
        densF = listOf(0.022, 0.035), densMul = 0.5, densAdd = 0.7,
        holesF = listOf(0.45, 1.1), holesMul = -9.0, holesAdd = 7.3,
        hairline = false, weight = 385, weightDark = 385, strength = 0.9, grip = 0.40,
    ),
)

/** The inks on a dark page: Carbon scales with its Strength; Press and Aged are fixed looks whenever it is above 0. */
private val DARK_INKS: Map<FineInk, FineInkParams> = linkedMapOf(
    InkKind.CARBON to FINE_INKS.getValue(InkKind.CARBON).copy(
        rough = 0.4, table = listOf(0.0, 0.085, 0.433, 0.782, 0.867, 0.933, 1.0),
        densF = listOf(1.1, 1.5), densMul = 0.42, densAdd = 0.82,
        hairline = false, strength = 0.95,
    ),
    InkKind.PRESS to FineInkParams(
        roughF = listOf(0.9), rough = 0.28, blur = 0.18, table = listOf(0.0, 0.0, 0.15, 0.5, 0.85, 1.0, 1.0),
        densF = listOf(0.03, 0.045), densMul = 0.2, densAdd = 0.9,
        holesF = listOf(0.8), holesMul = -10.0, holesAdd = 9.8,
        hairline = false, weight = 398, weightDark = 398, strength = 1.0, finish = "carved", grip = 0.30,
    ),
    InkKind.FADED to FineInkParams(
        roughF = listOf(0.8), rough = 0.6, blur = 0.14, table = listOf(0.0, 0.0, 0.15, 0.5, 0.85, 1.0, 1.0),
        // A grain, not a drift: fine specks where the ink took less.
        densF = listOf(0.85, 1.05), densMul = 2.0, densAdd = 0.0,
        holesF = listOf(0.5, 1.2), holesMul = -9.0, holesAdd = 6.9,
        hairline = false, weight = 400, weightDark = 400, strength = 1.0, finish = "specked", grip = 0.40,
    ),
)

/** An ink on a light or a dark page at `amount` (inkAmount). An unknown ink is drawn as Press. */
fun inkFor(ink: FineInk, dark: Boolean, amount: Double): FineInkParams {
    val kind = if (ink in FINE_INKS) ink else InkKind.PRESS
    if (!dark) return scaledInk(FINE_INKS.getValue(kind), amount)
    val finished = DARK_INKS.getValue(kind)
    val unfinished = finished.copy(finish = null)
    if (finished.finish == null) return scaledInk(unfinished, amount)
    // A fixed look but for its grip; at 0 clean type.
    return if (amount > 0) finished.copy(grip = gripAt(finished.grip, amount)) else scaledInk(unfinished, 0.0)
}

/** The amount for the theme's Strength (0–100): 60 is as tuned (1), 0 clean type, 100 is FULL_INK. */
fun inkAmount(inkStrength: Number): Double = minOf(FULL_INK, maxOf(0.0, inkStrength.toDouble() / 60))

const val FULL_INK = 5.0 / 3

/** An ink's grip at `amount`: none at 0, all of it at FULL_INK. */
fun gripAt(grip: Double, amount: Double): Double = grip * (amount / FULL_INK).coerceIn(0.0, 1.0)

// Exact at both ends (s = 0 gives a, s = 1 gives b).
private fun lerp(a: Double, b: Double, s: Double) = a * (1 - s) + b * s

/**
 * An ink at `amount` (0 none, 1 as tuned): roughness and drift scale with it, only 0.4 as fast past 1 (pushed far it
 * looks like a dirty scan); the blur stops growing at 1; the alpha table moves from a straight line to the ink's.
 */
fun scaledInk(params: FineInkParams, amount: Double): FineInkParams {
    val s = maxOf(0.0, amount)
    val eased = if (s <= 1) s else 1 + (s - 1) * 0.4
    val last = params.table.size - 1
    return params.copy(
        rough = params.rough * eased,
        blur = params.blur * minOf(1.0, s),
        table = params.table.mapIndexed { i, v -> minOf(1.0, maxOf(0.0, lerp(i.toDouble() / last, v, s))) },
        densMul = params.densMul * eased,
        densAdd = lerp(1.0, params.densAdd, s),
        holesAdd = if (s <= 1) params.holesAdd + (1 - s) * Math.abs(params.holesMul) else params.holesAdd - (s - 1) * 0.5,
        weight = Math.round(lerp(400.0, params.weight.toDouble(), s)).toInt(),
        weightDark = Math.round(lerp(400.0, params.weightDark.toDouble(), s)).toInt(),
        strength = minOf(1.0, maxOf(0.5, lerp(1.0, params.strength, s))),
        grip = gripAt(params.grip, s),
    )
}

/** The size the parameters were tuned at, in CSS px. */
const val FINE_BASE_SIZE = 16.5

/** Four decimals at most. */
private fun decimal(v: Double): String = jsNumber(Math.round(v * 10000) / 10000.0)
private fun frequency(f: List<Double>, k: Double) = f.joinToString(" ") { decimal(it / k) }

/** FineInkParams.finish as filter steps on the worn letters ("out"). */
private fun finishFilter(finish: String?, k: Double): String {
    if (finish == "carved") {
        // The tones as a mask from the letters' own outline: naming the worn letters again would draw all their noise
        // again (three and a half times as slow, the same look).
        return "<feOffset in=\"SourceAlpha\" dy=\"${decimal(0.5 * k)}\" result=\"down\"/>" +
            "<feComponentTransfer in=\"down\" result=\"tone\"><feFuncA type=\"linear\" slope=\"0.35\" intercept=\"0.55\"/></feComponentTransfer>" +
            "<feOffset in=\"SourceAlpha\" dy=\"${decimal(-0.5 * k)}\" result=\"up\"/>" +
            "<feComposite in=\"tone\" in2=\"up\" operator=\"arithmetic\" k1=\"1\" k2=\"0\" k3=\"-1\" k4=\"1\" result=\"edge\"/>" +
            "<feComposite in=\"out\" in2=\"edge\" operator=\"in\"/>"
    }
    if (finish == "specked") {
        return "<feGaussianBlur in=\"SourceGraphic\" stdDeviation=\"${decimal(0.45 * k)}\" result=\"wide\"/>" +
            "<feComponentTransfer in=\"wide\" result=\"mask\"><feFuncA type=\"table\" tableValues=\"0 0 0 0 0.2 1 1\"/></feComponentTransfer>" +
            "<feComposite in=\"SourceGraphic\" in2=\"mask\" operator=\"in\" result=\"strokes\"/><feComponentTransfer in=\"strokes\" result=\"core\"><feFuncA type=\"linear\" slope=\"0.62\"/></feComponentTransfer>" +
            "<feMerge><feMergeNode in=\"core\"/><feMergeNode in=\"out\"/></feMerge>"
    }
    return ""
}

/** The hairline's alpha at `amount`, where the ink has one (FineInkParams.hairline). */
fun hairAlpha(p: FineInkParams, amount: Double): Double = minOf(1.0, amount) * 0.85 * (p.hairStrength ?: 1.0)

/** One filter's markup, scaled by `k` (font size / 16.5), with three seeds of its own. */
fun inkFilter(id: String, p: FineInkParams, k: Double, dark: Boolean, seeds: IntArray, amount: Double = 1.0): String {
    val (roughSeed, densSeed, holesSeed) = seeds
    val hairAlpha = hairAlpha(p, amount)
    val hair = if (p.hairline && !dark && hairAlpha > 0.02) {
        "<feOffset in=\"SourceAlpha\" dy=\"${decimal(0.5 * k)}\" result=\"off\"/>" +
            "<feFlood flood-color=\"#fffdf5\" flood-opacity=\"${decimal(hairAlpha)}\"/>" +
            "<feComposite in2=\"off\" operator=\"in\" result=\"hair\"/>" +
            "<feMerge><feMergeNode in=\"hair\"/><feMergeNode in=\"out\"/></feMerge>"
    } else ""
    // By day the dark letters a hair toward blue-black, by night the light ones a hair cooler.
    val cool = if (p.cool) {
        "<feColorMatrix in=\"out0\" type=\"matrix\" values=\"${if (dark) "0.94 0 0 0 0  0 0.97 0 0 0  0 0 1 0 0" else "0.9 0 0 0 0  0 0.95 0 0 0  0 0 1 0 0.06"}  0 0 0 1 0\" result=\"out\"/>"
    } else ""
    return "<filter id=\"$id\" x=\"-3%\" y=\"-3%\" width=\"106%\" height=\"106%\" color-interpolation-filters=\"sRGB\">" +
        "<feTurbulence type=\"fractalNoise\" baseFrequency=\"${frequency(p.roughF, k)}\" numOctaves=\"2\" seed=\"$roughSeed\" result=\"n1\"/>" +
        "<feDisplacementMap in=\"SourceGraphic\" in2=\"n1\" scale=\"${decimal(p.rough * k)}\" xChannelSelector=\"R\" yChannelSelector=\"G\" result=\"rough\"/>" +
        "<feGaussianBlur in=\"rough\" stdDeviation=\"${decimal(p.blur * k)}\" result=\"soft\"/>" +
        "<feComponentTransfer in=\"soft\" result=\"shape\"><feFuncA type=\"table\" tableValues=\"${p.table.joinToString(" ") { decimal(it) }}\"/></feComponentTransfer>" +
        "<feTurbulence type=\"fractalNoise\" baseFrequency=\"${frequency(p.densF, k)}\" numOctaves=\"2\" seed=\"$densSeed\" result=\"n2\"/>" +
        "<feColorMatrix in=\"n2\" type=\"matrix\" values=\"0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  ${decimal(p.densMul)} 0 0 0 ${decimal(p.densAdd)}\" result=\"dens\"/>" +
        "<feComposite in=\"shape\" in2=\"dens\" operator=\"in\" result=\"ink\"/>" +
        "<feTurbulence type=\"fractalNoise\" baseFrequency=\"${frequency(p.holesF, k)}\" numOctaves=\"1\" seed=\"$holesSeed\" result=\"n3\"/>" +
        "<feColorMatrix in=\"n3\" type=\"matrix\" values=\"0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  ${decimal(p.holesMul)} 0 0 0 ${decimal(p.holesAdd)}\" result=\"holes\"/>" +
        "<feComposite in=\"ink\" in2=\"holes\" operator=\"in\" result=\"${if (p.cool) "out0" else "out"}\"/>$cool$hair${finishFilter(p.finish, k)}</filter>"
}

/** How solid inked letters are drawn, held readable; the theme's text opacity is Clean ink's alone. */
fun inkOpacity(t: ReadingTheme, dark: Boolean): Double {
    // The lab inks carry their strength in their own numbers.
    val own = if (t.ink in LAB_INKS) 1.0 else inkFor(t.ink, dark, inkAmount(t.inkStrength)).strength
    val held = readableOpacity(t.fg, t.bg, own)
    return Math.round(held * 1000) / 1000.0
}
