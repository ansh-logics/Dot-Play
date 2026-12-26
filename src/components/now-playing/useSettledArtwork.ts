import { useEffect, useRef, useState } from "react";
import { useArtwork } from "../../lib/imagePipeline";
import { cachedArtworkPalette, loadArtworkPalette, type ArtworkPalette } from "../../lib/useArtworkPalette";
import type { SearchResult } from "../../lib/search";
import { playerArtSize, sharpCoverUrl } from "../../lib/playerArtSize";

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
 * image's zoom (black bars) or colours. A new song shows its first cover at once (often the
 * card's, already downloaded), then the sharp, screen-sized one as soon as it has loaded; the
 * player crossfades between them. A cover that fails to load falls back to the next candidate
 * rather than showing a broken image.
 */
export function useSettledArtwork(track: SearchResult): SettledArtwork | null {
  const { currentUrl, hasError, onLoad, onError } = useArtwork({
    sourceUrl: track.thumbnailUrl,
    videoId: track.videoId,
    variant: "hero",
    priority: true,
  });
  const [settled, setSettled] = useState<(SettledArtwork & { videoId: string }) | null>(() => {
    // Measured before (for the app's colours, or the last time the player was open): shown from
    // the first frame, so the player doesn't open without its cover and colours.
    const url = [sharpCoverUrl(currentUrl, playerArtSize()), currentUrl].find((u) => cachedArtworkPalette(u));
    return url ? { url, palette: cachedArtworkPalette(url), videoId: track.videoId } : null;
  });
  // Sharp URLs that would not load, so they are not tried again.
  const failedSharp = useRef(new Set<string>());
  const [failedCount, setFailedCount] = useState(0);

  const sameSong = settled?.videoId === track.videoId;

  // The player's cover is drawn far larger than a card, so it asks for the size it will
  // actually show (playerArtSize.ts) rather than the pipeline's 800px.
  const sharpUrl = sharpCoverUrl(currentUrl, playerArtSize());

  useEffect(() => {
    if (!currentUrl) return;
    // A new song: its first cover right away. Then the sharp one, unless it is already up or
    // would not load; then any later upgrade of the first cover (a bigger video frame).
    let url: string;
    let sharp = false;
    if (!sameSong) url = currentUrl;
    else if (settled.url !== sharpUrl && !failedSharp.current.has(sharpUrl)) {
      url = sharpUrl;
      sharp = true;
    } else if (settled.url !== currentUrl && settled.url !== sharpUrl) url = currentUrl;
    else return;
    let cancelled = false;
    const videoId = track.videoId;
    void (async () => {
      const palette = await loadArtworkPalette(url);
      if (cancelled) return;
      if (!palette && !(await canDisplay(url))) {
        if (cancelled) return;
        if (sharp) {
          // The first cover stays up; the effect runs again and skips this URL.
          failedSharp.current.add(url);
          setFailedCount((n) => n + 1);
        } else {
          // A URL that doesn't load is never shown: move on to the next fallback cover
          // (the effect runs again with it). The previous cover stays up meanwhile.
          onError();
        }
        return;
      }
      // Tell the loader the cover arrived. Without this its stalled-image watchdog fires
      // after 3 s and swaps the cover for a small fallback frame.
      onLoad();
      setSettled({ url, palette, videoId });
    })();
    return () => {
      cancelled = true;
    };
  }, [currentUrl, sharpUrl, track.videoId, settled?.url, sameSong, failedCount, onLoad, onError]);

  // Every candidate failed: an empty frame, never the previous song's cover.
  if (hasError && !sameSong) return null;
  return settled;
}
