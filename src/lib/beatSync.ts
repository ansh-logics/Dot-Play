import { useEffect, useRef, useSyncExternalStore, type RefObject } from "react";
import { invoke } from "@tauri-apps/api/core";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";
import { isTauriEnvironment } from "./search";

/**
 * Beat sync: the setting, a hook that listens to the live beat engine
 * (src-tauri/src/beat_engine.rs), and the beat maths the kinetic visuals use.
 */

// --- The setting ---

const STORAGE_KEY = "dot_beat_sync_v1";

function load(): boolean {
  try {
    return localStorage.getItem(STORAGE_KEY) === "1";
  } catch {
    return false;
  }
}

let enabled = load();
const listeners = new Set<() => void>();

// A change made in another window (Settings is in the main one) reaches this one.
if (typeof window !== "undefined") {
  window.addEventListener("storage", (event) => {
    if (event.key !== STORAGE_KEY && event.key !== null) return;
    enabled = load();
    listeners.forEach((fn) => fn());
  });
}

export function setBeatSyncEnabled(on: boolean): void {
  enabled = on;
  try {
    if (on) localStorage.setItem(STORAGE_KEY, "1");
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
  listeners.forEach((fn) => fn());
}

export function useBeatSyncEnabled(): boolean {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    () => enabled,
  );
}

// --- Timing calibration: shifts every beat earlier (−) or later (+), for the listener's ears and speakers ---

const OFFSET_KEY = "dot_beat_offset_ms_v1";
export const BEAT_OFFSET_LIMIT_MS = 150;

function loadOffset(): number {
  try {
    const v = Number(localStorage.getItem(OFFSET_KEY) ?? 0);
    return Number.isFinite(v) ? Math.max(-BEAT_OFFSET_LIMIT_MS, Math.min(BEAT_OFFSET_LIMIT_MS, v)) : 0;
  } catch {
    return 0;
  }
}

let offsetMs = loadOffset();
const offsetListeners = new Set<() => void>();

if (typeof window !== "undefined") {
  window.addEventListener("storage", (event) => {
    if (event.key !== OFFSET_KEY && event.key !== null) return;
    offsetMs = loadOffset();
    offsetListeners.forEach((fn) => fn());
  });
}

export function getBeatOffsetMs(): number {
  return offsetMs;
}

