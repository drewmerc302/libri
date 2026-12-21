# droid widgets and resources

TextView, EditText and Button for droid, the UIKit field behind EditText, and the app's `R` with its vector drawables.

## Widgets (`android.widget`)

`TextView` is a `View` that measures and draws through droid's `StaticLayout` (skia paragraph, see droid-text.md). It has the members the app and `kit/Label` use:

- Text: `text`/`setText(cs, BufferType)`, `length()`, `hint`, `setTextSize(unit, size)`, `textSize`, `paint`, `typeface`, `letterSpacing`, `fontFeatureSettings`, `fontVariationSettings`, `textScaleX`, `includeFontPadding`, `breakStrategy`, `hyphenationFrequency`, `lineSpacing`, `lineHeight`, `gravity`.
- Color: `setTextColor` (int or ColorStateList, followed through `drawableStateChanged`), `currentTextColor`, hint, link and highlight colors.
- Size: `maxLines`, `minLines`, `lines`, min/max height and width, `ellipsize`, `isSingleLine`, `horizontallyScrolling`.
- Compound drawables and their padding (`compoundPaddingLeft` and the other `totalPadding*`).
- Behavior: `movementMethod`, `linksClickable`, `setTextIsSelectable` (stored only), `filters`, `inputType`, `imeOptions`, `setOnEditorActionListener`, `addTextChangedListener`, `layout`, `lineCount`, `getLineBounds`, `baseline`.

Android rules that were kept: wrap_content width is the widest line (the hint counts), vertical gravity offsets the text, `singleLine` implies a very wide layout and one line, `setInputType` derives single line from the MULTI_LINE flag, a movement method makes the view focusable, clickable and long-clickable, and `setText` runs the before/on/after TextWatcher callbacks and builds an Editable when there are watchers or the view is an EditText. A subclass may change the paint inside `onMeasure` (Label does); the layout is rebuilt when the paint, text, width or ellipsis width differ.

`LinkMovementMethod` (in `android.text.method`) handles DOWN and UP: a tap on a ClickableSpan calls `onClick(widget)`. Tap coordinates account for padding, scroll and the vertical gravity offset.

`Button` is a TextView with CENTER gravity, clickable and focusable. `EditText` is below.

## EditText and the UIKit field

droid draws text itself, so editing needs a real text input for the keyboard, IME composition, autocorrect, selection handles and dictation. An `EditText` that wants the keyboard gets a UIKit control laid over its content box in the Compose host's UIView.

- Single line: `UITextField`. Multi-line: `UITextView`.
- When: `InputMethodManager.showSoftInput`, or a tap on the EditText (it requests focus and shows the keyboard). Removed on `hideSoftInputFromWindow`, focus loss, detach, invisible or disabled.
- Where: the view bounds minus compound padding, in points (pixels over `UIScreen.scale`). A pre-draw listener moves it when the view moves.
- Look: the font is built from the Typeface's bytes with CoreText (system font by weight as the fallback), size, text color, hint as the placeholder, the cursor. While it is up, the EditText leaves drawing to it; otherwise droid draws the text.
- Native to Editable: each change is read back as a common prefix/suffix difference and applied with `Editable.replace`, so InputFilters and TextWatchers run exactly as for any edit. If the Editable ended up different from what UIKit holds (a filter cut the text), the field is rewritten to match and the cursor goes after the accepted text. A diff, not `shouldChangeCharactersInRange`, keeps marked text, autocorrect and dictation working.
- Editable to native: edits made in code (`setText`, `editableText.append`) are pushed into the field. Selection is synced both ways.
- Return key: the `imeOptions` action maps to the UIReturnKeyType and the key calls `OnEditorActionListener` with the action id (IME_NULL reports DONE). The field never inserts a line break itself.
- Keyboard height reaches the host insets through Compose's `WindowInsets.ime`, which DroidHost already forwards.

## Resources

`android.R` has the ids the app uses (`id.content`, `closeButton`, `accessibilityActionScrollUp/Down/SetProgress`). The `closeButton` value is a guess (0x01020027); nothing compares it to a platform value.

`Resources.provider` (a `ResourceProvider`) answers `getDrawable(id, theme)`; `Context.getDrawable` goes through it. `:ios` registers its table from `MainViewController` (`RTable.register()`).

