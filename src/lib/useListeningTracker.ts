import { useEffect, useRef } from "react";
import type { PlaybackClock } from "./playbackClock";
import { PLAY_AFTER_SECONDS, addListening, addPlay, updateStats, type StatTrack } from "./listeningStats";

/** Gaps bigger than this between clock ticks are seeks, not listening. */
const MAX_STEP_SECONDS = 3;
/** How often listened time is written down while playing. */
const SAVE_EVERY_MS = 15_000;

/**
 * Counts real listening into the stats: the playback clock's forward steps while a song is
 * playing. Pauses add nothing; seeks and skips (jumps) add nothing; a song counts as played
 * once 30 seconds of it have been heard. Time is written every 15 s, on a song change and when
 * the window closes or hides, so little is lost if the app quits.
 */
export function useListeningTracker(clock: PlaybackClock, track: StatTrack | null, playing: boolean): void {
  const pending = useRef(0);
  const heard = useRef(0);
  const counted = useRef(false);
  const last = useRef<number | null>(null);
  const trackRef = useRef(track);
  const playingRef = useRef(playing);
  playingRef.current = playing;

  const flush = () => {
    const t = trackRef.current;
    const seconds = pending.current;
    pending.current = 0;
    if (t && seconds > 0) updateStats((s) => addListening(s, t, seconds));
  };

  // A new song: write down the last one's time and start counting afresh.
  useEffect(() => {
    flush();
    trackRef.current = track;
    heard.current = 0;
    counted.current = false;
    last.current = clock.get();
    // Only the song's identity matters here.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [track?.videoId]);

  useEffect(() => {
    last.current = clock.get();
    return clock.subscribe(() => {
      const now = clock.get();
      const prev = last.current;
      last.current = now;
      if (!playingRef.current || prev === null || !trackRef.current) return;
      const step = now - prev;
      if (step <= 0 || step > MAX_STEP_SECONDS) return;
      pending.current += step;
      heard.current += step;
      if (!counted.current && heard.current >= PLAY_AFTER_SECONDS) {
        counted.current = true;
        const t = trackRef.current;
        updateStats((s) => addPlay(s, t));
      }
    });
  }, [clock]);

  useEffect(() => {
    if (!playing) {
      flush();
      return;
    }
    last.current = clock.get();
    const timer = window.setInterval(flush, SAVE_EVERY_MS);
    return () => window.clearInterval(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [playing]);

  useEffect(() => {
    const onHide = () => {
      if (document.visibilityState === "hidden") flush();
    };
    window.addEventListener("pagehide", flush);
    document.addEventListener("visibilitychange", onHide);
    return () => {
      window.removeEventListener("pagehide", flush);
      document.removeEventListener("visibilitychange", onHide);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
}
