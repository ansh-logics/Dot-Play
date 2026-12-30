import { DOWNLOADS } from "../lib/features";
import { activateOnKey } from "../lib/a11y";
import { memo, useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type MouseEvent as ReactMouseEvent, type PointerEvent as ReactPointerEvent, type ReactNode } from "react";
import { gapAt, isRealMove } from "../lib/reorder";
import { Bookmark, BookmarkCheck, GripVertical, Pencil, ChevronLeft, CornerDownRight, ListEnd, ListX, Play, Radio, Search, Shuffle, Trash2, Upload, X } from "lucide-react";
import { ArtworkImage } from "../components/ArtworkImage";
import { ArtistLinks } from "../components/ArtistLinks";
import { DownloadAllButton } from "../components/DownloadAllButton";
import { cleanDisplayTitle } from "../lib/displayText";
import { useArtwork } from "../lib/imagePipeline";
import { SOURCE_NAMES, type ImportSource } from "../lib/imports";
import type { PlaylistDetails, PlaylistTrack, SearchResult } from "../lib/search";
import { NO_SELECTION, clickSelection, selectedItems, type RowSelection } from "../lib/selection";
import { useArtworkPalette } from "../lib/useArtworkPalette";
import type { CardContextMenuHandler } from "./types";

/** How long a dropped row takes to glide into its place; matches the CSS. */
const DROP_SETTLE_MS = 190;

interface PlaylistViewProps {
  playlist: PlaylistDetails;
  currentVideoId: string | undefined;
  onBack: () => void;
  onSelectTrack: (track: SearchResult, contextList?: SearchResult[]) => void;
  onAppendToQueue: (tracks: SearchResult[]) => void;
  onPlayNext: (track: SearchResult) => void;
  onAddToQueue: (track: SearchResult) => void;
  onContextMenu: CardContextMenuHandler;
  /** Imported playlists: a song that wasn't found was clicked. */
  onFindMissing?: (track: PlaylistTrack) => void;
  /** Imported playlists: keep it on YouTube Music too, or delete the local copy. */
  importActions?: { onSaveToYouTube?: () => void; onDelete: () => void };
  /** Shown under the songs (a mood mix lists the mood's own playlists there). */
  footer?: ReactNode;
  /** The listener can edit this playlist, so selected songs can be removed from it. */
  onRemoveTracks?: (tracks: SearchResult[]) => void;
  /** Saves it to the library or takes it out. Absent when this page can't be saved. */
  onToggleSaved?: () => void;
  /** Plays the radio built from this album or playlist. Absent when it has none. */
  onStartRadio?: () => void;
  /** Opens the edit dialog. Present only on the listener's own YouTube Music playlist. */
  onEdit?: () => void;
  /** Deletes the listener's own YouTube Music playlist, after a second click. */
  onDelete?: () => void;
  /** Moves the row at `from` into the gap `to` (0 = top, the row count = end). Present only when the listener can reorder this playlist. */
  onMoveTrack?: (from: number, to: number) => void;
}

const ALBUM_KINDS = ["Album", "Single", "EP"];

/** "3:45" or "1:02:03" → seconds; 0 when unreadable. */
function durationSeconds(text: string): number {
  const parts = text.split(":").map(Number);
  if (parts.length < 2 || parts.some(Number.isNaN)) return 0;
  return parts.reduce((total, part) => total * 60 + part, 0);
}

