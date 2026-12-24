import { memo, useEffect, useState, type CSSProperties } from "react";
import { AlertCircle, Trash2 } from "lucide-react";
import { storageShares, type DiskSpace } from "../../lib/diskSpace";
import { clearAllDownloads, formatQualityLabel } from "../../lib/downloads";
import {
  formatSize,
  meterCells,
  sameLens,
  sizeParts,
  type Lens,
  type Library,
  type QualityShare,
} from "../../lib/downloadsLibrary";
import type { QualityTier } from "../../lib/downloads";
import { CountUp } from "./parts";

/* The storage ring: open at the bottom (the Orbit player's shape, as on Stats), filling clockwise. */
const R = 44;
const GAP = 0.14;
const START = 0.5 + GAP;
const SPAN = 1 - 2 * GAP;
/** A share this small still draws as a dot, so a few songs on a big disk can be seen. */
const SMALLEST_ARC = 0.012;

function ringPoint(turn: number) {
  const angle = turn * 2 * Math.PI;
  return { x: 50 + R * Math.sin(angle), y: 50 - R * Math.cos(angle) };
}

/** The ring's path from its start to `fraction` of the way round. */
function ringArc(fraction: number): string {
  const f = Math.min(1, Math.max(0, fraction));
  if (f <= 0) return "";
  const a = ringPoint(START);
  const b = ringPoint(START + f * SPAN);
  return `M ${a.x.toFixed(2)},${a.y.toFixed(2)} A ${R},${R} 0 ${f * SPAN > 0.5 ? 1 : 0} 1 ${b.x.toFixed(2)},${b.y.toFixed(2)}`;
}

/**
 * Disk space: a ring of the disk (downloads, everything else, free), the free space in the
 * middle, the numbers beside it, and Clear all (asks once more before deleting every song).
 */
export const StorageCard = memo(function StorageCard({
  space,
  savedCount,
  savedBytes,
  onChanged,
}: {
  space: DiskSpace | null;
  savedCount: number;
  savedBytes: number;
  /** Told after files were deleted, to read the disk again. */
  onChanged: () => void;
}) {
  const [confirming, setConfirming] = useState(false);
  const [clearing, setClearing] = useState(false);
  const [failed, setFailed] = useState(0);

  // A pending "Delete all?" quietly backs out after a few seconds.
  useEffect(() => {
    if (!confirming) return;
    const timer = window.setTimeout(() => setConfirming(false), 4000);
    return () => window.clearTimeout(timer);
  }, [confirming]);

  const handleClear = async () => {
    if (!confirming) {
      setConfirming(true);
      setFailed(0);
      return;
    }
    setConfirming(false);
    setClearing(true);
    try {
      setFailed(await clearAllDownloads());
    } finally {
      setClearing(false);
      onChanged();
    }
  };

  const shares = space ? storageShares(space, savedBytes) : null;
  const free = space ? sizeParts(space.availableBytes) : null;
  const other = space ? Math.max(0, space.totalBytes - space.availableBytes - savedBytes) : 0;
  const downloadsArc = shares && savedBytes > 0 ? Math.max(shares.downloads, SMALLEST_ARC) : 0;

  return (
    <section className="dlx-card dlib-side dlib-storage" aria-label="Storage">
      <h2 className="dlib-side-title">Storage</h2>
      {shares && space && free ? (
        <div className="dlib-storage-body">
          <div
            className="dlib-ring"
            role="img"
            aria-label={`${formatSize(space.availableBytes)} free of ${formatSize(space.totalBytes)}`}
          >
            <svg viewBox="0 0 100 100" aria-hidden="true">
              <path className="dlib-ring-rail" d={ringArc(1)} />
              <path className="dlib-ring-used" d={ringArc(shares.downloads + shares.other)} pathLength={1} />
              <path className="dlib-ring-downloads" d={ringArc(downloadsArc)} pathLength={1} />
            </svg>
            <div className="dlib-ring-text">
              <span className="dlib-ring-number">
                <CountUp value={space.availableBytes}>{(shown) => sizeParts(shown).value}</CountUp>
              </span>
              <span className="dlib-ring-label">{free.unit} free</span>
            </div>
            <span className="dlib-ring-total">of {formatSize(space.totalBytes)}</span>
          </div>
          <ul className="dlib-legend">
            <li>
              <i className="dlib-key is-downloads" aria-hidden="true" />
              Downloads
              <b>{formatSize(savedBytes)}</b>
            </li>
            <li>
              <i className="dlib-key is-other" aria-hidden="true" />
              Everything else
              <b>{formatSize(other)}</b>
            </li>
            <li>
              <i className="dlib-key is-free" aria-hidden="true" />
              Free
              <b>{formatSize(space.availableBytes)}</b>
            </li>
          </ul>
        </div>
      ) : (
        <p className="dlx-empty">Downloads use {formatSize(savedBytes)}.</p>
      )}
      {savedCount > 0 && (
        <button
          type="button"
          className={`dlx-pill-btn dlx-clear dlib-clear${confirming ? " is-confirming" : ""}`}
          onClick={() => void handleClear()}
          disabled={clearing}
          title={confirming ? "Click again to delete every downloaded song" : "Delete every downloaded song"}
        >
          <Trash2 size={13} />
          <span>
            {clearing
              ? "Clearing…"
              : confirming
                ? `Delete ${savedCount} ${savedCount === 1 ? "song" : "songs"}?`
                : "Clear all"}
          </span>
        </button>
      )}
      {failed > 0 && (
        <p className="dlx-row-error dlx-clear-error">
          <AlertCircle size={12} />
          {failed} {failed === 1 ? "song" : "songs"} couldn&apos;t be deleted.
        </p>
      )}
    </section>
  );
});

