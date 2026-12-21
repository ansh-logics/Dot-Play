import { useState } from "react";
import {
  ChevronDown,
  Disc3,
  Expand,
  Infinity as InfinityIcon,
  ListPlus,
  Loader2,
  MonitorPlay,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Shrink,
  Shuffle,
  SkipBack,
  SkipForward,
  Volume,
  Volume1,
  Volume2,
  VolumeX,
} from "lucide-react";
import "./signature-player.css";
import { cleanDisplayTitle } from "../../lib/displayText";
import { formatTime } from "../../lib/formatTime";
import { formatRemaining, useTimeDisplay } from "../../lib/timeDisplay";
import { openImmersive } from "../../lib/immersive";
import { isTauriEnvironment } from "../../lib/search";
import { ArtistLinks } from "../ArtistLinks";
import { LikeButton } from "../LikeButton";
import { AmLyricsPanel } from "./AmLyricsPanel";
import { Slider } from "./ControlDeck";
import { QueuePanel } from "./QueuePanel";
import { SettledArt } from "./SettledArt";
import type { NowPlayingProps } from "./NowPlaying";
import type { SettledArtwork } from "./useSettledArtwork";
import type { LyricsStatus, useLyrics } from "./useLyrics";

export interface SignaturePlayerProps extends NowPlayingProps {
  art: SettledArtwork | null;
  lyrics: ReturnType<typeof useLyrics>["data"];
  lyricsStatus: LyricsStatus;
  hasLyrics: boolean;
  /** The lower card shows the queue instead of the lyrics. */
  queueOpen: boolean;
  onToggleQueue: () => void;
  reduceMotion: boolean;
  /** A style change is being revealed: stop feeding the lyrics time. */
  lyricsPaused: boolean;
  onOpenLyricsPicker: () => void;
  onOpenStyle: () => void;
  isFullscreen: boolean;
  onToggleFullscreen: () => void;
}

/** Lyrics sized for the card, not for the full-screen stage. */
const CARD_LYRICS_CSS = `
.lyrics-container {
  --lyplus-font-size-base: clamp(19px, 1.9vw, 28px);
  --am-lyrics-line-spacing: calc(clamp(19px, 1.9vw, 28px) * 0.6);
  --lyrics-scroll-padding-top: 26%;
}
`;

/**
 * The Signature player: the same three stacked cards as the Android app, laid out wide.
 * A cover card on the left; on the right a controls card and, under it, a card that shows
 * the lyrics or the queue. Plain colours on the dark base: no glass and no album wash.
 */
