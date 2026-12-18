# droid: text layer (android.text)

Sources: `droid/src/iosMain/kotlin/android/text/**`. Tests: `droid/src/iosTest/kotlin/droid/Text*.kt`
(`TextSpannableTest`, `TextLayoutTest`, `TextUtilsTest`). Same conventions as `droid-graphics.md`: properties for
getter/setter pairs, with explicit `getX()` functions beside the ones the app or the TextView layer calls.

## How layout works

`StaticLayout` breaks each newline-delimited paragraph with a Skia `paragraph` (ParagraphBuilder over a FontCollection:
droid typefaces registered in a `TypefaceFontProvider` under generated family names, `FontMgr.default` as fallback;
one TextStyle per span run: color, size, face, weight/slant, underline, strikethrough, background, baseline shift,
letter and word spacing, font features). BALANCED narrows the break width (binary search) until the greedy line count
would grow. Then every line becomes its own one-line paragraph (alignment, direction and hit testing), drawn with its
baseline put where Android's metrics say, so line tops and baselines are Android's, not Skia's:

- per line: ascent = min, descent = max of `fontMetricsInt` over the runs on the line (the paint with the spans applied);
  an empty line uses the base paint;
- first line with includePad: ascent = top; last line with includePad: descent = bottom (`getTopPadding` = top - ascent,
  `getBottomPadding` = bottom - descent);
- `extra = (int)((descent - ascent) * (mult - 1) + add + 0.5)` (negative values rounded away from zero), added **below**
  the descent of every line (so baseline = top - ascent still), as Android's StaticLayout.out does;
- a layout draws with the paint it was made with, read at draw time (the app changes `l.paint.color` after layout).

## android.text

| Android class | Backing | Members | Differences |
|---|---|---|---|
| TextPaint | droid Paint | ctor(), (flags), (Paint); bgColor, baselineShift, linkColor, drawableState, density, underlineColor/Thickness, `set(TextPaint)`, setUnderlineText(color, thickness) | `set(Paint)` is Paint's; `set(TextPaint)` is an overload that also copies the extras. |
| TextUtils (+ TruncateAt) | pure Kotlin on Paint.measureText/breakText | isEmpty, equals, getTrimmedLength, join (Iterable, Array), htmlEncode, ellipsize(text, TextPaint, avail, where) with START, MIDDLE, END | Returns the same instance when the text fits; keeps spans (as a SpannableStringBuilder). Measures plain characters with the paint (a size-changing span is not folded in). No callback/preserveLength forms. |
| Spanned, Spannable (+ Factory), Editable (+ Factory) | interfaces | getSpans(start, end, Class), getSpanStart/End/Flags, nextSpanTransition, setSpan, removeSpan; Editable replace/insert/delete/append (CharSequence; range; Char)/clear/clearSpans/setFilters/getFilters; SPAN_* constants | `getSpans` takes droid's `kotlin.Class` (`Foo::class.java`). SPAN_PARAGRAPH is accepted (boundary check) but has no special edit behavior. |
| SpannableStringBuilder | StringBuilder + span records | ctors (), (cs), (cs, start, end); everything above; `append(cs, what, flags)`; subSequence keeps clipped spans; getChars; filters (InputFilter) applied in `replace`; TextWatcher spans notified (before, on, after) | Span edit rules are Android's documented ones: inclusive/exclusive edges, an EXCLUSIVE_EXCLUSIVE span emptied by an edit is removed, a zero-length EXCLUSIVE_EXCLUSIVE `setSpan` is ignored, getSpans sorted by priority (higher first) then insertion. SpanWatcher is not implemented. |
| SpannableString | wraps a SpannableStringBuilder | same read API + setSpan/removeSpan | None known. |
| InputFilter, InputFilter.LengthFilter | pure Kotlin | filter(...); LengthFilter(max).getMax | LengthFilter follows Android (surrogate-pair safe). |
| TextWatcher | interface | 3 callbacks | Delivered by SpannableStringBuilder to TextWatcher spans. |
| InputType | constants | text, number, phone, datetime classes, flags and variations | Constants only. |
| TextDirectionHeuristic(s) | pure Kotlin | LTR, RTL, FIRSTSTRONG_LTR/RTL, ANYRTL_LTR, LOCALE | LOCALE is FIRSTSTRONG_LTR. Strong RTL is the Hebrew/Arabic/Syriac blocks and presentation forms. |
| Layout (+ Alignment) | abstract | getLineCount/Top/Bottom/Baseline/Ascent/Descent/Start/End/VisibleEnd/Left/Right/Max/Width, getLineForVertical/Offset, getOffsetForHorizontal, getPrimaryHorizontal (getSecondaryHorizontal = primary), getEllipsisStart/Count, getEllipsizedWidth, getParagraphDirection/Alignment/Left/Right, getLineBounds, getTopPadding/BottomPadding, height, width, text, paint, alignment, spacingMultiplier/Add, `draw(canvas)` and the 4-argument draw, static getDesiredWidth (2 forms), DIR_* | getLineWidth equals getLineMax (trailing white space is not counted in either). The 4-argument draw ignores the highlight path. No tab or bidi-run API (getLineDirections, getCursorPath). |
| StaticLayout, StaticLayout.Builder | Skia paragraph (see above) | ctors (7-arg, 9-arg, 11-arg, internal 16-arg); Builder.obtain(src, start, end, paint, width).setAlignment/setLineSpacing(add, mult)/setIncludePad/setMaxLines/setEllipsize/setEllipsizedWidth/setBreakStrategy/setHyphenationFrequency/setJustificationMode/setTextDirection/build | See differences below. Builder default includePad is true, as Android's. setIndents, setUseLineSpacingFromFallbacks, setLineBreakConfig are not declared. |

