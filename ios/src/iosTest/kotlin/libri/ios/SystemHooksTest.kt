package libri.ios

import libri.app.platform.SystemHooks
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals

/** The crash on the first book opened: `performSelector` on void UIKit methods made Kotlin/Native abort reading the "result". */
class SystemHooksTest {
    @Test fun notifyingARootControllerDoesNotCrashAndCallsChanged() {
        var changed = 0
        SystemHooks.changed = { changed++ }
        try {
            SystemHooks.notify(UIViewController())
            SystemHooks.notify(null)
        } finally {
            SystemHooks.changed = null
        }
        assertEquals(2, changed)
    }
}
