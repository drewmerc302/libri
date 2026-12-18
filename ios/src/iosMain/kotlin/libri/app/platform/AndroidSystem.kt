@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.platform

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.WindowInsets
import android.view.WindowInsetsController
import libri.core.platform.Insets
import libri.core.platform.SystemControls
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryAmbient
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategorySoloAmbient
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSTimer
import platform.AVFAudio.outputVolume
import platform.AVFAudio.setActive
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.MediaPlayer.MPVolumeView
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskAll
import platform.UIKit.UIInterfaceOrientationMaskAllButUpsideDown
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIScreen
import platform.UIKit.setNeedsUpdateOfHomeIndicatorAutoHidden
import platform.UIKit.setNeedsUpdateOfSupportedInterfaceOrientations
import platform.UIKit.UISlider
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS
import kotlin.math.abs

/**
 * What [AndroidSystem] asks of the window that only UIKit's view controller can answer. The Swift host's root view
 * controller reads these in its overrides and nothing else is needed from it:
 *
 *  - `preferredStatusBarStyle`: [darkStatusIcons] ? `.darkContent` : `.lightContent`
 *  - `prefersStatusBarHidden`: [hideStatus]
 *  - `prefersHomeIndicatorAutoHidden`: [hideNavigation] (the home indicator is iOS's navigation bar)
 *  - `supportedInterfaceOrientations`: [orientations] (a `UIInterfaceOrientationMask` raw value)
 *
 * Every change calls [changed] (main thread) and, when there is a key window, its root view controller's
 * `setNeedsStatusBarAppearanceUpdate`, `setNeedsUpdateOfHomeIndicatorAutoHidden` and
 * `setNeedsUpdateOfSupportedInterfaceOrientations`, so the host need not do either. Droid's own
 * `WindowInsetsController` is told the same, for code that reads it.
 */
object SystemHooks {
    @Volatile var darkStatusIcons: Boolean = true
    @Volatile var hideStatus: Boolean = false
    @Volatile var hideNavigation: Boolean = false
    @Volatile var orientations: ULong = UIInterfaceOrientationMaskAll
    var changed: (() -> Unit)? = null

    internal fun notify(root: platform.UIKit.UIViewController?) {
        root?.setNeedsStatusBarAppearanceUpdate()
        // Direct calls: `performSelector` on a void method makes Kotlin/Native read a garbage return value as an object.
        root?.setNeedsUpdateOfHomeIndicatorAutoHidden()
        root?.setNeedsUpdateOfSupportedInterfaceOrientations()
        changed?.invoke()
    }
}

/**
 * The window's bars, brightness, orientation, keep-awake and links out, on UIKit. Main thread. The constructor takes
 * the activity as Android's does (the shared App passes `{ activity }`); here only its window is read, for [insets],
 * and while there is no activity [insets] says zero.
 */
