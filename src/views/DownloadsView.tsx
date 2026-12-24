import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { AlertCircle, Download, FolderOpen, RotateCw, Settings2, Trash2, X } from "lucide-react";
import {
  buildDownloadsPage,
  cancelDownload,
  dismissDownload,
  downloadArtFor,
  downloadPhaseLabel,
  formatQualityLabel,
  formatTierLabel,
  getYtDlpStatus,
  installYtDlp,
  providerDisplayName,
  remoteArtFor,
  removeYtDlp,
  retryDownload,
  setDownloadConcurrency,
  useDownloadsSnapshot,
  type ActiveDownloadRow,
  type DownloadedTrack,
  type FailedDownloadRow,
  type ProviderInfo,
  type YtDlpStatus,
} from "../lib/downloads";
import { isTauriEnvironment, type SearchResult } from "../lib/search";
import { useDownloadsDiskSpace } from "../lib/diskSpace";
import {
  AUTO_AFTER_CHOICES,
  saveDownloadSettings,
  useDownloadFolder,
  useDownloadSettings,
} from "../lib/downloadSettings";
import type { QualityTier } from "../lib/downloads";
import { ArtworkImage } from "../components/ArtworkImage";
import { LibraryBody } from "./downloads/LibraryBody";
import { LibraryHero } from "./downloads/LibraryHero";
import { useDownloadsLibrary } from "./downloads/useDownloadsLibrary";
import type { CardContextMenuHandler } from "./types";
import "../styles/downloads.css";
import "../styles/downloads-library.css";

/** A cover saved on this device (served through the app's file protocol). */
function isSavedFile(src: string): boolean {
  return src.startsWith("asset:") || src.startsWith("http://asset.localhost");
}

/** Square cover with a plain note glyph when there is no artwork. */
function Cover({ trackId }: { trackId: string }) {
  const savedSrc = downloadArtFor(trackId);
  const [localFailed, setLocalFailed] = useState(false);

  useEffect(() => {
    setLocalFailed(false);
  }, [savedSrc]);

  const src = localFailed ? remoteArtFor(trackId) : savedSrc;
  return (
    <span className="dlx-cover" aria-hidden="true">
      {!src ? (
        <Download size={16} />
      ) : !localFailed && isSavedFile(src) ? (
        <img
          src={src}
          alt=""
          className="dlx-cover-img"
          loading="lazy"
          decoding="async"
          onError={() => setLocalFailed(true)}
        />
      ) : (
        <ArtworkImage src={src} videoId={trackId} className="dlx-cover-img" variant="thumbnail" />
      )}
    </span>
  );
}

function tierBadgeClass(tier: QualityTier): string {
  switch (tier) {
    case "hi_res_lossless":
      return "is-hires";
    case "lossless":
      return "is-lossless";
    case "standard":
      return "is-standard";
  }
}

function providerSpecText(qualities: QualityTier[]): string {
  const hasHiRes = qualities.includes("hi_res_lossless");
  const hasLossless = qualities.includes("lossless");
  if (hasHiRes && hasLossless) {
    return "Hi-Res (up to 24-bit / 192 kHz) & Lossless (16-bit / 44.1 kHz)";
  }
  if (hasHiRes) return "Hi-Res (up to 24-bit / 192 kHz)";
  if (hasLossless) return "Lossless (16-bit / 44.1 kHz)";
  return "Standard compressed audio";
}

