# Listen Together Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.
>
> **In this repo:** Ansh's global workflow applies. Claude writes per-task specs and reviews; agy / OpenCode make the edits; Claude runs every check (Propose, Probe, Compose in `~/.claude/CLAUDE.md`).

**Goal:** A party room of up to 15 dot(.)music users who hear the same song at the same moment, with host control, grantable control, a room lock and host handover.

**Architecture:** A new `Party` Durable Object in the existing Cloudflare relay holds a shared timeline anchor `{ entryId, playing, position, at }` in server time. The room's rules live in a pure reducer (`roomLogic.ts`) that both the Worker and vitest import. Each app estimates its clock offset to the server, computes where the song should be, and seeks when it drifts by 0.3 s or more. `usePlayback` gets a room mode, and one wrapper routes or locks every control path: the UI, the tray and Phone Remote.

**Tech Stack:** Cloudflare Workers + Durable Objects (hibernating WebSockets, SQLite storage), TypeScript, React 19, Tauri 2, vitest.

**Spec:** `docs/superpowers/specs/2026-12-08-listen-together-design.md`

## Global Constraints

- Max 15 members per room (online and away seats both count).
- 10 actions per member per second · 16 KB per frame · 200 songs in the queue · 8 join attempts per network address per minute.
- Room id: 32 lowercase hex characters (128-bit random). Member id: 16–64 hex. Secret: 64 hex characters (32 random bytes). The server stores only the SHA-256 of the secret.
- Grace period for a dropped member (host or not): 30 000 ms. Empty room deleted 10 minutes after the last member goes.
- Song change: anchor `at = now + 1500` ms, position 0.
- Drift: ignore below 0.3 s; otherwise seek; no more than one correction every 3000 ms.
- Clock sync: 6 samples on every (re)connect, keep the lowest RTT; one more sample every 30 s, best of the last 6.
- Server clamps a client-sent `at` into `[now - 5000, now]`, and every position into `[0, duration]` (duration 0 = unknown, so it only clamps at ≥ 0).
- Display name: trimmed, 1–32 characters, else refused (`badName`).
- Keepalive stays the plain-text `"ping"` → `"pong"` auto-response; clock sync uses JSON `{ t: "ping" }`.
- Relay address: `https://dot-music-remote.anshbhatt140.workers.dev`, overridable by `VITE_DOT_RELAY` at build time.
- Volume and mute are never touched by the room. Crossfade, shuffle, repeat and the sleep timer are off in room playback.
- Never persist the room queue as the local session.
- No Co-Authored-By lines in commits.

## Review Focus

