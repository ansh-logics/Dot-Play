import { memo, useEffect, useRef, useState, type CSSProperties, type MouseEvent as ReactMouseEvent, type ReactNode } from "react";
import { ListMusic, Loader2, Maximize2, MonitorPlay, Pause, Play, SkipBack, SkipForward, Volume2, VolumeX } from "lucide-react";
import { DOWNLOADS } from "../lib/features";
import { ArtworkImage } from "./ArtworkImage";
import { ArtistLinks } from "./ArtistLinks";
import { LikeButton } from "./LikeButton";
import { DownloadButton } from "./DownloadButton";
import { HiResTag, PlaybackSourceBadge } from "./PlaybackSourceBadge";
import type { PlaybackState } from "../lib/engine/deck";
import { cleanDisplayTitle } from "../lib/displayText";
import { formatTime } from "../lib/formatTime";
import type { SearchResult } from "../lib/search";
import { isTauriEnvironment } from "../lib/search";
import { openImmersive } from "../lib/immersive";
import { keyHint, useKeyOverrides } from "../lib/keyBindings";
import { useLinger } from "../lib/motion";

/** How long the queue card takes to close (.player-pill-queue in signature.css). */
const QUEUE_CLOSE_MS = 320;

interface PlayerPillProps {
  track: SearchResult;
  isQueueOpen: boolean;
  isPlayerReady: boolean;
  playerState: PlaybackState;
  currentTime: number;
  duration: number;
  playbackError: string | null;
  volume: number;
  isMuted: boolean;
  onToggleQueue: () => void;
  onOpenNowPlaying: () => void;
  onBeginScrub: () => void;
  onScrub: (seconds: number) => void;
  onEndScrub: (seconds: number) => void;
  onToggleMute: () => void;
  onVolumeChange: (volume: number) => void;
  onPrevious: () => void;
  onPlayPause: () => void;
  onNext: () => void;
  canLike: boolean;
  onToggleLike: () => void;
  /** Right-click on the cover or title: the song menu. */
  onContextMenu: (e: ReactMouseEvent) => void;
  /** The queue, shown in a card above the pill while it is open. */
  children: ReactNode;
}

/**
 * The player as a black pill floating at the bottom of the page (the Signature look). The cover
 * and title open Now Playing; the queue opens in a card above the pill.
 */
