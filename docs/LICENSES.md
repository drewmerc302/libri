# Licenses

Libri's code is MIT (`LICENSE`). The icons are Lucide's, unchanged, plus one from Lucide Lab. About shows every
license text in full. This page is not legal advice.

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

New fonts: OFL 1.1 only, their license file in `app/src/main/assets/licenses/`. New icons: from Lucide by name,
through `tools/lucide.py`. A new dependency, if ever: MIT, BSD, ISC or Apache 2.0 only, added here.

## Brought by Media3 and ML Kit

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
