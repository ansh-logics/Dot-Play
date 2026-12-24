import { memo, useEffect, useRef, useState, type CSSProperties } from "react";
import { Play } from "lucide-react";
import { useArtistPhotos } from "../../lib/artistPhotos";
import {
  formatTotalTime,
  sameLens,
  type ArtistGroup,
  type Lens,
  type LibraryTrack,
  type Mix,
} from "../../lib/downloadsLibrary";
import { ArtistAvatar, DownloadCover } from "./parts";

/** Covers stacked on a mix's tile. */
const STACK_COVERS = 3;

/**
 * The mixes as tiles: a stack of covers, the name, how many songs and how long. The tile
 * shows the mix in the song list; its play button starts it right away.
 */
export const MixShelf = memo(function MixShelf({
  mixes,
  active,
  onPick,
  onPlay,
}: {
  mixes: Mix[];
  active: Lens;
  onPick: (lens: Lens) => void;
  onPlay?: (tracks: LibraryTrack[]) => void;
}) {
  return (
    <section className="dlib-shelf" aria-label="Mixes">
      <div className="dlib-shelf-head">
        <h2 className="dlib-h2">Mixes</h2>
        <span className="dlib-shelf-hint">Made from what you&apos;ve saved</span>
      </div>
      <div className="dlib-mixes" style={{ "--mixes": mixes.length } as CSSProperties}>
        {mixes.map((mix, i) => {
          const on = sameLens(active, mix.lens);
          const count = mix.tracks.length;
          return (
            <div key={mix.id} className={`dlib-mix${on ? " is-on" : ""}`} style={{ "--i": i } as CSSProperties}>
              <button type="button" className="dlib-mix-open" onClick={() => onPick(mix.lens)} aria-pressed={on}>
                <span className="dlib-mix-stack" aria-hidden="true">
                  {mix.tracks.slice(0, STACK_COVERS).map((track, k) => (
                    <DownloadCover
                      key={track.trackId}
                      trackId={track.trackId}
                      className="dlib-mix-cover"
                      large
                      style={{ "--k": k } as CSSProperties}
                    />
                  ))}
                </span>
                <span className="dlib-mix-title">{mix.title}</span>
                <span className="dlib-mix-meta">
                  {count} {count === 1 ? "song" : "songs"}
                  {mix.durationMs > 0 && <span className="dlib-mix-time"> · {formatTotalTime(mix.durationMs)}</span>}
                </span>
                <span className="dlib-mix-hint">{mix.hint}</span>
              </button>
              {onPlay && (
                <button
                  type="button"
                  className="dlib-mix-play"
                  onClick={() => onPlay(mix.tracks)}
                  aria-label={`Play ${mix.title}`}
                  title={`Play ${mix.title}`}
                >
                  <Play size={16} fill="currentColor" />
                </button>
              )}
            </div>
          );
        })}
      </div>
    </section>
  );
});

/** Artists shown before "All artists" is asked for. */
const ARTISTS_SHOWN = 12;
/** Artists shown at most, and how many of them get a photo looked up. */
const ARTISTS_MAX = 60;
const ARTIST_PHOTOS = 24;

/** The artists as round photos, most songs first; one shows that artist's songs in the list. */
export const ArtistShelf = memo(function ArtistShelf({
  artists,
  active,
  onPick,
}: {
  artists: ArtistGroup[];
  active: Lens;
  onPick: (lens: Lens) => void;
}) {
  const [all, setAll] = useState(false);
  const rowRef = useRef<HTMLDivElement>(null);
  // Whether the one-line row holds more artists than fit across (the rest are off its edge).
  const [cut, setCut] = useState(false);
  const shown = artists.slice(0, all ? ARTISTS_MAX : ARTISTS_SHOWN);
  const photos = useArtistPhotos(shown.slice(0, ARTIST_PHOTOS).map((artist) => artist.name));
  const more = Math.min(artists.length, ARTISTS_MAX) - ARTISTS_SHOWN;
  const capped = artists.length > ARTISTS_MAX;

  useEffect(() => {
    const row = rowRef.current;
    if (!row || all || typeof ResizeObserver === "undefined") return;
    const measure = () => setCut(row.scrollWidth > row.clientWidth + 1);
    measure();
    const watcher = new ResizeObserver(measure);
    watcher.observe(row);
    return () => watcher.disconnect();
  }, [all, shown.length]);

  return (
    <section className="dlib-shelf" aria-label="Artists">
      <div className="dlib-shelf-head">
        <h2 className="dlib-h2">Artists</h2>
        <span className="dlib-shelf-hint">
          {artists.length} on this device
        </span>
        {(all || more > 0 || cut) && (
          <button type="button" className="dlib-link" onClick={() => setAll((v) => !v)} aria-expanded={all}>
            {all ? "Show fewer" : capped ? `Top ${ARTISTS_MAX}` : "All artists"}
          </button>
        )}
      </div>
      <div ref={rowRef} className={`dlib-artists${all ? " is-all" : ""}`}>
        {shown.map((artist) => {
          const lens: Lens = { kind: "artist", name: artist.name };
          const on = sameLens(active, lens);
          return (
            <button
              key={artist.name}
              type="button"
              className={`dlib-artist${on ? " is-on" : ""}`}
              onClick={() => onPick(lens)}
              aria-pressed={on}
              title={`${artist.name}: ${artist.count} ${artist.count === 1 ? "song" : "songs"}`}
            >
              <ArtistAvatar name={artist.name} photo={photos[artist.name]} />
              <span className="dlib-artist-name">{artist.name}</span>
              <span className="dlib-artist-count">
                {artist.count} {artist.count === 1 ? "song" : "songs"}
              </span>
            </button>
          );
        })}
      </div>
    </section>
  );
});
