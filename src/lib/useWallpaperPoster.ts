import { useEffect, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { useThemeMode, type ThemeMode } from "./artworkTheme";
import { cleanDisplayTitle } from "./displayText";
import { useArtwork } from "./imagePipeline";
import { IS_MAC } from "./immersive";
import type { PlayerSkinId } from "./playerSkins";
import { isTauriEnvironment, type SearchResult } from "./search";
import { usePlayerSkin } from "./usePlayerSkin";
import { useWallpaperSettings } from "./wallpaperSettings";
import { posterCacheKey, renderPoster } from "./wallpaperPoster";

interface ScreenInfo {
  id: string;
  pixelWidth: number;
  pixelHeight: number;
}

interface PosterSong {
  videoId: string;
  title: string;
  artist: string;
  artworkUrl: string | null;
}

/** Waits for a burst of changes (skipping through songs, artwork upgrading) to settle. */
const SETTLE_MS = 400;
/** After a song's posters are shown, the next song's are prepared this much later, when things are calm. */
const NEXT_AFTER_MS = 3000;
/** A pause shorter than this keeps the poster up, so pausing and playing don't swap the wallpaper. */
const PAUSE_GRACE_MS = 60_000;

/** Keys known to be stored on disk this session, so a stored song goes out without asking. */
const storedKeys = new Set<string>();
/** Posters being drawn and uploaded, so two runs never draw the same one. */
const inFlight = new Map<string, Promise<void>>();

function remote(url: string | undefined): string | null {
  return url && /^https?:\/\//.test(url) ? url : null;
}

function keysFor(song: PosterSong, skin: PlayerSkinId, theme: ThemeMode, screens: ScreenInfo[]): Promise<string[]> {
  return Promise.all(
    screens.map((screen) =>
      posterCacheKey({ videoId: song.videoId, skin, theme, width: screen.pixelWidth, height: screen.pixelHeight }),
    ),
  );
}

/**
 * Makes sure this song's posters are stored on disk: asks which are missing, draws and uploads
 * only those. A poster drawn once is reused every later time the song plays.
 */
async function ensureStored(
  song: PosterSong,
  skin: PlayerSkinId,
  theme: ThemeMode,
  screens: ScreenInfo[],
  keys: string[],
): Promise<void> {
  const unknown = keys.filter((key) => !storedKeys.has(key));
  if (unknown.length === 0) return;
  const missing = new Set(await invoke<string[]>("wallpaper_missing_posters", { keys: unknown }));
  unknown.filter((key) => !missing.has(key)).forEach((key) => storedKeys.add(key));
  await Promise.all(
    screens.map((screen, index) => {
      const key = keys[index];
      if (!missing.has(key)) return Promise.resolve();
      const pending = inFlight.get(key);
      if (pending) return pending;
      const work = renderPoster(
        { title: song.title, artist: song.artist, artworkUrl: song.artworkUrl, skin, theme },
        screen.pixelWidth,
        screen.pixelHeight,
      )
        .then((imageBase64) => invoke("wallpaper_store_posters", { posters: [{ key, imageBase64 }] }))
        .then(() => {
          storedKeys.add(key);
        })
        .finally(() => inFlight.delete(key));
      inFlight.set(key, work);
      return work;
    }),
  );
}

/**
 * Keeps the backend's song posters current (src-tauri/src/wallpaper). Posters are stored on disk
 * by a key for the song, style, colours and screen size: on a song change the page only names
 * them, and draws and uploads just the ones never made before. The next song's posters are
 * prepared ahead, so a song change (even while locked) is just "show these". Says whether music
 * is playing (still true for a minute after a pause): with the lock-screen switch the poster is
 * up while music plays, so locking shows it with no swap. Sends "nothing loaded" when the queue
 * is empty. Off when both Wallpaper switches are off, outside the app, and
 * on Windows and Linux for now.
 */
export function useWallpaperPoster({
  track,
  next,
  playing,
}: {
  track: SearchResult | null | undefined;
  next: SearchResult | null | undefined;
  playing: boolean;
}): void {
  const settings = useWallpaperSettings();
  const skin = usePlayerSkin();
  const theme = useThemeMode();
  const { currentUrl: artworkUrl } = useArtwork({
    sourceUrl: track?.thumbnailUrl,
    videoId: track?.videoId,
    variant: "hero",
  });

  const enabled = isTauriEnvironment() && IS_MAC && (settings.lockScreen || settings.desktop);
  const videoId = track?.videoId;
  const title = track ? cleanDisplayTitle(track.title) : "";
  const artist = track?.artist ?? "";
  const currentArtwork = remote(artworkUrl) ?? remote(track?.thumbnailUrl);
  const nextVideoId = next?.videoId;
  const nextTitle = next ? cleanDisplayTitle(next.title) : "";
  const nextArtist = next?.artist ?? "";
  const nextArtwork = remote(next?.thumbnailUrl);
  const latest = useRef(0);
  const readyRef = useRef<Set<string>>(new Set());
  const [active, setActive] = useState(playing);

  useEffect(() => {
    if (playing) {
      setActive(true);
      return;
    }
    const timer = window.setTimeout(() => setActive(false), PAUSE_GRACE_MS);
    return () => window.clearTimeout(timer);
  }, [playing]);

  useEffect(() => {
    if (!enabled) return;
    const run = ++latest.current;
    const stale = () => run !== latest.current;
    // A song prepared ahead (it was the next song) goes out at once.
    const ready = videoId !== undefined && readyRef.current.has(`${videoId}|${skin}|${theme}`);
    let nextTimer: number | undefined;

    const timer = window.setTimeout(async () => {
      // Deliveries can land out of order; the backend keeps only the newest by this number.
      const seq = Date.now() * 1000 + (run % 1000);
      try {
        if (!videoId) {
          await invoke("set_wallpaper_posters", { seq, loaded: false, playing: false, posters: [] });
          return;
        }
        const screens = await invoke<ScreenInfo[]>("wallpaper_screens");
        const current: PosterSong = { videoId, title, artist, artworkUrl: currentArtwork };
        const keys = await keysFor(current, skin, theme, screens);
        await ensureStored(current, skin, theme, screens, keys);
        // A newer song (or style) took over while this one was drawing.
        if (stale() || screens.length === 0) return;
        await invoke("set_wallpaper_posters", {
          seq,
          loaded: true,
          playing: active,
          posters: screens.map((screen, index) => ({ screenId: screen.id, key: keys[index] })),
        });

        if (!nextVideoId) return;
        nextTimer = window.setTimeout(async () => {
          if (stale()) return;
          const upcoming: PosterSong = { videoId: nextVideoId, title: nextTitle, artist: nextArtist, artworkUrl: nextArtwork };
          const nextKeys = await keysFor(upcoming, skin, theme, screens);
          await ensureStored(upcoming, skin, theme, screens, nextKeys).catch(() => {});
          readyRef.current.add(`${nextVideoId}|${skin}|${theme}`);
        }, NEXT_AFTER_MS);
      } catch (error) {
        console.warn("[DOT Music] Wallpaper poster failed:", error);
      }
    }, ready ? 0 : SETTLE_MS);

    return () => {
      window.clearTimeout(timer);
      if (nextTimer !== undefined) window.clearTimeout(nextTimer);
    };
  }, [enabled, active, videoId, title, artist, currentArtwork, skin, theme, nextVideoId, nextTitle, nextArtist, nextArtwork]);
}
