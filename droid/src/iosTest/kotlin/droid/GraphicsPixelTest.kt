package droid

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GraphicsPixelTest {
    private fun plain() = Paint().apply { isAntiAlias = false }

    @Test fun fillRectIsExact() {
        val b = bitmap(10, 10)
        Canvas(b).drawRect(2f, 3f, 6f, 8f, plain().apply { color = Color.RED })
        assertEquals(Color.RED, b.getPixel(2, 3))
        assertEquals(Color.RED, b.getPixel(5, 7))
        assertEquals(Color.TRANSPARENT, b.getPixel(6, 3))
        assertEquals(Color.TRANSPARENT, b.getPixel(1, 3))
        assertEquals(Color.TRANSPARENT, b.getPixel(2, 8))
        assertEquals(4 * 5, inked(b))
    }

    @Test fun alphaBlendsOverBackground() {
        val b = bitmap(4, 4, Color.WHITE)
        Canvas(b).drawRect(0f, 0f, 4f, 4f, plain().apply { color = Color.BLACK; alpha = 128 })
        assertColor(Color.argb(255, 127, 127, 127), b.getPixel(1, 1), 2)
    }

    @Test fun strokeAndPathAreDrawn() {
        val b = bitmap(20, 20)
        val path = Path().apply { moveTo(2f, 10f); lineTo(18f, 10f) }
        Canvas(b).drawPath(path, plain().apply { color = Color.BLUE; style = Paint.Style.STROKE; strokeWidth = 4f })
        assertEquals(Color.BLUE, b.getPixel(10, 9))
        assertEquals(Color.BLUE, b.getPixel(10, 11))
        assertEquals(Color.TRANSPARENT, b.getPixel(10, 5))
    }

    @Test fun pathFillTypeEvenOddMakesAHole() {
        val b = bitmap(20, 20)
        val p = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(RectF(0f, 0f, 20f, 20f), Path.Direction.CW)
            addRect(RectF(5f, 5f, 15f, 15f), Path.Direction.CW)
        }
        Canvas(b).drawPath(p, plain().apply { color = Color.GREEN })
        assertEquals(Color.GREEN, b.getPixel(1, 1))
        assertEquals(Color.TRANSPARENT, b.getPixel(10, 10))
    }

    @Test fun pathOpUnionAndOffset() {
        val a = Path().apply { addRect(0f, 0f, 5f, 5f, Path.Direction.CW) }
        val c = Path().apply { addRect(4f, 0f, 10f, 5f, Path.Direction.CW) }
        assertTrue(a.op(c, Path.Op.UNION))
        val bounds = RectF()
        a.computeBounds(bounds, true)
        assertEquals(0f, bounds.left)
        assertEquals(10f, bounds.right)
        val moved = Path()
        a.offset(3f, 4f, moved)
        moved.computeBounds(bounds, true)
        assertEquals(3f, bounds.left)
        assertEquals(4f, bounds.top)
    }

    @Test fun translateScaleClipAndSaveRestore() {
        val b = bitmap(20, 20)
        val c = Canvas(b)
        c.save()
        c.translate(10f, 10f)
        c.scale(2f, 2f)
        c.drawRect(0f, 0f, 3f, 3f, plain().apply { color = Color.RED })
        c.restore()
        assertEquals(Color.RED, b.getPixel(15, 15))
        assertEquals(Color.TRANSPARENT, b.getPixel(17, 17))
        assertEquals(Color.TRANSPARENT, b.getPixel(9, 9))
        c.save()
        c.clipRect(0f, 0f, 4f, 4f)
        c.drawColor(Color.GREEN)
        c.restore()
        assertEquals(Color.GREEN, b.getPixel(2, 2))
        assertEquals(Color.TRANSPARENT, b.getPixel(6, 2))
    }

    @Test fun clipOutRectLeavesTheHole() {
        val b = bitmap(10, 10)
        val c = Canvas(b)
        c.clipOutRect(3f, 3f, 7f, 7f)
        c.drawColor(Color.RED)
        assertEquals(Color.RED, b.getPixel(1, 1))
        assertEquals(Color.TRANSPARENT, b.getPixel(5, 5))
    }

    @Test fun linearGradientRunsFromOneColorToTheOther() {
        val b = bitmap(100, 4)
        val p = plain().apply { shader = LinearGradient(0f, 0f, 100f, 0f, Color.BLACK, Color.WHITE, Shader.TileMode.CLAMP) }
        Canvas(b).drawRect(0f, 0f, 100f, 4f, p)
        assertTrue(Color.red(b.getPixel(2, 1)) < 15)
        assertTrue(Color.red(b.getPixel(97, 1)) > 240)
        assertColor(Color.rgb(128, 128, 128), b.getPixel(50, 1), 6)
    }

    @Test fun radialGradientIsCentered() {
        val b = bitmap(41, 41)
        val p = plain().apply { shader = RadialGradient(20f, 20f, 20f, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP) }
        Canvas(b).drawRect(0f, 0f, 41f, 41f, p)
        assertTrue(Color.red(b.getPixel(20, 20)) > 240)
        assertTrue(Color.red(b.getPixel(0, 0)) < 15)
    }

    @Test fun bitmapShaderTilesAndHonorsLocalMatrix() {
        val tile = bitmap(2, 1)
        tile.setPixel(0, 0, Color.RED)
        tile.setPixel(1, 0, Color.BLUE)
        val s = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val b = bitmap(8, 2)
        Canvas(b).drawRect(0f, 0f, 8f, 2f, plain().apply { shader = s })
        assertEquals(Color.RED, b.getPixel(0, 0))
        assertEquals(Color.BLUE, b.getPixel(1, 0))
        assertEquals(Color.RED, b.getPixel(4, 1))
        assertEquals(Color.BLUE, b.getPixel(7, 1))
        s.setLocalMatrix(Matrix().apply { setTranslate(1f, 0f) })
        val b2 = bitmap(8, 2)
        Canvas(b2).drawRect(0f, 0f, 8f, 2f, plain().apply { shader = s })
        assertEquals(Color.BLUE, b2.getPixel(0, 0))
        assertEquals(Color.RED, b2.getPixel(1, 0))
    }

    @Test fun colorMatrixFilterSwapsChannelsAndScalesTranslationBy255() {
        val swap = ColorMatrix(floatArrayOf(
            0f, 0f, 1f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            1f, 0f, 0f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ))
        val b = bitmap(2, 2)
        Canvas(b).drawRect(0f, 0f, 2f, 2f, plain().apply { color = Color.RED; colorFilter = ColorMatrixColorFilter(swap) })
        assertEquals(Color.BLUE, b.getPixel(0, 0))
        // Android's translation column is 0..255: a +100 on green over black gives 100.
        val lift = ColorMatrix(floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 100f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ))
        val c = bitmap(2, 2)
        Canvas(c).drawRect(0f, 0f, 2f, 2f, plain().apply { color = Color.BLACK; colorFilter = ColorMatrixColorFilter(lift) })
        assertColor(Color.rgb(0, 100, 0), c.getPixel(0, 0), 2)
    }

    @Test fun saturationZeroGivesGray() {
        val m = ColorMatrix().apply { setSaturation(0f) }
        val b = bitmap(2, 2)
        Canvas(b).drawRect(0f, 0f, 2f, 2f, plain().apply { color = Color.RED; colorFilter = ColorMatrixColorFilter(m) })
        val px = b.getPixel(0, 0)
        assertEquals(Color.red(px), Color.green(px))
        assertEquals(Color.green(px), Color.blue(px))
        assertTrue(Color.red(px) in 50..90)
    }

    @Test fun lightingColorFilterMultipliesAndAdds() {
        val b = bitmap(2, 2)
        Canvas(b).drawRect(0f, 0f, 2f, 2f, plain().apply {
            color = Color.rgb(200, 200, 200)
            colorFilter = LightingColorFilter(Color.rgb(128, 255, 0), Color.rgb(0, 0, 50))
        })
        assertColor(Color.rgb(100, 200, 50), b.getPixel(0, 0), 3)
    }

    @Test fun porterDuffModesOnTheCanvas() {
        // DST_IN inside the rect: kept where the source is opaque, cleared where it is transparent; outside the rect untouched.
        val b = bitmap(10, 10, Color.RED)
        val c0 = Canvas(b)
        c0.drawRect(0f, 0f, 3f, 10f, plain().apply { color = Color.BLACK; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        c0.drawRect(3f, 0f, 6f, 10f, plain().apply { color = Color.TRANSPARENT; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        assertEquals(Color.RED, b.getPixel(1, 5))
        assertEquals(Color.TRANSPARENT, b.getPixel(4, 5))
        assertEquals(Color.RED, b.getPixel(8, 5))
        // CLEAR
        val c = bitmap(4, 4, Color.RED)
        Canvas(c).drawRect(1f, 1f, 3f, 3f, plain().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        assertEquals(Color.TRANSPARENT, c.getPixel(2, 2))
        assertEquals(Color.RED, c.getPixel(0, 0))
        // SRC_OVER default, and MULTIPLY.
        val d = bitmap(2, 2, Color.rgb(200, 100, 50))
        Canvas(d).drawRect(0f, 0f, 2f, 2f, plain().apply { color = Color.rgb(128, 255, 0); xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) })
        assertColor(Color.rgb(100, 100, 0), d.getPixel(0, 0), 3)
    }

    @Test fun blendModeOnPaintAndDrawColor() {
        val b = bitmap(4, 4, Color.WHITE)
        Canvas(b).drawColor(Color.rgb(128, 0, 0), BlendMode.MULTIPLY)
        assertColor(Color.rgb(128, 0, 0), b.getPixel(1, 1), 2)
        val c = bitmap(4, 4, Color.WHITE)
        Canvas(c).drawRect(0f, 0f, 4f, 4f, plain().apply { color = Color.BLACK; blendMode = BlendMode.CLEAR })
        assertEquals(Color.TRANSPARENT, c.getPixel(1, 1))
    }

    @Test fun saveLayerAlphaDrawsTheLayerTranslucent() {
        val b = bitmap(4, 4, Color.WHITE)
        val c = Canvas(b)
        c.saveLayerAlpha(0f, 0f, 4f, 4f, 128)
        c.drawColor(Color.BLACK)
        c.restore()
        assertColor(Color.rgb(127, 127, 127), b.getPixel(1, 1), 3)
    }

    @Test fun bitmapDrawAndGetSetPixels() {
        val src = bitmap(4, 4)
        src.setPixel(1, 1, Color.GREEN)
        val dst = bitmap(8, 8)
        Canvas(dst).drawBitmap(src, 2f, 2f, null)
        assertEquals(Color.GREEN, dst.getPixel(3, 3))
        assertEquals(Color.TRANSPARENT, dst.getPixel(0, 0))
        val px = IntArray(16)
        src.getPixels(px, 0, 4, 0, 0, 4, 4)
        assertEquals(Color.GREEN, px[1 * 4 + 1])
        val copy = src.copy(Bitmap.Config.ARGB_8888, true)!!
        copy.setPixel(0, 0, Color.RED)
        assertEquals(Color.TRANSPARENT, src.getPixel(0, 0))
        assertEquals(Color.RED, copy.getPixel(0, 0))
        src.eraseColor(Color.BLUE)
        assertEquals(Color.BLUE, src.getPixel(3, 3))
    }

    @Test fun matrixMapsPointsAndInverts() {
        val m = Matrix().apply { postScale(2f, 3f); postTranslate(10f, 20f) }
        val pts = floatArrayOf(1f, 1f)
        m.mapPoints(pts)
        assertEquals(12f, pts[0])
        assertEquals(23f, pts[1])
        val inv = Matrix()
        assertTrue(m.invert(inv))
        inv.mapPoints(pts)
        assertEquals(1f, pts[0], 1e-4f)
        assertEquals(1f, pts[1], 1e-4f)
        val r = RectF(0f, 0f, 1f, 1f)
        m.mapRect(r)
        assertEquals(RectF(10f, 20f, 12f, 23f), r)
    }

    @Test fun cornerAndDashPathEffectsDraw() {
        val b = bitmap(40, 6)
        val line = Path().apply { moveTo(0f, 3f); lineTo(40f, 3f) }
        Canvas(b).drawPath(line, plain().apply {
            color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 4f), 0f)
        })
        assertEquals(Color.BLACK, b.getPixel(2, 3))
        assertEquals(Color.TRANSPARENT, b.getPixel(6, 3))
        assertEquals(Color.BLACK, b.getPixel(10, 3))
    }

    @Test fun antiAliasedCircleHasPartialEdge() {
        val b = bitmap(20, 20)
        Canvas(b).drawCircle(10f, 10f, 6.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
        assertEquals(Color.BLACK, b.getPixel(10, 10))
        var partial = 0
        for (x in 0 until 20) for (y in 0 until 20) { val a = Color.alpha(b.getPixel(x, y)); if (a in 10..245) partial++ }
        assertTrue(partial > 8, "an anti-aliased edge has partial coverage pixels, got $partial")
    }
}
