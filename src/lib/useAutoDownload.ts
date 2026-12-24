import { useEffect, useRef } from "react";
import type { PlaybackClock } from "./playbackClock";
import { enqueueDownload, offlineFileFor, useTrackDownloadState } from "./downloads";
import { readDownloadSettings } from "./downloadSettings";
import { isTauriEnvironment, type SearchResult } from "./search";

/** Gaps bigger than this between clock ticks are seeks, not listening. */
const MAX_STEP_SECONDS = 3;
/** However short the song, at least this much is heard before it downloads by itself. */
const MIN_HEARD_SECONDS = 10;

/**
 * Seconds of a song that must be heard before it downloads by itself: the chosen share of
 * its length (the whole song is "all but the last 2 seconds", so the end still counts), and
 * never under 10 seconds. Unknown length: never.
 */
export function secondsBeforeAutoDownload(duration: number, share: number): number | null {
  if (!(duration > 0)) return null;
  const target = share >= 1 ? Math.max(0, duration - 2) : duration * share;
  return Math.max(MIN_HEARD_SECONDS, target);
}

/**
 * When auto-download is on, a song downloads by itself once enough of it has actually been
 * heard (seeks and skips don't count), in the quality chosen for automatic downloads. Each
 * song is tried once per play; songs already downloaded or downloading are left alone.
 */
export function useAutoDownload(
  clock: PlaybackClock,
  track: SearchResult | null,
  playing: boolean,
  duration: number,
): void {
  const heard = useRef(0);
  const done = useRef(false);
  const last = useRef<number | null>(null);
  const trackRef = useRef(track);
  const playingRef = useRef(playing);
  const durationRef = useRef(duration);
  playingRef.current = playing;
  durationRef.current = duration;
  const downloadState = useTrackDownloadState(track?.videoId);
  const phaseRef = useRef(downloadState.phase);
  phaseRef.current = downloadState.phase;

  useEffect(() => {
    trackRef.current = track;
    heard.current = 0;
    done.current = false;
    last.current = clock.get();
    // Only the song's identity matters here.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [track?.videoId]);

  useEffect(() => {
    if (!isTauriEnvironment()) return;
    last.current = clock.get();
    return clock.subscribe(() => {
      const now = clock.get();
      const prev = last.current;
      last.current = now;
      const current = trackRef.current;
      if (done.current || !playingRef.current || prev === null || !current?.videoId) return;
      const step = now - prev;
      if (step <= 0 || step > MAX_STEP_SECONDS) return;
      heard.current += step;

      const settings = readDownloadSettings();
      if (!settings.autoDownload) return;
      const needed = secondsBeforeAutoDownload(durationRef.current, settings.autoAfter);
      if (needed === null || heard.current < needed) return;
      done.current = true;
      if (phaseRef.current === "completed" || phaseRef.current === "active" || offlineFileFor(current.videoId)) return;
      void enqueueDownload(current, settings.autoQuality, true);
    });
  }, [clock]);
}
