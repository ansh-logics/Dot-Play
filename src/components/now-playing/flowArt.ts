import { useEffect } from "react";
import { optimizeThumbnailUrl } from "../../lib/imagePipeline";
import type { SearchResult } from "../../lib/search";

/** How many cards show on each side of the one in front of the Flow fan. */
export const FLOW_SIDE = 3;

/** The one picture a card uses, whatever its place: it never changes as the card moves. */
export const flowArtUrl = (track: SearchResult) => optimizeThumbnailUrl(track.thumbnailUrl, track.videoId, "hero");

const warmed = new Set<string>();

/**
 * Fetches and decodes cover pictures before their cards exist, so a card that glides in is
 * already drawn (a picture arriving mid-glide is what makes it stutter or show up blank).
 * Runs when the browser is idle; each picture is warmed once.
 */
export function useWarmFlowArt(tracks: SearchResult[]) {
  useEffect(() => {
    const urls = tracks.map(flowArtUrl).filter((url) => url && !warmed.has(url));
    if (urls.length === 0) return;
    const run = () => {
      for (const url of urls) {
        if (warmed.has(url)) continue;
        warmed.add(url);
        const img = new Image();
        img.referrerPolicy = "no-referrer";
        img.decoding = "async";
        img.src = url;
        // decode() also keeps the bitmap ready; a failure just means the card loads it itself.
        void img.decode?.().catch(() => warmed.delete(url));
      }
    };
    const idle = window.requestIdleCallback?.(run, { timeout: 800 });
    const timer = idle === undefined ? window.setTimeout(run, 120) : undefined;
    return () => {
      if (idle !== undefined) window.cancelIdleCallback?.(idle);
      if (timer !== undefined) window.clearTimeout(timer);
    };
  }, [tracks]);
}
