# Song poster on the lock screen (and desktop): design

Date: 2026-12-14. Status: **approved by the user 2026-12-14**, with the poster styles section added the same day.
Target: the update after 1.8.2. Mac first; Windows and Linux in later updates.

## Intent

Every update now carries **one major feature plus fixes**. This update's feature: **the music becomes
your wallpaper**, mainly for the **lock screen**. When the Mac is locked while dot(.)music has a song,
the lock screen shows a poster of that song. Optionally the desktop shows it too.

Why: the lock screen is what people see most when they step away while music plays. macOS already shows
a small Now Playing widget there; a full-screen poster makes the music the whole screen, in the app's
own look. It's also a visible, shareable feature for the Reddit/Discord posts that drive downloads.

## Goals

- Lock screen shows a poster of the current song, on by default, with no setup.
- The user's own wallpaper is never changed in a way they can see while using the Mac (lock screen
  mode), and is always restored exactly, including moving **aerial** wallpapers.
- An optional switch puts the poster on the desktop as well.
- Feels native: appears at lock, updates when the song changes while locked, gone at unlock.

## Non-goals (this update)

- **Live / animated wallpaper** (immersive views behind desktop icons). Agreed as a later option on
  the desktop only; no app can draw on the macOS lock screen.
- Windows and Linux. Windows has a separate lock-screen image API, Linux depends on the desktop; both
  come in later updates and reuse the poster drawing.
- Lyrics on the poster. The lock screen only refreshes when the picture changes, so lyrics would be
  stale.

## Anti-goals (failure even if it "works")

- A user's wallpaper left stuck on a song poster (after a quit, crash, sleep or update).
- An aerial wallpaper silently turned into a still picture.
- Visible flicker or a wallpaper swap the user notices while unlocked in lock-screen-only mode.
- A soft, pixelated poster on Retina/4K screens.

## Facts established (tested 2026-12-14 on the user's Mac, macOS 27.3, two displays)

A throwaway script (`scratchpad/lockscreen-test/lockscreen-test.swift`, not in the repo) showed:

1. A picture set with `NSWorkspace.setDesktopImageURL(_:for:options:)` **before** locking appears on
   the lock screen.
2. A picture set **one second after** the `com.apple.screenIsLocked` distributed notification also
   appears on the lock screen, while locked. So "lock screen only" is possible: swap at lock, restore
   at unlock.
3. Restoring by copying back a backup of
   `~/Library/Application Support/com.apple.wallpaper/Store/Index.plist` and `Index_v2.plist`, then
   `killall WallpaperAgent`, brought the user's **aerial** wallpaper back exactly, both times.
4. For an aerial, `NSWorkspace.desktopImageURL(for:)` reports
   `/System/Library/CoreServices/DefaultDesktop.heic` with empty options, so setting that URL back
   would not restore the aerial.

## Approaches considered

**Restoring the user's wallpaper**
- **A. Back up macOS's wallpaper settings files and copy them back** (fact 3). Exact, aerials
  included. Undocumented files; a future macOS could change them.
- **B. Official API only**: remember `desktopImageURL(for:)` per screen and set it back. Fully
  documented, but aerials (the macOS default) come back as a still picture.
- **Chosen: A, with B as the fallback** when the settings files are missing or unreadable. Worst case
  after a macOS change is B's still picture, never a stuck poster.

**Drawing the poster**
- **A. In the app's own web page** (canvas), reusing the Apple player style's artwork palette, fonts
  and blur; saved as PNG and handed to Rust.
- **B. In Rust** with image and text libraries.
- **Chosen: A.** The page is loaded whenever music plays, and the poster should match the player.

## What the user sees

### The poster

```
┌────────────────────────────────────────┐
│               12:45   (macOS clock)    │
│                                        │
│     blurred album colours (backdrop)   │
│              ┌──────────┐              │
│              │ artwork  │              │
│              └──────────┘              │
│           Song name                    │
│           Artist                       │
│                                        │
│       [ macOS Now Playing widget ]     │
└────────────────────────────────────────┘
```

- Background: the album's colours, blurred, as in the Apple player style (`useArtworkPalette`).
- Centre: the cover, square, rounded corners, soft shadow, sized so it's sharp (never upscaled past
  the source by much; see "Sharpness").
- Under it: song title and artist in the app's heading font.
- Content stays in the middle band: macOS draws its clock at the top and the Now Playing widget near
  the bottom of the lock screen.
