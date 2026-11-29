# Kinetic lyrics: accent colour, fisheye style and genre moods v2 (plan, 2026-11-28)

Three changes to the Immersive → Kinetic view, based on user feedback ("the red doesn't suit every song", "too much movement, font not exciting", "make themes per genre") and two research passes (sources at the end).

Nothing here is built yet.

---

## 1. Accent colour from the album (size S)

**Today:** hero words, the underline bar, the dot rail and the typewriter cursor all use a fixed Nothing red (`--im-accent: #d71921`). On a green or blue cover it clashes, and on a red cover it disappears.

**Plan:** a pure function `accentFor(palette, mood)` in `src/lib/songMood.ts` (with unit tests) that picks the accent from the cover:

1. **Candidates:** the palette's colours. Score each by saturation × size, and prefer a hue at least 25° away from the dominant background colour.
2. **Contrast:** raise the candidate's lightness (to 0.55–0.80) until it reaches a WCAG contrast ratio of at least **4.5:1** against the background (`palette.base`). The accent therefore always stands out from the background, as asked.
3. **One-colour covers** (every candidate's hue is close to the background): keep that hue and separate by brightness, using a light tint of the same colour. It stays "from the album" and readable.
4. **Grey or black-and-white covers** (saturation < 0.15): use the mood's signature accent instead. These colours are chosen by us, not taken from any source:

   | Mood | Accent |
   |---|---|
   | Hip hop | Amber `#ffcf3f` |
   | Romantic | Rose `#ff8fa3` |
   | Rock | Red `#e63946` |
   | Pop | Pink `#ff5ccd` |
   | Electronic | Cyan `#3cf2ff` |
   | Indie | Sage `#b5d99c` |

5. **Output:** `--kl-accent` set on `.kl-root`. `KineticLyrics.css` uses `var(--kl-accent, var(--im-accent))` everywhere it uses red today.

**Tests:**
- contrast ≥ 4.5 for a sweep of palettes;
- a red cover gives a light red-pink accent, not the same dark red;
- a grey cover gives the mood accent;
- the result is deterministic.

---

## 2. Fisheye: a new "Lens" style, and no dot grid (size L)

### What the trend is
- "Fisheye lyrics" / "bubble text" is a current CapCut and Instagram Edits preset: one line in a heavy display font, puffed into a dome, so the middle letters swell and the ends squash.
- Its roots are Hype Williams' fisheye music videos.
- Editors build it with After Effects CC Lens, Bulge and Optics Compensation, or CapCut's Fisheye effect. Common extras: chromatic fringe, vignette, grain, Retro TV filter.
- The ingredients that matter: radial magnification that falls off smoothly; heavy, wide type; edge compression; optional fringe and vignette.

### Our original take: "Loupe column"
Lyric lines (the previous 3, the current one and the next 3) form a column that flows up through a fixed lens just above the centre, like text under a reading loupe. The active word is centred in the lens and fills from dim to lit as it is sung.

**Lens (proposed values, tune in the app):**
- Radius = 0.42 × min(viewport width, height); soft edge = 0.15 × radius.
- Magnification about 1.47× at the centre, falling smoothly to 1× at the rim.
- A mild 0.04 barrel distortion over the whole frame.
- Chromatic fringe up to 1.5 px, at the rim only.
- Vignette 0.25.

**Timing:**
- **Scroll:** the column follows the active line on a critically damped spring, so dense lyrics scroll faster on their own. Capped at 2.5 lines/s.
- **Word onset:** a small lens "breath" (+0.06, decaying over 160 ms), scaled down for fast rap so it never strobes.
- **Gaps over 2.5 s:** the lens relaxes and floats gently (±3% over 6 s).
- **Mood:** sets the font, accent and motion amount (section 3). Calm/Lively still applies.
- **Reduce Motion:** nearly flat lens, no breathing.

### How to build it
- **WebGL fragment shader** (the only option that bends letters for real and holds 60fps full-screen; WKWebView runs WebGL on Metal).
  - Text is drawn with Canvas2D into a texture atlas only when the line window changes. Each frame updates uniforms only: scroll, word progress, lens strength.
  - Fonts load with `document.fonts.load(...)` before drawing.
  - The atlas is drawn at the peak magnification, so text stays sharp. Pixel ratio is capped at 1.5× on 5K displays.
  - Handles `webglcontextlost`.
  - A visually hidden DOM copy of the current line keeps it readable to screen readers.
- **Ruled out:**
  - SVG `feDisplacementMap`: WebKit doesn't run SVG filters on the GPU, so animating one full-screen repaints every frame and drops frames.
  - CSS scale tricks: letters never curve, and scaled text goes soft.
- **Files:**
  - `src/lib/fisheye.ts`: pure maths (line layout, spring, lens strength from tempo), with tests.
  - `src/immersive/FisheyeLyrics.tsx`: canvas, shader, atlas.
  - The style picker gains **Lens** next to Edit and Typewriter.

### The dot grid
The dot field behind the Edit style is removed and replaced by the mood's texture layer (section 3).

**Open question:** do you want the dot grid replaced only in Edit, or also a fisheye lens over the Edit style's background? The plan assumes a separate Lens style.

---

## 3. Genre moods v2 (size M)

The research point that matters most: **moods must differ in more than font**. Timing, colour treatment, texture and layout separate genres more than the typeface does.

### Changes per mood

| Mood | Font (Latin) | Devanagari / Gurmukhi fallback | Colour treatment of the cover palette | Texture | Motion and layout |
|---|---|---|---|---|---|
| Hip hop | Anton (keep) | Teko / Anek Gurmukhi | Desaturated dark, one vivid accent | none | Hard cuts; big full-bleed single words (hero, side layouts) |
| Romantic | Playfair Display italic (keep) | Tiro Devanagari Hindi / Tiro Gurmukhi | Warm, low contrast, soft glow | soft grain | Slow fades only, centred whole lines (stack) |
| Rock | Archivo Black + outline on accent words | Khand / Braah One | Near black-and-white plus one colour | halftone / photocopy grain | Slam/punch, one small shake on accents |
| Pop | Outfit (keep; Poppins also possible) | Baloo 2 / Baloo Paaji 2 | Bright, saturated, clean | none | Spring/bouncy easing |
| Electronic | **Unbounded** (wide; replaces Space Grotesk) | Rajdhani / Anek Gurmukhi | Boosted saturation + bloom on the accent | glow | Precise cuts, stretch/skew |
| Indie / lo-fi | Courier Prime (keep) | Kalam / Mukta Mahee | Muted, warm | film grain + light vignette | Very calm, off-grid ladder |
| **Desi (new)** | Rozha One (Bollywood) / Baloo Paaji 2 (Punjabi) | same | From the cover; no forced gold | none | By tempo |
| **Sufi / devotional (new)** | Tiro Devanagari Hindi | Tiro Gurmukhi; Gulzar for Urdu | Warm candle tones, low contrast | soft grain | Near-static, centred, symmetric |

K-pop (Black Han Sans) and Latin (reuse Pop, warmer) are possible later.

### Detection additions
- **Desi:** bollywood, filmi, hindi, punjabi, bhangra. If the lyrics are mostly Devanagari or Gurmukhi and no tag matches, also Desi.
- **Sufi:** sufi, qawwali, devotional, bhajan, ghazal.
- The order of the keyword checks decides which wins when tags overlap (e.g. "punjabi hip hop" → Hip hop).

### Indic text rules (correctness)
Devanagari and Gurmukhi have no case, and wide letter-spacing breaks the headline bar (shirorekha) and can split conjuncts. Any word in an Indic script gets `text-transform: none; letter-spacing: 0`, whatever the mood.

### Texture layer
Replaces the dot grid. One static overlay per mood, never animated per frame:
- grain: a small SVG noise pattern;
- halftone: a radial-gradient dot pattern;
- glow: a text-shadow bloom on the accent only.

All are off under Reduce Transparency and Reduce Motion where relevant.

### Safety
- No flashing more than 3 times a second (WCAG 2.3.1). Electronic pulses and hip hop shake stay small.
- Contrast is checked by the accent function (section 1).
- Blackletter and graffiti fonts are not used for whole lines.

---

## Order of work and who does it

| # | Item | Size | Worker |
|---|---|---|---|
| 1 | Accent from album + tests | S | agy (one chunk), I review and test |
| 2 | Moods v2: fonts, Indic fallbacks and rules, colour treatment, texture layer replacing the dots, new Desi and Sufi moods, detection | M | agy in two chunks (logic / CSS), OpenCode review |
| 3 | Lens (fisheye) style: maths + tests, then the WebGL view | L | agy for the maths, then a careful second chunk for the shader; OpenCode review |

Each step finishes with `tsc`, `vitest` and `lint`, plus `cargo check` if Rust is touched (not expected). Nothing is committed until asked.

## Sources
- Fisheye trend and tools: tiktok.com/discover/how-to-make-fisheye-lyrics, tiktok.com/discover/fisheye-text-edit-tutorial, framer.com Fisheye FX and Fisheye Scroll components, tympanus.net/codrops (lens tutorial), helpx.adobe.com (After Effects distort effects), prideout.net/barrel-distortion, WebKit bugs 19118 and 266295 (SVG filter performance and gaps).
- Genre conventions: typeroom.eu/article/music-typography, klim.co.nz/blog/heavy-metal-typography, videobolt.net (rap lyric templates), trends.daisyui.com (acid graphics, lo-fi), eyeondesign.aiga.org (rave flyers), letterformarchive.org/news/indian-movie-posters, itsnicethat.com (K-pop design), w3.org WCAG 2.3.1 and the i18n issue on Indic letter-spacing.
- Several visual details (exact TikTok looks, some per-genre motion habits) could not be verified directly and are design judgement.