export function SignaturePlayer(props: SignaturePlayerProps) {
  const { session, modes, isPlaying, isBuffering, isReady, currentTime, duration, volume, isMuted } = props;
  const track = session.currentTrack!;
  const [scrubTime, setScrubTime] = useState<number | null>(null);
  const shownTime = scrubTime ?? currentTime;
  const [timeDisplay, toggleTimeDisplay] = useTimeDisplay();
  const timeDisplayLabel = timeDisplay === "total" ? "Show time left" : "Show total time";
  const effectiveVolume = isMuted ? 0 : volume;
  const VolumeIcon = effectiveVolume === 0 ? VolumeX : effectiveVolume < 34 ? Volume : effectiveVolume < 67 ? Volume1 : Volume2;
  const repeatLabel = { off: "Repeat off", all: "Repeat all", one: "Repeat one" }[modes.repeat];
  // No lyrics for this song: the lower card is the queue.
  const showQueue = props.queueOpen || !props.hasLyrics;

  return (
    <div className="sigp">
      <section className="sigp-cover" aria-label="Cover">
        <SettledArt art={props.art} alt={`${track.title} artwork`} />
        <div className="sigp-cover-bar">
          <button type="button" className="sigp-float" onClick={props.onClose} aria-label="Close now playing" title="Close player">
            <ChevronDown size={20} />
          </button>
          <span className="sigp-cover-gap" />
          <button type="button" className="sigp-float" onClick={props.onOpenStyle} aria-label="Player style" title="Player style">
            <Disc3 size={18} />
          </button>
          {isTauriEnvironment() && (
            <button type="button" className="sigp-float" onClick={openImmersive} aria-label="Immersive mode" title="Immersive mode">
              <MonitorPlay size={18} />
            </button>
          )}
          <button
            type="button"
            className="sigp-float"
            onClick={props.onToggleFullscreen}
            aria-pressed={props.isFullscreen}
            aria-label="Full screen"
            title={props.isFullscreen ? "Exit full screen (Esc)" : "Full screen"}
          >
            {props.isFullscreen ? <Shrink size={18} /> : <Expand size={18} />}
          </button>
        </div>
      </section>

      <div className="sigp-side">
        <section className="sigp-card sigp-controls" aria-label="Player controls">
          <div className="sigp-song">
            <div className="sigp-song-side">
              {props.onToggleLike && (
                <LikeButton
                  className="sigp-quiet"
                  size={18}
                  videoId={track.videoId}
                  enabled={props.canLike ?? false}
                  onToggle={() => props.onToggleLike!(track)}
                />
              )}
            </div>
            <div className="sigp-song-text">
              <h1 className="sigp-title" title={track.title}>
                {cleanDisplayTitle(track.title)}
              </h1>
              <p className={`sigp-artist ${props.playbackError ? "is-error" : ""}`} title={props.playbackError ?? track.artist}>
                {props.playbackError ?? <ArtistLinks artist={track.artist} artists={track.artists} />}
              </p>
            </div>
            <div className="sigp-song-side is-end">
              {props.onSaveToPlaylist && (
                <button
                  type="button"
                  className="sigp-quiet"
                  onClick={() => props.onSaveToPlaylist!(track)}
                  aria-label="Save to playlist"
                  title="Save to playlist"
                >
                  <ListPlus size={19} />
                </button>
              )}
            </div>
          </div>

          <div className="sigp-progress">
            <div className="sigp-times">
              <span aria-hidden="true">{formatTime(shownTime)}</span>
              <button type="button" className="time-toggle" onClick={toggleTimeDisplay} aria-label={timeDisplayLabel} title={timeDisplayLabel}>
                {timeDisplay === "total" ? formatTime(duration) : formatRemaining(duration, shownTime)}
              </button>
            </div>
            <Slider
              value={currentTime}
              max={duration}
              step={5}
              label="Seek"
              valueText={`${formatTime(shownTime)} of ${formatTime(duration)}`}
              disabled={!isReady || duration <= 0}
              onScrub={setScrubTime}
              onCommit={(t) => {
                setScrubTime(null);
                props.onSeek(t);
              }}
            />
          </div>

          <div className="sigp-transport">
            <button
              type="button"
              className={`sigp-quiet ${modes.shuffle ? "is-on" : ""}`}
              onClick={props.onToggleShuffle}
              aria-label="Shuffle"
              aria-pressed={modes.shuffle}
              title={modes.shuffle ? "Shuffle on" : "Shuffle off"}
            >
              <Shuffle size={18} />
            </button>
            <button type="button" className="sigp-round" onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
              <SkipBack size={20} fill="currentColor" strokeWidth={1.5} />
            </button>
            <button
              type="button"
              className="sigp-play"
              onClick={props.onPlayPause}
              disabled={!isReady}
              aria-label={isPlaying ? "Pause" : "Play"}
            >
              {!isReady || isBuffering ? (
                <Loader2 size={20} className="np-spin" />
              ) : isPlaying ? (
                <Pause size={20} fill="currentColor" strokeWidth={0} />
              ) : (
                <Play size={20} fill="currentColor" strokeWidth={0} style={{ marginLeft: 2 }} />
              )}
            </button>
            <button type="button" className="sigp-round" onClick={props.onNext} disabled={!isReady} aria-label="Next">
              <SkipForward size={20} fill="currentColor" strokeWidth={1.5} />
            </button>
            <button
              type="button"
              className={`sigp-quiet ${modes.repeat !== "off" ? "is-on" : ""}`}
              onClick={props.onCycleRepeat}
              aria-label={repeatLabel}
              aria-pressed={modes.repeat !== "off"}
              title={repeatLabel}
            >
              {modes.repeat === "one" ? <Repeat1 size={18} /> : <Repeat size={18} />}
            </button>
          </div>

          <div className="sigp-extras">
            <button
              type="button"
              className={`sigp-quiet ${modes.autoplay ? "is-on" : ""}`}
              onClick={props.onToggleAutoplay}
              aria-label="Autoplay"
              aria-pressed={modes.autoplay}
              title={modes.autoplay ? "Autoplay on: keeps playing similar songs" : "Autoplay off"}
            >
              <InfinityIcon size={18} />
            </button>
            <div className="sigp-volume">
              <button type="button" className="sigp-quiet" onClick={props.onToggleMute} aria-label={isMuted ? "Unmute" : "Mute"} title={isMuted ? "Unmute" : "Mute"}>
                <VolumeIcon size={18} />
              </button>
              <Slider
                className="np-volume-slider"
                value={effectiveVolume}
                max={100}
                step={5}
                label="Volume"
                valueText={`${Math.round(effectiveVolume)}%`}
                onScrub={props.onVolumeChange}
                onCommit={props.onVolumeChange}
              />
            </div>
          </div>
        </section>

        <section className="sigp-card sigp-lower" aria-label={showQueue ? "Queue" : "Lyrics"}>
          <div className="sigp-tabs" role="tablist" aria-label="Lyrics or queue">
            <button
              type="button"
              role="tab"
              aria-selected={!showQueue}
              className={`sigp-tab ${!showQueue ? "is-active" : ""}`}
              disabled={!props.hasLyrics}
              title={props.hasLyrics ? undefined : "No lyrics for this track"}
              onClick={() => showQueue && props.onToggleQueue()}
            >
              Lyrics
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={showQueue}
              className={`sigp-tab ${showQueue ? "is-active" : ""}`}
              onClick={() => !showQueue && props.onToggleQueue()}
            >
              Up next
            </button>
          </div>
          <div className="sigp-lower-body">
            {showQueue ? (
              <QueuePanel
                session={session}
                history={props.history}
                autoplay={modes.autoplay}
                isOpen
                onSelectTrack={props.onSelectTrack}
                onReorderUpcoming={props.onReorderUpcoming}
                onRemoveUpcoming={props.onRemoveUpcoming}
                onClearUpcoming={props.onClearUpcoming}
                onPlayNext={props.onPlayNext}
                onAddToQueue={props.onAddToQueue}
                onContextMenu={props.onContextMenu}
              />
            ) : (
              <AmLyricsPanel
                data={props.lyrics}
                status={props.lyricsStatus}
                currentTime={currentTime}
                isPlaying={isPlaying}
                onSeek={props.onSeek}
                reduceMotion={props.reduceMotion}
                paused={props.lyricsPaused}
                trackKey={track.videoId}
                shadowCss={CARD_LYRICS_CSS}
                onOpenLyricsPicker={props.onOpenLyricsPicker}
              />
            )}
          </div>
        </section>
      </div>
    </div>
  );
}
