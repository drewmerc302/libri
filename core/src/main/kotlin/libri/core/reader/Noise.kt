package libri.core.reader

import libri.core.port.*
import libri.engine.port.*

/*
 * Paper textures from tileable value noise, baked once per theme and size off the main thread (app/ink/PaperPainter).
 * Fields are 32-bit floats, the sums between them doubles, the pixels clamped to bytes: the tiles depend on it.
 */

/** A tile's pixels, RGBA (not premultiplied), row by row. */
class TilePixels(val width: Int, val height: Int, val data: ByteArray) {
    /** One channel of one pixel, 0..255. */
    fun at(i: Int): Int = data[i].toInt() and 0xFF
}

/** Two specs with the same key draw the same pixels. */
fun tileKey(s: TileSpec): String = listOf(
    s.size.toString(), s.cells[0].toString(), s.cells[1].toString(), s.octaves.toString(), s.seed.toString(), s.kind,
    jsFixed(s.amount, 3), if (s.dark) "1" else "0", jsNumber(s.depth ?: 1.0), s.tint?.joinToString(".") ?: "",
    jsNumber(s.rib ?: 0.0), jsNumber(s.line ?: 0.0), if (s.fine) "1" else "0", if (s.black) "1" else "0", jsNumber(s.light ?: 0.0),
).joinToString(",")

/** How finely a tile is drawn: fine grain at the screen's density (at most 2×), soft patches at 1×. */
fun tileScale(spec: TileSpec, density: Double): Double =
    if (spec.kind == TileKind.MOTTLE && !spec.fine) 1.0 else minOf(2.0, maxOf(1.0, density))

private fun tileSide(spec: TileSpec, scale: Double) = maxOf(1, Math.round(spec.size * scale).toInt())
private fun clamp01(v: Double) = maxOf(0.0, minOf(1.0, v))
private fun wrap(v: Int, side: Int) = ((v % side) + side) % side
/** Rounded half to even, and clamped. */
private fun byte(v: Double): Byte {
    if (v.isNaN() || v <= 0) return 0
    if (v >= 255) return 255.toByte()
    return Math.rint(v).toInt().toByte()
}

/** Grain on a dark page: a warm white light side and a deepened shade, which has little room to darken there. */
private val NIGHT_WHITE = intArrayOf(255, 238, 214)
private const val NIGHT_LIGHT = 0.84
private const val NIGHT_SHADE = 3.2

/** The shade side on a light page: a warm brown (black looks gray and dirty). */
private val DAY_SHADE = intArrayOf(74, 52, 30)
private val WHITE = intArrayOf(255, 255, 255)
private val BLACK = intArrayOf(0, 0, 0)

private fun sideColor(spec: TileSpec, light: Boolean, dayShade: IntArray): IntArray =
    if (light) (if (spec.dark) NIGHT_WHITE else WHITE) else (if (spec.dark) BLACK else dayShade)

/** A grain's alpha (0..1) as drawn: on a dark page the light faded and the shade deepened; on black, light peaks only. */
private fun nightAlpha(spec: TileSpec, light: Boolean, alpha: Double): Double {
    val a = 255 * minOf(1.0, alpha)
    if (!spec.dark) return Math.round(a).toDouble()
    if (spec.black) return if (light) Math.round(maxOf(0.0, a * 0.55 - 0.2 * 255 * spec.amount) * 3.2).toDouble() else 0.0
    return minOf(255.0, Math.round(a * (if (light) (spec.light ?: NIGHT_LIGHT) else NIGHT_SHADE)).toDouble())
}

/** Pixels of one color, each with its own alpha (0..255). */
private fun singleColor(side: Int, rgb: List<Int>, alphaAt: (Int) -> Double): TilePixels {
    val data = ByteArray(side * side * 4)
    for (i in 0 until side * side) {
        val o = i * 4
        data[o] = rgb[0].toByte()
        data[o + 1] = rgb[1].toByte()
        data[o + 2] = rgb[2].toByte()
        data[o + 3] = byte(alphaAt(i))
    }
    return TilePixels(side, side, data)
}

/** A value above 0 is the light side, the rest shade, at alpha |value| × strength × the side's weight. */
private fun grain(
    spec: TileSpec,
    side: Int,
    valueAt: (Int, Int) -> Double,
    strength: Double,
    lightWeight: Double,
    shadeWeight: Double,
    dayShade: IntArray = DAY_SHADE,
): TilePixels {
    val data = ByteArray(side * side * 4)
    for (y in 0 until side) {
        for (x in 0 until side) {
            val value = valueAt(x, y)
            val light = value > 0
            val o = (y * side + x) * 4
            val c = sideColor(spec, light, dayShade)
            data[o] = c[0].toByte()
            data[o + 1] = c[1].toByte()
            data[o + 2] = c[2].toByte()
            data[o + 3] = byte(nightAlpha(spec, light, Math.abs(value) * strength * (if (light) lightWeight else shadeWeight)))
        }
    }
    return TilePixels(side, side, data)
}

