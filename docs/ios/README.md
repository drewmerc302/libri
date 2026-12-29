# Libri on iPhone and iPad

This is an iOS build of Libri: the same app, not a rewrite. The screens, the page view, the ink and paper, the
library, stats and settings are the Android app's own Kotlin sources, compiled for iOS. Experimental: it has run on
an iPad simulator, a real iPad mini and a real iPhone 15 Pro.

## Sync with Libri

This branch follows [Sadsnake1/libri](https://github.com/Sadsnake1/libri) `main`: each upstream release is merged in,
and whatever it needs on iOS is ported in the merge itself, so the branch always builds and passes its tests.

| Upstream | Merged into this branch | What the iOS side needed |
|---|---|---|
| Libri 104 to 107 (`c5ab4e1`, 2026-12-28) | `52ced7f`, 2026-12-29 | Pairing by sound and karaoke: core's new matching engine moved onto the port types, its C loops (`bead_rows.c`, `hearing.c`) built into the app from the same files, the decoding through AVFoundation, and locks that hold on Kotlin/Native. droid gained heat and charging state, a semaphore, `EnumMap` and files read as they stream. The new curl, slide and drawn papers came over as they are |
| Libri 103 (`8d63ff7`, 2026-12-21) | `ae4042a`, 2026-12-21 | Nothing new to port. Settings moved: the E-ink note is now in Settings › General and the turn animation in Aa › Navigation, so the iOS changes to both moved with them |
| Libri 102 (`3b0f7ab`, 2026-12-21) | `cbdb8c7`, 2026-12-21 | Word breaking for text selection with E-ink on, through Foundation; droid gained `Trace`, `Process` start times, frame metrics, `PathInterpolator`, `GradientDrawable`, text outlines and ScrollView keys; a Unicode class Kotlin/Native lacks (`\p{N}`) rewritten |
| Android 13 support (`6b7f7c5`) | `a966097`, 2026-12-19 | Nothing beyond the merge |
| README: downloads badge (`49ac9f5`, 2026-12-16) | the base of the port | |

Up to date with upstream `main` as of 2026-12-29.

## Fixes since the first push

Newest first. Each one is in [DIVERGENCES.md](DIVERGENCES.md) where it changes behavior shared with Android.

- **Quick taps** (`a4512c3`): a second or third tap on "next" while a page was still turning was sometimes lost. The turn
  was dropped when its page was not laid out the moment the one before ended; it now waits the few milliseconds.
- **A freeze while a page is inked** (`9076249`): now and then the app stopped for good on a blank page. The ink thread
  waited for the GPU inside a call the garbage collector waits for, while the GPU's answer waited behind a handler
  the collector had stopped. The wait is now one the collector does not wait for. In the port since `ea6f8e7`.
- **Page turns with E-ink on** (`baa5fd3`): a turn waited up to 4 seconds for the next page's ink, then changed the
  page with no motion, so over unbroken text it was hard to see that it had turned. On iOS a turn now starts at once
  and keeps the chosen slide or curl with E-ink on. Turns also take half as long again as on Android.
- **Ink drawn on the GPU** (`ea6f8e7`): the ink shader ran on the CPU and took 1.1 to 1.4 seconds a page on an iPad mini
  and an iPhone 15 Pro. Through Metal it takes 12 to 18 ms, and about 155 ms for the first page.
- **The back of a curling page** (`6d9239c`): it was solid black. It now shows as the paper.
- **Wheels with E-ink on** (`d35c90d`): with E-ink on a wheel does not roll, so a swipe moved the font, ink or paper
  choice one row with nothing to see, and a tap did nothing. A swipe or a tap on the picked row now opens the menu
  of choices.
- **A library restored on another device** (`9eb11a5`): an iOS folder bookmark works only on the device that made
  it, so a backup restored on a second device left every book asking for its folder, and picking it again added a
  new folder. Now the old addresses read through the folder picked on this device under the same name, and the folder
  asked for again keeps its address.
- **Libri 102 crash at launch** (in `cbdb8c7`): a regular expression using `\p{N}`, which Kotlin/Native does not
  support, failed the first time the library showed. Rewritten, with a test that runs on iOS.
- **Addresses from another bundle id** (`f893965`): books added by a build signed under another bundle id read again.
- **App icon** (`76be3fa`): the Android app's icon, for the iOS app.

<p align="center">
  <img src="shots/library.png" width="30%" alt="The library, dark theme">
  <img src="shots/reader.png" width="30%" alt="A page">
  <img src="shots/rtl.png" width="30%" alt="Right-to-left text">
</p>

## How it works

```
:app      Android UI (app/src/main/kotlin), unchanged ─┐
                                                       ├─ compiled for iOS by :ios
:droid    the Android APIs :app uses, on Skia + UIKit ─┘
:ios      iOS versions of :app's Android-only platform files (SQLite, audio, files, PDF, translation…)
:core     what the app knows        Kotlin Multiplatform: the same code on Android (JVM) and iOS
:engine   book in, pages out        Kotlin Multiplatform
iosApp/   the Xcode app: a thin Swift host for the Kotlin framework
```

- **`:engine` and `:core`** are now Kotlin Multiplatform modules with a JVM target (what Android uses, unchanged)
  and iOS targets. Their sources stayed where they were. The JDK classes they used (`java.io`, `java.text.Bidi`,
  line breaking, `Character` data, `Locale`, threads…) are now reached through small port types in
  `engine/src/port` and `core/src/port`: on the JVM each is the JDK class itself or a thin wrapper over it, so
  Android behaves as before; on iOS each is plain Kotlin. The Unicode tables behind the iOS side are generated by
  `tools/unicode` from ICU4J 79.1 and JDK 21's `Character` data; their parity tests run on JDK 21 and skip on others.
- **`:droid`** declares the Android classes the app uses (same packages, names and signatures as API 36:
  `View`, `ViewGroup`, `Canvas`, `Paint`, `StaticLayout`, `ValueAnimator`, `Handler`, widgets, resources…) and
  implements them on Skia (through Compose Multiplatform's skiko) and UIKit. One Compose view hosts the whole
  Android view tree and draws it on Skia; touches, the keyboard, VoiceOver and frame timing are bridged to UIKit.
  No AOSP code is copied. See [DROID.md](DROID.md) and the `droid-*.md` files.
- **`:ios`** compiles `app/src/main/kotlin` against `:droid`, except a short list of platform files (the Android
  database, audio service, file picker, PDF renderer, ML Kit translation and so on). Each of those is replaced by an
  iOS file with the same name, class and public members, so the shared code that calls it compiles as is. See
  [FORKS.md](FORKS.md), [FORKS-audio.md](FORKS-audio.md), [FORKS-files.md](FORKS-files.md) and
  [SHARED-SET.md](SHARED-SET.md).

### What this asks of the Android app

The Android app builds and behaves as before. The shared sources needed a few small edits (renamed members that
clashed with Kotlin properties, one constructor call, two call sites), and the engine and core gained limits on
pathological input. Every one is listed, with its reason, in [DIVERGENCES.md](DIVERGENCES.md).

The cost going forward: when `:app` starts using an Android API that `:droid` does not have yet, the iOS build stops
compiling (an unresolved reference in `:ios`), and `:droid` needs that API added. It fails at compile time, not at
run time on a phone.

## Build and run

You need a Mac with Xcode and a JDK 21. It has been built with Xcode 27.1. No Android SDK is needed for iOS: without
one, Gradle leaves `:app` out and says so.

- **Simulator:** open `iosApp/Libri.xcodeproj` and run the Libri scheme. Xcode's build step runs Gradle
  (`:ios:embedAndSignAppleFrameworkForXcode`), so the first build takes several minutes.
- **Your own iPhone or iPad:** create `iosApp/Local.xcconfig` (not committed) with your Apple team id, and a bundle id
  of your own if you like:

  ```
  DEVELOPMENT_TEAM = ABCDE12345
  PRODUCT_BUNDLE_IDENTIFIER = com.example.libri
  ```

- **From the command line:**

  ```
  cd iosApp
  xcodebuild -project Libri.xcodeproj -scheme Libri -destination 'generic/platform=iOS Simulator' build
  ```

The Xcode project is generated from `iosApp/project.yml` with [XcodeGen](https://github.com/yonaskolb/XcodeGen).
After editing `project.yml`, run `xcodegen generate` in `iosApp` and commit both.

## Tests

```
./gradlew jvmTest test                       # the JVM tests (also what Android's build uses)
./gradlew iosSimulatorArm64Test              # engine, core, droid and ios on an iOS simulator
./gradlew iosSimulatorArm64Test -Plibri.simulator="iPad Air 13-inch (M2)"   # on a simulator of your choice
```

| Suite | Tests |
|---|---|
| engine, JVM | 424 |
| engine, iOS simulator | 15 |
| core, JVM | 969 |
| core, iOS simulator | 22 |
| droid, iOS simulator | 263 |
| ios, iOS simulator | 117 |

`.github/workflows/check.yml` runs the JVM tests and Android lint on Linux, and the iOS tests and the app build on macOS.

## Status

Seen working on an iPad simulator (the library, reader and reading settings also on a real iPad mini):

- **Library:** covers, sort and filter, search, adding books and folders through the Files picker, removing a book
  with Undo, sharing.
- **Reader:** EPUB with page turns and tap zones, contents, go to page, search, highlights, bookmarks, the reading
  sheet, dictionary, dark theme and landscape. Hebrew, Arabic and CJK lay out with correct direction and digits.
  PDF and CBZ open and page; PDF zooms with a pinch.
- **Audiobooks:** play, skip, speed, sleep timer (including end of chapter), next file, resume, the lock-screen Now
  Playing card, and the position saved when the app goes to the background or is closed.
- **Read and listen:** a book paired with its audiobook by sound, listening from a chosen word, words lit as they are
  read (a line under the sentence with E-ink on), and the page turning by itself. Tried with a short made-up book
  read by a computer voice, not yet with a whole audiobook.
- **The rest:** every Settings screen, Stats and Reviews, backup export and import, Open in Libri from Files.

Known problems:

- **Android wording on iOS:** a few shared strings mention Android or ML Kit ("Android does not let apps take the
  Download folder", "Translated by Google, with ML Kit"). Fixing them means platform-aware strings in shared code.
- **System bars and orientation:** the app's choices (hide the status bar, dark status icons, hide the home
  indicator, lock the orientation) are published by `AndroidSystem` but not applied: the Swift host does not read
  them yet, so iOS keeps its defaults.
- **Translation** uses Apple's Translation framework instead of ML Kit. It has not been seen translating end to end,
  and downloaded languages cannot be removed from inside the app.
- **Audio:** iOS has no foreground service, so a headset's play button does nothing after the app is closed. Volume-key
  page turns work by polling the output volume.
- **Pairing** runs only while iOS lets the app run: nothing keeps it going once Libri is in the background.
- **Backup import** closes the app when it is done, since an iOS app cannot relaunch itself.
- **A crash** freezes the app for a few seconds while the crash report is cleaned, because the report's regular
  expressions are slow on Kotlin/Native.

Not tried yet: VoiceOver itself (only its accessibility tree was checked), opening a book in place from
iCloud Drive, and a long background audio session. Four audio playback tests are skipped in the simulator's test
runner, where AVPlayer cannot play.

## Licenses

The iOS build adds Compose Multiplatform and skiko (Apache 2.0), which bring Skia (BSD 3-clause), and Unicode and
ICU data (Unicode License V3) in the engine's generated tables. What that asks of the app, and what is still open,
is in the iOS section of [LICENSES.md](../LICENSES.md).
