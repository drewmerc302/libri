# Where the iOS port differs from Android

Every known difference between libri on iOS and libri on Android, and every change the port made to shared code that
Android also runs. Kept current as the port changes.

## Shared code changes that Android also gets

The engine and core are shared by both apps, so these change Android too. All are limits on pathological input; no
ordinary book reaches them.

| Change | Where | Before | After | Why |
|---|---|---|---|---|
| Nested tables | engine io/Limits.kt `TABLES` | unbounded (a 100k-deep table blew the JVM heap) | 16 deep; deeper is laid out as a plain block | Recursion per level; a native stack overflow kills the process |
| CSS selector parts | `SELECTOR_PARTS` | 10,000 | 256; a longer selector is skipped as unreadable | Matching recurses once per part |
| PDF reference chains | `PDF_REFERENCES` | unbounded | 32; deeper throws PdfBroken | Loading recursed per referenced object |
| Nested @media/@supports | `MEDIA_NESTING` | 256 (shared NESTING) | 32 | Each level copies its body: quadratic memory |
| `@media not not ...` | css/CssParser.kt mediaApplies | recursion per `not` | a loop, same answers | A native crash at 100k `not`s |
| PDF limits 64 | `PDF_NESTING` | literal 64s | one named constant, same value | No change |
| Chapter tree depth | `NESTING` | 256 | 256 (unchanged on purpose) | |
| `\p{N}` in regexes | core Sort, Library, Audiobooks, MadeCover, Pairing, reader/EinkMakers | `\p{N}` | `\p{Nd}\p{Nl}\p{No}` | Kotlin/Native regex lacks `\p{N}`; identical on the JVM |
| `@Synchronized` | app audio/Filling.kt `started`; core MemoryStorage, PairingAnswer, Pairing, Quickest, NearPictures; engine PdfScans, MobiBook, EpubBook | annotation | `synchronized(this) {}` | Not enforced on Native; identical on the JVM |
| core `Object` (wait/notify) | core port Concurrency.kt | ReentrantLock + Condition | the real Java monitor on the JVM | One monitor mechanism shared with the engine |
| The pairing search's collections | core sync/beads/BeadSearch.kt | `TreeSet`, `BitSet` | a `HashSet` sorted when read, a `BooleanArray` | Kotlin/Native has neither; same answers |
| Resources of core | core port `coreResource`; sync/Net.kt, sync/beads/Hearing.kt | `Class.getResourceAsStream` | `coreResource(path)`, which is that call on the JVM | On iOS the files are in the app's bundle, in the folder `core` |
| core buffer factories | core Library, FolderBackup, FolderPath, audio Text, Audiobooks, KeptSound | `ByteBuffer.allocate` / `wrap`, `ByteOrder.LITTLE_ENDIAN` | `ByteBuffers.allocate` / `wrap`, `ByteOrders.LITTLE_ENDIAN` | ByteBuffer, ByteOrder, ShortBuffer, FileChannel and OutputStream are port types that are the JDK's own classes on the JVM (type aliases), so the Android app hands core its channels and streams as before. A class shared with iOS cannot declare Java's statics, so core makes buffers and names byte orders through these two objects; on the JVM they call the JDK's statics |
| App member renames (Android-neutral) | kit/Bars.kt TopRow `top` to `topEdge`; kit/Numbers.kt CountWell `top`/`bottom` to `topText`/`bottomText` (+ReaderBars.kt callers); kit/SheetPanel.kt `top` to `topEdge`; screens/library/ShelfGrid.kt EdgeEffect `top`/`bottom` to `topGlow`/`bottomGlow`; screens/player/DeckPanel.kt TimesView `left`/`right` to `leftText`/`rightText` (+PlayerScreen.kt:209); page/Selection.kt `left`/`top` to `leftEdge`/`topEdge`; screens/stats/StatsPage.kt `top`/`bottom` to `topPad`/`bottomPad`; screens/stats/ReviewsTop.kt OnPill `x` to `crossIcon`; screens/stats/StatsCovers.kt FinishedCover `tag` to `tagPaint` | members named like a View property | renamed | A Kotlin View subclass cannot declare a member that hides a Kotlin View property (Android's Java getters have no clash). The same reason applies to the last three |
| platform/Pictures.kt HeaderRead | `RuntimeException("header read", null, false, false)` | `RuntimeException("header read")` | Kotlin/Native RuntimeException has no 4-arg protected constructor; the dropped flags only skipped the stack trace |
| Wheel middle tap | app/.../kit/Numbers.kt `Wheel.choose()` | a tap on the picked row did nothing (only the rows above and below, or a drag, turned it) | a tap on the picked row opens a Menu of every choice, the one in force checked. With E-ink on (where the wheel does not roll) a swipe opens it too, in place of turning one row unseen at the lift | The picked row draws an up-and-down mark that reads as a pop-up button on iOS, and nothing shows the control is a wheel. Applies to the font, ink and paper wheels in the reading sheet; Android gets it too |
| Page turns with E-ink on | app/.../platform/Device.kt `stillTurnsMove` (false on Android, true in the iOS fork); page/PageTurns.kt `turnsCalm`; page/PageInking.kt `whole()`; screens/reader/ReaderLook.kt, PagedScreen.kt; screens/reader/TurningPage.kt; screens/settings/GeneralPage.kt; kit/Strings.kt `STILL_SAYS_TURNS_MOVE` | E-ink forces the turn animation to None and dims the choice; a turn waits (up to 4 s) for the next page's ink | on iOS a turn keeps the chosen slide or curl with E-ink on, the choice stays live and the note under E-ink says so. A turn starts at once, and ink not made yet fades in as without E-ink; every other E-ink rule stays | E-ink is for e-ink screens, where motion smears; no iPhone or iPad screen is e-ink, and with no motion a turn over unbroken text cannot be seen to have happened. Android-neutral: the Android Device says false |
| Turns tapped while one runs | page/PageTurns.kt `done`, page/PageView.kt `dropWaitingTurn` | a queued turn whose page is not laid out when the turn before ends is dropped | it waits for its page, as a tap at rest does; turns queued behind it are dropped with it when it is | The page usually comes a few milliseconds later, so quick taps were lost. A fix for Android as well: the queue is shared code |
| Pace of page turns | app/.../platform/Device.kt `turnPace` (1 on Android, 1.5 in the iOS fork); page/PageTurns.kt `animate` | a slide takes 180 ms, a curl 250 ms | 270 ms and 375 ms on iOS | The shorter times are too quick to follow on an iPhone or iPad. Android-neutral: the Android Device says 1 |
| PagedOpening.descriptor | app/.../screens/reader/PagedOpening.kt | an address with an unknown scheme gave `null` (the book was shown as missing) | other schemes go to `root.context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")` | iOS Files picks are `bookmark:` addresses that only the resolver understands. Android-neutral: its schemes (`file`, `content`, `app`) are handled before the new branch |

## iOS behavior that differs from Android

| Area | Android | iOS | Why |
|---|---|---|---|
| Line breaking, Thai/Lao/Khmer/Myanmar | ICU dictionary | Apple's own dictionary (CFStringTokenizer word boundaries); 39 of ICU's 51 breaks on 9 test sentences, never inside a cluster | ICU's dictionaries and LSTM models are large and were not ported; Apple's segmenter is the platform's own |
| Line breaking, other scripts | ICU (version of the device) | ICU 79.1's compiled rules, run exactly (0 differences on ~900k strings) | Android devices carry older ICU versions; tailoring may differ slightly between versions |
| Collation (shelf sort, index letters) | ICU collator | Foundation's locale-aware compare | ø, ł, đ sort next to o, l, d (Java/ICU root puts them after z); decomposition setting ignored |
| Calendar | java.util.Calendar | Gregorian arithmetic + NSTimeZone offsets | Only the fields core uses; same DST gap/overlap resolution; whole-second offsets |
| Charset decoding errors in non-UTF-8 books | U+FFFD per bad sequence | U+FFFD per bad byte range (halving), the rest kept | Foundation refuses a whole text over one bad byte; near a bad byte the count of U+FFFD can differ |
| Durability of backups and settings files | fsync | F_FULLFSYNC (falls back to fsync) | Apple's fsync stops at the drive cache |
| A library brought from another device (its backup restored) | a tree address is the folder's path, so it reads again once the same folder is given access | an address carries a bookmark made on the device it came from; one that does not resolve here reads through the one folder picked here under the same name ("Files/Books"), and none when two picked folders share it. The folder asked for again keeps its old address | iOS bookmarks do not travel between devices; the name is the nearest thing to Android's path-based tree id |
| Bidi levels | ICU via java.text.Bidi | pure-Kotlin UAX #9 matching java.text.Bidi; 9 known ICU quirks (empty U+2329/U+232A pairs, FSI with embeddings) not reproduced | Levels' parity (direction) is unaffected in every case checked |

## droid approximations made for the app's own sources

| Area | Android | iOS (droid) | Why |
|---|---|---|---|
| ImageDecoder | hardware or software decode; size from the header alone | full decode, then scale to the target size; ALLOCATOR_HARDWARE gives an ordinary bitmap | skiko decodes whole images |
| BitmapRegionDecoder | decodes only the region | decodes once, draws the region with the sample; EXIF orientation not applied to regions | memory is higher for a very large picture |
| Startup and frame timings (Settings, Report a problem) | Process.getStartRequestedUptimeMillis from the launcher; FrameMetrics from the render thread and GPU | the kernel's process start time on the uptime clock; a frame is droid's one draw pass, timed in ViewRootImpl.draw, deadline from the display's refresh rate | iOS has no launcher request time or per-stage frame timings to read |
| PowerManager's heat levels | seven levels | NSProcessInfo's four: fair is LIGHT, serious SEVERE, critical CRITICAL | pairing slows down by them; iOS tells no more |
| android.os.Trace sections | Perfetto / systrace sections | no-ops | iOS has no system trace for them to go to |
| PdfRenderer | PdfRenderer | CoreGraphics page render over the destination | text rendering is Apple's |
| TextRunShaper, Canvas.drawGlyphs | HarfBuzz on the system fonts | skia Shaper on droid's font fallback; glyphs drawn through TextBlob | same engine family, different font fallback |
| DisplayCutout | device cutout | null (the host does not report one) | safe-area insets already cover it |
| libri.engine.io.ChannelSource | engine (JVM only) | droid provides it over core's FileChannel | engine has no Apple ChannelSource; it could move to engine appleMain |
| android.speech.tts.Voice | TextToSpeech voice | built from AVSpeechSynthesisVoice (identifier as name, quality from Enhanced/Premium, never network) | lets PhoneVoice compile unchanged |

## Found by running the merged app

| Area | Android | iOS | Why |
|---|---|---|---|
| PDF/comic from a Files pick | any address opens through the resolver | fixed: `PagedOpening.descriptor` sends other addresses to `contentResolver`; PDFs and comics from the Files picker open | see the shared change above |
| Lost / folder name of a picked book | `lost()` checks `content:`, `folderName` reads the `tree` segment | fixed for new picks (their addresses are `content://` URIs, see the last section); an older `bookmark:` pick is never flagged lost and shows no folder name | same |
| `app://` in PagedOpening, app files | under `filesDir` | fixed: droid `Context.filesDir` is Application Support/libri, where the files layer writes covers and app files; PDF and CBZ covers now show | `FilesDirTest`, `CoverShrinkTest` |
| Share | chooser | share sheet on files or text; no "no app" toast | UIActivityViewController |
| Non-Latin text | system fonts | fixed: fonts fall back by script, and `TextRunShaper.advances` no longer reads Skia's UTF-8 cluster offsets as UTF-16 indices (that threw on any non-ASCII run and showed the damaged-chapter banner; `RunAdvancesTest`) | |
| Tab bar labels | READ / LISTEN / STATS | fixed | |
| Uncaught-exception log | scrub is instant | `Unnamed.of` (regexes) over a 10 KB Kotlin/Native stack trace took several seconds in a debug build, the main thread frozen meanwhile | K/N regex speed on the long lines of native traces |
| Shelf sort row | drawn into a surface of its own size (it has a layer) | was drawn unclipped, so its `drawColor` blanked the whole shelf once a sort or search was set; fixed: a view with a layer is clipped to its bounds | `LayerClipTest` |
| Translation language list | ML Kit: one entry per language | Apple lists variants (en, en-GB; zh-Hans, zh-Hant), which repeated names; `Translation.languages` keeps one code per base language (bare code preferred), so Traditional Chinese is not offered separately. The simulator shows no Apple download sheet, so no translation was seen | `TranslationLanguagesTest` |
| Android wording in shared strings | n/a | "Android does not let apps take the Download folder" (Add a folder sheet), "On this phone", "Translated by Google, with ML Kit" (Settings > Translation) | strings live in shared source; not fixed, needs iOS-specific strings |
| Folders screen | the folder's path | fixed for new picks ("Files/Name"); a folder picked before the address change still shows the raw `bookmark:` address (base64) under its name | shared source prints the address |
| Reader notes | none | none (the highlight picker's pencil only returns to the toolbar) | not an iOS gap |
| Accessibility tree | VoiceOver reads views | droid views are exposed to VoiceOver as accessibility elements (labels, traits, values, custom actions, provider items such as the reader page paragraphs); see [droid-a11y.md](droid-a11y.md). Differences: no modal-pane hiding, collection positions not spoken, strings like "Checked" are English only. Seen with the simulator accessibility tree, not with VoiceOver on a device | the Android node tree is mapped to UIAccessibilityElements |

## Picked-file addresses and backup import

- Picked files and folders carry Android-style addresses (`content://io.github.sadsnake1.libri.files/b/<key>/tree/...` and `/document/...`), so shared `lost()`, `folderName` and `folderPath` work; the rows "Lost / folder name of a picked book" and "Folders screen" above are fixed for new picks. A folder picked before this change keeps its `bookmark:` address and still shows the raw base64 on the Folders screen until it is added again. The folder reads as "Files/Name" (or "iCloud Drive/Name"), not Android's "Documents/Books".
- Backup import ends with `App.restart()`: iOS cannot relaunch itself, so the app closes after the import and the user opens it again (the data is already imported).
