package android.content

import android.content.res.AssetManager
import android.content.res.Resources
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.Display
import android.os.Looper
import java.io.File
import platform.Foundation.NSBundle
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIDevice

abstract class Context {
    abstract val resources: Resources

    open val assets: AssetManager get() = resources.assets
    open val applicationContext: Context get() = this
    open val packageName: String get() = NSBundle.mainBundle.bundleIdentifier ?: "droid"
    open val mainLooper: Looper get() = Looper.getMainLooper()
    /** The app's private files folder: Application Support/libri, where the iOS files layer keeps covers and backups too (Documents would show in Files). */
    open val filesDir: File get() = File(File(directory(NSApplicationSupportDirectory)), "libri").also { it.mkdirs() }
    open val cacheDir: File get() = File(directory(NSCachesDirectory))

    fun getResources(): Resources = resources
    fun getAssets(): AssetManager = assets
    fun getApplicationContext(): Context = applicationContext
    fun getPackageName(): String = packageName
    fun getMainLooper(): Looper = mainLooper

    /** No system service exists here until a layer provides one: null, as Android's for an unknown name. */
    open fun getSystemService(name: String): Any? = DroidServices.byName(name, this)
    open fun <T : Any> getSystemService(serviceClass: Class<T>): T = DroidServices.byClass(serviceClass, this)
    open fun getSystemServiceName(serviceClass: Class<*>): String? = null

    /** The content behind `content:` and `file:` addresses; the platform layer plugs its own openers in (see ContentResolver). */
    open val contentResolver: ContentResolver get() = ContentResolver.shared
    fun getContentResolver(): ContentResolver = contentResolver

    open val packageManager: PackageManager get() = PackageManager.shared
    fun getPackageManager(): PackageManager = packageManager
    open val applicationInfo: ApplicationInfo get() = ApplicationInfo.ofApp()
    fun getApplicationInfo(): ApplicationInfo = applicationInfo

    /** The screen this context shows on; null until it has a display, as Android's on a non-visual context. */
    open val display: Display? get() = Display.main
    fun getDisplay(): Display? = display

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = SharedPreferences.named(name)
    open fun deleteSharedPreferences(name: String): Boolean { SharedPreferences.delete(name); return true }

    /** Hands the intent to the platform layer (ActivityHooks); an intent nothing answers throws ActivityNotFoundException. */
    open fun startActivity(intent: Intent) {
        val handler = android.app.ActivityHooks.onStartActivity ?: throw ActivityNotFoundException("No Activity found to handle $intent")
        handler(null, intent, -1)
    }

    open fun getDrawable(id: Int): Drawable? = resources.getDrawable(id)
    open fun getString(id: Int): String = resources.getString(id)
    open fun getColor(id: Int): Int = resources.getColor(id)

    /**
     * Only the sticky battery broadcast has a value here (ACTION_BATTERY_CHANGED, from UIDevice): the intent it carries is
     * returned and the receiver is never called. Every other filter gets null.
     */
    open fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? {
        if (filter?.hasAction(Intent.ACTION_BATTERY_CHANGED) != true) return null
        val device = UIDevice.currentDevice
        device.batteryMonitoringEnabled = true
        val level = (device.batteryLevel * 100f).toInt()
        val charging = device.batteryState == platform.UIKit.UIDeviceBatteryState.UIDeviceBatteryStateCharging
        val full = device.batteryState == platform.UIKit.UIDeviceBatteryState.UIDeviceBatteryStateFull
        return Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(android.os.BatteryManager.EXTRA_LEVEL, level)
            .putExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
            .putExtra(android.os.BatteryManager.EXTRA_STATUS, if (full) 5 else if (charging) 2 else 3)
    }