function ActiveRow({ row, providers }: { row: ActiveDownloadRow; providers: ProviderInfo[] }) {
  const { job, phase, progress } = row;
  const pct = progress === null ? null : Math.round(progress * 100);
  const sourceName = providerDisplayName(job.providerId, providers);
  return (
    <li className="dlx-row is-active">
      <Cover trackId={job.track.id} />
      <div className="dlx-row-text">
        <span className="dlx-row-title">{job.track.title}</span>
        <span className="dlx-row-sub">{job.track.artist}</span>
        <div className="dlx-badges">
          {sourceName && <span className="dlx-badge is-source">{sourceName}</span>}
          <span className={`dlx-badge ${tierBadgeClass(job.targetQuality)}`}>
            {formatTierLabel(job.targetQuality)}
          </span>
        </div>
        <div className="dlx-bar" role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={pct ?? undefined}>
          <i className={`dlx-bar-fill${pct === null ? " is-indeterminate" : ""}`} style={pct === null ? undefined : { width: `${pct}%` }} />
        </div>
      </div>
      <span className="dlx-step">
        {downloadPhaseLabel(phase)}
        {phase === "downloading" && pct !== null && <b className="dlx-pct">{pct}%</b>}
      </span>
      <button
        type="button"
        className="dlx-icon-btn"
        onClick={() => void cancelDownload(job.jobId)}
        aria-label={`Cancel download of ${job.track.title}`}
        title="Cancel"
      >
        <X size={15} />
      </button>
    </li>
  );
}

function FailedRow({ row }: { row: FailedDownloadRow }) {
  const { job, message } = row;
  return (
    <li className="dlx-row is-failed">
      <Cover trackId={job.track.id} />
      <div className="dlx-row-text">
        <span className="dlx-row-title">{job.track.title}</span>
        <span className="dlx-row-error">
          <AlertCircle size={12} />
          {message}
        </span>
      </div>
      <button type="button" className="dlx-pill-btn" onClick={() => void retryDownload(job)}>
        <RotateCw size={13} />
        <span>Retry</span>
      </button>
      <button
        type="button"
        className="dlx-icon-btn"
        onClick={() => dismissDownload(job.jobId)}
        aria-label={`Dismiss ${job.track.title}`}
        title="Dismiss"
      >
        <X size={15} />
      </button>
    </li>
  );
}

/** The source and quality badges on a downloaded song's row. */
function SavedBadges({ track, providers }: { track: DownloadedTrack; providers: ProviderInfo[] }) {
  const sourceName = providerDisplayName(track.providerId, providers);
  const qualitySpecs = formatQualityLabel(track.sampleRate, track.bitDepth);
  const qualityText = qualitySpecs
    ? `${formatTierLabel(track.quality)} · ${qualitySpecs}`
    : formatTierLabel(track.quality);
  return (
    <span className="dlx-badges">
      {sourceName && <span className="dlx-badge is-source">{sourceName}</span>}
      <span className={`dlx-badge ${tierBadgeClass(track.quality)}`}>{qualityText}</span>
    </span>
  );
}

const QUALITY_CHOICES: { value: QualityTier; label: string; hint: string }[] = [
  { value: "hi_res_lossless", label: "Hi-Res", hint: "Studio quality, up to 24-bit / 192 kHz. Biggest files." },
  { value: "lossless", label: "Lossless", hint: "CD quality, 16-bit / 44.1 kHz. About half the size." },
  { value: "standard", label: "Standard", hint: "Compressed. Smallest files." },
];

function qualityHint(value: QualityTier): string {
  return QUALITY_CHOICES.find((c) => c.value === value)?.hint ?? "";
}

/** A row of choices where one is picked (a segmented control). */
function Segmented<T extends string | number>({
  label,
  value,
  choices,
  onChange,
}: {
  label: string;
  value: T;
  choices: { value: T; label: string }[];
  onChange: (value: T) => void;
}) {
  return (
    <div className="dlx-seg" role="radiogroup" aria-label={label}>
      {choices.map((choice) => (
        <button
          key={String(choice.value)}
          type="button"
          role="radio"
          aria-checked={choice.value === value}
          className={`dlx-seg-btn${choice.value === value ? " is-on" : ""}`}
          onClick={() => onChange(choice.value)}
        >
          {choice.label}
        </button>
      ))}
    </div>
  );
}

