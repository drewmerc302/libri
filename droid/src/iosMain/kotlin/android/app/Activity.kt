package android.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import platform.Foundation.NSProcessInfo

/**
 * The screen of an app: it owns a Window and gets the lifecycle calls. The host (`DroidHost`) drives them: onCreate at the
 * first composition, onStart/onResume/onPause/onStop as the app comes forward and goes back, onDestroy on disposal.
 */
open class Activity : Context() {
    private var resourcesValue: Resources? = null
    private val windowCallback = object : Window.Callback {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = this@Activity.dispatchKeyEvent(event)
        override fun dispatchTouchEvent(event: MotionEvent): Boolean = this@Activity.dispatchTouchEvent(event)
        override fun onWindowFocusChanged(hasFocus: Boolean) { this@Activity.onWindowFocusChanged(hasFocus) }
    }
    private val windowValue: Window by lazy { Window(this).also { it.setCallback(windowCallback) } }
    private var intentValue: Intent? = null
    private var applicationValue: Application? = null
    private var finishing = false
    private var created = false
    private var destroyed = false
    private var resumed = false
    private var started = false
    private var changingConfigurations = false
    private var requestedOrientationValue = SCREEN_ORIENTATION_UNSPECIFIED
    private var resultCode = RESULT_CANCELED
    private var resultData: Intent? = null
    private val backDispatcher = OnBackInvokedDispatcher()
    private var createdState: Bundle? = null
    internal var recreateRequested = false

    override val resources: Resources get() = resourcesValue ?: Resources.ofDevice().also { resourcesValue = it }
    internal fun useResources(r: Resources) { resourcesValue = r }

    val window: Window get() = windowValue
    fun getWindow(): Window = windowValue
    var intent: Intent?
        get() = intentValue
        set(value) { intentValue = value }
    fun getIntent(): Intent? = intentValue
    fun setIntent(i: Intent?) { intentValue = i }
    /** The process's Application, as Android's (the app casts it: `applicationContext as App`). */
    override val applicationContext: Context get() = application
    val application: Application get() = applicationValue ?: Application.shared().also { applicationValue = it }
    fun getApplication(): Application = application
    internal fun attach(app: Application) { applicationValue = app }
    val baseContext: Context get() = this
    val onBackInvokedDispatcher: OnBackInvokedDispatcher get() = backDispatcher
    fun getOnBackInvokedDispatcher(): OnBackInvokedDispatcher = backDispatcher

    val isFinishing: Boolean get() = finishing
    fun isFinishing(): Boolean = finishing
    val isDestroyed: Boolean get() = destroyed
    fun isDestroyed(): Boolean = destroyed
    val isChangingConfigurations: Boolean get() = changingConfigurations
    fun isChangingConfigurations(): Boolean = changingConfigurations
    val isResumed: Boolean get() = resumed
    fun isTaskRoot(): Boolean = true
    val taskId: Int get() = 1
    fun isInMultiWindowMode(): Boolean = false
    fun isInPictureInPictureMode(): Boolean = false
    val currentFocus: View? get() = window.decorView.findFocus()
    fun getCurrentFocus(): View? = currentFocus
    var requestedOrientation: Int
        get() = requestedOrientationValue
        set(value) { requestedOrientationValue = value }
    fun getRequestedOrientation(): Int = requestedOrientationValue
    fun setRequestedOrientation(o: Int) { requestedOrientationValue = o }

    // ---- lifecycle (called by the host, in this order) ----
    protected open fun onCreate(savedInstanceState: Bundle?) { createdState = savedInstanceState }
    protected open fun onRestart() {}
    protected open fun onStart() { started = true }
    protected open fun onResume() { resumed = true }
    protected open fun onPostResume() {}
    protected open fun onPause() { resumed = false }
    protected open fun onStop() { started = false }
    protected open fun onDestroy() { destroyed = true }
    protected open fun onSaveInstanceState(outState: Bundle) {}
    protected open fun onRestoreInstanceState(savedInstanceState: Bundle) {}
    protected open fun onNewIntent(intent: Intent) {}
    protected open fun onUserLeaveHint() {}
    open fun onUserInteraction() {}
    open fun onConfigurationChanged(newConfig: Configuration) { window.decorView.dispatchConfigurationChanged(newConfig) }
    open fun onWindowFocusChanged(hasFocus: Boolean) {}
    open fun onAttachedToWindow() {}
    open fun onDetachedFromWindow() {}
    open fun onTrimMemory(level: Int) {}
    open fun onLowMemory() {}
    @Deprecated("Deprecated in Java")
    open fun onBackPressed() { finish() }
    @Deprecated("Deprecated in Java")
    protected open fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {}

    // The host's way in (the protected calls above are the activity's own).
    internal fun performCreate(state: Bundle?) { created = true; onCreate(state) }
    internal fun performStart() { onStart() }
    internal fun performResume() { onResume(); onPostResume() }
    internal fun performPause() { onPause() }
    internal fun performStop() { onStop() }
    internal fun performDestroy() { onDestroy() }
    internal fun performNewIntent(i: Intent) { onNewIntent(i) }

