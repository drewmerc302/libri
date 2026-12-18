package droid

import android.content.DroidContext
import android.content.res.ResourceProvider
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.VectorDrawable
import android.graphics.drawable.VectorDrawable.Group
import android.graphics.drawable.VectorDrawable.PathNode
import kotlin.test.Test
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VectorDrawableTest {
    private fun data(vararg nodes: VectorDrawable.Node, vw: Float = 24f, vh: Float = 24f, wDp: Float = 24f, hDp: Float = 24f, alpha: Float = 1f) =
        VectorDrawable.Data("t", wDp, hDp, vw, vh, Group(children = nodes.toList()), alpha)

    private val square = PathNode("M4 4h16v16H4z", fillColor = Color.RED)

    private fun render(d: Drawable, w: Int = d.intrinsicWidth, h: Int = d.intrinsicHeight): Bitmap {
        val b = bitmap(w, h)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(b))
        return b
    }

    @AfterTest fun reset() { Resources.provider = null }

    @Test
    fun intrinsicSizeIsTheDpSizeTimesDensity() {
        val res = DroidContext().resources
        val d = VectorDrawable(data(square, wDp = 24f, hDp = 20f), res)
        val density = res.displayMetrics.density
        assertEquals((24 * density + 0.5f).toInt(), d.intrinsicWidth)
        assertEquals((20 * density + 0.5f).toInt(), d.intrinsicHeight)
    }

    @Test
    fun aFilledPathFillsItsShapeOnly() {
        val b = render(VectorDrawable(data(square)), 24, 24)
        assertEquals(Color.RED, b.getPixel(12, 12))
        assertEquals(0, b.getPixel(1, 1) ushr 24, "outside the path stays clear")
        assertEquals(0, b.getPixel(22, 22) ushr 24)
    }

    @Test
    fun theViewportScalesToTheBounds() {
        val d = VectorDrawable(data(square))
        val b = render(d, 96, 96)
        assertEquals(Color.RED, b.getPixel(48, 48))
        assertEquals(Color.RED, b.getPixel(20, 20), "the 4..20 square becomes 16..80")
        assertEquals(0, b.getPixel(8, 8) ushr 24)
        assertEquals(0, b.getPixel(90, 90) ushr 24)
        // A viewport that is not the dp size maps the same way.
        val half = VectorDrawable(data(PathNode("M0 0h12v12H0z", fillColor = Color.BLUE), vw = 24f, vh = 24f))
        val h = render(half, 48, 48)
        assertEquals(Color.BLUE, h.getPixel(10, 10))
        assertEquals(0, h.getPixel(40, 40) ushr 24)
    }

    @Test
    fun aStrokedPathDrawsALineOfItsWidth() {
        val line = PathNode("M4 12h16", strokeColor = Color.BLACK, strokeWidth = 4f)
        val b = render(VectorDrawable(data(line)), 24, 24)
        assertEquals(Color.BLACK, b.getPixel(12, 12))
        assertEquals(Color.BLACK, b.getPixel(12, 10))
        assertEquals(0, b.getPixel(12, 6) ushr 24)
        assertEquals(0, b.getPixel(2, 12) ushr 24, "a butt cap stops at the end")
        val round = PathNode("M6 12h12", strokeColor = Color.BLACK, strokeWidth = 4f, strokeLineCap = 1)
        val r = render(VectorDrawable(data(round)), 24, 24)
        assertTrue(r.getPixel(5, 12) ushr 24 > 100, "a round cap reaches past the end")
        val sq = PathNode("M6 12h12", strokeColor = Color.BLACK, strokeWidth = 4f, strokeLineCap = 2)
        assertTrue(render(VectorDrawable(data(sq)), 24, 24).getPixel(5, 10) ushr 24 > 200, "a square cap is square")
    }

    @Test
    fun evenOddCutsAHole() {
        val ring = "M2 2h20v20H2z M8 8h8v8H8z"
        val nz = render(VectorDrawable(data(PathNode(ring, fillColor = Color.RED))), 24, 24)
        assertEquals(Color.RED, nz.getPixel(12, 12), "same winding fills the middle")
        val eo = render(VectorDrawable(data(PathNode(ring, fillColor = Color.RED, evenOdd = true))), 24, 24)
        assertEquals(0, eo.getPixel(12, 12) ushr 24)
        assertEquals(Color.RED, eo.getPixel(4, 4))
    }

    @Test
    fun aGroupTranslatesScalesAndRotates() {
        val dot = PathNode("M0 0h4v4H0z", fillColor = Color.RED)
        val moved = VectorDrawable(data(Group(translateX = 10f, translateY = 6f, children = listOf(dot))))
        val m = render(moved, 24, 24)
        assertEquals(Color.RED, m.getPixel(12, 8))
        assertEquals(0, m.getPixel(2, 2) ushr 24)

        val scaled = VectorDrawable(data(Group(scaleX = 3f, scaleY = 3f, children = listOf(dot))))
        val s = render(scaled, 24, 24)
        assertEquals(Color.RED, s.getPixel(10, 10))
        assertEquals(0, s.getPixel(14, 14) ushr 24)

        // A bar along the top, turned a quarter about the center, ends up down the right side.
        val bar = PathNode("M2 2h20v4H2z", fillColor = Color.RED)
        val turned = VectorDrawable(data(Group(rotation = 90f, pivotX = 12f, pivotY = 12f, children = listOf(bar))))
        val t = render(turned, 24, 24)
        assertEquals(Color.RED, t.getPixel(20, 12), "right side")
        assertEquals(0, t.getPixel(12, 3) ushr 24, "no longer on top")
    }

    @Test
    fun tintAlphaAndBoundsApply() {
        val d = VectorDrawable(data(square))
        d.setTint(Color.GREEN)
        assertEquals(Color.GREEN, render(d, 24, 24).getPixel(12, 12))
        d.setTintList(null)
        d.setColorFilter(null)
        d.alpha = 128
        val a = render(d, 24, 24).getPixel(12, 12)
        assertTrue(a ushr 24 in 120..136, "half alpha: ${a ushr 24}")
        d.alpha = 255
        val big = render(d, 48, 48)
        assertEquals(Color.RED, big.getPixel(24, 24), "setBounds sets the size drawn")
        assertEquals(d, d.mutate())
    }

    @Test
    fun fillAndStrokeAlphaMultiplyTheColor() {
        val p = PathNode("M0 0h24v24H0z", fillColor = Color.BLACK, fillAlpha = 0.5f)
        val a = render(VectorDrawable(data(p)), 24, 24).getPixel(12, 12) ushr 24
        assertTrue(a in 120..136, "alpha $a")
    }

    @Test
    fun anUnparseablePathDrawsNothingWithoutThrowing() {
        val b = render(VectorDrawable(data(PathNode("not a path", fillColor = Color.RED))), 24, 24)
        assertEquals(0, inked(b))
    }

    @Test
    fun resourcesGetDrawableAsksTheProvider() {
        val res = DroidContext().resources
        assertFailsWith<Resources.NotFoundException> { res.getDrawable(0x7f080001) }
        val seen = ArrayList<Int>()
        Resources.provider = object : ResourceProvider {
            override fun getDrawable(id: Int, resources: Resources, theme: Resources.Theme?): Drawable? {
                seen.add(id)
                return if (id == 0x7f080001) VectorDrawable(data(square), resources) else null
            }
        }
        val d = res.getDrawable(0x7f080001, null)
        assertNotNull(d)
        assertTrue(d is VectorDrawable)
        assertEquals(Color.RED, render(d, 24, 24).getPixel(12, 12))
        val c = DroidContext()
        assertNotNull(c.getDrawable(0x7f080001), "Context.getDrawable goes the same way")
        assertFailsWith<Resources.NotFoundException> { res.getDrawable(0x7f0800ff) }
        assertEquals(listOf(0x7f080001, 0x7f080001, 0x7f0800ff), seen)
    }
}
