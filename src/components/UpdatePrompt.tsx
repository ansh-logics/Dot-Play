import { useEffect, useMemo, useRef, useState } from "react"
import { invoke } from "@tauri-apps/api/core"
import { listen } from "@tauri-apps/api/event"
import { Download } from "lucide-react"
import { AnimatePresence } from "motion/react"
import { APPEAR, useAppear } from "../lib/motion"
import { LiquidGlassSurface } from "./ui/LiquidGlassSurface"
import { shortenNotes } from "../lib/releaseNotes"

interface UpdateInfo {
  version: string
  currentVersion: string
  notes: string | null
}

interface UpdateProgress {
  downloaded: number
  total: number | null
}

/**
 * Announces a new release found by the Rust updater (src-tauri/src/updater.rs) and installs it
 * on request, with a short "What's new" from the release notes. "Later" hides it until the next
 * check finds the update again.
 */
export function UpdatePrompt() {
  const [update, setUpdate] = useState<UpdateInfo | null>(null)
  const [dismissed, setDismissed] = useState<string | null>(null)
  const [progress, setProgress] = useState<UpdateProgress | null>(null)

  useEffect(() => {
    // The announcement may have fired before this window loaded.
    invoke<UpdateInfo | null>("get_pending_update")
      .then((info) => info && setUpdate(info))
      .catch(() => {})
    const unlistenAvailable = listen<UpdateInfo>("update-available", (event) => {
      setUpdate(event.payload)
      setDismissed(null)
    })
    const unlistenProgress = listen<UpdateProgress>("update-progress", (event) => setProgress(event.payload))
    return () => {
      void unlistenAvailable.then((stop) => stop())
      void unlistenProgress.then((stop) => stop())
    }
  }, [])

  return (
    <AnimatePresence>
      {update && dismissed !== update.version && (
        <UpdateCard
          update={update}
          progress={progress}
          onProgress={setProgress}
          onLater={() => setDismissed(update.version)}
        />
      )}
    </AnimatePresence>
  )
}

interface UpdateCardProps {
  update: UpdateInfo
  progress: UpdateProgress | null
  onProgress: (progress: UpdateProgress | null) => void
  onLater: () => void
}

function UpdateCard({ update, progress, onProgress, onLater }: UpdateCardProps) {
  const cardRef = useRef<HTMLDivElement>(null)
  const leaving = useAppear(cardRef, APPEAR.toast)
  const [error, setError] = useState<string | null>(null)
  const notes = useMemo(() => shortenNotes(update.notes), [update.notes])
  const installing = progress !== null && !error
  const percent =
    progress?.total ? Math.min(100, Math.round((progress.downloaded / progress.total) * 100)) : null

  const install = () => {
    setError(null)
    onProgress({ downloaded: 0, total: null })
    // On success the app restarts into the new version, so only failures come back.
    invoke("install_update").catch((reason) => {
      setError(typeof reason === "string" ? reason : "The update couldn't be installed.")
      onProgress(null)
    })
  }

  return (
    <div className="update-prompt" role="status" aria-live="polite" data-leaving={leaving || undefined}>
      <LiquidGlassSurface ref={cardRef} as="div" variant="toast" radius={14} className="update-prompt-card">
        <div className="update-prompt-row">
          <div className="update-prompt-copy">
            <span className="update-prompt-title">dot(.)music {update.version} is available</span>
            <span className="update-prompt-sub">
              {error
                ? error
                : installing
                  ? percent === null
                    ? "Downloading…"
                    : percent < 100
                      ? `Downloading… ${percent}%`
                      : "Installing…"
                  : `You have ${update.currentVersion}.`}
            </span>
          </div>
        </div>
        {!installing && !error && (notes.summary || notes.points.length > 0) && (
          <div className="update-prompt-notes">
            <span className="update-prompt-notes-title">What's new</span>
            {notes.summary && <p className="update-prompt-summary">{notes.summary}</p>}
            {notes.points.length > 0 && (
              <ul className="update-prompt-points">
                {notes.points.map((point) => (
                  <li key={point}>{point}</li>
                ))}
              </ul>
            )}
          </div>
        )}
        {installing ? (
          <div className="update-prompt-bar" aria-hidden="true">
            <span style={{ width: `${percent ?? 8}%` }} />
          </div>
        ) : (
          <div className="update-prompt-actions">
            <button type="button" className="update-prompt-later" onClick={onLater}>
              Later
            </button>
            <button type="button" className="update-prompt-install" onClick={install}>
              <Download size={13} />
              {error ? "Try again" : "Restart to update"}
            </button>
          </div>
        )}
      </LiquidGlassSurface>
    </div>
  )
}
