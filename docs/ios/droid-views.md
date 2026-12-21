# droid layer 2: views, widgets, animation, app

The Android view system on Skia/UIKit/Compose Multiplatform, in the SDK's packages with its names and signatures, so libri's
Android UI code compiles unchanged for iOS. Source: `droid/src/iosMain/kotlin/android/{view,widget,animation,app,window,content}`
and `libri/droid/host`. Layer 1 (graphics, os, util) is in [droid-graphics.md](droid-graphics.md); the plan is [DROID.md](DROID.md).

The text widgets (`TextView`, `EditText`, `Button`) are in [droid-widgets.md](droid-widgets.md) and `android.text` in [droid-text.md](droid-text.md).

## How it runs

`DroidHost(activity)` (Compose) owns the activity's `Window`; the window owns a `ViewRootImpl` and a `DecorView`. The host:

- sizes the root from the Compose canvas and draws with `ViewRootImpl.draw(Canvas(nativeCanvas))`;
- turns Compose pointer events into `MotionEvent`s (sequential pointer ids, DOWN/POINTER_DOWN/MOVE with history/UP/CANCEL; mouse
  hover and wheel become hover and `ACTION_SCROLL` events) and dispatches them through `Activity.dispatchTouchEvent`;
- runs the one global `Choreographer` from Compose's frame clock, only while something is posted (an idle screen costs nothing);
- feeds safe-area, cutout and keyboard insets, dark mode / font scale changes, and the activity lifecycle (UIApplication
  notifications);
- maps Escape and the iOS back swipe path to `OnBackInvokedDispatcher` / `onKeyDown(KEYCODE_BACK)`.

`invalidate()` and `requestLayout()` post a traversal to the Choreographer; the traversal lays out, bumps
`ViewRootImpl.redrawCount` and sets the host's Compose state, which repaints the canvas.

## Classes

