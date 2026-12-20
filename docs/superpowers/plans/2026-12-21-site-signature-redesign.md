# Website Redesign (Signature look) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the dot(.)music site in the Signature look with real screenshots and Mac, Windows, Linux (Beta) and Android (Beta) downloads.

**Architecture:** Same Vite + React site in `site/`. A new stylesheet `src/signature.css` (imported after `styles.css`) holds the tokens, the sheet, cards, grain and the restyled chrome; demos and screenshots sit in always-dark "ink" cards that reset the tokens, so `embed/` and the demo CSS stay untouched. Platform and release logic moves into a pure, tested module.

**Tech Stack:** React 19, motion, Vite 8, plain CSS, vitest (from the repo root), cwebp/dwebp, adb.

**Spec:** `docs/superpowers/specs/2026-12-21-site-signature-redesign-design.md`

## Global Constraints

- Never name "Signature" on the site or promise a redesign of the apps.
- Classic family only. Light: base `#0B0B0C`, sheet `#F0EDE6`, card `#FFFFFF`, ink card `#151413`, text `#151413`, text2 `#66625D`, border `#DDD8D0`, accent `#D71921`. Dark: base `#000000`, sheet `#0B0B0C`, card `#161618`, ink card `#212124`, text `#F4F3F1`, text2 `#A09D99`, border `#2E2E32`, accent `#FF5A5F`.
- Primary buttons: pill filled with the text colour; red only for the logo dot, Beta tags, focus ring and small accents.
- Corners: sheet and large cards ~36px, small cards 22px, pills round. Light grain over everything.
- Real screenshots only; WebP plus `-1000.webp`; below-the-fold images `loading="lazy"`.
- `npm run build` in `site/` passes (tsc, vite, prerender); guide pages still render.
- WCAG AA contrast in both modes; `prefers-reduced-motion` respected; snow kept.
- Worker workflow (user's CLAUDE.md): new files are written by Claude; edits to existing files are applied by agy from a genspec spec and checked with `cmp` against Claude's checked final file.
- Nothing is pushed to `main` until the user has seen the local preview and said yes.

## Review Focus

1. A visitor on Linux desktop Chrome/Firefox (UA has "Linux", no "Android") must get the AppImage, not the Mac `.dmg`.
2. GitHub API rate-limited (returns null): every download button still links somewhere useful (releases pages), and the page renders.
3. An Android phone visitor: the APK first; an iPhone/iPad visitor: "Get dot(.)music" to `#install`, never a `.dmg`.
4. Light mode: no white-on-chalk or black-on-black text anywhere in chrome (nav, FAQ, install, community, footer, spotlight tabs).
5. Narrow phones (360px): hero, styles tabs, the three phones and the install tabs fit without horizontal scroll.

Items 1–3 are pinned by tests in Task 1; 4–5 by the checks in Task 7.

---

### Task 1: Platforms and releases (pure, tested)

**Files:**
- Create: `site/src/lib/platforms.ts`, `site/src/lib/platforms.test.ts`
- Modify: `site/src/lib/github.ts` (use the new module; `RepoInfo` grows)

**Interfaces:**
- Produces:
  - `type Platform = "mac" | "windows" | "linux" | "android"`
  - `detectPlatform(ua: string, maxTouchPoints: number): Platform | null` (null = can't install here: iPhone, iPad, touch-Mac, unknown)
  - `interface Picked { macVersion, dmgUrl, dmgSizeMb, windowsVersion, exeUrl, exeSizeMb, linuxVersion, appImageUrl, debUrl, linuxSizeMb, androidVersion, apkUrl, apkSizeMb, downloads }` (all `string | number | null`)
  - `pickReleases(releases: Release[] | null): Picked`
  - In `github.ts`: `RepoInfo` = `{ stars } & Picked`; `downloadFor(info, platform)` handles all four, returning `{ url, label, version, meta, beta: boolean }`; `VISITOR_PLATFORM: Platform | null`; `visitorDownload(info)` returns `{ url: "#install", label: "Get dot(.)music" }` when null.
  - Fallback URLs when an asset is missing: `${REPO_URL}/releases` (Windows, Linux, Android), `RELEASES_URL` (Mac).

- [ ] **Step 1: Write the failing tests** (`platforms.test.ts`):
  - `detectPlatform` with a Linux Chrome UA → `"linux"`; Android Chrome UA → `"android"`; Windows → `"windows"`; Mac Safari with maxTouchPoints 0 → `"mac"`; Mac Safari with maxTouchPoints 5 → `null`; iPhone → `null`; `""` → `"mac"` (prerender default).
  - `pickReleases` with a list containing `v1.9.0` (dmg), `windows-v1.9.0` (`-setup.exe`), `linux-v1.9.0` (`.AppImage`, `.deb`), `android-v0.2.0` (`.apk`) and a draft: picks each newest; `downloads` sums only `.dmg|.exe|.AppImage|.deb|.apk` counts; `pickReleases(null)` → all fields null.
- [ ] **Step 2:** Run `npx vitest run --root site` from the repo root. Expected: FAIL (module missing).
- [ ] **Step 3:** Implement `platforms.ts`; move release picking out of `github.ts` and wire `RepoInfo`/`downloadFor`/`visitorDownload` (labels: "Download for Mac/Windows/Linux/Android"; meta: Mac "macOS 13+ · Apple silicon & Intel", Windows "Windows 10 or 11 · 64-bit", Linux "64-bit · AppImage or .deb", Android "Android 8 or newer"; `beta` true for linux and android). Bump the cache key to `dm-site-github-v5`.
- [ ] **Step 4:** `npx vitest run --root site` PASS; `cd site && npx tsc -b` passes (fix callers' types only where needed).
- [ ] **Step 5:** Commit `feat(site): four platforms and their releases`.

### Task 2: Signature tokens, sheet, grain and chrome

**Files:**
- Create: `site/src/signature.css`
- Modify: `site/src/main.tsx` (import `./signature.css` after `./styles.css`), `site/src/App.tsx` (wrap `<main>` content in `<div className="sheet">`)

**Interfaces:**
- Produces CSS classes: `.sheet`, `.card`, `.ink` (resets `--ink/--dim/--faint/--line` to dark values and paints `--ink-card`), `.beta-tag`, `.btn-primary` (text-colour pill), `.grain` (fixed overlay via `body::after`). Tokens: `--base --sheet --card --ink-card --ink --dim --faint --line --accent --r-lg: 36px --r-md: 22px`.
- Overrides (light and dark via `@media (prefers-color-scheme: light)`): body, nav (floating pill), `.btn-red`→ primary pill, `.btn-ghost`, `.kicker`, titles, `.platform-switch`, `.mood-tabs`, `.spotlight-tabs/.spotlight-arrow/.spotlight-dots`, `.screen` (ink card, `--r-md`), `.stat`, `.step`, `.command`, `.quick-install`, `.faq-item`, `.community-card`, `.upi-*`, the feature grid cards (as `.ink`), `.final`, `.footer`, `.guide*`. `color-scheme: light dark`.

- [ ] **Step 1:** Write `signature.css`; add the import and the `.sheet` wrapper.
- [ ] **Step 2:** `cd site && npm run build` passes.
- [ ] **Step 3:** Preview (`npx vite preview`) in the browser pane at 1440 and 390 wide, light and dark: chrome readable, demos still dark and intact.
- [ ] **Step 4:** Commit `feat(site): new look: sheet, cards, grain, light and dark`.

### Task 3: Top bar and hero

**Files:** Modify `site/src/sections/Nav.tsx`, `site/src/sections/Hero.tsx`, `site/src/sections/Rest.tsx` (FinalCta); CSS in `signature.css`.

**Interfaces:** Consumes `downloadFor`, `visitorDownload`, `VISITOR_PLATFORM`, `Platform` (Task 1).

- [ ] **Step 1:** Nav links: Styles `#styles`, Android `#android`, Install `#install`, FAQ `#faq`. Download button = `visitorDownload(info)`.
- [ ] **Step 2:** Hero: kicker "A YouTube Music player for every screen"; headline unchanged; sub: five player styles, word-by-word lyrics, Listen Together, on Mac, Windows, Linux and Android, free and open source. Main button = visitor download; under it the other three platforms as small links, Linux/Android with `.beta-tag`. Replace `<HeroDemo />` with the green Flow shot (`app-flow`, eager, `fetchpriority="high"`) in an `.ink` card.
- [ ] **Step 3:** FinalCta uses the primary pill.
- [ ] **Step 4:** Build passes; preview desktop + 360px.
- [ ] **Step 5:** Commit `feat(site): hero with the Flow player and every platform`.

### Task 4: Styles with Flow, and a lyrics section

**Files:** Modify `site/src/sections/Showcase.tsx`.

- [ ] **Step 1:** `MOODS` gets Flow first: note "Your queue as a fan of album cards, with a glass bar." Shot `app-flow-grey`. Title "Five moods. One player."
- [ ] **Step 2:** New `Lyrics()` section after `Moods` (id `lyrics`): the `app-flow-lyrics` shot in an `.ink` card beside copy (lyrics beside the cards, word by word, translate, timing nudge).
- [ ] **Step 3:** Build + preview. Commit `feat(site): Flow in the styles, a lyrics section`.

### Task 5: Android (Beta) section

**Files:**
- Create: `site/src/sections/Android.tsx`; shots `site/public/shots/android-{home,player,lyrics}-{light,dark}.webp` (Task 6)
- Modify: `site/src/App.tsx` (render `<Android info={info} />` after `<Showcase />`)

**Interfaces:** Consumes `downloadFor(info, "android")`, `DISCORD_URL`.
- `ANDROID_SHOTS_READY` constant in `Android.tsx`: when false, the phones are not rendered (APK card and text only).

- [ ] **Step 1:** Section `#android`: kicker "Android · Beta", title, copy; Light/Dark switch (starts from `matchMedia("(prefers-color-scheme: light)")`, client-only so prerender renders light); three phones (rounded frames, 1224×2720 aspect, lazy); APK button, "Android 8 or newer", link to #android on Discord.
- [ ] **Step 2:** Build + preview with `ANDROID_SHOTS_READY = false` (text-only layout looks finished).
- [ ] **Step 3:** Commit `feat(site): Android beta section`.

### Task 6: Phone screenshots

Needs the Nothing phone over USB (serial `003036633000318`), app on Signature Classic.

- [ ] **Step 1:** For light and dark: `adb exec-out screencap -p` of Home, Now Playing and Lyrics; crop the status bar; `cwebp -q 80 -resize 600 0`. Restore the phone's own dark-mode setting afterwards.
- [ ] **Step 2:** Set `ANDROID_SHOTS_READY = true`; build + preview.
- [ ] **Step 3:** Commit `feat(site): real Android screenshots`.

### Task 7: Install, FAQ, copy, structured data; final checks

**Files:** Modify `site/src/sections/Rest.tsx`, `site/src/prerender.tsx`, `site/src/pages/GuidePage.tsx`.

- [ ] **Step 1:** Install tabs: Mac, Windows, Linux (Beta), Android (Beta). Linux steps from `marketing/v1.9.0/release-notes-linux.md` (AppImage chmod, `.deb` apt, Arch commands in `CopyCommand`s, using `info.linuxVersion` file names). Android steps: download the APK, allow installs from your browser, open it.
- [ ] **Step 2:** FAQ: "Which devices…" now lists all four; Linux answer (beta, AppImage/.deb/Arch); new Android answer (beta, APK, Android 8+); five styles in "What is dot(.)music?". BuiltLight title no longer Mac-only.
- [ ] **Step 3:** prerender `FEATURES`: "Five player styles: Flow, Apple, Nothing, Vinyl and Cassette"; operating systems list includes Linux and Android. GuidePage nav: Styles, Android, Install, FAQ.
- [ ] **Step 4:** Final checks: `npx vitest run --root site`; `cd site && npm run build`; browser pane at 1440, 768, 390 and 360 wide, light and dark, reduced motion; open one guide page; check Review Focus 4–5 by eye and `document.documentElement.scrollWidth <= innerWidth`.
- [ ] **Step 5:** Commit `feat(site): install and FAQ for every platform`. Show the user; push only after their yes.
