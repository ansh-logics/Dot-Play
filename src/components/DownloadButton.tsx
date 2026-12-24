import { AlertCircle, Check, Download, Loader2 } from "lucide-react";
import { cancelDownload, enqueueDownload, useTrackDownloadState } from "../lib/downloads";
import { isTauriEnvironment, type SearchResult } from "../lib/search";

interface DownloadButtonProps {
  track: SearchResult;
  className: string;
  size: number;
}

/** Download toggle shared across the player pill and sidebar player. */
export function DownloadButton({ track, className, size }: DownloadButtonProps) {
  const state = useTrackDownloadState(track.videoId);
  if (!isTauriEnvironment() || !track.videoId) return null;

  const isActive = state.phase === "active";
  const isCompleted = state.phase === "completed";
  const isFailed = state.phase === "failed";

  const pct =
    typeof state.progress === "number" ? ` ${Math.round(state.progress * 100)}%` : "";

  const label = isActive
    ? `Downloading${pct}. Click to cancel`
    : isCompleted
      ? "Downloaded"
      : isFailed
        ? `${state.errorMessage ?? "Download failed"}. Click to try again`
        : "Download";

  const handleClick = (e: React.MouseEvent<HTMLButtonElement>) => {
    e.stopPropagation();
    if (isActive && state.jobId) {
      void cancelDownload(state.jobId);
      return;
    }
    if (isCompleted) return;
    // In the quality chosen in Download settings (a lower one when allowed and needed).
    void enqueueDownload(track);
  };

  return (
    <button
      type="button"
      className={`${className} download-btn ${isCompleted ? "is-active" : ""}`}
      onClick={handleClick}
      aria-pressed={isCompleted}
      aria-label={label}
      title={label}
    >
      {isActive ? (
        <Loader2 size={size} className="player-pill-spin" />
      ) : isCompleted ? (
        <Check size={size} />
      ) : isFailed ? (
        <AlertCircle size={size} />
      ) : (
        <Download size={size} />
      )}
    </button>
  );
}
