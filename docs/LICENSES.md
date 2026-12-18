# Licenses

Libri's own code is MIT (`LICENSE`). No code in it is copied or translated from another project.
The icons are the one thing taken whole from elsewhere: they are Lucide's, unchanged (Pavel's
decision of 2026-11-28), and one from Lucide Lab, Lucide's own set of further icons under the same license
(Spacing's list-chevrons-up-down, Pavel's choice of 2026-12-02).

A few things that are not our code still end up inside the app. Each comes with a license that
asks for its text to travel with it. That is a condition of using them, not a courtesy, so the
About screen shows each text in full. This page is not legal advice.

| What ships | License | What it asks |
|---|---|---|
| Kotlin's standard library (compiled into the app) | Apache License 2.0 | Include the license text and any NOTICE file |
| Each bundled font (Literata, Atkinson Hyperlegible Next, Libre Baskerville, Merriweather, Libron, Readerly, Lexend) | SIL Open Font License 1.1 | Include the copyright line and the license text; do not sell the font by itself; a changed font must not use a reserved name |
| Media3 (the audiobook player) and what it brings: AndroidX libraries, Guava, Kotlin's coroutines (listed below) | Apache License 2.0 | Include the license text and any NOTICE file |
| The icons: Lucide (`res/drawable/ic_*.xml`, made from `design/icons/lucide/*.svg` by `tools/lucide.py`) | ISC. Some of the icons come from Feather, which is MIT | Include both notices. They are one file, `app/src/main/assets/licenses/lucide.txt`, copied from Lucide's package, with Lucide Lab's notice after them (`design/icons/LICENSE-lucide-lab.txt`, its icon in `design/icons/lucide-lab/`) |
| ML Kit translation | Google's ML Kit terms. It is not open source | Follow those terms; say in About that translation uses it and fetches language models from Google. An app shop that takes only open-source apps will not take a build with it |
| What ML Kit brings from Google Play services: base, basement, tasks (listed below) | Android Software Development Kit License, Google's terms. Not open source | Follow those terms |
| What ML Kit brings that is open source: AndroidX libraries (AppCompat among them), Google's datatransport, Firebase's components and encoders, OkHttp, Okio, javax.inject (listed below) | Apache License 2.0 | Include the license text and any NOTICE file |
| The paper tiles (`app/src/main/assets/papers/`) | MIT, as Libri's own code: made for Libri, in code (below) | Nothing |
| The Android platform | Not shipped: it is on the phone | Nothing |

Rules that follow:

- **Before a font is added**, read the license file that comes with it and put that file in
  `app/src/main/assets/licenses/`. Only OFL 1.1 fonts are added. Amazon's fonts (Bookerly, Ember)
  are never copied, traced, shipped or modified.
- **Before an icon is added**, take it from Lucide by name and convert it with `tools/lucide.py`.
  Icons are not redrawn and not taken from any other set, Lucide Lab aside where Pavel picks one.
- **Build tools** (Gradle, the Android Gradle Plugin, the Kotlin compiler) and **JUnit** are used
  to build and test. They do not ship, so they need no notice.
- **If a dependency is ever added** (the plan has none), it is added to this table in the same
  change, and only under MIT, BSD, ISC or Apache 2.0. Never GPL or AGPL.
- **When Media3 or ML Kit changes version**, the list below is made again from
  `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`, and a library under a new license gets
  its row above.

## The paper tiles

Papyrus, Fiber and Pique are gray tiles shipped in `app/src/main/assets/papers/` (`papyrus.webp`, `fiber.webp`,
`pique.webp`). Each was generated in code for Libri, from a recipe set with the sliders of Libri's own paper lab:
seamless noise, cells and strokes, lit from the top left. No scan, no photograph, no texture pack, nothing copied.
The script that made them is `libri-ink-paper-handover/tiles-generator.py` at the repository's root (Python with
NumPy, Pillow and SciPy; it is not part of the build), and `tiles-info.json` beside it gives each tile's depth and
size. `pique-height.png` is Pique's true height, worked out from its tile by the desk's `height` command
(`desk/src/main/kotlin/libri/desk/Heighten.kt`). The other papers (Dusk, Onionskin, Felt, Laid) ship no picture at
all: `PaperPainter` draws them on the phone. All of them are Libri's own work, under its MIT license.

