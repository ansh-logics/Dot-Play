import { useEffect, useState } from "react";
import { useArtwork } from "../../lib/imagePipeline";
import { loadArtworkPalette, type ArtworkPalette } from "../../lib/useArtworkPalette";
import type { SearchResult } from "../../lib/search";
import { playerArtSize, sharpCoverUrl } from "../../lib/playerArtSize";

/** How long a new song waits for its full-size cover before settling for the first one. */
const HD_GRACE_MS = 1200;

/**
 * Whether the browser can show the image at all. The palette load asks for CORS, so its
 * failure alone doesn't mean the image is broken.
 */
function canDisplay(url: string): Promise<boolean> {
  return new Promise((resolve) => {
    const img = new Image();
    img.referrerPolicy = "no-referrer";
    img.onload = () => resolve(img.naturalWidth > 0);
    img.onerror = () => resolve(false);
    img.src = url;
  });
}

export interface SettledArtwork {
  url: string;
  palette: ArtworkPalette | null;
  /** The song this cover belongs to (it can still be the previous song's for a moment). */
  videoId?: string;
}

/**
 * The artwork the player shows, together with the colours and letterbox zoom measured from
 * that exact image. A new image is only handed over once it has loaded and been measured, so
 * the picture, its zoom and the backdrop always change together: no frame with the previous
 * image's zoom (black bars) or colours. A new song gives the full-size cover a moment to
 * arrive, instead of showing the small one and swapping a second later. A cover that fails to
 * load falls back to the next candidate rather than showing a broken image.
 */
export function useSettledArtwork(track: SearchResult): SettledArtwork | null {
  const { currentUrl, isUpgraded, hasError, onLoad, onError } = useArtwork({
    sourceUrl: track.thumbnailUrl,
    videoId: track.videoId,
    variant: "hero",
    priority: true,
  });
  const [settled, setSettled] = useState<(SettledArtwork & { videoId: string }) | null>(null);
  const [graceOver, setGraceOver] = useState<string | null>(null);

  // Starts the grace period for each new song.
  useEffect(() => {
    const id = track.videoId;
    const timer = window.setTimeout(() => setGraceOver(id), HD_GRACE_MS);
    return () => window.clearTimeout(timer);
  }, [track.videoId]);

  const sameSong = settled?.videoId === track.videoId;
  // The first (small) cover of a new song waits for the grace period; full-size ones, and any
  // change within a song that is already showing, go straight through.
  const ready = Boolean(currentUrl) && (isUpgraded || sameSong || graceOver === track.videoId);

  // The player's cover is drawn far larger than a card, so it asks for the size it will
  // actually show (playerArtSize.ts) rather than the pipeline's 800px.
  const sharpUrl = sharpCoverUrl(currentUrl, playerArtSize());

  useEffect(() => {
    if (!ready || ((settled?.url === sharpUrl || settled?.url === currentUrl) && sameSong)) return;
    let cancelled = false;
    const videoId = track.videoId;
    void (async () => {
      // The sharp size first; if that one won't load, the pipeline's own size.
      const tries = sharpUrl === currentUrl ? [currentUrl] : [sharpUrl, currentUrl];
      for (const url of tries) {
        const palette = await loadArtworkPalette(url);
        if (cancelled) return;
        if (!palette && !(await canDisplay(url))) continue;
        if (cancelled) return;
        // Tell the loader the cover arrived. Without this its stalled-image watchdog fires
        // after 3 s and swaps the sharp cover for a small fallback frame.
        onLoad();
        setSettled({ url, palette, videoId });
        return;
      }
      // A URL that doesn't load is never shown: move on to the next fallback cover instead
      // (the effect runs again with it). The previous cover stays up meanwhile.
      if (!cancelled) onError();
    })();
    return () => {
      cancelled = true;
    };
  }, [ready, currentUrl, sharpUrl, track.videoId, settled?.url, sameSong, onLoad, onError]);

  // Every candidate failed: an empty frame, never the previous song's cover.
  if (hasError && !sameSong) return null;
  return settled;
}
