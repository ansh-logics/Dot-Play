import { memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type KeyboardEvent as ReactKeyboardEvent, type MouseEvent as ReactMouseEvent, type PointerEvent as ReactPointerEvent } from "react";
import { FLOW_SIDE, flowArtUrl, useWarmFlowArt } from "./flowArt";
import type { SearchResult } from "../../lib/search";
import { cleanDisplayTitle } from "../../lib/displayText";
import "./flow.css";

const WHEEL_STEP = 60;
const WHEEL_REST_MS = 220;
/** Movement before a press becomes a drag (below it, it is a click). */
const DRAG_THRESHOLD_PX = 6;
/** A released drag keeps going for about this long at its release speed. */
const FLING_SECONDS = 0.18;
const VELOCITY_WINDOW_MS = 90;
/** The most cards one drag can travel. */
const DRAG_MAX_STEPS = 6;

/** One card of the fan. */
export interface FlowFanCard {
  /** Stays the same for as long as the card is the same thing, so it glides, never reloads. */
  key: string;
  track: SearchResult;
  /** Where it sits: 0 in front, negative to the left, positive to the right. */
  position: number;
  /** Shows the moving bars (the song that is playing). */
  live?: boolean;
}

/**
 * Where a card sits for a given distance from the centre. Each card carries its own
 * perspective() (a shared `perspective` on the parent renders flat in the app's WebKit).
 * Left cards turn so their right edge recedes behind the next card; right cards mirror that.
 * Cards past the last visible place are hidden, so new ones glide in from the edge.
 */
function poseFor(p: number, visible: number): CSSProperties {
  const a = Math.abs(p);
  const side = Math.sign(p);
  // Card widths from the centre: the first neighbour tucks in closer than the rest.
  const x = a === 0 ? 0 : side * (0.66 + (a - 1) * 0.5);
  const rotate = a === 0 ? 0 : -side * (30 + Math.min(a - 1, 2) * 4);
  const depth = -a * 110;
  const scale = 1 - Math.min(a, FLOW_SIDE + 1) * 0.075;
  return {
    transform: `perspective(1500px) translateX(calc(var(--flow-w) * ${x.toFixed(3)})) translateZ(${depth}px) rotateY(${rotate}deg) scale(${scale.toFixed(3)})`,
    zIndex: 20 - Math.round(a),
    // Whole places are fully shown or hidden; while a drag holds a card between the last
    // place and the edge, it fades in step with the pointer.
    opacity: Math.min(1, Math.max(0, visible + 1 - a)),
    // Side cards are dimmed by a dark overlay whose opacity this sets. (A CSS filter here
    // would make every card redraw on each frame of the glide.)
    ["--flow-dim" as string]: (Math.min(a, FLOW_SIDE) * 0.1).toFixed(2),
    pointerEvents: a > visible ? "none" : undefined,
  };
}

/** Video thumbnails carry black bars above and below the picture; album covers don't. */
const isVideoThumb = (url: string) => /ytimg\.com\/vi(_webp)?\//.test(url);

interface FlowFanProps {
  cards: FlowFanCard[];
  isPlaying: boolean;
  reduceMotion: boolean;
  label: string;
  onCardClick: (card: FlowFanCard) => void;
  /** Arrow keys and the wheel: -1 or 1. */
  onMove?: (dir: number) => void;
  /** Enter on the fan. */
  onActivateFront?: () => void;
  onCardContextMenu?: (e: ReactMouseEvent, card: FlowFanCard) => void;
  /** Which wheel movement browses: "all" in the player, "horizontal" on a scrolling page. */
  wheel?: "all" | "horizontal" | "cards";
  /** Kept for callers: the fan always draws plain pictures now. */
  plain?: boolean;
  /** Display only: no clicks or keys (the immersive window). */
  passive?: boolean;
  /** Press and drag sideways to browse; the cards follow the pointer (Home's Top Picks). */
  draggable?: boolean;
  /** How many cards show on each side (fewer when the fan shares the stage with lyrics). */
  visible?: number;
  /** The fan sits in the left half of its stage (lyrics take the right half). */
  half?: boolean;
}

