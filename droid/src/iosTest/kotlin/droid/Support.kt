package droid

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.File
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo

/** Where the repository is: the simulator runs the test binary from its place in droid/build, on the same disk. */
object Repo {
    val root: String by lazy {
        val candidates = ArrayList<String>()
        (NSProcessInfo.processInfo.arguments.firstOrNull() as? String)?.let { candidates.add(it) }
        candidates.add(NSFileManager.defaultManager.currentDirectoryPath)
        for (start in candidates) {
            var dir = start
            while (dir.contains('/')) {
                if (File(dir, "settings.gradle.kts").exists() && File(dir, "app").exists()) return@lazy dir
                dir = dir.substringBeforeLast('/')
            }
        }
        error("The repository root was not found from $candidates")
    }

    val appSources: String get() = "$root/app/src/main/kotlin/libri/app"
    val assets: String get() = "$root/app/src/main/assets"

    fun text(path: String): String = File(path).readBytes().decodeToString()
}

fun bitmap(w: Int, h: Int, fill: Int = Color.TRANSPARENT): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { if (fill != 0) it.eraseColor(fill) }

fun canvasOf(b: Bitmap) = Canvas(b)

fun channel(color: Int, shift: Int) = (color shr shift) and 0xFF

/** Fails unless each channel of `actual` is within `tol` of `expected`. */
fun assertColor(expected: Int, actual: Int, tol: Int = 1, message: String = "") {
    for (s in intArrayOf(24, 16, 8, 0)) {
        val e = channel(expected, s)
        val a = channel(actual, s)
        if (kotlin.math.abs(e - a) > tol) {
            throw AssertionError("$message color ${expected.toUInt().toString(16)} expected, got ${actual.toUInt().toString(16)} (channel at $s differs by more than $tol)")
        }
    }
}

/** How many pixels of the bitmap are not clear. */
fun inked(b: Bitmap): Int {
    val px = IntArray(b.width * b.height)
    b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    return px.count { it ushr 24 != 0 }
}
