import { useCallback, useEffect, useMemo, useState, type CSSProperties, type MouseEvent } from "react";
import { ArrowLeft, ArrowDownUp, FolderOpen, FolderPlus, Play, Search, Shuffle, X } from "lucide-react";
import { useArtistPhotos } from "../lib/artistPhotos";
import {
  albumsOf,
  artistsOf,
  findGroups,
  findSongs,
  foldersOf,
  shuffle,
  sortSongs,
  type DeviceSong,
  type SongGroup,
  type SongOrder,
} from "../lib/deviceLibrary";
import { addDeviceFolders, ensureDeviceSongs, scanDeviceSongs, toPlayable, useDeviceState } from "../lib/deviceSongs";
import { formatTotalTime } from "../lib/downloadsLibrary";
import { isHiRes } from "../lib/playbackSource";
import type { SearchResult } from "../lib/search";
import { FolderPanel } from "./device/FolderPanel";
import { countLabel, PAGE, ShowMore, SongCover, SongList } from "./device/parts";
import { ArtistAvatar, CountUp } from "./downloads/parts";
import type { CardContextMenuHandler } from "./types";
import "../styles/downloads.css";
import "../styles/downloads-library.css";
import "../styles/playback-source.css";
import "../styles/device.css";

type Shelf = "folders" | "songs" | "albums" | "artists";
type GroupShelf = Exclude<Shelf, "songs">;

const SHELVES: { id: Shelf; label: string }[] = [
  { id: "folders", label: "Folders" },
  { id: "songs", label: "Songs" },
  { id: "albums", label: "Albums" },
  { id: "artists", label: "Artists" },
];
const ORDERS: { value: SongOrder; label: string }[] = [
  { value: "title", label: "A to Z" },
  { value: "newest", label: "Newest" },
  { value: "artist", label: "Artist" },
];
/** Below this many songs there is nothing to search for. */
const SEARCH_FROM = 12;
const FAN = [0, 1, -1, 2, -2];

/** What was open, kept while the app runs, so coming back to the page is coming back to it. */
let lastShelf: Shelf = "folders";

