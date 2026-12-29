package droid

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AssetsAndTextTest {
    private val assets by lazy { AssetManager(Repo.assets) }

    /** The font files the app ships. */
    private val FONTS = 17

    @Test fun assetManagerListsAndOpens() {
        assertTrue(assets.list("licenses")!!.contains("OFL-Literata.txt"))
        assertTrue(assets.open("licenses/OFL-Literata.txt").readBytes().isNotEmpty())
        assertEquals(FONTS, assets.list("fonts")!!.size)
    }

    @Test fun decodeByteArrayAndInSampleSize() {
        val bytes = File("${Repo.root}/app/src/main/res/mipmap-xxxhdpi/icon_foreground.png").readBytes()
        val whole = assertNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        assertTrue(inked(whole) > 0)
        val half = BitmapFactory.Options().apply { inSampleSize = 2 }
        val b = assertNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, half))
        assertEquals(whole.width / 2, b.width)
    }

    @Test fun compressRoundTripsThroughEachFormat() {
        val src = bitmap(16, 16, Color.rgb(10, 200, 30))
        for (format in listOf(Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.WEBP_LOSSY)) {
            val out = java.io.ByteArrayOutputStream()
            assertTrue(src.compress(format, 95, out))
            val back = assertNotNull(BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size()))
            assertEquals(16, back.width)
            assertColor(Color.rgb(10, 200, 30), back.getPixel(8, 8), 6)
        }
    }

    @Test fun systemTypefacesMeasureAndDraw() {
        for (face in listOf(Typeface.DEFAULT, Typeface.SERIF, Typeface.MONOSPACE, Typeface.DEFAULT_BOLD, Typeface.SANS_SERIF)) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 24f; color = Color.BLACK }
            assertTrue(p.measureText("Hello") > 0f, "measureText with $face")
            val b = bitmap(120, 40)
            Canvas(b).drawText("Hello", 4f, 30f, p)
            assertTrue(inked(b) > 20, "drawing text with $face changes pixels")
        }
    }

    @Test fun measureTextScalesWithSizeAndWeight() {
        val p = Paint().apply { typeface = Typeface.DEFAULT; textSize = 20f }
        val w20 = p.measureText("Hello")
        p.textSize = 40f
        assertEquals(w20 * 2, p.measureText("Hello"), w20 * 0.08f)
        val m = p.fontMetrics
        assertTrue(m.ascent < 0f && m.descent > 0f)
        p.letterSpacing = 0.1f
        assertTrue(p.measureText("Hello") > w20 * 2)
    }

    @Test fun everyBundledFontLoadsAndRenders() {
        val names = assets.list("fonts")!!
        assertEquals(FONTS, names.size)
        for (name in names) {
            val face = assertNotNull(Typeface.createFromAsset(assets, "fonts/$name"), name)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 28f; color = Color.BLACK }
            assertTrue(p.measureText("Hello") > 0f, "$name measures")
            val b = bitmap(140, 44)
            Canvas(b).drawText("Hello", 4f, 32f, p)
            assertTrue(inked(b) > 30, "$name renders glyphs")
        }
    }

    @Test fun variableFontWeightChangesTheDrawing() {
        val light = Typeface.Builder(assets, "fonts/Literata.ttf").setFontVariationSettings("'wght' 200").build()!!
        val heavy = Typeface.Builder(assets, "fonts/Literata.ttf").setFontVariationSettings("'wght' 900").build()!!
        fun width(t: Typeface) = Paint().apply { typeface = t; textSize = 40f }.measureText("Hello")
        assertTrue(width(heavy) > width(light), "heavy ${width(heavy)} vs light ${width(light)}")
        val p = Paint().apply { typeface = Typeface.createFromAsset(assets, "fonts/Literata.ttf"); textSize = 40f; fontVariationSettings = "'wght' 900" }
        assertTrue(p.measureText("Hello") > width(light))
    }

    @Test fun fontFeatureSettingsAreAccepted() {
        val p = Paint().apply { typeface = Typeface.createFromAsset(assets, "fonts/Literata.ttf"); textSize = 30f; fontFeatureSettings = "'smcp' 1, 'liga' 0" }
        val b = bitmap(160, 44)
        Canvas(b).drawText("Hello", 4f, 32f, p)
        assertTrue(inked(b) > 30)
    }

    @Test fun filesFromTheDiskLoadToo() {
        val path = "${Repo.assets}/fonts/Lexend.ttf"
        assertTrue(File(path).exists())
        val t = Typeface.createFromFile(path)
        assertTrue(Paint().apply { typeface = t; textSize = 20f }.measureText("Hello") > 0f)
    }
}
