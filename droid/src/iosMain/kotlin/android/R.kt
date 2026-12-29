package android

/**
 * android.R: the platform's resource ids the app names. `content` is the id of the window's content frame (the same
 * number the decor view gives it); the accessibility action ids are the SDK's values, and `closeButton` is the id the
 * platform gives to the close key of its own dialogs (the app tags its close key with it).
 */
object R {
    object id {
        const val content = 0x01020002
        const val closeButton = 0x01020027
        const val button1 = 0x01020019
        const val button2 = 0x0102001a
        const val button3 = 0x0102001b
        const val accessibilityActionScrollUp = 0x01020038
        const val accessibilityActionScrollLeft = 0x01020039
        const val accessibilityActionScrollDown = 0x0102003a
        const val accessibilityActionScrollRight = 0x0102003b
        const val accessibilityActionSetProgress = 0x0102003d
    }
}