export const PlayerPill = memo(function PlayerPill({
  track,
  isQueueOpen,
  isPlayerReady,
  playerState,
  currentTime,
  duration,
  playbackError,
  volume,
  isMuted,
  onToggleQueue,
  onOpenNowPlaying,
  onBeginScrub,
  onScrub,
  onEndScrub,
  onToggleMute,
  onVolumeChange,
  onPrevious,
  onPlayPause,
  onNext,
  canLike,
  onToggleLike,
  onContextMenu,
  children,
}: PlayerPillProps) {
  const keyOverrides = useKeyOverrides();
  const isPlaying = playerState === "playing";
  const isBusy = playerState === "buffering" || !isPlayerReady;
  const played = duration > 0 ? Math.min(1, Math.max(0, currentTime / duration)) : 0;

  // The list stays in the card until the card is gone. Esc closes it from App's shortcuts.
  const queueShown = useLinger(isQueueOpen, QUEUE_CLOSE_MS);

  // The speaker opens the volume pill above it (mute and the slider). A press anywhere else,
  // or Escape, closes it.
  const [volumeOpen, setVolumeOpen] = useState(false);
  const volumeRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!volumeOpen) return;
    const onDown = (e: PointerEvent) => {
      if (!volumeRef.current?.contains(e.target as Node)) setVolumeOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setVolumeOpen(false);
    };
    document.addEventListener("pointerdown", onDown);
    window.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onDown);
      window.removeEventListener("keydown", onKey);
    };
  }, [volumeOpen]);
  const silent = isMuted || volume === 0;

  return (
    <div className="player-pill-dock">
      <div className={`player-pill-queue ${isQueueOpen ? "is-open" : ""}`} inert={!isQueueOpen}>
        {queueShown && children}
      </div>

      <div className="player-pill" role="group" aria-label="Player">
        <div className="player-pill-song" onContextMenu={onContextMenu}>
          <button
            type="button"
            className={`player-pill-art ${isPlaying ? "is-playing" : ""}`}
            onClick={onOpenNowPlaying}
            aria-label="Open Now Playing"
            title={`Open Now Playing${keyHint("nowPlaying", keyOverrides)}`}
          >
            <ArtworkImage src={track.thumbnailUrl} videoId={track.videoId} alt="" variant="hero" priority />
          </button>
          <div className="player-pill-text">
            <button type="button" className="player-pill-title" onClick={onOpenNowPlaying} title={track.title}>
              <HiResTag videoId={track.videoId} />
              {cleanDisplayTitle(track.title)}
            </button>
            <div className="player-pill-source-row">
              <span className={`player-pill-artist ${playbackError ? "is-error" : ""}`} title={playbackError || track.artist}>
                {playbackError || <ArtistLinks artist={track.artist} artists={track.artists} />}
              </span>
              {!playbackError && <PlaybackSourceBadge videoId={track.videoId} compact />}
            </div>
          </div>
          <LikeButton className="player-pill-like" size={16} videoId={track.videoId} enabled={canLike} onToggle={onToggleLike} />
          {DOWNLOADS && <DownloadButton className="player-pill-like" size={15} track={track} />}
        </div>

        <div className="player-pill-transport">
          <button type="button" className="player-pill-btn" onClick={onPrevious} aria-label="Previous" title="Previous">
            <SkipBack size={18} fill="currentColor" />
          </button>
          <button
            type="button"
            className="player-pill-play"
            onClick={onPlayPause}
            disabled={!isPlayerReady}
            aria-label={isBusy ? "Loading" : isPlaying ? "Pause" : "Play"}
            title={isPlaying ? "Pause" : "Play"}
          >
            {isBusy ? (
              <Loader2 size={18} className="player-pill-spin" />
            ) : isPlaying ? (
              <Pause size={18} fill="currentColor" />
            ) : (
              <Play size={18} fill="currentColor" />
            )}
          </button>
          <button type="button" className="player-pill-btn" onClick={onNext} aria-label="Next" title="Next">
            <SkipForward size={18} fill="currentColor" />
          </button>
        </div>

        <div className="player-pill-tools">
          <span className="player-pill-time">
            {formatTime(currentTime)} / {formatTime(duration)}
          </span>
          <button
            type="button"
            className={`player-pill-btn ${isQueueOpen ? "is-active" : ""}`}
            onClick={onToggleQueue}
            aria-pressed={isQueueOpen}
            aria-label="Queue"
            title="Queue"
          >
            <ListMusic size={18} />
          </button>
          <div ref={volumeRef} className={`player-pill-volume ${volumeOpen ? "is-open" : ""}`}>
            <div className="player-pill-volume-pop" role="group" aria-label="Volume" inert={!volumeOpen}>
              <button
                type="button"
                className="player-pill-volume-mute"
                onClick={onToggleMute}
                aria-label={isMuted ? "Unmute" : "Mute"}
                title={isMuted ? "Unmute" : "Mute"}
              >
                {silent ? <VolumeX size={16} /> : <Volume2 size={16} />}
              </button>
              <input
                type="range"
                min={0}
                max={100}
                step={5}
                value={isMuted ? 0 : volume}
                onChange={(e) => onVolumeChange(Number(e.target.value))}
                aria-label="Volume"
                style={{ "--level": (isMuted ? 0 : volume) / 100 } as CSSProperties}
              />
            </div>
            <button
              type="button"
              className="player-pill-btn"
              onClick={() => setVolumeOpen((open) => !open)}
              aria-label="Volume"
              aria-expanded={volumeOpen}
              title="Volume"
            >
              {silent ? <VolumeX size={18} /> : <Volume2 size={18} />}
            </button>
          </div>
          {isTauriEnvironment() && (
            <button
              type="button"
              className="player-pill-btn"
              onClick={() => openImmersive()}
              aria-label="Immersive mode"
              title={`Immersive mode${keyHint("immersive", keyOverrides)}`}
            >
              <MonitorPlay size={17} />
            </button>
          )}
          <button
            type="button"
            className="player-pill-btn"
            onClick={onOpenNowPlaying}
            aria-label="Open Now Playing"
            title={`Open Now Playing${keyHint("nowPlaying", keyOverrides)}`}
          >
            <Maximize2 size={16} />
          </button>
        </div>

        <input
          type="range"
          className="player-pill-scrubber"
          min="0"
          max={duration || 0}
          step="0.1"
          value={Math.min(currentTime, duration || 0)}
          onPointerDown={onBeginScrub}
          onChange={(event) => onScrub(Number(event.target.value))}
          onPointerUp={(event) => onEndScrub(Number(event.currentTarget.value))}
          disabled={!isPlayerReady || duration <= 0}
          aria-label="Seek track"
          style={{ "--played": played } as CSSProperties}
        />
      </div>
    </div>
  );
});
