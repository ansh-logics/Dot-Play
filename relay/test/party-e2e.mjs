// End-to-end test of Listen Together rooms: scripted members create, join, control and leave a
// party through a running relay.
//
//   npx wrangler dev --port 8787        (in relay/, another terminal)
//   npm run test:party                  (RELAY_URL=wss://… to test a deployed relay)
//
// The host-handover check waits 35 s (the real 30 s grace period).
const BASE = process.env.RELAY_URL ?? "ws://127.0.0.1:8787";
const hex = (n) => [...crypto.getRandomValues(new Uint8Array(n))].map((b) => b.toString(16).padStart(2, "0")).join("");
const room = hex(16);
const url = `${BASE}/party/${room}`;

let failures = 0;
const check = (condition, message) => {
  console.log(`${condition ? "ok  " : "FAIL"} - ${message}`);
  if (!condition) failures++;
};

function connect(target) {
  const ws = new WebSocket(target);
  const queue = [];
  const waiters = [];
  ws.addEventListener("message", (e) => {
    if (e.data === "pong") return;
    const frame = JSON.parse(e.data);
    const waiter = waiters.shift();
    if (waiter) waiter.resolve(frame);
    else queue.push(frame);
  });
  return {
    ws,
    closed: new Promise((resolve) => ws.addEventListener("close", (e) => resolve(e.code))),
    opened: new Promise((resolve, reject) => {
      ws.addEventListener("open", () => resolve(true));
      ws.addEventListener("error", () => reject(new Error("refused")));
    }),
    next: (ms = 4000) => {
      if (queue.length) return Promise.resolve(queue.shift());
      return new Promise((resolve, reject) => {
        const entry = {
          resolve: (frame) => {
            clearTimeout(timer);
            resolve(frame);
          },
        };
        const timer = setTimeout(() => {
          const idx = waiters.indexOf(entry);
          if (idx !== -1) waiters.splice(idx, 1);
          reject(new Error("timed out"));
        }, ms);
        waiters.push(entry);
      });
    },
    send: (frame) => ws.send(JSON.stringify(frame)),
    drain: () => {
      queue.length = 0;
    },
  };
}

/** Connects and joins; returns the socket helper and the first frame (welcome or error). */
async function member(name, { create = false, id = hex(8), secret = hex(32) } = {}) {
  const m = connect(url);
  await m.opened;
  m.send({ t: "join", memberId: id, secret, name, create });
  return { ...m, id, secret, first: await m.next() };
}

/** Waits for the next "update" frame, skipping anything else. */
async function nextUpdate(m, ms = 4000) {
  for (;;) {
    const f = await m.next(ms);
    if (f.t === "update") return f;
  }
}

const sockets = [];
const track = (m) => {
  sockets.push(m.ws);
  return m;
};

// 1. Joining a room that doesn't exist is refused.
const stranger = track(await member("Nobody"));
check(
  stranger.first.t === "error" && stranger.first.code === "noRoom" && (await stranger.closed) === 4002,
  "joining a room that doesn't exist is refused",
);

// 2. Creator is host.
const host = track(await member("Ansh", { create: true }));
check(
  host.first.t === "welcome" && host.first.state.members[host.id]?.role === "host",
  "the creator is host",
);

// 3. Second member joins as listener and host is told.
const bob = track(await member("Bob"));
check(
  bob.first.t === "welcome" &&
    bob.first.state.members[bob.id]?.role === "listener" &&
    (await nextUpdate(host)).kind === "joined",
  "a second member joins as a listener and the host is told",
);

// 4. Third member joins; drain host and bob after a short pause.
const carol = track(await member("Carol"));
check(carol.first.t === "welcome", "a third member joins");
await new Promise((r) => setTimeout(r, 300));
host.drain();
bob.drain();
carol.drain();

// 5. Clock-sync ping.
bob.send({ t: "ping", c: 123 });
const pong = await bob.next();
check(
  pong.t === "pong" && pong.c === 123 && typeof pong.s === "number",
  "clock-sync ping is answered with server time",
);

