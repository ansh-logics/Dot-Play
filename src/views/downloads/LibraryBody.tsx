import {
  memo,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type MouseEvent,
  type ReactNode,
} from "react";
import { ArrowDownUp, Play, Search, Shuffle, Trash2, X } from "lucide-react";
import type { DiskSpace } from "../../lib/diskSpace";
import { removeOfflineTrack } from "../../lib/downloads";
import {
  ALL_SONGS,
  SORT_CHOICES,
  addedLabel,
  defaultSort,
  formatLength,
  formatSize,
  formatTotalTime,
  groupTracks,
  lensAvailable,
  lensId,
  lensTitle,
  lensTracks,
  playedLabel,
  sameLens,
  searchTracks,
  sortTracks,
  type Lens,
  type Library,
  type LibraryTrack,
  type SortKey,
} from "../../lib/downloadsLibrary";
import type { CardContextMenuHandler } from "../types";
import { QualityCard, StorageCard } from "./LibraryRail";
import { ArtistShelf, MixShelf } from "./LibraryShelves";
import { DownloadCover, reducedMotion, shuffled, toPlayable, type PlayHandler } from "./parts";
// The Hi-Res tag before a title is styled here.
import "../../styles/playback-source.css";

/** Rows shown at first, and added by each "Show more". */
const PAGE = 60;
/** Rows that come in one after another when the list changes; the rest arrive together. */
const STAGGERED_ROWS = 14;
/** A song downloaded this recently is lit up when it lands in the list. */
const ARRIVAL_WINDOW_MS = 90_000;
const ARRIVAL_SHOWN_MS = 2600;

const NONE: ReadonlySet<string> = new Set();

/** The songs that have just finished downloading while the page is open (lit up briefly). */
function useNewArrivals(tracks: LibraryTrack[]): ReadonlySet<string> {
  const known = useRef<Set<string> | null>(null);
  const timer = useRef(0);
  const [fresh, setFresh] = useState<ReadonlySet<string>>(NONE);

  useEffect(() => () => window.clearTimeout(timer.current), []);

  useEffect(() => {
    const before = known.current;
    known.current = new Set(tracks.map((track) => track.trackId));
    if (!before) return;
    const now = Date.now();
    const arrived = tracks
      .filter((track) => !before.has(track.trackId) && now - track.downloadedAtUnix * 1000 < ARRIVAL_WINDOW_MS)
      .map((track) => track.trackId);
    if (arrived.length === 0) return;
    setFresh(new Set(arrived));
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => setFresh(NONE), ARRIVAL_SHOWN_MS);
  }, [tracks]);

  return fresh;
}

/** The bars that mark the current song; they move while it plays. */
function NowBars({ playing }: { playing: boolean }) {
  return (
    <span className={`dlib-bars${playing ? " is-playing" : ""}`} aria-hidden="true">
      <i />
      <i />
      <i />
    </span>
  );
}

/** What a row says beside its length: how often the song was played, or when it last was. */
type RowNote = "plays" | "played" | null;

