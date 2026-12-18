package libri.ios

import android.app.Application
import android.content.Intent
import android.net.Uri
import libri.app.audio.AndroidAudio
import libri.app.audio.Keeper
import libri.app.audio.ListenKeeper
import libri.app.audio.Place
import libri.app.kit.Strings
import libri.app.shell.App
import libri.app.shell.MainActivity
import libri.ios.platform.Addresses
import platform.Foundation.NSURL

/**
 * What Android's launcher does before the first Activity: the process's Application is made and its onCreate runs. Once
 * per process, on the main thread; the Activity (MainActivity, made by the host) finds it as its `application`.
 */
object LibriBootstrap {
    private var app: App? = null

    fun application(): App = app ?: App().also {
        app = it
        Application.launch(it)
        wireAudio(it)
        Intents.install(it)
    }

    /** The app's one Activity, made after the Application exists. */
    fun activity(): MainActivity {
        application()
        return MainActivity().also {
            // A file the system handed over before the screen existed is the launch intent, as on Android.
            pendingOpen?.let { open -> it.intent = open; pendingOpen = null }
            current = it
        }
    }

    private var current: MainActivity? = null
    private var pendingOpen: Intent? = null

    /**
     * "Open in": a file or link the system hands to the app (SwiftUI's onOpenURL), delivered as an ACTION_VIEW intent to the
     * activity (onNewIntent), or kept as its launch intent when the activity is not made yet. Main thread.
     */
    fun openInPlace(url: NSURL) {
        // The live URL's scope is opened here, on the main thread, and a bookmark kept: the address carries the grant on.
        val files = Addresses.files
        open(if (url.isFileURL() && files != null) files.openInAddress(url) else (url.absoluteString ?: return))
    }

    fun open(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        val activity = current
        if (activity != null) activity.deliverIntent(intent) else pendingOpen = intent
    }

    /**
     * The iOS player's two hooks, set where Android has them in the service (PlaybackService makes a ListenKeeper) and in
     * AndroidAudio (it tells the reader a book stopped through the app's own message).
     */
    private fun wireAudio(app: App) {
        val audio = app.platform.audio as? AndroidAudio ?: return
        val keeper = ListenKeeper(app)
        audio.keeper = object : Keeper {
            private fun placeOf(p: Place) = ListenKeeper.Place(p.id, p.index, p.positionMs, p.durationMs)
            override fun playing(place: Place) = keeper.playing(placeOf(place))
            override fun stopped(place: Place?) = keeper.stopped(place?.let { placeOf(it) })
            override fun speed(id: String, speed: Float) = keeper.speed(id, speed)
        }
        audio.sayStopped = { title -> app.say(Strings.Player.stopped(title)) }
    }
}