### Generated Kotlin instead of embedded XML

`:ios:generateLibriR` reads `app/src/main/res/drawable/*.xml` and writes `libri/app/R.kt` (into `ios/build/generated/libriR/iosMain/kotlin`, a source dir of `:ios`):

- `libri.app.R.drawable.*` consts (ids from 0x7f080001, in file-name order).
- `libri.app.RTable`: `register()`, `drawableNames` (id to name, for tests) and `vectorData(id)`. Each drawable is a `VectorDrawable.Data` built lazily from Kotlin constructors and cached; `getDrawable` returns a new `VectorDrawable` over it.

Why Kotlin at build time and not the XML at run time: no XML parser on iOS (there is none in droid, and writing one is code and bugs for no gain), a drawable the renderer cannot represent (a gradient, `trimPath`, a `@color` reference, a unit other than dp) fails the build, not the first screen that shows it, nothing is parsed on startup, and the path strings are parsed once, lazily, by skia. The cost is that the table is generated, so a new drawable needs a rebuild; that is already true of Android's R.

Supported XML: `<vector>` with width/height in dp, viewport, `<group>` (rotation, pivot, scale, translate), `<path>` (pathData, fill/stroke colors as `#RGB`, `#ARGB`, `#RRGGBB`, `#AARRGGBB`, strokeWidth, fill/stroke alpha, line cap and join, miter limit, fillType).

`VectorDrawable` draws the tree with the viewport scaled to the bounds; tint, alpha and color filters apply to the whole drawing (saveLayer). Intrinsic size is dp times density, rounded.

## Tests

droid (`:droid:iosSimulatorArm64Test`):

- `WidgetTextViewTest`: wrap_content measure, padding and compound drawables in the size, wrapping at a given width, maxLines with ellipsis, maxLines without, minLines, single line, textSize units and lineHeight, a paint change in a subclass's onMeasure, drawing in color, hint, gravity, compound drawable pixels, ClickableSpan on MotionEvent taps (and misses, and under vertical gravity), a plain TextView not taking touches, Button, movement method making a Spannable.
- `WidgetEditTextTest`: Editable round trip, TextWatcher, InputFilter (LengthFilter on setText and on edits), selection, input type, editor action listener, the native-to-Editable diff incl. filter mismatch (`applyNativeText`), and with a real `UIView` container: the UITextField's frame, text, placeholder, return key and font, typing into it (`EditorOverlay.nativeChanged`), a filter writing back to the field, Editable edits reaching the field, selection sync, the return key reaching the editor action, hide, blur and GONE removing the field, a tap focusing and showing it, following a moved view, and a UITextView for multi-line.
- `VectorDrawableTest`: intrinsic size, fill, viewport scaling, stroke widths and caps, evenOdd, group transforms, tint, alpha, bounds, fill alpha, a bad path, and the Resources provider hook.

`:ios` (`:ios:iosSimulatorArm64Test`): `VectorAllDrawablesTest` runs every generated app drawable at its intrinsic size and requires drawn pixels (the table is in `:ios`, which droid cannot see), plus id lookup and tint.

## Differences and gaps

- The field is not in a window in unit tests, so first responder (keyboard) and UIControl action dispatch are not exercised there; the test calls the same code the action calls. Keyboard appearance, the IME composition, `WindowInsets.ime` and the field following scroll were not run on a device here.
- The multi-line UITextView has no hint text. `setTextIsSelectable` is stored; there is no selection UI for non-edit TextViews.
- `lineHeight` uses the Android formula; the text engine's line can differ from the font metrics by a pixel.
- EditText has no context menu, drag handles of its own (UIKit supplies them while the field is up), or undo of its own (password input types map to secure entry in the field).
- `libri.droid.host.EditorOverlay.container` falls back to the key window's root view; DroidHost does not set it.
- `InputMethodManager` routes to the overlay.

### ScrollView keys

`ScrollView` and `HorizontalScrollView` take keys after their focused child has had them, through `executeKeyEvent` as on
Android: the arrows along the axis by a step (to the end with Alt), space by a page (back with Shift), page up and down,
home and end. The app's `StillScroll` overrides it to keep keys from scrolling with E-ink on.
