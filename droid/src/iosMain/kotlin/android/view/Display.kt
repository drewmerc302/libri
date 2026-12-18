package android.view

import platform.UIKit.UIScreen

/** The screen: its refresh rate as UIScreen reports it. */
class Display internal constructor() {
    val refreshRate: Float get() = UIScreen.mainScreen.maximumFramesPerSecond.toFloat()
    fun getRefreshRate(): Float = refreshRate
    val displayId: Int get() = 0
    fun getDisplayId(): Int = 0

    companion object { internal val main = Display() }
}

/** The part of the screen a camera or sensor takes: its rectangles in the window's pixels. */
class DisplayCutout(val boundingRects: List<android.graphics.Rect>) {
    fun getBoundingRects(): List<android.graphics.Rect> = boundingRects
    val safeInsetTop: Int get() = boundingRects.filter { it.top <= 0 }.maxOfOrNull { it.bottom } ?: 0
    fun getSafeInsetTop(): Int = safeInsetTop
}
