# droid: graphics, os, util and content layer

Module `:droid` (Kotlin/Native, iosArm64 and iosSimulatorArm64). It declares Android SDK classes in their own packages
with API 36 signatures, backed by Skia (skiko, Compose Multiplatform 1.9.3) and UIKit/Foundation. Sources are in
`droid/src/iosMain/kotlin/<package>`; tests in `droid/src/iosTest/kotlin/droid`. Only the members libri's iOS-built code
(ink, kit, page, screens, shell, shared; not platform/, audio/, store/) calls are implemented.

Checks: `:droid:compileKotlinIosArm64`, `:droid:compileKotlinIosSimulatorArm64`, `:droid:iosSimulatorArm64Test`
(run on an iPad simulator, iOS 26.5). The module opts in to `ExperimentalForeignApi` and passes
`-Xallow-kotlin-package` (needed for `kotlin.Runnable`).

## Conventions

- Android's `getX()/setX()` pairs are Kotlin properties (`paint.color`); explicit `getX`/`setX` functions exist beside
  them only where the app calls that form (setShadowLayer, setBounds, setLocalMatrix, getPixels, getFontMetrics, ...).
- Nothing is rendered by the platform's own View system: classes draw through `org.jetbrains.skia.Canvas`.
- Colors are ARGB ints as on Android; a Bitmap is premultiplied BGRA_8888 raster memory.

## android.graphics

