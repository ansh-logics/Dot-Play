# Desktop motion study: how things open and close

Researched on 26 December 2026, on `feat/hires-downloads` at `2dcc6f5`. The same day **Grow** was picked for the
full player and all of it was built: see [What was built](#what-was-built). "Today" in the tables below means
before that. The three options can still be tried in [desktop-motion-demo.html](desktop-motion-demo.html).

## The short version

- **Opening is mostly fine. Closing is mostly missing.** All eight dialogs, the command palette, the song
  menu, toasts, the update prompt, search suggestions and the small menus vanish at once.
- **Pages change with no motion.** Library, History, Import and the search panel ask for a fade called
  `fadeIn`, but it is not defined anywhere, so it never plays.
- **The full player isn't connected to the small one.** It fades in over the page. On the phone the small
  player turns into the big one and the cover flies across.
- **There is no shared timing.** The styles use 12 different curves and more than 50 different times.

Proposal: three sizes of motion, three curves, the same care for closing as for opening, and one signature
move for the full player.

## What the phone app does

From `Motion.kt`, `SignatureMotion.kt` and `PageHost.kt` in `dot-music-android`. (`android-native-study.md`
is about playback and the Rust core. It has nothing on motion.)

- Things arrive slowing down, leave speeding up, and never just pop.
- The player opens in 420 ms and closes in 340 ms. One value drives the whole move, so it can turn round
  halfway without a jump.
- The player is laid out first and only then moves. Only position, clip and opacity change.
- Signature: a dark sheet rises from the small player. Glass: the small player's outline grows to the
  screen. In both, the cover flies from the small player to its place.
- Shaped covers (S-Curve, Wave) cross-fade at the end, because a square can't land in a curve.
- More than one tester asked for fewer animations, so less is better than more.

## What others do

| Source | What it says or does | What I take from it |
|---|---|---|
| Windows 11 | Things enter in 167, 250 or 333 ms on `(0,0,0,1)`. They leave in 167 ms, with a fade. | Closing is shorter than opening |
| Fluent 2 | Big top-level pages get a quick fade, not a slide. Larger things get more time. | Pages: small and quick |
| Apple | Avoid extra motion on things people do all the time. Let people interrupt. Leave the way you came. | Pages and menus stay light, and closing mirrors opening |
| YouTube Music (web) | The player page slides up from the bottom in 0.3 s and back down the same way. The mini player's video grows into place in 0.6 s. | A rising player is proven on desktop |
| Spotify (desktop) | The big view opens from the cover at the bottom left. | The cover is the natural starting point |

The YouTube Music numbers come from its own page styles, read on 26 December. I found nothing reliable on
the motion in Spotify, Apple Music for Mac or TIDAL.

## What runs smoothly in the three web views

| | macOS (WebKit) | Windows (Chromium) | Linux (WebKitGTK) |
|---|---|---|---|
| Moving, scaling, fading | Graphics side, smooth | Graphics side, smooth | Graphics side, smooth |
| Growing an outline (`clip-path`) | Main thread | Not confirmed | Assume main thread |
| Springs (`linear()` timing) | Main thread in released versions | Fine | Main thread before 2.54 (Sept 2026) |
| View Transitions | Safari 18 and later | Yes | Not confirmed |

"Main thread" means the animation shares time with the app's own work and can stutter while the app is
busy. Opening the player is when the app is busiest, so the big move should only slide, scale and fade.
The app supports macOS 13, so some people have an older WebKit than the newest one described online.

## Every open and close today, most seen first

| Moment | Opens | Closes | What is off | Where |
|---|---|---|---|---|
| Page change | Nothing (Downloads has its own rise) | Nothing | The `fadeIn` fade is missing | `App.tsx:1579`, `library.css:8`, `history.css:10,195`, `import.css:11` |
| Song menu | 0.12 s fade, 4 px drop | At once | No closing | `context-menu.css:20` |
| Full player | 0.32 s fade; Signature players also rise 14 px over 0.5 s | 0.32 s fade | No link to the small player | `NowPlaying.tsx:419`, `scurve-player.css:22`, `signature-player.css:170` |
| Queue card (Signature) | Fade and rise, 0.22 / 0.32 s | Same, but its list disappears first | An empty card fades out | `PlayerPill.tsx:112`, `signature.css:521` |
| Queue in the sidebar (Glass) | 0.42 s | 0.42 s | Fine | `sidebar-player.css` |
| Toast, update prompt | 0.25 s fade, rise and scale | At once | The scale breaks the glass (see Bugs) | `toast.css:8`, `update-prompt.css:10` |
| Search suggestions | Nothing (missing `fadeIn`) | At once | Both | `main-area.css:138` |
| Dialogs (8, one shared shell) | 0.25 s fade, rise and scale | At once | No closing | `modals/Modal.tsx`, `modals.css:14,38` |
| Command palette | 0.2 s, like a dialog | At once | No closing | `CommandPalette.tsx`, `command-palette.css:21` |
| Profile menu | 0.22 s | At once | No closing | `sidebar.css:170` |
| Playback options menu | 0.14 s | At once | Scales a glass surface | `NowPlaying.css:1575` |
| Lyrics source picker | 0.18 / 0.22 s | At once | No closing | `LyricsPicker.css:16,50` |
| Stats for nerds | Nothing | At once | Both | `StatsForNerds.tsx` |
| Lyrics column, queue sheet, style wheel, style change | Yes | Yes | Fine, keep | `NowPlaying.tsx`, `SkinWheel.tsx` |
| App launch | Blank window until the page is ready | n/a | Looks like a hang on a slow start | `tauri.conf.json`, `index.html` |
| Closing the window | n/a | Hides at once, music goes on | Leave to the system | `lib.rs:461` |
| Immersive mode | Dims to black over 1.4 s | Cut: the windows are destroyed | Black to a bright desktop in one frame | `immersive.rs:163`, `Immersive.css:40` |
| Menu bar popover | At once | At once | Both, also its lyrics and queue panels | `tray.rs:237,282` |

## The shared set

| Size | Opening | Closing | Used by |
|---|---|---|---|
| Small | 140 ms | 100 ms | Pages, song menu, small menus, search suggestions, command palette |
| Medium | 240 ms | 160 ms | Dialogs, queue card, toasts, update prompt, panels in the player, first paint |
| Large | 420 ms | 320 ms | Full player, leaving immersive mode |

| Curve | Value | For |
|---|---|---|
| Arrive | `cubic-bezier(0.22, 1, 0.36, 1)` | Anything appearing. Already Signature's own curve. |
| Leave | `cubic-bezier(0.3, 0, 0.8, 0.15)` | Anything moving away (the phone's). Closing fades run linear. |
| Travel | `cubic-bezier(0.3, 0, 0, 1)` | The full player and its cover (the phone's) |

Springs stay only where something is being dragged.

## Proposed motion for each moment

1. **Page change:** the new page fades in and rises 8 px, small. The old page goes at once, so a click never
   waits. Going back only fades.
2. **Song menu:** opens as now. Closes with a short fade. No scaling, because it is a glass surface.
3. **Full player:** see the next section.
4. **Queue card:** opens as now. On closing, the list stays in the card until the card is gone.
5. **Toasts and update prompt:** rise 10 px and fade in, without the scale. Sink 6 px and fade out. A new
   message swaps its text inside the same card.
6. **Search suggestions:** fade and drop 4 px, small, both ways.
7. **Dialogs:** the card fades in, rises 8 px and scales from 96%. It fades out and scales to 98%. The dark
   backdrop fades separately. One change covers all eight.
8. **Command palette:** the same, in the small size. It is a keyboard tool and should feel instant.
9. **Small menus and panels:** small size, both ways.
10. **Lyrics column, queue sheet, style wheel, style change:** keep.
11. **App launch:** keep the window hidden until the first page is ready, with a two second limit so it always
    shows. Then the content fades in once, medium.
12. **Closing the window:** leave it to the system.
13. **Immersive mode:** opening stays slow and dark. Closing fades out over 320 ms before the windows go.
14. **Menu bar popover:** let macOS fade the panel itself: it opens at once and fades away, like macOS's own
    menus. Its lyrics and queue panels cross-fade, small.

With Reduce motion on, all of these become a plain fade of 120 ms or less.

## The full player: three ways

Picked: **Grow**.

| | What you see | Good | Less good |
|---|---|---|---|
| **Rise** (suggested) | The player slides up from the bottom as a rounded sheet, and the cover flies from the small player to its place. Closing runs it backwards. | The phone's Signature move. Slides and fades only, so it suits all three systems. | A large movement on a big window |
| **Cover only** | The player fades in where it stands. Only the cover flies. 300 / 220 ms. | The calmest | Less of a moment |
| **Grow** (picked) | The small player's outline grows until it fills the window. | The phone's Glass move, the most striking | With `clip-path` it could stutter on a Mac, so it is built without |

In all three:

- The player is built first and moves two frames later, so the heavy work is done before anything moves.
- Closing while it is still opening turns it round from where it is.
- S-Curve, Wave and Orbit covers cross-fade into their shape on the way, while the cover moves fastest.
- In Flow the cover lands on the front card. Cassette and Vinyl only show it small, on the tape and the record,
  so they use the same move without the flight.
- When the small player isn't on screen (opened from the menu bar or a shortcut), there is no flight either.

## Motion while nothing is playing

These run forever, also when the music is paused:

- Glass: four large blurred colour shapes drift behind the whole app (`artwork-theme.css:112-138`). They are on
  by default. With the moving background switched off they turn invisible but keep animating.
- Full player: the coloured backdrop drifts (`NowPlaying.css:83`).
- Cassette: the screen flickers (`cassette.css:477`).

Signature hides the first one completely. The vinyl record already stops when the music does, and the others
should do the same. This may be part of the 10-12% CPU a Windows user reported on 13 December, before 2.0,
but I haven't measured it.

## Bugs found on the way

1. `fadeIn` is used five times and never defined.
2. Toasts and the update prompt still scale in from 96%, which leaves their glass 4% too small.
   `next-features-notes.md` lists this as fixed, but `main`, `release/2.0` and this branch all still have it. The
   playback options menu does the same.
3. The invisible drifting shapes described above.
4. In Signature, Esc closed the queue card and opened it again in one go, because the small player and the app's
   shortcuts both answered it.
5. S-Curve, Orbit and Wave drew their covers about 1% too small until the window was resized. They were measured
   while the player was still zooming in, and that zoom is gone.

All five are fixed by this work.

## Notes for the build

- Motion 14.0.0 only hands `transform`, `opacity`, `filter`, `clipPath` and `backgroundColor` to the graphics side.
  Separate `x`, `y` and `scale` run on the main thread, so write whole `transform` strings.
- `MotionConfig reducedMotion="user"` does not cover whole `transform` strings. Check the setting ourselves.
- Don't use `reverse()` to turn a move round. Start a new one from the current position.
- The player re-renders about 10 times a second. The move must not depend on React state.
- `NowPlaying.tsx:371` ignores Esc while a menu or dialog is in the page. One that is closing must not count.
- `useDialogFocus` gives focus back when the dialog is removed. It must happen when closing starts.
- Anything closing must ignore clicks and keep its last content.
- Never scale a `LiquidGlassSurface` on the way in. It measures itself as it mounts.
- A frosted card inside a fading parent may show its blur late, so fade the backdrop and the card separately.
- Toasts sit at the top while the player is open and jump to the corner when it goes (`toast.css`, `body:has(.np-root)`).
- Reopening immersive mode during its closing fade must finish the old windows first, as the names clash.
- The main window is described twice (`tauri.conf.json` and `tauri.windows.conf.json`), and a test compares them.

## What was built

- **The shared set** is `src/lib/motion.ts`. Anything that opens and closes uses `useAppear` with one of its named
  moves, inside an `AnimatePresence`. A move that turns round starts from wherever things are.
- **Grow** is `growPlayer.ts`, `growPlayer.css` and `growGeometry.ts` in `now-playing/`. The player itself only fades.
  Behind it a plain panel in its colour grows out of the small player, drawn as two bars and four corner circles
  that are only moved and scaled. In front of it a copy of the cover flies. Nothing is clipped or resized, so a
  busy page can't make it stutter. It takes 420 ms in and 320 ms out.
- With no small player on screen, the full player fades: 240 ms in, 160 ms out.
- **Launch:** the first page fades in, 240 ms. What fades is a cover in the colour of the app's frame, not the page,
  because glass loses its blur inside a fading box. The window is there from the start, as in 2.0: hidden until the
  page was ready, it stayed empty for good when a slow start took longer than the two seconds. The test builds showed
  it on Linux (two of four starts). The Intel code on GitHub's Mac was empty after 45 seconds too, once with the
  hidden start and once without it, but there after 20 and 35 seconds in the next run. So that one looks slow, not
  stuck.
- **Immersive mode:** the windows go 350 ms after the fade starts. Opening it again during that time waits for them.
- **Menu bar popover:** macOS fades it out in about 180 ms (measured on a small test window, not in the app). On
  Windows and Linux it opens and closes at once, as before.

## Not checked

- Any of it in the real app: the windows (launch, immersive mode, menu bar) and how smooth it is at real speed.
- Windows and Linux.
- Whether Windows keeps drawing while the app is hidden in the tray.

## Sources

- [Motion in Windows 11](https://learn.microsoft.com/en-us/windows/apps/design/signature-experiences/motion) and
  [Timing and easing](https://learn.microsoft.com/en-us/windows/apps/design/motion/timing-and-easing)
- [Fluent 2 motion](https://fluent2.microsoft.design/motion)
- [Apple Human Interface Guidelines: Motion](https://developer.apple.com/design/human-interface-guidelines/motion)
- [YouTube Music](https://music.youtube.com/), page styles read on 26 December 2026
- [Spotify community on the full screen view](https://community.spotify.com/t5/Desktop-Windows/fullscreen-button-not-showing/td-p/6719164)
- [WebKit bug 185816, clip-path animations](https://bugs.webkit.org/show_bug.cgi?id=185816), still open
- [WebKitGTK 2.54 highlights](https://webkitgtk.org/2026/09/16/webkitgtk-2.54-highlights.html)
- [Report on Safari 27.3's animation engine](https://ppc.land/safari-ends-18-years-of-handing-web-animations-to-core-animation/), a secondary source
- [Motion performance guide](https://motion.dev/guides/performance) and the code of the installed 14.0.0
- [View Transitions support](https://caniuse.com/view-transitions)
