package android.graphics

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A 3 x 3 matrix, row-major as Android's (MSCALE_X, MSKEW_X, MTRANS_X, MSKEW_Y, MSCALE_Y, MTRANS_Y, MPERSP_0..2). */
class Matrix() {
    internal val v = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    constructor(src: Matrix?) : this() { if (src != null) src.v.copyInto(v) }

    enum class ScaleToFit { FILL, START, CENTER, END }

    fun isIdentity(): Boolean = v[0] == 1f && v[1] == 0f && v[2] == 0f && v[3] == 0f && v[4] == 1f && v[5] == 0f && v[6] == 0f && v[7] == 0f && v[8] == 1f
    fun isAffine(): Boolean = v[6] == 0f && v[7] == 0f && v[8] == 1f
    fun rectStaysRect(): Boolean = isAffine() && ((v[1] == 0f && v[3] == 0f) || (v[0] == 0f && v[4] == 0f))

    fun reset() { set(null) }
    fun set(src: Matrix?) { if (src == null) { v[0] = 1f; v[1] = 0f; v[2] = 0f; v[3] = 0f; v[4] = 1f; v[5] = 0f; v[6] = 0f; v[7] = 0f; v[8] = 1f } else src.v.copyInto(v) }

    fun setTranslate(dx: Float, dy: Float) { reset(); v[2] = dx; v[5] = dy }
    fun setScale(sx: Float, sy: Float, px: Float, py: Float) { reset(); v[0] = sx; v[4] = sy; v[2] = px - sx * px; v[5] = py - sy * py }
    fun setScale(sx: Float, sy: Float) { reset(); v[0] = sx; v[4] = sy }
    fun setRotate(degrees: Float, px: Float, py: Float) {
        val r = degrees.toDouble() * PI / 180.0
        sinCos(sin(r).toFloat(), cos(r).toFloat(), px, py)
    }

    fun setRotate(degrees: Float) { val r = degrees.toDouble() * PI / 180.0; sinCos(sin(r).toFloat(), cos(r).toFloat(), 0f, 0f) }
    fun setSinCos(sinValue: Float, cosValue: Float, px: Float, py: Float) = sinCos(sinValue, cosValue, px, py)
    fun setSinCos(sinValue: Float, cosValue: Float) = sinCos(sinValue, cosValue, 0f, 0f)
    private fun sinCos(s: Float, c: Float, px: Float, py: Float) {
        reset()
        v[0] = c; v[1] = -s; v[2] = s * py + (1 - c) * px
        v[3] = s; v[4] = c; v[5] = -s * px + (1 - c) * py
    }

    fun setSkew(kx: Float, ky: Float, px: Float, py: Float) { reset(); v[1] = kx; v[3] = ky; v[2] = -kx * py; v[5] = -ky * px }
    fun setSkew(kx: Float, ky: Float) { reset(); v[1] = kx; v[3] = ky }

    /** this = a * b */
    fun setConcat(a: Matrix, b: Matrix): Boolean {
        val r = FloatArray(9)
        for (i in 0..2) for (j in 0..2) r[i * 3 + j] = a.v[i * 3] * b.v[j] + a.v[i * 3 + 1] * b.v[3 + j] + a.v[i * 3 + 2] * b.v[6 + j]
        r.copyInto(v)
        return true
    }

    private fun mul(other: Matrix, post: Boolean): Boolean = if (post) setConcat(other, this) else setConcat(this, other)

