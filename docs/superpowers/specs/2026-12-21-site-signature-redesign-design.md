# Website redesign: Signature look, real screenshots, every platform

Site: `site/` (Vite + React + motion, prerendered to static HTML, deployed by Vercel from `main`).

## Intent

1.9.0 ships the Flow player on Mac, Windows and Linux, and the Android app is in beta. The
user wants the site rebuilt so anyone arriving from the 1.9.0 and Christmas posts sees the
app as it really looks today, on every device, and can get it for their own system.

The site takes on the **Signature look** from the Android app (clean rounded cards stacked on
a dark base, chalk and black ink, grain, one red accent). It is a quiet hint of the look that
will later come to the apps on desktop and phone. The site never names it or promises it.

Live before Christmas (25 December 2026).

## Goals

- A new look for the whole site in the Signature style, light and dark (follows the visitor's
  system setting).
- Real screenshots only: the user's three Flow shots, the existing app shots, and new phone
  screenshots of the Android app (Signature, light and dark) taken from the Nothing phone.
- Four platforms everywhere a download is offered: Mac, Windows, Linux (beta), Android (beta).
- Content brought up to date: five player styles (Flow added), Linux and Android in the FAQ,
  the hero, the install section and the structured data.

## Non-goals

- No mention of "Signature" or of a coming redesign of the apps.
- No change to what the guide pages say; they only take the new look.
- No new framework, CMS or hosting.

## Anti-goals (a failure even if it works)

- A mock or drawn stand-in shown as if it were a screenshot of the app.
- Android or Linux presented as finished: both carry a "Beta" tag.
- A slower page: every screenshot is WebP with a 1000px copy for phones, below the fold lazy.
- Breaking the prerendered HTML, the guide pages, the sitemap, analytics or IndexNow.
- Going live without the user's OK.

## Constraints

- `npm run build` (tsc, vite build, prerender) must pass. The guide pages are static HTML
  sharing `styles.css` and must still look right.
- Text contrast WCAG AA or better in both modes; `prefers-reduced-motion` respected.
- Fonts: keep the families already installed (Inter for text, Doto for the dot-matrix touch).
- Snow stays (winter decoration already on the site).
- Release data comes from the GitHub API as today (`src/lib/github.ts`), cached, degrading to
  plain links.

## Approaches

1. **Rebuild the existing site section by section in the new look (chosen).** Same project,
   new tokens and stylesheet, restructured hero, new Android and platform sections. Keeps the
   prerender, guides, search setup, analytics and live download links working.
2. **A new site from scratch.** A cleaner slate, but loses or must redo all of the above;
   not doable well before Christmas.
3. **Restyle only (colours and corners).** Fast, but doesn't add real screenshots, Android or
   Linux, which is the point of the request.

The user picked a new look, built as approach 1.

## The look

Classic family only (the other families are not shown, to keep the hint quiet).

| Role | Light mode | Dark mode |
|---|---|---|
| Base (page edges, behind the sheet) | `#0B0B0C` | `#000000` |
| Sheet (the big rounded surface the page sits on) | chalk `#F0EDE6` | `#0B0B0C` |
| Card | `#FFFFFF` | `#161618` |
| Ink card (screenshots sit in it) | `#151413` | `#212124` |
| Text / secondary | `#151413` / `#66625D` | `#F4F3F1` / `#A09D99` |
| Border | `#DDD8D0` | `#2E2E32` |
| Accent (dot, live states, small highlights) | `#D71921` | `#FF5A5F` |

- Primary buttons are pills filled with the text colour (black pill in light, chalk pill in
  dark), as in the app; red stays the 10% accent (the logo dot, "Beta" tags, focus ring).
- Big continuous (squircle-like) corners: about 36px on the sheet and large cards, 22px on
  small cards, pills fully round.
- Grain: a fixed, very light noise texture over everything, as in the Android app.
- Motion: gentle rise-and-fade reveals, the style switcher crossfade; no parallax-heavy effects.

## Page, top to bottom