/** One cover of each album first, so the fan and the stacks don't show the same picture twice. */
function coversOf(songs: DeviceSong[], count: number): DeviceSong[] {
  const seen = new Set<string>();
  const different = songs.filter((song) => {
    const key = song.cover ? `${song.album ?? song.cover}` : song.id;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
  const withPicture = different.filter((song) => song.cover);
  return [...withPicture, ...different.filter((song) => !song.cover)].slice(0, count);
}

interface DeviceViewProps {
  onPlay: (track: SearchResult, list: SearchResult[]) => void;
  onContextMenu: CardContextMenuHandler;
  currentVideoId?: string;
  isPlaying: boolean;
}

/**
 * On device: the music files in the listener's own folders, by folder, song, album and artist.
 * The list from last time shows at once; the folders are looked through again each time the
 * page opens, so new and deleted files are noticed.
 */
export function DeviceView({ onPlay, onContextMenu, currentVideoId, isPlaying }: DeviceViewProps) {
  const { loaded, songs, folders, scanning, progress, error, unplayable, cutShort } = useDeviceState();
  const [shelf, setShelf] = useState<Shelf>(lastShelf);
  const [open, setOpen] = useState<{ shelf: GroupShelf; key: string } | null>(null);
  const [query, setQuery] = useState("");
  const [order, setOrder] = useState<SongOrder>("title");
  const [showFolders, setShowFolders] = useState(false);

  useEffect(() => {
    void ensureDeviceSongs().then(scanDeviceSongs);
  }, []);

  const groups = useMemo(
    () => ({ folders: foldersOf(songs), albums: albumsOf(songs), artists: artistsOf(songs) }),
    [songs],
  );
  const newest = useMemo(() => sortSongs(songs, "newest"), [songs]);
  const fan = useMemo(() => coversOf(newest, FAN.length), [newest]);
  const visible = useMemo(() => sortSongs(findSongs(songs, query), order), [songs, query, order]);
  const hiRes = useMemo(() => songs.filter((song) => isHiRes(song.sampleRate, song.bitDepth)).length, [songs]);
  const total = useMemo(() => songs.reduce((sum, song) => sum + (song.durationMs ?? 0), 0), [songs]);

  const play = useCallback(
    (list: DeviceSong[], from: DeviceSong | undefined = list[0]) => {
      if (from) onPlay(toPlayable(from), list.map(toPlayable));
    },
    [onPlay],
  );
  const menuFor = useCallback(
    (list: DeviceSong[]) => (event: MouseEvent, song: DeviceSong) =>
      onContextMenu(event, toPlayable(song), "card", { contextList: list.map(toPlayable) }),
    [onContextMenu],
  );

  const group = open ? groups[open.shelf].find((g) => g.key === open.key) : undefined;
  const pick = (next: Shelf) => {
    lastShelf = next;
    setShelf(next);
    setOpen(null);
  };

  const status = scanning ? (
    <span className="dlib-live" role="status">
      <i aria-hidden="true" />
      {progress && progress.done < progress.total
        ? `Reading ${progress.done.toLocaleString()} of ${progress.total.toLocaleString()}`
        : "Looking through your folders"}
    </span>
  ) : null;

  if (group && open) {
    return (
      <div className="dlx ondev">
        <GroupPage
          key={`${open.shelf}:${group.key}`}
          group={group}
          shelf={open.shelf}
          currentId={currentVideoId}
          isPlaying={isPlaying}
          onBack={() => setOpen(null)}
          onPlay={play}
          onMenu={menuFor(group.songs)}
        />
      </div>
    );
  }

  const empty = songs.length === 0;
  const shown: SongGroup[] = shelf === "songs" ? [] : findGroups(groups[shelf], query);
  return (
    <div className="dlx ondev">
      <header className="dlib-hero">
        <div className="dlib-hero-main">
          <span className="dlx-kicker">On device</span>
          <h1 className="dlib-total" aria-label={`${countLabel(songs.length)} on this computer`}>
            <span className="dlib-total-number" aria-hidden="true">
              <CountUp value={songs.length}>{(n) => Math.round(n).toLocaleString()}</CountUp>
            </span>
          </h1>
          <span className="dlib-total-unit">{songs.length === 1 ? "song" : "songs"} on this computer</span>
          <p className="dlx-note dlib-note">
            {!empty && (
              <span>{[total > 0 ? formatTotalTime(total) : null, hiRes > 0 ? `${hiRes.toLocaleString()} in Hi-Res` : null].filter(Boolean).join(" · ")}</span>
            )}
            {status}
          </p>
          <div className="dlx-hero-actions">
            {!empty && (
              <>
                <button type="button" className="dlx-play-btn" onClick={() => play(sortSongs(songs, "title"))}>
                  <Play size={16} fill="currentColor" />
                  <span>Play</span>
                </button>
                <button type="button" className="dlx-pill-btn dlx-shuffle-btn" onClick={() => play(shuffle(songs))}>
                  <Shuffle size={15} />
                  <span>Shuffle</span>
                </button>
              </>
            )}
            <button
              type="button"
              className={`dlx-pill-btn dlx-settings-btn${showFolders ? " is-on" : ""}`}
              onClick={() => setShowFolders((on) => !on)}
              aria-expanded={showFolders}
            >
              <FolderOpen size={15} />
              <span>Your folders</span>
            </button>
          </div>
        </div>
        {!empty && (
          <div className="dlib-fan" role="group" aria-label="Newest songs">
            {fan.map((song, i) => (
              <button
                key={song.id}
                type="button"
                className="dlib-fan-card"
                style={{ "--p": FAN[i], "--a": Math.abs(FAN[i]), "--d": i, "--z": fan.length - i } as CSSProperties}
                onClick={() => play(newest, song)}
                aria-label={`Play ${song.title}`}
                title={song.title}
              >
                <SongCover song={song} className="dlib-fan-cover" />
              </button>
            ))}
          </div>
        )}
      </header>

      {error && (
        <p className="ondev-error" role="alert">
          {error}
          <button type="button" className="dlib-link" onClick={() => void scanDeviceSongs()}>
            Try again
          </button>
        </p>
      )}
      {showFolders && <FolderPanel folders={folders} songs={songs} scanning={scanning} />}

      {empty ? (
        loaded && !scanning && (
          <section className="ondev-empty">
            <h2 className="dlib-h2">No songs here yet</h2>
            <p className="dlx-empty">Pick the folders your music is in. They are only read: nothing is moved or changed.</p>
            <button type="button" className="dlx-play-btn" onClick={() => void addDeviceFolders()}>
              <FolderPlus size={16} />
              <span>Add folders</span>
            </button>
          </section>
        )
      ) : (
        <>
          <div className="ondev-bar">
            <div className="ondev-tabs" role="tablist" aria-label="Arrange by">
              {SHELVES.map(({ id, label }) => (
                <button key={id} type="button" role="tab" aria-selected={shelf === id} className="ondev-tab" onClick={() => pick(id)}>
                  {label}
                </button>
              ))}
            </div>
            <div className="dlib-tools">
              {songs.length >= SEARCH_FROM && (
                <label className="dlib-search">
                  <Search size={14} aria-hidden="true" />
                  <input
                    type="text"
                    inputMode="search"
                    value={query}
                    onChange={(e) => setQuery(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === "Escape" && query) {
                        e.stopPropagation();
                        setQuery("");
                      }
                    }}
                    placeholder="Search your songs"
                    aria-label="Search your songs"
                    spellCheck={false}
                    autoComplete="off"
                  />
                  {query && (
                    <button type="button" className="dlib-search-clear" onClick={() => setQuery("")} aria-label="Clear search">
                      <X size={13} />
                    </button>
                  )}
                </label>
              )}
              {shelf === "songs" && (
                <label className="dlib-sort" title="Order">
                  <ArrowDownUp size={14} aria-hidden="true" />
                  <select value={order} onChange={(e) => setOrder(e.target.value as SongOrder)} aria-label="Order songs">
                    {ORDERS.map((choice) => (
                      <option key={choice.value} value={choice.value}>
                        {choice.label}
                      </option>
                    ))}
                  </select>
                </label>
              )}
            </div>
          </div>

          {(shelf === "songs" ? visible : shown).length === 0 ? (
            <p className="dlx-empty">
              {query.trim() ? `Nothing matches “${query.trim()}”.` : "None of your songs say which album they are from."}
            </p>
          ) : shelf === "songs" ? (
            <SongList
              key={`${order}:${query}`}
              songs={visible}
              currentId={currentVideoId}
              isPlaying={isPlaying}
              onPlay={(song) => play(visible, song)}
              onMenu={menuFor(visible)}
            />
          ) : (
            <GroupGrid key={`${shelf}:${query}`} shelf={shelf} groups={shown} onOpen={(key) => setOpen({ shelf, key })} onPlay={play} />
          )}

          {(unplayable > 0 || cutShort) && (
            <p className="dlx-empty ondev-foot">
              {unplayable > 0 &&
                `${countLabel(unplayable)} in a format this player can't open (such as WMA, APE or DSD) ${unplayable === 1 ? "is" : "are"} left out. `}
              {cutShort && "Only the first 50,000 songs are shown."}
            </p>
          )}
        </>
      )}
    </div>
  );
}

function GroupGrid({
  shelf,
  groups,
  onOpen,
  onPlay,
}: {
  shelf: GroupShelf;
  groups: SongGroup[];
  onOpen: (key: string) => void;
  onPlay: (songs: DeviceSong[]) => void;
}) {
  const [limit, setLimit] = useState(PAGE);
  const page = groups.slice(0, limit);
  const photos = useArtistPhotos(shelf === "artists" ? page.map((g) => g.name) : []);
  return (
    <>
      <div className={`ondev-grid is-${shelf}`}>
        {page.map((group, i) => (
          <div key={group.key} className="ondev-tile" style={{ "--i": Math.min(i, 14) } as CSSProperties}>
            <button type="button" className="ondev-open" onClick={() => onOpen(group.key)}>
              {shelf === "artists" ? (
                <ArtistAvatar name={group.name} photo={photos[group.name]} />
              ) : shelf === "albums" ? (
                <SongCover song={coversOf(group.songs, 1)[0]} className="ondev-album" />
              ) : (
                <span className="ondev-pile" aria-hidden="true">
                  {coversOf(group.songs, 3).map((song, k) => (
                    <SongCover key={song.id} song={song} className="ondev-pile-cover" style={{ "--k": k } as CSSProperties} />
                  ))}
                </span>
              )}
              <span className="ondev-name" title={group.name}>
                {group.name}
              </span>
              <span className="ondev-meta">
                {shelf === "albums" ? group.hint : countLabel(group.songs.length)}
                {shelf === "folders" && group.hint && ` · in ${group.hint}`}
              </span>
            </button>
            {shelf !== "artists" && (
              <button type="button" className="ondev-play" onClick={() => onPlay(group.songs)} aria-label={`Play ${group.name}`} title={`Play ${group.name}`}>
                <Play size={16} fill="currentColor" />
              </button>
            )}
          </div>
        ))}
      </div>
      <ShowMore left={groups.length - limit} onMore={() => setLimit((n) => n + PAGE)} />
    </>
  );
}

const KINDS: Record<GroupShelf, string> = { folders: "Folder", albums: "Album", artists: "Artist" };

/** One folder, album or artist: its name large, and its songs. */
function GroupPage({
  group,
  shelf,
  currentId,
  isPlaying,
  onBack,
  onPlay,
  onMenu,
}: {
  group: SongGroup;
  shelf: GroupShelf;
  currentId: string | undefined;
  isPlaying: boolean;
  onBack: () => void;
  onPlay: (songs: DeviceSong[], from?: DeviceSong) => void;
  onMenu: (event: MouseEvent, song: DeviceSong) => void;
}) {
  const photos = useArtistPhotos(shelf === "artists" ? [group.name] : []);
  const year = shelf === "albums" ? group.songs.find((song) => song.year)?.year : null;
  const meta = [
    shelf === "albums" ? group.hint : null,
    year,
    countLabel(group.songs.length),
    group.durationMs > 0 ? formatTotalTime(group.durationMs) : null,
  ];
  return (
    <>
      <header className="ondev-head">
        {shelf === "artists" ? (
          <ArtistAvatar name={group.name} photo={photos[group.name]} />
        ) : (
          <SongCover song={coversOf(group.songs, 1)[0]} className="ondev-head-cover" />
        )}
        <div className="ondev-head-text">
          <button type="button" className="ondev-back" onClick={onBack}>
            <ArrowLeft size={15} />
            <span>On device</span>
          </button>
          <span className="dlx-kicker">{KINDS[shelf]}</span>
          <h1 className="ondev-title">{group.name}</h1>
          <p className="dlx-note">{meta.filter(Boolean).join(" · ")}</p>
          <div className="dlx-hero-actions">
            <button type="button" className="dlx-play-btn" onClick={() => onPlay(group.songs)}>
              <Play size={16} fill="currentColor" />
              <span>Play</span>
            </button>
            <button type="button" className="dlx-pill-btn dlx-shuffle-btn" onClick={() => onPlay(shuffle(group.songs))}>
              <Shuffle size={15} />
              <span>Shuffle</span>
            </button>
          </div>
        </div>
      </header>
      <SongList
        songs={group.songs}
        currentId={currentId}
        isPlaying={isPlaying}
        inAlbum={shelf === "albums"}
        onPlay={(song) => onPlay(group.songs, song)}
        onMenu={onMenu}
      />
    </>
  );
}
