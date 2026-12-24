import { useMemo } from "react";
import type { DownloadedTrack } from "../../lib/downloads";
import { buildLibrary, playTallies, type Library } from "../../lib/downloadsLibrary";
import { useListeningStats } from "../../lib/listeningStats";

/**
 * The library for the downloaded songs, with each song's play count from the listening stats.
 * The stats change every few seconds while music plays, so the library is rebuilt only when
 * the downloads change or a play count does: the page does not redraw for every tick.
 */
export function useDownloadsLibrary(offline: DownloadedTrack[]): Library {
  const stats = useListeningStats();
  const ids = useMemo(() => offline.map((track) => track.trackId), [offline]);
  const tallies = playTallies(stats.tracks, ids);
  const playsKey = ids.map((id) => tallies[id]?.plays ?? 0).join(",");
  // `tallies` is read fresh when the downloads or a play count change; `playsKey` stands in for it.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  return useMemo(() => buildLibrary(offline, tallies), [offline, playsKey]);
}
