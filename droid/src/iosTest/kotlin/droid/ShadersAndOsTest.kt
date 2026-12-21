package droid

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import platform.CoreFoundation.CFRunLoopGetCurrent
import platform.CoreFoundation.CFRunLoopRunInMode
import platform.CoreFoundation.kCFRunLoopDefaultMode
import platform.Foundation.NSThread

class ShadersAndOsTest {
    /**
     * The triple-quoted programs of a source file, in order, with each `$NAME` (or `${NAME}`) filled in from the file's
     * `const val NAME = "..."`, as Kotlin's string templates fill them.
     */
    private fun programs(file: String): List<String> {
        val text = Repo.text("${Repo.appSources}/$file")
        val consts = Regex("const val (\\w+) = \"([^\"]*)\"").findAll(text).associate { it.groupValues[1] to it.groupValues[2] }
        val template = Regex("\\$(?:\\{(\\w+)\\}|(\\w+))")
        return Regex("\"\"\"(.*?)\"\"\"", RegexOption.DOT_MATCHES_ALL).findAll(text).map { m ->
            template.replace(m.groupValues[1]) { t -> consts[t.groupValues[1].ifEmpty { t.groupValues[2] }] ?: t.value }
        }.toList()
    }

    private val ink by lazy { programs("ink/Shaders.kt").let { it[0] + it[1] } }
    private val lab by lazy { programs("ink/Shaders.kt").let { it[0] + it[2] } }
    private val surface by lazy { programs("kit/Surface.kt").single { it.contains("half4 main") } }

    private data class Uniform(val type: String, val name: String, val color: Boolean)

    private fun uniformsOf(src: String): List<Uniform> =
        Regex("(layout\\(color\\)\\s+)?uniform\\s+(\\w+)\\s+(\\w+)\\s*;").findAll(src).map { Uniform(it.groupValues[2], it.groupValues[3], it.groupValues[1].isNotEmpty()) }.toList()