/** A lattice point's hash, 0..1. */
internal fun noiseHash(x: Int, y: Int, seed: Int): Double {
    var h = x * 374761393 + y * 668265263 + seed * 2147483647
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h.toLong() and 0xFFFFFFFFL) / 4294967296.0
}

private fun fade(t: Double) = t * t * t * (t * (t * 6 - 15) + 10)

/** A tile's noise, side×side samples in 0..1: octaves added, each twice as fine and half as strong. */
private fun noiseField(cells: List<Int>, octaves: Int, seed: Int, side: Int): FloatArray {
    val sums = FloatArray(side * side)
    val cellsX = cells[0]
    val cellsY = cells[1]
    var amplitudes = 0.0
    val leftColumn = IntArray(side)
    val rightColumn = IntArray(side)
    val blendX = FloatArray(side)
    for (octave in 0 until octaves) {
        val columns = maxOf(1, Math.round(cellsX * Math.pow(2.0, octave.toDouble())).toInt())
        val rows = maxOf(1, Math.round(cellsY * Math.pow(2.0, octave.toDouble())).toInt())
        val amplitude = Math.pow(0.5, octave.toDouble())
        amplitudes += amplitude
        val lattice = FloatArray(columns * rows)
        for (j in 0 until rows) for (i in 0 until columns) lattice[j * columns + i] = noiseHash(i, j, seed + octave * 101).toFloat()
        for (x in 0 until side) {
            val u = (x.toDouble() / side) * columns
            val column = Math.floor(u).toInt()
            leftColumn[x] = column % columns
            rightColumn[x] = (column + 1) % columns
            blendX[x] = fade(u - column).toFloat()
        }
        for (y in 0 until side) {
            val v = (y.toDouble() / side) * rows
            val row = Math.floor(v).toInt()
            val topRow = (row % rows) * columns
            val bottomRow = ((row + 1) % rows) * columns
            val blendY = fade(v - row)
            val base = y * side
            for (x in 0 until side) {
                val left = leftColumn[x]
                val right = rightColumn[x]
                val blend = blendX[x].toDouble()
                val tl = lattice[topRow + left].toDouble()
                val bl = lattice[bottomRow + left].toDouble()
                val top = tl + (lattice[topRow + right] - tl) * blend
                val bottom = bl + (lattice[bottomRow + right] - bl) * blend
                sums[base + x] = (sums[base + x] + (top + (bottom - top) * blendY) * amplitude).toFloat()
            }
        }
    }
    for (i in sums.indices) sums[i] = (sums[i] / amplitudes).toFloat()
    return sums
}

/** The tile's pixels, size × scale on a side. */
fun renderTile(spec: TileSpec, scale: Double): TilePixels = when (spec.kind) {
    TileKind.SURFACE -> renderSurface(spec, scale)
    TileKind.LAID -> renderLaid(spec, scale)
    TileKind.GHOST -> renderGhost(spec, scale)
    TileKind.GRAIN -> renderGrain(spec, scale)
    else -> renderMottle(spec, scale)
}

/** Mottle, the noise, or relief, its slope lit; light pages show it mostly as shade (light flecks read as sand). */
private fun renderMottle(spec: TileSpec, scale: Double): TilePixels {
    val side = tileSide(spec, scale)
    val noise = noiseField(spec.cells, spec.octaves, spec.seed, side)
    fun at(x: Int, y: Int) = noise[wrap(y, side) * side + wrap(x, side)].toDouble()
    fun clampHalf(v: Double) = maxOf(-0.5, minOf(0.5, v))
    val cellPx = side.toDouble() / maxOf(spec.cells[0], spec.cells[1], 1)
    val depth = (spec.depth ?: 1.0) * cellPx * 0.6
    val relief = spec.kind == TileKind.RELIEF
    val valueAt: (Int, Int) -> Double = if (relief) {
        { x, y -> clampHalf((at(x - 1, y) - at(x + 1, y) + at(x, y - 1) - at(x, y + 1)) * depth) }
    } else {
        { x, y -> clampHalf((noise[y * side + x] - 0.5) * 1.8) }
    }
    val k = clamp01(spec.amount)
    return if (spec.dark) grain(spec, side, valueAt, 2.0, k, 0.5 * k) else grain(spec, side, valueAt, 2.0, 0.22 * k, k)
}

/** Laid paper: the fine ribs a mold's wires leave, fitted to the tile so it repeats without a seam. */
private fun renderLaid(spec: TileSpec, scale: Double): TilePixels {
    val side = tileSide(spec, scale)
    val ribAt = laidRibs(spec, side, scale)
    val k = clamp01(spec.amount)
    return if (spec.dark) grain(spec, side, ribAt, k, 1.0, 0.5) else grain(spec, side, ribAt, k, 0.5, 1.0)
}