- One poster per display size, drawn at the display's real pixel size (Retina scale included).
- No app logo or text beyond title and artist. *(my call; a tiny "dot(.)music" mark could come later)*

### Poster styles: follow the user's player style and theme (added on approval)

The poster follows two existing settings:
- **Player style** (`src/lib/playerSkins.ts`: Apple, Nothing, Vinyl, Cassette) picks the poster
  design and its fonts.
- **Theme colours** (`src/lib/artworkTheme.ts` `ThemeMode`: `artwork` or `fixed`) picks the colours:
  the album's palette (`useArtworkPalette`), or the app's fixed default colours.

Built in steps:

| Style | This update | Design and font |
|---|---|---|
| **Apple** | Yes | The poster above: blurred colour backdrop, cover with soft shadow, title and artist in the system font (`--font-heading`, SF Pro on Mac) |
| **Nothing** | Yes | Black or dark backdrop, the cover, title and artist in the dot-matrix **Doto** font (`--font-dot`, already shipped), red accent dot as in the Nothing player |
| **Vinyl** | Next update | A record with the cover as its label; needs drawn artwork |
| **Cassette** | Next update | A cassette deck; needs drawn artwork |

Until Vinyl and Cassette posters exist, those styles use the Apple poster. *(my call)*
A change of player style or theme redraws the poster, like a song change.

Fonts must be loaded before drawing (`document.fonts.load`), or the canvas falls back to a default
font. The UI work (poster drawing and the Settings section) is built by agy from specs, following the
app's existing components and styles.

### Settings

Settings → Appearance → new **Wallpaper** section:

```
Wallpaper
  Song poster on the lock screen        [on]
    Shows the song you're playing when your Mac is locked.
  Song poster on the desktop            [off]
    Your wallpaper becomes the song poster while music plays.
  [ preview of the current song's poster ]
```

### Behaviour

| Situation | Lock screen switch on | Desktop switch on |
|---|---|---|
| Mac locks, a song is loaded (playing or paused) | Poster set within ~1 s of locking | Poster already there |
| Song changes while locked | Poster updates to the new song | Same |
| Mac unlocks | User's wallpaper restored | Poster stays |
| Nothing loaded (fresh start, empty queue) | Nothing changes | User's wallpaper |
| Music stops / queue ends | — | User's wallpaper restored |
| User turns a switch off | Restore if the poster is showing | Restore |
| App quits normally | Restore | Restore |
| App crashes or Mac loses power with the poster on | Restored at next launch | Restored at next launch |

"Song is loaded" means the same thing as macOS's Now Playing: paused keeps showing the paused song.
*(my call)*

Both switches on: the desktop rules apply (the poster is up while music plays, so locking needs no
swap).

## How it's built (decided parts)

- **Lock / unlock**: `com.apple.screenIsLocked` / `com.apple.screenIsUnlocked` distributed
  notifications, observed in Rust (objc2; `NSDistributedNotificationCenter`).
- **Setting the picture**: `NSWorkspace.setDesktopImageURL(_:for:options:)` for every `NSScreen`, with
  that screen's own poster file. Runs on the main thread.
- **Restore (approach A)**: before the first swap of a session, copy `Index.plist` and `Index_v2.plist`
  from macOS's wallpaper store into the app's data folder, plus a small marker file saying "a poster is
  showing". To restore: copy them back, restart `WallpaperAgent`, delete the marker. Fallback B: the
  per-screen URLs and options from `desktopImageURL(for:)` / `desktopImageOptions(for:)`, saved
  alongside.
- **Never back up a poster**: if the current wallpaper already is one of our poster files (for
  example after a crash), don't overwrite the existing backup with it.
- **Crash safety**: at launch, if the marker file exists, restore first, then delete the marker.
- **Poster drawing**: in the main window's page, on song change (and on display change): draw on a
  canvas at each display's pixel size, export PNG, send the bytes to a Rust command that writes them to
  the app's cache folder under a new file name per song (macOS caches wallpapers by path, so reusing one
  name may not refresh). Keep only the last few files.
- **Artwork source**: the highest-resolution cover the app already knows (`imagePipeline.ts`,
  `optimizeThumbnailUrl` / `queueArtworkUpgrade`); request the largest size YouTube serves.
- **Settings storage**: like the other appearance switches (localStorage key plus a command telling
  Rust the current choice at start-up and on change, as `pauseForOtherAudio.ts` does).
- **New Tauri command(s)** go in the four usual places: `generate_handler!` and
  `MAIN_WINDOW_PERMISSIONS` in `lib.rs`, `build.rs`, `capabilities/default.json`, plus the generated
  permission file.
