# Listen Together — design

Date: 2026-12-08 · Status: draft for review

## Intent

A party room where up to 15 people listen to the same song at the same moment, each in their
own copy of dot(.)music. Nobody streams audio: every member already plays YouTube Music
through the app, so the room only carries small events (which song, where in it, playing or
paused, who changed it). Each app plays the song itself and keeps itself in step.

Why: listening with friends who aren't in the same room, the way a party or a shared car
ride works, without anyone screen-sharing or sending audio.

## Goals

- Up to 15 members per room, joined from an invite link.
- Everyone hears the same part of the same song, within about a third of a second.
- Pause lands on the exact same spot for everyone.
- The host controls playback and can grant control to members; every change shows who made it.
- The room survives the host's app crashing or Wi-Fi dropping.

## Non-goals (v1)

- Streaming or relaying audio.
- Voice or text chat.
- Opening the app from a clicked link (deep links). v1 joins by pasting the link into the app.
- Autoplay / radio when the room queue runs out: the room stops at the end of its queue.
- Short typed room codes. The link carries a long random room id.

## Anti-goals (a failure even if it works)

- Members drifting audibly apart and staying apart.
- One member's slow connection, buffering or ad pausing the song for everyone.
- Anyone without permission being able to change what the room hears.
- Touching a member's volume, or losing their own queue when they leave.

## Decisions made with Ansh

- **Control:** only the host controls playback, the queue and the song. The host can **grant
  control** to any member and take it back. A granted member can do everything the host can
  except grant/revoke control and remove members. Listeners' play/pause/seek/skip are locked
  while in the room, with a note that the host controls playback.
- **Every change is labelled** with who made it ("Riya skipped to *Song X*").
- **Removed members:** the invite link is the only key, so a removed member could rejoin with
  it. The host can **lock the room**: while locked, nobody new can join; members already in
  stay, and someone who briefly drops can still reconnect into their seat. Removing someone
  does not lock automatically; the panel suggests locking right after a removal. Unlocking
  opens the room to the link again. A kicked `memberId` is refused even when unlocked.
- **Host leaves or crashes:** a 30-second grace period. If the host reconnects in time, nothing
  changes. Otherwise the host role passes to the member who has held control the longest; if
  nobody holds control, to the member who joined earliest. Music keeps playing throughout.
- **Server:** a new Durable Object class in the existing Cloudflare relay (`relay/`), not a
  separate Go service. Chosen for zero hosting cost, rooms that run close to their members,
  and nothing extra to keep running.

## Approaches considered

| Approach | Trade-off | Outcome |
|---|---|---|
| **A. `Party` Durable Object in `relay/` (TypeScript)** | Free at this scale, edge-located, one instance per room gives ordering for free, reuses relay patterns. Not Go. | **Chosen** |
| B. Production Go server (Fly.io / VPS) | Ansh owns it in Go; but a second backend, a few $/month, one region (more delay for far friends), restarts drop every room. | Rejected |
| C. Peer-to-peer WebRTC, host app as hub | Still needs a signalling server, fails behind some NATs, handing over the host is very hard because the hub leaves. | Dropped |

## How it works

### 1. One shared timeline, not "follow the host"

The room's server holds the truth as a **timeline anchor**:

```
{ videoId, playing, position, at }   // `at` is server time in ms when `position` was true
```

Every app computes where the song *should* be:

```
expected = playing ? position + (serverNow - at) / 1000 : position
```

Because of this, nobody is "the reference player" — not even the host. If the host's own
player buffers, the host's app catches up like everyone else. A member's ad or slow load
never pauses the room.

This is Ansh's delay-compensation idea made exact:
- **Pause:** the anchor says "paused at 90.000 s". Everyone seeks to 90.000 and pauses. Delay
  doesn't matter.
- **Play / seek:** the anchor says "at 90.000 s as of server time T". A member whose message
  arrived 180 ms late computes 90.18 s. The measured delay replaces a fixed 1-second guess.

### 2. Clock sync (so everyone agrees on `serverNow`)

Each computer's clock is a little off, so `Date.now()` can't be compared across machines.
Each client estimates its offset from the server's clock, NTP-style:

1. Client sends `{ t: "ping", c: performance.now() }`.
2. Server replies `{ t: "pong", c, s: Date.now() }`.
3. On arrival at client time `r`: `rtt = r - c`, `offset = s - (c + rtt / 2)`.
4. Take 6 samples on join, keep the one with the smallest `rtt` (least noisy). Re-sample one
   ping every 30 s and keep the best of the last 6.
5. `serverNow = performance.now() + offset`.

Use `performance.now()` (a monotonic clock that never jumps when the OS adjusts time), not
`Date.now()`, on the client.

### 3. Song changes start in the near future

When a controller changes the song, the server sets the anchor `at` **1.5 s in the future**
at position 0 (or the chosen start). Every app loads the song immediately and starts it when
`serverNow` reaches `at`. Fast and slow connections begin together; anyone still loading
after that catches up through drift correction.