/** Cells in the quality meter. */
const METER_CELLS = 24;

const TIER_CLASS: Record<QualityTier, string> = {
  hi_res_lossless: "is-hires",
  lossless: "is-lossless",
  standard: "is-standard",
};

const TIER_HINT: Record<QualityTier, string> = {
  hi_res_lossless: "Above CD quality",
  lossless: "CD quality",
  standard: "Compressed",
};

/**
 * Sound quality: a meter of the library split into Hi-Res, Lossless and Standard, and a row
 * for each with its songs and size. With more than one quality, a row shows its songs in the
 * list.
 */
export const QualityCard = memo(function QualityCard({
  library,
  active,
  onPick,
}: {
  library: Library;
  active: Lens;
  onPick: (lens: Lens) => void;
}) {
  const { quality, bestSpec } = library;
  const cells = meterCells(
    quality.map((q) => q.count),
    METER_CELLS,
  );
  const meter = quality.flatMap((q, i) => Array.from({ length: cells[i] }, () => q.tier));
  const best = bestSpec ? formatQualityLabel(bestSpec.sampleRate, bestSpec.bitDepth) : null;
  const canFilter = quality.length > 1;

  const row = (q: QualityShare) => (
    <>
      <i className={`dlib-key ${TIER_CLASS[q.tier]}`} aria-hidden="true" />
      <span className="dlib-q-text">
        <span className="dlib-q-name">{q.label}</span>
        <span className="dlib-q-hint">{TIER_HINT[q.tier]}</span>
      </span>
      <span className="dlib-q-numbers">
        <b>{q.count}</b>
        <span>{formatSize(q.bytes)}</span>
      </span>
    </>
  );

  return (
    <section className="dlx-card dlib-side dlib-quality" aria-label="Sound quality">
      <h2 className="dlib-side-title">Sound quality</h2>
      <div
        className="dlib-meter"
        role="img"
        aria-label={quality.map((q) => `${q.count} ${q.label}`).join(", ")}
      >
        {meter.map((tier, k) => (
          <i key={k} className={TIER_CLASS[tier]} style={{ "--k": k } as CSSProperties} />
        ))}
      </div>
      <ul className="dlib-q-list">
        {quality.map((q) => {
          const lens: Lens = { kind: "quality", tier: q.tier };
          const on = sameLens(active, lens);
          return (
            <li key={q.tier}>
              {canFilter ? (
                <button
                  type="button"
                  className={`dlib-q-row${on ? " is-on" : ""}`}
                  onClick={() => onPick(lens)}
                  aria-pressed={on}
                  title={`Show ${q.label} songs`}
                >
                  {row(q)}
                </button>
              ) : (
                <div className="dlib-q-row">{row(q)}</div>
              )}
            </li>
          );
        })}
      </ul>
      {best && <p className="dlib-q-best">Best file: {best}</p>}
    </section>
  );
});