export function setBeatOffsetMs(ms: number): void {
  offsetMs = Math.max(-BEAT_OFFSET_LIMIT_MS, Math.min(BEAT_OFFSET_LIMIT_MS, Math.round(ms)));
  try {
    localStorage.setItem(OFFSET_KEY, String(offsetMs));
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
  offsetListeners.forEach((fn) => fn());
}

export function useBeatOffsetMs(): number {
  return useSyncExternalStore(
    (fn) => {
      offsetListeners.add(fn);
      return () => offsetListeners.delete(fn);
    },
    () => offsetMs,
  );
}

// --- The live beat ---

/** One "beat-frame" event from src-tauri/src/beat_engine.rs. */
export type BeatFrame = {
  bpm: number | null;
  confidence: number;
  beatIndex: number;
  onset: boolean;
  bass: number;
  mid: number;
  high: number;
  nextBeatIn: number | null;
  nowAge: number;
  /** Wall-clock ms when the engine sent it, to take off the time in transit. */
  sentAtMs?: number;
  /** Seconds until a real kick is heard (often a little negative); null or missing when there was none. */
  kickIn?: number | null;
  /** 0.25..1 with a kick, else 0. */
  kickStrength?: number;
  /** True only for strong BASS hits. */
  kickStrong?: boolean;
};

/** A real detected hit. `at` is when it is heard (performance.now() ms). */
export type Kick = { at: number; strength: number; strong: boolean };

/** The newest beat, kept in a ref and read by the frame loops. Times are performance.now() ms. */
export interface BeatLive {
  /** A confident tempo, and frames still arriving. */
  live: boolean;
  bpm: number | null;
  confidence: number;
  /** When the next beat is heard. */
  nextBeatAt: number | null;
  /** The engine's count for the beat at nextBeatAt; its parity keeps capped beats steady. */
  beatIndex: number;
  period: number | null;
  /** Band levels: they rise at once and fall over about 120 ms. */
  bass: number;
  bassSmooth: number;
  mid: number;
  high: number;
  lastFrameAt: number;
  /** Recent real kicks, oldest first. Kept with or without a tempo. */
  kicks: Kick[];
}

export const BEAT_IDLE: BeatLive = {
  live: false,
  bpm: null,
  confidence: 0,
  nextBeatAt: null,
  beatIndex: 0,
  period: null,
  bass: 0,
  bassSmooth: 0,
  mid: 0,
  high: 0,
  lastFrameAt: 0,
  kicks: [],
};

const LIVE_CONFIDENCE = 0.5;
/** No frame for this long and the beat is no longer live. */
const STALE_MS = 1500;
const BAND_RELEASE_MS = 120;
const BASS_SMOOTH_TAU_MS = 220;
/** A frame further than this share of a period from the running grid moves it at once (a seek, a new song). */
const PHASE_JUMP = 0.25;
/** Otherwise each frame nudges the grid this much towards itself, smoothing delivery jitter. */
const PHASE_FOLLOW = 0.15;
/** Transit times above this are treated as this (the window was busy, the clock jumped). */
const MAX_TRANSIT_MS = 200;
/** At most three beat hits a second (WCAG flash limit). */
export const MIN_BEAT_GAP_MS = 334;
/** A kick reported again within this of the last one is the same kick, still rising. */
const KICK_MERGE_MS = 60;
const KICK_KEEP_MS = 1500;
const MAX_KICKS = 8;

/**
 * The beat after `frame` arrived at `at` (performance.now() ms). `wallNow` (Date.now()) takes off
 * the time the frame spent in transit; `offsetMs` is the listener's calibration.
 */
export function applyFrame(
  prev: BeatLive,
  frame: BeatFrame,
  at: number,
  { wallNow, offsetMs = 0 }: { wallNow?: number; offsetMs?: number } = {},
): BeatLive {
  const k = prev.lastFrameAt > 0 ? 1 - Math.exp(-Math.max(0, at - prev.lastFrameAt) / BAND_RELEASE_MS) : 1;
  // Rise at once, fall smoothly: a kick lights things on the beat, not a few frames after.
  const env = (from: number, to: number) => (to >= from ? to : from + (to - from) * k);
  const dt = prev.lastFrameAt > 0 ? Math.max(0, at - prev.lastFrameAt) : 0;
  const bassSmooth =
    prev.lastFrameAt > 0
      ? prev.bassSmooth + (frame.bass - prev.bassSmooth) * (1 - Math.exp(-dt / BASS_SMOOTH_TAU_MS))
      : frame.bass;
  const bpm = frame.bpm;
  const tempo = bpm != null && bpm > 0;
  const period = tempo ? 60000 / bpm : null;
  const transit =
    wallNow != null && frame.sentAtMs != null ? Math.max(0, Math.min(MAX_TRANSIT_MS, wallNow - frame.sentAtMs)) : 0;
  const raw = frame.nextBeatIn != null ? at - transit + frame.nextBeatIn * 1000 + offsetMs : null;

  // Phase-lock: frames nudge the running grid instead of replacing it, so jitter in
  // delivery doesn't move the beats; a real move (a seek) is followed at once.
  let nextBeatAt = raw;
  if (raw != null && period != null && prev.nextBeatAt != null && prev.period != null) {
    const onGrid = prev.nextBeatAt + Math.round((raw - prev.nextBeatAt) / period) * period;
    const off = raw - onGrid;
    if (Math.abs(off) < PHASE_JUMP * period) nextBeatAt = onGrid + PHASE_FOLLOW * off;
  }

  const live = Boolean(tempo && frame.nextBeatIn != null && frame.confidence >= LIVE_CONFIDENCE);

  // Real kicks: one already heard fires now, one still on its way (Bluetooth) is scheduled.
  let kicks = prev.kicks;
  if (frame.kickIn != null) {
    const strength = Math.max(0, Math.min(1, frame.kickStrength ?? 0));
    const isStrong = frame.kickStrong === true;
    // When it is heard, however late the frame got here: a late report of the same kick still merges.
    const heard = at - transit + frame.kickIn * 1000 + offsetMs;
    const nearest =
      nextBeatAt != null && period != null && period > 0
        ? nextBeatAt + Math.round((heard - nextBeatAt) / period) * period
        : null;
    const canSnap = live && isStrong && nearest != null && Math.abs(heard - nearest) <= 70;
    const kickAt = canSnap ? snapToGrid(heard, nextBeatAt, period) : Math.max(at, heard);
    const last = kicks[kicks.length - 1];
    if (last && heard - last.at < KICK_MERGE_MS) {
      const mergedStrength = Math.max(last.strength, strength);
      const mergedStrong = last.strong || isStrong;
      kicks = [...kicks.slice(0, -1), { at: last.at, strength: mergedStrength, strong: mergedStrong }];
    } else {
      kicks = [...kicks, { at: kickAt, strength, strong: isStrong }];
    }
  }
  if (kicks.length > MAX_KICKS || (kicks.length > 0 && kicks[0].at <= at - KICK_KEEP_MS)) {
    kicks = kicks.filter((kick) => kick.at > at - KICK_KEEP_MS).slice(-MAX_KICKS);
  }

  return {
    live,
    bpm: frame.bpm,
    confidence: frame.confidence,
    nextBeatAt,
    beatIndex: frame.beatIndex,
    period,
    bass: env(prev.bass, frame.bass),
    bassSmooth,
    mid: env(prev.mid, frame.mid),
    high: env(prev.high, frame.high),
    lastFrameAt: at,
    kicks,
  };
}

/**
 * Listens to the beat engine while `active`. The tap is shared: each window starts it once and
 * stops it once, and the engine counts its users. Updates a ref, never React state.
 */
export function useBeat(active: boolean): RefObject<BeatLive> {
  const beat = useRef<BeatLive>(BEAT_IDLE);
  useEffect(() => {
    if (!active || !isTauriEnvironment()) return;
    let closed = false;
    let unlisten: UnlistenFn | null = null;
    void listen<BeatFrame>("beat-frame", (event) => {
      beat.current = applyFrame(beat.current, event.payload, performance.now(), {
        wallNow: Date.now(),
        offsetMs: getBeatOffsetMs(),
      });
    }).then((fn) => {
      if (closed) fn();
      else unlisten = fn;
    });
    // Only a start that worked is stopped, so StrictMode's mount, unmount, mount sends
    // start, start, stop: balanced, and the tap never stops in between.
    const started = invoke("beat_sync_start").then(
      () => true,
      () => false,
    );
    const stale = window.setInterval(() => {
      const b = beat.current;
      if (b.live && performance.now() - b.lastFrameAt > STALE_MS) beat.current = { ...b, live: false };
    }, 250);
    return () => {
      closed = true;
      unlisten?.();
      window.clearInterval(stale);
      beat.current = BEAT_IDLE;
      void started.then((ok) => (ok ? invoke("beat_sync_stop").catch(() => undefined) : undefined));
    };
  }, [active]);
  return beat;
}

// --- Beat maths ---

/** Beat times in [from, to], on the grid going back (and on) from the predicted one. Oldest first. */
export function beatTimes(nextBeatAt: number, period: number, from: number, to: number): number[] {
  if (!(period > 0) || !(to >= from)) return [];
  const out: number[] = [];
  for (let k = Math.ceil((from - nextBeatAt) / period); nextBeatAt + k * period <= to; k++) {
    out.push(nextBeatAt + k * period);
  }
  return out;
}

/**
 * Drops beats so no two are closer than `minGapMs` (at most three a second). On fast tempos
 * it keeps every 2nd (or 3rd) beat by index, so the same beats stay kept from frame to frame.
 * `times` is an even grid; `firstIndex` is the beat count of its first time.
 */
export function cappedBeats(times: number[], minGapMs = MIN_BEAT_GAP_MS, firstIndex = 0): number[] {
  if (times.length < 2) return times;
  const step = Math.max(1, Math.ceil(minGapMs / (times[1] - times[0])));
  if (step === 1) return times;
  return times.filter((_, i) => (((firstIndex + i) % step) + step) % step === 0);
}

/** 0..1: 1 on the latest beat at or before `now`, decaying with time constant `tauMs`. */
export function beatPulse(now: number, beats: number[], tauMs: number): number {
  let latest = -Infinity;
  for (const t of beats) if (t <= now && t > latest) latest = t;
  return Number.isFinite(latest) ? Math.exp(-(now - latest) / tauMs) : 0;
}

/** The capped beats heard in the last `spanMs` before `now`. */
export function recentBeats(beat: BeatLive, now: number, spanMs: number): number[] {
  const { nextBeatAt, period } = beat;
  if (nextBeatAt == null || period == null) return [];
  const times = beatTimes(nextBeatAt, period, now - spanMs, now);
  if (times.length === 0) return times;
  const firstIndex = beat.beatIndex + Math.round((times[0] - nextBeatAt) / period);
  return cappedBeats(times, MIN_BEAT_GAP_MS, firstIndex);
}

/**
 * Snaps `at` to the nearest beat on the grid `nextBeatAt + k * period` if within `maxMs`.
 * If outside `maxMs` or the grid is unavailable, returns `at` unchanged.
 */
export function snapToGrid(
  at: number,
  nextBeatAt: number | null,
  period: number | null,
  maxMs = 70,
): number {
  if (nextBeatAt == null || period == null || !(period > 0)) return at;
  const nearest = nextBeatAt + Math.round((at - nextBeatAt) / period) * period;
  return Math.abs(at - nearest) <= maxMs ? nearest : at;
}

const CAMERA_HIT_LIFE_MS = 800;
const CAMERA_HIT_TAU_MS = 170;
const CAMERA_HIT_ZOOM = 0.03;
const CAMERA_HIT_DX = 1.5;
const CAMERA_HIT_DY = 0.5;
/** With everyKick, a kick that is not a strong bass hit moves the camera this much of a strong one. */
const WEAK_KICK_SHARE = 0.6;

/** A punchy camera hit on strong bass kicks; zoom is >= 0, dx and dy are in vmin. */
export function cameraHit(
  now: number,
  kicks: Kick[],
  options: { everyKick?: boolean } = {},
): { zoom: number; dx: number; dy: number } {
  let bestKick: Kick | null = null;
  let maxE = 0;

  for (const kick of kicks) {
    // Normally only strong bass hits move the camera; with everyKick (rap) the rest hit too, softer.
    if (!kick.strong && !options.everyKick) continue;
    const age = now - kick.at;
    if (age < 0 || age >= CAMERA_HIT_LIFE_MS) continue;
    const share = kick.strong ? 1 : WEAK_KICK_SHARE;
    const e = share * kick.strength * Math.exp(-age / CAMERA_HIT_TAU_MS);
    if (e > maxE) {
      maxE = e;
      bestKick = kick;
    }
  }

  if (!bestKick || maxE <= 0) {
    return { zoom: 0, dx: 0, dy: 0 };
  }

  const side = Math.round(bestKick.at / 10) % 2 === 0 ? 1 : -1;
  return {
    zoom: CAMERA_HIT_ZOOM * maxE,
    dx: CAMERA_HIT_DX * maxE * side,
    dy: CAMERA_HIT_DY * maxE,
  };
}