const SongRow = memo(function SongRow({
  track,
  position,
  isCurrent,
  isPlaying,
  isNew,
  note,
  renderBadges,
  onPlay,
  onContextMenu,
}: {
  track: LibraryTrack;
  /** Its place in the list, from 0. */
  position: number;
  isCurrent: boolean;
  /** It is the current song and music is playing. */
  isPlaying: boolean;
  isNew: boolean;
  note: RowNote;
  renderBadges?: (track: LibraryTrack) => ReactNode;
  onPlay?: (track: LibraryTrack) => void;
  onContextMenu?: (e: MouseEvent, track: LibraryTrack) => void;
}) {
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);

  // A pending "Delete?" quietly backs out after a few seconds.
  useEffect(() => {
    if (!confirming) return;
    const timer = window.setTimeout(() => setConfirming(false), 3500);
    return () => window.clearTimeout(timer);
  }, [confirming]);

  const handleDelete = async () => {
    if (!confirming) {
      setConfirming(true);
      return;
    }
    setBusy(true);
    try {
      await removeOfflineTrack(track.trackId, true);
    } catch {
      setBusy(false);
      setConfirming(false);
    }
  };

  const length = formatLength(track.durationMs);
  const added = addedLabel(track.downloadedAtUnix);
  const badges = renderBadges?.(track);
  return (
    <li
      className={`dlib-row${isCurrent ? " is-current" : ""}${isNew ? " is-new" : ""}`}
      style={{ "--n": position < PAGE ? Math.min(position, STAGGERED_ROWS) : 0 } as CSSProperties}
      onContextMenu={onContextMenu ? (e) => onContextMenu(e, track) : undefined}
    >
      <button
        type="button"
        className="dlib-row-play"
        onClick={onPlay ? () => onPlay(track) : undefined}
        disabled={!onPlay}
        aria-label={`Play ${track.title} by ${track.artist}`}
        aria-current={isCurrent ? "true" : undefined}
      >
        <span className="dlib-row-index">{isCurrent ? <NowBars playing={isPlaying} /> : position + 1}</span>
        <span className="dlib-row-art">
          <DownloadCover trackId={track.trackId} />
          <span className="dlib-row-art-play" aria-hidden="true">
            <Play size={15} fill="currentColor" />
          </span>
        </span>
        <span className="dlib-row-text">
          <span className="dlib-row-title">
            {track.hiRes && (
              <span className="hires-tag" aria-label="Hi-Res">
                Hi-Res
              </span>
            )}
            {track.title}
          </span>
          <span className="dlib-row-sub">
            {track.artist}
            {track.album && track.album !== track.title && ` · ${track.album}`}
          </span>
        </span>
      </button>
      {badges && <span className="dlib-row-badges">{badges}</span>}
      {note === "plays" && (
        <span className="dlib-row-plays">
          {track.plays > 0 ? `${track.plays} ${track.plays === 1 ? "play" : "plays"}` : "Not played"}
        </span>
      )}
      {note === "played" && <span className="dlib-row-plays is-wide">{playedLabel(track.lastPlayed)}</span>}
      <span className="dlib-row-len">{length}</span>
      <span className="dlib-row-size">{formatSize(track.fileBytes)}</span>
      <span className="dlib-row-date" title={added ? new Date(track.downloadedAtUnix * 1000).toLocaleString() : undefined}>
        {added}
      </span>
      <button
        type="button"
        className={`dlx-icon-btn dlx-delete dlib-row-delete${confirming ? " is-confirming" : ""}`}
        onClick={() => void handleDelete()}
        disabled={busy}
        aria-label={confirming ? `Confirm delete ${track.title}` : `Delete ${track.title}`}
        title={confirming ? "Click again to delete the file" : "Delete"}
      >
        <Trash2 size={14} />
        {confirming && <span>Delete?</span>}
      </button>
    </li>
  );
});

export interface LibraryBodyProps {
  library: Library;
  /** The downloads disk, when the app could read it. */
  space: DiskSpace | null;
  /** Told after files were deleted, to read the disk again. */
  onStorageChanged: () => void;
  /** The current song, to mark its row, and whether music is playing. */
  currentVideoId?: string;
  isPlaying?: boolean;
  onPlay?: PlayHandler;
  /** Opens the app's right-click menu for a song. */
  onContextMenu?: CardContextMenuHandler;
  /** Extra details shown on a song's row (the page's own badges). */
  renderBadges?: (track: LibraryTrack) => ReactNode;
}

/**
 * Everything under the header: the mixes, the artists, and the song list with storage and
 * sound quality beside it. A mix, an artist or a quality picks which songs the list shows
 * (picking it again goes back to all songs); search narrows them and the sort orders them.
 */