/**
 * The fan itself: tall cards standing in a row, the front one flat and the rest turned away.
 * It only draws what it is given; the queue (FlowStage) and Home (TopPicksFlow) decide which
 * cards there are and where each one sits.
 */
export const FlowFan = memo(function FlowFan({
  cards,
  isPlaying,
  reduceMotion,
  label,
  onCardClick,
  onMove,
  onActivateFront,
  onCardContextMenu,
  wheel = "all",
  passive = false,
  draggable = false,
  visible = FLOW_SIDE,
  half = false,
}: FlowFanProps) {
  // The cards never change size and the stage never changes size. The whole fan is placed
  // with one GPU transform: scaled to fit the room it has, and moved into the left half when
  // lyrics take the right. Going between layouts is that one transform easing to its new
  // value; nothing is laid out again and no script runs per frame.
  const stageRef = useRef<HTMLDivElement>(null);
  const [place, setPlace] = useState({ fit: 1, shift: 0, measured: false });
  useLayoutEffect(() => {
    const el = stageRef.current;
    if (!el) return;
    const measure = () => {
      const card = el.querySelector<HTMLElement>(".flow-card");
      if (!card || card.offsetWidth === 0) return;
      const room = half ? el.clientWidth * 0.52 : el.clientWidth;
      // Front card plus the turned cards each side, with a little air at the ends.
      const span = card.offsetWidth * (2 * (0.66 + (visible - 1) * 0.5) + 0.9);
      const tall = card.offsetHeight * 1.04;
      const fit = Math.min(1, room / span, el.clientHeight / tall);
      // Half mode: the fan's centre moves from the middle of the stage to the middle of its half.
      const shift = half ? Math.round(room / 2 - el.clientWidth / 2) : 0;
      setPlace((prev) => (prev.measured && Math.abs(prev.fit - fit) < 0.005 && prev.shift === shift ? prev : { fit, shift, measured: true }));
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => observer.disconnect();
  }, [visible, half, cards.length]);
  // The first placement is not animated; changes after it are.
  const [settled, setSettled] = useState(false);
  useEffect(() => {
    if (!place.measured || settled) return;
    const frame = requestAnimationFrame(() => setSettled(true));
    return () => cancelAnimationFrame(frame);
  }, [place.measured, settled]);

  const onKeyDown = (e: ReactKeyboardEvent<HTMLDivElement>) => {
    if (passive) return;
    if (e.key === "ArrowRight" && onMove) {
      e.preventDefault();
      e.stopPropagation();
      onMove(1);
    } else if (e.key === "ArrowLeft" && onMove) {
      e.preventDefault();
      e.stopPropagation();
      onMove(-1);
    } else if (e.key === "Enter" && onActivateFront) {
      e.preventDefault();
      e.stopPropagation();
      onActivateFront();
    }
  };

  // Wheel / trackpad: one card per gesture step, then a short rest so a single swipe
  // doesn't run through the whole row.
  const wheelState = useRef({ sum: 0, restUntil: 0 });
  useEffect(() => {
    const el = stageRef.current;
    if (!el || passive || !onMove) return;
    const onWheel = (e: WheelEvent) => {
      if (e.ctrlKey) return; // pinch to zoom
      const sideways = Math.abs(e.deltaX) > Math.abs(e.deltaY);
      // On a page that scrolls, only a sideways swipe browses; up and down stays the page's.
      if (wheel === "horizontal" && !sideways) return;
      // "cards": up and down browses only over a card; over the empty sides the page scrolls.
      if (wheel === "cards" && !sideways && !(e.target as Element | null)?.closest?.(".flow-card")) return;
      const raw = sideways ? e.deltaX : e.deltaY;
      // A mouse wheel on Windows and Linux can report lines: count each as 40px.
      const delta = e.deltaMode === WheelEvent.DOM_DELTA_PIXEL ? raw : raw * 40;
      if (!delta) return;
      e.preventDefault();
      const now = performance.now();
      if (now < wheelState.current.restUntil) return;
      // Turning the other way starts over, so a change of mind answers at once.
      if (Math.sign(delta) !== Math.sign(wheelState.current.sum)) wheelState.current.sum = 0;
      wheelState.current.sum += delta;
      if (Math.abs(wheelState.current.sum) >= WHEEL_STEP) {
        onMove(wheelState.current.sum > 0 ? 1 : -1);
        wheelState.current.sum = 0;
        wheelState.current.restUntil = now + WHEEL_REST_MS;
      }
    };
    el.addEventListener("wheel", onWheel, { passive: false });
    return () => el.removeEventListener("wheel", onWheel);
  }, [onMove, passive, wheel]);

  // Drag: the cards follow the pointer, a fraction of a place at a time (`drag`, in places).
  // Letting go settles on the nearest card, carried on by the release speed, so a flick
  // travels several cards and a slow drag settles nearby.
  const canDrag = draggable && !passive && Boolean(onMove);
  const [drag, setDrag] = useState(0);
  const dragRef = useRef<{ id: number; x: number; step: number; dragging: boolean; samples: { t: number; x: number }[] } | null>(null);
  /** Set when a drag ends, so the click that follows the release doesn't also open a card. */
  const draggedRef = useRef(false);

  const onPointerDown = (e: ReactPointerEvent<HTMLDivElement>) => {
    draggedRef.current = false;
    if (!canDrag || e.button !== 0) return;
    const card = stageRef.current?.querySelector<HTMLElement>(".flow-card");
    // One place on screen: the gap between two turned cards, at the fan's current scale.
    const step = Math.max(40, (card?.offsetWidth ?? 200) * 0.55 * place.fit);
    dragRef.current = { id: e.pointerId, x: e.clientX, step, dragging: false, samples: [{ t: e.timeStamp, x: e.clientX }] };
  };

  const onPointerMove = (e: ReactPointerEvent<HTMLDivElement>) => {
    const d = dragRef.current;
    if (!d || d.id !== e.pointerId) return;
    const dx = e.clientX - d.x;
    if (!d.dragging) {
      if (Math.abs(dx) < DRAG_THRESHOLD_PX) return;
      // Captured only once it is a drag, so a plain click still reaches the card.
      d.dragging = true;
      e.currentTarget.setPointerCapture(e.pointerId);
    }
    d.samples.push({ t: e.timeStamp, x: e.clientX });
    while (d.samples.length > 2 && e.timeStamp - d.samples[0].t > VELOCITY_WINDOW_MS) d.samples.shift();
    // Dragging left brings the cards on the right to the front.
    setDrag(-dx / d.step);
  };

  const onPointerUp = (e: ReactPointerEvent<HTMLDivElement>) => {
    const d = dragRef.current;
    if (!d || d.id !== e.pointerId) return;
    dragRef.current = null;
    if (!d.dragging) return;
    draggedRef.current = true;
    const first = d.samples[0];
    const last = d.samples[d.samples.length - 1];
    const dt = (last.t - first.t) / 1000;
    // Held still before letting go: no fling.
    const stale = e.timeStamp - last.t > VELOCITY_WINDOW_MS;
    const velocity = dt > 0 && !stale ? (last.x - first.x) / dt : 0;
    const travelled = e.clientX - d.x + velocity * FLING_SECONDS;
    const steps = Math.max(-DRAG_MAX_STEPS, Math.min(DRAG_MAX_STEPS, Math.round(-travelled / d.step)));
    // In one render: the offset goes back to 0 as the row moves on by `steps`, so each card
    // glides on from where the pointer left it to its new place.
    setDrag(0);
    for (let i = 0; i < Math.abs(steps); i++) onMove?.(Math.sign(steps));
  };

  const onPointerCancel = (e: ReactPointerEvent<HTMLDivElement>) => {
    if (dragRef.current?.id !== e.pointerId) return;
    dragRef.current = null;
    setDrag(0);
  };

  return (
    <div
      ref={stageRef}
      className={`flow-stage ${reduceMotion ? "is-still" : ""} ${settled ? "is-settled" : ""} ${canDrag ? "is-draggable" : ""} ${drag !== 0 ? "is-dragging" : ""}`}
      role="listbox"
      aria-label={label}
      aria-orientation="horizontal"
      tabIndex={passive ? -1 : 0}
      onKeyDown={onKeyDown}
      onPointerDown={canDrag ? onPointerDown : undefined}
      onPointerMove={canDrag ? onPointerMove : undefined}
      onPointerUp={canDrag ? onPointerUp : undefined}
      onPointerCancel={canDrag ? onPointerCancel : undefined}
      onClickCapture={
        canDrag
          ? (e) => {
              if (!draggedRef.current) return;
              draggedRef.current = false;
              e.preventDefault();
              e.stopPropagation();
            }
          : undefined
      }
    >
      <div className="flow-fit" style={{ transform: `translate3d(${place.shift}px, 0, 0) scale(${place.fit.toFixed(4)})` }}>
      {cards.map((card) => {
        const front = card.position === 0;
        // Where the card is drawn: its place, moved by the drag in progress.
        const at = card.position - drag;
        const title = cleanDisplayTitle(card.track.title);
        const video = isVideoThumb(card.track.thumbnailUrl);
        return (
          <button
            key={card.key}
            type="button"
            role="option"
            aria-selected={front}
            aria-label={`${title} by ${card.track.artist}${card.live ? ", now playing" : ""}`}
            // A card past the last visible place is dropped from drawing once it has faded.
            className={`flow-card ${front ? "is-front" : ""} ${Math.abs(at) >= visible + 1 ? "is-off" : ""}`}
            style={poseFor(at, visible)}
            tabIndex={-1}
            disabled={passive}
            onClick={() => onCardClick(card)}
            onContextMenu={onCardContextMenu ? (e) => onCardContextMenu(e, card) : undefined}
          >
            <span className="flow-card-frame">
              {/* Everything on the card sits inside one clipped screen, so the fade and the
                  text always line up with the art's corners. */}
              <span className={`flow-card-screen ${video ? "is-video" : ""}`}>
                {/* A plain picture, the same one wherever the card stands, decoded off the
                    main thread: nothing is fetched or swapped while the card is moving. */}
                <img className="flow-card-art" src={flowArtUrl(card.track)} alt="" referrerPolicy="no-referrer" decoding="async" draggable={false} />
                <span className="flow-card-shade" />
                <span className="flow-card-text">
                  <span className="flow-card-title">{title}</span>
                  <span className="flow-card-artist">{card.track.artist}</span>
                </span>
                {card.live && (
                  <span className={`flow-card-live ${isPlaying ? "is-playing" : ""}`} aria-hidden="true">
                    <i />
                    <i />
                    <i />
                  </span>
                )}
                {/* Last, on top of everything: the one part that fades while a card moves, so
                    it is the only extra layer a card needs. */}
                <span className="flow-card-dim" />
              </span>
            </span>
          </button>
        );
      })}
      </div>
    </div>
  );
});

interface FlowStageProps {
  /** Songs already played, oldest first (the last one is "previous"). */
  history: SearchResult[];
  track: SearchResult;
  upcoming: SearchResult[];
  isPlaying: boolean;
  reduceMotion: boolean;
  /** Plays a song from up next. */
  onPlayTrack: (track: SearchResult) => void;
  /** Steps back to a played song, so the song that was playing becomes the next one. */
  onRewindTo?: (track: SearchResult) => void;
  onPlayPause: () => void;
  plain?: boolean;
  passive?: boolean;
  /** One card each side (when lyrics share the stage). */
  compact?: boolean;
}

interface QueueCard {
  key: string;
  track: SearchResult;
  /** A played song (on the left because it was played), as opposed to one wrapped round. */
  played?: boolean;
  /** Place in the queue relative to the current song: -1 previous, 0 current, 1 next. */
  offset: number;
}

/**
 * The queue as the fan. The current song is in front, played songs fan out to the left and
 * what's next to the right. The row is a ring: when there aren't enough played songs to fill
 * the left side, the far end of the queue wraps round to sit there, so the fan is always
 * full and every skip turns the whole ring one place.
 *
 * A card keeps one key for as long as it is the same song in the same run of the queue, so
 * when the song changes the cards glide one place over (keys that changed would rebuild them).
 */
export const FlowStage = memo(function FlowStage({
  history,
  track,
  upcoming,
  isPlaying,
  reduceMotion,
  onPlayTrack,
  onRewindTo,
  onPlayPause,
  passive = false,
  compact = false,
}: FlowStageProps) {
  const visible = compact ? 1 : FLOW_SIDE;
  // Have the pictures ready for the cards that will come into view over the next few skips.
  const ahead = useMemo(() => [...history.slice(-(FLOW_SIDE + 2)), ...upcoming.slice(0, FLOW_SIDE + 5), ...upcoming.slice(-FLOW_SIDE)], [history, upcoming]);
  useWarmFlowArt(ahead);
  const cards = useMemo<QueueCard[]>(() => {
    // One more than is shown on each side: the extra sits hidden, ready to glide in or out.
    const before = history.slice(-(FLOW_SIDE + 1));
    const after = upcoming.slice(0, FLOW_SIDE + 1);
    const seen = new Map<string, number>();
    const keyFor = (t: SearchResult) => {
      const n = seen.get(t.videoId) ?? 0;
      seen.set(t.videoId, n + 1);
      return `${t.videoId}#${n}`;
    };
    const list: QueueCard[] = [];
    before.forEach((t, i) => list.push({ key: keyFor(t), track: t, offset: i - before.length, played: true }));
    list.push({ key: keyFor(track), track, offset: 0 });
    after.forEach((t, i) => list.push({ key: keyFor(t), track: t, offset: i + 1 }));

    // The ring: fill what is left of the left side with the far end of the queue, the very
    // last song nearest the current one.
    const missing = FLOW_SIDE - before.length;
    if (missing > 0) {
      const rest = upcoming.slice(after.length);
      for (let j = 0; j < missing && j < rest.length; j++) {
        const t = rest[rest.length - 1 - j];
        list.push({ key: `wrap:${t.videoId}`, track: t, offset: -(before.length + 1 + j) });
      }
    }
    return list;
  }, [history, track, upcoming]);

  // The card in front while browsing; 0 is the current song. Kept with the song it belongs
  // to, so a new song starts back at the centre without an effect.
  const [browse, setBrowse] = useState({ id: track.videoId, focus: 0 });
  const focus = browse.id === track.videoId ? browse.focus : 0;
  const minFocus = Math.max(-visible, Math.min(...cards.map((c) => c.offset)));
  const maxFocus = Math.min(visible, Math.max(...cards.map((c) => c.offset)));
  const move = useCallback(
    (dir: number) =>
      setBrowse((b) => {
        const from = b.id === track.videoId ? b.focus : 0;
        return { id: track.videoId, focus: Math.max(minFocus, Math.min(maxFocus, from + dir)) };
      }),
    [minFocus, maxFocus, track.videoId],
  );

  const activate = useCallback(
    (c: QueueCard) => {
      if (c.offset === 0) onPlayPause();
      // A played song steps the ring back; anything else is taken from up next.
      else if (c.played && onRewindTo) onRewindTo(c.track);
      else onPlayTrack(c.track);
    },
    [onPlayPause, onPlayTrack, onRewindTo],
  );

  const fanCards = useMemo<FlowFanCard[]>(
    () => cards.map((c) => ({ key: c.key, track: c.track, position: c.offset - focus, live: c.offset === 0 })),
    [cards, focus],
  );
  const byKey = useMemo(() => new Map(cards.map((c) => [c.key, c])), [cards]);

  return (
    <FlowFan
      cards={fanCards}
      isPlaying={isPlaying}
      reduceMotion={reduceMotion}
      label="Queue"
      // One click plays exactly the song on the card (the current one toggles play).
      onCardClick={(card) => {
        const c = byKey.get(card.key);
        if (c) activate(c);
      }}
      onMove={move}
      onActivateFront={() => {
        const c = cards.find((x) => x.offset === focus);
        if (c) activate(c);
      }}
      passive={passive}
      visible={visible}
      half={compact}
    />
  );
});
