import { useEffect, useMemo, useState } from "react";
import { useReducedMotion } from "motion/react";
import { isDeviceId } from "../lib/deviceId";
import { useArtwork } from "../lib/imagePipeline";
import { loadArtworkPalette, type ArtworkPalette } from "../lib/useArtworkPalette";
import { firstPalette, THEME_VAR_NAMES, themeVars, useMeshBackdrop, useThemeMode } from "../lib/artworkTheme";

/** Tints the whole app with the current album's colours (Settings → Appearance). Returns whether the artwork theme is showing. */
export function useArtworkTheme(track: { videoId: string; thumbnailUrl?: string } | null | undefined): boolean {
  const mode = useThemeMode();
  const videoId = track?.videoId;
  const raw = track?.thumbnailUrl ?? "";
  // The same artwork the sidebar player shows, with the image pipeline's upgrades and fallbacks.
  const { currentUrl } = useArtwork({ sourceUrl: raw, videoId, variant: "hero", priority: true });
  // The last colours that could be read: kept while the next song's artwork loads, and when
  // none of its artwork can be read, so the app never drops back to blank between songs.
  const [palette, setPalette] = useState<ArtworkPalette | null>(null);

  useEffect(() => {
    if (mode !== "artwork" || !videoId) return;
    let cancelled = false;
    // The shown artwork, then the raw thumbnail, then YouTube's standard frame (always there).
    void firstPalette([currentUrl, raw, ...(isDeviceId(videoId) ? [] : [`https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`])], loadArtworkPalette).then(
      (found) => {
        if (!cancelled && found) setPalette(found);
      },
    );
    return () => {
      cancelled = true;
    };
  }, [mode, videoId, currentUrl, raw]);

  const vars = useMemo(() => (palette ? themeVars(palette) : null), [palette]);
  const active = mode === "artwork" && vars !== null;

  useEffect(() => {
    const root = document.documentElement.style;
    for (const name of THEME_VAR_NAMES) {
      root.removeProperty(name);
    }
    if (active && vars) {
      for (const [name, value] of Object.entries(vars)) {
        root.setProperty(name, value);
      }
    }
    return () => {
      for (const name of THEME_VAR_NAMES) {
        root.removeProperty(name);
      }
    };
  }, [vars, active]);

  return active;
}

/** Colour blobs behind the app, in the album's colours. They drift slowly while `drifting`. */
export function ArtworkBackdrop({ active, drifting }: { active: boolean; drifting: boolean }) {
  const mesh = useMeshBackdrop();
  const reduce = useReducedMotion() ?? false;

  if (!active) return null;

  return (
    <div
      className={`artwork-backdrop${mesh ? " has-mesh" : ""}${reduce ? " is-still" : ""}${drifting ? "" : " is-paused"}`}
      aria-hidden="true"
    >
      <span className="artwork-blob artwork-blob--a" />
      <span className="artwork-blob artwork-blob--b" />
      <span className="artwork-blob artwork-blob--c" />
      <span className="artwork-blob artwork-blob--d" />
    </div>
  );
}
