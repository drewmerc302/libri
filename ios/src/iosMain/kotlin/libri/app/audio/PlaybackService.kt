package libri.app.audio

import android.content.Context

/** What the app asks of Android's playback service by its name; iOS has no service, and [AndroidAudio] answers (see docs/ios/FORKS-audio.md). */
object PlaybackService {
    /** The player, whose `bookId` is the audiobook it holds. */
    @kotlin.concurrent.Volatile var instance: AndroidAudio? = null
        internal set

    /** An audiobook has more files: its saved place goes with its own file. Any thread, the player not holding it. */
    fun moved(@Suppress("UNUSED_PARAMETER") context: Context, id: String, to: (Int) -> Int) { instance?.moved(id, to) }
}
