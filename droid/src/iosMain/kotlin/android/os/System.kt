package android.os

import java.util.concurrent.Executor
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoThermalState
import platform.Foundation.NSProcessInfoThermalStateDidChangeNotification
import platform.Foundation.thermalState
import platform.UIKit.UIDevice
import platform.posix.CLOCK_MONOTONIC_RAW
import platform.posix.CLOCK_THREAD_CPUTIME_ID
import platform.posix.CLOCK_UPTIME_RAW
import platform.posix.clock_gettime_nsec_np

/** Clocks as the docs give them: uptime stops in sleep (CLOCK_UPTIME_RAW), elapsedRealtime does not (CLOCK_MONOTONIC_RAW). */
object SystemClock {
    fun uptimeMillis(): Long = (clock_gettime_nsec_np(CLOCK_UPTIME_RAW.toUInt()) / 1_000_000UL).toLong()
    fun uptimeNanos(): Long = clock_gettime_nsec_np(CLOCK_UPTIME_RAW.toUInt()).toLong()
    fun elapsedRealtime(): Long = (clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW.toUInt()) / 1_000_000UL).toLong()
    fun elapsedRealtimeNanos(): Long = clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW.toUInt()).toLong()
    fun currentThreadTimeMillis(): Long = (clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID.toUInt()) / 1_000_000UL).toLong()
    fun sleep(ms: Long) { platform.Foundation.NSThread.sleepForTimeInterval(ms / 1000.0) }
}

object Build {
    val MANUFACTURER: String = "Apple"
    val BRAND: String = "Apple"
    val MODEL: String get() = UIDevice.currentDevice.model
    val DEVICE: String get() = UIDevice.currentDevice.model
    val PRODUCT: String get() = UIDevice.currentDevice.model
    val HARDWARE: String = "apple"
    val FINGERPRINT: String get() = "Apple/${UIDevice.currentDevice.systemName}/${UIDevice.currentDevice.systemVersion}"
    const val UNKNOWN = "unknown"

    object VERSION {
        /** The Android API level droid presents (36): what the app's `SDK_INT >= n` checks branch on. */
        const val SDK_INT: Int = 36
        const val CODENAME = "REL"
        val RELEASE: String get() = UIDevice.currentDevice.systemVersion
        val INCREMENTAL: String get() = NSProcessInfo.processInfo.operatingSystemVersionString
    }

    object VERSION_CODES {
        const val BASE = 1
        const val LOLLIPOP = 21
        const val M = 23
        const val N = 24
        const val O = 26
        const val P = 28
        const val Q = 29
        const val R = 30
        const val S = 31
        const val S_V2 = 32
        const val TIRAMISU = 33
        const val UPSIDE_DOWN_CAKE = 34
        const val VANILLA_ICE_CREAM = 35
        const val BAKLAVA = 36
    }
}

/** The battery as UIDevice has it (level 0..1, state). */
class BatteryManager {
    internal object Shared { val instance: BatteryManager by lazy { BatteryManager() } }

    fun getIntProperty(id: Int): Int {
        UIDevice.currentDevice.batteryMonitoringEnabled = true
        return when (id) {
            BATTERY_PROPERTY_CAPACITY -> (UIDevice.currentDevice.batteryLevel * 100f).toInt().coerceAtLeast(-1)
            else -> Int.MIN_VALUE
        }
    }

    val isCharging: Boolean get() {
        UIDevice.currentDevice.batteryMonitoringEnabled = true
        val s = UIDevice.currentDevice.batteryState
        return s == platform.UIKit.UIDeviceBatteryState.UIDeviceBatteryStateCharging || s == platform.UIKit.UIDeviceBatteryState.UIDeviceBatteryStateFull
    }