### android.text.style

| Class | Members | Differences |
|---|---|---|
| CharacterStyle, MetricAffectingSpan, UpdateAppearance, UpdateLayout, ParagraphStyle | as Android | A span's `updateDrawState` is what styles a run (Skia text style); `updateMeasureState` is not called separately (run metrics come from the draw-state paint). Only differs for a custom span that measures differently from how it draws. |
| ForegroundColorSpan, BackgroundColorSpan, RelativeSizeSpan, AbsoluteSizeSpan (px or dip), StyleSpan, TypefaceSpan (family or Typeface), UnderlineSpan, StrikethroughSpan, SuperscriptSpan, SubscriptSpan | ctor + getters + Android's paint updates (StyleSpan resolves through `Typeface.create(old, style)`; super/subscript shift by half the ascent) | Fake bold and fake italic (`isFakeBoldText`, `textSkewX`) are not applied inside paragraphs: a typeface with no bold or italic face stays regular. Baseline shift does not change line metrics (Android clips raised text the same way). |
| ClickableSpan | `onClick(View)`, `updateDrawState` (link color, underline) | `View` is droid's `android.view.View`. |
| LeadingMarginSpan, LeadingMarginSpan.Standard | getLeadingMargin(first), drawLeadingMargin(...) | Margins narrow the break width (first line and rest apart) and offset each line; RTL paragraphs take the margin on the right. `drawLeadingMargin` is called per line from `Layout.draw`. |
| LineBackgroundSpan | drawBackground(...) | Called per line (before any text, left 0, right = layout width) for spans touching the line, empty lines included. |

### android.text.method

| Class | Members | Differences |
|---|---|---|
| MovementMethod, ScrollingMovementMethod | `MovementMethod` has the key, touch and focus hooks of a TextView, all defaulting to no-ops; `ScrollingMovementMethod` is an empty marker | A scrolling TextView is not implemented. |
| LinkMovementMethod | `getInstance()`, plus droid's `clickableSpanAt(layout, text, x, y)` and `onTouchUp(widget, layout, text, x, y)` | The two helpers are not Android API. `onTouchEvent` (DOWN takes the touch, UP runs the link) uses them; hit testing is `getLineForVertical` + `getOffsetForHorizontal` + `getSpans(off, off, ClickableSpan)`. |

## Behavior differences worth knowing

- **Hyphenation and justification** are accepted by the Builder and ignored (Skia paragraph has neither); BALANCED is
  implemented as described above, not Android's cost function, so breaks can differ on near-ties.
- **Ellipsis**: END only (START/MIDDLE on a layout behave as END; `TextUtils.ellipsize` has all three). With `maxLines`
  and an ellipsize, the last line holds the rest of its paragraph (`getLineEnd` is the paragraph end) and
  `getEllipsisStart/Count` split it, with Android's rule that a forced ellipsis replaces at least one character.
  Text after that paragraph is dropped. Without an ellipsize, `maxLines` just stops adding lines.
