import { keyHint, useKeyOverrides } from "../../lib/keyBindings";
import { useRef, useState, type KeyboardEvent, type PointerEvent } from "react";
import {
  Infinity as InfinityIcon,
  ListMusic,
  ListPlus,
  Loader2,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Shuffle,
  SkipBack,
  SkipForward,
  Volume,
  Volume1,
  Volume2,
  VolumeX,
} from "lucide-react";
import type { PlaybackModes } from "../../lib/playbackModes";
import { LikeButton } from "../LikeButton";
import { PlaybackExtrasPicker } from "./PlaybackExtrasPicker";
import { formatTime } from "../../lib/formatTime";
import { formatRemaining, useTimeDisplay } from "../../lib/timeDisplay";

interface SliderProps {
  value: number;
  max: number;
  label: string;
  valueText: string;
  disabled?: boolean;
  step: number;
  className?: string;
  /** Called continuously while dragging. */
  onScrub?: (value: number) => void;
  /** Called once on release / keyboard step. */
  onCommit: (value: number) => void;
}

/** Pointer-captured slider. Shared by the progress bar and the volume control. */
export function Slider({ value, max, label, valueText, disabled, step, className = "", onScrub, onCommit }: SliderProps) {
  const trackRef = useRef<HTMLDivElement>(null);
  const [dragValue, setDragValue] = useState<number | null>(null);
  const shown = dragValue ?? value;
  const pct = max > 0 ? Math.min(100, Math.max(0, (shown / max) * 100)) : 0;

  const valueAt = (clientX: number) => {
    const rect = trackRef.current!.getBoundingClientRect();
    return Math.min(1, Math.max(0, (clientX - rect.left) / rect.width)) * max;
  };

  const onPointerDown = (e: PointerEvent<HTMLDivElement>) => {
    if (disabled || e.button !== 0) return;
    e.stopPropagation(); // never start a sheet drag from a slider
    e.currentTarget.setPointerCapture(e.pointerId);
    const v = valueAt(e.clientX);
    setDragValue(v);
    onScrub?.(v);
  };
  const onPointerMove = (e: PointerEvent<HTMLDivElement>) => {
    if (dragValue === null) return;
    const v = valueAt(e.clientX);
    setDragValue(v);
    onScrub?.(v);
  };
  const onPointerUp = (e: PointerEvent<HTMLDivElement>) => {
    if (dragValue === null) return;
    const v = valueAt(e.clientX);
    setDragValue(null);
    onCommit(v);
  };
  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    const delta =
      e.key === "ArrowRight" || e.key === "ArrowUp" ? step : e.key === "ArrowLeft" || e.key === "ArrowDown" ? -step : 0;
    if (!delta && e.key !== "Home" && e.key !== "End") return;
    e.preventDefault();
    e.stopPropagation(); // don't also trigger the app's global ±5s seek
    const next = e.key === "Home" ? 0 : e.key === "End" ? max : Math.min(max, Math.max(0, value + delta));
    onCommit(next);
  };

  return (
    <div
      ref={trackRef}
      className={`np-slider ${dragValue !== null ? "is-dragging" : ""} ${disabled ? "is-disabled" : ""} ${className}`}
      role="slider"
      tabIndex={disabled ? -1 : 0}
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={Math.round(max)}
      aria-valuenow={Math.round(shown)}
      aria-valuetext={valueText}
      aria-disabled={disabled}
      onPointerDown={onPointerDown}
      onPointerMove={onPointerMove}
      onPointerUp={onPointerUp}
      onPointerCancel={() => setDragValue(null)}
      onKeyDown={onKeyDown}
      style={{ ["--np-pct" as string]: `${pct}%` }}
    >
      <div className="np-slider-rail">
        <div className="np-slider-fill" />
      </div>
      <div className="np-slider-knob" />
    </div>
  );
}

export interface ControlDeckProps {
  currentTime: number;
  duration: number;
  isPlaying: boolean;
  isBuffering: boolean;
  isReady: boolean;
  volume: number;
  isMuted: boolean;
  modes: PlaybackModes;
  onPlayPause: () => void;
  onNext: () => void;
  onPrevious: () => void;
  onSeek: (seconds: number) => void;
  onToggleMute: () => void;
  onVolumeChange: (volume: number) => void;
  onCycleRepeat: () => void;
  onToggleAutoplay: () => void;
  onToggleShuffle: () => void;
  queueOpen: boolean;
  onToggleQueue: () => void;
  /** Whether the technical panel is open, and how to toggle it (absent: no panel). */
  statsOpen?: boolean;
  onToggleStats?: () => void;
  /** The current song's heart; absent where liking isn't possible. */
  like?: { videoId: string; enabled: boolean; onToggle: () => void; onSave?: () => void };
}