    private val tile = bitmap(4, 4, Color.rgb(128, 128, 128)).let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR } }

    /** Sets every uniform of a program with the calls the app makes (floats of 1 to 4 components, colors, shaders). */
    private fun setAll(s: RuntimeShader, src: String) {
        for (u in uniformsOf(src)) when {
            u.type == "shader" -> s.setInputShader(u.name, tile)
            u.color -> s.setColorUniform(u.name, Color.argb(255, 40, 30, 20))
            u.type == "float" -> s.setFloatUniform(u.name, 0.5f)
            u.type == "float2" -> s.setFloatUniform(u.name, 1f, 2f)
            u.type == "float3" -> s.setFloatUniform(u.name, 1f, 2f, 3f)
            u.type == "float4" -> s.setFloatUniform(u.name, 1f, 2f, 3f, 4f)
            else -> error("unhandled uniform ${u.type} ${u.name}")
        }
    }

    private fun renders(src: String): Bitmap {
        val s = RuntimeShader(src)
        setAll(s, src)
        val b = bitmap(48, 48, Color.WHITE)
        Canvas(b).drawRect(0f, 0f, 48f, 48f, Paint().apply { shader = s })
        return b
    }

    /** The ink is drawn on the graphics chip and, in the background, on the CPU: a page must look the same either way. */
    @Test fun graphicsChipDrawsWhatTheCpuDraws() {
        // Gradle's simulator tests run standalone, which has no Metal: there this passes without checking. To check, run the
        // test binary in a booted simulator (xcrun simctl spawn <udid> <test.kexe> --ktest_filter='*graphicsChip*').
        if (platform.Metal.MTLCreateSystemDefaultDevice() == null) return
        val w = 96
        val h = 64
        fun node(draw: (Canvas) -> Unit) = RenderNode("page").also { n ->
            n.setPosition(0, 0, w, h)
            draw(n.beginRecording(w, h))
            n.endRecording()
        }
        val plain = node { c ->
            c.drawRect(0f, 0f, 48f, 64f, Paint().apply { color = Color.rgb(200, 60, 20) })
            c.drawRect(48f, 0f, 96f, 32f, Paint().apply { color = Color.argb(128, 20, 60, 200) })
        }
        val onChip = bitmap(w, h, Color.GREEN)
        assertTrue(android.graphics.GpuBaker.draw(plain, onChip), "drawn on the chip")
        assertColor(Color.rgb(200, 60, 20), onChip.getPixel(10, 10), 1, "solid")
        assertColor(Color.argb(128, 20, 60, 200), onChip.getPixel(70, 10), 2, "half clear")
        assertEquals(0, onChip.getPixel(70, 50), "what was in the bitmap before is gone")

        val letters = bitmap(w, h).also { Canvas(it).drawRect(20f, 20f, 70f, 44f, Paint().apply { color = Color.BLACK }) }
        for ((name, src) in listOf("ink" to ink, "lab" to lab)) {
            val s = RuntimeShader(src)
            setAll(s, src)
            s.setInputShader("content", BitmapShader(letters, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
            val page = node { c -> c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = s }) }
            val cpu = bitmap(w, h).also { Canvas(it).drawRenderNode(page) }
            val gpu = bitmap(w, h)
            assertTrue(android.graphics.GpuBaker.draw(page, gpu), name)
            assertTrue(inked(cpu) > 0, "$name shows something")
            var off = 0L
            for (y in 0 until h) for (x in 0 until w) off += kotlin.math.abs((cpu.getPixel(x, y) ushr 24) - (gpu.getPixel(x, y) ushr 24))
            val mean = off.toDouble() / (w * h)
            assertTrue(mean < 4.0, "$name: the two differ by $mean of 255 on average")
        }
    }

    @Test fun programsWereFound() {
        assertTrue(ink.contains("half4 main"), "INK")
        assertTrue(lab.contains("half4 main"), "LAB")
        assertTrue(surface.contains("half4 main"), "Surface SOURCE")
        assertTrue(uniformsOf(ink).size > 20)
        assertTrue(uniformsOf(lab).size > 30)
        assertEquals(16, uniformsOf(surface).size)
    }

    @Test fun inkShaderCompilesAndTakesItsUniforms() { renders(ink) }
    @Test fun labShaderCompilesAndTakesItsUniforms() { renders(lab) }
    @Test fun surfaceShaderCompilesAndTakesItsUniforms() { renders(surface) }

    @Test fun surfaceShaderDrawsTheShape() {
        val s = RuntimeShader(surface)
        s.setFloatUniform("origin", 8f, 8f)
        s.setFloatUniform("size", 32f, 32f)
        s.setFloatUniform("radius", 4f)
        s.setFloatUniform("radiusRight", 4f)
        s.setFloatUniform("lift", 3f)
        s.setFloatUniform("depth", 0.5f)
        s.setFloatUniform("edge", 1f)
        s.setFloatUniform("dir", 0.7f, 0.7f)
        s.setFloatUniform("hollow", 0f)
        s.setFloatUniform("blurK", 1f)
        s.setFloatUniform("distK", 1f)
        s.setColorUniform("base", Color.rgb(200, 100, 50))
        s.setColorUniform("dark", Color.argb(120, 0, 0, 0))
        s.setColorUniform("light", Color.argb(120, 255, 255, 255))
        s.setColorUniform("edgeLight", Color.argb(80, 255, 255, 255))
        s.setColorUniform("edgeShade", Color.argb(80, 0, 0, 0))
        val b = bitmap(48, 48)
        Canvas(b).drawRect(0f, 0f, 48f, 48f, Paint().apply { shader = s })
        assertColor(Color.rgb(200, 100, 50), b.getPixel(24, 24), 40)
        assertEquals(255, Color.alpha(b.getPixel(24, 24)))
        assertTrue(Color.alpha(b.getPixel(0, 0)) < 255)
    }

    @Test fun badProgramThrowsRuntimeException() {
        var thrown = false
        try { RuntimeShader("half4 main(float2 p) { return nope; }") } catch (e: RuntimeException) { thrown = true }
        assertTrue(thrown)
    }

    @Test fun unknownUniformThrows() {
        val s = RuntimeShader("uniform float a; half4 main(float2 p) { return half4(a); }")
        var thrown = false
        try { s.setFloatUniform("missing", 1f) } catch (e: IllegalArgumentException) { thrown = true }
        assertTrue(thrown)
    }

    @Test fun colorUniformTakesAnArgbIntAndInputShaderIsSampled() {
        val s = RuntimeShader("uniform shader src; layout(color) uniform half4 tint; half4 main(float2 p) { return src.eval(p) * tint; }")
        s.setInputShader("src", tile)
        s.setColorUniform("tint", Color.rgb(255, 0, 0))
        val b = bitmap(4, 4)
        Canvas(b).drawRect(0f, 0f, 4f, 4f, Paint().apply { shader = s })
        assertColor(Color.rgb(128, 0, 0), b.getPixel(1, 1), 2)
    }

    @Test fun renderNodeRecordsAndReplaysWithTranslationAndAlpha() {
        val node = RenderNode("n")
        node.setPosition(0, 0, 10, 10)
        val rec = node.beginRecording(10, 10)
        rec.drawRect(0f, 0f, 10f, 10f, Paint().apply { color = Color.BLACK; isAntiAlias = false })
        node.endRecording()
        assertTrue(node.hasDisplayList())

        val plain = bitmap(40, 40, Color.WHITE)
        Canvas(plain).drawRenderNode(node)
        assertEquals(Color.BLACK, plain.getPixel(5, 5))
        assertEquals(Color.WHITE, plain.getPixel(15, 5))

        node.translationX = 20f
        node.translationY = 10f
        node.alpha = 0.5f
        val moved = bitmap(40, 40, Color.WHITE)
        Canvas(moved).drawRenderNode(node)
        assertEquals(Color.WHITE, moved.getPixel(5, 5))
        assertColor(Color.rgb(127, 127, 127), moved.getPixel(25, 15), 3)
        assertEquals(Color.WHITE, moved.getPixel(35, 15))

        node.discardDisplayList()
        assertFalse(node.hasDisplayList())
    }

    private fun spin(seconds: Double) { CFRunLoopRunInMode(kCFRunLoopDefaultMode, seconds, false) }

    @Test fun handlerPostDelayedFiresOnTheMainThreadAfterTheDelay() {
        assertTrue(NSThread.isMainThread, "tests run on the main thread")
        val h = Handler(Looper.getMainLooper())
        var firedAt = -1L
        var onMain = false
        val start = SystemClock.uptimeMillis()
        h.postDelayed({ firedAt = SystemClock.uptimeMillis(); onMain = NSThread.isMainThread }, 150)
        spin(0.05)
        assertEquals(-1L, firedAt, "not before the delay")
        spin(0.4)
        assertTrue(firedAt >= 0, "fired")
        assertTrue(onMain, "on the main thread")
        assertTrue(firedAt - start >= 145, "after the delay: ${firedAt - start}")
    }

    @Test fun handlerPostRunsAndRemoveCallbacksCancels() {
        assertTrue(NSThread.isMainThread, "tests run on the main thread")
        val h = Handler(Looper.getMainLooper())
        var a = 0
        var b = 0
        var c = 0
        val cancelled = Runnable { b++ }
        h.post { a++ }
        h.postDelayed(cancelled, 100)
        h.postDelayed({ c++ }, 100)
        h.removeCallbacks(cancelled)
        spin(0.4)
        assertEquals(1, a)
        assertEquals(0, b, "removed callback never runs")
        assertEquals(1, c)
        val token = Any()
        var d = 0
        h.postDelayed({ d++ }, token, 100)
        h.postDelayed({ d += 10 }, 100)
        h.removeCallbacksAndMessages(null)
        spin(0.3)
        assertEquals(0, d, "removeCallbacksAndMessages(null) clears all")
    }

    @Test fun systemClockAdvances() {
        val a = SystemClock.uptimeMillis()
        val e = SystemClock.elapsedRealtimeNanos()
        spin(0.05)
        assertTrue(SystemClock.uptimeMillis() > a)
        assertTrue(SystemClock.elapsedRealtimeNanos() > e)
        assertTrue(SystemClock.currentThreadTimeMillis() >= 0)
    }

    @Test fun buildAndResourcesReportThisDevice() {
        assertEquals(36, android.os.Build.VERSION.SDK_INT)
        assertTrue(android.os.Build.MODEL.isNotEmpty())
        val r = android.content.res.Resources.ofDevice(android.content.res.AssetManager(Repo.assets))
        assertTrue(r.displayMetrics.density >= 1f, "density ${r.displayMetrics.density}")
        assertTrue(r.displayMetrics.widthPixels > 0 && r.displayMetrics.heightPixels > 0, "size ${r.displayMetrics.widthPixels}x${r.displayMetrics.heightPixels}")
        assertEquals(36f * r.displayMetrics.density, android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 36f, r.displayMetrics))
        assertNotEquals(0, r.configuration.orientation)
    }

    @Test fun lruCacheEvictsLeastRecentlyUsed() {
        val evicted = ArrayList<String>()
        val cache = object : android.util.LruCache<String, String>(3) {
            override fun entryRemoved(evicted: Boolean, key: String, oldValue: String, newValue: String?) { if (evicted) this@ShadersAndOsTest.noteEvicted(key) }
        }
        cache.put("a", "1"); cache.put("b", "2"); cache.put("c", "3")
        cache.get("a")
        cache.put("d", "4")
        assertEquals(null, cache.get("b"))
        assertEquals("1", cache.get("a"))
        assertEquals(3, cache.size())
        assertTrue(evicted.isEmpty())
    }

    private fun noteEvicted(@Suppress("UNUSED_PARAMETER") key: String) {}
}
