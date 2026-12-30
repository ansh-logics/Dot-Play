import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { isDeviceId } from "../deviceId";
import type { PlaybackDeck, PlaybackState } from "../engine/deck";
import { getAutoplayTracks } from "../search";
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
import type { RoomIdentity, SavedRoom } from "./identity";
import { PartyClient, TERMINAL_ERRORS } from "./partyClient";
import type { PartyStatus } from "./partyClient";
import type { RoomPlaybackHooks } from "./playbackIntent";
import { LIMITS } from "./protocol";
import type { ErrorCode, PublicState, Role, Track, UpdateKind } from "./protocol";
import { currentEntry, routeIntent, toSearchResult, toTrack, upcomingEntries } from "./roomControls";
import type { RoomAction } from "./roomControls";
import { roomSession, SUGGEST_COUNT, suggestionDue } from "./suggestions";
import { driftAction, expectedPosition, INITIAL_LEAD_S, INITIAL_RESUME_LEAD_S, learnLead, PAUSED_THRESHOLD_S } from "./timeline";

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

/** How long after a room event a follow-up sync check runs. */
const FOLLOW_UP_MS = 3000;
/** The most follow-up checks one event gets; each runs only if the one before had to correct. */
const MAX_FOLLOW_UPS = 3;

/** The song the host already has on when a room starts: it becomes the room's first song. */
export interface RoomSeed {
  track: Track;
  /** Where the song is right now, in seconds. */
  position: number;
  paused: boolean;
}

