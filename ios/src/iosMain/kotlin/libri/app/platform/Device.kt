@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.platform

import android.content.Context
import libri.app.kit.Surface
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIDevice

/** What this device can do with the drawing effects, set once at the start ([start]) and read by the ink, paper and kit. */
object Device {
    /**
     * Android's emulator has software graphics that crash on runtime shaders. The iOS simulator draws on the Mac's GPU
     * through Metal and runs them, so this is false there too: the ink and the kit's shader are not switched off on it.
     * [simulator] says whether this is the simulator.
     */
    val emulator: Boolean = false

    /** Running in the iOS simulator (UIKit's device model, or the simulator's environment variable). */
    val simulator: Boolean = NSProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"] != null ||
        UIDevice.currentDevice.model.contains("Simulator")

    /** Always on here: there is no software-graphics device to keep the ink off. */
    var inkAllowed: Boolean = !emulator
        private set

    /** Set when the device would not take the ink's shader: inks are then drawn clean. */
    @Volatile var inkBroken = false

    /** Set when the device would not take the shader of the lab inks (Typed, Worn): those alone are then drawn clean. */
    @Volatile var labInkBroken = false

    /** Whether the ink runs, as far as is known: allowed, and its shader taken. */
    val inkRuns: Boolean get() = inkAllowed && !inkBroken

    /** Whether the kit's shader runs (plain shadows stand in when it does not), and why not. */
    val kitShaded: Boolean get() = Surface.shared.shaded
    val kitProblem: String? get() = Surface.shared.problem

    fun start(context: Context) {
        inkAllowed = !emulator
    }
}
