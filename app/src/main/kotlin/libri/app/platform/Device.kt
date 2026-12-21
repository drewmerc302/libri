package libri.app.platform

import android.content.Context
import android.os.Build
import android.util.Log
import libri.app.kit.Surface
import java.io.File

/** What this device can do with the drawing effects, set once at the start ([start]) and read by the ink, paper and kit. */
object Device {
    /** The emulator: its software graphics (SwiftShader) crash on runtime shaders, so it keeps to the plainest drawing. */
    val emulator: Boolean = Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"

    /** Not on the emulator, unless a debug build has files/ink-on-emulator (adb shell run-as <package> touch it). */
    var inkAllowed: Boolean = !emulator
        private set

    /** Set when the phone would not take the ink's shader: inks are then drawn clean (why is in the log once). */
    @Volatile var inkBroken = false

    /** Set when the phone would not take the shader of the lab inks (Typed, Worn): those alone are then drawn clean. */
    @Volatile var labInkBroken = false

    /** Whether the ink runs, as far as is known: allowed, and its shader taken. */
    val inkRuns: Boolean get() = inkAllowed && !inkBroken

    /**
     * Whether a page turn keeps its animation with E-ink on. Not here: E-ink is for e-ink screens, where motion smears,
     * so no turn moves (the iOS build, whose screens are never e-ink, says yes).
     */
    val stillTurnsMove: Boolean = false

    /** How long a page turn's animation takes, as a share of its own time (the iOS build's is longer). */
    val turnPace: Float = 1f

    /** Whether the kit's shader runs (false on the emulator, where plain shadows stand in), and why not. */
    val kitShaded: Boolean get() = Surface.shared.shaded
    val kitProblem: String? get() = Surface.shared.problem

    fun start(context: Context) {
        inkAllowed = !emulator || File(context.filesDir, "ink-on-emulator").exists()
        if (!inkAllowed) Log.i("Libri", "Ink is off on the emulator (its SwiftShader crashes on the ink shader)")
    }
}
