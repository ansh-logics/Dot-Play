import { memo, useState, type CSSProperties, type MouseEvent } from "react";
import { Play } from "lucide-react";
import { artistOf, type DeviceSong } from "../../lib/deviceLibrary";
import { deviceCover } from "../../lib/deviceSongs";
import { formatLength } from "../../lib/downloadsLibrary";
import { plainCover } from "../../lib/plainCover";
import { isHiRes } from "../../lib/playbackSource";

/** Rows (and tiles) shown at first, and added by each "Show more". */
export const PAGE = 80;
/** Rows that come in one after another; the rest arrive together. */
const STAGGERED_ROWS = 14;

/** "1 song", "12 songs". */
export const countLabel = (count: number): string => `${count.toLocaleString()} ${count === 1 ? "song" : "songs"}`;

/** A song's picture; the drawn one when the file has none or it can't be read. */
export function SongCover({ song, className = "", style }: { song: DeviceSong; className?: string; style?: CSSProperties }) {
  const src = deviceCover(song);
  const [broken, setBroken] = useState<string | null>(null);
  return (
    <span className={`dlib-cover ${className}`.trim()} style={style} aria-hidden="true">
      <img
        src={broken === src ? plainCover(song.album ?? song.title) : src}
        alt=""
        className="dlib-cover-img"
        loading="lazy"
        decoding="async"
        draggable={false}
        onError={() => setBroken(src)}
      />
    </span>
  );
}

interface RowProps {
  song: DeviceSong;
  /** Its place in the list, from 0. */
  position: number;
  isCurrent: boolean;
  isPlaying: boolean;
  /** Inside an album the album's name is left out. */
  inAlbum: boolean;
  onPlay: (song: DeviceSong) => void;
  onMenu: (event: MouseEvent, song: DeviceSong) => void;
}

const SongRow = memo(function SongRow({ song, position, isCurrent, isPlaying, inAlbum, onPlay, onMenu }: RowProps) {
  return (
    <li
      className={`dlib-row${isCurrent ? " is-current" : ""}`}
      style={{ "--n": position < PAGE ? Math.min(position, STAGGERED_ROWS) : 0 } as CSSProperties}
      onContextMenu={(event) => onMenu(event, song)}
    >
      <button
        type="button"
        className="dlib-row-play"
        onClick={() => onPlay(song)}
        aria-label={`Play ${song.title} by ${artistOf(song)}`}
        aria-current={isCurrent ? "true" : undefined}
      >
        <span className="dlib-row-index">
          {isCurrent ? (
            <span className={`dlib-bars${isPlaying ? " is-playing" : ""}`} aria-hidden="true">
              <i />
              <i />
              <i />
            </span>
          ) : (
            position + 1
          )}
        </span>
        <span className="dlib-row-art">
          <SongCover song={song} />
          <span className="dlib-row-art-play" aria-hidden="true">
            <Play size={15} fill="currentColor" />
          </span>
        </span>
        <span className="dlib-row-text">
          <span className="dlib-row-title">
            {isHiRes(song.sampleRate, song.bitDepth) && (
              <span className="hires-tag" aria-label="Hi-Res">
                Hi-Res
              </span>
            )}
            {song.title}
          </span>
          <span className="dlib-row-sub">
            {artistOf(song)}
            {!inAlbum && song.album && song.album !== song.title && ` · ${song.album}`}
          </span>
        </span>
      </button>
      <span className="ondev-format">{song.format}</span>
      <span className="dlib-row-len">{formatLength(song.durationMs)}</span>
    </li>
  );
});

export function SongList({
  songs,
  currentId,
  isPlaying,
  inAlbum = false,
  onPlay,
  onMenu,
}: {
  songs: DeviceSong[];
  currentId: string | undefined;
  isPlaying: boolean;
  inAlbum?: boolean;
  onPlay: (song: DeviceSong) => void;
  onMenu: (event: MouseEvent, song: DeviceSong) => void;
}) {
  const [limit, setLimit] = useState(PAGE);
  return (
    <>
      <ul className="dlib-rows">
        {songs.slice(0, limit).map((song, i) => (
          <SongRow
            key={song.id}
            song={song}
            position={i}
            isCurrent={song.id === currentId}
            isPlaying={isPlaying && song.id === currentId}
            inAlbum={inAlbum}
            onPlay={onPlay}
            onMenu={onMenu}
          />
        ))}
      </ul>
      <ShowMore left={songs.length - limit} onMore={() => setLimit((n) => n + PAGE)} />
    </>
  );
}

export function ShowMore({ left, onMore }: { left: number; onMore: () => void }) {
  if (left <= 0) return null;
  return (
    <button type="button" className="dlib-more" onClick={onMore}>
      Show {Math.min(PAGE, left)} more
      <span>{left} left</span>
    </button>
  );
}
