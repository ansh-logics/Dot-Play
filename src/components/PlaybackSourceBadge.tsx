import type { ReactNode } from "react";
import { HardDrive, HardDriveDownload } from "lucide-react";
import { usePlaybackSource } from "../lib/playbackSource";
import "../styles/playback-source.css";

/** A small play-button mark for streaming (a plain shape, not a brand logo). */
function StreamGlyph({ size }: { size: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
      {/* The triangle is a real hole, so the mark reads on any surface. */}
      <path
        fillRule="evenodd"
        fill="currentColor"
        opacity="0.9"
        d="M7 5h10a4.5 4.5 0 0 1 4.5 4.5v5A4.5 4.5 0 0 1 17 19H7a4.5 4.5 0 0 1-4.5-4.5v-5A4.5 4.5 0 0 1 7 5zm3 4.2v5.6l4.8-2.8z"
      />
    </svg>
  );
}

/**
 * Where the song is playing from: "YouTube" when streaming, "Downloaded" when it plays from
 * the file. `compact` is the size for an artist line. Hi-Res is shown by HiResTag, by the title.
 */
export function PlaybackSourceBadge({
  videoId,
  className = "",
  compact = false,
}: {
  videoId: string | undefined;
  className?: string;
  compact?: boolean;
}) {
  const source = usePlaybackSource(videoId);
  if (!videoId) return null;
  const local = source.kind !== "youtube";
  const FileIcon = source.kind === "device" ? HardDrive : HardDriveDownload;
  const iconSize = compact ? 11 : 13;
  return (
    <span
      className={`psrc ${local ? "is-download" : "is-youtube"}${compact ? " is-compact" : ""} ${className}`.trim()}
      title={source.detail}
      aria-label={source.detail}
      role="note"
    >
      {local ? <FileIcon size={iconSize} aria-hidden="true" /> : <StreamGlyph size={iconSize + 2} />}
      <span className="psrc-label">{source.label}</span>
    </span>
  );
}

/**
 * A player's artist with the playing-from badge after it, so the source reads with the song's
 * details. Goes inside the artist's own element, which takes the `has-source` class: the
 * artist's name gives way (…) and the badge keeps its size.
 */
export function ArtistWithSource({ videoId, children }: { videoId: string | undefined; children: ReactNode }) {
  return (
    <>
      <span className="psrc-artist">{children}</span>
      <PlaybackSourceBadge videoId={videoId} compact />
    </>
  );
}

/**
 * "Hi-Res" in black and white, set in front of the song's name when it plays from a
 * downloaded file above CD quality. Sized from the title it sits in.
 */
export function HiResTag({ videoId }: { videoId: string | undefined }) {
  const source = usePlaybackSource(videoId);
  if (!videoId || !source.hiRes) return null;
  return (
    <span className="hires-tag" title={source.detail} aria-label="Hi-Res">
      Hi-Res
    </span>
  );
}
