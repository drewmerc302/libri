package android.content.res

import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.ByteArrayInputStream
import kotlinx.cinterop.useContents
import platform.Foundation.NSBundle
import platform.UIKit.UIFontMetrics
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceStyle

/**
 * The app's `assets/` folder: the bundle's `assets` directory on a device, or any directory (tests give it a
 * temporary one). Files are read whole.
 */
class AssetManager(private val root: String) : AutoCloseable {
    private var closed = false

    @Throws(java.io.IOException::class)
    fun open(fileName: String): InputStream {
        val f = File(root, fileName.trimStart('/'))
        if (!f.isFile()) throw FileNotFoundException(fileName)
        return ByteArrayInputStream(f.readBytes())
    }

    fun open(fileName: String, accessMode: Int): InputStream = open(fileName)

    /** The names in a folder of the assets (files and folders), or an empty array when it has none. */
    fun list(path: String): Array<String>? = File(root, path.trim('/')).list()?.sortedArray() ?: emptyArray()

    override fun close() { closed = true }

    companion object {
        const val ACCESS_UNKNOWN = 0
        const val ACCESS_RANDOM = 1
        const val ACCESS_STREAMING = 2
        const val ACCESS_BUFFER = 3

        /** `assets/` in the app's bundle. */
        fun ofBundle(): AssetManager = AssetManager((NSBundle.mainBundle.resourcePath ?: ".") + "/assets")
    }
}

/**
 * The app's own resources by id: the module that owns the app's `R` registers one in [Resources.provider]
 * (libri's `:ios` generates it from `res/`). A null answer is Android's "resource not found".
 */
interface ResourceProvider {
    fun getDrawable(id: Int, resources: Resources, theme: Resources.Theme?): Drawable?
}

class Configuration() {
    var orientation = ORIENTATION_PORTRAIT
    var uiMode = UI_MODE_NIGHT_NO
    var fontScale = 1f
    /** Added to a font's weight (Bold Text in Settings gives 300), 0 when not set; Int.MIN_VALUE on Android where unset. */
    var fontWeightAdjustment = 0
    var screenWidthDp = 0
    var screenHeightDp = 0
    var smallestScreenWidthDp = 0
    var densityDpi = 160
    var screenLayout = 0

    constructor(o: Configuration) : this() { setTo(o) }

    fun setTo(o: Configuration) {
        orientation = o.orientation; uiMode = o.uiMode; fontScale = o.fontScale; screenWidthDp = o.screenWidthDp
        screenHeightDp = o.screenHeightDp; smallestScreenWidthDp = o.smallestScreenWidthDp; densityDpi = o.densityDpi
        screenLayout = o.screenLayout; fontWeightAdjustment = o.fontWeightAdjustment
    }

    companion object {
        const val ORIENTATION_UNDEFINED = 0
        const val ORIENTATION_PORTRAIT = 1
        const val ORIENTATION_LANDSCAPE = 2
        const val UI_MODE_TYPE_MASK = 0x0f
        const val UI_MODE_NIGHT_MASK = 0x30
        const val UI_MODE_NIGHT_UNDEFINED = 0x00
        const val UI_MODE_NIGHT_NO = 0x10
        const val UI_MODE_NIGHT_YES = 0x20

        /** The device as it is now: orientation and size from the screen, night from the trait collection, font scale from Dynamic Type. */
        fun ofDevice(): Configuration {
            val screen = UIScreen.mainScreen
            val w = screen.bounds.useContents { size.width }.takeIf { it > 0 } ?: 390.0
            val h = screen.bounds.useContents { size.height }.takeIf { it > 0 } ?: 844.0
            val scale = screen.scale
            return Configuration().also {
                it.orientation = if (w > h) ORIENTATION_LANDSCAPE else ORIENTATION_PORTRAIT
                it.uiMode = if (UIScreen.mainScreen.traitCollection.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark) UI_MODE_NIGHT_YES else UI_MODE_NIGHT_NO
                it.fontScale = (UIFontMetrics.defaultMetrics.scaledValueForValue(100.0) / 100.0).toFloat()
                it.screenWidthDp = w.toInt()
                it.screenHeightDp = h.toInt()
                it.smallestScreenWidthDp = minOf(w, h).toInt()
                it.densityDpi = (scale * 160).toInt()
                it.fontWeightAdjustment = if (platform.UIKit.UIAccessibilityIsBoldTextEnabled()) 300 else 0
            }
        }
    }
}

class ColorStateList(private val states: Array<IntArray>, private val colors: IntArray) {
    val defaultColor: Int = if (colors.isEmpty()) 0xFFFF0000.toInt() else colors[0]
    fun getDefaultColor(): Int = defaultColor
    fun isStateful(): Boolean = states.size > 1 || (states.size == 1 && states[0].isNotEmpty())
    fun getColorForState(stateSet: IntArray?, default: Int): Int {
        for (i in states.indices) {
            val spec = states[i]
            if (spec.isEmpty()) return colors[i]
            if (stateSet != null && spec.all { s -> if (s >= 0) stateSet.contains(s) else !stateSet.contains(-s) }) return colors[i]
        }
        return default
    }

    companion object {
        fun valueOf(color: Int): ColorStateList = ColorStateList(arrayOf(IntArray(0)), intArrayOf(color))
    }
}

/** What the app asks of Resources: metrics, configuration, assets; app resources (R.*) have no home here, so lookups fail as Android's do for a missing id. */
open class Resources(val assets: AssetManager, private val metrics: DisplayMetrics, private var config: Configuration) {
    class NotFoundException(message: String? = null) : RuntimeException(message)

    val displayMetrics: DisplayMetrics get() = metrics
    val configuration: Configuration get() = config
    fun getDisplayMetrics(): DisplayMetrics = metrics
    fun getConfiguration(): Configuration = config
    fun getAssets(): AssetManager = assets
    fun updateConfiguration(c: Configuration) { config = c }

    /** The theme drawables are made for: droid has no styles, so it only carries the name Android's calls take. */
    class Theme internal constructor()

    open fun getDrawable(id: Int): Drawable = getDrawable(id, null)
    open fun getDrawable(id: Int, theme: Theme?): Drawable =
        provider?.getDrawable(id, this, theme) ?: throw NotFoundException("Resource ID #0x${id.toString(16)}")
    open fun getString(id: Int): String = throw NotFoundException("String resource ID #0x${id.toString(16)}")
    open fun getColor(id: Int): Int = throw NotFoundException("Color resource ID #0x${id.toString(16)}")
    open fun getDimension(id: Int): Float = throw NotFoundException("Dimension resource ID #0x${id.toString(16)}")
    open fun getDimensionPixelSize(id: Int): Int = getDimension(id).toInt()
    open fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int = 0

    companion object {
        /** The app's resource table (`libri.app.RTable` registers itself here): app resource ids resolve through it. */
        var provider: ResourceProvider? = null

        /** Resources for this device: screen metrics, the bundle's assets. */
        fun ofDevice(assets: AssetManager = AssetManager.ofBundle()): Resources = Resources(assets, DisplayMetrics.ofScreen(), Configuration.ofDevice())
    }
}
