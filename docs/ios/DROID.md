# droid: the Android UI APIs on iOS

libri's Android UI (app/src/main/kotlin/libri/app: kit, page, ink, screens, shell, shared; about 40k lines) is plain
`android.view` objects drawing on `android.graphics.Canvas`, built in Kotlin, no XML, no Compose. Rewriting it for iOS
would be 40k lines of new UI with parity lost a little in every screen. Instead, the iOS app compiles those same source
files, unchanged, against **droid**: a Kotlin/Native module that declares the Android classes the app uses (same
packages, same names, same signatures) and implements them on Skia (skiko, through Compose Multiplatform) and UIKit.

## Rules

1. **Same package, same name, same signature** as the Android SDK (API 36), for exactly the members the app uses. A
   source file of the app must compile for iOS without a single edit. When a declaration cannot be made to match, say so;
   do not edit the app's file.
2. **Android semantics.** Behavior follows the Android docs and AOSP behavior the app relies on (measure specs, touch
   dispatch and interception, invalidation, animator timing, Paint flags, Canvas save/restore, Path fill types, Gravity,
   LinearLayout weights, ScrollView fling). Where Android leaves something to the platform (fonts, haptics, IME), use the
   iOS equivalent.
3. **Units are pixels**, as on Android. `Resources.displayMetrics.density` = `UIScreen.mainScreen.scale`; the Compose
   canvas draws in physical pixels, so the app's own dp-to-px math (kit/Tokens) is unchanged.
4. **Threads**: the main thread is the UIKit main thread. `Looper.getMainLooper()`, `Handler(mainLooper).post/postDelayed`
   run on the main dispatch queue (`dispatch_async` / `dispatch_after` on `dispatch_get_main_queue()`), cancellable by
   token. `Choreographer` frame callbacks run on the host's frame clock (Compose `withFrameNanos`). `SystemClock.uptimeMillis`
   / `elapsedRealtime` from `CLOCK_UPTIME_RAW` / `CLOCK_MONOTONIC` (mach time).
5. **No Android code is copied.** Implement from the public docs and observed behavior (the app's own code is MIT and may be
   read freely; AOSP sources must not be pasted in).

## Mapping

| Android | iOS implementation |
|---|---|
| `Canvas`, `Paint`, `Path`, `Matrix`, `Rect(F)`, `Color`, `PorterDuff`/`BlendMode`, path effects | `org.jetbrains.skia` Canvas/Paint/Path/Matrix33/PathEffect, one to one |
| `Shader`, `LinearGradient`, `RadialGradient`, `BitmapShader`, `ColorFilter`s, `ColorMatrix` | skia `Shader.makeLinearGradient` etc., `ColorFilter.makeMatrix` |
| `RuntimeShader` (AGSL) | skia `RuntimeEffect.makeForShader` (SkSL); AGSL differences (`half4 main(float2)`, `shader.eval`) translated at construction |
| `Bitmap`, `BitmapFactory`, `HardwareBuffer(Renderer)`, `PixelCopy` | skia `Bitmap`/`Image`/`Surface` (raster; Metal-backed where it matters) |
| `RenderNode`, `Picture` | skia `PictureRecorder` / `Picture`, drawn with the node's translation/alpha/clip |
| `Typeface`, `fonts.Font/FontFamily`, `TextPaint` | skia `Typeface` from the bundled assets via `FontMgr.makeFromData`, system fonts via `FontMgr.default` |
| `View`, `ViewGroup`, `FrameLayout`, `LinearLayout`, `ScrollView`, `HorizontalScrollView`, `OverScroller`, `EdgeEffect`, `ImageView`, `Button`, `PopupWindow` | droid's own view system (measure/layout/draw/dispatch), drawn into one Compose `Canvas` |
| `MotionEvent`, `VelocityTracker`, `ViewConfiguration`, `GestureDetector`, `ScaleGestureDetector` | built from Compose pointer events (multi-touch, pointer ids, historical points) |
| `ValueAnimator`, `Animator`, interpolators, `Choreographer` | droid's own, driven by the host frame clock |
| `TextView`, `EditText`, `android.text.*` spans, `StaticLayout`, `Layout`, `TextUtils` | skia `paragraph` (ParagraphBuilder, TextStyle, placeholders for spans); EditText = a native `UITextField` overlaid at the view's bounds |
| `AccessibilityNodeInfo`, `AccessibilityNodeProvider`, `AccessibilityManager` | the node tree is turned into `UIAccessibilityElement`s on the host, which VoiceOver reads (see droid-a11y.md) |
| `Context`, `Activity`, `Application`, `Resources`, `AssetManager`, `Configuration` | droid's own; assets from the app bundle's `assets/` folder; the host drives the Activity lifecycle |
| `HapticFeedbackConstants` / `View.performHapticFeedback` | `UIImpactFeedbackGenerator` / `UISelectionFeedbackGenerator` |
| `ClipboardManager` | `UIPasteboard` |
| `InputMethodManager` | first responder of the overlaid `UITextField` |

## The host

`DroidHost(activity)` is a composable: one full-size `Canvas` that measures and lays out the activity's content view at
the composable's pixel size, draws it with `drawIntoCanvas { it.nativeCanvas }` wrapped in a droid `Canvas`, and turns
Compose pointer events into `MotionEvent`s for `dispatchTouchEvent`. `View.invalidate()` bumps a frame counter the
Canvas reads, so the next frame redraws; `requestLayout()` marks the tree and the next frame lays out first. Window
insets (safe area) reach the app through droid's `WindowInsets` and the platform `SystemControls.insets()`.

## What the iOS build does not share

Files whose job is the Android platform itself are not compiled for iOS; the iOS app supplies its own classes with the
same names and members, listed in `docs/ios/FORKS.md` with the reason for each: platform/ (AndroidFiles, AndroidSystem,
Device, HttpFetch, Hyphens, ShareProvider, PdfDoc, Translation, OfflineVoice, AudioDecode), audio/ (PlaybackService,
AndroidAudio, AudioFacts, FastRows, FastHearing), store/ (SqlStorage on SQLite through a cinterop of `sqlite3.h`, Made). AndroidText and AndroidPen are
shared and compile against droid.
