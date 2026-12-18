package libri.ios

import android.content.DroidContext
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.VectorDrawable
import libri.app.R
import libri.app.RTable
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The generated table (libri.app.R / RTable, from app/src/main/res/drawable) against droid's VectorDrawable. */
class VectorAllDrawablesTest {
    @AfterTest fun reset() { Resources.provider = null }

    @Test
    fun everyAppDrawableInflatesAndDrawsAtItsIntrinsicSize() {
        RTable.register()
        val context = DroidContext()
        assertTrue(RTable.drawableNames.size >= 60, "the table has every drawable: ${RTable.drawableNames.size}")
        for ((id, name) in RTable.drawableNames) {
            val d = context.getDrawable(id)
            assertNotNull(d, name)
            assertTrue(d is VectorDrawable, "$name is a vector")
            val w = d.intrinsicWidth
            val h = d.intrinsicHeight
            assertTrue(w > 0 && h > 0, "$name has a size: ${w}x$h")
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, w, h)
            d.draw(Canvas(bitmap))
            var ink = 0
            for (y in 0 until h) for (x in 0 until w) if (bitmap.getPixel(x, y) ushr 24 != 0) ink++
            assertTrue(ink > 0, "$name draws pixels at ${w}x$h")
        }
    }

    @Test
    fun idsAreUniqueAndResolveThroughResources() {
        RTable.register()
        val context = DroidContext()
        assertEquals(RTable.drawableNames.size, RTable.drawableNames.keys.toSet().size)
        val d = context.resources.getDrawable(R.drawable.ic_check, null)
        assertTrue(d is VectorDrawable)
        assertEquals("ic_check", RTable.drawableNames[R.drawable.ic_check])
        val tinted = context.getDrawable(R.drawable.ic_check)!!.mutate()
        tinted.setTint(android.graphics.Color.RED)
        tinted.setBounds(0, 0, 48, 48)
        val b = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        tinted.draw(Canvas(b))
        var red = 0
        for (y in 0 until 48) for (x in 0 until 48) if (b.getPixel(x, y) == android.graphics.Color.RED) red++
        assertTrue(red > 20, "the tint colors the stroke: $red")
    }
}
