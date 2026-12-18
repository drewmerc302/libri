# Architecture

Libri is one Android app, written in Kotlin, for Android 15 and up. It has no web view and two
dependencies (Media3 and ML Kit). This file says how it is put together and why.

## What was decided (Pavel, 2026-11-28)

`PRODUCT.md` says what Libri is for.

- Fully native. This replaces the plan of 2026-11-27, which kept the web UI and swapped the engine.
- Android 15 and up. (First 17; lowered so that other people can install it. The design uses
  nothing newer than Android 15: glyph drawing is from 12, the shaders from 13, the PDF text and
  search from 15.)
- Libri goes on GitHub, free, to be a main app for reading, listening, PDFs and comics.
- Free. Not sold.
- The fastest engine and the most responsive app we can make; speed has numbers (`PERFORMANCE.md`).
- Ink and paper are part of the design, not an add-on (`INK.md`).
- Our code is MIT, nothing is copied from other projects, nobody is credited. Two dependencies
  only: Media3 for audiobooks and ML Kit for translation, both as in today's app.
- Kotlin, not Rust or C++. Measured on a desktop the Kotlin engine matches the Rust prototype on
  everything that is our own code; text shaping is the phone's own C++ in both cases.
- Not read: AZW3, fixed-layout EPUBs, vertical text, WOFF2 fonts inside books, RAR archives (a CBR is read only
  when it is really a ZIP) and CB7. MOBI and
  AZW are read ("Also mobi stays in").

## The four modules

```
:app     Android. Screens, the page view, ink and paper, audio, the phone behind interfaces.
  │
  ├──▶ :core    What the app knows: library, shelves, stats, reviews, settings, backup,
  │      │      dictionary, the game's rules. Pure Kotlin, ported from the old app's src/core.
  │      ▼
  └──▶ :engine  Book in, pages out: zip, XML, CSS, layout, pagination, display lists, places,
                search, EPUB, FB2, MOBI, comics. Pure Kotlin, written new.

:desk ──▶ :engine   A desktop tool for working on the engine with no phone.
```

`engine` and `core` never import `android.*`. That is what lets every rule about books and the
library be tested in seconds on a computer, and what keeps the phone-specific code small enough to
check by hand on a phone.

