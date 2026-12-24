import { Fragment, memo, type CSSProperties, type ReactNode } from "react";
import { Play, Settings2, Shuffle } from "lucide-react";
import type { DiskSpace } from "../../lib/diskSpace";
import { formatQualityLabel } from "../../lib/downloads";
import {
  addedLabel,
  formatLength,
  formatSize,
  sizeParts,
  timeParts,
  type Library,
  type LibraryTrack,
} from "../../lib/downloadsLibrary";
import { CountUp, DownloadCover, shuffled, toPlayable, type PlayHandler } from "./parts";

/** How many of the newest covers fan out in the header. */
const FAN_COVERS = 5;

/**
 * Where each cover of the fan sits, newest first: 0 is the middle, the rest step out to the
 * sides (an even number of covers straddles the middle).
 */
function fanSlots(count: number): number[] {
  return (count % 2 === 1 ? [0, 1, -1, 2, -2] : [-0.5, 0.5, -1.5, 1.5]).slice(0, count);
}

/** The newest downloads as a fan of covers; a cover plays its song. */
function CoverFan({ tracks, onPlay }: { tracks: LibraryTrack[]; onPlay?: (track: LibraryTrack) => void }) {
  const slots = fanSlots(tracks.length);
  return (
    <div className="dlib-fan" role="group" aria-label="Latest downloads">
      {tracks.map((track, i) => {
        const label = `${track.title} by ${track.artist}`;
        return (
          <button
            key={track.trackId}
            type="button"
            className="dlib-fan-card"
            style={{ "--p": slots[i], "--a": Math.abs(slots[i]), "--d": i, "--z": tracks.length - i } as CSSProperties}
            onClick={onPlay ? () => onPlay(track) : undefined}
            disabled={!onPlay}
            aria-label={`Play ${label}`}
            title={label}
          >
            <DownloadCover trackId={track.trackId} className="dlib-fan-cover" large />
          </button>
        );
      })}
    </div>
  );
}

function Cell({ label, sub, children }: { label: string; sub?: string; children: ReactNode }) {
  return (
    <div className="dlib-cell">
      <span className="dlib-cell-label">{label}</span>
      <span className="dlib-cell-value">{children}</span>
      {sub && <span className="dlib-cell-sub">{sub}</span>}
    </div>
  );
}

/** The best sound quality in the library, as the strip's last cell. */
function qualityCell(library: Library): { label: string; count: number; sub: string } {
  const { totals, quality, bestSpec } = library;
  if (totals.hiRes > 0) {
    const spec = bestSpec ? formatQualityLabel(bestSpec.sampleRate, bestSpec.bitDepth) : null;
    return { label: "Hi-Res", count: totals.hiRes, sub: spec ? `up to ${spec}` : "above CD quality" };
  }
  const lossless = quality.find((q) => q.tier === "lossless");
  if (lossless) return { label: "Lossless", count: lossless.count, sub: "CD quality" };
  return { label: "Standard", count: totals.count, sub: "compressed audio" };
}

export interface LibraryHeroProps {
  library: Library;
  /** The downloads disk, when the app could read it. */
  space: DiskSpace | null;
  /** Songs downloading or waiting right now. */
  activeCount: number;
  onPlay?: PlayHandler;
  settingsOpen: boolean;
  onToggleSettings: () => void;
}

/**
 * The top of the Downloads page: how many songs are on this device (counting up), what is
 * new, Play / Shuffle / Settings, the newest covers fanned out, and a strip of totals (play
 * time, size on disk with the free space, artists, and the best sound quality).
 */
