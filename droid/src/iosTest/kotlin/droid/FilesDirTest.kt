package droid

import android.app.Activity
import kotlin.test.Test
import kotlin.test.assertTrue

/** filesDir is the private Application Support/libri folder, the one the iOS files layer writes covers to (not Documents). */
class FilesDirTest {
    @Test
    fun filesDirIsApplicationSupportLibri() {
        val dir = object : Activity() {}.filesDir
        assertTrue(dir.path.endsWith("/Library/Application Support/libri"), dir.path)
        assertTrue(dir.isDirectory())
    }
}
