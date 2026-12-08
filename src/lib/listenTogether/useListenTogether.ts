import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { PlaybackDeck, PlaybackState } from "../engine/deck";
import type { SearchResult } from "../search";
import {
  inviteLink,
  loadSavedRoom,
  newMemberId,
  newRoomId,
  newSecret,
  parseInvite,
  saveName,
  saveRoom,
} from "./identity";
import type { SavedRoom } from "./identity";
import { PartyClient, TERMINAL_ERRORS } from "./partyClient";
import type { PartyStatus } from "./partyClient";
import type { RoomPlaybackHooks } from "./playbackIntent";
import type { ErrorCode, PublicState, Role, UpdateKind } from "./protocol";
import { currentEntry, routeIntent, toSearchResult, upcomingEntries } from "./roomControls";
import type { RoomAction } from "./roomControls";
import { driftAction, expectedPosition, SEEK_LEAD_S } from "./timeline";

const REFUSALS: Record<"notController" | "localOnly" | "notReady", string> = {
  notController: "The host controls playback in this room.",
  localOnly: "That's off while you're in Listen Together.",
  notReady: "Still connecting to the room…",
};

function messageFor(code: ErrorCode): string {
  switch (code) {
    case "notAllowed":
      return "Only the host and people they allow can do that.";
    case "badFrame":
      return "The room didn't understand that.";
    default:
      return `Listen Together: ${code}`;
  }
}

/** How long after a room event the one follow-up sync check runs. */
const FOLLOW_UP_MS = 3000;

/** Everything the app and its Listen Together panel need about the room. */
export interface ListenTogether {
  /** "idle" before starting or joining, and after leaving. */
  status: PartyStatus | "idle";
  state: PublicState | null;
  roomId: string | null;
  me: string | null;
  role: Role | null;
  inviteLink: string | null;
  /** The last change and who made it (null: the room itself), for the activity line. */
  lastChange: { by: string | null; kind: UpdateKind } | null;
  /** Why the room was refused or ended, for the panel. */
  error: ErrorCode | null;
  /** The current song can't play on this app. */
  unplayable: boolean;
  /** The saved room to offer rejoining on launch; null when there's nothing to offer. */
  pendingRejoin: SavedRoom | null;
  start(name: string): void;
  /** False when the text isn't an invite link or room id. */
  join(invite: string, name: string): boolean;
  rejoin(name: string): void;
  dismissRejoin(): void;
  leave(): void;
  send(action: RoomAction): void;
  serverNow(): number | null;
  /** Pass to usePlayback's `room` option. */
  hooks: RoomPlaybackHooks;
}

