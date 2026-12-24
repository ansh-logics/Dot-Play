import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { Music2 } from "lucide-react";
import { ArtworkImage } from "../../components/ArtworkImage";
import { downloadArtFor, remoteArtFor, type DownloadedTrack } from "../../lib/downloads";
import { sharpCoverUrl } from "../../lib/playerArtSize";
import type { SearchResult } from "../../lib/search";

/** Plays `track` with `list` as what comes next. */
export type PlayHandler = (track: SearchResult, list: SearchResult[]) => void;

/** A downloaded song as a playable track; the player finds its file by the id. */
export function toPlayable(track: DownloadedTrack): SearchResult {
  return {
    videoId: track.trackId,
    title: track.title,
    artist: track.artist,
    thumbnailUrl: downloadArtFor(track.trackId),
    itemType: "song",
  };
}

/** A shuffled copy (Fisher-Yates). */
export function shuffled<T>(items: T[]): T[] {
  const out = [...items];
  for (let i = out.length - 1; i > 0; i -= 1) {
    const j = Math.floor(Math.random() * (i + 1));
    [out[i], out[j]] = [out[j], out[i]];
  }
  return out;
}

/** A cover saved on this device (served through the app's file protocol). */
function isSavedFile(src: string): boolean {
  return src.startsWith("asset:") || src.startsWith("http://asset.localhost");
}

/**
 * A downloaded song's cover: the file saved beside the song when there is one, else its cover
 * from the web, else a plain note. `large` is for covers shown big (the header's fan).
 */
export function DownloadCover({
  trackId,
  className = "",
  large = false,
  style,
}: {
  trackId: string;
  className?: string;
  large?: boolean;
  style?: CSSProperties;
}) {
  const savedSrc = downloadArtFor(trackId);
  const [localFailed, setLocalFailed] = useState(false);

  useEffect(() => {
    setLocalFailed(false);
  }, [savedSrc]);

  const src = localFailed ? remoteArtFor(trackId) : savedSrc;
  return (
    <span className={`dlib-cover ${className}`.trim()} style={style} aria-hidden="true">
      {!src ? (
        <Music2 size={large ? 28 : 16} />
      ) : !localFailed && isSavedFile(src) ? (
        <img
          src={src}
          alt=""
          className="dlib-cover-img"
          loading="lazy"
          decoding="async"
          draggable={false}
          onError={() => setLocalFailed(true)}
        />
      ) : (
        <ArtworkImage src={src} videoId={trackId} className="dlib-cover-img" variant={large ? "card" : "thumbnail"} />
      )}
    </span>
  );
}

/** Initials for an artist with no photo. */
function initials(name: string): string {
  const words = name
    .replace(/[^\p{L}\p{N}\s]/gu, "")
    .split(/\s+/)
    .filter(Boolean);
  return (words.length > 1 ? words[0][0] + words[1][0] : (words[0] ?? "?").slice(0, 2)).toUpperCase();
}

/** An artist's round photo, or their initials until (or unless) one is found. */
export function ArtistAvatar({ name, photo }: { name: string; photo?: string }) {
  return (
    <span className={`dlib-avatar${photo ? " has-photo" : ""}`} aria-hidden="true">
      {photo ? (
        <img src={sharpCoverUrl(photo, 240)} alt="" loading="lazy" decoding="async" draggable={false} referrerPolicy="no-referrer" />
      ) : (
        initials(name)
      )}
    </span>
  );
}

/** Whether the system asks for less motion. */
export function reducedMotion(): boolean {
  return typeof window !== "undefined" && typeof window.matchMedia === "function"
    ? window.matchMedia("(prefers-reduced-motion: reduce)").matches
    : false;
}

/**
 * A number that counts up to `target`: from zero when first shown, from where it stands when
 * the target changes. Jumps straight there when the system asks for less motion.
 */
export function useCountUp(target: number, ms = 900): number {
  const [shown, setShown] = useState(0);
  const at = useRef(0);

  useEffect(() => {
    const from = at.current;
    if (from === target) return;
    if (reducedMotion()) {
      at.current = target;
      setShown(target);
      return;
    }
    let frame = 0;
    const started = performance.now();
    const tick = (now: number) => {
      const progress = Math.min(1, (now - started) / ms);
      const eased = 1 - (1 - progress) ** 3;
      const value = progress < 1 ? from + (target - from) * eased : target;
      at.current = value;
      setShown(value);
      if (progress < 1) frame = requestAnimationFrame(tick);
    };
    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [target, ms]);

  return shown;
}

/** Renders a counting-up number through `children`, so only this small piece redraws each frame. */
export function CountUp({ value, children }: { value: number; children: (shown: number) => ReactNode }) {
  return <>{children(useCountUp(value))}</>;
}