    /** As above, and a receiver of the charger's coming and going (BatteryManager.ACTION_CHARGING, ACTION_DISCHARGING) is told of each, on the main thread. */
    open fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, flags: Int): Intent? {
        if (receiver == null || filter == null) return registerReceiver(receiver, filter)
        val battery = android.os.BatteryManager.Shared.instance
        if (filter.hasAction(android.os.BatteryManager.ACTION_CHARGING) || filter.hasAction(android.os.BatteryManager.ACTION_DISCHARGING)) {
            // Notified only while the battery is watched, which asking after it begins.
            battery.isCharging
            val held = NSNotificationCenter.defaultCenter.addObserverForName(platform.UIKit.UIDeviceBatteryStateDidChangeNotification, null, NSOperationQueue.mainQueue) {
                val action = if (battery.isCharging) android.os.BatteryManager.ACTION_CHARGING else android.os.BatteryManager.ACTION_DISCHARGING
                if (filter.hasAction(action)) receiver.onReceive(this, Intent(action))
            }
            libri.engine.port.synchronized(receivers) { receivers.put(receiver, held) }?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        }
        return registerReceiver(receiver, filter)
    }

    open fun unregisterReceiver(receiver: BroadcastReceiver) {
        libri.engine.port.synchronized(receivers) { receivers.remove(receiver) }?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
    }

    private fun directory(kind: ULong): String =
        (NSSearchPathForDirectoriesInDomains(kind, NSUserDomainMask, true).firstOrNull() as? String) ?: "."

    companion object {
        private val receivers = HashMap<BroadcastReceiver, Any>()
        const val RECEIVER_EXPORTED = 2
        const val RECEIVER_NOT_EXPORTED = 4
        const val MODE_PRIVATE = 0
        const val INPUT_METHOD_SERVICE = "input_method"
        const val CLIPBOARD_SERVICE = "clipboard"
        const val ACTIVITY_SERVICE = "activity"
        const val ACCESSIBILITY_SERVICE = "accessibility"
        const val WINDOW_SERVICE = "window"
        const val AUDIO_SERVICE = "audio"
        const val BATTERY_SERVICE = "batterymanager"
        const val VIBRATOR_SERVICE = "vibrator"
        const val LAYOUT_INFLATER_SERVICE = "layout_inflater"
        const val CONNECTIVITY_SERVICE = "connectivity"
        const val POWER_SERVICE = "power"
    }
}

/** A Context with nothing but its resources: what the host builds before an Activity exists, and what tests use. */
class DroidContext(override val resources: Resources = Resources.ofDevice()) : Context()

class Intent() {
    var action: String? = null
    var data: Uri? = null
    var clipData: ClipData? = null
    var type: String? = null
    var flags: Int = 0
    private val categories = LinkedHashSet<String>()
    private val extras = LinkedHashMap<String, Any?>()

    constructor(action: String?) : this() { this.action = action }
    constructor(action: String?, uri: Uri?) : this() { this.action = action; this.data = uri }
    constructor(src: Intent) : this() {
        action = src.action; data = src.data; type = src.type; flags = src.flags
        categories.addAll(src.categories); extras.putAll(src.extras)
    }

    fun getAction(): String? = action
    fun setAction(a: String?): Intent { action = a; return this }
    fun getData(): Uri? = data
    fun setData(d: Uri?): Intent { data = d; return this }
    fun getType(): String? = type
    fun setType(t: String?): Intent { type = t; data = null; return this }
    fun setDataAndType(d: Uri?, t: String?): Intent { data = d; type = t; return this }
    fun getFlags(): Int = flags
    fun setFlags(f: Int): Intent { flags = f; return this }
    fun addFlags(f: Int): Intent { flags = flags or f; return this }
    fun addCategory(c: String): Intent { categories.add(c); return this }
    fun hasCategory(c: String): Boolean = c in categories
    fun getCategories(): Set<String>? = categories.ifEmpty { null }