- **Line width**: `getLineWidth` and `getLineMax` are both the extent without trailing white space.
- **Fonts**: layouts shape with the droid Typeface of the run (variable weight axis included); characters it lacks come
  from `FontMgr.default`. Metrics are Skia's font metrics floored/ceiled by `Paint.getFontMetricsInt`, as layer 1 does;
  `leading` is not added to lines.
- **Direction** is per paragraph by the Builder's heuristic (first strong character, default left to right); bidi
  inside a line is Skia's.
- **Surrogate pairs**: offsets are UTF-16 units throughout; a line is never asked to break between a pair by droid
  itself (Skia does the breaking).

## Not done

SpanWatcher, ReplacementSpan, LineHeightSpan, setIndents, Layout.getCursorPath/highlight painting, hyphenation,
justification, Layout.getLineDirections.

## Font fallback and letter spacing

Android falls through its system font chain (Noto) when a face lacks a glyph; droid does the same with the iOS system fonts, in `graphics/text/FontFallback.kt`:

- `TextRunShaper` (and so `PositionedGlyphs.getFont(i)`, which `Canvas.drawGlyphs` draws with) and `Paint.measureText/drawText` cut text into stretches by font: a codepoint the paint typeface has no glyph for gets `FontMgr.default.matchFamilyStyleCharacter(family, style, [paint language], cp)`; marks, joiners and variation selectors stay with the character before; spaces, punctuation and digits stay with the font around them; Latin goes back to the paint typeface. Text the typeface covers (the usual case) is one stretch and costs a glyph lookup per non-ASCII character. Right to left runs lay the stretches out last to first.
- Language: `Paint.textLocale` (`setTextLocale`, default the device locale) names the BCP 47 tag. CoreText ignores it for Han, so for CJK codepoints droid first asks the language's own face: ja Hiragino Sans, ko Apple SD Gothic Neo, zh-Hans PingFang SC, zh-Hant PingFang TC, zh-HK PingFang HK; then the generic match. Paragraphs get `TextStyle.locale` from the paint. The engine (`AndroidText.shape`) sets no locale on its paint, so a book is shaped with the device language unless the app sets `paint.textLocale`.
- Emoji come from Apple Color Emoji and draw in color (the paint color does not tint them), as on Android.
- `Paint.drawText/measureText` no longer use Skia `TextLine`: they shape through `TextRunShaper.shapeLine` (fallback; bidi by first strong character, neutral runs between same-direction runs join them, RTL runs shaped right to left) and draw one blob per font.
- Not done: HarfBuzz is not told the language (locl features), no per-glyph fallback inside a ZWJ emoji sequence the system lacks, `getTextBounds` and font metrics use the paint typeface only, the bidi is a first-strong approximation (no embeddings or isolates).

### Letter spacing (tab labels)

Android's `letterSpacing` is in em, added after every glyph. `Paint.drawText` read Skia `TextLine.positions` as one x per glyph, but it is `x, y` pairs, so with a letter spacing glyph i was placed at the y of glyph i/2 (zero): the letters of ShelfTabs words (letterSpacing 0.14) stacked on each other, while `measureText` (width only) looked right. Positions now come from `Paint.line()` (`glyphXs`), tested in `TabsLabelTest`.

### Numbers in right to left text, and cluster offsets

- `TextRunShaper.bidiRuns` treats digits (0-9, U+06F0-06F9, Arabic-Indic U+0660-0669) as numbers: always their own left to right run, with the UAX 9 weak rules applied (a lone `, . / :` between digits of one type, `+ -` between European digits, and `# $ % ¢ £ ¥ ° ‰ €` beside European digits join the number). In the neutral rules a number counts as right to left, except after left to right text (W7), as ICU's bidi does, so `"שלום 1948"` shows the digits left to right at the left of the word. Still a first-strong approximation otherwise (no embeddings or isolates).
- `PositionedGlyphs.clusters` are UTF-16 char indices into the text given to `shapeLine`/`shape` (Skia's UTF-8 byte clusters are converted per stretch, where the shaper returns them). `Paint.line` (word spacing) and `TextRunShaper.advances` use them directly. Tested in `TextBidiClustersTest`.
