import { memo, type CSSProperties } from "react";
import type { MoodTile } from "../lib/moods";
import { SectionHeader } from "./SectionHeader";

interface MoodTilesProps {
  tiles: MoodTile[];
  onOpen: (tile: MoodTile) => void;
}

/** The row of mood cards on Home. Each opens a mix of songs for that mood. */
export const MoodTiles = memo(function MoodTiles({ tiles, onOpen }: MoodTilesProps) {
  if (tiles.length === 0) return null;
  return (
    <section className="content-section mood-tiles-section">
      <SectionHeader title="Moods" />
      <div className="mood-tiles-row">
        {tiles.map((tile) => (
          <button
            key={tile.id}
            type="button"
            className={tile.photo ? "mood-tile has-photo" : "mood-tile"}
            style={{ "--mood-gradient": tile.gradient } as CSSProperties}
            onClick={() => onOpen(tile)}
            aria-label={tile.id === "for-you" ? "For you mix" : `${tile.label} mix`}
          >
            {tile.photo && <img className="mood-tile-photo" src={tile.photo} alt="" loading="lazy" draggable={false} />}
            <span className="mood-tile-shade" aria-hidden="true" />
            <span className="mood-tile-label">{tile.label}</span>
          </button>
        ))}
      </div>
    </section>
  );
});