1. **A laptop sleeps for minutes, then wakes.** The socket is dead and the clock offset is stale. Expect: reconnect, a fresh 6-sample sync, then a jump to the expected position. If the seat expired, rejoin as a new member, or get `locked`. Test: Task 6 `resamples on every reconnect`.
2. **Bad positions from a controller** (negative, NaN, past the song's end). Expect: clamped, never stored as NaN. Test: Task 3 `clamps seek positions`.
3. **`next` or `ended` at the end of the queue.** Expect: the anchor stays on the last song, paused at its end; no error, no crash; adding a song lets a controller play on. Test: Task 3 `end of queue is stable`.
4. **Two controllers act in the same millisecond.** Expect: both applied in arrival order, `seq` goes up by one each time, each update names its sender. Test: Task 3 `orders simultaneous actions`.
5. **Rejoining after the seat expired into a locked room.** Expect: `locked`. The app's rejoin prompt says the room is locked and doesn't loop. Tests: Task 2 `expired member cannot rejoin a locked room`; Task 9 checklist.

---

## File map

| File | Responsibility |
|---|---|
| `src/lib/listenTogether/protocol.ts` | Message and state types, limits, error codes (shared by app and relay) |
| `src/lib/listenTogether/timeline.ts` | `expectedPosition`, `driftAction` (pure) |
| `src/lib/listenTogether/clockSync.ts` | Offset estimation (pure) |
| `src/lib/listenTogether/roomLogic.ts` | The room's rules as a reducer (pure, imported by the relay) |
| `relay/src/party.ts` | `Party` Durable Object: sockets, storage, alarm, hashing, rate limits |
| `relay/src/index.ts` | Route `/party/<id>`; landing page |
| `relay/wrangler.jsonc` | `PARTY` binding, `v2` migration |
| `relay/test/party-e2e.mjs` | Multi-member end-to-end test against `wrangler dev` |
| `src/lib/listenTogether/partyClient.ts` | WebSocket client: join, reconnect, clock sync, keepalive |
| `src/lib/listenTogether/identity.ts` | Ids, secrets, saved name and last room (localStorage) |
| `src/lib/usePlayback.ts` | Room mode: `loadRoomTrack`, `getActiveDeck`, ended hook, frozen persistence |
| `src/lib/listenTogether/useListenTogether.ts` | Room state hook + one-second sync loop |
| `src/lib/listenTogether/roomControls.ts` | Routes or locks every control (pure mapping + wrapper) |
| `src/components/listenTogether/*` | Panel, member list, rejoin prompt, locked note, activity line |
| `src-tauri/tauri.conf.json` | CSP `connect-src` adds the relay's `wss://` |

---

### Task 1: Shared protocol, timeline and clock sync

**Files:**
- Create: `src/lib/listenTogether/protocol.ts`, `timeline.ts`, `clockSync.ts`
- Test: `src/lib/listenTogether/timeline.test.ts`, `clockSync.test.ts`

**Interfaces — Produces:**
```ts
// protocol.ts (no DOM or Worker types: it must compile under both tsconfigs)
export const LIMITS = { members: 15, actionsPerSecond: 10, frameBytes: 16_384, queue: 200,
  joinsPerMinute: 8, graceMs: 30_000, emptyRoomMs: 600_000, songChangeLeadMs: 1_500,
  pastAtMs: 5_000, nameMax: 32 } as const;
export type Role = "host" | "controller" | "listener";
export interface Track { videoId: string; title: string; artist: string; thumb: string; duration: number }
export interface QueueEntry extends Track { entryId: string }
export interface Anchor { entryId: string; playing: boolean; position: number; at: number }
export interface Member { id: string; name: string; role: Role; joinedAt: number; controlSince?: number; online: boolean; awaySince?: number }
export interface RoomState { members: Record<string, Member>; secretHashes: Record<string, string>;
  queue: QueueEntry[]; current: number; anchor: Anchor | null; seq: number; locked: boolean;
  kicked: string[]; emptySince?: number }
export type ClientFrame =
  | { t: "join"; memberId: string; secret: string; name: string; create?: boolean }
  | { t: "ping"; c: number }
  | { t: "play"; position: number; at: number } | { t: "pause"; position: number }
  | { t: "seek"; position: number; at: number } | { t: "setTrack"; track: Track }
  | { t: "queueAdd"; tracks: Track[] } | { t: "queueRemove"; entryId: string }
  | { t: "queueMove"; entryId: string; toIndex: number } | { t: "next" } | { t: "previous" }
  | { t: "playEntry"; entryId: string }
  | { t: "ended"; entryId: string }
  | { t: "grant" | "revoke" | "kick"; memberId: string } | { t: "lock" } | { t: "unlock" } | { t: "leave" };
export type UpdateKind = Exclude<ClientFrame["t"], "ping" | "join"> | "joined" | "left" | "hostChanged" | "away" | "back";
export type PublicState = Omit<RoomState, "secretHashes" | "kicked" | "emptySince">;
export type ServerFrame =
  | { t: "welcome"; you: string; state: PublicState; serverTime: number }
  | { t: "update"; seq: number; by: string | null; kind: UpdateKind; state: PublicState }
  | { t: "pong"; c: number; s: number }
  | { t: "error"; code: ErrorCode };
export type ErrorCode = "full" | "notAllowed" | "badSecret" | "kicked" | "noRoom" | "locked" | "badName" | "badFrame";
export function publicState(state: RoomState): PublicState;
```
`update` carries the whole public state (it's small: ≤15 members, ≤200 songs). That keeps clients simple, so no diffing is needed.

```ts
// timeline.ts
export const DRIFT_THRESHOLD_S = 0.3, MIN_CORRECTION_GAP_MS = 3000, SEEK_LEAD_S = 0.05;
export function expectedPosition(anchor: Anchor, serverNow: number): number;
export type DriftAction = "none" | "seek" | "play" | "pause";
export function driftAction(input: { deckPosition: number; deckPlaying: boolean; anchor: Anchor;
  serverNow: number; lastCorrectionAt: number; now: number }): DriftAction;
// clockSync.ts
export interface Sample { rtt: number; offset: number }
export function sampleFrom(sentAt: number, serverTime: number, receivedAt: number): Sample;
export function bestOffset(samples: Sample[]): number | null; // lowest rtt; null when empty
```

- [ ] **Step 1: Write the failing tests**
  - `expectedPosition({playing:true, position:90, at:1000}, 1180)` → `90.18`. Paused → `90` at any `serverNow`. Before `at` (a scheduled start), playing → clamps to `position`, never less.
  - `driftAction`: drift 0.2 → `"none"`. Drift 0.5 → `"seek"`. Drift 0.5 but `now - lastCorrectionAt = 1000` → `"none"`. Anchor playing and deck paused → `"play"`. Anchor paused and deck playing → `"pause"`. Anchor playing with `serverNow < at` (scheduled start) and deck paused → `"none"`.
  - `sampleFrom(100, 5150, 200)` → `{ rtt: 100, offset: 5000 }`. `bestOffset` picks the lowest-RTT sample's offset; `[]` → `null`.
- [ ] **Step 2:** `npx vitest run src/lib/listenTogether` → FAIL (modules missing).
- [ ] **Step 3:** Implement the three files to the signatures above.
- [ ] **Step 4:** `npx vitest run src/lib/listenTogether` → PASS.
- [ ] **Step 5:** Commit `feat(listen-together): protocol, timeline and clock sync`.

### Task 2: Room logic — joining, identity, lock, kick

**Files:**
- Create: `src/lib/listenTogether/roomLogic.ts`
- Test: `src/lib/listenTogether/roomLogic.test.ts`

**Interfaces — Produces:**
```ts
export interface Result { state: RoomState; reply?: ServerFrame; broadcast?: ServerFrame; close?: { memberId: string; code: ErrorCode }; deleteRoom?: boolean }
export function emptyRoom(): RoomState;
export function join(state: RoomState | null, f: Extract<ClientFrame,{t:"join"}>, secretHash: string, now: number): Result;
```
The DO hashes the secret and passes it in, so the reducer stays synchronous. A `null` state means the room doesn't exist.

Rules, in order:
1. A `null` state without `create` → `error noRoom`. A `null` state with `create` → new room, joiner is `host`.
2. A bad name → `badName`.
3. The id is in `kicked` → `kicked`.
4. A known id with a different hash → `badSecret`.
5. A known id with the same hash → reclaim the seat (`online:true`, clear `awaySince`), keep the role, reply `welcome`, broadcast kind `back`.
6. An unknown id: refused with `locked` if the room is locked; otherwise refused with `full` if there are 15 members; otherwise added as `listener`.

- [ ] **Step 1: Failing tests:**
  - `join without create to missing room → noRoom`
  - `create makes host`
  - `second member is listener and broadcast joined`
  - `16th member → full`
  - `wrong secret → badSecret`
  - `reconnect keeps role`
  - `locked room refuses new id but admits returning id`
  - `kicked id refused even when unlocked`
  - `expired member cannot rejoin a locked room`: the member was removed by expiry, so their id is unknown → `locked`
  - `name "   " → badName`, and a 40-character name → `badName`
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement `emptyRoom` and `join`.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit `feat(listen-together): room joining rules`.

### Task 3: Room logic — playback, queue, permissions

**Files:** Modify `roomLogic.ts`, `roomLogic.test.ts`.

**Interfaces — Produces:**
```ts
export function act(state: RoomState, memberId: string, f: ClientFrame, now: number, newEntryId: () => string): Result;
```
- **Permissions.** `play pause seek setTrack queueAdd queueRemove queueMove next previous playEntry` need `host`/`controller`. `grant revoke kick lock unlock` need `host`. `ended` and `leave` are open to anyone. A frame without permission → reply `error notAllowed`, state unchanged.
- **Every accepted change** does `seq + 1` and broadcasts `update { by: memberId, kind: f.t }`.
- `setTrack` inserts the track right after `current`, makes it current, and anchors at `{ position: 0, at: now + 1500, playing: true }`.
- `next`, `previous`, `playEntry` and an accepted `ended` set a new anchor the same way.
- `ended` only acts when `entryId === anchor.entryId`; otherwise it's a silent no-op with no `seq` bump.
- At the end of the queue: the anchor becomes `{ playing: false, position: duration }`.
- `queueAdd` beyond 200 entries → keep the first 200.
- `grant` sets `controller` and `controlSince = now`; `revoke` sets `listener`. Neither can target the host.
- `kick` adds the id to `kicked`, deletes the member, and returns `close`.
- `leave` deletes the member. If it was the host, apply `chooseNextHost` (Task 4) right away. If it was the last member, set `emptySince = now`.

- [ ] **Step 1: Failing tests:**
  - `listener play → notAllowed`
  - `controller can seek, cannot grant`
  - `clamps seek positions` (−5 → 0, NaN → refused `badFrame`, 999 with duration 200 → 200)
  - `client at is clamped into [now-5000, now]`
  - `setTrack starts 1.5 s ahead`
  - `ended for old entry is ignored`, and two `ended` for the current entry advance only once
  - `end of queue is stable`: `next` at the last song leaves it paused at its duration; then `queueAdd` and `next` play the new song
  - `same song queued twice has two entryIds`
  - `orders simultaneous actions`: two seeks with the same `now` give `seq` n+1, n+2, the last one wins, and each update has the right `by`
  - `queue capped at 200`
  - `kick closes and blocks`
  - `host leave hands over at once`
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement `act`.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit `feat(listen-together): playback and queue rules`.

### Task 4: Room logic — away, handover, expiry

**Files:** Modify `roomLogic.ts`, `roomLogic.test.ts`.

**Interfaces — Produces:**
```ts
export function disconnected(state: RoomState, memberId: string, now: number): Result; // online:false, awaySince:now, broadcast "away"
export function chooseNextHost(state: RoomState, leavingId: string): string | null;
export function expire(state: RoomState, now: number): Result;   // removes members away ≥ 30 000 ms; hands over host; deleteRoom when empty ≥ 600 000 ms
export function nextWakeAt(state: RoomState): number | null;     // earliest awaySince+grace or emptySince+emptyRoomMs
```
`chooseNextHost` picks the online controller with the earliest `controlSince`; failing that, the online member with the earliest `joinedAt`; failing that, `null`. On a handover the new host's role becomes `host`, and the broadcast kind is `hostChanged` with `by: null`.

- [ ] **Step 1: Failing tests:**
  - `host away 29 s keeps host`
  - `host away 30 s → longest controller becomes host`
  - `no controllers → earliest joiner`
  - `away listener removed after 30 s`
  - `empty room deleted after 10 min`
  - `nextWakeAt picks the earliest timer`
  - `host returning at 29 s keeps the role and nothing is broadcast as hostChanged`
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit `feat(listen-together): host handover and expiry`.

### Task 5: `Party` Durable Object and routing

**Files:**
- Create: `relay/src/party.ts`, `relay/test/party-e2e.mjs`
- Modify: `relay/src/index.ts` (route + export), `relay/wrangler.jsonc`, `relay/package.json` (script `test:party`)

**Interfaces — Consumes:** Tasks 1–4 via `import … from "../../src/lib/listenTogether/roomLogic"` (the e2e test already imports from `src/`, so this follows existing practice).

What it does:
- **Routing.** `fetch` in `index.ts` matches `^/party/([a-f0-9]{32})$`. A WebSocket upgrade goes to `env.PARTY.get(env.PARTY.idFromName(id))`; otherwise it returns an inline HTML landing page saying "Open dot(.)music → Listen Together → Join, and paste this link."
- **Accepting sockets.** `Party` accepts the socket untagged until `join`, then tags it `m:<memberId>` and stores the attachment `{ memberId, address }`.
- **State.** It's stored at storage key `"room"` after every changed `Result`. A missing key means a `null` state.
- **Message handling.** `webSocketMessage` drops non-string frames and frames over 16 KB, and answers JSON `ping` directly. It rate-limits per member (10 per second), then calls `join` or `act`. It sends `reply` to the sender and `broadcast` to all members' sockets, closes `close.memberId`'s socket with code 4001, and then calls `ctx.storage.setAlarm(nextWakeAt)` (or `deleteAlarm` when there's nothing to wait for).
- **Join attempts** are limited to 8 per `CF-Connecting-IP` per minute, in memory.
- **`webSocketClose`/`webSocketError`** call `disconnected` unless that member's socket was already replaced or they sent `leave`.
- **`alarm`** calls `expire`; when it returns `deleteRoom`, it runs `ctx.storage.deleteAll()`.
- **Keepalive.** `setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping","pong"))`, as in `Room`.
- **`wrangler.jsonc`.** Add a binding `{ "name": "PARTY", "class_name": "Party" }` and a migration `{ "tag": "v2", "new_sqlite_classes": ["Party"] }`.

- [ ] **Step 1:** Write `relay/test/party-e2e.mjs` in the style of `test/e2e.mjs`, with checks for:
  - create, then two joins: all three get `welcome`/`update joined`
  - a listener `play` → `notAllowed`
  - a host `setTrack` → all three see the same anchor with `at` about 1.5 s ahead
  - JSON ping → `pong` with a numeric `s`
  - `grant` then a controller `seek` → everyone gets `by` = the controller
  - `lock` → a fresh id gets `locked`
  - `kick` → that socket closes with 4001
  - the host socket drops → after 30 s (env `GRACE_TEST=1` is not allowed; use the real 30 s with a 35 s wait) the update `hostChanged` names the controller
- [ ] **Step 2:** `cd relay && npx tsc --noEmit` → errors (Party missing).
- [ ] **Step 3:** Implement `party.ts`, the routing and the config.
- [ ] **Step 4:** `cd relay && npx tsc --noEmit` → clean. Run `npx wrangler dev --port 8787` (background, via a `.claude/launch.json` entry `relay`), then `npm run test:party` → every line `ok`.
- [ ] **Step 5:** Commit `feat(relay): Party room for Listen Together`.

### Task 6: Party client, identity, relay address, CSP

**Files:**
- Create: `src/lib/listenTogether/partyClient.ts`, `identity.ts`
- Test: `src/lib/listenTogether/partyClient.test.ts` (a fake WebSocket class injected through the constructor)
- Modify: `src-tauri/tauri.conf.json` `connect-src`: append `wss://dot-music-remote.anshbhatt140.workers.dev`

**Interfaces — Produces:**
```ts
// identity.ts
export function newRoomId(): string; export function newMemberId(): string; export function newSecret(): string;
export function relayHttpBase(): string;          // VITE_DOT_RELAY ?? built-in
export function inviteLink(roomId: string): string; export function parseInvite(text: string): string | null; // accepts link or bare id
export interface SavedRoom { roomId: string; memberId: string; secret: string; leftAt?: number }
export function loadName(): string | null; export function saveName(name: string): void;
export function loadSavedRoom(): SavedRoom | null; export function saveRoom(r: SavedRoom | null): void;
// partyClient.ts
export type PartyStatus = "connecting" | "syncing" | "live" | "reconnecting" | "closed";
export class PartyClient {
  constructor(opts: { roomId: string; memberId: string; secret: string; name: string; create: boolean;
    socketFactory?: (url: string) => WebSocket; now?: () => number });
  connect(): void; send(frame: Exclude<ClientFrame, { t: "join" | "ping" }>): void; leave(): void;
  serverNow(): number | null;   // performance.now() + offset; null until the first sync completes
  onState(cb: (s: PublicState, kind: UpdateKind | "welcome", by: string | null) => void): () => void;
  onStatus(cb: (s: PartyStatus) => void): () => void;
  onError(cb: (code: ErrorCode) => void): () => void;
}
```
- **Connecting.** On open it sends `join`, then 6 JSON pings 100 ms apart. The status becomes `live` once all 6 pongs are back.
- **Keepalive and sync.** A text `"ping"` goes out every 20 s; one sync ping every 30 s, keeping the best of the last 6.
- **Reconnecting.** On an unexpected close, it reconnects with backoff 1 s, 2 s, 4 s, 8 s, then 15 s capped. Each reconnect clears the samples.
- **Terminal errors.** `badSecret`, `kicked`, `noRoom`, `locked` and `full` stop reconnecting.

- [ ] **Step 1: Failing tests:**
  - `sends join then 6 pings`
  - `live after 6 pongs and serverNow uses lowest-RTT offset`
  - `resamples on every reconnect` (samples cleared, status `syncing` again)
  - `backoff 1,2,4,8,15,15`
  - `terminal error stops reconnecting`
  - `parseInvite accepts link and bare id, rejects junk`
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `npx vitest run src/lib/listenTogether` → PASS.
- [ ] **Step 5:** Commit `feat(listen-together): party client`.

### Task 7: `usePlayback` room mode

**Files:** Modify `src/lib/usePlayback.ts`.

**Interfaces — Produces** (new option, plus new members in the returned object):
```ts
// PlaybackOptions
room?: { active: boolean; onTrackEnded: () => void; onUnplayable: () => void };
// returned
getActiveDeck(): PlaybackDeck | null;
loadRoomTrack(track: SearchResult, startSeconds: number, autoplay: boolean): void; // sets currentTrack; doesn't touch upcoming
```
While `room.active` is true:
- No crossfade starts. A running crossfade is cancelled when the room becomes active.
- `handleTrackCompleted` calls `room.onTrackEnded()` and returns.
- A player error with `unplayable` calls `room.onUnplayable()` instead of skipping.
- `commitSession`/`persistCurrentPosition` stop writing to storage, so the saved session stays the local one.
- Shuffle, repeat, autoplay and the sleep timer are ignored.

When `active` goes from true to false, the in-memory session is restored from the snapshot taken when it went from false to true, and playback pauses.

- [ ] **Step 1:** There is no hook test harness, so the checks are type-level and manual. Run `npx tsc -b` → clean before the change (the baseline).
- [ ] **Step 2:** Implement, touching only the places named above.
- [ ] **Step 3:** `npx tsc -b && npx vitest run` → clean, and all existing tests pass. That proves the local behaviour is unchanged when `room` is undefined.
- [ ] **Step 4:** Commit `feat(listen-together): room mode in playback`.

### Task 8: Room hook, sync loop and control routing

**Files:**
- Create: `src/lib/listenTogether/useListenTogether.ts`, `roomControls.ts`
- Test: `src/lib/listenTogether/roomControls.test.ts`
- Modify: `src/App.tsx` (wrap `playback` and pass the wrapped object to the UI and to `useTrayBridge`)

**Interfaces — Produces:**
```ts
// roomControls.ts
export type ControlIntent = { kind: "togglePlayPause" } | { kind: "seek"; seconds: number } | { kind: "next" } | { kind: "previous" }
  | { kind: "playTrack"; track: Track } | { kind: "addToQueue"; tracks: Track[] } | { kind: "removeUpcoming"; entryId: string }
  | { kind: "reorder"; entryId: string; toIndex: number } | { kind: "selectUpcoming"; entryId: string };
export function routeControl(role: Role | null, intent: ControlIntent, ctx: { anchor: Anchor | null; serverNow: number; currentPosition: number }):
  { send: ClientFrame } | { locked: true } | { local: true };
export function withRoomControls<P extends ReturnType<typeof usePlayback>>(playback: P, room: ListenTogether | null, showToast: (m: string) => void): P;
// useListenTogether.ts
export interface ListenTogether { status: PartyStatus; state: PublicState | null; me: string; role: Role | null;
  serverNow(): number | null; send: PartyClient["send"]; start(name: string): void; join(invite: string, name: string): void; leave(): void; lastChange: { by: string | null; kind: UpdateKind } | null; error: ErrorCode | null }
export function useListenTogether(playback: ReturnType<typeof usePlayback>): ListenTogether;
```
- **Routing.** `routeControl`: no room → `local`; `listener` → `locked`; `host` or `controller` → the matching frame. Play/seek carry `at = serverNow`; pause carries `currentPosition`.
- **The wrapper.** `withRoomControls` replaces these with room-routed versions: `togglePlayPause`, `seekTo`, `seekRelative`, `endScrub`, `handleNextTrack`, `handlePreviousTrack`, `selectTrack`, `handlePlayNext`, `handleAddToQueue`, `handleAppendTracksToQueue`, `handleRemoveUpcoming`, `removeUpcomingTrack`, `handleUpcomingReorder`, `handleSelectUpcoming`, `handleClearUpcoming`, `toggleShuffle`, `cycleRepeatMode`, `toggleAutoplay`, `startSleepTimer`, `sleepAtEndOfTrack`, `changePlaybackRate`. Volume and mute pass through. A locked call shows the toast "The host controls playback in this room." The wrapper also swaps `session.upcoming` for the room queue after `current`, so the UI, tray and phone all show it.
- **The hook.** `useListenTogether` passes `room: { active, onTrackEnded: send ended(anchor.entryId), onUnplayable: mark entry }` into `usePlayback` (App wires the order). On every anchor change it calls `loadRoomTrack` when `entryId` differs. Every 1000 ms it runs `driftAction` against `getActiveDeck()` and applies `seek(expected + SEEK_LEAD_S)` / `play` / `pause`. It skips entries marked unplayable.
- **Saving the room.** The room is saved through `saveRoom` on join, and `leftAt` is set on leave.

- [ ] **Step 1: Failing tests** in `roomControls.test.ts`:
  - `no room → local`
  - `listener → locked for every intent`
  - `controller seek → seek frame with at = serverNow`
  - `pause carries currentPosition`
  - `addToQueue maps tracks`
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement both files and wire them into `App.tsx`.
- [ ] **Step 4:** `npx tsc -b && npx vitest run && npm run lint` → clean.
- [ ] **Step 5:** Commit `feat(listen-together): room sync loop and control routing`.

### Task 9: UI

**Files:**
- Create: `src/components/listenTogether/ListenTogetherPanel.tsx`, `MemberList.tsx`, `RejoinPrompt.tsx`
- Modify: the now-playing controls (entry button + locked note + activity line), and `App.tsx` (render the panel and the prompt)

What it shows:
- **No room:** "Start a room" and "Join" (a paste field using `parseInvite`), plus the name field (prefilled from `loadName`).
- **In a room:** the invite link with a copy button, the lock toggle (host only), and members with badges (Host / Can control / away), each with host-only Grant / Revoke / Remove buttons. After a Remove, it suggests "Lock the room so they can't rejoin?".
- **Activity line** from `lastChange`, e.g. "Riya skipped to *Song X*" (names from `state.members`; "Someone" for a member who has left).
- **Errors** in plain words:
  - `locked`: "This room is locked."
  - `full`: "This room is full (15 people)."
  - `kicked`: "You were removed from this room."
  - `noRoom`: "This room has ended."
- **"Not available for you"** when the current entry is unplayable for this member.
- **`RejoinPrompt`** on launch when `loadSavedRoom()` has no `leftAt`: "Rejoin the room?" with Rejoin / Not now. "Not now" calls `saveRoom(null)`.

- [ ] **Step 1:** Implement, following the existing glass panel components in `src/components/modals/`.
- [ ] **Step 2:** `npx tsc -b && npx vitest run && npm run lint && npm run build` → clean.
- [ ] **Step 3:** Commit `feat(listen-together): room panel`.

### Task 10: Whole-feature check

- [ ] **Step 1:** `npx tsc -b && npx vitest run && npm run lint && npm run build`, then `cd relay && npx tsc --noEmit && npm run test:party` against `wrangler dev`. Everything must be clean.
- [ ] **Step 2:** Write the manual checklist for Ansh (two machines, or two builds) in the PR description:
  1. Start, join, play, pause: the pause spot matches.
  2. Seek.
  3. Song change: both start together.
  4. A listener presses pause → toast; the phone remote is also locked.
  5. Grant control → the member can skip.
  6. Lock, then a third person → "locked".
  7. Quit the host app → after 30 s the controller becomes host.
  8. Wi-Fi off for 10 s, then on → catches up.
  9. Close the lid for 2 minutes → rejoin prompt; a locked room says locked.
  10. Leave → your own queue comes back.
- [ ] **Step 3:** Deploying the relay is Ansh's step: `cd relay && npm run deploy`.