/** How far a point of the ribs stands up or sinks, about ±0.32, stronger and weaker along them. */
private fun laidRibs(spec: TileSpec, side: Int, scale: Double): (Int, Int) -> Double {
    val noise = noiseField(spec.cells, spec.octaves, spec.seed, side)
    val period = spec.size / maxOf(1.0, Math.round(spec.size / (spec.rib ?: 4.0)).toDouble())
    val waves = DoubleArray(side) { y -> Math.sin((2 * Math.PI * (y / scale)) / period) }
    return { x: Int, y: Int -> 0.32 * (waves[y] * (0.45 + 0.55 * noise[y * side + x])) }
}

/** A tile's height for the ink's grip as opaque gray, 0 a valley, 255 a peak (±2.5 spreads); null for a ghost. */
fun renderHeight(spec: TileSpec, scale: Double): TilePixels? {
    val side = tileSide(spec, scale)
    val field = when (spec.kind) {
        TileKind.GHOST -> return null
        TileKind.SURFACE -> surfaceHeight(spec, side, scale)
        TileKind.LAID -> laidRibs(spec, side, scale).let { at -> FloatArray(side * side) { i -> at(i % side, i / side).toFloat() } }
        TileKind.GRAIN -> grainField(spec, side)
        else -> noiseField(spec.cells, spec.octaves, spec.seed, side)
    }
    val level = standardize(field)
    val data = ByteArray(side * side * 4)
    for (i in 0 until side * side) {
        val v = byte(clamp01(0.5 + level[i] / 5.0) * 255)
        data[i * 4] = v; data[i * 4 + 1] = v; data[i * 4 + 2] = v; data[i * 4 + 3] = 255.toByte()
    }
    return TilePixels(side, side, data)
}

/** The reverse page's lines showing through; where a line's last word wraps onto its first, the darker is kept. */
private fun renderGhost(spec: TileSpec, scale: Double): TilePixels {
    val side = tileSide(spec, scale)
    val lines = maxOf(1, Math.round(spec.size / (spec.line ?: 25.0)).toInt())
    val lineHeight = side.toDouble() / lines
    val smudges = FloatArray(side * side)
    val sigma = SIGMA * scale
    for (line in 0 until lines) {
        val middle = line * lineHeight + lineHeight / 2
        var x = (4 + 10 * noiseHash(line, 1, spec.seed)) * scale
        var word = 0
        while (x < side) {
            val length = (14 + 46 * noiseHash(line, word * 2 + 3, spec.seed)) * scale
            var y = Math.floor(middle - sigma * 3).toInt()
            while (y <= middle + sigma * 3) {
                val across = Math.exp(-((y - middle) * (y - middle)) / (2 * sigma * sigma))
                val row = wrap(y, side)
                var px = Math.floor(x).toInt()
                while (px < x + length) {
                    val edge = minOf(1.0, (px - x) / (2 * scale), (x + length - px) / (2 * scale))
                    val i = row * side + (px % side)
                    smudges[i] = maxOf(smudges[i], (across * edge * (0.7 + 0.3 * noiseHash(px, y, spec.seed + 9))).toFloat())
                    px++
                }
                y++
            }
            x += length + (6 + 4 * noiseHash(line, word * 2 + 4, spec.seed)) * scale
            word++
        }
    }
    val k = clamp01(spec.amount)
    val color = if (spec.dark) (spec.tint ?: NIGHT_WHITE.toList()) else listOf(70, 52, 34)
    return singleColor(side, color) { i -> nightAlpha(spec, true, smudges[i] * k) }
}

/** How far a reverse page's line spreads up and down, in CSS px (a Gaussian's spread). */
private const val SIGMA = 1.6

/** An even grain: a near-normal value a pixel, a share of it clumped over two pixels. */
private fun grainField(spec: TileSpec, side: Int): FloatArray {
    fun normal(x: Int, y: Int, seed: Int) = (noiseHash(x, y, seed) + noiseHash(x, y, seed + 1) + noiseHash(x, y, seed + 2) - 1.5) * 2
    val half = (side + 1) / 2
    val clumps = FloatArray(half * half) { i -> normal(i % half, i / half, spec.seed + 10).toFloat() }
    return FloatArray(side * side) { i ->
        val x = i % side
        val y = i / side
        (0.8 * normal(x, y, spec.seed) + 0.6 * clumps[(y / 2 % half) * half + (x / 2 % half)]).toFloat()
    }
}