/** The room's connection and state. Call before usePlayback (it needs `hooks`). */
export function useListenTogether(options: { showToast: (message: string) => void }): ListenTogether {
  const [status, setStatus] = useState<PartyStatus | "idle">("idle");
  const [state, setState] = useState<PublicState | null>(null);
  const [roomId, setRoomId] = useState<string | null>(null);
  const [me, setMe] = useState<string | null>(null);
  const [lastChange, setLastChange] = useState<{ by: string | null; kind: UpdateKind } | null>(null);
  const [error, setError] = useState<ErrorCode | null>(null);
  const [unplayableEntry, setUnplayableEntry] = useState<string | null>(null);
  const [pendingRejoin, setPendingRejoin] = useState<SavedRoom | null>(() => {
    const saved = loadSavedRoom();
    return saved && saved.leftAt === undefined ? saved : null;
  });

  const clientRef = useRef<PartyClient | null>(null);
  const savedRef = useRef<SavedRoom | null>(null);
  const showToastRef = useRef(options.showToast);

  useEffect(() => {
    showToastRef.current = options.showToast;
  }, [options.showToast]);

  const role: Role | null = state && me ? (state.members[me]?.role ?? null) : null;
  const link = roomId ? inviteLink(roomId) : null;
  const unplayable = Boolean(state?.anchor && state.anchor.entryId === unplayableEntry);

  const latestRef = useRef<{ state: PublicState | null; role: Role | null }>({ state, role });
  useEffect(() => {
    latestRef.current = { state, role };
  });

  const open = useCallback((saved: SavedRoom, name: string, create: boolean) => {
    clientRef.current?.dispose();
    setError(null);
    setState(null);
    setLastChange(null);
    setUnplayableEntry(null);
    setPendingRejoin(null);
    setRoomId(saved.roomId);
    setMe(saved.memberId);
    setStatus("connecting");
    savedRef.current = saved;
    saveName(name);

    const client = new PartyClient({
      roomId: saved.roomId,
      memberId: saved.memberId,
      secret: saved.secret,
      name,
      create,
    });

    client.onStatus((s) => {
      setStatus(s);
      // Ended on its own (removed, refused, room gone): drop the room but keep `error` for the panel.
      if (s === "closed" && clientRef.current === client) {
        clientRef.current = null;
        setState(null);
        setRoomId(null);
        setMe(null);
      }
    });

    client.onState((s, kind, by) => {
      setState(s);
      if (kind === "welcome") {
        saveRoom({
          roomId: saved.roomId,
          memberId: saved.memberId,
          secret: saved.secret,
        });
      } else {
        setLastChange({ by, kind });
      }
    });

    client.onError((code) => {
      setError(code);
      if (TERMINAL_ERRORS.has(code)) {
        saveRoom(null);
      } else {
        showToastRef.current(messageFor(code));
      }
    });

    clientRef.current = client;
    client.connect();
  }, []);

  const start = useCallback(
    (name: string) => {
      open({ roomId: newRoomId(), memberId: newMemberId(), secret: newSecret() }, name, true);
    },
    [open],
  );

  const join = useCallback(
    (invite: string, name: string): boolean => {
      const id = parseInvite(invite);
      if (!id) {
        return false;
      }
      open({ roomId: id, memberId: newMemberId(), secret: newSecret() }, name, false);
      return true;
    },
    [open],
  );

  const rejoin = useCallback(
    (name: string) => {
      if (!pendingRejoin) {
        return;
      }
      open(
        {
          roomId: pendingRejoin.roomId,
          memberId: pendingRejoin.memberId,
          secret: pendingRejoin.secret,
        },
        name,
        false,
      );
    },
    [open, pendingRejoin],
  );

  const dismissRejoin = useCallback(() => {
    saveRoom(null);
    setPendingRejoin(null);
  }, []);

  const leave = useCallback(() => {
    clientRef.current?.leave();
    clientRef.current = null;
    if (savedRef.current) {
      saveRoom({ ...savedRef.current, leftAt: Date.now() });
    }
    setStatus("idle");
    setState(null);
    setRoomId(null);
    setMe(null);
    setLastChange(null);
    setUnplayableEntry(null);
  }, []);

  const send = useCallback((action: RoomAction) => {
    clientRef.current?.send(action);
  }, []);

  const serverNow = useCallback((): number | null => {
    return clientRef.current?.serverNow() ?? null;
  }, []);

  useEffect(() => {
    return () => {
      clientRef.current?.dispose();
    };
  }, []);

  const stableFns = useMemo<Omit<RoomPlaybackHooks, "active">>(
    () => ({
      intercept: (intent) => {
        const { state: currentState, role: currentRole } = latestRef.current;
        if (!currentState || !currentRole) {
          return false;
        }
        const route = routeIntent(intent, {
          role: currentRole,
          state: currentState,
          serverNow: clientRef.current?.serverNow() ?? null,
        });
        if ("refuse" in route) {
          showToastRef.current(REFUSALS[route.refuse]);
          return true;
        }
        for (const action of route.send) {
          clientRef.current?.send(action);
        }
        return true;
      },
      onTrackEnded: () => {
        const a = latestRef.current.state?.anchor;
        if (a) {
          clientRef.current?.send({ t: "ended", entryId: a.entryId });
        }
      },
      onUnplayable: () => {
        const a = latestRef.current.state?.anchor;
        if (a) {
          setUnplayableEntry(a.entryId);
          showToastRef.current(
            "This song isn't available for you. You'll rejoin on the next one.",
          );
        }
      },
    }),
    [],
  );

  const active =
    state !== null &&
    (status === "syncing" || status === "live" || status === "reconnecting");

  const hooks = useMemo<RoomPlaybackHooks>(
    () => ({ ...stableFns, active }),
    [stableFns, active],
  );

  return {
    status,
    state,
    roomId,
    me,
    role,
    inviteLink: link,
    lastChange,
    error,
    unplayable,
    pendingRejoin,
    start,
    join,
    rejoin,
    dismissRejoin,
    leave,
    send,
    serverNow,
    hooks,
  };
}

/** What useRoomSync needs from usePlayback. */
export interface RoomSyncPlayback {
  getActiveDeck(): PlaybackDeck | null;
  loadRoomTrack(track: SearchResult, startSeconds: number, autoplay: boolean): void;
  setRoomQueue(upcoming: SearchResult[]): void;
  playerState: PlaybackState;
}