| Android class | Backing | Members covered | Known differences |
|---|---|---|---|
| Canvas | skia Canvas (over a Bitmap, a skia canvas, or a recorder) | save/restore/restoreToCount/saveLayer/saveLayerAlpha, translate/scale/rotate/skew/concat/setMatrix/getMatrix, clipRect/clipOutRect/clipPath (rect clips are not anti-aliased, path clips are), drawColor (+BlendMode)/drawPaint/drawPoint/drawLine/drawRect/drawRoundRect/drawOval/drawCircle/drawArc/drawPath, drawBitmap (4 forms), drawPicture, drawRenderNode, drawText (String, CharSequence, CharArray), 12-argument drawVertices with VertexMode | drawBitmap samples LINEAR only if `paint.isFilterBitmap`, else NEAREST, as Android's. drawVertices draws its colors as they are with no shader and modulates the shader with them otherwise, as Android does (Skia would blend in the paint's color). Software only: no hardware-canvas distinction. |
| Paint | skia Paint + Font + TextLine built on demand | flags (isAntiAlias, isDither, isFilterBitmap, isUnderlineText...), color, alpha, style, strokeWidth/Cap/Join/Miter, shader, colorFilter, xfermode, blendMode, pathEffect, setShadowLayer (drop-shadow image filter, sigma = 0.57735*r + 0.5), typeface, textSize, textScaleX, textSkewX, letterSpacing, wordSpacing, textAlign, fontFeatureSettings, fontVariationSettings, measureText forms, breakText, getTextBounds, fontMetrics/FontMetricsInt, ascent/descent, fontSpacing, getTextPath (each glyph's outline from the font that draws it) | Letter and word spacing are done by positioning a TextBlob glyph by glyph (no ligature shaping across them). A Font without a typeface draws nothing on iOS, so a real typeface is always resolved. Variation and feature strings use the CSS `'wght' 700` style as Android. |
| Path | skia Path | moveTo/lineTo/quadTo/cubicTo/arcTo/close/reset/rewind/addRect/addRoundRect (rect, radii array, rx/ry)/addCircle/addOval/addPath/offset/transform/computeBounds/isEmpty/fillType/op (UNION, INTERSECT, DIFFERENCE, XOR, REVERSE_DIFFERENCE) | `op` replaces the internal skia path (Path.makeCombining); same result as Android. |
| Matrix | own 3x3 row-major, converts to Matrix33 | set/pre/post of translate, scale, rotate, skew, concat; setRectToRect, setPolyToPoly (partial), invert, mapPoints/mapRect/mapVectors/mapRadius, getValues/setValues, reset, isIdentity | setPolyToPoly handles 1 to 4 point cases only through the common affine ones. |
| Rect, RectF, Point, PointF | pure Kotlin | full common API (width/height/center, offset, inset, union, intersect, contains, set, round, toShortString) | None. |
| Color | pure Kotlin | constants, alpha/red/green/blue/rgb/argb, parseColor, HSVToColor, colorToHSV, luminance | Color-space (Color class instance, Color.valueOf) APIs absent; the int form only. |
| ColorSpace, PixelFormat | constants | ColorSpace.Named SRGB / LINEAR_SRGB / DISPLAY_P3 and `get`; PixelFormat constants | Color spaces are not applied to drawing. |
| PorterDuff, PorterDuff.Mode, PorterDuffXfermode, BlendMode | skia BlendMode (by name, ADD maps to PLUS) | all modes | None known. |
| Shader, Shader.TileMode | skia Shader (resolved lazily, cached) | setLocalMatrix/getLocalMatrix, TileMode CLAMP/REPEAT/MIRROR/DECAL | Shader objects resolve per use (filter flag). |
| LinearGradient, RadialGradient | skia gradients | both constructors of each (colors+stops, two colors) | Input validation messages mirror Android's. |
| BitmapShader | `Bitmap.image().makeShader` | ctor(bitmap, tileX, tileY), filterMode property (FILTER_MODE_LINEAR/NEAREST/DEFAULT) | Sampler uses `FilterMipmap` without mip levels. |
| RuntimeShader | skia RuntimeEffect + RuntimeShaderBuilder | ctor(AGSL), setColorUniform (layout(color), unpremultiplied sRGB), setFloatUniform (1 to 4 floats, array), setIntUniform, setInputShader, setInputBuffer | AGSL is SkSL, so programs compile as written. A compile error throws IllegalArgumentException (skia raises `kotlin.Error`, wrapped). Unknown uniform names throw (checked against the declarations in the source, since skia silently ignores them). |
| ColorFilter, ColorMatrix, ColorMatrixColorFilter, LightingColorFilter, PorterDuffColorFilter | skia ColorFilter | matrix set/reset/setSaturation/setScale/postConcat; array and matrix ctors; lighting mul/add | Android's translation column is 0..255; droid divides columns 4, 9, 14, 19 by 255 for skia. |
| PathEffect, CornerPathEffect, DashPathEffect | skia PathEffect | ctors | None known. |
| Outline | pure Kotlin holder | setRoundRect, setRect, setEmpty, alpha | Read by `View` for `outlineProvider` / `clipToOutline` clipping (rounded rect and oval). |
| Bitmap, Bitmap.Config, Bitmap.CompressFormat | skia Bitmap raster (BGRA premul) + cached Image | width/height/config, getPixel/setPixel/getPixels/setPixels, eraseColor, copy, extractAlpha, sameAs, compress (PNG, JPEG, WEBP to OutputStream), recycle/isRecycled, prepareToDraw, allocationByteCount/byteCount, hasAlpha, setHasAlpha, wrapHardwareBuffer; createBitmap(w,h,cfg), (w,h,cfg,alpha), (IntArray...), (src), (src,x,y,w,h), (src,x,y,w,h,matrix,filter), (Picture...), createScaledBitmap | Config.HARDWARE and others all store BGRA 8888 (RGB_565 and ALPHA_8 are not packed). `wrapHardwareBuffer` copies. Mutability flags are accepted, not enforced. |
| BitmapFactory, BitmapFactory.Options | `Image.makeFromEncoded` | decodeByteArray, decodeStream, decodeFile, Options.inSampleSize/inMutable/inPreferredConfig/outWidth/outHeight/inJustDecodeBounds | webp, png and jpeg decode on iOS (tested). Sampling is by integer subsample after decode, not in the codec. |
| Picture | skia PictureRecorder | beginRecording/endRecording/draw/width/height | None known. |
| RenderNode | skia Picture + transform/alpha | ctor(name), setPosition, left/top/right/bottom, translationX/Y/Z, alpha, scaleX/Y, rotation, pivotX/Y, clipToBounds (default true), beginRecording/endRecording/hasDisplayList/discardDisplayList, setHasOverlappingRendering, setForceDarkAllowed, setUseCompositingLayer | Replays on the CPU/skia path of whichever canvas draws it. Alpha is applied as a layer. translationZ and elevation are stored, not drawn. |
| HardwareBufferRenderer (+ RenderRequest, RenderResult) | draws the root RenderNode on the GPU (`GpuBaker`: a Skia Metal context of its own, into a shared texture) and copies it into the buffer's raster Bitmap. The wait is Metal's `waitUntilCompleted`, never Skia's `readPixels`, which can hang the app against the garbage collector | setContentRoot, obtainRenderRequest().setColorSpace().draw(executor, callback), RenderResult.status/fence, close | Minimal. Drawn on the CPU instead with no Metal device or while the app is in the background, where iOS refuses GPU work. The ink shader over a page takes 12 to 18 ms this way (about 155 ms for the first) against 1.1 to 1.4 s on the CPU (iPad mini, iPhone 15 Pro). Rendering is synchronous; the callback is run through the executor afterwards; the fence is already signaled. |
| HardwareRenderer (+ FrameRenderRequest) | none | isOpaque, setSurface, setContentRoot, createRenderRequest().setVsyncTime().setWaitForPresent().syncAndDraw(), clearContent, destroy, SYNC_OK, SYNC_REDRAW_REQUESTED | Types only: Baker uses it below API 34, and droid presents 36, so every call throws. |
| Typeface (+ Builder, CustomFallbackBuilder) | skia Typeface (FontMgr and makeFromData, variation via makeClone) | DEFAULT/DEFAULT_BOLD/SANS_SERIF/SERIF/MONOSPACE, NORMAL/BOLD/ITALIC/BOLD_ITALIC, create(family, style), create(family, weight, italic), create(base, style), createFromAsset, createFromFile, defaultFromStyle, weight, isBold, isItalic, style, Builder(assets,path / path / File).setWeight/setItalic/setFontVariationSettings/setTtcIndex/setFallback/build (nullable), CustomFallbackBuilder(FontFamily).setStyle/setSystemFallback/build | System families map to Helvetica Neue, Georgia, Menlo (with fallbacks). Weight on a static system face is chosen from the styles the family offers (fakeBold synthesizes bold when none is). Variable bundled fonts take their weight from the `wght` axis when it exists. |
| fonts.Font, fonts.FontFamily, fonts.FontStyle | wrappers over the same Typeface data | Font.Builder(ByteBuffer / AssetManager+path / File).setWeight/setSlant/setFontVariationSettings/build; FontFamily.Builder(font).addFont/build; FontStyle constants | Slant is italic or not. |
| text.LineBreaker | constants only | BREAK_STRATEGY_*, HYPHENATION_FREQUENCY_*, JUSTIFICATION_MODE_* | No breaking logic; belongs with android.text. |
| drawable.GradientDrawable | pure Kotlin over Canvas | setColor, setStroke, cornerRadius, shape (RECTANGLE, OVAL), alpha, color filter | A solid color only: no gradients. |
| drawable.Drawable, ColorDrawable, BitmapDrawable | pure Kotlin over Canvas | draw, setBounds/getBounds, setAlpha/getAlpha, setColorFilter, getOpacity, intrinsicWidth/Height, setTint/setTintList/setTintMode, mutate, setVisible, level, Callback, invalidateSelf, BitmapDrawable(Resources?, Bitmap?).setTileModeXY | The app subclasses Drawable and overrides setTintList(ColorStateList?), which is `open` here. |

## android.hardware (needed by Bitmap.wrapHardwareBuffer and HardwareBufferRenderer)

| Class | Backing | Members | Differences |
|---|---|---|---|
| HardwareBuffer | a raster Bitmap | create(w,h,format,layers,usage), width/height/format, close/isClosed, USAGE and format constants | Not shareable with other processes or GPUs. |
| SyncFence | none | await(Duration) returns true, isValid, close | Always signaled. |
| DataSpace | constants | DATASPACE_SRGB | Android's values. |

## android.media and android.view.Surface (needed by Baker below API 34)

| Class | Backing | Members | Differences |
|---|---|---|---|
| media.ImageReader (+ Builder), media.Image | none | Builder(w,h).setMaxImages/setDefaultHardwareBufferFormat/setDefaultDataSpace/setUsage/build, newInstance, surface, acquireLatestImage, close; Image.fence/hardwareBuffer/close | Types only, as HardwareRenderer: every call throws. |
| view.Surface | none | none | A type only. |

## android.os

| Class | Backing | Members | Differences |
|---|---|---|---|
| Looper | main: `dispatch_get_main_queue`; HandlerThread: a serial queue | getMainLooper, myLooper (main thread only), isCurrentThread, prepare/loop no-ops | Not a real message loop; a looper is a dispatch queue. |
| Handler, Handler.Callback, Message | dispatch_async / dispatch_after on the looper's queue | ctors (none, Looper, Callback, Looper+Callback), post, postDelayed (2 forms), postAtTime, postAtFrontOfQueue, sendMessage family, obtainMessage, hasCallbacks/hasMessages, removeCallbacks (1 and 2 args), removeMessages, removeCallbacksAndMessages (null clears all; token clears that token) | Cancellation is a flag checked when the block runs. postAtFrontOfQueue is not ahead of earlier blocks. Timing uses `dispatch_time` so it needs the run loop to turn. |
| HandlerThread | serial dispatch queue | start, getLooper, quit, quitSafely, name | No dedicated thread identity. |
| SystemClock | clock_gettime_nsec_np | uptimeMillis/Nanos (CLOCK_UPTIME_RAW), elapsedRealtime/Nanos (CLOCK_MONOTONIC_RAW), currentThreadTimeMillis, sleep | None known. |
| Process | sysctl (KERN_PROC_PID) | myPid, getStartUptimeMillis, getStartRequestedUptimeMillis | iOS starts the process when the app is asked for: the request and the start are one time, the kernel's start time moved onto the uptime clock. |
| Trace | no-op | isEnabled (false), begin/endSection, begin/endAsyncSection, setCounter | iOS has no system trace for them; the app's own Timings are not affected. |
| Bundle | LinkedHashMap | put/get for String, Int, Long, Float, Double, Boolean, CharSequence, Bundle, IntArray, FloatArray, StringArray; containsKey, keySet, remove, clear, size | No Parcelable or Serializable. |
| Build, Build.VERSION, Build.VERSION_CODES | UIDevice | SDK_INT = 36, RELEASE = systemVersion, CODENAME, MODEL (UIDevice.model), MANUFACTURER = "Apple", BRAND, DEVICE, PRODUCT, HARDWARE, FINGERPRINT, VERSION_CODES up to BAKLAVA | MODEL is "iPhone" or "iPad" (UIDevice does not expose the marketing model). |
| PowerManager | NSProcessInfo's thermal state | currentThermalStatus and its listeners | Four levels, not seven. |
| BatteryManager | UIDevice battery | getIntProperty(BATTERY_PROPERTY_CAPACITY; CHARGE_COUNTER answers Integer.MIN_VALUE, as Android does where unknown), isCharging, EXTRA_*/BATTERY_STATUS_* constants | -1 level on the simulator. |
| StrictMode (+ ThreadPolicy.Builder, OnThreadViolationListener), strictmode.Violation | no-op | setThreadPolicy/getThreadPolicy, builder detect*/permit*/penalty*, penaltyListener(Executor, listener) | Accepted and ignored; listener never called. |

## android.util

| Class | Backing | Members | Differences |
|---|---|---|---|
| Log | NSLog (replaceable `Log.sink`) | v/d/i/w/e/wtf (with and without Throwable), println, isLoggable, getStackTraceString, level constants | Tag and level are formatted into one NSLog line. |
| LruCache | LinkedHashMap with NSLock | ctor(maxSize), sizeOf, create, entryRemoved, get/put/remove/evictAll/trimToSize/resize/size/maxSize/snapshot/hit-miss-put-eviction-create counts | None known. |
| TypedValue | pure Kotlin | COMPLEX_UNIT_PX/DIP/SP/PT/IN/MM, applyDimension | SP uses `scaledDensity`, which is set to the screen scale (Dynamic Type is not folded in). |
| LongSparseArray | sorted LongArray + array | get (2 forms), put, append, delete/remove/removeAt, size, keyAt, valueAt, setValueAt, indexOfKey/Value, containsKey, clear | None known. |
| DisplayMetrics | UIScreen | density (= screen scale), scaledDensity, densityDpi, widthPixels, heightPixels, xdpi/ydpi, DENSITY_* | In a process with no screen (unit tests) it reports 390x844 points. |

## android.content

| Class | Backing | Members | Differences |
|---|---|---|---|
| Context | abstract; `DroidContext` is the concrete empty one | resources, assets, applicationContext, packageName, mainLooper, filesDir, cacheDir, getSystemService (clipboard, activity, input method and accessibility services; the String form returns null for any other name, the Class form throws UnsupportedOperationException), contentResolver, getSharedPreferences, packageManager, startActivity (through `ActivityHooks`), getDrawable/getString/getColor via Resources, registerReceiver (answers the ACTION_BATTERY_CHANGED sticky from UIDevice, null otherwise), unregisterReceiver, service-name and MODE_PRIVATE constants | No other system services. IntentFilter and BroadcastReceiver exist only for the battery sticky. |
| res.Resources | AssetManager + DisplayMetrics + Configuration | displayMetrics, configuration, assets, updateConfiguration, getIdentifier (0); `Resources.ofDevice()` | `getDrawable` asks `Resources.provider` (the app's `RTable`); getString/getColor/getDimension throw `Resources.NotFoundException` for any id. |
| res.Configuration | UIScreen, trait collection, UIFontMetrics | orientation, uiMode (night bit), fontScale, screenWidthDp/HeightDp, smallestScreenWidthDp, densityDpi, constants | Orientation is from screen bounds. |
| res.AssetManager | NSBundle `assets/` or any directory | open (reads the file whole), list, `ofBundle()`, ctor(rootPath) | Test code points it at the repository's asset folder. |
| res.ColorStateList | pure Kotlin | valueOf, defaultColor, getColorForState, isStateful | Only the first state is the default. |

## Shims that are not android.*

The app's files use these JVM names with no import or through one; they are declared here minimally (the fuller java layer is in droid-jvm.md).

| Declaration | Why |
|---|---|
| `kotlin.Runnable` (fun interface) | Kotlin/Native has no Runnable; Handler.post takes one. |
| `kotlin.Class<T>` and `KClass<T>.java` | `Foo::class.java` in getSystemService(Foo::class.java). Carries only name/simpleName/kotlin. |
| `java.io`: IOException, FileNotFoundException, Closeable, InputStream, OutputStream, ByteArrayInputStream/OutputStream, File, FileInputStream | AssetManager.open, BitmapFactory.decodeStream, Bitmap.compress, Typeface.Builder(File). |
| `java.nio.ByteBuffer` | fonts.Font.Builder(ByteBuffer). |
| `java.util.concurrent.Executor`, `java.util.function.Consumer`, `java.time.Duration` | HardwareBufferRenderer.draw, SyncFence.await, StrictMode.penaltyListener. |

Skeletal android.* declarations in addition to the classes above: Intent, IntentFilter, BroadcastReceiver (the battery sticky, and the charger coming and going),
android.os.Message (Handler), android.hardware.HardwareBuffer/SyncFence, android.os.strictmode.Violation,
android.content.res.ColorStateList. The android.view, widget, animation, text and app classes are in droid-views.md, droid-widgets.md and droid-text.md.

## App call sites droid cannot match

- `PdfRenderer` (android.graphics.pdf) in shared/BookReading.kt, `ImageDecoder` and `BitmapRegionDecoder`: declared
  (`graphics/pdf/PdfRenderer.kt`, `graphics/ImageDecoder.kt`); see DIVERGENCES.md for how they differ.
- `context.getDrawable(R.drawable.x)` (kit/Icons.kt): answered by `Resources.provider`; any other R.* lookup (string, color,
  dimension) throws NotFoundException.
- `getSystemService(...::class.java)` for a class other than InputMethodManager, AccessibilityManager, ClipboardManager and
  ActivityManager throws UnsupportedOperationException (Android returns null).
- `Math.*`, `@Volatile`/`@JvmField`/`synchronized`, `ThreadLocal`, `Collections.synchronizedSet`, `ConcurrentHashMap`,
  `java.lang.StackTraceElement`: JVM library names, in droid-jvm.md.
- `ClipData`, `Uri`, `ParcelFileDescriptor`: declared in android.content (`Services.kt`), android.net and android.os.
