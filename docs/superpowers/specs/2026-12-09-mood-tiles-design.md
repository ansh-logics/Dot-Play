# Mood tiles on Home: design

Status: approved 2026-12-09 and built (photos still to come). Code is on branch `feat/mood-tiles` (from `main`),
in the working copy at `/Users/anshbhatt/Developer/dot-music-mood-tiles`.

## What and why

A row of photo tiles on Home ("For you", "Gym", "Chill", "Focus", "Party"…), like
Spotify's browse tiles. A tile opens a ready-to-play list of songs for that mood.
Today Home only shows what YouTube Music's feed sends; there is no way to say
"I'm at the gym, play something".

## Goals

- Tiles with bundled photos at the top of Home, under Top Picks.
- A tile opens a mix of about 50 songs, playable at once.
- Works signed out and with no listening history.
- The mix leans towards the listener's taste when the app knows it.
- The mix changes a little every day, and stays the same within a day.

## Not in this change

- Genre tiles (Hindi, Punjabi, Rock…). YouTube Music has them; they can reuse this later.
- Learning from skips. Only plays and likes are used.
- Any server of our own. Everything runs in the app.

## Would count as a failure

- A mix that is ten songs by one artist in a row.
- A tile that spins for many seconds or opens empty.
- Photos loaded from the internet, or photos we may not ship.

## Where the songs come from (decided)

YouTube Music's own "Moods & moments" list (`FEmusic_moods_and_genres`). Tested
signed out on 2026-12-08: it returns 12 moods; each mood page holds shelves of
editor-made playlists (Workout: 7 shelves, about 150 playlists, picked for the
listener's region). Considered and dropped: searching for "gym playlist" (uneven
quality, random uploads) and building moods from Last.fm tags (noisy, and the
Last.fm key only exists in release builds).

## The algorithm ("mood mix")

A mood page is about 150 playlists, not a list of songs. The mix turns them into one
list in four steps. All of it runs in Rust; the scoring is a pure function with unit
tests.

**1. Gather.** Take the first 6 playlists of the mood page (YouTube Music puts the
most relevant ones for the region first) and fetch them at the same time. That gives
a pool of roughly 300 to 500 songs. The same song from two uploads is counted once,
using the existing `song_key` (title + main artist) from `recommendations.rs`.

**2. Score each song.** Three parts are added up:

- *Agreement.* A song that several editors put near the top of their playlists is a
  core song for the mood. This uses reciprocal rank fusion: for each playlist the
  song is in, add `1 / (60 + position)`. It is the standard way to merge ranked
  lists, needs no tuning, and rewards "in many lists" more than "first in one".
- *Taste.* The frontend sends a small taste profile built from listening history:
  each artist's share of recent plays (newer plays count more; half-life 30 days),
  plus liked songs. A song by an artist the listener plays gets a boost of up to
  about the size of one extra playlist appearance, so taste reorders the mood but
  cannot pull in songs that are not in it.
- *Freshness.* Songs played in the last 24 hours are pushed down. A small random
  nudge, seeded by mood + date, reshuffles near-ties so the mix differs each day.

With no history the taste part is zero and the mix is the editors' consensus,
rotated daily. That is the signed-out behaviour.

**3. Pick 50.** Take songs from the top, at most 3 per main artist.

**4. Order.** Best songs first, but an artist's songs are kept apart: two other songs
between them when possible, otherwise one. (Changed while building: Spotify's "spread
evenly" shuffle would have thrown away the best-first order, so the mix keeps the order
and only moves songs that would sit next to the same artist.)

### Other ways considered

- *Just open the first playlist.* Simplest, but not personal, never changes, and one
  editor's taste. Kept as the fallback when fewer than 2 playlists load.
- *Shuffle all pooled songs.* Varied, but ignores both quality signals (agreement
  and taste) and plays filler as often as the core songs.
- *Diversity re-ranking (MMR) on audio similarity.* The research standard, but it
  needs per-song audio features the app does not have. The per-artist cap and
  spreading give most of the benefit with data we do have.

