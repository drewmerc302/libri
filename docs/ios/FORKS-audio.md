# iOS replacements of app/audio files

Files whose job is the Android platform itself are not compiled for iOS. The iOS module (`ios/src/iosMain/kotlin/libri/app/audio`)
declares the same classes (same package, name, constructor and public members), so `App.kt` (`audio = AndroidAudio(this)`,
`audioFacts = AudioFacts(this)`) and the screens compile unchanged.

| Android file | Why not shared | iOS backing | Differences |
| --- | --- | --- | --- |
| `AndroidAudio.kt` | Media3 `MediaController` to a service | `AndroidAudio.kt` (facade) over `PlayerCore.kt` (the state machine), `AvTransport.kt` (AVQueuePlayer, AVAudioSession), `NowPlaying.kt` (MPNowPlayingInfoCenter, MPRemoteCommandCenter), `AudioSupport.kt` (NSUserDefaults store, clock), `AudioUris.kt` | See below. |
| `PlaybackService.kt` | Media3 `MediaSessionService`, ExoPlayer, notification | its behavior is `PlayerCore`; an object of this name holds the player (`instance`) and hands on `moved`, which the shared sources ask for | See below. |
| `AudioFacts.kt` | `MediaMetadataRetriever`, `android.net.Uri` | `AudioFacts.kt` over `AVURLAsset` (length, common metadata, chapter groups, artwork) | Extra `metadataOf(uri)` (title, artist, album, length, chapters, picture) and `AudioMetadata`; the three Android members are the same. FLAC and Ogg pictures are read only where AVFoundation reads them. |
| `FastRows.kt`, `FastHearing.kt` | load the C loops of the pairing by sound from a JNI library | the same C files (`app/src/main/cpp`), compiled into the app by `beads.def` with a small stand-in for `jni.h` | No library to load, so the loops are always there. In a debug build on the simulator they are some 60 times as fast as the plain Kotlin. |
| `PhoneVoice.kt` | not forked: it compiles unchanged against droid's `android.speech.tts.Voice` and the iOS `OfflineVoice` | the shared file | |

## Behavior reproduced (PlaybackService and AndroidAudio)

- Places kept as `pos:<id>` = `index:positionMs:speed`, pauses as `paused:<id>` (wall clock), the last book as `last`, in the
  NSUserDefaults suite `booksmith_audio` (Android: the SharedPreferences of that name). Saved at every pause, file, stop,
  speed change, open, and each minute while playing.
- The step back after a pause (`pauseRewindMs`) and after an interruption (`interruptionRewindMs`); a place chosen while
  paused, or a book opened with `chosen`, starts with none. The pause outlives the player (kept per book).
- `skip` across file edges with `previousMs`; `seek` by index; play on a book heard to its end replays its last 30 s.
- Sleep timer in minutes with the 10 s fade (volume), cleared at the book's end and when it ran out while paused;
  end of chapter: the next chapter mark of a one-file book, else the file's end.
- Time heard by day, hour and book (`heardInGap`), taken once by `takeHeard`.
- Speed per audiobook (`setSpeed`, `rememberSpeed`, speed in the saved place), 0.5 to 3, `rate` = speed with the spectral
  time-pitch algorithm.
- Chapter steps for the lock screen's previous and next in a one-file book with chapters, 10 s steps in a one-file book
  without, Media3's file steps in a playlist; skip back and forward 10 s.
- Interruptions (a call, Siri) pause and give the book back with the step back; headphones pulled out pause (becoming noisy).
- Lock screen and Control Center: title (chapter or file), author, book, elapsed, length, rate, artwork (hook); play, pause,
  toggle, skip 10 s, previous, next, the scrubber, the rate.
- Troubles (`AndroidAudio.Trouble`, `trouble`, `onTrouble`): a file not there, no permission, an unsupported format.
- `onState` pushes twice a second while playing, and at every change, on the main thread; nothing is pushed while the app
  is in the background.
- Playing with the screen locked: `UIBackgroundModes` = `audio` (iosApp/project.yml), AVAudioSession category playback,
  mode spoken audio.

## Differences from Android

- **No service.** The player lives in the process; if the system kills the app, playback ends (Android's service has the
  same fate only when the task is swiped away). There is no `onPlaybackResumption` (a headset's play after the app was
  closed): the `last` key is written for it, nothing reads it.
- **Saving the place**: while playing, `pos:<id>` is written every 60 s and at pause, seek, file change and stop. Android also
  writes it when the task is removed or the service destroyed; here `PlayerCore.flush()` (time heard counted, place saved,
  the record told while playing) is called from `AndroidAudio` on `UIApplicationDidEnterBackgroundNotification`,
  `WillResignActive` and `WillTerminate`, so a swipe-away or kill loses no listening.
- **Files**: `file://` URLs and absolute paths are played as they are. Anything else goes to `AudioUris.bookmarkResolver`,
  the hook of the file layer for security-scoped bookmark strings: it resolves the string to an `NSURL` and keeps its scope
  open (`startAccessingSecurityScopedResource`) while the app runs. Without a resolver such a string plays as a file that
  is not there.
- **Timer**: an NSTimer on the main run loop, every 0.5 s, only while something moves (playing, a sleep timer, a file
  loading), in the common run loop modes. A periodic time observer does not fire while paused or loading, which the sleep
  timer and the detection of a file that will not play need. The sleep timer and the time heard are counted from a
  monotonic clock, as on Android, so a late tick loses nothing.
- **End of chapter** in a playlist pauses 80 ms before the file's end (a boundary time observer; Android's player message
  is at the very end). When the file's length is not yet known it falls back to pausing as the next file starts.
- **No `letGo`**: Android stops a player paused for ten minutes to release its decoder; AVPlayer keeps nothing running
  when paused, so it is not done. Play after a failure rebuilds the queue where it stood.
- **The record** (`ListenKeeper`: place and time heard written into the library, speed into the book's record) and the
  message of `Strings.Player.stopped` need `App`. `PlayerCore` calls the `Keeper` interface; `AndroidAudio.keeper` and
  `AndroidAudio.sayStopped` (both internal) are the hooks `LibriBootstrap` sets at startup (`ListenKeeper(app)` implements
  the three calls: `playing`, `stopped`, `speed`).
- **Context** is unused (the player needs nothing of it); `AndroidAudio.artworkOf` is a new public hook for the lock screen's
  cover (book id to image bytes); nothing in the app sets it.
- Android's legacy `heard` preference (time heard kept by an older version) is not read.
- `takeHeard` counts in the instance, not in the companion: two `AndroidAudio` objects do not share what was heard and not
  yet taken (the app makes one).

## Not done

- Chapters of an M4B in a test file (AVAssetWriter cannot write a chapter track without much code); `metadataOf` reads
  them through `chapterMetadataGroupsBestMatchingPreferredLanguages`, tested only for a file with none.

## Shared files that compile against droid unchanged (not forked)

`AudiobookSound.kt` (needs `libri.app.platform.AudioDecode`, a platform file), `ListenKeeper.kt` (`App`, `SystemClock`),
`Filling.kt`, `MapPairing.kt`, `MapJump.kt`, `Maps.kt`, `SoundHeard.kt`, `BookText.kt` (the pairing by sound),
`Pairs.kt`, `SyncBook.kt`, `SyncJump.kt` (`App`, `AudioDecode`, `PhoneVoice`), `PhoneVoice.kt` (`App`, `OfflineVoice`, droid's
`Voice`): they use no Android class droid lacks apart from what is named above.