export function ControlDeck(props: ControlDeckProps) {
  const keyOverrides = useKeyOverrides();
  const { currentTime, duration, isPlaying, isBuffering, isReady, volume, isMuted, modes } = props;
  const [scrubTime, setScrubTime] = useState<number | null>(null);
  const shownTime = scrubTime ?? currentTime;
  const [timeDisplay, toggleTimeDisplay] = useTimeDisplay();
  const timeDisplayLabel = timeDisplay === "total" ? "Show time left" : "Show total time";
  const effectiveVolume = isMuted ? 0 : volume;
  const VolumeIcon = effectiveVolume === 0 ? VolumeX : effectiveVolume < 34 ? Volume : effectiveVolume < 67 ? Volume1 : Volume2;
  const repeatLabel = { off: "Repeat off", all: "Repeat all", one: "Repeat one" }[modes.repeat];

  return (
    <div className="np-deck">
      <div className="np-progress">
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
        <div className="np-times">
          {/* The slider already announces the position. */}
          <span aria-hidden="true">{formatTime(shownTime)}</span>
          <button
            type="button"
            className="time-toggle"
            onClick={toggleTimeDisplay}
            aria-label={timeDisplayLabel}
            title={timeDisplayLabel}
          >
            {timeDisplay === "total" ? formatTime(duration) : formatRemaining(duration, shownTime)}
          </button>
        </div>
      </div>

      <div className="np-deck-row">
        <div className="np-pill np-modes" role="group" aria-label="Playback modes">
          <button
            type="button"
            className={`np-mode ${modes.repeat !== "off" ? "is-on" : ""}`}
            onClick={props.onCycleRepeat}
            aria-label={repeatLabel}
            aria-pressed={modes.repeat !== "off"}
            title={repeatLabel}
          >
            {modes.repeat === "one" ? <Repeat1 size={17} /> : <Repeat size={17} />}
          </button>
          <button
            type="button"
            className={`np-mode ${modes.autoplay ? "is-on" : ""}`}
            onClick={props.onToggleAutoplay}
            aria-label="Autoplay"
            aria-pressed={modes.autoplay}
            title={modes.autoplay ? "Autoplay on — keeps playing similar songs" : "Autoplay off"}
          >
            <InfinityIcon size={18} />
          </button>
          <button
            type="button"
            className={`np-mode ${modes.shuffle ? "is-on" : ""}`}
            onClick={props.onToggleShuffle}
            aria-label="Shuffle"
            aria-pressed={modes.shuffle}
            title={modes.shuffle ? "Shuffle on" : "Shuffle off"}
          >
            <Shuffle size={17} />
          </button>
        </div>

        <div className="np-transport">
          <button type="button" className="np-skip" onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
            <SkipBack size={22} fill="currentColor" strokeWidth={1.5} />
          </button>
          <button
            type="button"
            className={`np-play ${isBuffering ? "is-buffering" : ""}`}
            onClick={props.onPlayPause}
            disabled={!isReady}
            aria-label={isPlaying ? "Pause" : "Play"}
          >
            {!isReady || isBuffering ? (
              <Loader2 size={18} className="np-spin" />
            ) : isPlaying ? (
              <Pause size={18} fill="currentColor" strokeWidth={0} />
            ) : (
              <Play size={18} fill="currentColor" strokeWidth={0} style={{ marginLeft: 2 }} />
            )}
          </button>
          <button type="button" className="np-skip" onClick={props.onNext} disabled={!isReady} aria-label="Next">
            <SkipForward size={22} fill="currentColor" strokeWidth={1.5} />
          </button>
        </div>

        <div className="np-deck-end">
        {props.like && (
          <div className="np-pill np-song-actions" role="group" aria-label="Song">
            <LikeButton
              className="np-song-action"
              size={18}
              videoId={props.like.videoId}
              enabled={props.like.enabled}
              onToggle={props.like.onToggle}
            />
            {props.like.onSave && (
              <button
                type="button"
                className="np-song-action"
                onClick={props.like.onSave}
                aria-label="Save to playlist"
                title="Save to playlist"
              >
                <ListPlus size={19} />
              </button>
            )}
          </div>
        )}
        <PlaybackExtrasPicker statsOpen={props.statsOpen} onToggleStats={props.onToggleStats} />
        <div className="np-pill np-volume">
          <button
            type="button"
            className="np-volume-btn"
            onClick={props.onToggleMute}
            aria-label={isMuted ? "Unmute" : "Mute"}
            title={isMuted ? "Unmute" : "Mute"}
          >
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
        <button
          type="button"
          className={`np-pill np-round-btn np-queue-toggle ${props.queueOpen ? "is-on" : ""}`}
          onClick={props.onToggleQueue}
          aria-expanded={props.queueOpen}
          aria-controls="np-card"
          aria-label="Queue"
          title={`${props.queueOpen ? "Hide queue" : "Show queue"}${keyHint("npQueue", keyOverrides)}`}
        >
          <ListMusic size={19} />
        </button>
        </div>
      </div>
    </div>
  );
}
