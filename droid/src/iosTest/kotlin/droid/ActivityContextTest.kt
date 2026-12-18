package droid

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** An Activity's links to the process: the app casts `applicationContext` to its own Application class. */
class ActivityContextTest {
    private class MyApp : Application()

    @Test
    fun applicationContextOfAnActivityIsTheLaunchedApplication() {
        val app = MyApp()
        Application.launch(app)
        val activity = object : Activity() {}
        assertSame(app, activity.applicationContext)
        assertSame(app, activity.getApplicationContext())
        assertSame(app, activity.application)
        assertSame(app, app.applicationContext)
    }

    @Test
    fun intentBeforeCreateBecomesTheLaunchIntent() {
        val activity = object : Activity() {}
        val view = Intent(Intent.ACTION_VIEW, Uri.parse("file:///tmp/a.epub"))
        activity.deliverIntent(view)
        assertSame(view, activity.intent)
        assertEquals("file:///tmp/a.epub", activity.intent?.data.toString())
    }
}
