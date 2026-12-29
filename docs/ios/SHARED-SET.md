# Shared set: Android UI sources compiled for iOS

`ios/build.gradle.kts` adds `app/src/main/kotlin/libri/app` as an iosMain srcDir (nothing is copied) and excludes the files below, relative to that root. The iOS fork of each excluded class sits in `ios/src/iosMain/kotlin/libri/app/...` with the same package and name.

## Shared (compiled unchanged against droid)

Everything under kit, page, ink, screens, shell, shared, and from platform/audio/store: AndroidText, AndroidPen, Pictures, AudiobookSound, ListenKeeper, Pairs, SyncBook, SyncJump, PhoneVoice (+ LaterVoice, languageOf), and the rest not listed below.

## Excluded (Android-only)

| File | Why | Replacement |
|---|---|---|
| platform/AndroidFiles.kt | Storage Access Framework, ContentResolver trees | fork (FORKS-files.md) |
| platform/AndroidSystem.kt | Activity/Intent/Settings plumbing | fork |
| platform/Device.kt | Build/Display/battery facts | fork |
| platform/HttpFetch.kt | HttpURLConnection | fork |
| platform/Hyphens.kt | Android hyphenation dictionaries | fork |
| platform/OfflineVoice.kt | TextToSpeech engine | fork |
| platform/AudioDecode.kt | MediaExtractor/MediaCodec/Media3 | fork |
| platform/PacketDecode.kt, PieceDecode.kt, SoundFiles.kt, SoundSink.kt | MediaCodec and Media3 parts of AudioDecode | none: the AudioDecode fork reads through `PcmDecoder` |
| platform/PdfDoc.kt | pdfium via JNI | fork |
| platform/ShareProvider.kt | ContentProvider | fork |
| platform/Translation.kt | ML Kit | fork |
| store/SqlStorage.kt, store/Made.kt | android.database SQLite | forks |
| audio/AndroidAudio.kt, PlaybackService.kt, AudioFacts.kt | Media3 service, MediaMetadataRetriever | forks |
| audio/FastRows.kt, FastHearing.kt | a JNI library | forks over the same C, built in |

## Placeholders

None left: PendingForks.kt is deleted; all six forks (AndroidFiles, AudioDecode, PdfDoc+PdfMatch+PdfLink, ShareProvider, Translation, OfflineVoice) are in ios/src/iosMain/kotlin/libri/app/platform.

## Bootstrap

`LibriBootstrap` (libri/ios/LibriApp.kt) makes the App, calls `Application.launch` (attach + onCreate), wires AndroidAudio's `keeper` (to ListenKeeper) and `sayStopped` (Strings.Player.stopped), then `MainViewController()` hosts `MainActivity` in `DroidViewController`.

Also at bootstrap (`LibriBootstrap.application()`): `Intents.install` (libri/ios/Intents.kt) sets droid's `ActivityHooks.onStartActivity` (share sheet for ACTION_SEND/SEND_MULTIPLE, system open for http/https/mailto VIEW, ActivityNotFoundException for the rest), registers `bookmark`, `app` and `file` openers with droid's ContentResolver (through `Addresses.pathOf`), and sets `AudioUris.bookmarkResolver`. `LibriBootstrap.open(url)` (called from Swift `.onOpenURL`) delivers an ACTION_VIEW intent through droid's `Activity.deliverIntent` (onNewIntent once created, else the launch intent).