1. **Top bar:** floating pill: logo, section links (Styles, Android, Install, FAQ), Discord,
   stars, Download (visitor's platform).
2. **Hero (on the sheet):** headline, one line of copy (five styles, lyrics, Mac, Windows,
   Linux and Android), the download button for the visitor's platform, small links to the other
   three with "Beta" tags, the downloads count and version. Below: the green Flow screenshot
   in an ink card, full width.
3. **Styles:** five tabs, Flow first (grey Flow shot), then Apple, Nothing, Vinyl, Cassette,
   each a real screenshot; keeps today's auto-advance until a tab is picked.
4. **Lyrics:** the orange Flow-with-lyrics screenshot beside short copy; the live kinetic
   lyrics demo stays in the spotlight.
5. **Spotlight** (Listen Together, Kinetic lyrics, Immersive, And more): kept, restyled.
6. **Android (Beta):** three phones (Home, Now Playing, Lyrics) from the real app, with a
   Light/Dark switch; APK download from the newest `android-v*` release, "Android 8 or newer",
   and a link to #android on Discord.
7. **Features grid:** kept, restyled.
8. **Built light:** copy no longer Mac-only.
9. **Install:** tabs Mac, Windows, Linux (Beta), Android (Beta); Linux shows the AppImage,
   the `.deb` and the Arch steps (as in the Linux release notes); Android shows APK steps
   ("allow installs from this source").
10. **Community, FAQ** (Linux and Android answers, five styles), **final call to action**,
    **footer**.

## Data

- `Platform` grows to `mac | windows | linux | android`. Visitors on Linux (not Android) get
  Linux first, Android phones get Android first, iPhones and iPads go to the install section.
- From the releases list: newest `linux-v*` (AppImage and `.deb`), newest `android-v*` (`.apk`).
- Downloads count also counts `.apk` files.
- Prerender structured data: features list (five styles, platforms) and operating systems.

## Screenshots

- Flow: the user's three 2000×1256 shots (green: hero, grey: Styles tab, orange: lyrics),
  WebP plus 1000px copies via the existing `npm run webp` step.
- Android: `adb exec-out screencap` from the Nothing phone (1224×2720), Signature Classic,
  light and dark, three screens each, status bar cropped. Until the phone is connected the
  section uses labelled placeholders that never ship.

## Done when

- Build passes; the page has been checked in the browser at desktop and phone widths, light
  and dark, with reduced motion, and the guide pages still render.
- The user has seen the page and said yes; then it is pushed to `main` (which deploys).

## Facts and calls (from the builder check)

- **Releases that exist:** `linux-v1.9.0` (pre-release: `dot-music_1.9.0_amd64.AppImage`,
  `dot-music_1.9.0_amd64.deb`), `android-v0.2.0` (pre-release: `dotmusic-android-0.2.0.apk`),
  `windows-v1.9.0`; the Mac `v1.9.0` full release follows. Match Linux by
  `/^linux-v\d/` + `.AppImage`/`.deb`, Android by `/^android-v\d/` + `.apk`. Linux install
  steps and Arch commands: `marketing/v1.9.0/release-notes-linux.md`. `install.sh` is Mac-only.
- **Flow shots:** the user's files (2000×1256 WebP) are copied into `public/shots` as
  `app-flow` (green), `app-flow-grey`, `app-flow-lyrics`, with 1000px copies. *(my call: names)*
- **If phone screenshots are not in hand by launch:** the Android section ships as the APK
  card and text, with no phones. Placeholders never ship. *(my call)*
- **Android Light/Dark switch:** a local switch on the section, starting in the visitor's
  system mode; two image sets. *(my call)*
- **Live demos and embeds stay dark** inside ink cards in both modes; `embed/` is untouched.
  *(my call)*
- **Hero button:** Linux visitors get the AppImage, Android phones the APK; iPhone/iPad (and
  any unknown device) get "Get dot(.)music" linking to `#install`. *(my call)*
- **Review before going live:** a local production build (`npm run build` + preview) shown in
  the browser pane; nothing is pushed until the user says yes. *(my call)*

## Left to the builder

Exact spacing, card sizes and type scale; wording within the site's existing plain voice;
which older desktop shots to keep where Flow doesn't replace them; reveal timings.