    private fun make(f: Matrix.() -> Unit): Matrix = Matrix().also(f)
    fun preTranslate(dx: Float, dy: Float): Boolean = mul(make { setTranslate(dx, dy) }, false)
    fun preScale(sx: Float, sy: Float, px: Float, py: Float): Boolean = mul(make { setScale(sx, sy, px, py) }, false)
    fun preScale(sx: Float, sy: Float): Boolean = mul(make { setScale(sx, sy) }, false)
    fun preRotate(degrees: Float, px: Float, py: Float): Boolean = mul(make { setRotate(degrees, px, py) }, false)
    fun preRotate(degrees: Float): Boolean = mul(make { setRotate(degrees) }, false)
    fun preSkew(kx: Float, ky: Float, px: Float, py: Float): Boolean = mul(make { setSkew(kx, ky, px, py) }, false)
    fun preSkew(kx: Float, ky: Float): Boolean = mul(make { setSkew(kx, ky) }, false)
    fun preConcat(other: Matrix): Boolean = mul(other, false)
    fun postTranslate(dx: Float, dy: Float): Boolean = mul(make { setTranslate(dx, dy) }, true)
    fun postScale(sx: Float, sy: Float, px: Float, py: Float): Boolean = mul(make { setScale(sx, sy, px, py) }, true)
    fun postScale(sx: Float, sy: Float): Boolean = mul(make { setScale(sx, sy) }, true)
    fun postRotate(degrees: Float, px: Float, py: Float): Boolean = mul(make { setRotate(degrees, px, py) }, true)
    fun postRotate(degrees: Float): Boolean = mul(make { setRotate(degrees) }, true)
    fun postSkew(kx: Float, ky: Float, px: Float, py: Float): Boolean = mul(make { setSkew(kx, ky, px, py) }, true)
    fun postSkew(kx: Float, ky: Float): Boolean = mul(make { setSkew(kx, ky) }, true)
    fun postConcat(other: Matrix): Boolean = mul(other, true)

    fun setRectToRect(src: RectF, dst: RectF, stf: ScaleToFit): Boolean {
        if (src.isEmpty()) { reset(); return false }
        if (dst.isEmpty()) { v.fill(0f); v[8] = 1f; return true }
        var sx = dst.width() / src.width()
        var sy = dst.height() / src.height()
        var xLarger = false
        if (stf != ScaleToFit.FILL) {
            if (sx > sy) { xLarger = true; sx = sy } else sy = sx
        }
        var tx = dst.left - src.left * sx
        var ty = dst.top - src.top * sy
        if (stf == ScaleToFit.CENTER || stf == ScaleToFit.END) {
            var diff = if (xLarger) dst.width() - src.width() * sy else dst.height() - src.height() * sy
            if (stf == ScaleToFit.CENTER) diff /= 2f
            if (xLarger) tx += diff else ty += diff
        }
        reset(); v[0] = sx; v[4] = sy; v[2] = tx; v[5] = ty
        return true
    }

    fun setPolyToPoly(src: FloatArray, srcIndex: Int, dst: FloatArray, dstIndex: Int, pointCount: Int): Boolean {
        // Only the translate-scale case (1 or 2 points), as the app's call sites need; others fail as Android's does for 0.
        when (pointCount) {
            0 -> { reset(); return true }
            1 -> { setTranslate(dst[dstIndex] - src[srcIndex], dst[dstIndex + 1] - src[srcIndex + 1]); return true }
            2 -> {
                val sx = (src[srcIndex + 2] - src[srcIndex]); val sy = (src[srcIndex + 3] - src[srcIndex + 1])
                val dx = (dst[dstIndex + 2] - dst[dstIndex]); val dy = (dst[dstIndex + 3] - dst[dstIndex + 1])
                val sl = sx * sx + sy * sy
                if (sl == 0f) return false
                val a = (dx * sx + dy * sy) / sl
                val b = (dy * sx - dx * sy) / sl
                reset()
                v[0] = a; v[1] = -b; v[3] = b; v[4] = a
                v[2] = dst[dstIndex] - (a * src[srcIndex] - b * src[srcIndex + 1])
                v[5] = dst[dstIndex + 1] - (b * src[srcIndex] + a * src[srcIndex + 1])
                return true
            }
        }
        return false
    }

    fun invert(inverse: Matrix?): Boolean {
        val a = v[0]; val b = v[1]; val c = v[2]; val d = v[3]; val e = v[4]; val f = v[5]; val g = v[6]; val h = v[7]; val i = v[8]
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        if (det == 0f || det.isNaN()) return false
        if (inverse != null) {
            val r = inverse.v
            r[0] = (e * i - f * h) / det; r[1] = (c * h - b * i) / det; r[2] = (b * f - c * e) / det
            r[3] = (f * g - d * i) / det; r[4] = (a * i - c * g) / det; r[5] = (c * d - a * f) / det
            r[6] = (d * h - e * g) / det; r[7] = (b * g - a * h) / det; r[8] = (a * e - b * d) / det
        }
        return true
    }

