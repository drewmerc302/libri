package libri.droid.host

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.graphics.Insets
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewRootImpl
import android.view.WindowInsets
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets as ComposeInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.channels.Channel
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIViewController

/** A UIViewController showing the activity's window; the factory runs once, when the controller is first composed. */
fun DroidViewController(activityFactory: () -> Activity): UIViewController {
    val a11y = A11yRootView()
    val compose = ComposeUIViewController {
        val activity = remember { activityFactory() }
        DroidHost(activity, a11y)
    }
    return DroidRootController(a11y, compose)
}

/**
 * Shows `activity`'s window in Compose: draws its view tree on the Skia canvas, feeds it touches, keys, insets and
 * configuration, drives its Choreographer from Compose's frame clock and its lifecycle from the app's.
 */
@Composable
fun DroidHost(activity: Activity) = DroidHost(activity, null)

/** [DroidHost] that also exposes the window's views to VoiceOver through `a11y` (the host view that holds the Compose view). */
@Composable
internal fun DroidHost(activity: Activity, a11y: A11yRootView?) {
    val window = activity.window
    val root: ViewRootImpl = window.viewRoot
    val bridge = remember(root, a11y) { if (a11y == null) null else A11yBridge(root, activity, a11y) }
    var redraws by remember { mutableIntStateOf(0) }
    val wake = remember { Channel<Unit>(Channel.CONFLATED) }
    val input = remember(root) { PointerTranslator(root, activity) }
    val focus = remember { FocusRequester() }
    val density = LocalDensity.current
    val dark = isSystemInDarkTheme()

    // ---- lifecycle ----
    DisposableEffect(activity) {
        val app = activity.application
        activity.performCreate(null)
        app.dispatch { it.onActivityCreated(activity, null) }
        root.onRedraw = { redraws++; bridge?.redrawn() }
        root.attach()
        bridge?.start()
        Choreographer.getInstance().onFrameRequested = { wake.trySend(Unit) }
        activity.performStart(); app.dispatch { it.onActivityStarted(activity) }
        activity.performResume(); app.dispatch { it.onActivityResumed(activity) }
        root.setWindowFocus(true)
        wake.trySend(Unit)

        val center = NSNotificationCenter.defaultCenter
        val queue = NSOperationQueue.mainQueue
        val tokens = ArrayList<Any>()
        fun observe(name: String?, block: () -> Unit) { tokens.add(center.addObserverForName(name, null, queue) { block() }) }
        observe(UIApplicationWillResignActiveNotification) {
            root.setWindowFocus(false)
            activity.performPause(); app.dispatch { it.onActivityPaused(activity) }
        }
        observe(UIApplicationDidBecomeActiveNotification) {
            if (!activity.isResumed) { activity.performResume(); app.dispatch { it.onActivityResumed(activity) } }
            root.setWindowFocus(true)
            android.view.accessibility.AccessibilityManager.shared().voiceOverChanged()
        }
        observe(UIApplicationDidEnterBackgroundNotification) {
            root.setWindowVisibility(View.GONE)
            activity.performStop(); app.dispatch { it.onActivityStopped(activity) }
        }
        observe(UIApplicationWillEnterForegroundNotification) {
            root.setWindowVisibility(View.VISIBLE)
            activity.performStart(); app.dispatch { it.onActivityStarted(activity) }
        }
        onDispose {
            for (t in tokens) center.removeObserver(t)
            input.cancel()
            Choreographer.getInstance().onFrameRequested = null
            if (activity.isResumed) { activity.performPause(); app.dispatch { it.onActivityPaused(activity) } }
            activity.performStop(); app.dispatch { it.onActivityStopped(activity) }
            root.onRedraw = null
            bridge?.stop()
            root.detach()
            activity.performDestroy(); app.dispatch { it.onActivityDestroyed(activity) }
        }
    }

    // ---- frames: the Choreographer runs on Compose's clock, and only while something is waiting ----
    LaunchedEffect(root) {
        val choreographer = Choreographer.getInstance()
        while (true) {
            if (!choreographer.hasCallbacks()) wake.receive()
            androidx.compose.runtime.withFrameNanos { choreographer.doFrame(it) }
        }
    }

    // ---- configuration: dark mode, font scale, size changes ----
    LaunchedEffect(dark, density.fontScale, density.density) {
        val now = Configuration.ofDevice()
        val old = activity.resources.getConfiguration()
        if (old.uiMode != now.uiMode || old.fontScale != now.fontScale || old.densityDpi != now.densityDpi || old.orientation != now.orientation) {
            activity.resources.updateConfiguration(now)
            activity.onConfigurationChanged(now)
            root.updateConfiguration(now)
        }
    }

    // ---- insets ----
    val sb = ComposeInsets.statusBars
    val nb = ComposeInsets.navigationBars
    val cut = ComposeInsets.displayCutout
    val ime = ComposeInsets.ime
    val layoutDir = androidx.compose.ui.unit.LayoutDirection.Ltr
    val status = Insets.of(sb.getLeft(density, layoutDir), sb.getTop(density), sb.getRight(density, layoutDir), sb.getBottom(density))
    val nav = Insets.of(nb.getLeft(density, layoutDir), nb.getTop(density), nb.getRight(density, layoutDir), nb.getBottom(density))
    val cutout = Insets.of(cut.getLeft(density, layoutDir), cut.getTop(density), cut.getRight(density, layoutDir), cut.getBottom(density))
    val keyboard = Insets.of(0, 0, 0, ime.getBottom(density))
    LaunchedEffect(status, nav, cutout, keyboard) {
        val b = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), status)
            .setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(), status)
            .setInsets(WindowInsets.Type.navigationBars(), nav)
            .setInsetsIgnoringVisibility(WindowInsets.Type.navigationBars(), nav)
            .setInsets(WindowInsets.Type.displayCutout(), cutout)
            .setInsets(WindowInsets.Type.ime(), keyboard)
            .setVisible(WindowInsets.Type.ime(), keyboard.bottom > 0)
        root.setInsets(b.build())
    }

    LaunchedEffect(Unit) { focus.requestFocus() }

    Canvas(
        Modifier.fillMaxSize()
            // With the bridge, VoiceOver reads the droid views; Compose's own node for the canvas would only be a second, empty stop.
            .then(if (bridge != null) Modifier.clearAndSetSemantics { } else Modifier)
            .onSizeChanged { root.setSize(it.width, it.height) }
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                val code = androidKeyCode(e.key)
                if (code == 0) return@onPreviewKeyEvent false
                val action = when (e.type) { KeyEventType.KeyDown -> KeyEvent.ACTION_DOWN; KeyEventType.KeyUp -> KeyEvent.ACTION_UP; else -> return@onPreviewKeyEvent false }
                val now = SystemClock.uptimeMillis()
                window.decorView.dispatchKeyEvent(KeyEvent(now, now, action, code, 0))
            }
            .pointerInput(root) { input.collect(this) },
    ) {
        redraws // read here so a redraw request from the view tree repaints this canvas
        drawIntoCanvas { c ->
            root.draw(android.graphics.Canvas(c.nativeCanvas, size.width.toInt(), size.height.toInt()))
        }
    }
}

private fun androidKeyCode(key: Key): Int = when (key) {
    Key.Escape -> KeyEvent.KEYCODE_ESCAPE
    Key.Enter -> KeyEvent.KEYCODE_ENTER
    Key.Tab -> KeyEvent.KEYCODE_TAB
    Key.Spacebar -> KeyEvent.KEYCODE_SPACE
    Key.Backspace -> KeyEvent.KEYCODE_DEL
    Key.DirectionUp -> KeyEvent.KEYCODE_DPAD_UP
    Key.DirectionDown -> KeyEvent.KEYCODE_DPAD_DOWN
    Key.DirectionLeft -> KeyEvent.KEYCODE_DPAD_LEFT
    Key.DirectionRight -> KeyEvent.KEYCODE_DPAD_RIGHT
    else -> 0
}
