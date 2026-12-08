# Listen Together — two-machine test checklist

What the automated checks already cover: the room rules (unit tests), the relay over real sockets (`relay/test/party-e2e.mjs`), and the app's room client against a local relay. What only a person can check: how it sounds and looks with two real players.

## Setup

1. Deploy the relay (adds the `Party` room type through the `v2` migration):
   ```bash
   cd relay && npm run deploy
   ```
2. Two machines (or one machine running two builds) signed in to dot(.)music. Call them **A** (host) and **B**.
   - To test against a local relay instead: `npx wrangler dev --port 8787` in `relay/`, and build/run the app with `VITE_DOT_RELAY=http://127.0.0.1:8787`.

## Checks

| # | Do | Expect |
|---|----|--------|
| 1 | A: sidebar → Listen Together → enter a name → **Start a room** → **Copy Link**. B: Listen Together → paste → **Join**. | Both panels show "Live · in sync" and 2 people; A is "Host". Sidebar pill: "Listening together · 2". |
| 2 | A: play a song. | Both start together (within about a third of a second). B's pill: "Ansh played *Song*". |
| 3 | A: pause mid-song. | Both stop on the same word. Times match exactly. |
| 4 | A: seek with the scrubber; then use the media keys / menu bar popover. | B jumps to the same spot each time. |
| 5 | B: press pause, skip, shuffle; try the menu bar popover and Phone Remote too. | Nothing changes for the room; B sees "The host controls playback in this room." Shuffle/repeat/speed say "That's off while you're in Listen Together." |
| 6 | A: **Allow control** on B. B: skip and reorder the queue. | Works for both; A sees "Riya skipped to …". |
| 7 | A: let a song end; queue a second one first. | Both move on once, together. At the end of the queue both stop. |
| 8 | A: **Lock the room**. A third app joins with the link. | "This room is locked." |
| 9 | A: **Remove** B. | B sees "You were removed from this room." and its own queue comes back. A is offered "Lock the room so they can't rejoin?". |
| 10 | B rejoins (A unlocked first). Turn B's Wi-Fi off for 10 s, then on. | B shows "Reconnecting…", then catches up to the right spot. |
| 11 | Quit A's app. Wait 30 s. | B (with control) becomes host; pill says "Riya is now the host". Music keeps playing on B throughout. |
| 12 | Close B's lid for 2 minutes, then open the app again. | "Rejoin Listen Together?" Rejoin works if the room is still open; a locked room says "This room is locked." |
| 13 | B: **Leave room**. | B pauses; B's own queue and song come back where they were. Restarting B does not offer a rejoin. |
| 14 | Volume on B while in the room. | Only B's volume changes. |
| 15 | Play a song that's blocked in one machine's region (if you have one). | That machine shows "Not available for you" and waits; the other keeps playing; both rejoin on the next song. |

## Known limits (v1)

- At the end of the queue everyone stops on the last song paused at its **start**, because search results don't carry song lengths.
- Joining is by pasting the link; clicking an invite link only opens a page that explains this.
- The relay can see song ids and display names (no end-to-end encryption in v1).
