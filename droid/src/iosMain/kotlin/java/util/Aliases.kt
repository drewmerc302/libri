package java.util

// java.util types :core already stands in for: the same classes, so a Calendar or a Locale made by the app is the one
// core's functions take. The members the app calls that core's lack are extensions in package kotlin
// (kotlin/UtilExt.kt). See docs/ios/droid-jvm.md.

typealias Calendar = libri.core.port.Calendar
typealias Locale = libri.core.port.Locale
typealias TimeZone = libri.core.port.TimeZone
typealias TreeMap<K, V> = libri.core.port.TreeMap<K, V>