    fun mapPoints(dst: FloatArray, dstIndex: Int, src: FloatArray, srcIndex: Int, pointCount: Int) {
        // Read each point before writing it, so dst may be src.
        for (k in 0 until pointCount) {
            val x = src[srcIndex + k * 2]; val y = src[srcIndex + k * 2 + 1]
            val w = v[6] * x + v[7] * y + v[8]
            dst[dstIndex + k * 2] = (v[0] * x + v[1] * y + v[2]) / (if (w == 1f || w == 0f) 1f else w)
            dst[dstIndex + k * 2 + 1] = (v[3] * x + v[4] * y + v[5]) / (if (w == 1f || w == 0f) 1f else w)
        }
    }

    fun mapPoints(dst: FloatArray, src: FloatArray) = mapPoints(dst, 0, src, 0, src.size shr 1)
    fun mapPoints(pts: FloatArray) = mapPoints(pts, 0, pts, 0, pts.size shr 1)

    fun mapVectors(dst: FloatArray, dstIndex: Int, src: FloatArray, srcIndex: Int, vectorCount: Int) {
        for (k in 0 until vectorCount) {
            val x = src[srcIndex + k * 2]; val y = src[srcIndex + k * 2 + 1]
            dst[dstIndex + k * 2] = v[0] * x + v[1] * y
            dst[dstIndex + k * 2 + 1] = v[3] * x + v[4] * y
        }
    }

    fun mapVectors(dst: FloatArray, src: FloatArray) = mapVectors(dst, 0, src, 0, src.size shr 1)
    fun mapVectors(vecs: FloatArray) = mapVectors(vecs, 0, vecs, 0, vecs.size shr 1)

    fun mapRect(dst: RectF, src: RectF): Boolean {
        val p = floatArrayOf(src.left, src.top, src.right, src.top, src.right, src.bottom, src.left, src.bottom)
        mapPoints(p)
        dst.set(minOf(minOf(p[0], p[2]), minOf(p[4], p[6])), minOf(minOf(p[1], p[3]), minOf(p[5], p[7])),
            maxOf(maxOf(p[0], p[2]), maxOf(p[4], p[6])), maxOf(maxOf(p[1], p[3]), maxOf(p[5], p[7])))
        return rectStaysRect()
    }

    fun mapRect(rect: RectF): Boolean = mapRect(rect, rect)
    fun mapRadius(radius: Float): Float {
        val d0 = floatArrayOf(radius, 0f); val d1 = floatArrayOf(0f, radius)
        mapVectors(d0); mapVectors(d1)
        return sqrt(sqrt(d0[0] * d0[0] + d0[1] * d0[1]) * sqrt(d1[0] * d1[0] + d1[1] * d1[1]))
    }

    fun getValues(values: FloatArray) { v.copyInto(values, 0, 0, 9) }
    fun setValues(values: FloatArray) { values.copyInto(v, 0, 0, 9) }

    internal fun toSkia(): org.jetbrains.skia.Matrix33 = org.jetbrains.skia.Matrix33(*v)

    internal fun setFrom(m: org.jetbrains.skia.Matrix33) { m.mat.copyInto(v) }

    override fun equals(other: Any?): Boolean = other is Matrix && v.contentEquals(other.v)
    override fun hashCode(): Int = v.contentHashCode()
    override fun toString(): String = "Matrix{${v.joinToString(", ")}}"

    companion object {
        const val MSCALE_X = 0
        const val MSKEW_X = 1
        const val MTRANS_X = 2
        const val MSKEW_Y = 3
        const val MSCALE_Y = 4
        const val MTRANS_Y = 5
        const val MPERSP_0 = 6
        const val MPERSP_1 = 7
        const val MPERSP_2 = 8
        val IDENTITY_MATRIX: Matrix = Matrix()
    }
}