export const LibraryBody = memo(function LibraryBody({
  library,
  space,
  onStorageChanged,
  currentVideoId,
  isPlaying = false,
  onPlay,
  onContextMenu,
  renderBadges,
}: LibraryBodyProps) {
  const [lens, setLens] = useState<Lens>(ALL_SONGS);
  const [query, setQuery] = useState("");
  const [sort, setSort] = useState<SortKey>("added");
  const [limit, setLimit] = useState(PAGE);
  const listRef = useRef<HTMLElement>(null);

  // A lens whose songs are gone (its last song deleted, a mix no longer offered) shows all songs,
  // and is let go of, so it does not come back by itself when such a song turns up again.
  const active = lensAvailable(library, lens) ? lens : ALL_SONGS;
  useEffect(() => {
    if (active !== lens) setLens(ALL_SONGS);
  }, [active, lens]);
  const inLens = useMemo(() => lensTracks(library, active), [library, active]);
  const visible = useMemo(() => sortTracks(searchTracks(inLens, query), sort), [inLens, query, sort]);
  const groups = useMemo(() => groupTracks(visible.slice(0, limit), sort), [visible, limit, sort]);
  // How many songs each heading holds in the whole list, not only in the rows shown so far.
  const groupTotals = useMemo(
    () => new Map(groupTracks(visible, sort).map((group) => [group.key, group.tracks.length])),
    [visible, sort],
  );
  const positions = useMemo(() => new Map(visible.map((track, i) => [track.trackId, i])), [visible]);
  const mixes = useMemo(() => library.mixes.filter((mix) => mix.lens.kind !== "all"), [library.mixes]);
  // A search that finds nothing in the picked mix, artist or quality: how many all songs hold.
  const elsewhere = useMemo(
    () => (active.kind !== "all" && visible.length === 0 ? searchTracks(library.tracks, query).length : 0),
    [active, visible.length, library.tracks, query],
  );
  const fresh = useNewArrivals(library.tracks);

  const pick = useCallback(
    (next: Lens) => {
      const target = sameLens(active, next) ? ALL_SONGS : next;
      setLens(target);
      setSort(defaultSort(target));
      setQuery("");
      setLimit(PAGE);
      // Bring the list into view when it is off screen (a tile far above it was picked).
      requestAnimationFrame(() => {
        const list = listRef.current;
        if (!list) return;
        const top = list.getBoundingClientRect().top;
        if (top < 0 || top > window.innerHeight * 0.55) {
          list.scrollIntoView({ behavior: reducedMotion() ? "auto" : "smooth", block: "start" });
        }
      });
    },
    [active],
  );

  const playList = useCallback(
    (list: LibraryTrack[], from: LibraryTrack | undefined = list[0]) => {
      if (onPlay && from) onPlay(toPlayable(from), list.map(toPlayable));
    },
    [onPlay],
  );
  const playRow = useCallback((track: LibraryTrack) => playList(visible, track), [playList, visible]);
  const openMenu = useCallback(
    (e: MouseEvent, track: LibraryTrack) =>
      onContextMenu?.(e, toPlayable(track), "card", { contextList: visible.map(toPlayable) }),
    [onContextMenu, visible],
  );

  if (library.totals.count === 0) {
    return (
      <div className="dlib-browser">
        <section className="dlx-card dlib-list" aria-label="Downloaded">
          <h2 className="dlib-h2">Nothing here yet</h2>
          <p className="dlx-empty">
            Songs you download are kept on this device and listed here, with mixes made from them.
          </p>
        </section>
        <aside className="dlib-rail">
          <StorageCard space={space} savedCount={0} savedBytes={0} onChanged={onStorageChanged} />
        </aside>
      </div>
    );
  }

  const title = lensTitle(active);
  const searching = query.trim().length > 0;
  const duration = visible.reduce((sum, track) => sum + (track.durationMs && track.durationMs > 0 ? track.durationMs : 0), 0);
  const meta = [
    searching
      ? `${visible.length} of ${inLens.length} songs`
      : `${visible.length} ${visible.length === 1 ? "song" : "songs"}`,
    duration > 0 ? formatTotalTime(duration) : null,
  ]
    .filter(Boolean)
    .join(" · ");
  const left = visible.length - limit;

  return (
    <>
      {mixes.length > 0 && (
        <MixShelf mixes={mixes} active={active} onPick={pick} onPlay={onPlay ? playList : undefined} />
      )}
      {library.artists.length > 1 && <ArtistShelf artists={library.artists} active={active} onPick={pick} />}

      <div className="dlib-browser">
        <section ref={listRef} className="dlx-card dlib-list" aria-label={title}>
          <div className="dlib-list-head">
            <div className="dlib-list-title">
              <h2 className="dlib-h2">{title}</h2>
              {active.kind !== "all" && (
                <button type="button" className="dlib-chip" onClick={() => pick(active)} title="Show all songs">
                  <X size={12} />
                  <span>All songs</span>
                </button>
              )}
              <span className="dlib-list-meta">{meta}</span>
            </div>
            <div className="dlib-tools">
              <label className="dlib-search">
                <Search size={14} aria-hidden="true" />
                <input
                  type="text"
                  inputMode="search"
                  value={query}
                  onChange={(e) => {
                    setQuery(e.target.value);
                    setLimit(PAGE);
                  }}
                  onKeyDown={(e) => {
                    if (e.key === "Escape" && query) {
                      e.stopPropagation();
                      setQuery("");
                    }
                  }}
                  placeholder="Search downloads"
                  aria-label="Search downloads"
                  spellCheck={false}
                  autoComplete="off"
                />
                {query && (
                  <button type="button" className="dlib-search-clear" onClick={() => setQuery("")} aria-label="Clear search">
                    <X size={13} />
                  </button>
                )}
              </label>
              <label className="dlib-sort" title="Sort">
                <ArrowDownUp size={14} aria-hidden="true" />
                <select
                  value={sort}
                  onChange={(e) => {
                    setSort(e.target.value as SortKey);
                    setLimit(PAGE);
                  }}
                  aria-label="Sort songs"
                >
                  {SORT_CHOICES.map((choice) => (
                    <option key={choice.value} value={choice.value}>
                      {choice.label}
                    </option>
                  ))}
                </select>
              </label>
              {onPlay && visible.length > 0 && (
                <>
                  <button
                    type="button"
                    className="dlib-tool is-play"
                    onClick={() => playList(visible)}
                    aria-label={`Play ${title}`}
                    title={`Play ${title}`}
                  >
                    <Play size={15} fill="currentColor" />
                  </button>
                  <button
                    type="button"
                    className="dlib-tool"
                    onClick={() => playList(shuffled(visible))}
                    aria-label={`Shuffle ${title}`}
                    title={`Shuffle ${title}`}
                  >
                    <Shuffle size={15} />
                  </button>
                </>
              )}
            </div>
          </div>

          {visible.length === 0 ? (
            <p className="dlx-empty dlib-nothing">
              {elsewhere > 0 ? `Nothing in ${title} matches “${query.trim()}”.` : `No downloads match “${query.trim()}”.`}
              {elsewhere > 0 && (
                <button
                  type="button"
                  className="dlib-link"
                  onClick={() => {
                    setLens(ALL_SONGS);
                    setSort("added");
                    setLimit(PAGE);
                  }}
                >
                  Show {elsewhere} in all songs
                </button>
              )}
              <button type="button" className="dlib-link" onClick={() => setQuery("")}>
                Clear search
              </button>
            </p>
          ) : (
            <div key={`${lensId(active)}:${sort}`} className="dlib-groups">
              {groups.map((group) => (
                <div key={group.key} className="dlib-group" role="group" aria-label={group.label || title}>
                  {group.label && (
                    <h3 className="dlib-group-label">
                      {group.label}
                      <span>{groupTotals.get(group.key) ?? group.tracks.length}</span>
                    </h3>
                  )}
                  <ul className="dlib-rows">
                    {group.tracks.map((track) => (
                      <SongRow
                        key={track.trackId}
                        track={track}
                        position={positions.get(track.trackId) ?? 0}
                        isCurrent={track.trackId === currentVideoId}
                        isPlaying={isPlaying && track.trackId === currentVideoId}
                        isNew={fresh.has(track.trackId)}
                        note={sort === "plays" ? "plays" : sort === "unplayed" ? "played" : null}
                        renderBadges={renderBadges}
                        onPlay={onPlay ? playRow : undefined}
                        onContextMenu={onContextMenu ? openMenu : undefined}
                      />
                    ))}
                  </ul>
                </div>
              ))}
              {left > 0 && (
                <button type="button" className="dlib-more" onClick={() => setLimit((n) => n + PAGE)}>
                  Show {Math.min(PAGE, left)} more
                  <span>{left} left</span>
                </button>
              )}
            </div>
          )}
        </section>

        <aside className="dlib-rail">
          <StorageCard
            space={space}
            savedCount={library.totals.count}
            savedBytes={library.totals.bytes}
            onChanged={onStorageChanged}
          />
          <QualityCard library={library} active={active} onPick={pick} />
        </aside>
      </div>
    </>
  );
});