### 4. Drift correction

Every second, while in a room, each app compares `deck.position()` to `expected`:

- `|drift| < 0.3 s`: leave it.
- `|drift| ≥ 0.3 s`: seek to `expected` (plus a small lead for the seek itself — builder to
  tune).
- Not playing but should be (stuck after an ad, buffering) → play and seek.
- Playing but should be paused → pause and seek to `position`.

Don't correct more than once every 3 s, so a slow seek doesn't cause a loop. Smooth
correction by nudging playback speed (`deck.setRate`) is a later improvement only if the
YouTube player accepts fine rates like 1.05; the IFrame API usually only offers 0.25 steps.

### 5. Server (`relay/src/party.ts`, class `Party`)

Routed at `/party/<roomId>` (32 hex chars, random 128-bit, created by the host's app).
Same patterns as `Room` in `relay/src/index.ts`: hibernating WebSockets, attachments for
per-socket identity, `ping`/`pong` auto-response, frame size cap, rate limiting.

**State, saved to DO storage on every change** (hibernation drops memory):

```
members: { [memberId]: { name, role: "host" | "controller" | "listener",
                         joinedAt, controlSince?, online, awaySince? } }
queue:   [{ entryId, videoId, title, artist, thumb, duration }]   // max 200; played songs stay
current: number          // index into queue of the song playing; -1 before the first song
anchor:  { entryId, playing, position, at } | null
seq:     number          // bumps on every change
creatorHash: string      // set when the room is created (see Identity)
locked:  boolean         // host-only switch: no new members while true
```

**Identity:** each app keeps a random `memberId` and a random `secret` per room. The server
stores a hash of the secret on first join (as `Room` does with `hostHash`). Reconnecting with
the same pair reclaims the same seat and role; a different secret for a known id is refused.
A room is created by an explicit `join { …, create: true }`: only then does an unknown room
id come into existence, and its first member becomes host. A `join` to an id that doesn't
exist (or was deleted) gets `error { code: "noRoom" }`, so a leaked id can't be claimed
before its creator connects.

**Queue model:** the queue is the whole session's list: played songs stay in it, `current`
points at the song playing. `previous` moves `current` back one; `next` moves it forward.
Each queue entry has a unique `entryId`, so the same song queued twice is two entries. At the
end of the queue the anchor stays on the last song with `playing: false` at its end; the UI
shows "End of the queue" and adding a song lets a controller play on.

**Client → server**

| Message | Who may send | Effect |
|---|---|---|
| `join { memberId, secret, name }` | anyone (≤ 15 members) | welcome + broadcast `joined` |
| `ping { c }` | anyone | `pong` |
| `play { position, at }` / `pause { position }` / `seek { position, at }` | host, controllers | new anchor |
| `setTrack { track }` | host, controllers | anchor at 0, `at = now + 1.5 s` |
| `queueAdd / queueRemove / queueMove / next / previous` | host, controllers | queue + anchor |
| `ended { entryId }` | anyone | if `entryId` is still the current entry, advance the queue; repeats are ignored |
| `grant { memberId }` / `revoke { memberId }` / `kick { memberId }` | host only | role change / close socket |
| `lock` / `unlock` | host only | while locked, `join` from an unknown `memberId` gets `error { code: "locked" }`; members already in (and reconnecting with their secret) are unaffected |
| `leave` | anyone | removes the member now (no grace period). If it's the host, the host role passes on at once by the handover rule below. |

The server rejects actions from members without permission and clamps `at` so it is never
in the future (except its own 1.5 s song-change lead).

**Server → client**

- `welcome { you, members, anchor, queue, seq, serverTime }`
- `update { seq, by: memberId, kind, anchor?, queue?, members? }` — one message type for every
  change, carrying who made it so apps can show "Riya skipped to …".
- `pong { c, s }`
- `error { code }` (`full`, `notAllowed`, `badSecret`, `kicked`, `noRoom`, `locked`)

**Keepalive vs clock sync:** keepalive stays the plain-text `"ping"`/`"pong"` auto-response
(answered without waking the room), separate from the JSON `ping`/`pong` used for clock sync.

### 6. Host handover

- A socket closing without `leave` marks the member `online: false, awaySince: now`.
- For the host, the server sets an alarm 30 s ahead. If the host reconnects first, nothing
  changes. When the alarm fires and the host is still away: the new host is the online
  controller with the earliest `controlSince`, otherwise the online member with the earliest
  `joinedAt`. Broadcast an `update` of kind `hostChanged`.
- Away non-hosts are removed after 30 s too, freeing their seat.
- When nobody is left, delete the room's storage after 10 minutes (the room id is then dead).

### 7. The app side (frontend)

The room client lives in the frontend, next to the player, because sync needs
`deck.position()` and runs every second. New module `src/lib/listenTogether/`:

- `clockSync.ts` — offset estimation (pure, unit-tested).
- `timeline.ts` — `expected()` and the drift decision (pure, unit-tested).
- `partyClient.ts` — WebSocket, reconnect with backoff, message handling.
- `useListenTogether.ts` — hooks the room into `usePlayback`: room anchor drives the deck,
  local controls are routed to the room when the member may control, locked otherwise.

**In a room:**
- The room queue replaces the local queue in the UI; the local queue is kept aside untouched
  and restored on leaving.
- Crossfade, shuffle, repeat and the sleep timer are off for room playback.
- Volume and mute stay personal.
- A song a member can't play (YouTube error, `unplayable`) shows "Not available for you"; that
  member waits silently until the next song. The room is not affected.
- On leaving: playback pauses and the local queue comes back.
- **Every control path is gated, not just the main UI.** The tray popover and Phone Remote
  call the same `usePlayback` callbacks through `handleCommand` in `useTrayBridge.ts`, so the
  room lock goes at the `usePlayback` callback level: a listener's phone can't change the
  room either, and a controller's phone controls the room. The tray and phone show the room
  queue while in a room.
- **App restart or crash:** the saved playback session keeps the member's *local* queue,
  never the room's. The room id, `memberId` and `secret` are saved too; on the next launch
  the app offers "Rejoin <room>?" rather than rejoining silently. If the seat was freed, the
  member rejoins as a listener.

**UI (layout left to the builder, matching existing glass panels):** a Listen Together entry
in the player; a panel with Start room / Join (paste link), the invite link with copy, the
member list with role badges, and host-only Grant / Revoke / Remove per member; a one-line
activity note for the latest change; the locked-controls note for listeners.

**Invite link:** `https://dot-music-remote.anshbhatt140.workers.dev/party/<roomId>` — the same
deployed Worker as Phone Remote (`BUILT_IN_RELAY` in `src-tauri/src/remote.rs`, overridable
with `DOT_REMOTE_RELAY`). The frontend reads that address the same way. `/party/<id>` with
`Upgrade: websocket` goes to the `Party` object; without it, the Worker serves the small
landing page before the SPA fallback. `wrangler.jsonc` needs a `v2` migration adding `Party`.
Check the Tauri CSP `connect-src` allows `wss://` to that host. Deploying is Ansh's step
(`npm run deploy` in `relay/`). Opening it in a browser shows a small page
telling the person to paste it into dot(.)music → Listen Together → Join.

**Display name:** asked once when starting or joining a room, remembered locally.

### 8. Limits

15 members · 10 actions per member per second · 16 KB per frame · 200 songs in the queue ·
8 join attempts per network address per minute.

## Calls made by Claude (check these)

- No end-to-end encryption in v1: the server must read roles and the timeline to enforce
  permissions and to welcome late joiners. Traffic is still TLS. Song ids and display names
  are visible to the relay.
- Join by pasting the link (no deep links), long room id (no short codes).
- Room stops at the end of its queue (no autoplay).
- Anyone's `ended` advances the queue, so the room doesn't depend on the host's app.
- Queue keeps history; entries have unique ids; end of queue = last song paused.
- An explicit host `leave` hands over at once; rooms need an explicit create.
- Room lock is enforced at `usePlayback`, covering tray and Phone Remote.
- After an app restart, the app offers to rejoin; it never saves the room queue as local.
- Drift threshold 0.3 s, correction by seek, song changes start 1.5 s ahead.
- Leaving pauses playback and restores the member's own queue.

## Left to the builder

- Exact UI layout and copy, within the app's existing style.
- Reconnect backoff timings, seek lead tuning, the browser page for the invite link.
- Test plan: unit tests for clock sync, timeline and permission checks; an end-to-end script
  in `relay/test/` like the existing `e2e.mjs` with several fake members.

## New concepts for Ansh to learn

Beyond rooms, joining and broadcasting from the Go server:

1. **Durable Objects** — one single-threaded instance per room id, anywhere in the world. Like
   one goroutine owning a room's map, so no mutex is needed and messages are handled in order.
2. **WebSocket hibernation** — the room can sleep between messages without dropping sockets;
   memory is wiped, so state must live in DO storage and per-socket attachments.
3. **Server-authoritative timeline** — the server holds "position P at time T" and every
   client computes the present from it, instead of everyone copying one player.
4. **Clock offset estimation (NTP-style)** — measuring round-trip time and halving it to
   estimate how far your clock is from the server's.
5. **Monotonic vs wall-clock time** — `performance.now()` never jumps; `Date.now()` can.
6. **Drift correction with hysteresis** — ignore small errors, correct big ones, and don't
   correct too often, so fixes don't fight each other.
7. **Scheduled start** — starting an action slightly in the future so slow and fast
   clients begin together.
8. **Session reclaim with a secret** — reconnecting into the same seat with an id plus a
   hashed secret, and grace periods before treating a drop as a leave.
9. **Server-side permission checks and rate limiting** — never trusting the client to lock
   its own buttons.
10. **Idempotent events** — `ended { videoId }` only acts once, however many members send it.
