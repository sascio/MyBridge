# Live TV — what the reference actually contains, and what can port

Internal engineering record. This exists because the previous parity document
claimed a complete port on the strength of a matrix, and the request that followed
was, correctly, "that is not a complete port". So this file starts with measurements
rather than assurances, and states plainly what is ported, what is not, and why.

Measured against `zoga2o3-ops/Nuvio-One` at the commit this pass worked from.

## The size of the thing

| | Reference | StreamBridge |
|---|---|---|
| Files in the Live TV section | 196 | 27 |
| Lines | 80,535 | ~7,500 |

The reference is an **Android TV application** (`com.nuvio.tv`): Views/XML, Hilt,
`androidx.lifecycle` ViewModels, Leanback, ExoPlayer via `androidx.media3`. StreamBridge
is Compose Multiplatform for Android **and iOS**.

### What that means concretely

Of the reference's 196 Live TV files:

| | Files | Lines |
|---|---|---|
| Import `android.*` | 95 | — |
| Import `androidx.*` | 87 | — |
| Use Dagger / `javax.inject` | 51 | — |
| Use Leanback / `androidx.tv` | 19 | — |
| Use `android.media` / `MediaCodec` / ExoPlayer | 6 | — |
| **Import nothing Android-only** | **64** | **9,887** |

So roughly **12% of the section (9,887 of 80,535 lines) is platform-neutral** and could
be moved to `commonMain` almost as-is. The other 88% is not "hard to port" in the
abstract — it is written against APIs that **do not exist on iOS at all**. Copying it
into a `commonMain` module does not produce an iOS Live TV section; it produces a
compile error, or (if the `expect`/`actual` split is done badly) an iOS build with Live
TV that silently does nothing.

This is the central fact the previous parity document obscured, and it is why "port the
entire section faithfully" cannot be satisfied by moving files.

## What this pass added

Everything below is committed on `feat/livetv-full-parity` and its tests pass in CI, which
is what "verified" means here: the assertions ran, on a real compiler, and the suite
reported no failures.

> Verified by run `49013312438` at `d4f88d7`: `workflow_dispatch`, conclusion **success**,
> with **no failing steps** — unit tests, full debug/release APK assembly, Android lint and
> the whole APK verification chain.

Getting there took eleven rounds, and the reason is worth recording because it is not the
one the failures suggested. The eleven failing `LiveTvCatchupAlternativesTest` cases all
threw `IndexOutOfBoundsException`, at eleven different call sites, including one test that
does no indexing at all - so it read as a matching bug in eleven places. It was one line: a
regex with **no capture groups** whose `groupValues[1]` was read unconditionally. Kotlin
returns an empty list for a group-less match, so the very first read threw, and the throw
came from inside the function rather than from the caller. A second, later failure was not a
bug at all: the "other clock" catch-up variant is a *relative* guess, so on a UTC machine
(CI) it collapses onto the original stamp and correctly does not exist. The function had
been reading the platform clock itself; it now takes it as a parameter, so the behaviour is
a function of its inputs rather than of the machine it runs on.

### 1. Playlist compatibility — `features/livetv/m3u/`

A rewritten M3U/M3U8 reader covering the shapes providers actually emit. Each item
below was a silent failure in the previous reader, not a missing nicety:

| Addon Live TV wired | module existed, nothing called it | refresh loads it into the grid |
| Addon source on/off | not possible | stored per source, applied at discovery |
| Addon tune-in | `streamUrl = ""` forever | resolved at play, ranked by label |
| Archive retry | one request only | every form the panel accepts, in order |
| Lost channels | orphaned favourites | recovered by stream / guide id / name |
| Background gate | absent | optional work deferred during playback |
| Frame-rate estimate | absent | measured from timestamps and stabilised |

| Shape | Previous behaviour | Now |
|---|---|---|
| `tvg-id=abc` (unquoted) | never found | read |
| `tvg-logo = "x"` (spaces) | never found | read |
| `'single-quoted'` values | never found | read |
| A `key=` inside a channel *name* | wrong value reported | ignored |
| Unterminated quote | swallowed the rest of the line | stops, never throws |
| `#EXTVLCOPT` above `#EXTINF` | discarded → stream refused | applied |
| Headers built from directives only | aliased and cleared → lost | copied |
| `url|User-Agent=..` | `+` left as a literal plus | form-decoded |
| Quoted comma list of guide URLs | only the first kept | all kept, in declared order |
| `#KODIPROP` | treated as DRM only | DRM *and* Kodi headers |
| Playlist-wide `catchup` on `#EXTM3U` | ignored | applies to every channel |
| `tvg-chno` / `tvg-shift` / `#EXTGRP` | ignored | read, shift bounded |
| Byte-order mark | hid the header | stripped |
| 100k-entry `m3u_plus` VOD links | all parsed then dropped | filtered before building |