| Android class | Backing | Members | Differences |
| --- | --- | --- | --- |
| `android.view.View` | own implementation | measure/layout/draw, `MeasureSpec`, padding, visibility, alpha, translation/scale/rotation/pivot, `animate()`, scroll, state flags (enabled/clickable/pressed/selected/activated/hovered), listeners (click, long click, touch, key, focus, layout change, attach, scroll change, insets), `post*`, focus, location APIs, `foreground`, `overlay`, `outlineProvider`/`clipToOutline`, `layerType`, accessibility surface | `performClick` runs at once (Android posts it). `elevation`/`translationZ` are stored, no shadow is drawn. Scroll bar properties are stored, no bars drawn. No `AttributeSet` constructors. `top`/`left`/`right`/`bottom` are real properties (Kotlin has no Java synthetic properties), so an app subclass of `View` that declares its own `top`, `left`, `right` or `bottom` hits "hides member of supertype" and has to rename it |
| `View` additions | own | `clipBounds` (clips in the view's own coordinates, before its scroll, as Android's hardware path does), `suggestedMinimumWidth/Height`, `defaultFocusHighlightEnabled`, an overridable `setVerticalScrollBarEnabled` that `isVerticalScrollBarEnabled` goes through | the focus highlight is kept, not drawn |
| `android.view.ViewGroup` (+ `LayoutParams`, `MarginLayoutParams`) | own | add/remove, measureChild family, `getChildMeasureSpec`, touch dispatch (touch targets, split pointers, intercept, `requestDisallowInterceptTouchEvent`, cancel), hover, key, focus, insets dispatch, `clipChildren`/`clipToPadding`, `overlay` | `getChildAt` is non-null and throws for a bad index (Android: null); the constants are repeated on each `LayoutParams` class because Kotlin does not inherit companion constants |
| `android.view.ViewParent`, `ViewTreeObserver`, `ViewRootImpl` | own | global layout, pre-draw, draw, scroll changed, focus listeners; the traversal and the redraw counter | `ViewRootImpl` is host-facing only |
| `android.view.Choreographer` | own, driven by the host | `postCallback`/`postFrameCallback` (+delayed), `removeCallbacks`, `doFrame` | one instance; frames come from Compose's frame clock |
| `android.view.MotionEvent` | own | obtain forms, pointer coords/properties, history, `split`, `offsetLocation`, `transform`, action masks, hover/scroll | no `InputDevice` |
| `android.view.KeyEvent` | own | the key codes the app uses, meta flags, `FLAG_EDITOR_ACTION` | |
| `android.view.VelocityTracker` | own | `addMovement`, `computeCurrentVelocity(units[, max])`, `x/yVelocity` | least-squares quadratic over the last 100 ms |
| `android.view.ViewConfiguration` | own | `get(context)`, scaled touch/fling/scroll values, tap, long-press, double-tap timeouts | Android's dp defaults times density |
| `android.view.GestureDetector` (+ `OnGestureListener`, `SimpleOnGestureListener`, `OnDoubleTapListener`) | own | down, show press, single tap up/confirmed, double tap, scroll, fling, long press | |
| `android.view.ScaleGestureDetector` (+ listener, simple listener) | own | scale factor, focus, span, begin/scale/end | quick-scale is not implemented |
| `android.view.Gravity`, `HapticFeedbackConstants` | own; haptics on `UIImpactFeedbackGenerator` / `UISelectionFeedbackGenerator` / `UINotificationFeedbackGenerator` | `apply`, `getAbsoluteGravity`; the constants the app uses | haptic kinds map to the nearest iOS generator |
| `android.view.ViewOutlineProvider` | own | `BACKGROUND`, `BOUNDS`, `PADDED_BOUNDS` | |
| `android.view.ViewPropertyAnimator` | own, on `Choreographer` | alpha, translation, scale, rotation, x/y, duration, interpolator, start delay, `withLayer`, start/end actions, listeners | starts on the next frame |
| `android.view.PixelCopy` | re-draws the view tree into the bitmap | `request(window, bitmap, listener, handler)` | not a GPU read-back |
| `android.view.Window`, `WindowManager.LayoutParams` | own; the decor is a `FrameLayout` padded by system bars when `decorFitsSystemWindows` | decor view, flags, attributes, bar colours, `insetsController`, `setDecorFitsSystemWindows` | colours, appearance and contrast flags are stored only |
| `android.view.FrameMetrics`, `Window.OnFrameMetricsAvailableListener` | timed in `ViewRootImpl.draw` | `add/removeOnFrameMetricsAvailableListener`, `getMetric` for `TOTAL_DURATION`, `DRAW_DURATION`, `DEADLINE`, `FIRST_DRAW_FRAME`, `INTENDED_VSYNC_TIMESTAMP`, `VSYNC_TIMESTAMP` | a frame is droid's one draw pass (layout and drawing the tree on the CPU); the deadline is the display's frame interval; other metrics read 0 |
| `android.view.WindowInsets`, `WindowInsetsController` | own; values from Compose's insets | `Type` masks, `getInsets`, `getInsetsIgnoringVisibility`, `isVisible`, `Builder` | the controller stores `hide/show/appearance`, it does not change the iOS status bar |
| `android.view.animation.*Interpolator` | own | Linear, Accelerate, Decelerate, AccelerateDecelerate, Overshoot, Anticipate, AnticipateOvershoot, Bounce, Cycle, Path (cubic and quadratic Bézier) | `PathInterpolator(Path)` is not implemented |
| `android.animation.Animator`, `ValueAnimator`, `AnimatorListenerAdapter`, `TimeInterpolator`, evaluators | own, on `Choreographer` | `ofFloat/ofInt/ofArgb/ofObject`, repeat count/mode, start/cancel/end/pause/resume/reverse, update and lifecycle listeners, `areAnimatorsEnabled()` is true | listener order as Android: start, updates, end; cancel fires cancel then end |
| `android.widget.FrameLayout` | own | gravity, margins, `measureAllChildren`, match-parent re-measure | |
| `android.widget.LinearLayout` | own, one axis-generic measure/layout | orientation, weights, `weightSum`, gravity, margins, padding, dividers | baseline alignment is not implemented |
| `android.widget.ScrollView`, `HorizontalScrollView` | own, on `OverScroller` | child measured `UNSPECIFIED`, clamped `scrollTo`, drag, fling, `smoothScrollTo/By`, `fullScroll`, `fillViewport`, edge glow | the fling curve is Android's distance and duration with a cubic ease-out shape |
| `android.widget.Scroller`, `OverScroller` | own | `startScroll`, `fling`, `computeScrollOffset`, `abortAnimation`, `springBack`, `currX/Y`, `finalX/Y`, `extendDuration` | overscroll is not simulated past the bounds |
| `android.widget.EdgeEffect` | own, simple arc | `onPullDistance`, `onRelease`, `onAbsorb`, `setSize`, `draw`, `isFinished` | a plain translucent glow, no stretch effect |
| `android.widget.ImageView` | own | `scaleType` (all), `drawable`, `setImageBitmap`, matrix, adjust view bounds, alpha, colour filter | |
| `android.widget.PopupWindow` | a layer view added over the decor | `showAtLocation`, `showAsDropDown`, `update`, `dismiss`, focusable/outside touch, listener | no enter/exit animation |
| `android.app.Activity` | own, driven by the host | lifecycle, `window`, `setContentView`, `intent`, `finish`, `recreate`, `moveTaskToBack`, `startActivity[ForResult]`, `onBackInvokedDispatcher`, key and touch hooks | `startActivity` calls `ActivityHooks.onStartActivity` (the platform layer), absent it throws `ActivityNotFoundException` |
| `android.app.Application` | own | activity lifecycle callbacks, component callbacks | |
| `android.app.ActivityManager` (+ `MemoryInfo`), `ApplicationExitInfo` | `NSProcessInfo` memory | `memoryClass`, `getMemoryInfo`, `getHistoricalProcessExitReasons` | exit history is always empty |
| `android.window.OnBackInvokedDispatcher` | own | priorities, register/unregister, `dispatchBack` | |
| `android.content.ClipboardManager`, `ClipData` | `UIPasteboard` | `setPrimaryClip`, `getPrimaryClip`, `newPlainText`, `newRawUri`, `Item` | a link is copied as its text |
| `android.content.ActivityNotFoundException` | own | | |
| `Context.getSystemService` | `DroidServices` | clipboard, activity, input method, accessibility | the `Class` form throws for a service this layer lacks (Android returns null) |
| `android.view.accessibility.AccessibilityNodeInfo` (+ `AccessibilityAction`, `CollectionInfo`, `CollectionItemInfo`, `RangeInfo`), `AccessibilityNodeProvider`, `AccessibilityEvent` | declarations | the properties, actions and constants the app reads and sets | bridged to VoiceOver: see [droid-a11y.md](droid-a11y.md) |
| `android.view.accessibility.AccessibilityManager` | `UIAccessibilityIsVoiceOverRunning` | `isEnabled`, `isTouchExplorationEnabled`, listeners, `FLAG_CONTENT_*` | events go to the host's accessibility bridge (droid-a11y.md) |
| `android.view.inputmethod.InputMethodManager`, `EditorInfo` | declarations | `showSoftInput`, `hideSoftInputFromWindow` (token typed `Any?`) | show and hide the native field of `EditorOverlay` (droid-widgets.md) |

## Host

| Name | What |
| --- | --- |
| `libri.droid.host.DroidHost(activity)` | Composable: the window as a Compose canvas, with input, insets, lifecycle and the frame loop |
| `libri.droid.host.DroidViewController(activityFactory)` | `UIViewController` hosting a `DroidHost` (the factory runs once) |

## Tests

`droid/src/iosTest/kotlin/droid/ViewsTest.kt`: layout (weights, gravity, margins, padding, wrap), `ScrollView` measuring and
clamping, drag and fling, touch interception and cancel, `requestDisallowInterceptTouchEvent`, click and long press,
`VelocityTracker`, `GestureDetector`, `ValueAnimator` with a test frame clock, redraw counter, and a view tree drawn
directly and through a `RenderNode`. Run: `:droid:iosSimulatorArm64Test`.

## Compile probe

`-Pdroid.probe=kit,page,...` adds a throwaway `probe` compilation that compiles those folders of `app/.../libri/app` against
droid: `:droid:compileProbeKotlinIosSimulatorArm64 -Pdroid.probe=kit`. It is off unless the property is set.
