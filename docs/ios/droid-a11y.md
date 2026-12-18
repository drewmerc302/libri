# droid accessibility: VoiceOver on the Android accessibility API

libri's Android UI is built for TalkBack: views set `contentDescription`, `stateDescription`, roles through `AccessibilityNodeInfo`,
custom `AccessibilityNodeProvider`s for drawn items (the page's paragraphs, tabs, choices), actions, live regions, pane titles and
`announceForAccessibility`. On iOS the same code runs on droid, and `libri.droid.host` turns what it says into UIKit accessibility
elements. Source: `droid/src/iosMain/kotlin/libri/droid/host/{A11yTree,A11yElements,A11yBridge,DroidRootController}.kt` and
`android/view/accessibility/Accessibility.kt`. Tests: `droid/src/iosTest/kotlin/droid/A11y{Elements,Actions,Back}Test.kt`.

## How it is wired

- `DroidViewController` returns a `DroidRootController` whose view is an `A11yRootView` (a `UIView`, `isAccessibilityElement = false`)
  with the Compose controller as its child. The Compose canvas has `clearAndSetSemantics {}`, so Compose offers no node of its own.
  The `A11yRootView` hands VoiceOver the droid elements (`setAccessibilityElements` on each rebuild, and `accessibilityElementsBlock`
  so UIKit can ask when it wants them).
- `A11yBridge` (one per window, started by `DroidHost`) walks the tree (`A11yTree`) into nodes, keeps one `A11yElement`
  (`UIAccessibilityElement` subclass) per node as long as the view stays in the tree, and rebuilds when the tree may have changed.
- Elements read their node live (label, value, traits, frame are overridden getters over the view's current
  `AccessibilityNodeInfo`, kept for one tree generation and at most 100 ms), so VoiceOver gets the text and state the view has now.
- `activate`, `increment`, `decrement`, `scroll:` and the focus callbacks are NSObject category methods, which Kotlin cannot override;
  `A11yObjC` adds them to the element class with `class_addMethod` (and `accessibilityPerformEscape` to `A11yRootView`).
- `AccessibilityManager` listens to `UIAccessibilityVoiceOverStatusDidChangeNotification` and tells its listeners; `isEnabled` and
  `isTouchExplorationEnabled` are `UIAccessibilityIsVoiceOverRunning()`.

## The tree

Built the way Android builds the node tree a screen reader walks (`A11yTree`):

| Rule | Detail |
|---|---|
| Skipped | not `VISIBLE`, alpha 0, `IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS` (whole subtree), no visible area (clipped away, scrolled off) |
| A stop | the view is important (`YES`, or `AUTO` with a description, text, click, long click, focus, live region, pane title, heading, delegate, provider, or an actionable/described node info) and has words, an action, a heading, a range or a field. `NO` leaves the view out but its children are walked |
| Order | children in order (no `accessibilityTraversalBefore/After`: the app does not use them) |
| Clickable container | a clickable/long-clickable/checkable container without its own words speaks the words of the non-actionable views inside it, joined with ", ", and those views are not stops; an actionable view inside it stays a stop. With its own description the container says that |
| Provider | a view with an `AccessibilityNodeProvider`: each virtual child (from the host info's `addChild(view, id)`, recursively) is a stop, clipped to the host's visible area; the host is a stop only when it has words of its own (the page's label) |
| EditText with the keyboard up | the native `UITextField`/`UITextView` of `EditorOverlay` replaces the view's element |

## Mapping

| Android | VoiceOver (UIAccessibilityElement) |
|---|---|
| `contentDescription` ?: `text` | `accessibilityLabel` (a field: its description, else its hint) |
| `stateDescription` ?: `RangeInfo` (percent `50%`, int `40`) ?: field text ?: checkable (`Checked`/`Not checked`, `On`/`Off` for a Switch or Toggle class) | `accessibilityValue` |
| `isHeading` | `UIAccessibilityTraitHeader` |
| `RangeInfo` or `ACTION_SET_PROGRESS` | `UIAccessibilityTraitAdjustable` (and not Button) |
| clickable, long-clickable, checkable, class ending `Button` | `UIAccessibilityTraitButton` |
| `isSelected` | `UIAccessibilityTraitSelected` (a checked box is said in its value) |
| `!isEnabled` | `UIAccessibilityTraitNotEnabled` |
| class ending `ImageView`, not actionable | `UIAccessibilityTraitImage` |
| anything else with words | `UIAccessibilityTraitStaticText` |
| `EditText` with `IME_ACTION_SEARCH` | `UIAccessibilityTraitSearchField` |
| bounds in screen px | `accessibilityFrame`: px / `UIScreen.scale`, `UIAccessibilityConvertFrameToScreenCoordinates` from the host view |
| `ACTION_CLICK` | `accessibilityActivate` (double tap). A field takes focus and the keyboard instead. When no node takes the click the method returns false, so UIKit taps at the activation point and the touch goes through `PointerTranslator` |
| `ACTION_SCROLL_FORWARD/BACKWARD`, `ACTION_SET_PROGRESS` | `accessibilityIncrement/Decrement` (forward/backward first, else a tenth of the range through `ACTION_SET_PROGRESS` with `ACTION_ARGUMENT_PROGRESS_VALUE`) |
| `ACTION_SCROLL_UP/DOWN/LEFT/RIGHT/FORWARD/BACKWARD` | `accessibilityScroll:` (up = scroll down, left = scroll right, down/right = the opposite; next/previous = forward/backward). The node, its provider host, then each view around it is tried; a `ScrollView` that advertises scrolling but has no action handler is scrolled by 80% of its size |
| `ACTION_LONG_CLICK`, `DISMISS`, `EXPAND`, `COLLAPSE`, `CONTEXT_CLICK`, and any action with a label (the app's `R.id.closeButton`) | `accessibilityCustomActions` (names: the label, else Long press / Dismiss / Expand / Collapse / More). An action with no label is not listed |
| `ACTION_ACCESSIBILITY_FOCUS` / `CLEAR_...` | `accessibilityElementDidBecomeFocused` / `DidLoseFocus` |
| back (`Escape` key today) | `accessibilityPerformEscape` on the host view (two-finger Z), and the left edge swipe (`UIScreenEdgePanGestureRecognizer`, 80 pt or 24 pt at 600 pt/s); both send BACK down and up through `Activity.dispatchKeyEvent`, the path Escape takes (`OnBackInvokedDispatcher`, then `onBackPressed`) |

## Notifications

| Android | UIKit |
|---|---|
| `announceForAccessibility`, `TYPE_ANNOUNCEMENT` | `UIAccessibilityAnnouncementNotification` with the text, at once |
| `accessibilityLiveRegion` (polite or assertive) | `UIAccessibilityAnnouncementNotification` with the words of the view's subtree when the view appears or they change |
| `TYPE_WINDOW_STATE_CHANGED`; a view with `accessibilityPaneTitle` that becomes shown | `UIAccessibilityScreenChangedNotification` with the event's text / the pane title |
| any change of a stop's label, value, traits or of the set of stops (found by a rebuild after `TYPE_WINDOW_CONTENT_CHANGED`, scrolled, text, click events, property setters, and each drawn frame) | `UIAccessibilityLayoutChangedNotification`, debounced 150 ms, only when something changed |
| a click that changes the activated node's label, value or traits | `UIAccessibilityLayoutChangedNotification` with the element, so the new state is read |

Nothing is posted and nothing is rebuilt per frame while VoiceOver is off.

## Differences from TalkBack

- **Modal panes.** A sheet or drawer over the screen does not hide what is behind it; VoiceOver can still reach the stops under a veil.
  Android's TalkBack has the same tree, but its window for a dialog is separate. Not done: a rule for which pane is modal.
- **Collection info.** `CollectionInfo`/`CollectionItemInfo` are read and kept, not spoken (no "item 3 of 8"); order and selection are.
- **Link, ClickableSpan.** Not exposed (the app does not use them); no `UIAccessibilityTraitLink`.
- **Granularity, text selection, `ACTION_SET_TEXT`, `ACTION_COPY/PASTE`, `addExtraDataToAccessibilityNodeInfo`.** Not mapped (the native field handles its own text).
- **Hover events and `AccessibilityNodeProvider.findFocus/findAccessibilityNodeInfosByText`.** Touch exploration is VoiceOver's own, so the app's `hover` paths are never reached; the provider calls are not used.
- **`accessibilityTraversalBefore/After`.** Not implemented (unused).
- **Focus events.** `TYPE_VIEW_ACCESSIBILITY_FOCUSED` comes from VoiceOver's focus callbacks; the app sees its focus actions, as with TalkBack.
- **Scroll directions.** `accessibilityScroll:` directions are the direction the fingers moved, so up asks for what is below. Taken from UIKit's documentation and not confirmed on a device.
- **Strings.** `Checked`, `Not checked`, `On`, `Off`, `Long press`, `Dismiss`, `Expand`, `Collapse`, `More` are English, not localised.
- **Live regions** are announced with the same priority whether polite or assertive.

## Not verified without VoiceOver

The unit tests exercise the element tree and every action through the same Objective-C selectors VoiceOver calls, and the
notifications through a capture hook. They do not run VoiceOver. Unconfirmed on a device:

1. That UIKit reads `accessibilityElements` of a `UIView` that is the root view of the app's controller and ignores the Compose
   child (the design depends on it; if Compose's own semantics still show, remove the Compose view from the accessibility tree).
2. That `class_addMethod` methods on the element class are what VoiceOver calls for double tap, adjust, scroll and focus.
3. The scroll direction mapping above, and that a string argument to `ScreenChanged` is spoken.
4. That the debounced `LayoutChanged` does not interrupt speech on a page that redraws continuously (animations).
5. That the edge swipe does not fight the app's own horizontal drags near the left edge (`cancelsTouchesInView` cancels the
   window's touch once the swipe is recognised).
6. The native `UITextField` of an editing `EditText` being the stop (the `EditorOverlay` container is the key window's root view
   unless set).