// 6. Listener cannot control playback.
bob.send({ t: "play", position: 0, at: Date.now() });
const denied = await bob.next();
check(denied.t === "error" && denied.code === "notAllowed", "a listener can't control playback");

// 7. Song change reaches everyone, starting about 1.5 s ahead.
host.send({
  t: "setTrack",
  track: { videoId: "dQw4w9WgXcQ", title: "Song", artist: "Artist", thumb: "", duration: 213 },
});
const [hu, bu, cu] = await Promise.all([nextUpdate(host), nextUpdate(bob), nextUpdate(carol)]);
const now = Date.now();
check(
  hu.kind === "setTrack" &&
    bu.kind === "setTrack" &&
    cu.kind === "setTrack" &&
    hu.state.anchor?.entryId !== undefined &&
    hu.state.anchor.entryId === bu.state.anchor?.entryId &&
    hu.state.anchor.entryId === cu.state.anchor?.entryId &&
    hu.state.anchor.playing === true &&
    bu.state.anchor.playing === true &&
    cu.state.anchor.playing === true &&
    hu.state.anchor.at > now + 1000 &&
    bu.state.anchor.at > now + 1000 &&
    cu.state.anchor.at > now + 1000,
  "a song change reaches everyone, starting about 1.5 s ahead",
);

// 8. Granted member can seek, and everyone sees who did it.
host.send({ t: "grant", memberId: bob.id });
const granted = await nextUpdate(bob);
check(granted.state.members[bob.id]?.role === "controller", "host can grant control to a listener");
await new Promise((r) => setTimeout(r, 300));
host.drain();
carol.drain();
bob.send({ t: "seek", position: 60, at: Date.now() });
const seeked = await nextUpdate(carol);
check(
  seeked.by === bob.id && seeked.kind === "seek" && seeked.state.anchor?.position === 60,
  "a granted member can seek, and everyone sees who did it",
);

// 9. Locked room refuses new members.
await new Promise((r) => setTimeout(r, 300));
host.drain();
host.send({ t: "lock" });
const locked = await nextUpdate(host);
check(locked.state.locked === true, "host can lock the room");
const dave = track(await member("Dave"));
check(dave.first.t === "error" && dave.first.code === "locked", "a locked room refuses new members");

// 10. Unlock and kick; removed member is disconnected and cannot come back.
host.send({ t: "unlock" });
await nextUpdate(host);
host.send({ t: "kick", memberId: carol.id });
const kickedCode = await carol.closed;
const carolAgain = track(await member("Carol", { id: carol.id, secret: carol.secret }));
check(
  kickedCode === 4001 && carolAgain.first.t === "error" && carolAgain.first.code === "kicked",
  "a removed member is disconnected and can't come back",
);

// 11. Reconnect keeps seat and role.
bob.ws.close();
await new Promise((r) => setTimeout(r, 500));
const bob2 = track(await member("Bob", { id: bob.id, secret: bob.secret }));
check(
  bob2.first.t === "welcome" && bob2.first.state.members[bob.id]?.role === "controller",
  "a member reconnecting gets their seat and role back",
);

// 12. After 30 s away, the host role passes to the controller.
bob2.drain();
host.ws.close();
let handed = null;
const deadline = Date.now() + 40_000;
while (Date.now() < deadline) {
  const remaining = deadline - Date.now();
  if (remaining <= 0) break;
  const u = await nextUpdate(bob2, remaining).catch(() => null);
  if (!u) break;
  if (u.kind === "hostChanged") {
    handed = u;
    break;
  }
}
check(
  handed?.state.members[bob2.id]?.role === "host",
  "after 30 s away, the host role passes to the controller",
);

// 13. Explicit leave closes the connection with 1000.
bob2.send({ t: "leave" });
check((await bob2.closed) === 1000, "leaving closes the connection");

for (const ws of sockets) {
  if (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING) {
    ws.close();
  }
}

console.log(failures ? "FAILED" : "all good");
process.exit(failures ? 1 : 0);