/** Grain: as much light as shade, so it neither dirties nor lifts the page. */
private fun renderGrain(spec: TileSpec, scale: Double): TilePixels {
    val side = tileSide(spec, scale)
    val field = standardize(grainField(spec, side))
    val valueAt = { x: Int, y: Int -> maxOf(-0.5, minOf(0.5, field[y * side + x] * 0.2)) }
    val k = clamp01(spec.amount)
    return if (spec.dark) grain(spec, side, valueAt, 2.0 * k, 1.0, 0.6) else grain(spec, side, valueAt, 2.0 * k, 0.85, 1.0)
}

/** Thin, slightly curved strands laid at random on a wrapping field, fading at both ends; a `sunk` share negative. */
private fun strands(side: Int, count: Int, longest: Double, seed: Int, sunk: Double): FloatArray {
    val field = FloatArray(side * side)
    val step = 0.5
    fun add(px: Int, py: Int, value: Double) {
        val i = wrap(py, side) * side + wrap(px, side)
        field[i] = (field[i] + value).toFloat()
    }
    // Spread over the four nearest pixels, so a strand is smooth at any angle.
    fun deposit(x: Double, y: Double, value: Double) {
        val x0 = Math.floor(x).toInt()
        val y0 = Math.floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        add(x0, y0, value * ((1 - fx) * (1 - fy)))
        add(x0 + 1, y0, value * (fx * (1 - fy)))
        add(x0, y0 + 1, value * ((1 - fx) * fy))
        add(x0 + 1, y0 + 1, value * (fx * fy))
    }
    for (strand in 0 until count) {
        fun random(i: Int) = noiseHash(strand, i, seed)
        var x = random(1) * side
        var y = random(2) * side
        var angle = random(3) * Math.PI * 2
        val length = longest * (0.35 + 0.65 * random(4))
        val bend = (random(5) - 0.5) * (2.4 / maxOf(1.0, length))
        val sign = if (random(6) < sunk) -1 else 1
        val weight = (0.45 + 0.55 * random(7)) * sign
        val steps = maxOf(2, Math.round(length / step).toInt())
        for (s in 0..steps) {
            val taper = Math.sin(Math.PI * (s.toDouble() / steps))
            deposit(x, y, weight * taper)
            angle += bend * step
            x += Math.cos(angle) * step
            y += Math.sin(angle) * step
        }
    }
    return field
}

/** A sheet's surface as height: fine, middle and coarse tooth (about 0.25, 0.6 and 1.7 CSS px) and short fibers. */
private fun surfaceHeight(spec: TileSpec, side: Int, scale: Double): FloatArray {
    fun tooth(cells: Int, seed: Int) = standardize(noiseField(listOf(cells, cells), 1, seed, side))
    val fine = tooth(Math.round(spec.size / 0.35).toInt(), spec.seed)
    val middle = tooth(Math.round(spec.size / 0.7).toInt(), spec.seed + 7)
    val coarse = tooth(Math.round(spec.size / 1.7).toInt(), spec.seed + 13)
    val fibers = standardize(strands(side, Math.round((spec.size * spec.size) / 40.0).toInt(), 9 * scale, spec.seed + 21, 0.5))
    return FloatArray(side * side) { i -> (0.6 * fine[i] + 0.85 * middle[i] + 0.7 * coarse[i] + 0.45 * fibers[i]).toFloat() }
}

private fun standardize(values: FloatArray): FloatArray {
    var mean = 0.0
    for (v in values) mean += v
    mean /= maxOf(1, values.size)
    var spread = 0.0
    for (v in values) spread += (v - mean) * (v - mean)
    spread = Math.sqrt(spread / maxOf(1, values.size))
    if (spread == 0.0 || spread.isNaN()) spread = 1.0
    return FloatArray(values.size) { ((values[it] - mean) / spread).toFloat() }
}

/** A sheet's height's slope lit from the top left; the amount is the shade at one spread (0.05 dims about 3.5%). */
private fun renderSurface(spec: TileSpec, scale: Double): TilePixels {
    val side = tileSide(spec, scale)
    val height = surfaceHeight(spec, side, scale)
    fun heightAt(x: Int, y: Int) = height[wrap(y, side) * side + wrap(x, side)].toDouble()
    val slope = FloatArray(side * side)
    for (y in 0 until side) {
        for (x in 0 until side) slope[y * side + x] = ((heightAt(x - 1, y) - heightAt(x + 1, y) + heightAt(x, y - 1) - heightAt(x, y + 1)) / 2).toFloat()
    }
    val lit = standardize(slope)
    val litAt = { x: Int, y: Int -> maxOf(-2.5, minOf(2.5, lit[y * side + x].toDouble())) }
    // Shade warms as it darkens (a brown, not gray); the lit side is a faint white.
    return if (spec.dark) grain(spec, side, litAt, clamp01(spec.amount), 0.7, 0.5, intArrayOf(92, 62, 28))
    else grain(spec, side, litAt, clamp01(spec.amount), 0.35, 1.0, intArrayOf(92, 62, 28))
}