    companion object {
        const val ACTION_CHARGING = "android.os.action.CHARGING"
        const val ACTION_DISCHARGING = "android.os.action.DISCHARGING"
        const val EXTRA_LEVEL = "level"
        const val EXTRA_SCALE = "scale"
        const val EXTRA_STATUS = "status"
        const val EXTRA_PLUGGED = "plugged"
        const val EXTRA_PRESENT = "present"
        const val EXTRA_TEMPERATURE = "temperature"
        const val EXTRA_VOLTAGE = "voltage"
        const val BATTERY_STATUS_UNKNOWN = 1
        const val BATTERY_STATUS_CHARGING = 2
        const val BATTERY_STATUS_DISCHARGING = 3
        const val BATTERY_STATUS_NOT_CHARGING = 4
        const val BATTERY_STATUS_FULL = 5
        /** The charge in microampere hours: iOS does not say, so it is Int.MIN_VALUE, as Android's where it is not known. */
        const val BATTERY_PROPERTY_CHARGE_COUNTER = 1
        const val BATTERY_PROPERTY_CAPACITY = 4
    }
}

/** The phone's heat as NSProcessInfo has it: fair is Android's light, serious its severe. iOS has nothing at Android's moderate. */
class PowerManager {
    fun interface OnThermalStatusChangedListener {
        fun onThermalStatusChanged(status: Int)
    }

    private val watching = HashMap<OnThermalStatusChangedListener, Any>()

    val currentThermalStatus: Int get() = when (NSProcessInfo.processInfo.thermalState) {
        NSProcessInfoThermalState.NSProcessInfoThermalStateFair -> THERMAL_STATUS_LIGHT
        NSProcessInfoThermalState.NSProcessInfoThermalStateSerious -> THERMAL_STATUS_SEVERE
        NSProcessInfoThermalState.NSProcessInfoThermalStateCritical -> THERMAL_STATUS_CRITICAL
        else -> THERMAL_STATUS_NONE
    }

    /** Told on the main thread, any thread asking. */
    fun addThermalStatusListener(listener: OnThermalStatusChangedListener) {
        val held = NSNotificationCenter.defaultCenter.addObserverForName(NSProcessInfoThermalStateDidChangeNotification, null, NSOperationQueue.mainQueue) {
            listener.onThermalStatusChanged(currentThermalStatus)
        }
        libri.engine.port.synchronized(watching) { watching.put(listener, held) }?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
    }

    fun removeThermalStatusListener(listener: OnThermalStatusChangedListener) {
        libri.engine.port.synchronized(watching) { watching.remove(listener) }?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
    }

    companion object {
        const val THERMAL_STATUS_NONE = 0
        const val THERMAL_STATUS_LIGHT = 1
        const val THERMAL_STATUS_MODERATE = 2
        const val THERMAL_STATUS_SEVERE = 3
        const val THERMAL_STATUS_CRITICAL = 4
        internal val instance: PowerManager by lazy { PowerManager() }
    }
}

/** What the app asks of StrictMode is a debugging aid on Android: here every policy is accepted and nothing is watched. */
object StrictMode {
    fun interface OnThreadViolationListener {
        fun onThreadViolation(v: android.os.strictmode.Violation)
    }

    class ThreadPolicy private constructor() {
        class Builder {
            fun detectAll(): Builder = this
            fun detectDiskReads(): Builder = this
            fun detectDiskWrites(): Builder = this
            fun detectNetwork(): Builder = this
            fun detectCustomSlowCalls(): Builder = this
            fun permitAll(): Builder = this
            fun penaltyLog(): Builder = this
            fun penaltyDeath(): Builder = this
            fun penaltyListener(executor: Executor, listener: OnThreadViolationListener): Builder = this
            fun build(): ThreadPolicy = ThreadPolicy()
        }

        companion object { val LAX: ThreadPolicy = ThreadPolicy() }
    }

    private var current: ThreadPolicy = ThreadPolicy.LAX
    fun setThreadPolicy(policy: ThreadPolicy) { current = policy }
    fun getThreadPolicy(): ThreadPolicy = current
}
