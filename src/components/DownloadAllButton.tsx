import { useState } from "react";
import { Check, Download } from "lucide-react";
import { downloadAll, downloadSummary, useDownloadsVersion } from "../lib/downloads";
import { isTauriEnvironment, type SearchResult } from "../lib/search";
import "../styles/download-all.css";

/**
 * Downloads every song of a playlist or album (they join the download queue; ones already
 * downloaded or on their way are skipped). While they download, a ring fills with how many
 * are done; when all are, it shows a tick.
 */
export function DownloadAllButton({ tracks, className }: { tracks: SearchResult[]; className: string }) {
  useDownloadsVersion();
  const [starting, setStarting] = useState(false);
  if (!isTauriEnvironment()) return null;

  const ids = tracks.map((t) => t.videoId).filter((id): id is string => Boolean(id));
  const { total, done, active } = downloadSummary(ids);
  const allDone = total > 0 && done === total;
  const busy = active > 0 || starting;
  const share = total > 0 ? done / total : 0;

  const label = allDone
    ? `All ${total} songs downloaded`
    : busy
      ? `Downloading: ${done} of ${total} done`
      : done > 0
        ? `Download the other ${total - done} songs`
        : `Download all ${total} songs`;

  const handleClick = async () => {
    if (allDone || busy || total === 0) return;
    setStarting(true);
    try {
      await downloadAll(tracks);
    } finally {
      setStarting(false);
    }
  };

  return (
    <button
      type="button"
      className={`${className} dla-btn${busy ? " is-busy" : ""}${allDone ? " is-done" : ""}`}
      onClick={() => void handleClick()}
      disabled={total === 0}
      aria-label={label}
      title={label}
    >
      {busy && (
        <svg className="dla-ring" viewBox="0 0 36 36" aria-hidden="true">
          <circle className="dla-ring-track" cx="18" cy="18" r="16" />
          <circle
            className="dla-ring-fill"
            cx="18"
            cy="18"
            r="16"
            pathLength={100}
            strokeDasharray={`${Math.max(4, share * 100)} 100`}
          />
        </svg>
      )}
      {allDone ? <Check size={17} /> : <Download size={17} />}
    </button>
  );
}
