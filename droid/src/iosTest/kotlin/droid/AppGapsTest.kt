package droid

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.text.TextRunShaper
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Android APIs the app's shared sources needed beyond the views: shaped runs, glyph drawing, picture decoding, Uri. */
class AppGapsTest {
    private fun png(w: Int, h: Int, color: Int): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawColor(color)
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test
    fun shapedRunHasGlyphsPositionsAndAdvances() {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.textSize = 40f }
        val text = "Hello".toCharArray()
        val run = TextRunShaper.shapeTextRun(text, 0, 5, 0, 5, 0f, 0f, false, paint)
        assertEquals(5, run.glyphCount())
        assertTrue(run.advance > 40f)
        for (i in 1 until 5) assertTrue(run.getGlyphX(i) > run.getGlyphX(i - 1))
        assertEquals(run.getFont(0).sourceIdentifier, run.getFont(1).sourceIdentifier)
        val advances = FloatArray(5)
        val total = paint.getTextRunAdvances(text, 0, 5, 0, 5, false, advances, 0)
        assertEquals(run.advance, total, 0.01f)
        assertEquals(total, advances.sum(), 0.01f)
    }

    @Test
    fun glyphsDrawnByIdLeaveInk() {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.textSize = 40f; it.color = Color.BLACK }
        val run = TextRunShaper.shapeTextRun("H".toCharArray(), 0, 1, 0, 1, 0f, 0f, false, paint)
        val bitmap = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.drawGlyphs(intArrayOf(run.getGlyphId(0)), 0, floatArrayOf(10f, 45f), 0, 1, run.getFont(0), paint)
        val pixels = IntArray(60 * 60)
        bitmap.getPixels(pixels, 0, 60, 0, 0, 60, 60)
        assertTrue(pixels.any { it != Color.WHITE })
    }

    @Test
    fun imageDecoderReadsSizeThenPixelsAndHonorsTargetSize() {
        val bytes = png(40, 20, Color.RED)
        var seen: IntArray? = null
        val full = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { _, info, _ -> seen = intArrayOf(info.size.width, info.size.height) }
        assertEquals(40, seen!![0]); assertEquals(20, seen!![1])
        assertEquals(40, full.width)
        val small = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, _, _ -> d.setTargetSize(10, 5) }
        assertEquals(10, small.width); assertEquals(5, small.height)
        assertEquals(Color.RED, small.getPixel(2, 2))
        class Stop : RuntimeException()
        var stopped = false
        try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { _, _, _ -> throw Stop() } } catch (e: Stop) { stopped = true }
        assertTrue(stopped)
    }

    @Test
    fun regionDecoderCutsAndReduces() {
        val bytes = png(64, 32, Color.BLUE)
        val d = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        assertEquals(64, d.width)
        val part = assertNotNull(d.decodeRegion(Rect(0, 0, 32, 32), BitmapFactory.Options().also { it.inSampleSize = 2 }))
        assertEquals(16, part.width)
        assertEquals(Color.BLUE, part.getPixel(3, 3))
        d.recycle()
        assertTrue(d.isRecycled)
    }

    @Test
    fun uriSplitsIntoParts() {
        val u = Uri.parse("content://com.android.providers/tree/primary%3ABooks/document/a%20b.epub?x=1#top")
        assertEquals("content", u.scheme)
        assertEquals("com.android.providers", u.authority)
        assertEquals(listOf("tree", "primary:Books", "document", "a b.epub"), u.pathSegments)
        assertEquals("a b.epub", u.lastPathSegment)
        assertEquals("1", u.getQueryParameter("x"))
        assertEquals("top", u.fragment)
        val f = Uri.parse("/tmp/a.epub")
        assertNull(f.scheme)
        assertEquals("/tmp/a.epub", f.path)
        assertNotEquals(u, f)
    }

    /**
     * A colored mesh as Android draws it (the Curl's paper back is one): with no shader the vertex colors show as they
     * are, whatever the paint's color; with a shader they modulate it.
     */
    @Test
    fun vertexColorsShowAsTheyAreWithNoShaderAndModulateOne() {
        val verts = floatArrayOf(0f, 0f, 8f, 0f, 0f, 8f, 8f, 8f)
        val strip = Canvas.VertexMode.TRIANGLE_STRIP
        val red = IntArray(4) { Color.RED }
        val plain = bitmap(8, 8, Color.WHITE)
        // The paint's own color (black, as a new Paint's) does not tint the mesh.
        Canvas(plain).drawVertices(strip, 8, verts, 0, null, 0, red, 0, null, 0, 0, Paint())
        assertEquals(Color.RED, plain.getPixel(4, 4))

        val green = bitmap(8, 8, Color.GREEN)
        val shaded = bitmap(8, 8, Color.WHITE)
        val white = IntArray(4) { Color.WHITE }
        val texs = floatArrayOf(0f, 0f, 8f, 0f, 0f, 8f, 8f, 8f)
        val paint = Paint().apply { shader = android.graphics.BitmapShader(green, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP) }
        Canvas(shaded).drawVertices(strip, 8, verts, 0, texs, 0, white, 0, null, 0, 0, paint)
        assertEquals(Color.GREEN, shaded.getPixel(4, 4))
        val dimmed = bitmap(8, 8, Color.WHITE)
        Canvas(dimmed).drawVertices(strip, 8, verts, 0, texs, 0, IntArray(4) { Color.BLACK }, 0, null, 0, 0, paint)
        assertEquals(Color.BLACK, dimmed.getPixel(4, 4))
    }
}