/** An on/off switch with its words beside it. */
function Toggle({
  checked,
  onChange,
  title,
  hint,
}: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  title: string;
  hint?: string;
}) {
  return (
    <label className="dlx-toggle">
      <span className="dlx-toggle-text">
        <span className="dlx-set-title">{title}</span>
        {hint && <span className="dlx-set-hint">{hint}</span>}
      </span>
      <input type="checkbox" className="dlx-switch" checked={checked} onChange={(e) => onChange(e.target.checked)} />
    </label>
  );
}

/** Download settings: quality, source server, automatic downloads and where files are saved. */
function SettingsCard({
  providers,
  ytDlpStatus,
  onYtDlpChange,
}: {
  providers: ProviderInfo[];
  ytDlpStatus: YtDlpStatus;
  onYtDlpChange: (next: YtDlpStatus) => void;
}) {
  const settings = useDownloadSettings();
  const { maxConcurrency } = useDownloadsSnapshot();
  const { folder, error, busy, choose, reset } = useDownloadFolder();
  const [ytBusy, setYtBusy] = useState(false);
  const [ytError, setYtError] = useState<string | null>(null);

  const handleInstallYtDlp = async () => {
    setYtBusy(true);
    setYtError(null);
    try {
      onYtDlpChange(await installYtDlp());
    } catch (err) {
      setYtError(err instanceof Error ? err.message : String(err));
    } finally {
      setYtBusy(false);
    }
  };

  const handleRemoveYtDlp = async () => {
    setYtBusy(true);
    setYtError(null);
    try {
      onYtDlpChange(await removeYtDlp());
    } catch (err) {
      setYtError(err instanceof Error ? err.message : String(err));
    } finally {
      setYtBusy(false);
    }
  };
  return (
    <section className="dlx-card dlx-settings" aria-label="Download settings">
      <div className="dlx-card-head">
        <Settings2 size={17} className="dlx-storage-icon" aria-hidden="true" />
        <h2 className="dlx-card-title">Download settings</h2>
      </div>

      <div className="dlx-set">
        <div className="dlx-set-row">
          <span className="dlx-set-text">
            <span className="dlx-set-title">Quality</span>
            <span className="dlx-set-hint">{qualityHint(settings.quality)}</span>
          </span>
          <Segmented
            label="Download quality"
            value={settings.quality}
            choices={QUALITY_CHOICES}
            onChange={(quality) => saveDownloadSettings({ quality })}
          />
        </div>

        {providers.length > 0 && (
          <div className="dlx-set-block">
            <span className="dlx-set-text">
              <span className="dlx-set-title">Download server</span>
              <span className="dlx-set-hint">
                Choose Automatic to try servers in order, or pick a specific server below.
              </span>
            </span>
            <div className="dlx-sources" role="radiogroup" aria-label="Download server">
              <button
                type="button"
                role="radio"
                aria-checked={settings.preferredProvider === null}
                className={`dlx-source-card${settings.preferredProvider === null ? " is-on" : ""}`}
                onClick={() => saveDownloadSettings({ preferredProvider: null })}
              >
                <span className="dlx-source-head">
                  <span className="dlx-source-name">Automatic (best available)</span>
                </span>
                <span className="dlx-source-spec">
                  Tries servers in priority order and falls back if a track isn&apos;t found.
                </span>
              </button>
              {providers.map((provider) => {
                const selected = settings.preferredProvider === provider.id;
                return (
                  <button
                    key={provider.id}
                    type="button"
                    role="radio"
                    aria-checked={selected}
                    className={`dlx-source-card${selected ? " is-on" : ""}`}
                    onClick={() => saveDownloadSettings({ preferredProvider: provider.id })}
                  >
                    <span className="dlx-source-head">
                      <span className="dlx-source-name">{provider.displayName}</span>
                      <span className="dlx-badges">
                        {provider.supportedQualities.map((tier) => (
                          <span key={tier} className={`dlx-badge ${tierBadgeClass(tier)}`}>
                            {tier === "hi_res_lossless" ? "Hi-Res" : formatTierLabel(tier)}
                          </span>
                        ))}
                      </span>
                    </span>
                    <span className="dlx-source-spec">
                      {providerSpecText(provider.supportedQualities)}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        <Toggle
          checked={settings.allowLower}
          onChange={(allowLower) => saveDownloadSettings({ allowLower })}
          title="Use a lower quality when needed"
          hint="If a song isn't available in your quality, download the next best one instead of failing."
        />

        <div className="dlx-set-row">
          <span className="dlx-set-text">
            <span className="dlx-set-title">Downloads at once</span>
            <span className="dlx-set-hint">
              More at once finishes a queue faster. 1 or 2 is lightest on slower machines.
            </span>
          </span>
          <Segmented
            label="Downloads at once"
            value={maxConcurrency}
            choices={[1, 2, 3, 4].map((n) => ({ value: n, label: String(n) }))}
            onChange={(value) => {
              saveDownloadSettings({ concurrency: value });
              void setDownloadConcurrency(value);
            }}
          />
        </div>

        <Toggle
          checked={settings.autoDownload}
          onChange={(autoDownload) => saveDownloadSettings({ autoDownload })}
          title="Download songs as you listen"
          hint="A song you play downloads by itself once you've heard part of it."
        />

        {settings.autoDownload && (
          <div className="dlx-set-sub">
            <div className="dlx-set-row">
              <span className="dlx-set-text">
                <span className="dlx-set-title">After hearing</span>
              </span>
              <Segmented
                label="Download after hearing"
                value={settings.autoAfter}
                choices={AUTO_AFTER_CHOICES.map((v) => ({ value: v as number, label: v >= 1 ? "Whole song" : `${Math.round(v * 100)}%` }))}
                onChange={(autoAfter) => saveDownloadSettings({ autoAfter })}
              />
            </div>
            <div className="dlx-set-row">
              <span className="dlx-set-text">
                <span className="dlx-set-title">Quality for these</span>
                <span className="dlx-set-hint">{qualityHint(settings.autoQuality)}</span>
              </span>
              <Segmented
                label="Quality for automatic downloads"
                value={settings.autoQuality}
                choices={QUALITY_CHOICES}
                onChange={(autoQuality) => saveDownloadSettings({ autoQuality })}
              />
            </div>
          </div>
        )}

        <div className="dlx-set-row">
          <span className="dlx-set-text">
            <span className="dlx-set-title">YouTube fallback (yt-dlp)</span>
            <span className="dlx-set-hint">
              {ytDlpStatus.installed
                ? ytDlpStatus.managed
                  ? "Installed in app data. Used automatically when Hi-Res and Lossless aren't available."
                  : `Using system yt-dlp (${ytDlpStatus.path ?? "PATH"}).`
                : "Not installed. Install yt-dlp so downloads can fall back to YouTube when lossless servers fail."}
            </span>
          </span>
          <div className="dlx-folder-actions">
            {ytDlpStatus.installed ? (
              ytDlpStatus.managed && (
                <button
                  type="button"
                  className="dlx-pill-btn"
                  onClick={() => void handleRemoveYtDlp()}
                  disabled={ytBusy}
                >
                  <Trash2 size={13} />
                  <span>{ytBusy ? "Removing…" : "Remove"}</span>
                </button>
              )
            ) : (
              <button
                type="button"
                className="dlx-play-btn"
                onClick={() => void handleInstallYtDlp()}
                disabled={ytBusy}
              >
                <Download size={14} />
                <span>{ytBusy ? "Installing…" : "Install yt-dlp"}</span>
              </button>
            )}
          </div>
        </div>
        {ytError && (
          <p className="dlx-row-error dlx-clear-error">
            <AlertCircle size={12} />
            {ytError}
          </p>
        )}

        <div className="dlx-set-row dlx-folder">
          <span className="dlx-set-text">
            <span className="dlx-set-title">Save downloads to</span>
            <span className="dlx-folder-path" title={folder?.path}>
              {folder ? folder.path : "…"}
            </span>
            <span className="dlx-set-hint">New downloads go here. Songs already downloaded stay where they are.</span>
          </span>
          <div className="dlx-folder-actions">
            <button type="button" className="dlx-pill-btn" onClick={() => void choose()} disabled={busy}>
              <FolderOpen size={14} />
              <span>Change…</span>
            </button>
            {folder?.isCustom && (
              <button type="button" className="dlx-icon-btn" onClick={() => void reset()} disabled={busy}>
                <span>Use default</span>
              </button>
            )}
          </div>
        </div>
        {error && (
          <p className="dlx-row-error dlx-clear-error">
            <AlertCircle size={12} />
            {error}
          </p>
        )}
      </div>
    </section>
  );
}

export interface DownloadsViewProps {
  /** Plays `track` with `list` as what comes next (the player picks up from the track). */
  onPlay?: (track: SearchResult, list: SearchResult[]) => void;
  /** Opens the app's right-click menu for a song. */
  onContextMenu?: CardContextMenuHandler;
  /** The current song, to mark its row. */
  currentVideoId?: string;
  /** Whether music is playing (the current row's bars move). */
  isPlaying?: boolean;
}

export function DownloadsView({ onPlay, onContextMenu, currentVideoId, isPlaying }: DownloadsViewProps = {}) {
  const { jobs, offline, providers } = useDownloadsSnapshot();
  const page = useMemo(() => buildDownloadsPage(jobs, offline), [jobs, offline]);
  const library = useDownloadsLibrary(offline);
  const { space, refresh: refreshSpace } = useDownloadsDiskSpace(page.savedBytes);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const toggleSettings = useCallback(() => setSettingsOpen((v) => !v), []);
  const renderBadges = useCallback(
    (track: DownloadedTrack) => <SavedBadges track={track} providers={providers} />,
    [providers],
  );
  const [ytDlpStatus, setYtDlpStatus] = useState<YtDlpStatus>({
    installed: false,
    path: null,
    managed: false,
  });
  const [ytPopup, setYtPopup] = useState<{ kind: "missing" | "failed"; row: FailedDownloadRow } | null>(null);
  const [ytModalBusy, setYtModalBusy] = useState(false);
  const [ytModalError, setYtModalError] = useState<string | null>(null);
  const promptedRef = useRef<Set<string>>(new Set());

  useEffect(() => {
    if (!isTauriEnvironment()) return;
    void getYtDlpStatus().then(setYtDlpStatus);
  }, []);

  useEffect(() => {
    if (!isTauriEnvironment() || page.failed.length === 0) return;
    const unseen = page.failed.find((row) => !promptedRef.current.has(row.job.jobId));
    if (!unseen) return;
    const isYtDlpFailure = unseen.message.toLowerCase().includes("yt-dlp");
    if (!ytDlpStatus.installed) {
      promptedRef.current.add(unseen.job.jobId);
      setYtModalError(null);
      setYtPopup({ kind: "missing", row: unseen });
    } else if (isYtDlpFailure) {
      promptedRef.current.add(unseen.job.jobId);
      setYtModalError(null);
      setYtPopup({ kind: "failed", row: unseen });
    }
  }, [page.failed, ytDlpStatus.installed]);

  const handlePopupInstallAndRetry = async () => {
    if (!ytPopup) return;
    setYtModalBusy(true);
    setYtModalError(null);
    try {
      const nextStatus = await installYtDlp();
      setYtDlpStatus(nextStatus);
      const targetJob = ytPopup.row.job;
      setYtPopup(null);
      await retryDownload(targetJob);
    } catch (err) {
      setYtModalError(err instanceof Error ? err.message : String(err));
    } finally {
      setYtModalBusy(false);
    }
  };

  if (!isTauriEnvironment()) {
    return (
      <div className="dlx">
        <header className="dlx-hero">
          <span className="dlx-kicker">On this device</span>
          <h1 className="dlx-title">Downloads</h1>
          <p className="dlx-note">Downloads work in the desktop app.</p>
        </header>
      </div>
    );
  }

  const { active, failed } = page;

  return (
    <div className="dlx" aria-label="Downloads">
      <LibraryHero
        library={library}
        space={space}
        activeCount={active.length}
        onPlay={onPlay}
        settingsOpen={settingsOpen}
        onToggleSettings={toggleSettings}
      />

      {settingsOpen && (
        <SettingsCard
          providers={providers}
          ytDlpStatus={ytDlpStatus}
          onYtDlpChange={setYtDlpStatus}
        />
      )}

      {ytPopup && (
        <div className="dlx-modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="dlx-yt-modal-title">
          <div className="dlx-modal">
            <div className="dlx-modal-head">
              <AlertCircle size={18} className="dlx-modal-icon" />
              <h2 id="dlx-yt-modal-title" className="dlx-modal-title">
                {ytPopup.kind === "missing" ? "yt-dlp is not installed" : "yt-dlp fallback failed"}
              </h2>
              <button
                type="button"
                className="dlx-icon-btn"
                onClick={() => setYtPopup(null)}
                aria-label="Close popup"
              >
                <X size={15} />
              </button>
            </div>
            <p className="dlx-modal-body">
              {ytPopup.kind === "missing"
                ? `“${ytPopup.row.job.track.title}” couldn't be downloaded from lossless servers, and yt-dlp isn't installed for YouTube fallback. Install yt-dlp now and retry?`
                : `“${ytPopup.row.job.track.title}” failed in yt-dlp: ${ytPopup.row.message}`}
            </p>
            {ytModalError && (
              <p className="dlx-row-error dlx-clear-error">
                <AlertCircle size={12} />
                {ytModalError}
              </p>
            )}
            <div className="dlx-modal-actions">
              <button
                type="button"
                className="dlx-pill-btn"
                onClick={() => setYtPopup(null)}
                disabled={ytModalBusy}
              >
                <span>Not now</span>
              </button>
              <button
                type="button"
                className="dlx-play-btn"
                onClick={() => void handlePopupInstallAndRetry()}
                disabled={ytModalBusy}
              >
                <Download size={14} />
                <span>
                  {ytModalBusy
                    ? "Installing…"
                    : ytPopup.kind === "missing"
                      ? "Install yt-dlp & Retry"
                      : "Reinstall yt-dlp & Retry"}
                </span>
              </button>
            </div>
          </div>
        </div>
      )}

      {active.length > 0 && (
        <section className="dlx-card" aria-label="Downloading">
          <div className="dlx-card-head">
            <h2 className="dlx-card-title">Downloading</h2>
            <span className="dlx-count">{active.length}</span>
          </div>
          <ul className="dlx-list">
            {active.map((row) => (
              <ActiveRow key={row.job.jobId} row={row} providers={providers} />
            ))}
          </ul>
        </section>
      )}

      {failed.length > 0 && (
        <section className="dlx-card" aria-label="Couldn't download">
          <div className="dlx-card-head">
            <h2 className="dlx-card-title">Couldn&apos;t download</h2>
            <span className="dlx-count is-error">{failed.length}</span>
          </div>
          <ul className="dlx-list">
            {failed.map((row) => (
              <FailedRow key={row.job.jobId} row={row} />
            ))}
          </ul>
        </section>
      )}

      <LibraryBody
        library={library}
        space={space}
        onStorageChanged={refreshSpace}
        currentVideoId={currentVideoId}
        isPlaying={isPlaying}
        onPlay={onPlay}
        onContextMenu={onContextMenu}
        renderBadges={renderBadges}
      />
    </div>
  );
}