function formatTotal(seconds: number): string {
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min`;
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return rest ? `${hours} hr ${rest} min` : `${hours} hr`;
}

function shuffled<T>(items: T[]): T[] {
  const out = items.slice();
  for (let i = out.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [out[i], out[j]] = [out[j], out[i]];
  }
  return out;
}

/**
 * An opened album or playlist: an immersive banner washed in the cover's colours that runs
 * the full width of the window, then the songs. Once the banner scrolls away a slim bar
 * keeps the title and Play at the top.
 */
export const PlaylistView = memo(function PlaylistView({
  playlist,
  currentVideoId,
  onBack,
  onSelectTrack,
  onAppendToQueue,
  onPlayNext,
  onAddToQueue,
  onContextMenu,
  onFindMissing,
  importActions,
  footer,
  onRemoveTracks,
  onToggleSaved,
  onStartRadio,
  onEdit,
  onDelete,
  onMoveTrack,
}: PlaylistViewProps) {
  const { tracks: allTracks } = playlist;
  // Imported songs that weren't found stay listed but never play.
  const tracks = allTracks.filter((t) => !t.missing);
  const isAlbum = playlist.id.startsWith("MPRE") || ALBUM_KINDS.includes(playlist.kind ?? "");
  const sourceName = playlist.source ? SOURCE_NAMES[playlist.source as ImportSource] : undefined;
  const kind = sourceName ? `${playlist.kind ?? "Playlist"} · Imported from ${sourceName}` : (playlist.kind ?? (isAlbum ? "Album" : "Playlist"));
  const title = cleanDisplayTitle(playlist.title);

  // Same URL the cover resolves to, so the colours match the pixels on screen.
  const { currentUrl: artUrl } = useArtwork({
    sourceUrl: playlist.thumbnailUrl,
    artworkKey: playlist.id,
    variant: "hero",
    priority: true,
  });
  const palette = useArtworkPalette(artUrl || undefined);

  const rootRef = useRef<HTMLDivElement>(null);
  const heroRef = useRef<HTMLElement>(null);
  const [condensed, setCondensed] = useState(false);

  // Scroll drives the banner: the background drifts slower than the page, the cover eases
  // back, and past the banner the slim bar takes over. Written as CSS variables, so
  // scrolling never re-renders the song list.
  useEffect(() => {
    const root = rootRef.current;
    const hero = heroRef.current;
    const scroller = hero?.closest<HTMLElement>(".app-main-content");
    if (!root || !hero || !scroller) return;
    // The slim bar is fixed over the scroll area's top edge (not the scrollbar).
    const place = () => {
      const rect = scroller.getBoundingClientRect();
      root.style.setProperty("--bar-top", `${rect.top}px`);
      root.style.setProperty("--bar-left", `${rect.left}px`);
      root.style.setProperty("--bar-width", `${scroller.clientWidth}px`);
    };
    const resize = new ResizeObserver(place);
    resize.observe(scroller);
    let frame = 0;
    const update = () => {
      frame = 0;
      const height = hero.offsetHeight || 1;
      const progress = Math.min(1, Math.max(0, scroller.scrollTop / height));
      hero.style.setProperty("--hero-progress", progress.toFixed(3));
      setCondensed(progress > 0.82);
    };
    const onScroll = () => {
      if (!frame) frame = requestAnimationFrame(update);
    };
    scroller.scrollTop = 0;
    place();
    update();
    scroller.addEventListener("scroll", onScroll, { passive: true });
    return () => {
      scroller.removeEventListener("scroll", onScroll);
      cancelAnimationFrame(frame);
      resize.disconnect();
    };
  }, [playlist.id]);

  const descriptionRef = useRef<HTMLParagraphElement>(null);
  // Delete takes two clicks: the first arms the button for a few seconds.
  const [deleteArmed, setDeleteArmed] = useState(false);
  useEffect(() => {
    if (!deleteArmed) return;
    const timer = window.setTimeout(() => setDeleteArmed(false), 3000);
    return () => window.clearTimeout(timer);
  }, [deleteArmed]);
  const [descriptionOpen, setDescriptionOpen] = useState(false);
  const [descriptionClipped, setDescriptionClipped] = useState(false);
  useLayoutEffect(() => {
    setDescriptionOpen(false);
  }, [playlist.id]);
  useLayoutEffect(() => {
    const el = descriptionRef.current;
    if (el && !descriptionOpen) setDescriptionClipped(el.scrollHeight > el.clientHeight + 1);
  }, [playlist.description, descriptionOpen]);

  const toItem = (track: PlaylistTrack): SearchResult => ({
    videoId: track.videoId,
    title: track.title,
    artist: track.artist,
    // Keeps the credited artists clickable in the mini player and Now Playing.
    artists: track.artists,
    thumbnailUrl: track.thumbnailUrl,
    playlistId: playlist.id,
    itemType: "song",
  });
  const playFrom = (list: PlaylistTrack[]) => {
    if (list.length > 0) onSelectTrack(toItem(list[0]), list);
  };

  // Selecting several songs: Cmd/Ctrl-click a row to start, Shift-click for a range. While
  // anything is selected a plain click selects too, and Esc or Clear ends it.
  // The selection belongs to one list of songs: another playlist, or this one after songs
  // were added or removed, starts with nothing selected.
  const selectionScope = `${playlist.id}:${allTracks.length}`;
  const [selectionState, setSelectionState] = useState({ scope: selectionScope, value: NO_SELECTION });
  const selection = selectionState.scope === selectionScope ? selectionState.value : NO_SELECTION;
  const setSelection = (next: RowSelection | ((current: RowSelection) => RowSelection)) =>
    setSelectionState((state) => {
      const current = state.scope === selectionScope ? state.value : NO_SELECTION;
      return { scope: selectionScope, value: typeof next === "function" ? next(current) : next };
    });
  const selecting = selection.selected.size > 0;

  // Drag a row by its grip to a new place, the way lists move on a phone: the row lifts and
  // follows the pointer, the rows it passes slide out of its way, and it settles where it lands.
  const rowsRef = useRef<HTMLDivElement>(null);
  /** Where the pointer, the list and its rows were when the drag began. */
  const dragStartRef = useRef<{ y: number; listTop: number; rows: Array<{ top: number; bottom: number }> } | null>(null);
  const settleTimerRef = useRef<number | null>(null);
  const [drag, setDrag] = useState<{
    from: number;
    /** The gap the lifted row is over. */
    over: number;
    /** How far the lifted row has moved from where it started, in px. */
    dy: number;
    /** One row's share of the list's height, the distance a passed row slides. */
    rowHeight: number;
    /** Let go: the row is gliding into its place. */
    settling: boolean;
  } | null>(null);
  useEffect(
    () => () => {
      if (settleTimerRef.current) window.clearTimeout(settleTimerRef.current);
    },
    [],
  );
  const canReorder = Boolean(onMoveTrack) && !selecting && allTracks.length > 1;
  const gripHandlers = (idx: number) => ({
    onPointerDown: (e: ReactPointerEvent<HTMLSpanElement>) => {
      const list = rowsRef.current;
      if (e.button !== 0 || drag || !list) return;
      e.preventDefault();
      e.stopPropagation();
      e.currentTarget.setPointerCapture(e.pointerId);
      const rows = Array.from(list.children).map((row) => {
        const { top, bottom } = row.getBoundingClientRect();
        return { top, bottom };
      });
      const neighbour = rows[idx + 1] ? rows[idx + 1].top - rows[idx].top : rows[idx].top - rows[idx - 1].top;
      dragStartRef.current = { y: e.clientY, listTop: list.getBoundingClientRect().top, rows };
      setDrag({ from: idx, over: idx, dy: 0, rowHeight: neighbour, settling: false });
    },
    onPointerMove: (e: ReactPointerEvent<HTMLSpanElement>) => {
      const start = dragStartRef.current;
      const list = rowsRef.current;
      if (!drag || drag.settling || !start || !list) return;
      // The list may have scrolled under the pointer since the drag began.
      const scrolled = list.getBoundingClientRect().top - start.listTop;
      const dy = e.clientY - start.y - scrolled;
      const row = start.rows[drag.from];
      setDrag({ ...drag, dy, over: gapAt(start.rows, (row.top + row.bottom) / 2 + dy) });
    },
    onPointerUp: () => {
      if (!drag || drag.settling) return;
      const { from, over, rowHeight } = drag;
      const moves = isRealMove(allTracks.length, from, over);
      const steps = moves ? (over > from ? over - 1 - from : over - from) : 0;
      // Glide into the gap first; the list takes its new order once the row is there.
      setDrag({ ...drag, dy: steps * rowHeight, settling: true });
      settleTimerRef.current = window.setTimeout(() => {
        settleTimerRef.current = null;
        dragStartRef.current = null;
        if (moves) onMoveTrack?.(from, over);
        setDrag(null);
      }, DROP_SETTLE_MS);
    },
    onPointerCancel: () => {
      dragStartRef.current = null;
      setDrag(null);
    },
    onClick: (e: ReactMouseEvent) => e.stopPropagation(),
  });
  /** The lifted row follows the pointer; rows between it and its gap slide one row over. */
  const dragStyle = (idx: number): CSSProperties | undefined => {
    if (!drag) return undefined;
    if (idx === drag.from) return { transform: `translateY(${drag.dy}px)` };
    const shift =
      drag.from < idx && idx < drag.over ? -drag.rowHeight : drag.over <= idx && idx < drag.from ? drag.rowHeight : 0;
    return shift ? { transform: `translateY(${shift}px)` } : undefined;
  };
  useEffect(() => {
    if (!selecting) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== "Escape") return;
      // Esc ends the selection first; it must not also leave the page.
      e.stopImmediatePropagation();
      e.preventDefault();
      setSelectionState((state) => ({ ...state, value: NO_SELECTION }));
    };
    window.addEventListener("keydown", onKey, { capture: true });
    return () => window.removeEventListener("keydown", onKey, { capture: true });
  }, [selecting]);
  const selectedTracks = selectedItems(allTracks, selection).filter((t) => !t.missing);
  const withSelected = (act: (items: SearchResult[]) => void) => {
    const items = selectedTracks.map(toItem);
    setSelection(NO_SELECTION);
    if (items.length > 0) act(items);
  };

  const totalSeconds = allTracks.reduce((sum, t) => sum + durationSeconds(t.duration), 0);
  const songCount = playlist.trackCount || (allTracks.length > 0 ? `${allTracks.length} ${allTracks.length === 1 ? "song" : "songs"}` : "");
  const lead = playlist.artist ?? playlist.author;
  const meta = [
    playlist.year,
    songCount,
    !playlist.trackCount && totalSeconds > 0 ? formatTotal(totalSeconds) : null,
  ].filter(Boolean);

  const tint = palette
    ? ({
        "--hero-c1": palette.colors[0],
        "--hero-c2": palette.colors[1],
        "--hero-c3": palette.colors[2],
        "--hero-base": palette.base,
      } as CSSProperties)
    : undefined;

  return (
    <div ref={rootRef} className={`playlist-detail-view ${isAlbum ? "is-album" : ""}`} style={tint}>
      <div className={`album-sticky-bar ${condensed ? "is-shown" : ""}`} aria-hidden={!condensed}>
        <button type="button" className="album-glass-btn is-small" onClick={onBack} aria-label="Back" tabIndex={condensed ? 0 : -1}>
          <ChevronLeft size={16} />
        </button>
        <ArtworkImage src={playlist.thumbnailUrl} alt="" className="album-sticky-art" variant="thumbnail" />
        <span className="album-sticky-title">{title}</span>
        <button
          type="button"
          className="album-play-btn is-small"
          onClick={() => playFrom(tracks)}
          disabled={tracks.length === 0}
          aria-label={`Play ${title}`}
          tabIndex={condensed ? 0 : -1}
        >
          <Play size={14} fill="currentColor" strokeWidth={0} />
        </button>
      </div>

      <header ref={heroRef} className="album-hero">
        <div className="album-hero-backdrop" aria-hidden="true">
          {artUrl && <img className="album-hero-blur" src={artUrl} alt="" referrerPolicy="no-referrer" />}
          <div className="album-hero-tint" />
          <div className="album-hero-fade" />
        </div>

        <button type="button" className="album-glass-btn album-back" onClick={onBack} aria-label="Back" title="Back">
          <ChevronLeft size={18} />
        </button>

        <div className="album-hero-content">
          <div className="album-cover">
            <ArtworkImage src={playlist.thumbnailUrl} alt={title} className="album-cover-img" variant="hero" priority />
          </div>

          <div className="album-info">
            <span className="album-kind">{kind}</span>
            <h1 className="album-title" title={title}>
              {title}
            </h1>
            {(lead || meta.length > 0) && (
              <p className="album-meta">
                {lead && (
                  <span className="album-meta-lead">
                    <ArtistLinks artist={lead} artists={playlist.artists} />
                  </span>
                )}
                {meta.map((part, i) => (
                  <span key={i}>{part}</span>
                ))}
              </p>
            )}
            {playlist.description && (
              <div className="album-description-wrap">
                <p ref={descriptionRef} className={`album-description ${descriptionOpen ? "is-open" : ""}`}>
                  {playlist.description}
                </p>
                {(descriptionClipped || descriptionOpen) && (
                  <button type="button" className="album-more-btn" onClick={() => setDescriptionOpen((v) => !v)}>
                    {descriptionOpen ? "Less" : "More"}
                  </button>
                )}
              </div>
            )}

            <div className="album-actions">
              <button
                type="button"
                className="album-play-btn"
                onClick={() => playFrom(tracks)}
                disabled={tracks.length === 0}
                aria-label="Play"
                title="Play"
              >
                <Play size={20} fill="currentColor" strokeWidth={0} />
              </button>
              <button
                type="button"
                className="album-glass-btn"
                onClick={() => playFrom(shuffled(tracks))}
                disabled={tracks.length < 2}
                aria-label="Shuffle"
                title="Shuffle"
              >
                <Shuffle size={17} />
              </button>
              <button
                type="button"
                className="album-glass-btn"
                onClick={() => onAppendToQueue(tracks)}
                disabled={tracks.length === 0}
                aria-label="Add all to queue"
                title="Add all to queue"
              >
                <ListEnd size={17} />
              </button>
              {DOWNLOADS && <DownloadAllButton tracks={tracks} className="album-glass-btn" />}
              {onToggleSaved && (
                <button
                  type="button"
                  className={`album-glass-btn ${playlist.saved ? "is-on" : ""}`}
                  onClick={onToggleSaved}
                  aria-pressed={Boolean(playlist.saved)}
                  aria-label={playlist.saved ? "Remove from library" : "Save to library"}
                  title={playlist.saved ? "Remove from library" : "Save to library"}
                >
                  {playlist.saved ? <BookmarkCheck size={17} /> : <Bookmark size={17} />}
                </button>
              )}
              {onStartRadio && (
                <button
                  type="button"
                  className="album-glass-btn"
                  onClick={onStartRadio}
                  aria-label="Start radio"
                  title="Start radio"
                >
                  <Radio size={17} />
                </button>
              )}
              {onEdit && (
                <button
                  type="button"
                  className="album-glass-btn"
                  onClick={onEdit}
                  aria-label="Edit playlist"
                  title="Edit playlist"
                >
                  <Pencil size={16} />
                </button>
              )}
              {onDelete && (
                <button
                  type="button"
                  className={`album-glass-btn ${deleteArmed ? "is-armed" : ""}`}
                  onClick={() => (deleteArmed ? onDelete() : setDeleteArmed(true))}
                  onBlur={() => setDeleteArmed(false)}
                  aria-label={deleteArmed ? "Click again to delete" : "Delete playlist"}
                  title={deleteArmed ? "Click again to delete" : "Delete playlist"}
                >
                  <Trash2 size={16} />
                </button>
              )}
              {importActions?.onSaveToYouTube && (
                <button
                  type="button"
                  className="album-glass-btn"
                  onClick={importActions.onSaveToYouTube}
                  disabled={tracks.length === 0}
                  aria-label="Save to YouTube Music"
                  title="Save to YouTube Music"
                >
                  <Upload size={17} />
                </button>
              )}
              {importActions && (
                <button
                  type="button"
                  className={`album-glass-btn ${deleteArmed ? "is-armed" : ""}`}
                  onClick={() => (deleteArmed ? importActions.onDelete() : setDeleteArmed(true))}
                  onBlur={() => setDeleteArmed(false)}
                  aria-label={deleteArmed ? "Click again to delete" : "Delete imported playlist"}
                  title={deleteArmed ? "Click again to delete" : "Delete imported playlist"}
                >
                  <Trash2 size={16} />
                </button>
              )}
            </div>
          </div>
        </div>
      </header>

      <section className="playlist-tracks-section">
        <div className="tracklist-header-row">
          <span className="col-num">#</span>
          <span className="col-title">Title</span>
          <span className="col-artist">Artist</span>
          <span className="col-time">Duration</span>
        </div>

        <div className={`tracklist-rows ${drag ? "is-dragging" : ""}`} ref={rowsRef}>
          {allTracks.map((track, idx) => {
            if (track.missing) {
              return (
                <div
                  key={`missing-${idx}`}
                  className="tracklist-row is-missing"
                  style={dragStyle(idx)}
                  onClick={() => onFindMissing?.(track)}
                  onKeyDown={activateOnKey(() => onFindMissing?.(track))}
                  role="button"
                  tabIndex={0}
                  aria-label={`${track.title} by ${track.artist}, not found on YouTube Music. Search for it.`}
                  title="Not found on YouTube Music. Click to search for it."
                >
                  <span className="col-num">{idx + 1}</span>
                  <div className="col-title-wrap">
                    {!isAlbum && (
                      <ArtworkImage src={track.thumbnailUrl} alt={track.title} className="track-row-thumb" variant="thumbnail" />
                    )}
                    <span className="track-row-title">{track.title}</span>
                  </div>
                  <span className="col-artist">
                    <ArtistLinks artist={track.artist} artists={track.artists} />
                  </span>
                  <div className="col-time-actions">
                    <span className="track-row-missing-note">
                      <Search size={12} /> Not found
                    </span>
                  </div>
                </div>
              );
            }
            const isTrackActive = currentVideoId === track.videoId;
            const isSelected = selection.selected.has(idx);
            const trackItem = toItem(track);
            return (
              <div
                key={`${track.videoId}-${idx}`}
                className={`tracklist-row ${isTrackActive ? "active" : ""} ${isSelected ? "is-selected" : ""} ${canReorder ? "can-reorder" : ""} ${drag?.from === idx ? (drag.settling ? "is-dragged is-settling" : "is-dragged") : ""}`}
                style={dragStyle(idx)}
                onClick={(e) => {
                  if (selecting || e.metaKey || e.ctrlKey || e.shiftKey) {
                    setSelection((current) => clickSelection(current, idx, e.shiftKey));
                    return;
                  }
                  onSelectTrack(trackItem, tracks);
                }}
                onKeyDown={activateOnKey(() => onSelectTrack(trackItem, tracks))}
                role="button"
                tabIndex={0}
                aria-label={`Play ${track.title} by ${track.artist}`}
                aria-current={isTrackActive ? "true" : undefined}
                aria-pressed={selecting ? isSelected : undefined}
                onContextMenu={(e) => onContextMenu(e, trackItem, "playlist", { contextList: tracks })}
              >
                <span className="col-num">
                  <span className="col-num-value">
                    {isTrackActive ? <Play size={12} fill="currentColor" strokeWidth={0} /> : idx + 1}
                  </span>
                  {canReorder && (
                    <span className="track-row-grip" title="Drag to reorder" aria-hidden="true" {...gripHandlers(idx)}>
                      <GripVertical size={14} />
                    </span>
                  )}
                </span>
                <div className="col-title-wrap">
                  {/* Every song on an album shares its cover, so albums list numbers only. */}
                  {!isAlbum && (
                    <ArtworkImage
                      src={track.thumbnailUrl}
                      videoId={track.videoId}
                      alt={track.title}
                      className="track-row-thumb"
                      variant="thumbnail"
                    />
                  )}
                  <span className="track-row-title">{track.title}</span>
                </div>
                <span className="col-artist">
                  <ArtistLinks artist={track.artist} artists={track.artists} />
                </span>
                <div className="col-time-actions">
                  <div className="track-row-actions" onClick={(e) => e.stopPropagation()}>
                    <button
                      type="button"
                      className="track-row-action-btn"
                      onClick={() => onPlayNext(trackItem)}
                      title="Play Next"
                      aria-label="Play Next"
                    >
                      <CornerDownRight size={13} />
                    </button>
                    <button
                      type="button"
                      className="track-row-action-btn"
                      onClick={() => onAddToQueue(trackItem)}
                      title="Add to Queue"
                      aria-label="Add to Queue"
                    >
                      <ListEnd size={13} />
                    </button>
                  </div>
                  <span className="col-time">{track.duration}</span>
                </div>
              </div>
            );
          })}
        </div>

        {allTracks.length === 0 && <p className="empty-message">No playable tracks found in this playlist.</p>}

        {selecting && (
          <div className="tracklist-selection-bar" role="toolbar" aria-label="Selected songs">
            <span className="tracklist-selection-count" aria-live="polite">
              {selectedTracks.length} selected
            </span>
            <button
              type="button"
              className="tracklist-selection-btn"
              onClick={() => withSelected((items) => onSelectTrack(items[0], items))}
            >
              <Play size={13} fill="currentColor" strokeWidth={0} /> Play
            </button>
            <button type="button" className="tracklist-selection-btn" onClick={() => withSelected(onAppendToQueue)}>
              <ListEnd size={14} /> Add to Queue
            </button>
            {onRemoveTracks && (
              <button
                type="button"
                className="tracklist-selection-btn is-remove"
                onClick={() => withSelected(onRemoveTracks)}
              >
                <ListX size={14} /> Remove
              </button>
            )}
            <button
              type="button"
              className="tracklist-selection-btn is-icon"
              onClick={() => setSelection(NO_SELECTION)}
              aria-label="Clear selection"
              title="Clear selection (Esc)"
            >
              <X size={14} />
            </button>
          </div>
        )}
      </section>

      {footer}
    </div>
  );
});
