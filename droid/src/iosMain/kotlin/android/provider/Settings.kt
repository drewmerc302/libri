package android.provider

import android.content.ContentResolver
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

/** android.provider.Settings: the few system switches the app reads. */
object Settings {
    object Global {
        const val ANIMATOR_DURATION_SCALE = "animator_duration_scale"
        const val TRANSITION_ANIMATION_SCALE = "transition_animation_scale"
        const val WINDOW_ANIMATION_SCALE = "window_animation_scale"

        /** Animations are off (0) where the user turned on Reduce Motion, else the normal speed (1). */
        fun getFloat(resolver: ContentResolver, name: String, def: Float): Float = when (name) {
            ANIMATOR_DURATION_SCALE, TRANSITION_ANIMATION_SCALE, WINDOW_ANIMATION_SCALE -> if (UIAccessibilityIsReduceMotionEnabled()) 0f else 1f
            else -> def
        }
    }
}