/** Everything the app and its Listen Together page need about the room. */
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
  /** `getSeed` is asked once the room exists, so the position is the one at that moment. */
  start(who: RoomIdentity, getSeed?: () => RoomSeed | null): void;
  /** False when the text isn't an invite link or room id. */
  join(invite: string, who: RoomIdentity): boolean;
  rejoin(who: RoomIdentity): void;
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

  const open = useCallback((saved: SavedRoom, who: RoomIdentity, create: boolean, getSeed?: () => RoomSeed | null) => {
    let seedOnce = getSeed;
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
    saveName(who.name);

    const client = new PartyClient({
      roomId: saved.roomId,
      memberId: saved.memberId,
      secret: saved.secret,
      name: who.name,
      avatar: who.avatar,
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
      if (kind === "welcome" && seedOnce) {
        // A room just created is empty: start it with the song already on, where it is now.
        // A playing song is placed where it will be when the room starts it, so this app's
        // player, which never stops, is already on the timeline.
        const seed = s.queue.length === 0 ? seedOnce() : null;
        seedOnce = undefined;
        if (seed) {
          client.send({
            t: "setTrack",
            track: seed.track,
            position: seed.paused ? seed.position : seed.position + LIMITS.songChangeLeadMs / 1000,
            paused: seed.paused,
          });
        }
      }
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
    (who: RoomIdentity, getSeed?: () => RoomSeed | null) => {
      open({ roomId: newRoomId(), memberId: newMemberId(), secret: newSecret() }, who, true, getSeed);
    },
    [open],
  );

  const join = useCallback(
    (invite: string, who: RoomIdentity): boolean => {
      const id = parseInvite(invite);
      if (!id) {
        return false;
      }
      open({ roomId: id, memberId: newMemberId(), secret: newSecret() }, who, false);
      return true;
    },
    [open],
  );

  const rejoin = useCallback(
    (who: RoomIdentity) => {
      if (!pendingRejoin) {
        return;
      }
      open(
        {
          roomId: pendingRejoin.roomId,
          memberId: pendingRejoin.memberId,
          secret: pendingRejoin.secret,
        },
        who,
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
        const songs = "track" in intent ? [intent.track] : "tracks" in intent ? intent.tracks : [];
        if (songs.some((song) => isDeviceId(song.videoId))) {
          showToastRef.current("Songs on this computer can't be shared in a room.");
          return true;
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

  // Suggested songs: when the room is about to run out, the host adds similar songs, so the
  // music keeps going like Autoplay does when listening alone. Only the host fetches, so the
  // room never gets two batches; once per song.
  const suggestedForRef = useRef<string | null>(null);
  useEffect(() => {
    if (!state || role !== "host" || status !== "live") return;
    const entryId = suggestionDue(state);
    if (entryId === null || suggestedForRef.current === entryId) return;
    suggestedForRef.current = entryId;
    void getAutoplayTracks(roomSession(state), SUGGEST_COUNT)
      .then((tracks) => {
        const latest = latestRef.current;
        if (!latest.state || latest.role !== "host") return;
        // Someone may have queued songs while this was fetching.
        if (suggestionDue(latest.state) === null) return;
        const queued = new Set(latest.state.queue.map((entry) => entry.videoId));
        const fresh = tracks.filter((track) => !queued.has(track.videoId));
        if (fresh.length > 0) clientRef.current?.send({ t: "queueAdd", tracks: fresh.map(toTrack) });
      })
      .catch((err) => {
        console.warn("[DOT Music] Listen Together suggestions failed:", err);
      });
  }, [state, role, status]);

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
  /** The song this app has on (before the room loads anything, the listener's own). */
  currentTrack: SearchResult | null;
}

/**
 * Keeps this app's player on the room's timeline. Call after usePlayback.
 *
 * The player is only touched when something happens: the room's timeline changes (play,
 * pause, seek, a new song) or the connection comes back. There is no repeating check: every
 * correction is a seek, and a seek makes the player rebuffer, so checking on a timer turns a
 * small lag into a loop of seeks. After each event a few follow-up checks (at most
 * `MAX_FOLLOW_UPS`, `FOLLOW_UP_MS` apart) catch a song that loaded slowly, then stop.
 *
 * A seek doesn't sound again at once: the player rebuffers first. So each app learns how long
 * its own player takes (`learnLead`) and seeks that much ahead, and starts a new song that much
 * early.
 */
export function useRoomSync(room: ListenTogether, playback: RoomSyncPlayback): void {
  const loadedEntryRef = useRef<string | null>(null);
  /** The timeline last applied, so room changes that don't move it (someone joining, a queue edit) leave the player alone. */
  const appliedAnchorRef = useRef<string | null>(null);
  const lastCorrectionRef = useRef<number>(-Infinity);
  const playerStateRef = useRef<PlaybackState>(playback.playerState);
  const startTimerRef = useRef<number | null>(null);
  const followUpRef = useRef<number | null>(null);
  /** Set while the player is paused to let the timeline catch up (a "hold"). */
  const holdTimerRef = useRef<number | null>(null);
  const playbackRef = useRef<RoomSyncPlayback>(playback);
  const roomRef = useRef<ListenTogether>(room);
  /** How far ahead to seek, and how early to start a new song, so the sound lands on the timeline. */
  const seekLeadRef = useRef(INITIAL_LEAD_S);
  const startLeadRef = useRef(INITIAL_LEAD_S);
  /** How early to press play on a paused song that is already on the spot. */
  const resumeLeadRef = useRef(INITIAL_RESUME_LEAD_S);
  /** Set by a seek or a start; the next check with the player playing steadily measures how it landed. */
  const learnFromRef = useRef<"seek" | "start" | "resume" | null>(null);
  /** Whether the room was online at the last look, to notice it coming back. */
  const wasLiveRef = useRef(false);

  useEffect(() => {
    playerStateRef.current = playback.playerState;
    playbackRef.current = playback;
    roomRef.current = room;
  });

  /** Compares the player with the timeline and corrects it once. True when it had to. */
  const check = useCallback((): boolean => {
    const r = roomRef.current;
    const a = r.state?.anchor;
    const deck = playbackRef.current.getActiveDeck();
    const now = r.serverNow();
    if (!a || !deck || now === null || r.unplayable || loadedEntryRef.current !== a.entryId) {
      return false;
    }
    // Paused on purpose until the timeline catches up: the hold's own timer presses play.
    if (holdTimerRef.current !== null) {
      return false;
    }

    const ps = playerStateRef.current;
    const position = deck.position();
    const expected = expectedPosition(a, now);

    if (learnFromRef.current && a.playing && ps === "playing" && now >= a.at) {
      const behind = expected - position;
      if (learnFromRef.current === "seek") seekLeadRef.current = learnLead(seekLeadRef.current, behind);
      else if (learnFromRef.current === "resume") resumeLeadRef.current = learnLead(resumeLeadRef.current, behind);
      else startLeadRef.current = learnLead(startLeadRef.current, behind);
      learnFromRef.current = null;
    }

    const action = driftAction({
      deckPosition: position,
      deckPlaying: ps === "playing" || ps === "buffering",
      deckBuffering: ps === "buffering",
      deckEnded: ps === "ended",
      anchor: a,
      serverNow: now,
      lastCorrectionAt: lastCorrectionRef.current,
      now: performance.now(),
    });

    if (action === "none") {
      return false;
    }
    // One line per correction: each is a moment the listener may hear, so a report of
    // stutter can be matched to what the sync did and why.
    console.info(
      `[Listen Together] sync: ${action}, player ${(position - expected).toFixed(2)} s ${position >= expected ? "ahead" : "behind"}` +
        ` (seek lead ${seekLeadRef.current.toFixed(2)} s, start lead ${startLeadRef.current.toFixed(2)} s)`,
    );

    switch (action) {
      case "play":
        deck.play();
        break;
      case "hold": {
        // A little ahead: stop for exactly that long. No seek, so no rebuffer and no retry.
        deck.pause();
        learnFromRef.current = null;
        const entryId = a.entryId;
        holdTimerRef.current = window.setTimeout(() => {
          holdTimerRef.current = null;
          const still = roomRef.current.state?.anchor;
          if (still?.playing && still.entryId === entryId) playbackRef.current.getActiveDeck()?.play();
        }, (position - expected) * 1000);
        break;
      }
      case "playAndSeek":
        deck.seek(expected + seekLeadRef.current);
        deck.play();
        learnFromRef.current = "seek";
        break;
      case "seek":
        if (a.playing) {
          deck.seek(expected + seekLeadRef.current);
          learnFromRef.current = "seek";
        } else {
          deck.seek(a.position);
        }
        break;
      case "pause":
        deck.pause();
        break;
      case "pauseAndSeek":
        deck.pause();
        deck.seek(a.position);
        break;
    }
    lastCorrectionRef.current = performance.now();
    return true;
  }, []);

  /** The latest `followUp`, so a follow-up can book the next one. */
  const followUpAgainRef = useRef<(delayMs: number, left: number) => void>(() => {});

  /** Checks again after `delayMs`; if that check had to correct, once more, up to `left` times. */
  const followUp = useCallback(
    (delayMs: number, left: number) => {
      if (followUpRef.current !== null) window.clearTimeout(followUpRef.current);
      followUpRef.current = window.setTimeout(() => {
        followUpRef.current = null;
        // Still loading: a seek now would only restart the loading. Look again later.
        if (playerStateRef.current === "buffering") {
          if (left > 1) followUpAgainRef.current(FOLLOW_UP_MS, left - 1);
          return;
        }
        lastCorrectionRef.current = -Infinity;
        if (check() && left > 1) followUpAgainRef.current(FOLLOW_UP_MS, left - 1);
      }, delayMs);
    },
    [check],
  );
  useEffect(() => {
    followUpAgainRef.current = followUp;
  }, [followUp]);

  /** Lines the player up now, then follows up. */
  const syncNow = useCallback(
    (startsInMs: number) => {
      lastCorrectionRef.current = -Infinity;
      check();
      followUp(startsInMs + FOLLOW_UP_MS, MAX_FOLLOW_UPS);
    },
    [check, followUp],
  );

  useEffect(() => {
    const clearStart = () => {
      if (startTimerRef.current !== null) {
        window.clearTimeout(startTimerRef.current);
        startTimerRef.current = null;
      }
      // A hold belongs to the timeline it was lining up with.
      if (holdTimerRef.current !== null) {
        window.clearTimeout(holdTimerRef.current);
        holdTimerRef.current = null;
      }
    };
    if (!room.state) {
      loadedEntryRef.current = null;
      appliedAnchorRef.current = null;
      learnFromRef.current = null;
      wasLiveRef.current = false;
      clearStart();
      if (followUpRef.current !== null) {
        window.clearTimeout(followUpRef.current);
        followUpRef.current = null;
      }
      return;
    }

    playbackRef.current.setRoomQueue(upcomingEntries(room.state).map(toSearchResult));

    // Online now and wasn't a moment ago: the first connect, or back after the internet dropped.
    const live = room.status === "live";
    const cameOnline = live && !wasLiveRef.current;
    wasLiveRef.current = live;

    const entry = currentEntry(room.state);
    const a = room.state.anchor;
    const now = roomRef.current.serverNow();
    // Without the server's clock there is no timeline yet; this runs again once it is known.
    if (!entry || !a || room.unplayable || now === null) {
      return;
    }

    const anchorKey = `${a.entryId}|${a.playing}|${a.position}|${a.at}`;
    if (anchorKey === appliedAnchorRef.current) {
      // Someone joining or a queue edit doesn't move the timeline: leave the player alone.
      // Coming back online does deserve one look, with the fresh clock.
      // A player still loading is left to finish; the follow-up looks at it.
      if (cameOnline) {
        if (playerStateRef.current === "buffering") followUp(FOLLOW_UP_MS, MAX_FOLLOW_UPS);
        else syncNow(0);
      }
      return;
    }
    appliedAnchorRef.current = anchorKey;
    learnFromRef.current = null;
    clearStart();

    const startsInMs = a.playing && a.at > now ? a.at - now : 0;

    // The room's first song here is the one this player already has on (the host's own song
    // starting the room, or a guest who happened to have it): keep the player, don't reload.
    if (
      loadedEntryRef.current === null &&
      playbackRef.current.currentTrack?.videoId === entry.videoId &&
      playbackRef.current.getActiveDeck() !== null
    ) {
      loadedEntryRef.current = entry.entryId;
      const ps = playerStateRef.current;
      if (startsInMs > 0 && (ps === "playing" || ps === "buffering")) {
        // Still playing it: the room placed the song where this player will be at the start.
        followUp(startsInMs + FOLLOW_UP_MS, MAX_FOLLOW_UPS);
        return;
      }
    }

    if (entry.entryId !== loadedEntryRef.current) {
      loadedEntryRef.current = entry.entryId;
      // Already under way (joining mid-song): load it playing, a little ahead, in one step.
      const loadPlaying = a.playing && startsInMs === 0;
      const start = loadPlaying ? expectedPosition(a, now) + startLeadRef.current : a.position;
      playbackRef.current.loadRoomTrack(toSearchResult(entry), start, loadPlaying);
      if (loadPlaying) {
        learnFromRef.current = "start";
      }
      if (startsInMs > 0) {
        // A new song for everyone: press play early by this player's start-up time.
        const early = Math.min(startsInMs, startLeadRef.current * 1000);
        startTimerRef.current = window.setTimeout(() => {
          startTimerRef.current = null;
          const deck = playbackRef.current.getActiveDeck();
          if (!deck) return;
          deck.play();
          learnFromRef.current = "start";
        }, startsInMs - early);
      }
      // The load or the start timer does the work; only look afterwards.
      followUp(startsInMs + FOLLOW_UP_MS, MAX_FOLLOW_UPS);
      return;
    }

    if (startsInMs > 0) {
      // The song already loaded here starts at a set moment: a resume from pause (the player
      // is waiting on the spot and only needs play), or it starts over for everyone (Previous
      // on the first song), which needs a seek.
      const waiting = () => {
        const deck = playbackRef.current.getActiveDeck();
        const ps = playerStateRef.current;
        return (
          deck !== null && ps !== "playing" && ps !== "buffering" && Math.abs(deck.position() - a.position) < PAUSED_THRESHOLD_S
        );
      };
      const early = Math.min(startsInMs, (waiting() ? resumeLeadRef.current : seekLeadRef.current) * 1000);
      startTimerRef.current = window.setTimeout(() => {
        startTimerRef.current = null;
        const deck = playbackRef.current.getActiveDeck();
        if (!deck) return;
        // Already waiting on the spot: just play. A seek would rebuffer for nothing.
        const inPlace = waiting();
        if (!inPlace) deck.seek(a.position);
        deck.play();
        learnFromRef.current = inPlace ? "resume" : "seek";
      }, startsInMs - early);
      followUp(startsInMs + FOLLOW_UP_MS, MAX_FOLLOW_UPS);
      return;
    }

    // Play, pause or seek on the song already here.
    syncNow(0);
  }, [room.state, room.unplayable, room.status, syncNow, followUp]);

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
      if (holdTimerRef.current !== null) {
        window.clearTimeout(holdTimerRef.current);
        holdTimerRef.current = null;
      }
    };
  }, []);
}
