package droid

import android.content.Context
import android.content.DroidContext
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A view with a layer (the shelf's sort row) is drawn into a surface of its own size on Android, so its `drawColor` fills
 * only the view, even in a parent that does not clip its children.
 */
class LayerClipTest {
    private class Paper(context: Context, private val color: Int) : View(context) {
        override fun onDraw(canvas: Canvas) { canvas.drawColor(color) }
    }

    private class Loose(context: Context) : ViewGroup(context) {
        init { clipChildren = false }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            getChildAt(0).layout(0, 0, 100, 100)
            getChildAt(1).layout(0, 0, 100, 20)
        }
    }

    private fun pixelBelowTheSecondView(layer: Int): Int {
        val context = DroidContext()
        val group = Loose(context)
        val cells = Paper(context, Color.RED)
        val row = Paper(context, Color.BLUE).also { it.setLayerType(layer, null) }
        group.addView(cells)
        group.addView(row)
        group.layout(0, 0, 100, 100)
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        group.draw(Canvas(bitmap))
        return bitmap.getPixel(50, 60)
    }

    @Test
    fun aLayerViewDoesNotPaintBeyondItsBounds() {
        assertEquals(Color.RED, pixelBelowTheSecondView(View.LAYER_TYPE_HARDWARE))
    }

    @Test
    fun withoutALayerAnUnclippedViewPaintsOverItsNeighbours() {
        assertEquals(Color.BLUE, pixelBelowTheSecondView(View.LAYER_TYPE_NONE))
    }
}