    /**
     * An intent from outside the process (iOS: a file or link handed to the app): [onNewIntent] once the activity is created,
     * as Android delivers it to a running activity; before that it is the activity's [intent], which onCreate reads, as
     * the launch intent is. Main thread.
     */
    fun deliverIntent(i: Intent) { if (created && !destroyed) onNewIntent(i) else intentValue = i }
    internal fun performActivityResult(requestCode: Int, resultCode: Int, data: Intent?) { @Suppress("DEPRECATION") onActivityResult(requestCode, resultCode, data) }
    internal fun performSaveState(out: Bundle) { onSaveInstanceState(out) }

    // ---- content ----
    open fun setContentView(view: View) { window.setContentView(view) }
    open fun setContentView(view: View, params: ViewGroup.LayoutParams) { window.setContentView(view, params) }
    open fun addContentView(view: View, params: ViewGroup.LayoutParams) { window.addContentView(view, params) }
    open fun <T : View> findViewById(id: Int): T? { @Suppress("UNCHECKED_CAST") return window.findViewById(id) as T? }
    fun runOnUiThread(action: Runnable) {
        if (Looper.myLooper() === Looper.getMainLooper() && platform.Foundation.NSThread.isMainThread) action.run() else Handler(Looper.getMainLooper()).post(action)
    }

    // ---- keys and touches (the window's callback) ----
    open fun dispatchKeyEvent(event: KeyEvent): Boolean {
        onUserInteraction()
        if ((window.decorView as android.view.DecorView).superDispatchKeyEvent(event)) return true
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> onKeyDown(event.keyCode, event)
            KeyEvent.ACTION_UP -> onKeyUp(event.keyCode, event)
            else -> false
        }
    }

    open fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onUserInteraction()
        return (window.decorView as android.view.DecorView).superDispatchTouchEvent(event)
    }

    open fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.repeatCount == 0) {
                if (!backDispatcher.dispatchBack()) @Suppress("DEPRECATION") onBackPressed()
                return true
            }
        }
        return false
    }
    open fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = false
    open fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean = false

    // ---- finishing, launching ----
    open fun finish() { finishing = true; ActivityHooks.onFinish?.invoke(this) }
    fun finishAffinity() { finish() }
    fun finishAndRemoveTask() { finish() }
    open fun recreate() { recreateRequested = true; ActivityHooks.onRecreate?.invoke(this) }
    fun moveTaskToBack(nonRoot: Boolean): Boolean { ActivityHooks.onMoveToBack?.invoke(this); return true }
    fun setResult(resultCode: Int) { this.resultCode = resultCode }
    fun setResult(resultCode: Int, data: Intent?) { this.resultCode = resultCode; resultData = data }
    fun overridePendingTransition(enterAnim: Int, exitAnim: Int) {}
    fun invalidateOptionsMenu() {}
    fun setTheme(resid: Int) {}
    fun setTitle(title: CharSequence?) {}
    fun setVolumeControlStream(streamType: Int) {}
    fun setShowWhenLocked(show: Boolean) {}
    fun setTurnScreenOn(on: Boolean) {}
    fun reportFullyDrawn() {}

    override fun startActivity(intent: Intent) = startActivityForResult(intent, -1)
    @Deprecated("Deprecated in Java")
    open fun startActivityForResult(intent: Intent, requestCode: Int) {
        val handler = ActivityHooks.onStartActivity ?: throw ActivityNotFoundException("No Activity found to handle $intent")
        handler(this, intent, requestCode)
    }

    override fun getSystemService(name: String): Any? = android.content.DroidServices.byName(name, this)
    override fun <T : Any> getSystemService(serviceClass: Class<T>): T = android.content.DroidServices.byClass(serviceClass, this)

    companion object {
        const val RESULT_CANCELED = 0
        const val RESULT_OK = -1
        const val RESULT_FIRST_USER = 1
        const val SCREEN_ORIENTATION_UNSPECIFIED = -1
        const val SCREEN_ORIENTATION_LANDSCAPE = 0
        const val SCREEN_ORIENTATION_PORTRAIT = 1
        const val SCREEN_ORIENTATION_SENSOR = 4
        const val SCREEN_ORIENTATION_FULL_SENSOR = 10
    }
}

/**
 * Where an activity's calls to the rest of the system go: the platform layer sets these (they are `null` until then, which
 * makes startActivity throw ActivityNotFoundException as Android's does for an intent nothing answers).
 */
object ActivityHooks {
    var onStartActivity: ((Activity?, Intent, Int) -> Unit)? = null
    var onFinish: ((Activity) -> Unit)? = null
    var onRecreate: ((Activity) -> Unit)? = null
    var onMoveToBack: ((Activity) -> Unit)? = null
}

/** The process: one per run; the activity's `application`. */
open class Application : Context() {
    interface ActivityLifecycleCallbacks {
        fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        fun onActivityStarted(activity: Activity) {}
        fun onActivityResumed(activity: Activity) {}
        fun onActivityPaused(activity: Activity) {}
        fun onActivityStopped(activity: Activity) {}
        fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        fun onActivityDestroyed(activity: Activity) {}
    }