The iOS build is two more modules on top, `:droid` (the Android APIs `:app` uses, for iOS) and `:ios` (which
compiles `:app`'s own sources against it), with `engine` and `core` built for iOS as well as the JVM. See
[ios/README.md](ios/README.md).

## How the phone is reached

Through a handful of small interfaces, each with one Android implementation in `app/platform` (or
`app/store`, `app/audio`) and one fake for tests:

| Interface | In | Android implementation | What it hides |
|---|---|---|---|
| `Shaper`, `Fonts` | `engine/text` | `AndroidText` | The phone's text shaper and fonts |
| `Pen` | `engine/render` | `AndroidPen` | `Canvas.drawGlyphs` |
| `Hyphenator` | `engine/text` | `Hyphens` | The phone's hyphenation |
| `MadeStore` | `engine/cache` | `Made` | Files the app made and can make again |
| `Work` | `engine/book` | `Threads` | Threads |
| `Files` | `core/platform` | `AndroidFiles` | The file picker, lasting permissions, folder scans |
| `Storage` | `core/platform` | `SqlStorage` | SQLite |
| `Audio` | `core/platform` | `AndroidAudio`, `PlaybackService` | The audiobook player |
| `SystemControls` | `core/platform` | `AndroidSystem` | Bars, brightness, orientation, links out |

## Threads

| Thread | What runs on it | Rule |
|---|---|---|
| Main | Drawing, touches, moving finished layers | Never a file, the database, layout or decoding |
| Reading (one) | The open book: parse, style, lay out, build display lists | One task at a time, in order |
| Background (a few) | The whole-book page index, covers, a comic's pages, a book's pictures shown on their own (the picture viewer, the contents' Pictures tab), search, a PDF's page sizes and scans read from its file, papers baked, up to two of the books being added beside the import thread | Any order; results carry a number so stale ones are dropped |
| Database (one) | Every `Storage` call but the import's | In order, so a save is never lost behind a read |
| Import (one) | Books and audiobooks added, folders looked through (each file read for its details and cover) | Off the database thread, which stays free meanwhile; its storage calls are the import's own records |
| Ink (one) | A page's text inked on the graphics chip (`InkLayer`'s bakes) | Off the background pool, where a bake would wait behind the page index; one at a time |
| Faces (one) | A font's name drawn in its own face (the font wheel, More fonts) | Off the background pool, where the names would wait behind the page index a new font starts again |
| Pictures (one) | A book's picture decoded for its page | Off the background pool, where a page's pictures would wait behind the page index; the bytes are read on the reading thread first |
| Sync (one) | Reading and listening at one place: a pairing or a jump; the search's layings side by side (a look's cheap and full ones, the windows beside a place, pairing's step 3) on a small pool of their own (`Pairs.parallel`: the cores but one, four at most, a step under normal priority) | One at a time; only while a pairing's card is docked or a jump is under way, nothing read ahead in the background |
| Network (as many as asked) | A word looked up in Dexonline or Wiktionary (`Lookup`) | Made as asked, let go after a minute idle, a step under normal priority; a look-up waits on the network there, never on the background pool |
| The player's service | Audio | Its own process lifetime; screens only send commands |

There are no coroutines. A task is a `Runnable`; a result returns to the main thread through
`Work.main`; a `Token` drops results that are no longer wanted.

## The life of a page

1. The reader taps a book. `ReaderScreen` opens with the paper already drawn in the theme's color.
2. `Reader.open` runs on the reading thread. If the page index for this book and these settings
   is saved, it knows which paragraph the saved page starts at and lays out that page alone.
   Otherwise it lays out the chapter.
3. The engine hands back a `Page`: a `DisplayList` of glyph ids and positions, never changed again.
4. On the main thread `PageView` records the list into a layer once (`AndroidPen`), with the ink
   effect applied at that moment.
5. The two neighboring pages are made the same way, straight after.
6. A turn moves three finished layers. Nothing is laid out or drawn during it.
7. In the background the whole book is laid out once to learn where every page starts, and that
   is saved. Page numbers appear when it is done; the next opening is instant.

## When things go wrong

- **A crash** writes a small log on the phone (`app/shell/CrashLog.kt`). Nothing is sent anywhere;
  the next start offers to show it, and the reader can share it by hand.
- **The phone kills the app in the background.** The reading place and the player's position were
  already saved (after each turn, and by the service). The app starts again on the library, with
  Continue on the book that was open.
- **A book that cannot be opened** (locked, damaged, a type Libri does not read) says why in one
  plain sentence and stays on the shelf, marked.
- **A file that moved or lost its permission** is marked missing; picking it again mends it and
  keeps its place, highlights and review, because those hang on the book's id.

## Screens

One activity, a stack of `Screen` objects and at most one `Sheet`. Views are built in Kotlin from
the kit (`app/kit`); there are no XML layouts, no fragments and no resource strings. `UI.md` lists
every screen.

What several screens share, or the shell starts, and is not itself a screen lives in `app/shared`, not under
`app/screens`: the reader's own fonts (`FontsFolder`), the library as one file (`Backups`), a new book's details and
cover (`BookReading`), the shelf's covers (`CoverCache`), the books kept open (`KeptBooks`), the dictionary's lookup
(`Lookup`) and the dev build's switches (`isDevBuild`, `ShowAsEink`, `SlowDisplay`).

What the screens stand on never names a screen: no file in `app/kit`, `app/platform`, `app/page`, `app/ink`,
`app/audio`, `app/shell`, `app/shared` or `app/store` names one, so a change in a screen cannot break them (`PackageRuleTest` reads the sources).
One exception: the shelf, which `MainActivity` pushes at start. The pairing card, which a new window calls off when its
old window went with a pairing on it, sets `App.windowMade` when a pairing first begins, so the shell does not name it.

## Where the old app's code went

Libri was first a web app. Of the 230 files of its `src/`, 62 were ported to `core` as they were (they are
pure logic), 152 were rewritten as native screens or replaced by the engine, 11 were dropped
(foliate glue, PDF.js glue, the web platform's) and 5 were already done. The port is finished. Translation stays (ML Kit, as today).