    fun putExtra(name: String, value: Int): Intent { extras[name] = value; return this }
    fun putExtra(name: String, value: Long): Intent { extras[name] = value; return this }
    fun putExtra(name: String, value: Boolean): Intent { extras[name] = value; return this }
    fun putExtra(name: String, value: String?): Intent { extras[name] = value; return this }
    fun putExtra(name: String, value: CharSequence?): Intent { extras[name] = value; return this }
    fun putExtra(name: String, value: Array<String>?): Intent { extras[name] = value; return this }
    fun putExtra(name: String, value: Uri?): Intent { extras[name] = value; return this }
    fun putParcelableArrayListExtra(name: String, value: ArrayList<out Any>?): Intent { extras[name] = value; return this }
    fun getIntExtra(name: String, defaultValue: Int): Int = extras[name] as? Int ?: defaultValue
    fun getLongExtra(name: String, defaultValue: Long): Long = extras[name] as? Long ?: defaultValue
    fun getBooleanExtra(name: String, defaultValue: Boolean): Boolean = extras[name] as? Boolean ?: defaultValue
    fun getStringExtra(name: String): String? = extras[name] as? String
    fun getCharSequenceExtra(name: String): CharSequence? = extras[name] as? CharSequence
    fun getStringArrayExtra(name: String): Array<String>? {
        @Suppress("UNCHECKED_CAST")
        return extras[name] as? Array<String>
    }
    fun hasExtra(name: String): Boolean = extras.containsKey(name)

    /** The package manager's answer for this intent; none here knows another app, so null. */
    fun resolveActivity(pm: PackageManager): ComponentName? = null

    override fun toString(): String = "Intent { act=$action dat=$data typ=$type flg=0x${flags.toString(16)} }"

    companion object {
        const val ACTION_BATTERY_CHANGED = "android.intent.action.BATTERY_CHANGED"
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_SEND = "android.intent.action.SEND"
        const val ACTION_SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"
        const val ACTION_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT"
        const val ACTION_OPEN_DOCUMENT_TREE = "android.intent.action.OPEN_DOCUMENT_TREE"
        const val ACTION_CREATE_DOCUMENT = "android.intent.action.CREATE_DOCUMENT"
        const val ACTION_TRANSLATE = "android.intent.action.TRANSLATE"
        const val CATEGORY_OPENABLE = "android.intent.category.OPENABLE"
        const val CATEGORY_BROWSABLE = "android.intent.category.BROWSABLE"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
        const val EXTRA_TITLE = "android.intent.extra.TITLE"
        const val EXTRA_MIME_TYPES = "android.intent.extra.MIME_TYPES"
        const val EXTRA_ALLOW_MULTIPLE = "android.intent.extra.ALLOW_MULTIPLE"
        const val FLAG_GRANT_READ_URI_PERMISSION = 0x1
        const val FLAG_GRANT_WRITE_URI_PERMISSION = 0x2
        const val FLAG_GRANT_PERSISTABLE_URI_PERMISSION = 0x40
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_ACTIVITY_CLEAR_TASK = 0x8000
        const val FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY = 0x100000

        /** The chooser asking which app takes `target`; iOS shows its own share sheet for the intent. */
        fun createChooser(target: Intent, title: CharSequence?): Intent =
            Intent(ACTION_CHOOSER).putExtra(EXTRA_INTENT_TARGET, target.toString()).also { it.chosen = target }

        const val ACTION_CHOOSER = "android.intent.action.CHOOSER"
        private const val EXTRA_INTENT_TARGET = "android.intent.extra.INTENT"
    }

    /** The intent a chooser offers (set by [createChooser]); the platform layer shows it. */
    var chosen: Intent? = null
        private set

    /** The extras as the platform layer reads them to act on the intent. */
    fun extraValue(name: String): Any? = extras[name]
}

/** android.content.ComponentName: a class of a package; here only the names. */
class ComponentName(val packageName: String, val className: String) {
    fun getPackageName(): String = packageName
    fun getClassName(): String = className
}

class IntentFilter() {
    private val actions = ArrayList<String>()

    constructor(action: String) : this() { actions.add(action) }

    fun addAction(action: String) { actions.add(action) }
    fun hasAction(action: String?): Boolean = action != null && actions.contains(action)
    fun countActions(): Int = actions.size
    fun getAction(index: Int): String = actions[index]
}

abstract class BroadcastReceiver {
    abstract fun onReceive(context: Context, intent: Intent)
}
