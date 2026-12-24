import { useEffect, useRef, useState, type PointerEvent } from "react";
import { useReducedMotion } from "motion/react";
import data from "./playerShapes.json";

/**
 * The app's four Signature players, bending into each other. The shapes (cover outline,
 * progress line, buttons, corner notches) are measured from the real app and the text and icons
 * are captured from it, both by `npm run players`; everything between two players is drawn here.
 */

export const PLAYERS = ["signature", "scurve", "orbit", "wave"] as const;
export type PlayerId = (typeof PLAYERS)[number];

type Box = [number, number, number, number];
interface Shape {
  title: string;
  /** Seconds into the song when the player was captured. */
  time: number;
  /** Outline points of the cover and points along the progress line: x, y, x, y… */
  cover: number[];
  rail: number[];
  art: Box;
  panel: Box;
  island: Box | null;
  notch: Box;
  notchRight: Box;
  dock: Box | null;
  play: Box;
  prev: Box;
  next: Box;
  icons: { play: Box; prev: Box; next: Box };
  playColor: string;
  lineColor: string;
  lineWidth: number;
  railWidth: number;
  knob: Box;
  knobColor: string;
  times: { text: string; at: Box }[];
}

const SHAPES = data as unknown as Record<PlayerId, Shape>;
/** Each player's song, in seconds. */
const DURATION: Record<PlayerId, number> = { signature: 214, scurve: 198, orbit: 241, wave: 187 };

const W = 1470;
const H = 923;
const COVER_POINTS = SHAPES.signature.cover.length / 2;
const RAIL_POINTS = SHAPES.signature.rail.length / 2;

/** Seconds a player rests before the next one, and seconds it takes to bend into it. */
const REST = 5;
const BEND = 1.5;
/** The first bend comes soon after the stage scrolls into view. */
const FIRST_REST = 1.8;
/** How much later the bottom of the window moves than the top, in seconds. */
const LAG = 0.16;

/* A player as one flat list of numbers, so any two can be blended. */
const RAIL = COVER_POINTS * 2;
const ART = RAIL + RAIL_POINTS * 2;
const PANEL = ART + 4;
const NOTCH = PANEL + 4;
const DOCK = NOTCH + 4;
const PLAY = DOCK + 4;
const PREV = PLAY + 4;
const NEXT = PREV + 4;
const REST_OF_IT = NEXT + 4;
const ISLAND = REST_OF_IT;
const PLAY_ICON = REST_OF_IT + 1;
const STEP_ICON = REST_OF_IT + 2;
const LINE = REST_OF_IT + 3;
const TRACK = REST_OF_IT + 4;
const KNOB = REST_OF_IT + 5;
const PLAY_RING = REST_OF_IT + 6;
const STEP_RING = REST_OF_IT + 7;
const STEP_FILL = REST_OF_IT + 8;
const LINE_COLOR = REST_OF_IT + 9;
const PLAY_COLOR = REST_OF_IT + 12;
const KNOB_COLOR = REST_OF_IT + 15;
const CAMERA = REST_OF_IT + 18;

/** A colour as hue, saturation and lightness, so cyan turns to red through violet, not grey. */
function hsl(color: string): [number, number, number] {
  const [r, g, b] = color.match(/[\d.]+/g)!.slice(0, 3).map((n) => Number(n) / 255);
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const d = max - min;
  const l = (max + min) / 2;
  if (!d) return [0, 0, l * 100];
  const hue = max === r ? ((g - b) / d + 6) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return [hue * 60, (d / (1 - Math.abs(2 * l - 1))) * 100, l * 100];
}