- **Platform gating**: the Settings section shows only on macOS this update.

## Sharpness

YouTube Music covers are often 544–1200 px. On a 5K display the cover is drawn at most about a third of
the screen height, and the backdrop is a blur (so its resolution doesn't matter). If the best cover is
small, draw it smaller rather than blur it up. *(my call; exact sizes are the builder's)*

## Risks

- **macOS changes the wallpaper store format** → restore falls back to the official API (aerial becomes
  a still picture). Detect a failed copy-back and use fallback B; log it.
- **Restarting `WallpaperAgent`** briefly redraws the desktop; acceptable at unlock, when the user's
  own wallpaper is what appears anyway.
- **Multiple Spaces**: `setDesktopImageURL` sets the current Space; the lock screen uses the main
  display's current wallpaper, so lock-screen mode is unaffected. Desktop mode may only cover the
  current Space; acceptable, note it in Settings if testing shows it.
- **Sleep without lock / screen saver**: only the lock notifications drive the swap; a screen saver
  without a lock changes nothing.
- **Fast lock/unlock**: unlock arriving before the swap finished must still end with the user's
  wallpaper (cancel the pending swap, restore anyway).

## Testing

- Unit tests (Rust): the state machine (lock, unlock, song change, switch changes, quit, crash marker)
  as pure logic with a fake "wallpaper setter", like `other_playback.rs`'s `Tracker` tests.
- Unit tests (TS): poster layout maths (sizes, safe band) and the settings store.
- Manual on the Mac (user): aerial wallpaper restored after lock/unlock; poster updates on a song
  change while locked; switch off restores; quit and relaunch restore; two displays.

## Answers to the builder check (2026-12-14)

1. **Restore from the shipped app, not just a terminal.** Not yet proven: the test ran from the user's
   terminal, which may have Full Disk Access; the app is ad-hoc signed with no entitlements.
   *(my call)* The **first task of the plan** is a check inside a real release build: read and copy
   the wallpaper store files and restart `WallpaperAgent`. If macOS blocks it, stop and come back to the
   user before building more (options then: fallback B only, or a one-time permission step).
2. **Crash without a relaunch.** *(my call)* Restore at next launch, plus a **"Put my wallpaper back"**
   button in the Wallpaper settings. No separate helper or LaunchAgent this update. In lock-screen mode
   the poster is only up while locked, so a crash at exactly that moment is rare.
3. **User changes their wallpaper while a poster is showing.** *(my call)* Before every restore, check
   whether each display still shows one of our poster files. If not, the user changed it: drop the
   backup, delete the marker, and don't touch the wallpaper.
4. **Older macOS (13+) and Intel Macs.** *(my call)* Show the feature on every supported version. Use
   approach A only when both store files exist and the copy-back succeeds; otherwise use fallback B.
   Tested only on macOS 27; the user tests on their Mac, Intel through the 1.8.2 Intel testers.
5. **Who knows "a song is loaded", and when the poster is drawn.** *(my call)* The page draws the
   posters on **every song change while a song is loaded, in any mode**, and hands Rust the file paths
   plus "song loaded: yes/no". Rust keeps the latest set, so at lock it only calls `setDesktopImageURL`.
   A song change while locked is drawn the same way: the page keeps running while hidden, because it
   is also what plays the music.
6. **Spaces and per-display wallpapers.** *(my call)* Desktop mode sets the current Space on each
   display. Restore (approach A) brings back the whole store, so every Space and display returns as it
   was. Lock-screen mode only needs the main display's current Space.

## Left to the builder

- Exact poster layout numbers, font sizes, shadow and blur amounts (match the Apple player style).
- File names, cache clean-up count, module names (suggested: `src-tauri/src/wallpaper.rs`,
  `src/lib/wallpaperPoster.ts`).
- Whether drawing runs in the main window or a hidden helper page, as long as it works while the main
  window is hidden or minimised.

## Revision after the first Mac test (2026-12-14, user's decisions)

The poster worked but the swap at lock lagged. The user decided:

- **Look:** the cover fills the **whole screen**; the edges blur and darken towards every side
  (vignette); song name and artist sit at about **70%** of the height. **No progress bar** (a
  wallpaper is a still picture; macOS's own Now Playing widget shows live progress). Nothing keeps
  Doto and the red dot on the same layout; Fixed colours use a neutral dark vignette.
- **Desktop keeps the user's wallpaper** (lock-screen-only stays the default); make the swap fast.

Speed work:
1. Draw the current and the **next** song's posters ahead and cache them, so a song change sends at
   once without redrawing.
2. **Prepare the backup ahead** while unlocked (copy the store files, no marker). At lock, if macOS's
   wallpaper settings file hasn't changed since (same modification time), only write the marker and
   swap; otherwise back up fresh.
3. Also swap **before sleep** (`NSWorkspaceWillSleepNotification`) and when the **screen saver
   starts** (`com.apple.screensaver.didstart`), so closing the lid is seamless. On wake or screen saver
   stop without a real lock, restore.
4. Lighter drawing: decode covers once (cache), yield between displays.

## Second Mac test (2026-12-14): fixes and a poster cache

- **Dark poster with no cover:** WebKit refused the cover because the Now Playing screen had
  already cached it without CORS. Covers are now downloaded by the backend
  (`wallpaper_artwork`, HTTPS from i.ytimg.com, *.googleusercontent.com and *.ggpht.com only).
  YouTube video thumbnails are upgraded to the wide `maxresdefault` (no letterbox bars), falling
  back to the original.
- **Media kept pausing:** restoring the wallpaper restarts macOS's wallpaper helper, which the
  "pause when another app plays" watcher counted as an app starting. System helpers in
  /System/Library, /usr and /Library/Apple no longer count.
- **Poster cache on disk:** posters are stored as `poster-<key>.jpg`, the key a hash of the design
  version, song, player style, app colours and screen size. The page asks which keys are missing,
  draws and uploads only those, then names the posters to show. The next song's are prepared
  ahead. The 40 most recently used are kept (about 8 MB).

## Third Mac test (2026-12-14): no swap at lock, two-layer poster

- **Locking still showed the old wallpaper first.** macOS shows the desktop picture on the lock
  screen, and the swap could only start once macOS reported the lock. The user's call: the poster
  should already be up. With the lock-screen switch on, the poster is now the wallpaper while
  music plays, so locking changes nothing on screen. The page keeps "playing" true for a minute
  after a pause, so short pauses don't swap the wallpaper back and forth; after that (and while
  unlocked) the user's wallpaper comes back. The desktop switch now means "keep it even while
  paused". Supersedes "Keep aerial, swap fast" from the first test.
- **Poster look.** Two copies of the cover: one blurred to fill the screen with the vignette, and
  a smaller sharp square (34% of the height, rounded corners, square for Nothing) above the song
  name, which stays at 70%. Replaces the full-screen sharp cover with an oval fade. Poster
  version 4, so cached posters are drawn again.
- **Poster look, final (after two samples and four concepts).** The blurred full-screen cover
  didn't work on a wide Mac screen: a square cover is either cropped hard or padded. The user
  picked "Ambient glow" out of four concepts (Gallery, Editorial split, Ambient glow, Poster
  print): a dark screen (the album's darkest colour, near black for Fixed and Nothing), the cover
  as a rounded square (42% of the height, top at 20%) lit from behind by a soft oval of its own
  blurred colours, and the song name at 73% with the artist under it. Poster version 7.
- **Fourth Mac test.** On the real lock screen the glow came out blocky with hard edges: the app's
  WebKit ignores canvas `filter`, so the glow is now blurred in code (three box-blur passes on a
  96 px copy, a millisecond). The macOS clock covered the cover's top: the cover now starts at 27%
  of the height (36% tall), the song name sits at 70.5%, clear of the user's picture at the
  bottom. Poster version 9.
- **Song change left the desktop on the previous poster.** macOS keeps a wallpaper per Space (each
  desktop and each full-screen app), and `setDesktopImageURL` only reaches the Space on screen: a
  song that changed while Dot Music was full screen got its poster on the app's Space only. Now a
  Space switch re-sets the current poster on the new Space (`Event::SpaceChanged` →
  `Action::Reapply`), and the backup is never retaken while macOS's settings still name one of our
  posters on any Space (`Store::system_mentions`, `plan_show`'s `poster_elsewhere`). The exact
  restore puts back every Space at once, as before.
- **Glow edge.** The glow faded to transparent black, which left a darker ring on a coloured
  background. It is now drawn on the background colour and blurred into it, so it ends exactly in
  that colour. Poster version 10.
- **Softer blend.** The glow is blurred at 160 px with four passes, faded out by a smooth
  rounded-square mask with a long tail (`glowMask`), drawn 3.2 times the cover's size, and the
  whole poster gets a faint random grain so the dark gradient shows no banding. Poster version 11.