## What Media3 and ML Kit bring with them

The app names five libraries (`app/build.gradle.kts`): `media3-exoplayer`, `media3-session` and `media3-inspector`
1.11.1, ML Kit's `translate` 17.0.3 and `language-id` 17.0.6. They bring these with them (the release build's classpath
on 6 December 2026). The release
build's shrinker drops the code nothing calls, so not all of it ends up in the APK; the
notices cover all of it. Libri's own code calls none of them but Media3 and ML Kit (CONTRIBUTING.md, rule 3), Guava's
future where Media3's player service answers with one.

| Library | Brought by | License |
|---|---|---|
| Media3: common, container, database, datasource, decoder, extractor | Media3 | Apache License 2.0 |
| AndroidX: annotation, annotation-experimental, collection, concurrent-futures, core, core-ktx, exifinterface, media, versionedparcelable | Media3 | Apache License 2.0 |
| AndroidX: lifecycle (common, runtime, process, service, livedata, viewmodel, viewmodel-savedstate), arch core, savedstate, profileinstaller, startup, tracing | Media3 and ML Kit | Apache License 2.0 |
| AndroidX: appcompat, appcompat-resources, activity, fragment, loader, viewpager, customview, drawerlayout, cursoradapter, emoji2, emoji2-views-helper, vectordrawable, vectordrawable-animated, interpolator, resourceinspection-annotation | ML Kit (its common part asks for AppCompat) | Apache License 2.0 |
| Guava, with failureaccess and listenablefuture | Media3 | Apache License 2.0 |
| Kotlin's coroutines (kotlinx-coroutines-core, -android), JetBrains annotations | AndroidX lifecycle | Apache License 2.0 |
| ML Kit: common, translate, language-id, language-id-common (with the translation engine's native libraries) | ML Kit | ML Kit Terms of Service. Not open source |
| Google Play services: base, basement, tasks | ML Kit | Android Software Development Kit License. Not open source |
| Google's datatransport: transport-api, transport-runtime, transport-backend-cct | ML Kit | Apache License 2.0. Its sending parts are taken out in the manifest |
| Firebase: components, annotations, encoders, encoders-json | ML Kit | Apache License 2.0 |
| OkHttp 3.0.0, Okio 1.6.0 | ML Kit | Apache License 2.0 |
| javax.inject | ML Kit (datatransport) | Apache License 2.0 |

## The iOS build

The iOS build (`docs/ios/README.md`) ships the same app code, the same fonts and icons, and these besides. Nothing of
Media3 or ML Kit is in it.

| What ships | License | What it asks |
|---|---|---|
| Compose Multiplatform (runtime, UI, foundation) and skiko, which host the app's views and draw them | Apache License 2.0 | Include the license text and any NOTICE file |
| Skia, inside skiko, with the third-party code Skia builds in | BSD 3-clause for Skia; its parts under their own licenses (not yet listed) | Include the copyright notices and license texts |
| The engine's Unicode tables for iOS (`engine/src/port/common/kotlin/libri/engine/port/`: Unicode character data, and ICU 79.1's compiled line breaking rules), made by `tools/unicode` | Unicode License V3 | Include the notice: `app/src/main/assets/licenses/Unicode-3.0.txt` |
| The iOS frameworks (UIKit, AVFoundation, PDFKit, Translation…) | Not shipped: they are on the device | Nothing |

Open, for a decision before an iOS release:

- **The About screen** lists its license files by hand (`AboutPages.kt`), so it does not show `Unicode-3.0.txt` or
  the Skia notices yet. Android does not need them: nothing on the JVM side references the tables, so R8 leaves them out of the APK.
- **The line breaker follows ICU's code.** `LineBreakRules.kt` runs ICU's compiled rules with the loop of ICU's
  `RuleBasedBreakIterator.handleNext`, so that Libri breaks lines on iOS exactly where ICU (and so Android) does. That
  is code translated from another project, which this page says Libri has none of. ICU's license allows it with the
  notice above; whether Libri wants it is a call for the project.