function numbers(id: PlayerId, narrow: boolean): Float64Array {
  const p = SHAPES[id];
  return Float64Array.from([
    ...p.cover,
    ...p.rail,
    ...p.art,
    ...p.panel,
    ...p.notchRight,
    ...(p.dock ?? [W - 9, H - 9, 0, 0]),
    ...p.play,
    ...p.prev,
    ...p.next,
    p.island ? p.island[1] : H + 20,
    p.icons.play[2],
    p.icons.prev[2],
    p.lineWidth,
    p.railWidth,
    p.knob[2] / 2,
    id === "wave" ? 9 : 0,
    id === "wave" ? 8 : 0,
    id === "scurve" ? 0 : 1,
    ...hsl(p.lineColor),
    ...hsl(p.playColor),
    ...hsl(p.knobColor),
    // A phone sees a square of the window: the part with the cover and the controls.
    ...(narrow ? [id === "wave" ? W - H : 0, 0, H, H] : [0, 0, W, H]),
  ]);
}

/** A soft spring from 0 to 1 that starts gently and goes a touch too far. `t` in seconds. */
function spring(t: number): number {
  if (t <= 0) return 0;
  return 1 - Math.exp(-5.6 * t) * (Math.cos(4.5 * t) + 1.244 * Math.sin(4.5 * t));
}

