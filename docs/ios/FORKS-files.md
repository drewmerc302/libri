# iOS forks: files, PDF, speech, audio decode, translation

Android-only classes of `libri.app.platform` that the iOS app replaces with files of the same package, name, constructor and
public members (`ios/src/iosMain/kotlin/libri/app/platform/`). Each is thin; the work is in `ios/src/iosMain/kotlin/libri/ios/platform/`,
which compiles and is tested without the app's own classes.

| Class | iOS implementation | Work lives in |
|---|---|---|
| AndroidFiles | `Files` over document pickers and security-scoped bookmarks | `IosFiles`, `Bookmarks`, `BookmarkStore`, `Pickers` |
| ShareProvider | no provider; folder, `uriFor`, `tidy`, `typeOf` only | none |
| PdfDoc | PDFKit (text, search, selection, links) and CoreGraphics (drawing) | `PdfKitDoc` |
| OfflineVoice | `AVSpeechSynthesizer.writeUtterance` buffers to 16 kHz mono | `SpeechWriter` |
| AudioDecode | `AVAssetReader` to 16-bit PCM, core's `Landing` resamples | `PcmDecoder` |
| Translation | Kotlin class over `TranslationBridge`; Apple's Translation framework in Swift | `libri/ios/TranslationBridge.kt`, `iosApp/Libri/TranslationBridge.swift` |

## Addresses (FileRef.uri, FolderRef.uri)

| Address | Meaning | Android's |
|---|---|---|
| `bookmark:<base64url>` | a picked file or folder: its bookmark data | `content://` document / tree URI |
| `bookmark:<base64url>/<seg>/<seg>` | a file inside a picked folder, each segment percent-encoded | `content://` document URI under a tree |
| `app://<kind>/<path>` | an app file, under `appFolder(kind)` | same, under `files/` |
| `file:...` or `/path` | read directly | same |

