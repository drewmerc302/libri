package libri.ios

import android.app.ActivityHooks
import android.content.ActivityNotFoundException
import android.content.DroidContext
import android.content.Intent
import android.net.Uri
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

class IntentsTest {
    @Test fun resolverOpensFileAddressesAndSkipsUnknownOnes() {
        val context = DroidContext()
        Intents.install(context)
        val file = File(NSTemporaryDirectory() + "intents-" + NSUUID().UUIDString + ".txt")
        file.writeText("hello")
        try {
            val fd = assertNotNull(context.contentResolver.openFileDescriptor(Uri.fromFile(file), "r"))
            assertEquals(5L, fd.getStatSize())
            fd.close()
            assertNull(context.contentResolver.openFileDescriptor(Uri.parse("bookmark:nothing"), "r"))
            assertNull(context.contentResolver.openFileDescriptor(Uri.parse("app://covers/none.bin"), "r"))
        } finally {
            file.delete()
        }
    }

    @Test fun theLaunchIntentAppRestartAsksForIsTakenAsMade() {
        Intents.install(DroidContext())
        ActivityHooks.onStartActivity!!(null, Intent("android.intent.action.MAIN").addCategory("android.intent.category.LAUNCHER"), -1)
    }

    @Test fun intentsNothingAnswersThrowNotFound() {
        Intents.install(DroidContext())
        val handler = ActivityHooks.onStartActivity!!
        assertFailsWith<ActivityNotFoundException> { handler(null, Intent("libri.nothing"), -1) }
        assertFailsWith<ActivityNotFoundException> { handler(null, Intent(Intent.ACTION_SEND), -1) }
        assertFailsWith<ActivityNotFoundException> { handler(null, Intent(Intent.ACTION_VIEW, Uri.parse("content://x/y")), -1) }
        assertFailsWith<ActivityNotFoundException> { handler(null, Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE), null), -1) }
    }
}