Sources:
- Cormack, Clarke and Büttcher 2009, reciprocal rank fusion (k = 60):
  https://plg.uwaterloo.ca/~gvcormac/cormacksigir09-rrf.pdf
- Spotify Engineering, "How to shuffle songs?" (2014):
  https://engineering.atspotify.com/2014/02/how-to-shuffle-songs
- Spotify Engineering, "Humans + Machines" (2023; editors choose the pool, the
  algorithm orders it per listener):
  https://engineering.atspotify.com/2023/4/humans-machines-a-look-behind-spotifys-algotorial-playlists
- Result diversification survey (MMR and relatives): https://arxiv.org/pdf/2212.14464

## "For you"

Same scoring, different pool: the YouTube Music radios of the listener's 5
most-played recent songs (the app already fetches radios for autoplay). Songs
already played many times are pushed down so it is mostly new songs near their
taste. With no history the tile is hidden.

## What the listener sees

```
● Top Picks  (carousel, as today)

● Moods
┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐
│ photo  │ │ photo  │ │ photo  │ │ photo  │ │ photo  │ │ photo  │ │ photo  │ │ photo  │
│For you │ │ Gym    │ │ Chill  │ │ Focus  │ │ Party  │ │Romance │ │ Sad    │ │ Sleep  │
└────────┘ └────────┘ └────────┘ └────────┘ └────────┘ └────────┘ └────────┘ └────────┘

● (the feed's shelves, as today)
```

- One scrolling row of 8 tiles: For you, Gym (YouTube's "Workout"), Chill, Focus,
  Party, Romance, Sad, Sleep. *My call; easy to change.*
- A tile: photo filling the card, darkened towards the bottom, the name in the
  heading font bottom-left, glass rim and top highlight from `glass.css`, a slight
  lift and photo zoom on hover.
- Clicking a tile opens the existing playlist page with the mix: the first song's artwork as
  the cover (so the page keeps its artwork tint), title "Gym mix", "Made for you · 50 songs", Play and Shuffle as on any
  playlist. Under the songs, a shelf "More Gym playlists" with the source playlists
  from YouTube Music.
- While the mix loads (about 1 to 2 seconds the first time) the page shows the
  usual playlist loading state. The result is kept for the day, so reopening is
  instant.

## How it is built

- **Rust** `src-tauri/src/moods.rs` (new):
  - `get_mood_mix(mood, taste)`: looks up the mood's page, fetches the playlists,
    runs the scoring, returns a `PlaylistDetails` plus the source playlists.
  - `get_for_you_mix(seeds, taste)`.
  - `score_mix(pool, taste, seed) -> Vec<Track>`: pure, unit tested (agreement
    beats a single top spot; taste reorders; artist cap; no artist back to back;
    same seed gives the same list; empty taste works).
  - Mood page ids are found by name in the live moods list, with the ids seen on
    2026-12-08 hard-coded as a fallback.
- **Frontend**:
  - `src/lib/moods.ts`: the tile list, `buildTasteProfile(history, likes)` (pure,
    vitest), `getMoodMix()` with a per-day cache.
  - `src/components/MoodTiles.tsx` and `src/styles/mood-tiles.css`.
  - `HomeView.tsx` renders the row; `App.tsx` gets `openMood(id)`, which shows the
    mix through the existing playlist page (the same path local playlists use).
- **Photos**: 8 freely licensed photos (Unsplash or Pexels licence, which allows
  shipping in an app), cropped to about 640×400, saved as WebP at about 40 KB each
  in `src/assets/moods/`, with a `CREDITS.md` listing each source. The picks are
  shown for approval before anything is downloaded. Until then tiles use a
  gradient per mood so the feature works without them.
- **Checks**: `npx tsc -b`, `npx vitest run`, `npx oxlint src`, and `cargo test`
  for `moods.rs`. No app launch, no push, no release build.

## Left to the builder

Exact boost weights (start: taste up to 1/61, recent-play penalty 0.5×, jitter
±5%), tile sizes, and the wording of the empty and error states.