Ids are `Hash.of(uri)`, as the interface says. A file in a folder is the folder's bookmark and a path, so a scan makes no
bookmark per file; one permission covers the folder, as an Android tree grant does. The bookmark is resolved and its scope
opened (`startAccessingSecurityScopedResource`) the first time an address is used, and kept open for the process, as Android's
persisted grants are. A bookmark the system calls stale is made again and the new text remembered under the old key
(`bookmarks.txt` in Application Support/libri; the library's stored address is not rewritten). `keptGrants()` counts the picks
held (no limit on iOS); `forget` drops one.

## Folders (`appFolder(kind)`)

Everything the app keeps (covers, backup, made, exports, ...) is `Application Support/libri/<kind>`, Android's `filesDir`.
`share` alone is `Caches/share` (Android's `cacheDir` in effect: copies to be tidied), and is where `ShareProvider.folder`
points. `root` (the `filesDir` the app passes: droid's `Context.filesDir`, also Application Support/libri) is only looked in for an `app://` file not found in either.

## Differences from Android

- Pickers: UIDocumentPickerViewController (`asCopy = false`, the file is read in place). Mime types become UTTypes; `*/*` is
  any file, `audio/*` any audio. A swipe-down dismissal should answer as a cancel through the delegate (not tried: pickers were only tested with a fake). Presented from the topmost view controller;
  `activity` is ignored. A pick that cannot be bookmarked is left out.
- `scan`: a recursive listing, hidden entries and `.sdr` folders skipped, 16 deep, `IOException` for a folder that cannot be
  read. A file in iCloud that is not downloaded is not downloaded by Libri (open fails until the system brings it down).
- `delete`: removes the file for `app://` and `bookmark:` addresses (a bookmarked file inside a picked folder too); a bare path
  or `file:` address is never deleted by it.
- `writeIntoFolder`: copied to "name (saving)" then renamed over the file in one step (atomic replace), so the "(old)" aside
  copy Android makes is not needed. The `sub` folder is made when missing; a `..` in it is refused.
- `saveAs`: UIDocumentPickerViewController for exporting a copy (a file of another name is staged under the name asked for).
- `share`: UIActivityViewController on file URLs directly (no copy into a share folder); on an iPad a popover anchored at the
  middle of the root view, no arrow. There is no "no app to share to" toast: the sheet always exists.
- `fromIntent(uri)`: takes a `file:` address or path (an "open in" hand-over) and keeps a grant. Added `descriptor(uri)`: a
  `ParcelFileDescriptor` on the address, for PdfDoc's opener.
- PdfDoc: the page size is the crop box turned by its rotation; `matches` is a case-insensitive search of `PDFPage.string`
  (non-overlapping, `start` indexes `text(page)`), `select` is PDFKit's word and span selection by line; links are PDFKit
  Link annotations (page jumps and URLs). A PDF that asks for a password opens `locked`; `unlock` uses `PDFDocument.unlock`.
  A file PDFKit cannot read throws `IOException`.
- OfflineVoice: every voice AVSpeechSynthesizer lists is on the device, so all count as offline. `Voice.name` is the voice
  identifier (stable across launches), `locale` from its language tag, `quality` 300/400/500 for default/enhanced/premium,
  latency fixed. `folder` is unused (no file). Needs the main run loop to run while `speak` waits (the synthesizer is the
  main thread's); `speak` itself must be called off the main thread.
- AudioDecode: AVAssetReader decodes at the file's own rate and channels; no MediaCodec batching, no second extractor
  (`Part.media3` is always false). An MP3 is decoded in one piece, as on Android. The assets are kept open until `close`.
  Addresses resolve through `Addresses.pathOf`, which `IosFiles` registers itself in.
- Translation: Apple's framework only translates installed pairs (or asks to download on the user's behalf in its own
  sheet), has no call to delete a language (`remove` always fails with words that point to Settings), and has no "translator app"
  hand-off (`hasTranslatorApp()` is false). `languages()` is the system's supported list as BCP 47 codes ("zh-Hans");
  `downloaded` is the languages installed against English. From iOS 26 installed pairs translate with no view
  (`TranslationSession(installedSource:target:)`); otherwise a hidden SwiftUI view (`LibriTranslationHost`, behind the app's
  content in LibriApp) gets the session from `.translationTask`. The deployment target stays iOS 18.

## Merged with the shared sources

The stand-ins (Uri, ParcelFileDescriptor, Voice, Threads, MainActivity) are gone: droid's `android.net.Uri`, `android.os.ParcelFileDescriptor`
and `android.speech.tts.Voice` and the app's own Threads/MainActivity are used. `PdfDoc` reads the file behind its descriptor with
`readAll` (pread) because droid's descriptor has no path. `PendingForks.kt` is deleted.

## Shared code that names Android file APIs, answered on the droid/iOS side

- `contentResolver.openFileDescriptor(uri, "r")` (BookReading, PagedOpening): `Intents.install` registers an opener for `bookmark`, `app`
  and `file` with droid's ContentResolver, resolved through `Addresses.pathOf`.
- Share Intents (BookMenu, Sharing, HighlightsShare, MoreMenu): `ActivityHooks.onStartActivity` shows UIActivityViewController
  (`presentShare`, iPad popover) on the stream files (EXTRA_STREAM, one or many, resolved to file paths) or EXTRA_TEXT.
- "Open in": Swift `.onOpenURL` -> `LibriBootstrap.open(url)` -> ACTION_VIEW intent -> `Activity.deliverIntent` -> MainActivity.onNewIntent
  / launch intent -> `LibraryScreen.visitFromIntent` -> `AndroidFiles.fromIntent`. Verified on the simulator (`simctl openurl file://...`).
  Info.plist declares epub and pdf document types, opened in place.
- `AudioUris.bookmarkResolver` is set to `Addresses.pathOf` at bootstrap.

## Still wrong in shared code (see DIVERGENCES.md)

- `screens/reader/PagedOpening.kt` `descriptor()` now sends any other scheme (`bookmark:`) to `contentResolver.openFileDescriptor`,
  so a PDF or comic picked in Files opens (DIVERGENCES.md, "Shared code changes").
- `screens/reader/BookAccess.kt` `lost()` tests `content:` only (a vanished `bookmark:` book is never flagged) and `folderName` wants a
  `tree` segment (a book in a picked folder shows no folder name).

## Addresses (replaces the table above where they differ)

| Address | Meaning |
|---|---|
| `content://io.github.sadsnake1.libri.files/b/<key>/document/<name>` | a picked file |
| `content://io.github.sadsnake1.libri.files/b/<key>/tree/<Place/Name>` | a picked folder (`Files/Name`, `iCloud Drive/Name`) |
| `content://io.github.sadsnake1.libri.files/b/<key>/tree/<label>/document/<label/rel/path>` | a file inside a picked folder |
| `bookmark:<base64url>[/seg...]` | older picks; still read (`BookmarkCodec.parse`), shown without a name |

The bookmark key is a leading `b/<key>` path pair: a `?b=` query was swallowed by core `folderPath`'s `/tree/([^/]+)` match. The "Still wrong in shared code" notes on `lost()`, `folderName` and the Folders screen now hold for old `bookmark:` addresses only. `Intents` also accepts the MAIN launch intent (restart after a backup import) as a no-op.

## Review fixes

- **Open in**: `.onOpenURL` passes the live `NSURL` (`LibriBootstrap.openInPlace`). On the main thread `IosFiles.openInAddress` opens its scope, keeps a bookmark as a pick does, closes the scope, and the ACTION_VIEW intent carries the resulting `content://.../b/<key>/document/...` address (`fromIntent` takes it as it is). A URL that cannot be bookmarked (or is not a file URL) goes on as its own text, as before; Inbox copies in the container keep working.
- **PdfDoc** opens file-backed: the descriptor's path (`fcntl F_GETPATH`, `pathOfFd`) goes to `PdfKitDoc.open(NSURL)`; `readAll` only when there is no path. The descriptor is closed on every failure.
- **Hardening**: `IosFiles.delete` on a picked folder's own address (a tree with no document part, or an old `bookmark:` address that is a directory) throws IOException; `BookmarkCodec.parse` (content, legacy) returns null for an address with a `..` segment, `listIn` lists nothing for a `sub` with one; a second document picker asked for while one is up cancels the first (its callback runs once with no URLs, it is dismissed) rather than dropping its callback (`PickerSlot`).