class AndroidSystem(private val activity: () -> Activity?) : SystemControls {
    /** Status bar style and visibility, and the home indicator, through [SystemHooks]. `darkNavIcons` has no iOS counterpart. */
    override fun setBars(darkIcons: Boolean, hideNavigation: Boolean, hideStatus: Boolean, darkNavIcons: Boolean) {
        activity()?.window?.insetsController?.let { c ->
            val status = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val nav = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            c.setSystemBarsAppearance((if (darkIcons) status else 0) or (if (darkNavIcons) nav else 0), status or nav)
            c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hideNavigation) c.hide(WindowInsets.Type.navigationBars()) else c.show(WindowInsets.Type.navigationBars())
            if (hideStatus) c.hide(WindowInsets.Type.statusBars()) else c.show(WindowInsets.Type.statusBars())
        }
        SystemHooks.darkStatusIcons = darkIcons
        SystemHooks.hideNavigation = hideNavigation
        SystemHooks.hideStatus = hideStatus
        SystemHooks.notify(rootViewController())
    }

    /** A book asks for the screen to stay on (the reader's Keep the screen on, on by default). */
    private var wantAwake = false
    private val handler = Handler(Looper.getMainLooper())
    private val sleep = Runnable { UIApplication.sharedApplication.idleTimerDisabled = false }

    /**
     * The screen stays on while a book is read, but not after [AWAKE_MS] untouched, as on Android: a phone put down on
     * an open book would stay lit until the battery runs out. Every touch re-arms it ([stillThere]).
     */
    override fun keepScreenOn(on: Boolean) {
        wantAwake = on
        handler.removeCallbacks(sleep)
        if (on) stillThere() else UIApplication.sharedApplication.idleTimerDisabled = false
    }

    /** A touch or a key: the screen stays on another [AWAKE_MS] while a book wants it. The host calls this on touches. */
    fun stillThere() {
        if (!wantAwake) return
        UIApplication.sharedApplication.idleTimerDisabled = true
        handler.removeCallbacks(sleep)
        handler.postDelayed(sleep, AWAKE_MS)
    }

    /**
     * Kept for the next start in NSUserDefaults (key [LAUNCH_COLOR], an ARGB integer), written only when it changed.
     * Nothing is painted now: the Swift host reads it before its first frame (`UserDefaults.standard.object(forKey:
     * "libri-launch.color")` as an Int, ARGB) and sets the window's and root view's background to it.
     */
    override fun launchColor(argb: Int) {
        val prefs = NSUserDefaults.standardUserDefaults
        if (prefs.objectForKey(LAUNCH_COLOR) != null && prefs.integerForKey(LAUNCH_COLOR).toInt() == argb) return
        prefs.setInteger(argb.toLong(), LAUNCH_COLOR)
    }

    /**
     * "system" and "auto" both follow the device (every orientation but upside down on a phone, all on an iPad): iOS has
     * no way to rotate past the user's rotation lock, so "auto" cannot differ from "system" here. "portrait" and
     * "landscape" hold the screen so, either way up (a phone's portrait mask excludes upside down).
     */
    override fun setOrientation(mode: String) {
        val pad = UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad
        val mask: UIInterfaceOrientationMask = when (mode) {
            "portrait" -> UIInterfaceOrientationMaskPortrait
            "landscape" -> UIInterfaceOrientationMaskLandscape
            else -> if (pad) UIInterfaceOrientationMaskAll else UIInterfaceOrientationMaskAllButUpsideDown
        }
        SystemHooks.orientations = mask
        val scene = windowScene()
        SystemHooks.notify(scene?.windows?.firstOrNull()?.let { (it as? UIWindow)?.rootViewController })
        if (scene != null) {
            val prefs = UIWindowSceneGeometryPreferencesIOS(interfaceOrientations = mask)
            scene.requestGeometryUpdateWithPreferences(prefs) { _ -> }
        }
    }

    /** The system's own brightness, before the app set one: put back when it asks for the system's again, and when the app is left. */
    private var saved: Double? = null
    private var wanted: Float = -1f
    private var watching = false

    /** The screen's brightness now, 0 to 1. */
    fun brightnessNow(): Float = UIScreen.mainScreen.brightness.toFloat()

    /**
     * The app's own brightness while it sets one; the system value is kept before the first and restored when the level
     * is negative, and whenever the app goes inactive (iOS keeps a set brightness after the app is gone), then set
     * again when it is active.
     */
    override fun setBrightness(level: Float) {
        watch()
        wanted = level
        if (level < 0f) {
            saved?.let { UIScreen.mainScreen.brightness = it }
            saved = null
            return
        }
        if (saved == null) saved = UIScreen.mainScreen.brightness
        UIScreen.mainScreen.brightness = level.coerceIn(0.01f, 1f).toDouble()
    }

    private fun watch() {
        if (watching) return
        watching = true
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
            saved?.let { UIScreen.mainScreen.brightness = it }
        }
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
            if (wanted >= 0f) {
                saved = UIScreen.mainScreen.brightness
                UIScreen.mainScreen.brightness = wanted.coerceIn(0.01f, 1f).toDouble()
            }
        }
    }

    /** The room the system bars and the cutout take now, in px, as droid's window insets give it (a hidden bar takes none). */
    override fun insets(): Insets {
        val now = activity()?.window?.decorView?.rootWindowInsets ?: return Insets(0, 0, 0, 0, 0)
        val bars = now.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val cutout = now.getInsets(WindowInsets.Type.displayCutout())
        return Insets(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right, cutoutTop = cutout.top)
    }

    /** A link opened in Safari or the mail app (http, https, mailto only). False for any other scheme or an address that is no URL. */
    override fun openLink(url: String): Boolean {
        val target = NSURL.URLWithString(url.trim()) ?: return false
        if (target.scheme?.lowercase() !in LINK_SCHEMES) return false
        // Not canOpenURL: it answers no for mailto unless the app lists the scheme, and the open itself reports no failure here.
        UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any>(), completionHandler = null)
        return true
    }

    // ---- volume keys ----

    private var timer: NSTimer? = null
    private var view: MPVolumeView? = null
    private var original = 0f

    /**
     * While a handler is set the volume keys turn pages. Approximate: iOS has no key event for them, only the output
     * volume changing. The volume is held at a middle value (the original is restored when the handler is cleared), the
     * change from it read as a key (louder is up), and the slider of a hidden MPVolumeView puts it back after each press.
     * Silent, but the volume HUD still shows, and a headphone remote's volume buttons count as keys too.
     */
    override fun volumeKeys(handler: ((up: Boolean) -> Unit)?) {
        stopVolumeKeys()
        if (handler == null) return
        val session = AVAudioSession.sharedInstance()
        // Activating the default category would stop the user's music: switch it to one that mixes first. Playback's own stays.
        if (session.category == AVAudioSessionCategorySoloAmbient) {
            session.setCategory(AVAudioSessionCategoryAmbient, withOptions = AVAudioSessionCategoryOptionMixWithOthers, error = null)
        }
        session.setActive(true, error = null)
        val volumeView = MPVolumeView(frame = CGRectMake(-2000.0, -2000.0, 10.0, 10.0))
        volumeView.alpha = 0.01
        keyWindow()?.addSubview(volumeView)
        view = volumeView
        original = session.outputVolume
        var baseline = original
        if (original < 0.1f || original > 0.9f) {
            baseline = 0.5f
            slider()?.setValue(baseline, animated = false)
        }
        // Kotlin/Native cannot implement observeValueForKeyPath (a category method of NSObject, so there is nothing to
        // override), so the KVO of outputVolume is read by a timer instead: the same property, 25 times a second, on the main run loop.
        timer = NSTimer.scheduledTimerWithTimeInterval(0.04, true) { _ ->
            val now = session.outputVolume
            if (abs(now - baseline) > 0.001f) {
                handler(now > baseline)
                slider()?.setValue(baseline, animated = false)
            }
        }
    }

    private fun stopVolumeKeys() {
        val t = timer ?: return
        t.invalidate()
        timer = null
        slider()?.setValue(original, animated = false)
        view?.removeFromSuperview()
        view = null
    }

    private fun slider(): UISlider? = view?.subviews?.firstOrNull { it is UISlider } as? UISlider

    // ---- UIKit lookups ----

    private fun windowScene(): UIWindowScene? = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>().firstOrNull()

    private fun keyWindow(): UIWindow? =
        windowScene()?.windows?.filterIsInstance<UIWindow>()?.let { all -> all.firstOrNull { it.isKeyWindow() } ?: all.firstOrNull() }

    private fun rootViewController() = keyWindow()?.rootViewController

    companion object {
        /** The NSUserDefaults key of the page color kept by [launchColor]. */
        const val LAUNCH_COLOR = "libri-launch.color"

        private val LINK_SCHEMES = setOf("http", "https", "mailto")

        /** The page color kept by [launchColor], or null on a fresh install. */
        @Suppress("UNUSED_PARAMETER")
        fun savedLaunchColor(context: Context): Int? {
            val prefs = NSUserDefaults.standardUserDefaults
            return if (prefs.objectForKey(LAUNCH_COLOR) != null) prefs.integerForKey(LAUNCH_COLOR).toInt() else null
        }
    }
}

/**
 * How long the screen stays on untouched while a book is read: long enough for a long page read slowly, short enough
 * that a phone put down soon sleeps. Longer, on purpose, than the most the stats count for one page (Stats.MAX_PAGE_MS).
 */
private const val AWAKE_MS = 10 * 60_000L