export const LibraryHero = memo(function LibraryHero({
  library,
  space,
  activeCount,
  onPlay,
  settingsOpen,
  onToggleSettings,
}: LibraryHeroProps) {
  const { tracks, totals, artists } = library;
  const empty = totals.count === 0;
  const noun = totals.count === 1 ? "song" : "songs";
  const play = (list: LibraryTrack[], from: LibraryTrack | undefined = list[0]) => {
    if (onPlay && from) onPlay(toPlayable(from), list.map(toPlayable));
  };

  const lengthsKnown = totals.count - totals.unknownDurations;
  const best = qualityCell(library);
  const news =
    totals.addedThisWeek > 0
      ? `${totals.addedThisWeek} new this week`
      : tracks[0]
        ? `Last added ${addedLabel(tracks[0].downloadedAtUnix)}`
        : "";

  return (
    <>
      <header className="dlib-hero">
        <div className="dlib-hero-main">
          <span className="dlx-kicker">Downloads</span>
          <h1 className="dlib-total" aria-label={`${totals.count} ${noun} on this device`}>
            <span className="dlib-total-number" aria-hidden="true">
              <CountUp value={totals.count}>{(shown) => Math.round(shown).toLocaleString()}</CountUp>
            </span>
          </h1>
          <span className="dlib-total-unit">{noun} on this device</span>
          <p className="dlx-note dlib-note">
            {empty ? (
              "Tap the download button in the player, or right-click a song and choose Download."
            ) : (
              <>
                {news}
                {activeCount > 0 && (
                  <span className="dlib-live">
                    <i aria-hidden="true" />
                    {activeCount} downloading
                  </span>
                )}
              </>
            )}
          </p>
          <div className="dlx-hero-actions">
            {onPlay && !empty && (
              <>
                <button type="button" className="dlx-play-btn" onClick={() => play(tracks)}>
                  <Play size={16} fill="currentColor" />
                  <span>Play</span>
                </button>
                <button type="button" className="dlx-pill-btn dlx-shuffle-btn" onClick={() => play(shuffled(tracks))}>
                  <Shuffle size={15} />
                  <span>Shuffle</span>
                </button>
              </>
            )}
            <button
              type="button"
              className={`dlx-pill-btn dlx-settings-btn${settingsOpen ? " is-on" : ""}`}
              onClick={onToggleSettings}
              aria-expanded={settingsOpen}
            >
              <Settings2 size={15} />
              <span>Settings</span>
            </button>
          </div>
        </div>
        {!empty && (
          <CoverFan tracks={tracks.slice(0, FAN_COVERS)} onPlay={onPlay ? (track) => play(tracks, track) : undefined} />
        )}
      </header>

      {!empty && (
        <section className="dlib-strip" aria-label="Totals">
          <Cell
            label="Play time"
            sub={lengthsKnown > 0 ? `about ${formatLength(totals.durationMs / lengthsKnown)} a song` : "lengths not saved"}
          >
            {lengthsKnown > 0 ? (
              <CountUp value={totals.durationMs}>
                {(shown) =>
                  timeParts(shown).map((part) => (
                    <Fragment key={part.unit}>
                      {part.value}
                      <small>{part.unit}</small>
                    </Fragment>
                  ))
                }
              </CountUp>
            ) : (
              "–"
            )}
          </Cell>
          <Cell
            label="On disk"
            sub={space ? `${formatSize(space.availableBytes)} free` : `${formatSize(totals.bytes / totals.count)} a song`}
          >
            <CountUp value={totals.bytes}>
              {(shown) => {
                const size = sizeParts(shown);
                return (
                  <>
                    {size.value}
                    <small>{size.unit}</small>
                  </>
                );
              }}
            </CountUp>
          </Cell>
          <Cell label={totals.artists === 1 ? "Artist" : "Artists"} sub={artists[0] ? `most from ${artists[0].name}` : undefined}>
            <CountUp value={totals.artists}>{(shown) => Math.round(shown).toLocaleString()}</CountUp>
          </Cell>
          <Cell label={best.label} sub={best.sub}>
            <CountUp value={best.count}>{(shown) => Math.round(shown).toLocaleString()}</CountUp>
            <small>{best.count === 1 ? "song" : "songs"}</small>
          </Cell>
        </section>
      )}
    </>
  );
});
