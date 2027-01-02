# RealNewsDroid [![GitHub all releases](https://img.shields.io/github/downloads/xalk07/RealNewsDroid/total)](https://github.com/xalk07/RealNewsDroid/releases)

Universal **RSS / Atom / RDF feed reader for Android**, a port of
[RealNews for iOS 6](https://github.com/nulldevv/samjecko/tree/main/realnews-ios6)
with the parsing bugs fixed, three app themes (light / black / **e-ink**),
Russian localization and support **Android 4.4+ (API 19+)**.

## Features

- **Universal parsing, fixed**: the original app died on feeds with
  `NSXMLParserErrorDomain` errors. RealNewsDroid parses with a strict SAX
  parser and then repairs what real-world feeds get wrong:
  - UTF-8 / UTF-16 byte order marks
  - undeclared HTML entities (`&nbsp;`, `&mdash;`, …)
  - bare `&` in URLs (`?a=1&b=2`)
  - control characters, junk before the prolog, truncated documents
  - `windows-1251` and other declared encodings
- **All metadata fields**: every custom XML tag, attribute and namespaced
  element (`dc:creator`, `media:content`, `guid@isPermaLink`, …) is kept and
  shown in the All-fields inspector; links open, other values copy on tap.
- **Plain-text feeds done right**: the CBR currency feed
  (`https://cbr.ru/rss/RssCurrency`) renders each currency on its own line
  instead of one run-on strip.
- **Feed error popup with Copy error**: when a feed cannot be refreshed,
  tapping it offers *Open articles / Edit / Retry / Copy error* — the full
  diagnostic (feed, URL, error) goes to the clipboard.
- **Three app themes**: light (classic RealNews orange), black (OLED dark)
  and e-ink. The **e-ink theme is a real adaptation** in the spirit of
  [ink-display](https://github.com/AndreyGladkov/ink-display):
  - pure black on white, 2px rules instead of gradients and shadows
  - links black + underlined (not blue)
  - images, thumbnails and favicons converted to grayscale
  - colored glyphs and emoji rendered in grayscale text views
  - no scroll glow, plain outlines for frames and quotes
  - a fixed **page bar at the bottom** with up/down chevrons and a
    `page / pages` counter; a tap turns a page with a two-line overlap,
    holding a button jumps to that end, and the arrow at the reached end
    hides (both in the reader HTML and as a native bar over lists)
- **Reader themes**: day / sepia / night / e-ink, font family and 12–28pt
  size, applied live from the `aA` button.
- **Full-text extraction** (Readability-style) for articles that only carry
  a summary.
- **Podcasts & enclosures**: inline audio player banner for audio
  enclosures, image enclosures shown in the article and a fullscreen viewer.
- **Feed autodiscovery**: paste a site URL, press *Find* — the app follows
  `<link rel="alternate">` tags and probes `/feed`, `/rss`, `/atom.xml`.
- **Smart views**: All Unread and Starred, unread badges, live search.
- **Feed reordering**: "Reorder feeds" in the menu gives every feed row up /
  down arrows; moves are saved immediately (the Android analogue of the
  original's Edit → drag → Done).
- **Favicon gray background**: the per-feed "Gray icon background" switch
  (Add/Edit feed) now composites each favicon over a small rounded gray pad,
  like the iOS original - white favicons stay visible on light lists.
- **TLS 1.2/1.3**: on Android 4.4 the platform has TLS 1.2 compiled in but
  disabled by default; the app enables every protocol the underlying socket
  supports, so modern CDNs work without embedding a TLS stack (verified:
  Android ≥ 5.0 enables TLS 1.2 itself, so the shim is only a safety net).
- **Localization**: English, Čeština, Русский — follows the system language
  or can be forced from Settings → Language.
- **Native launcher icon**: adaptive icon (orange background + vector RSS
  glyph) on Android 8+, classic PNG on older versions.

## Tested problem feeds

| Feed | Problem | Status |
| --- | --- | --- |
| `https://cbr.ru/rss/RssCurrency` | plain-text description, each currency on its own line; UTF-8 BOM | parses, lines preserved |
| `https://forum.zoneofgames.ru/discover/22.xml/` | minimal RSS 2.0, no namespace declarations, short escaped title («Русификаторы»), CDATA links with `&`, trailing slash | parses, full titles decoded |

## Screenshots
<img src="Preview%20images/light.jpg" alt="Light theme." width="50%">

<img src="Preview%20images/black.jpg" alt="Black theme." width="50%">

<img src="Preview%20images/eink.jpg" alt="Eink theme." width="50%">

## Download

Go to [Release page](https://github.com/xalk07/RealNewsDroid/releases) and download the latest version.


## Building

#### Requirements
- Android 4.4 (API 19) or newer. No Google Play Services, no dependencies —
  the entire app is `android.*` + JDK APIs.

```sh
# JDK 17+, Android SDK 34
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the repo's `keystore/realnews-release.keystore`
(`realnews2026` / `realnews` / `realnews2026`). Replace it with your own for
production distribution.

## Running the JVM core tests

The whole core layer (parser, sanitizer, store, HTTP, discovery,
readability, JSON, dates) is dependency-free Java and runs on the desktop:

```sh
tools/run-jvm-tests.sh
# PASSED: 135  FAILED: 0
```

The suite includes a local HTTP server exercising addFeed/refresh
end-to-end, gzip, redirects, and the real CBR feed bytes as a fixture
(`test-data/cbr.xml`).

## Project layout

```
app/src/main/java/com/realnews/droid/
  core/    FeedParser, XmlSanitizer, FeedStore, Feed, FeedItem, Http,
           TlsCompat, FeedDiscovery, Readability, MiniJson, DateParser, HtmlUtil
  app/     RealNewsApp, Prefs, ThemeManager
  ui/      FeedListActivity, ItemListActivity, ArticleActivity,
           AddFeedActivity, SettingsActivity, MetadataActivity,
           ImageViewerActivity, EinkScrollOverlay, AppearanceDialog, ...
app/src/main/assets/reader_template.html   reader HTML (4 themes + pager JS)
app/src/jvm/                               JVM test suite
tools/run-jvm-tests.sh
```

## AI usage

This is a vibecoding project. The program was built using GLM 5.3 Max by Z AI.
