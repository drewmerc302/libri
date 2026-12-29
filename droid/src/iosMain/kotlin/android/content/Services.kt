package android.content

import android.app.ActivityManager
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import platform.UIKit.UIPasteboard

class ActivityNotFoundException(message: String? = null) : RuntimeException(message)

/** What the clipboard holds: one or more items (text or a link). */
class ClipData(val label: CharSequence?, item: Item) {
    class Item(val text: CharSequence?, val uri: Any?) {
        constructor(text: CharSequence?) : this(text, null)
        constructor(uri: Any?) : this(null, uri)
        fun getText(): CharSequence? = text
        fun getUri(): Any? = uri
        fun coerceToText(context: Context?): CharSequence = text ?: uri?.toString() ?: ""
    }

    private val items = arrayListOf(item)
    val itemCount: Int get() = items.size
    fun getItemCount(): Int = items.size
    fun getItemAt(index: Int): Item = items[index]
    fun addItem(item: Item) { items.add(item) }
    fun getDescription(): CharSequence? = label

    companion object {
        fun newPlainText(label: CharSequence?, text: CharSequence): ClipData = ClipData(label, Item(text, null))
        fun newRawUri(label: CharSequence?, uri: Any?): ClipData = ClipData(label, Item(null, uri))
    }
}

/** The system pasteboard: text goes to UIPasteboard (a link is copied as its text form). */
class ClipboardManager internal constructor() {
    private var last: ClipData? = null

    fun setPrimaryClip(clip: ClipData) {
        last = clip
        val text = clip.getItemAt(0).coerceToText(null).toString()
        UIPasteboard.generalPasteboard.string = text
    }

    fun getPrimaryClip(): ClipData? {
        val s = UIPasteboard.generalPasteboard.string ?: return last
        return ClipData.newPlainText("", s)
    }

    val primaryClip: ClipData? get() = getPrimaryClip()
    fun hasPrimaryClip(): Boolean = UIPasteboard.generalPasteboard.hasStrings
    fun clearPrimaryClip() { last = null; UIPasteboard.generalPasteboard.string = "" }

    companion object { internal val instance = ClipboardManager() }
}

/** The services a Context hands out here. Others (audio, power, connectivity ...) belong to later layers: null. */
object DroidServices {
    fun byName(name: String, context: Context): Any? = when (name) {
        Context.CLIPBOARD_SERVICE -> ClipboardManager.instance
        Context.ACTIVITY_SERVICE -> ActivityManager.shared()
        Context.INPUT_METHOD_SERVICE -> InputMethodManager.shared()
        Context.ACCESSIBILITY_SERVICE -> AccessibilityManager.shared()
        Context.BATTERY_SERVICE -> android.os.BatteryManager.Shared.instance
        Context.POWER_SERVICE -> android.os.PowerManager.instance
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> byClass(serviceClass: Class<T>, context: Context): T {
        val v: Any? = when (serviceClass.kotlin) {
            ClipboardManager::class -> ClipboardManager.instance
            ActivityManager::class -> ActivityManager.shared()
            InputMethodManager::class -> InputMethodManager.shared()
            AccessibilityManager::class -> AccessibilityManager.shared()
            android.os.BatteryManager::class -> android.os.BatteryManager.Shared.instance
            android.os.PowerManager::class -> android.os.PowerManager.instance
            else -> null
        }
        // Android returns null for a service it lacks; the app's code treats the result as present, so say what is missing.
        return (v as T?) ?: throw UnsupportedOperationException("No service ${serviceClass.name} in droid yet")
    }
}
