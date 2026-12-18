package android.content.pm

import android.content.Intent
import platform.Foundation.NSBundle

/** What the app's Info.plist says of the app: name, version (CFBundleShortVersionString) and build (CFBundleVersion). */
class PackageInfo internal constructor(val packageName: String, val versionName: String?, val longVersionCode: Long) {
    @Suppress("DEPRECATION")
    val versionCode: Int get() = longVersionCode.toInt()
    fun getLongVersionCode(): Long = longVersionCode
}

class ApplicationInfo private constructor(val flags: Int, val packageName: String) {
    companion object {
        const val FLAG_SYSTEM = 1
        const val FLAG_DEBUGGABLE = 2

        /** Debuggable when the binary was built without optimization (Kotlin/Native's debug binary), as a debug APK is. */
        @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
        internal fun ofApp(): ApplicationInfo =
            ApplicationInfo(if (kotlin.native.Platform.isDebugBinary) FLAG_DEBUGGABLE else 0, NSBundle.mainBundle.bundleIdentifier ?: "droid")
    }
}

class PackageManager internal constructor() {
    class NameNotFoundException(message: String? = null) : Exception(message)

    /** The app's own package only; any other name is not installed here. */
    fun getPackageInfo(packageName: String, flags: Int): PackageInfo {
        val bundle = NSBundle.mainBundle
        if (packageName != bundle.bundleIdentifier) throw NameNotFoundException(packageName)
        val short = bundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
        val build = (bundle.objectForInfoDictionaryKey("CFBundleVersion") as? String)?.toLongOrNull() ?: 0L
        return PackageInfo(packageName, short, build)
    }

    /** The intent that opens the app; iOS has no launcher intent to carry, so a bare MAIN one. */
    fun getLaunchIntentForPackage(packageName: String): Intent? =
        if (packageName == NSBundle.mainBundle.bundleIdentifier) Intent("android.intent.action.MAIN").addCategory("android.intent.category.LAUNCHER") else null

    companion object {
        const val GET_META_DATA = 128
        internal val shared = PackageManager()
    }
}