    interface ComponentCallbacks2 {
        fun onConfigurationChanged(newConfig: Configuration)
        fun onLowMemory()
        fun onTrimMemory(level: Int) {}
    }

    private var resourcesValue: Resources? = null
    private val callbacks = ArrayList<ActivityLifecycleCallbacks>()
    private val componentCallbacks = ArrayList<ComponentCallbacks2>()

    override val resources: Resources get() = resourcesValue ?: Resources.ofDevice().also { resourcesValue = it }

    open fun onCreate() {}
    open fun onTerminate() {}
    open fun onLowMemory() { for (c in ArrayList(componentCallbacks)) c.onLowMemory() }
    open fun onTrimMemory(level: Int) { for (c in ArrayList(componentCallbacks)) c.onTrimMemory(level) }
    open fun onConfigurationChanged(newConfig: Configuration) { for (c in ArrayList(componentCallbacks)) c.onConfigurationChanged(newConfig) }

    fun registerActivityLifecycleCallbacks(c: ActivityLifecycleCallbacks) { callbacks.add(c) }
    fun unregisterActivityLifecycleCallbacks(c: ActivityLifecycleCallbacks) { callbacks.remove(c) }
    fun registerComponentCallbacks(c: ComponentCallbacks2) { componentCallbacks.add(c) }
    fun unregisterComponentCallbacks(c: ComponentCallbacks2) { componentCallbacks.remove(c) }
    fun getProcessName(): String = packageName

    internal fun dispatch(f: (ActivityLifecycleCallbacks) -> Unit) { for (c in ArrayList(callbacks)) f(c) }

    override fun getSystemService(name: String): Any? = android.content.DroidServices.byName(name, this)
    override fun <T : Any> getSystemService(serviceClass: Class<T>): T = android.content.DroidServices.byClass(serviceClass, this)

    companion object {
        const val TRIM_MEMORY_COMPLETE = 80
        const val TRIM_MEMORY_MODERATE = 60
        const val TRIM_MEMORY_BACKGROUND = 40
        const val TRIM_MEMORY_UI_HIDDEN = 20
        const val TRIM_MEMORY_RUNNING_CRITICAL = 15
        const val TRIM_MEMORY_RUNNING_LOW = 10
        const val TRIM_MEMORY_RUNNING_MODERATE = 5

        private var instance: Application? = null
        internal fun shared(): Application = instance ?: object : Application() {}.also { instance = it }
        internal fun adopt(app: Application) { instance = app }

        /**
         * Makes `app` the process's Application as Android's launcher does: it is what every Activity's `application` answers,
         * then its onCreate runs. Call once, on the main thread, before the first Activity is made.
         */
        fun launch(app: Application) { adopt(app); app.onCreate() }
    }
}

class ActivityManager internal constructor() {
    class MemoryInfo {
        var availMem: Long = 0
        var totalMem: Long = 0
        var threshold: Long = 0
        var lowMemory: Boolean = false
    }

    fun getMemoryInfo(info: MemoryInfo) {
        val total = NSProcessInfo.processInfo.physicalMemory.toLong()
        info.totalMem = total
        info.availMem = total / 4
        info.threshold = total / 16
        info.lowMemory = false
    }

    /** The heap an app may use, in MB, as Android reports it: a share of the device's memory. */
    val memoryClass: Int get() = (NSProcessInfo.processInfo.physicalMemory.toLong() / (1024L * 1024L) / 24L).toInt().coerceAtLeast(64)
    fun getMemoryClass(): Int = memoryClass
    val largeMemoryClass: Int get() = memoryClass * 2
    fun getLargeMemoryClass(): Int = largeMemoryClass
    fun isLowRamDevice(): Boolean = false

    /** iOS keeps no exit history to read, so this is empty (the app takes it as "no earlier exit known"). */
    fun getHistoricalProcessExitReasons(packageName: String?, pid: Int, maxNum: Int): List<ApplicationExitInfo> = emptyList()

    companion object {
        private val instance = ActivityManager()
        internal fun shared() = instance
    }
}

class ApplicationExitInfo internal constructor(val reason: Int, val timestamp: Long) {
    fun getReason(): Int = reason
    fun getTimestamp(): Long = timestamp
    companion object {
        const val REASON_UNKNOWN = 0
        const val REASON_EXIT_SELF = 1
        const val REASON_SIGNALED = 2
        const val REASON_LOW_MEMORY = 3
        const val REASON_CRASH = 4
        const val REASON_CRASH_NATIVE = 5
        const val REASON_ANR = 6
        const val REASON_INITIALIZATION_FAILURE = 7
        const val REASON_PERMISSION_CHANGE = 8
        const val REASON_EXCESSIVE_RESOURCE_USAGE = 9
        const val REASON_USER_REQUESTED = 10
        const val REASON_USER_STOPPED = 11
        const val REASON_DEPENDENCY_DIED = 12
        const val REASON_OTHER = 13
    }
}