34 tests, each written for a *shape*, not for a host, so the fix generalises.

### 2. Addon Live TV — `features/livetv/addon/`

StreamBridge previously had **no** addon-to-Live-TV path. Discovery reads each
installed manifest's `type: "tv"` catalogs; loading reuses the existing
`fetchCatalogPage`, so it shares that addon's transport, caching and base URL rather
than introducing a second HTTP stack. Channels join the ordinary grid (marked by an
`addon:` id prefix) so groups, search, filters, parental group locks, favourites and
history already apply. Identity is independent of addon ordering so a channel that
returns after an outage finds its favourite again. 27 tests.

### 3. Lost and moved channels — `features/livetv/recovery/`

A channel id is derived from its stream URL. It survives relaunches but not a provider
change, so a re-hosted stream, a renamed entry or a quality-tier bump orphans the
viewer's favourite. Recovery matches on stream URL, then guide id, then normalised name
(HD/FHD/4K/UHD/HEVC markers and `#2` duplicates stripped) — and **only when the match is
unique**, because attaching someone's favourite to the wrong channel is worse than
losing it visibly. It runs in the refresh path and rewrites the stored ids. 29 tests.

## What is honestly still missing

These are real, and none of them is closed by the three items above.

| Gap | Why it is not done | What it would take |
|---|---|---|
| Frame-rate display switching — **Android done, iOS not** | The estimator, the stabiliser and the mode choice are now wired into the player for live playback: `preferredDisplayModeId` on Android, restored on leaving. iOS cannot do this at all (`UIScreen` refresh rate is read-only), and the iOS `actual` is deliberately empty and says so | iOS: nothing to implement; do not claim it |
| **EPG stored in SQLite** | Reference uses Room (`EpgDatabase.kt`, 1,166 lines). StreamBridge parses XMLTV and persists it to disk as JSON through `LiveTvCache` (`AppFileCache`, with a source signature so a changed playlist invalidates it) — so it survives relaunch, but it is not queryable, and a large multi-day guide is loaded whole. This row previously said "into memory", which was simply wrong | SQLDelight (or equivalent) with indexed queries; the parser and the cache/migration shape already exist |
| **Guide UI at 5,341 lines** | `LiveTvGuideScreen.kt` is Leanback/XML. StreamBridge's guide (`LiveTvGuide.kt`, 253 lines) **does** have a timeline: a 12-hour window on a 30-minute grid, a dp-per-minute scale, a shared horizontal scroll across every row, a time ruler and a live now-line, with programme blocks placed by actual start/end. What it lacks is the reference's extras — per-programme action sheet and overlay mode | Extras only; the timeline itself is done and this row previously said otherwise |
| **Player at 2,436 lines** | `LiveTvPlaybackController` is ExoPlayer + Android surfaces | Uses StreamBridge's own player; channel zapping and timeshift exist, the reference's decoder/surface tuning does not |
| **Sports (13 files, ~9,700 lines)** | The reference's league/standings/highlights subsystem with Android-specific feeds. StreamBridge has a partial `LiveTvSports.kt` (723 lines) but not the subsystem | Its own data-source decisions; the reference's feeds are not portable |
| **Cloud sync (836 + 664 lines)** | Google Drive / cloud sync of favourites and settings | Needs a StreamBridge-side sync design, not a port (echoed from the earlier audit) |
| **Crash reporting / add-from-phone servers** | Android sockets + a report service | Cross-platform alternative needed |
| **SMB recording** | `SmbRecording.kt`, Android SMB library | Platform-specific; no iOS equivalent |
| **Launcher channel rows** | Android TV launcher integration | iOS has no equivalent concept |
| **Logo library / poster resolver** | Downloads a logo corpus | Needs hosting and a resolver service |

## About `lodalahsun.com`

**Not verified.** This sandbox's network access is restricted to an allow-list —
`github.com`, `pypi.org` and similar work; `example.com` fails with the same
`SSL_ERROR_SYSCALL` that `lodalahsun.com` does. So this pass could not observe that
site's headers, redirect behaviour or playlist bytes, and it would be dishonest to
claim the specific incompatibility there was reproduced and fixed.

What *was* done instead: the reader was brought up to the reference implementation's
capability across every shape that class of provider is known to emit (unquoted
attributes, header directives above `#EXTINF`, form-encoded inline headers, quoted
guide lists, BOM, DRM). If the site's problem is one of those, it is fixed. If it is
something else — a redirect chain, a non-M3U content type, a cookie requirement — it is
**not** fixed, and this document is not claiming otherwise.

The next step for that specific case is to capture the playlist bytes from a machine
that can reach the site and run them through `M3uParser`; the test suite is shaped for
exactly that fixture to be added.

## Standing constraint

No release, no version bump, no published artifact. PR #429 remains the delivery for
the four features it contains; this work sits on top of it.