const smooth = (from: number, to: number, t: number) => {
  const x = Math.min(1, Math.max(0, (t - from) / (to - from)));
  return x * x * (3 - 2 * x);
};
const r1 = (n: number) => Math.round(n * 10) / 10;
const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(Math.floor(seconds % 60)).padStart(2, "0")}`;

/**
 * A black block in a corner of the card: its inner corner is round, and both ends curve back
 * into the card's edges. `sx` and `sy` point from the corner into the card.
 */
function cornerNotch(x: number, y: number, w: number, h: number, sx: 1 | -1, sy: 1 | -1, fillet: number): string {
  const f = r1(Math.max(0, Math.min(fillet, w / 2, h / 2)));
  const X = (n: number) => r1(x + sx * n);
  const Y = (n: number) => r1(y + sy * n);
  const out = sx * sy > 0 ? 0 : 1;
  return (
    `M${X(w + f)} ${Y(-9)}V${Y(0)}A${f} ${f} 0 0 ${out} ${X(w)} ${Y(f)}V${Y(h - f)}` +
    `A${f} ${f} 0 0 ${1 - out} ${X(w - f)} ${Y(h)}H${X(f)}A${f} ${f} 0 0 ${out} ${X(0)} ${Y(h + f)}H${X(-9)}V${Y(-9)}Z`
  );
}

/** Draws the players into the svg and moves them. React only sets the scene. */
class Stage {
  private readonly parts = new Map<string, SVGElement>();
  private now: Float64Array;
  private from: Float64Array;
  private to: Float64Array;
  private shown: Record<PlayerId, number> = { signature: 0, scurve: 0, orbit: 0, wave: 0 };
  private shownFrom = { ...this.shown };
  private bend = BEND;
  private rested = REST - FIRST_REST;
  private progress: number;
  private progressFrom: number;
  private frame = 0;
  private last = 0;
  playing = true;
  auto = false;
  /** Whether enough of it is on screen to go on to the next player. */
  watched = false;
  onAuto: () => void = () => {};

  constructor(
    private readonly svg: SVGSVGElement,
    private player: PlayerId,
    private narrow: boolean,
  ) {
    svg.querySelectorAll<SVGElement>("[data-p]").forEach((el) => this.parts.set(el.dataset.p!, el));
    this.to = numbers(player, narrow);
    this.now = this.to.slice();
    this.from = this.to.slice();
    this.shown[player] = 1;
    this.progress = this.progressFrom = SHAPES[player].time / DURATION[player];
    this.paint(true);
  }

  go(player: PlayerId, still: boolean) {
    if (player === this.player) return;
    this.player = player;
    this.to = numbers(player, this.narrow);
    this.from = this.now.slice();
    this.shownFrom = { ...this.shown };
    this.progressFrom = this.progress;
    this.bend = 0;
    this.rested = 0;
    if (still) this.finish();
  }

  setNarrow(narrow: boolean) {
    if (narrow === this.narrow) return;
    this.narrow = narrow;
    this.to = numbers(this.player, narrow);
    this.finish();
  }

  start() {
    if (this.frame) return;
    this.last = performance.now();
    this.frame = requestAnimationFrame(this.tick);
  }

  stop() {
    cancelAnimationFrame(this.frame);
    this.frame = 0;
  }

  /** Moves the song to the point of the line nearest the pointer. */
  seek(clientX: number, clientY: number) {
    if (this.bend < BEND) return;
    const p = new DOMPoint(clientX, clientY).matrixTransform(this.svg.getScreenCTM()!.inverse());
    let best = Infinity;
    for (let i = 0; i < RAIL_POINTS - 1; i++) {
      const [ax, ay, bx, by] = this.now.subarray(RAIL + i * 2, RAIL + i * 2 + 4);
      const length = (bx - ax) ** 2 + (by - ay) ** 2 || 1;
      const t = Math.min(1, Math.max(0, ((p.x - ax) * (bx - ax) + (p.y - ay) * (by - ay)) / length));
      const far = Math.hypot(ax + (bx - ax) * t - p.x, ay + (by - ay) * t - p.y);
      if (far < best) {
        best = far;
        this.progress = Math.min(0.995, (i + t) / (RAIL_POINTS - 1));
      }
    }
    this.paint(false);
  }

  private finish() {
    this.bend = BEND;
    this.now = this.to.slice();
    for (const id of PLAYERS) this.shown[id] = id === this.player ? 1 : 0;
    this.progress = SHAPES[this.player].time / DURATION[this.player];
    this.paint(true);
  }

  private readonly tick = (time: number) => {
    const dt = Math.min(0.05, (time - this.last) / 1000);
    this.last = time;
    if (this.bend < BEND) {
      this.bend += dt;
      if (this.bend >= BEND) this.finish();
      else this.blend();
    } else if (this.playing) {
      this.progress = Math.min(0.995, this.progress + dt / DURATION[this.player]);
      this.paint(false);
      if (this.auto && this.watched) this.rested += dt;
      if (this.rested > REST) {
        this.rested = 0;
        this.onAuto();
      }
    }
    this.frame = requestAnimationFrame(this.tick);
  };

  /** Everything between two players: the top leads, the bottom follows. */
  private blend() {
    const { now, from, to, bend } = this;
    const pull = (i: number, count: number, y: number) => {
      const s = spring(bend - (LAG * y) / H);
      for (let k = i; k < i + count; k++) now[k] = from[k] + (to[k] - from[k]) * s;
    };
    for (let i = 0; i < ART; i += 2) pull(i, 2, (from[i + 1] + to[i + 1]) / 2);
    for (let i = ART; i < REST_OF_IT; i += 4) pull(i, 4, (from[i + 1] + to[i + 1]) / 2);
    pull(REST_OF_IT, now.length - REST_OF_IT, H / 2);
    // Colours never go too far.
    const mix = smooth(0.1, 0.8, bend);
    for (let k = LINE_COLOR; k < CAMERA; k++) {
      const hue = (k - LINE_COLOR) % 3 === 0;
      const way = to[k] - from[k];
      now[k] = from[k] + (hue ? ((way + 540) % 360) - 180 : way) * mix;
    }

    const target = SHAPES[this.player].time / DURATION[this.player];
    this.progress = this.progressFrom + (target - this.progressFrom) * smooth(0, 1, bend);
    for (const id of PLAYERS) {
      const start = this.shownFrom[id];
      this.shown[id] = id === this.player ? start + (1 - start) * smooth(0.75, 1.2, bend) : start * (1 - smooth(0, 0.22, bend));
    }
    this.paint(true);
  }

  private set(part: string, attributes: Record<string, string | number>) {
    const el = this.parts.get(part);
    if (el) for (const name in attributes) el.setAttribute(name, String(attributes[name]));
  }

  private line(at: number, count: number): string {
    let d = "M";
    for (let i = 0; i < count; i++) d += `${i ? "L" : ""}${r1(this.now[at + i * 2])} ${r1(this.now[at + i * 2 + 1])}`;
    return d;
  }

  private button(part: string, at: number, icon: number, ring: number) {
    const [x, y, w, h] = this.now.subarray(at, at + 4);
    this.set(`${part}-ring`, {
      x: r1(x - ring),
      y: r1(y - ring),
      width: r1(w + ring * 2),
      height: r1(h + ring * 2),
      rx: r1(h / 2 + ring),
      opacity: r1(Math.min(1, Math.max(0, ring / 4)) * 100) / 100,
    });
    this.set(part, { x: r1(x), y: r1(y), width: r1(w), height: r1(h), rx: r1(h / 2) });
    const size = this.now[icon];
    this.set(`${part}-icon`, { transform: `translate(${r1(x + w / 2 - size / 2)} ${r1(y + h / 2 - size / 2)}) scale(${r1((size / 24) * 100) / 100})` });
  }

  private paint(moved: boolean) {
    const v = this.now;
    const at = Math.min(RAIL_POINTS - 1.001, this.progress * (RAIL_POINTS - 1));
    const i = Math.floor(at);
    const k = RAIL + i * 2;
    const x = v[k] + (v[k + 2] - v[k]) * (at - i);
    const y = v[k + 1] + (v[k + 3] - v[k + 1]) * (at - i);
    this.set("fill", { d: `${this.line(RAIL, i + 1)}L${r1(x)} ${r1(y)}` });
    this.set("knob", { cx: Math.round(x * 100) / 100, cy: Math.round(y * 100) / 100 });
    const length = DURATION[this.player];
    SHAPES[this.player].times.forEach(({ text }, n) => {
      const el = this.parts.get(`time-${this.player}-${n}`);
      const words = text.includes("/") ? `${clock(this.progress * length)} / ${clock(length)}` : n === 0 ? clock(this.progress * length) : clock(length);
      if (el && el.textContent !== words) el.textContent = words;
    });
    if (!moved) return;

    const box = (n: number) => ({ x: r1(v[n]), y: r1(v[n + 1]), width: r1(Math.max(0, v[n + 2])), height: r1(Math.max(0, v[n + 3])) });
    const color = (n: number) => `hsl(${r1((v[n] + 360) % 360)} ${r1(v[n + 1])}% ${r1(v[n + 2])}%)`;
    this.svg.setAttribute("viewBox", `${r1(v[CAMERA])} ${r1(v[CAMERA + 1])} ${r1(v[CAMERA + 2])} ${r1(v[CAMERA + 3])}`);
    this.set("panel", box(PANEL));
    this.set("cover", { d: `${this.line(0, COVER_POINTS)}Z` });
    this.set("island", { y: r1(v[ISLAND]) });
    this.set("notch", { d: cornerNotch(v[NOTCH] + v[NOTCH + 2], v[NOTCH + 1], v[NOTCH + 2], v[NOTCH + 3], -1, 1, 18) });
    this.set("dock", { d: cornerNotch(v[DOCK] + v[DOCK + 2], v[DOCK + 1] + v[DOCK + 3], v[DOCK + 2], v[DOCK + 3], -1, -1, 22) });
    const rail = this.line(RAIL, RAIL_POINTS);
    this.set("rail", { d: rail, "stroke-width": r1(v[TRACK]) });
    this.set("hit", { d: rail });
    this.set("fill", { stroke: color(LINE_COLOR), "stroke-width": r1(v[LINE]) });
    // The ring's stroke covers the outer half of its own width.
    this.set("knob", { fill: color(KNOB_COLOR), r: r1(v[KNOB] + 2) });
    this.button("play", PLAY, PLAY_ICON, v[PLAY_RING]);
    this.button("prev", PREV, STEP_ICON, v[STEP_RING]);
    this.button("next", NEXT, STEP_ICON, v[STEP_RING]);
    this.set("play", { fill: color(PLAY_COLOR) });
    for (const step of ["prev", "next"]) this.set(step, { "fill-opacity": Math.min(1, Math.max(0, v[STEP_FILL])) });
    const late = this.bend < BEND ? smooth(0.12, 0.6, this.bend) : 1;
    for (const id of PLAYERS) {
      // The new cover fades in over the old one, which stays until it is covered.
      const old = this.shownFrom[id];
      const art = id === this.player ? old + (1 - old) * late : late < 1 ? old : 0;
      this.set(`art-${id}`, { ...box(ART), opacity: r1(art * 100) / 100 });
      this.set(`shade-${id}`, { ...box(ART), opacity: Math.round(this.shown[id] * 100) / 100 });
      this.set(`text-${id}`, { opacity: Math.round(this.shown[id] * 100) / 100, transform: `translate(0 ${r1((1 - this.shown[id]) * 14)})` });
    }
  }
}

const PANEL_COLOR = "#18181a";
/** The ring that keeps the line clear of a button or the dot. */
const RING_COLOR = "#151517";
/** The dark wash under the title, from the app: how dark at which height (0 is the bottom). */
const SHADES: Partial<Record<PlayerId, [number, number][]>> = {
  scurve: [[0, 0.92], [0.38, 0.25], [0.62, 0]],
  wave: [[0.1, 0.88], [0.42, 0.2], [0.62, 0]],
};

export function PlayerStage({
  player,
  name,
  auto,
  onAuto,
  onStep,
}: {
  player: PlayerId;
  /** The player's name, for its description. */
  name: string;
  /** Whether it goes on to the next player by itself. */
  auto: boolean;
  onAuto: () => void;
  onStep: (by: 1 | -1) => void;
}) {
  const svg = useRef<SVGSVGElement>(null);
  const stage = useRef<Stage | null>(null);
  const reduce = useReducedMotion();
  const [near, setNear] = useState(false);
  const [playing, setPlaying] = useState(true);
  const first = useRef(player);

  useEffect(() => {
    const el = svg.current;
    if (!el) return;
    const phone = window.matchMedia("(max-width: 640px)");
    const s = new Stage(el, first.current, phone.matches);
    stage.current = s;
    const onPhone = () => s.setNarrow(phone.matches);
    phone.addEventListener("change", onPhone);
    // The pictures load a little before the stage scrolls in; it only moves while on screen.
    const load = new IntersectionObserver(([e]) => e.isIntersecting && setNear(true), { rootMargin: "900px 0px" });
    load.observe(el);
    return () => {
      phone.removeEventListener("change", onPhone);
      load.disconnect();
      s.stop();
      stage.current = null;
    };
  }, []);

  useEffect(() => {
    const el = svg.current;
    if (!el || reduce) return;
    const watch = new IntersectionObserver(
      (entries) => {
        const e = entries[entries.length - 1];
        const s = stage.current;
        if (!s) return;
        s.watched = e.intersectionRatio >= 0.35;
        if (e.isIntersecting) s.start();
        else s.stop();
      },
      { threshold: [0, 0.35] },
    );
    watch.observe(el);
    return () => {
      watch.disconnect();
      stage.current?.stop();
    };
  }, [reduce]);

  useEffect(() => {
    first.current = player;
    stage.current?.go(player, Boolean(reduce));
  }, [player, reduce]);

  useEffect(() => {
    const s = stage.current;
    if (!s) return;
    s.auto = auto && !reduce;
    s.onAuto = onAuto;
    s.playing = playing;
  });

  const drag = (e: PointerEvent<SVGPathElement>) => {
    if (e.type === "pointerdown") e.currentTarget.setPointerCapture(e.pointerId);
    if (e.currentTarget.hasPointerCapture(e.pointerId)) stage.current?.seek(e.clientX, e.clientY);
  };

  return (
    <svg
      ref={svg}
      className="ps"
      viewBox={`0 0 ${W} ${H}`}
      preserveAspectRatio="xMidYMid slice"
      role="img"
      aria-label={`dot(.)music's ${name} player with a made-up demo song, ${SHAPES[player].title}`}
    >
      <defs>
        <clipPath id="ps-cover">
          <path data-p="cover" />
        </clipPath>
        {PLAYERS.map((id) =>
          SHADES[id] ? (
            <linearGradient key={id} id={`ps-shade-${id}`} x1="0" y1="1" x2="0" y2="0">
              {SHADES[id].map(([at, dark]) => (
                <stop key={at} offset={at} stopColor="#151517" stopOpacity={dark} />
              ))}
            </linearGradient>
          ) : null,
        )}
      </defs>
      <rect width={W} height={H} fill="#000" />
      <rect data-p="panel" rx="34" fill={PANEL_COLOR} />
      <g clipPath="url(#ps-cover)">
        {PLAYERS.map((id) => (
          <image key={id} data-p={`art-${id}`} href={near ? `/players/${id}-cover.webp` : undefined} preserveAspectRatio="xMidYMid slice" opacity="0" />
        ))}
        {PLAYERS.map((id) => (SHADES[id] ? <rect key={id} data-p={`shade-${id}`} fill={`url(#ps-shade-${id})`} opacity="0" /> : null))}
      </g>
      <rect data-p="island" x={SHAPES.signature.island![0]} y={H + 20} width={SHAPES.signature.island![2]} height="160" rx="24" />
      <path d={cornerNotch(9, 9, SHAPES.signature.notch[2], SHAPES.signature.notch[3], 1, 1, 18)} />
      <path data-p="notch" />
      <path data-p="dock" />

      <g fill="none" strokeLinecap="round" strokeLinejoin="round">
        <path data-p="rail" stroke="rgb(237 234 226 / 0.14)" />
        <path data-p="fill" />
        <path
          data-p="hit"
          className="ps-line"
          stroke="transparent"
          strokeWidth="46"
          onPointerDown={drag}
          onPointerMove={drag}
        />
      </g>
      <circle data-p="knob" className="ps-knob" r="9" stroke={RING_COLOR} strokeWidth="4" />

      {PLAYERS.map((id) => (
        <g key={id} data-p={`text-${id}`} opacity="0" className="ps-text">
          <image href={near ? `/players/${id}.webp` : undefined} width={W} height={H} />
          {SHAPES[id].times.map(({ text, at }, n) => (
            <text key={n} data-p={`time-${id}-${n}`} x={at[0]} y={at[1] + at[3] / 2} dominantBaseline="central" fontSize={id === "signature" ? 11 : 12}>
              {text}
            </text>
          ))}
        </g>
      ))}

      {(["prev", "next"] as const).map((step) => (
        <g key={step} className="ps-button" onClick={() => onStep(step === "next" ? 1 : -1)}>
          <rect data-p={`${step}-ring`} fill={RING_COLOR} />
          <rect data-p={step} fill="#212124" />
          <g data-p={`${step}-icon`} fill="#edeae2" stroke="#edeae2" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            {step === "next" ? (
              <path d="M21 4v16M6.029 4.285A2 2 0 0 0 3 6v12a2 2 0 0 0 3.029 1.715l9.997-5.998a2 2 0 0 0 .003-3.432z" />
            ) : (
              <path d="M3 20V4M17.971 4.285A2 2 0 0 1 21 6v12a2 2 0 0 1-3.029 1.715l-9.997-5.998a2 2 0 0 1-.003-3.432z" />
            )}
          </g>
        </g>
      ))}
      <g className="ps-button" onClick={() => setPlaying((p) => !p)}>
        <rect data-p="play-ring" fill={RING_COLOR} />
        <rect data-p="play" />
        <g data-p="play-icon" fill="#121212">
          {playing ? (
            <path d="M6 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM15 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z" />
          ) : (
            <path d="M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z" />
          )}
        </g>
      </g>
    </svg>
  );
}
