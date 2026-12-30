import React, { useEffect, useRef, useState, useLayoutEffect, useContext } from "react";
import {
  Play,
  CornerDownRight,
  ListEnd,
  ListPlus,
  Trash2,
  FolderOpen,
  Heart,
  UserRound,
  Disc3,
  Radio,
  Link2,
  ThumbsDown,
  ListX,
  Ban,
  Info,
  Pin,
  PinOff,
  Download,
  Check,
} from "lucide-react";
import { AnimatePresence } from "motion/react";
import { isDeviceId } from "../lib/deviceId";
import { DOWNLOADS } from "../lib/features";
import { APPEAR, useAppear } from "../lib/motion";
import { isTauriEnvironment, type SearchResult } from "../lib/search";
import { cancelDownload, enqueueDownload, useTrackDownloadState } from "../lib/downloads";
import { ArtworkImage } from "./ArtworkImage";
import { LiquidGlassSurface } from "./ui/LiquidGlassSurface";
import { useLikeStatus } from "../lib/likes";
import { shareUrl } from "../lib/shareLink";
import { isPinned, pinPlaylist, unpinPlaylist, usePinnedPlaylists } from "../lib/pinnedPlaylists";
import { artistToBlock, isArtistBlocked, useBlockedArtists, type BlockedArtist } from "../lib/blockedArtists";
import { ArtistNavigationContext } from "./ArtistLinks";

export type MusicContextTarget = {
  track: SearchResult;
  source: "card" | "playlist" | "upcoming" | "history" | "top-picks";
  upcomingIndex?: number;
  contextList?: SearchResult[];
  x: number;
  y: number;
};

export interface MusicContextMenuProps {
  target: MusicContextTarget | null;
  onClose: () => void;
  onPlayNow: (track: SearchResult, contextList?: SearchResult[]) => void;
  onPlayNext: (track: SearchResult) => void;
  onAddToQueue: (track: SearchResult) => void;
  onRemoveFromQueue?: (index: number) => void;
  onOpenPlaylist?: (playlistId: string) => void;
  /** Signed in: the menu offers Like / Remove from Liked Music and Save to Playlist. */
  canLike: boolean;
  onToggleLike: (track: SearchResult) => void;
  onSaveToPlaylist: (track: SearchResult) => void;
  onToggleDislike: (track: SearchResult) => void;
  /** Plays the song and lines up songs like it. */
  onStartRadio: (track: SearchResult) => void;
  /** Opens the album the song is on. */
  onGoToAlbum: (track: SearchResult) => void;
  /** Copies the item's YouTube Music link. Offered only for items that have one. */
  onCopyLink: (track: SearchResult) => void;
  /** Opens the sheet with the song's details and credits. */
  onShowInfo: (track: SearchResult) => void;
  /** Stops (or allows again) this artist in radio, autoplay and Home. */
  onToggleArtistBlock: (artist: BlockedArtist, block: boolean) => void;
  /** The open playlist is the listener's to edit, so its rows offer Remove from Playlist. */
  canRemoveFromPlaylist: boolean;
  onRemoveFromPlaylist: (track: SearchResult) => void;
}

/** The song menu. A right-click somewhere else opens a new one there while this one fades. */
export function MusicContextMenu({ target, ...actions }: MusicContextMenuProps) {
  return (
    <AnimatePresence>
      {target && <SongMenu key={`${target.x}:${target.y}`} target={target} {...actions} />}
    </AnimatePresence>
  );
}