/** Keeps this app's player on the room's timeline. Call after usePlayback. */
export function useRoomSync(room: ListenTogether, playback: RoomSyncPlayback): void {
  const loadedEntryRef = useRef<string | null>(null);
  const lastCorrectionRef = useRef<number>(-Infinity);
  const playerStateRef = useRef<PlaybackState>(playback.playerState);
  const startTimerRef = useRef<number | null>(null);
  /** One check a little after each room event, for anyone whose song loaded slowly. */
  const followUpRef = useRef<number | null>(null);
  const playbackRef = useRef<RoomSyncPlayback>(playback);
  const roomRef = useRef<ListenTogether>(room);

  useEffect(() => {
    playerStateRef.current = playback.playerState;
    playbackRef.current = playback;
    roomRef.current = room;
  });

  const tick = useCallback(() => {
    const r = roomRef.current;
    const a = r.state?.anchor;
    const deck = playbackRef.current.getActiveDeck();
    const now = r.serverNow();
    if (!a || !deck || now === null || r.unplayable || loadedEntryRef.current !== a.entryId) {
      return;
    }

    const ps = playerStateRef.current;
    const deckPlaying = ps === "playing" || ps === "buffering";
    const action = driftAction({
      deckPosition: deck.position(),
      deckPlaying,
      anchor: a,
      serverNow: now,
      lastCorrectionAt: lastCorrectionRef.current,
      now: performance.now(),
    });
    const expected = expectedPosition(a, now);

    switch (action) {
      case "seek":
        deck.seek(a.playing ? expected + SEEK_LEAD_S : expected);
        lastCorrectionRef.current = performance.now();
        break;
      case "play":
        deck.seek(expected + SEEK_LEAD_S);
        deck.play();
        lastCorrectionRef.current = performance.now();
        break;
      case "pause":
        deck.pause();
        deck.seek(a.position);
        lastCorrectionRef.current = performance.now();
        break;
      case "none":
        break;
    }
  }, []);

  /**
   * Syncing happens on events only (a room change, or the connection coming back), never on a
   * timer: each correction is a seek, and YouTube rebuffers on every seek. One follow-up check
   * `FOLLOW_UP_MS` after the event catches a song that loaded slowly.
   */
  const syncNow = useCallback(
    (followUpAfterMs: number) => {
      lastCorrectionRef.current = -Infinity;
      tick();
      if (followUpRef.current !== null) window.clearTimeout(followUpRef.current);
      followUpRef.current = window.setTimeout(() => {
        followUpRef.current = null;
        lastCorrectionRef.current = -Infinity;
        tick();
      }, followUpAfterMs + FOLLOW_UP_MS);
    },
    [tick],
  );

  useEffect(() => {
    if (!room.state) {
      loadedEntryRef.current = null;
      if (startTimerRef.current !== null) {
        window.clearTimeout(startTimerRef.current);
        startTimerRef.current = null;
      }
      return;
    }

    playbackRef.current.setRoomQueue(upcomingEntries(room.state).map(toSearchResult));
    const entry = currentEntry(room.state);
    const a = room.state.anchor;
    if (!entry || !a || room.unplayable) {
      return;
    }

    const now = roomRef.current.serverNow();
    if (entry.entryId !== loadedEntryRef.current) {
      loadedEntryRef.current = entry.entryId;
      const start = now === null ? a.position : expectedPosition(a, now);
      playbackRef.current.loadRoomTrack(toSearchResult(entry), start, false);
    }

    if (startTimerRef.current !== null) {
      window.clearTimeout(startTimerRef.current);
      startTimerRef.current = null;
    }
    if (a.playing && now !== null && a.at > now) {
      startTimerRef.current = window.setTimeout(() => {
        const deck = playbackRef.current.getActiveDeck();
        if (!deck) return;
        deck.seek(a.position);
        deck.play();
        lastCorrectionRef.current = performance.now();
      }, a.at - now);
    }

    // A scheduled start gets its follow-up check after the start, not before it.
    syncNow(a.playing && now !== null && a.at > now ? a.at - now : 0);
  }, [room.state, room.unplayable, syncNow]);

  // Back online (first connect or after the internet dropped): clocks are fresh, line up again.
  useEffect(() => {
    if (room.status === "live") syncNow(0);
  }, [room.status, syncNow]);

  useEffect(() => {
    return () => {
      if (followUpRef.current !== null) {
        window.clearTimeout(followUpRef.current);
        followUpRef.current = null;
      }
      if (startTimerRef.current !== null) {
        window.clearTimeout(startTimerRef.current);
        startTimerRef.current = null;
      }
    };
  }, []);
}
