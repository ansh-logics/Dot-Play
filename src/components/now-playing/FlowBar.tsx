import { memo, type MouseEvent as ReactMouseEvent } from "react";
import { FastForward, ListMusic, MessageSquareQuote, MoreHorizontal, Pause, Play, Rewind, Volume2, VolumeX } from "lucide-react";
import type { SearchResult } from "../../lib/search";
import { cleanDisplayTitle } from "../../lib/displayText";
import { formatTime } from "../../lib/formatTime";

interface FlowBarProps {
  track: SearchResult;
  /** The settled cover, when it has loaded; the song's own thumbnail until then. */
  artUrl?: string;
  isPlaying: boolean;
  currentTime: number;
  duration: number;
  volume: number;
  isMuted: boolean;
  lyricsOn: boolean;
  hasLyrics: boolean;
  /** Hidden while the queue sheet is open. */
  hidden: boolean;
  onPrevious: () => void;
  onPlayPause: () => void;
  onNext: () => void;
  onSeek: (seconds: number) => void;
  onToggleMute: () => void;
  onVolumeChange: (volume: number) => void;
  onToggleLyrics: () => void;
  /** Opens the sheet with the queue, like, shuffle, repeat and speed. */
  onOpenQueue: () => void;
}

/**
 * Flow's bottom bar: one floating glass row. Transport on the left, the song with its
 * progress in the middle, and lyrics, queue and volume on the right. Everything else (like,
 * shuffle, repeat, speed) is in the queue sheet behind the queue and "more" buttons.
 */
export const FlowBar = memo(function FlowBar({
  track,
  artUrl,
  isPlaying,
  currentTime,
  duration,
  volume,
  isMuted,
  lyricsOn,
  hasLyrics,
  hidden,
  onPrevious,
  onPlayPause,
  onNext,
  onSeek,
  onToggleMute,
  onVolumeChange,
  onToggleLyrics,
  onOpenQueue,
}: FlowBarProps) {
  const fraction = duration > 0 ? Math.min(1, Math.max(0, currentTime / duration)) : 0;
  const seekFromClick = (e: ReactMouseEvent<HTMLButtonElement>) => {
    if (duration <= 0) return;
    const rect = e.currentTarget.getBoundingClientRect();
    onSeek(Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width)) * duration);
  };
  const title = cleanDisplayTitle(track.title);

  return (
    <div className={`flow-bar ${hidden ? "is-hidden" : ""}`} role="group" aria-label="Player controls" aria-hidden={hidden} data-no-sheet-drag>
      <div className="flow-bar-group">
        <button type="button" className="flow-bar-btn" onClick={onPrevious} aria-label="Previous" title="Previous">
          <Rewind size={20} fill="currentColor" />
        </button>
        <button type="button" className="flow-bar-btn" onClick={onPlayPause} aria-label={isPlaying ? "Pause" : "Play"} title={isPlaying ? "Pause" : "Play"}>
          {isPlaying ? <Pause size={22} fill="currentColor" /> : <Play size={22} fill="currentColor" />}
        </button>
        <button type="button" className="flow-bar-btn" onClick={onNext} aria-label="Next" title="Next">
          <FastForward size={20} fill="currentColor" />
        </button>
      </div>

      <div className="flow-bar-chip">
        <img className="flow-bar-art" src={artUrl ?? track.thumbnailUrl} alt="" referrerPolicy="no-referrer" />
        <div className="flow-bar-text">
          <span className="flow-bar-title" title={track.title}>
            {title}
          </span>
          <span className="flow-bar-artist">{track.artist}</span>
        </div>
        <span className="flow-bar-time">
          {formatTime(currentTime)} / {formatTime(duration)}
        </span>
        <button type="button" className="flow-bar-btn is-small" onClick={onOpenQueue} aria-label="More: like, shuffle, repeat and speed" title="Like, shuffle, repeat and speed">
          <MoreHorizontal size={16} />
        </button>
        <button
          type="button"
          className="flow-bar-progress"
          onClick={seekFromClick}
          aria-label={`Seek. ${formatTime(currentTime)} of ${formatTime(duration)}`}
          title="Click to seek"
        >
          {/* Scaled, not resized: the line moves ten times a second and this never touches layout. */}
          <span className="flow-bar-progress-fill" style={{ transform: `scaleX(${fraction.toFixed(4)})` }} />
        </button>
      </div>

      <div className="flow-bar-group">
        <button
          type="button"
          className={`flow-bar-btn ${lyricsOn ? "is-active" : ""}`}
          onClick={onToggleLyrics}
          disabled={!hasLyrics}
          aria-pressed={lyricsOn}
          aria-label="Lyrics"
          title={hasLyrics ? (lyricsOn ? "Hide lyrics" : "Show lyrics") : "No lyrics for this track"}
        >
          <MessageSquareQuote size={19} />
        </button>
        <button type="button" className="flow-bar-btn" onClick={onOpenQueue} aria-label="Queue" title="Queue">
          <ListMusic size={19} />
        </button>
        <div className="flow-bar-volume">
          <input
            type="range"
            min={0}
            max={100}
            step={5}
            value={isMuted ? 0 : volume}
            onChange={(e) => onVolumeChange(Number(e.target.value))}
            aria-label="Volume"
          />
          <button type="button" className="flow-bar-btn" onClick={onToggleMute} aria-label={isMuted ? "Unmute" : "Mute"} title={isMuted ? "Unmute" : "Mute"}>
            {isMuted || volume === 0 ? <VolumeX size={19} /> : <Volume2 size={19} />}
          </button>
        </div>
      </div>
    </div>
  );
});