const SongMenu: React.FC<MusicContextMenuProps & { target: MusicContextTarget }> = ({
  target,
  onClose,
  onPlayNow,
  onPlayNext,
  onAddToQueue,
  onRemoveFromQueue,
  onOpenPlaylist,
  canLike,
  onToggleLike,
  onSaveToPlaylist,
  onToggleDislike,
  onStartRadio,
  onGoToAlbum,
  onCopyLink,
  onShowInfo,
  onToggleArtistBlock,
  canRemoveFromPlaylist,
  onRemoveFromPlaylist,
}) => {
  const menuRef = useRef<HTMLDivElement>(null);
  const leaving = useAppear(menuRef, APPEAR.songMenu);
  const openArtist = useContext(ArtistNavigationContext);
  const [coords, setCoords] = useState<{ x: number; y: number }>({ x: 0, y: 0 });

  useLayoutEffect(() => {
    const menuEl = menuRef.current;
    const width = menuEl ? menuEl.offsetWidth : 230;
    const height = menuEl ? menuEl.offsetHeight : 210;

    const padding = 12;
    const maxX = window.innerWidth - width - padding;
    const maxY = window.innerHeight - height - padding;

    // Prefer positioning at cursor; flip/clamp if near viewport boundary
    const x = Math.max(padding, Math.min(target.x, maxX));
    const y = Math.max(padding, Math.min(target.y, maxY));

    setCoords({ x, y });
  }, [target]);

  useEffect(() => {
    // Already closing: a press elsewhere belongs to whatever is there, perhaps the next menu.
    if (leaving) return;

    const handleClickOutside = (e: MouseEvent | TouchEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        onClose();
      }
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        onClose();
      }
    };

    const handleScroll = () => {
      onClose();
    };

    window.addEventListener("pointerdown", handleClickOutside, { capture: true });
    window.addEventListener("keydown", handleKeyDown);
    window.addEventListener("scroll", handleScroll, { capture: true, passive: true });
    window.addEventListener("resize", handleScroll);

    return () => {
      window.removeEventListener("pointerdown", handleClickOutside, { capture: true });
      window.removeEventListener("keydown", handleKeyDown);
      window.removeEventListener("scroll", handleScroll, { capture: true });
      window.removeEventListener("resize", handleScroll);
    };
  }, [leaving, onClose]);

  const likeVideoId = target.track.itemType === "playlist" ? undefined : target.track.videoId;
  const likeStatus = useLikeStatus(likeVideoId, canLike);
  const downloadState = useTrackDownloadState(DOWNLOADS ? likeVideoId : undefined);
  const liked = likeStatus === "LIKE";
  const disliked = likeStatus === "DISLIKE";
  const blockedArtists = useBlockedArtists();
  const pinnedPlaylists = usePinnedPlaylists();

  const { track, source, upcomingIndex, contextList } = target;
  const isPlaylistType = Boolean(track.playlistId && (track.itemType === "playlist" || track.itemType === "album"));
  const openLabel = track.itemType === "album" ? "Open Album" : "Open Playlist";
  const hasPlayableTrack = Boolean(track.videoId);
  // The listener's own file: nothing on YouTube to open, rate, save or share.
  const onDevice = isDeviceId(track.videoId);
  // A song has an album to go to; an album, playlist or artist card is already a page.
  const isSong = hasPlayableTrack && !onDevice && !isPlaylistType && track.itemType !== "artist";
  const canCopyLink = shareUrl(track) !== null;
  const pinned = isPlaylistType && isPinned(track.playlistId, pinnedPlaylists);
  const blockable = isSong ? artistToBlock(track) : null;
  const artistIsBlocked = blockable !== null && isArtistBlocked(blockable, blockedArtists);
  const artistRefs = (track.artists ?? []).filter(
    (a, i, arr) => Boolean(a.browseId) && arr.findIndex((x) => x.browseId === a.browseId) === i,
  );

  return (
    <LiquidGlassSurface
      ref={menuRef}
      variant="menu"
      radius={14}
      className="music-context-menu"
      data-leaving={leaving || undefined}
      style={{
        top: coords.y,
        left: coords.x,
      }}
      role="menu"
      aria-label="Music options"
      onClick={(e) => e.stopPropagation()}
      onContextMenu={(e) => {
        e.preventDefault();
        e.stopPropagation();
      }}
      filterResolution={1}
    >
      {/* Header with track preview */}
      <div className="music-context-header">
        <ArtworkImage
          src={track.thumbnailUrl}
          videoId={track.videoId}
          alt={track.title}
          className="music-context-thumb"
          variant="thumbnail"
        />
        <div className="music-context-meta">
          <span className="music-context-title" title={track.title}>
            {track.title}
          </span>
          <span className="music-context-artist" title={track.artist}>
            {track.artist}
          </span>
        </div>
      </div>

      <div className="music-context-divider" />

      {/* Menu Actions */}
      <div className="music-context-items">
        {/* Open Playlist action if target is a playlist card */}
        {isPlaylistType && onOpenPlaylist && track.playlistId && (
          <button
            type="button"
            className="music-context-item"
            role="menuitem"
            onClick={() => {
              onClose();
              onOpenPlaylist(track.playlistId!);
            }}
          >
            <FolderOpen size={14} className="music-context-icon" />
            <span>{openLabel}</span>
          </button>
        )}

        {/* Go to Artist */}
        {artistRefs.length === 1 && (
          <button
            type="button"
            className="music-context-item"
            role="menuitem"
            onClick={() => {
              onClose();
              openArtist(artistRefs[0].browseId);
            }}
          >
            <UserRound size={14} className="music-context-icon" />
            <span>Go to Artist</span>
          </button>
        )}
        {artistRefs.length > 1 &&
          artistRefs.map((ref, idx) => (
            <button
              key={`${ref.browseId}-${idx}`}
              type="button"
              className="music-context-item"
              role="menuitem"
              onClick={() => {
                onClose();
                openArtist(ref.browseId);
              }}
            >
              <UserRound size={14} className="music-context-icon" />
              <span>Go to {ref.name}</span>
            </button>
          ))}

        {/* Go to Album */}
        {isSong && (
          <button
            type="button"
            className="music-context-item"
            role="menuitem"
            onClick={() => {
              onClose();
              onGoToAlbum(track);
            }}
          >
            <Disc3 size={14} className="music-context-icon" />
            <span>Go to Album</span>
          </button>
        )}

        {/* Play Now */}
        {hasPlayableTrack && (
          <button
            type="button"
            className="music-context-item action-play"
            role="menuitem"
            onClick={() => {
              onClose();
              // Only playlist rows establish a playback context. Search, Home,
              // history, and recommendation cards should play just one track.
              onPlayNow(track, source === "playlist" ? contextList : undefined);
            }}
          >
            <Play size={14} fill="currentColor" strokeWidth={0} className="music-context-icon" />
            <span>Play Now</span>
          </button>
        )}

        {/* Play Next */}
        {hasPlayableTrack && (
          <button
            type="button"
            className="music-context-item"
            role="menuitem"
            onClick={() => {
              onClose();
              onPlayNext(track);
            }}
          >
            <CornerDownRight size={14} className="music-context-icon" />
            <span>Play Next</span>
          </button>
        )}

        {/* Add to Queue */}
        {hasPlayableTrack && (
          <button
            type="button"
            className="music-context-item"
            role="menuitem"
            onClick={() => {
              onClose();
              onAddToQueue(track);
            }}
          >
            <ListEnd size={14} className="music-context-icon" />
            <span>Add to Queue</span>
          </button>
        )}

        {/* Start Radio */}
        {isSong && (
          <button
            type="button"
            className="music-context-item"
            role="menuitem"
            onClick={() => {
              onClose();
              onStartRadio(track);
            }}
          >
            <Radio size={14} className="music-context-icon" />
            <span>Start Radio</span>
          </button>
        )}

        {hasPlayableTrack && !onDevice && canLike && likeVideoId && (
          <>
            <div className="music-context-divider" />
            <button
              type="button"
              className="music-context-item"
              role="menuitem"
              onClick={() => {
                onClose();
                onToggleLike(track);
              }}
            >
              <Heart size={14} fill={liked ? "currentColor" : "none"} className="music-context-icon" />
              <span>{liked ? "Remove from Liked Music" : "Like"}</span>
            </button>
            <button
              type="button"
              className="music-context-item"
              role="menuitem"
              onClick={() => {
                onClose();
                onToggleDislike(track);
              }}
            >
              <ThumbsDown size={14} fill={disliked ? "currentColor" : "none"} className="music-context-icon" />
              <span>{disliked ? "Remove Dislike" : "Dislike"}</span>
            </button>
            <button
              type="button"
              className="music-context-item"
              role="menuitem"
              onClick={() => {
                onClose();
                onSaveToPlaylist(track);
              }}
            >
              <ListPlus size={14} className="music-context-icon" />
              <span>Save to Playlist…</span>
            </button>
          </>
        )}

        {/* Pin to Sidebar (playlists and albums) */}
        {isPlaylistType && track.playlistId && (
          <button
            type="button"
            className="music-context-item"
            role="menuitem"
            onClick={() => {
              onClose();
              if (pinned) unpinPlaylist(track.playlistId!);
              else pinPlaylist(track);
            }}
          >
            {pinned ? <PinOff size={14} className="music-context-icon" /> : <Pin size={14} className="music-context-icon" />}
            <span>{pinned ? "Unpin from Sidebar" : "Pin to Sidebar"}</span>
          </button>
        )}

        {/* Don't play this artist: keeps them out of radio, autoplay and Home */}
        {blockable && (
          <>
            <div className="music-context-divider" />
            <button
              type="button"
              className="music-context-item"
              role="menuitem"
              title={artistIsBlocked ? `Allow ${blockable.name} again` : `Don't Play ${blockable.name}`}
              onClick={() => {
                onClose();
                onToggleArtistBlock(blockable, !artistIsBlocked);
              }}
            >
              <Ban size={14} className="music-context-icon" />
              <span className="music-context-label">
                {artistIsBlocked ? `Allow ${blockable.name} Again` : `Don't Play ${blockable.name}`}
              </span>
            </button>
          </>
        )}

        {/* Song Info and Copy Link */}
        {(isSong || canCopyLink) && (
          <>
            <div className="music-context-divider" />
            {isSong && (
              <button
                type="button"
                className="music-context-item"
                role="menuitem"
                onClick={() => {
                  onClose();
                  onShowInfo(track);
                }}
              >
                <Info size={14} className="music-context-icon" />
                <span>Song Info</span>
              </button>
            )}
            {DOWNLOADS && isSong && isTauriEnvironment() && (
              <button
                type="button"
                className="music-context-item"
                role="menuitem"
                disabled={downloadState.phase === "completed"}
                onClick={() => {
                  onClose();
                  if (downloadState.phase === "active" && downloadState.jobId) {
                    void cancelDownload(downloadState.jobId);
                  } else if (downloadState.phase !== "completed") {
                    void enqueueDownload(track);
                  }
                }}
              >
                {downloadState.phase === "completed" ? (
                  <Check size={14} className="music-context-icon" />
                ) : (
                  <Download size={14} className="music-context-icon" />
                )}
                <span>
                  {downloadState.phase === "completed"
                    ? "Downloaded"
                    : downloadState.phase === "active"
                      ? "Cancel Download"
                      : "Download"}
                </span>
              </button>
            )}
            {canCopyLink && (
              <button
                type="button"
                className="music-context-item"
                role="menuitem"
                onClick={() => {
                  onClose();
                  onCopyLink(track);
                }}
              >
                <Link2 size={14} className="music-context-icon" />
                <span>Copy Link</span>
              </button>
            )}
          </>
        )}

        {/* Remove from Playlist (only on rows of a playlist the listener can edit) */}
        {source === "playlist" && canRemoveFromPlaylist && hasPlayableTrack && (
          <>
            <div className="music-context-divider" />
            <button
              type="button"
              className="music-context-item action-remove"
              role="menuitem"
              onClick={() => {
                onClose();
                onRemoveFromPlaylist(track);
              }}
            >
              <ListX size={14} className="music-context-icon" />
              <span>Remove from Playlist</span>
            </button>
          </>
        )}

        {/* Remove from Upcoming Queue (only for upcoming tracks) */}
        {source === "upcoming" &&
          upcomingIndex !== undefined &&
          onRemoveFromQueue && (
            <>
              <div className="music-context-divider" />
              <button
                type="button"
                className="music-context-item action-remove"
                role="menuitem"
                onClick={() => {
                  onClose();
                  onRemoveFromQueue(upcomingIndex);
                }}
              >
                <Trash2 size={14} className="music-context-icon" />
                <span>Remove from Queue</span>
              </button>
            </>
          )}
      </div>
    </LiquidGlassSurface>
  );
};
