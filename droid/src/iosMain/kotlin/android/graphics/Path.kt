package android.graphics

import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.PathFillMode
import org.jetbrains.skia.PathOp
import org.jetbrains.skia.RRect

internal fun RectF.toSkia(): org.jetbrains.skia.Rect = org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom)
internal fun Rect.toSkiaF(): org.jetbrains.skia.Rect = org.jetbrains.skia.Rect.makeLTRB(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

/** Backed by a Skia path. */
class Path() {
    internal var sk: org.jetbrains.skia.Path = org.jetbrains.skia.Path()

    constructor(src: Path?) : this() { if (src != null) set(src) }

    enum class Direction(val nativeInt: Int) { CW(1), CCW(2) }
    enum class FillType(val nativeInt: Int) { WINDING(0), EVEN_ODD(1), INVERSE_WINDING(2), INVERSE_EVEN_ODD(3) }
    enum class Op { DIFFERENCE, INTERSECT, UNION, XOR, REVERSE_DIFFERENCE }

    private fun Direction.sk() = if (this == Direction.CW) PathDirection.CLOCKWISE else PathDirection.COUNTER_CLOCKWISE

    fun reset() { sk.reset() }
    fun rewind() { sk.rewind() }
    fun set(src: Path) {
        if (src === this) return
        val keep = src.fillType
        sk.reset()
        sk.addPath(src.sk, false)
        fillType = keep
    }

    fun isEmpty(): Boolean = sk.isEmpty
    fun isConvex(): Boolean = sk.isConvex
    fun isRect(rect: RectF?): Boolean {
        val r = sk.isRect ?: return false
        rect?.set(r.left, r.top, r.right, r.bottom)
        return true
    }

    var fillType: FillType
        get() = when (sk.fillMode) {
            PathFillMode.WINDING -> FillType.WINDING
            PathFillMode.EVEN_ODD -> FillType.EVEN_ODD
            PathFillMode.INVERSE_WINDING -> FillType.INVERSE_WINDING
            PathFillMode.INVERSE_EVEN_ODD -> FillType.INVERSE_EVEN_ODD
        }
        set(value) {
            sk.fillMode = when (value) {
                FillType.WINDING -> PathFillMode.WINDING
                FillType.EVEN_ODD -> PathFillMode.EVEN_ODD
                FillType.INVERSE_WINDING -> PathFillMode.INVERSE_WINDING
                FillType.INVERSE_EVEN_ODD -> PathFillMode.INVERSE_EVEN_ODD
            }
        }

    fun getFillType(): FillType = fillType
    fun setFillType(ft: FillType) { fillType = ft }
    fun isInverseFillType(): Boolean = sk.fillMode.isInverse
    fun toggleInverseFillType() { sk.fillMode = sk.fillMode.inverse() }

    fun moveTo(x: Float, y: Float) { sk.moveTo(x, y) }
    fun rMoveTo(dx: Float, dy: Float) { sk.rMoveTo(dx, dy) }
    fun lineTo(x: Float, y: Float) { sk.lineTo(x, y) }
    fun rLineTo(dx: Float, dy: Float) { sk.rLineTo(dx, dy) }
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) { sk.quadTo(x1, y1, x2, y2) }
    fun rQuadTo(dx1: Float, dy1: Float, dx2: Float, dy2: Float) { sk.rQuadTo(dx1, dy1, dx2, dy2) }
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { sk.cubicTo(x1, y1, x2, y2, x3, y3) }
    fun rCubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { sk.rCubicTo(x1, y1, x2, y2, x3, y3) }
    fun close() { sk.closePath() }

    fun arcTo(oval: RectF, startAngle: Float, sweepAngle: Float, forceMoveTo: Boolean) { sk.arcTo(oval.toSkia(), startAngle, sweepAngle, forceMoveTo) }
    fun arcTo(oval: RectF, startAngle: Float, sweepAngle: Float) { sk.arcTo(oval.toSkia(), startAngle, sweepAngle, false) }
    fun arcTo(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, forceMoveTo: Boolean) {
        sk.arcTo(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), startAngle, sweepAngle, forceMoveTo)
    }

    fun addRect(rect: RectF, dir: Direction) { sk.addRect(rect.toSkia(), dir.sk()) }
    fun addRect(left: Float, top: Float, right: Float, bottom: Float, dir: Direction) {
        sk.addRect(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), dir.sk())
    }

    fun addOval(oval: RectF, dir: Direction) { sk.addOval(oval.toSkia(), dir.sk()) }
    fun addOval(left: Float, top: Float, right: Float, bottom: Float, dir: Direction) {
        sk.addOval(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), dir.sk())
    }

    fun addCircle(x: Float, y: Float, radius: Float, dir: Direction) { sk.addCircle(x, y, radius, dir.sk()) }
    fun addArc(oval: RectF, startAngle: Float, sweepAngle: Float) { sk.addArc(oval.toSkia(), startAngle, sweepAngle) }
    fun addArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float) {
        sk.addArc(org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom), startAngle, sweepAngle)
    }

    fun addRoundRect(rect: RectF, rx: Float, ry: Float, dir: Direction) {
        sk.addRRect(RRect.makeLTRB(rect.left, rect.top, rect.right, rect.bottom, rx, ry), dir.sk())
    }

    fun addRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, dir: Direction) {
        sk.addRRect(RRect.makeLTRB(left, top, right, bottom, rx, ry), dir.sk())
    }

    /** `radii`: 8 values, an x and a y for the top left, top right, bottom right and bottom left corners. */
    fun addRoundRect(rect: RectF, radii: FloatArray, dir: Direction) {
        if (rect.isEmpty()) return
        require(radii.size >= 8) { "radii[] needs 8 values" }
        sk.addRRect(RRect.makeComplexLTRB(rect.left, rect.top, rect.right, rect.bottom, radii.copyOf(8)), dir.sk())
    }

    fun addRoundRect(left: Float, top: Float, right: Float, bottom: Float, radii: FloatArray, dir: Direction) {
        addRoundRect(RectF(left, top, right, bottom), radii, dir)
    }

    fun addPath(src: Path, dx: Float, dy: Float) { sk.addPath(src.sk, dx, dy, false) }
    fun addPath(src: Path) { sk.addPath(src.sk, false) }
    fun addPath(src: Path, matrix: Matrix) { sk.addPath(src.sk, matrix.toSkia(), false) }

    fun offset(dx: Float, dy: Float, dst: Path?) {
        if (dst == null) { sk.offset(dx, dy, null) } else {
            val copy = sk.offset(dx, dy, null)
            dst.sk = copy
        }
    }

    fun offset(dx: Float, dy: Float) { sk.offset(dx, dy, null) }

    fun transform(matrix: Matrix, dst: Path?) {
        if (dst == null) sk.transform(matrix.toSkia(), true) else {
            val t = org.jetbrains.skia.Path()
            t.addPath(sk, matrix.toSkia(), false)
            t.fillMode = sk.fillMode
            dst.sk = t
        }
    }

    fun transform(matrix: Matrix) { sk.transform(matrix.toSkia(), true) }

    fun computeBounds(bounds: RectF, exact: Boolean) {
        val r = if (exact) sk.computeTightBounds() else sk.bounds
        bounds.set(r.left, r.top, r.right, r.bottom)
    }

    fun op(path: Path, op: Op): Boolean = op(this, path, op)

    fun op(path1: Path, path2: Path, op: Op): Boolean {
        val kind = when (op) {
            Op.DIFFERENCE -> PathOp.DIFFERENCE
            Op.INTERSECT -> PathOp.INTERSECT
            Op.UNION -> PathOp.UNION
            Op.XOR -> PathOp.XOR
            Op.REVERSE_DIFFERENCE -> PathOp.REVERSE_DIFFERENCE
        }
        val r = org.jetbrains.skia.Path.makeCombining(path1.sk, path2.sk, kind) ?: return false
        sk = r
        return true
    }

    fun incReserve(extraPtCount: Int) { sk.incReserve(extraPtCount) }
}
