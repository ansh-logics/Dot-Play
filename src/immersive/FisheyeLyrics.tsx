import { createElement, useCallback, useEffect, useMemo, useRef, useState, type CSSProperties, type JSX } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import type { LucideIcon } from "lucide-react";
import { activeWordIndex, wordProgress, type KineticWord } from "../lib/kineticWords";
import { LENS, lensLines, lensStrength, lineIndexAt, type LensLine } from "../lib/fisheye";
import { isIndic, type MoodPreset } from "../lib/songMood";
import { iconFor } from "../lib/lyricIcons";
import { useFrameLoop } from "../components/now-playing/useLyricClock";
import "./FisheyeLyrics.css";

// "Lens" lyrics: a centred stack of up to three words from the current line,
// the sung word on an accent box, small accent icons beside some words, and
// the whole stack gently bulged by a fisheye lens.
// The stack is drawn into a Canvas2D atlas once per word; each frame only
// moves uniforms (lens strength, word fill, entrance scale, stack position)
// into one WebGL fragment shader.

export interface FisheyeLyricsProps {
  words: KineticWord[];
  now: () => number;
  isPlaying: boolean;
  reduceMotion: boolean;
  preset: MoodPreset;
  accent: string;
  amount: number;
}

const GROUP = 3; // words per stack
const FONT_VH = 0.16; // base font size, x height
const FONT_VW = 0.13; // ...but no more than this x width (portrait)
const FIT_W = 0.8; // each row fits this share of the width, icon included
const TIER_FILLER = 0.62;
const TIER_LONG = 1.25;
const LONG_LETTERS = 6;
const PAD_X = 0.28; // highlight box padding, x font size
const PAD_Y = 0.12;
const BOX_RADIUS = 0.08;
const ROW_GAP = 0.12; // space between rows, x font size
const ICON_SIZE = 0.7; // x font size
const ICON_GAP = 0.25; // x font size
const ICON_STROKE = 2.5;
const ICON_CACHE_MAX = 200;
const LENS_RADIUS = 0.48; // x min(w, h)
const LAND_BOOST = 0.04; // extra lens strength while a word lands
const LAND_S = 0.15;
const POP_FROM = 1.35; // entrance scale of a new word
const POP_S = 0.16;
const GAP_S = 2.5; // a pause this long after a line dims the stack
const GAP_FADE_S = 0.4;
const TOP_RATE = 14; // stack re-centring speed, 1/s
const NEAR_BLACK = "#0b0b0d";
const ATLAS_BUDGET = 6e6; // max atlas texels (~24 MB)
const MAX_DPR = 1.5;
const PAUSED_POLL_MS = 200;

const FILLERS = new Set(
  (
    "the a an and or but i to of in on at it is my me you we so oh " +
    "i'm im it's its as by be do up no if am are was your our he she his her they them " +
    "yeah ooh ah uh na la"
  ).split(" "),
);

const VERT = `
attribute vec2 aPos;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
`;

const FRAG = `
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

uniform sampler2D uTex;
uniform vec2 uRes;       // view size, CSS px
uniform vec2 uScale;     // device px per CSS px
uniform vec2 uCenter;    // lens centre, CSS px from the top left
uniform float uRadius;
uniform float uStrength; // s: centre magnification is 1 / (1 - s)
uniform float uSoft;     // soft rim width, CSS px
uniform float uBarrel;
uniform float uFringe;   // max colour split, CSS px
uniform float uVignette;
uniform float uTop;      // screen y of the stack's top, CSS px
uniform vec2 uAtlas;     // atlas size, CSS px
uniform vec2 uAct;       // active row in the atlas: y0, height (0 = none)
uniform vec2 uSpan;      // active word's text: x0, x1
uniform float uLitY;     // atlas y of the lit copy of the active row
uniform float uFill;     // 0..1 sung part of the active word
uniform float uPop;      // entrance scale of the active row
uniform float uAlpha;    // whole-stack opacity

vec4 atlasAt(vec2 a) {
  if (a.x < 0.0 || a.x >= uAtlas.x || a.y < 0.0 || a.y >= uAtlas.y) return vec4(0.0);
  return texture2D(uTex, a / uAtlas);
}

// The stack at an unbent point: rows above the active one as drawn, then the
// active (bottom) row scaled around its centre, switching to its lit copy
// left of the fill edge.
vec4 textAt(vec2 q) {
  vec2 a = vec2(q.x, q.y - uTop);
  vec4 c = vec4(0.0);
  if (a.y >= 0.0 && a.y < uAct.x) c = atlasAt(a);
  vec2 ctr = vec2(uRes.x * 0.5, uAct.x + uAct.y * 0.5);
  vec2 b = ctr + (a - ctr) / uPop;
  if (b.y >= uAct.x && b.y < uAct.x + uAct.y) {
    vec4 d = atlasAt(b);
    if (b.x >= uSpan.x && b.x <= uSpan.y) {
      float edge = mix(uSpan.x, uSpan.y, uFill);
      float m = clamp(edge - b.x + 0.5, 0.0, 1.0);
      d = mix(d, atlasAt(vec2(b.x, uLitY + b.y - uAct.x)), m);
    }
    c = d + c * (1.0 - d.a);
  }
  return c * uAlpha;
}

void main() {
  vec2 p = vec2(gl_FragCoord.x / uScale.x, uRes.y - gl_FragCoord.y / uScale.y);
  vec2 dv = p - uCenter;
  float r = length(dv);

  // Inverse lens: inside the radius, sample closer to the centre (magnify),
  // easing back to 1:1 across the soft rim.
  float k = 1.0 - uStrength * (1.0 - min(r * r / (uRadius * uRadius), 1.0));
  k = mix(k, 1.0, smoothstep(uRadius - uSoft, uRadius, r));
  // Mild barrel over the whole frame.
  float hd = length(uRes) * 0.5;
  k *= 1.0 + uBarrel * (r * r) / (hd * hd);
  vec2 src = uCenter + dv * k;

  // Chromatic fringe near the rim: red and blue sampled at slightly
  // different radii.
  vec2 dir = r > 0.0 ? dv / r : vec2(0.0);
  float rr = r / uRadius;
  float fr = uFringe * smoothstep(0.55, 1.0, rr) * (1.0 - smoothstep(1.0, 1.3, rr));
  vec4 cr = textAt(src + dir * fr);
  vec4 cg = textAt(src);
  vec4 cb = textAt(src - dir * fr);
  vec4 col = vec4(cr.r, cg.g, cb.b, max(max(cr.a, cg.a), cb.a));

  // Vignette: black laid over everything, stronger towards the corners.
  vec2 n = (p / uRes - 0.5) * 2.0;
  float v = uVignette * smoothstep(0.6, 1.5, length(n));
  gl_FragColor = vec4(col.rgb * (1.0 - v), v + col.a * (1.0 - v));
}
`;

const UNIFORMS = [
  "uTex",
  "uRes",
  "uScale",
  "uCenter",
  "uRadius",
  "uStrength",
  "uSoft",
  "uBarrel",
  "uFringe",
  "uVignette",
  "uTop",
  "uAtlas",
  "uAct",
  "uSpan",
  "uLitY",
  "uFill",
  "uPop",
  "uAlpha",
] as const;
type UniformName = (typeof UNIFORMS)[number];

interface GlState {
  gl: WebGLRenderingContext;
  program: WebGLProgram;
  shaders: WebGLShader[];
  buffer: WebGLBuffer;
  texture: WebGLTexture;
  u: Record<UniformName, WebGLUniformLocation | null>;
  maxTex: number;
}

interface Size {
  w: number; // CSS px
  h: number;
  dpr: number;
}

/** One word of the stack, measured in CSS px. */
interface Row {
  idx: number; // word index
  text: string; // as shown (maybe uppercased)
  indic: boolean;
  size: number; // font size
  y0: number; // top of the row, from the stack top
  h: number;
  textW: number;
  asc: number; // glyph extent above / below the baseline
  desc: number;
  contentW: number; // box + icon
  Icon: LucideIcon | null;
  active: boolean;
}

interface Plan {
  rows: Row[];
  stackH: number;
  litY: number; // atlas y of the lit copy of the active row
  height: number; // atlas height, CSS px
}

interface AtlasLayout {
  group: number; // first word of the group
  active: number; // word index of the active (bottom) row
  stackH: number;
  width: number; // atlas size, CSS px
  height: number;
  act: [number, number]; // active row y0, height
  span: [number, number]; // active word's text x0, x1
  litY: number;
  solid: boolean; // reduced transparency
}

interface Group {
  from: number;
  to: number;
  line: LensLine;
}

function compile(gl: WebGLRenderingContext, type: number, src: string): WebGLShader | null {
  const sh = gl.createShader(type);
  if (!sh) return null;
  gl.shaderSource(sh, src);
  gl.compileShader(sh);
  if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
    gl.deleteShader(sh);
    return null;
  }
  return sh;
}

function initGl(gl: WebGLRenderingContext): GlState | null {
  const vs = compile(gl, gl.VERTEX_SHADER, VERT);
  const fs = compile(gl, gl.FRAGMENT_SHADER, FRAG);
  const program = gl.createProgram();
  const buffer = gl.createBuffer();
  const texture = gl.createTexture();
  const fail = () => {
    gl.deleteShader(vs);
    gl.deleteShader(fs);
    gl.deleteProgram(program);
    gl.deleteBuffer(buffer);
    gl.deleteTexture(texture);
    return null;
  };
  if (!vs || !fs || !program || !buffer || !texture) return fail();

  gl.attachShader(program, vs);
  gl.attachShader(program, fs);
  gl.bindAttribLocation(program, 0, "aPos");
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return fail();
  gl.useProgram(program);

  // One triangle that covers the whole view.
  gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0);
  gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);

  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, texture);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  // An empty texture samples as opaque black, so start with one clear pixel.
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(4));
  gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
  gl.disable(gl.BLEND);
  gl.clearColor(0, 0, 0, 0);

  const u = {} as Record<UniformName, WebGLUniformLocation | null>;
  for (const name of UNIFORMS) u[name] = gl.getUniformLocation(program, name);
  gl.uniform1i(u.uTex, 0);

  const maxTex = Number(gl.getParameter(gl.MAX_TEXTURE_SIZE)) || 2048;
  return { gl, program, shaders: [vs, fs], buffer, texture, u, maxTex };
}

function destroyGl(g: GlState) {
  const { gl } = g;
  gl.deleteTexture(g.texture);
  gl.deleteBuffer(g.buffer);
  for (const sh of g.shaders) {
    gl.detachShader(g.program, sh);
    gl.deleteShader(sh);
  }
  gl.deleteProgram(g.program);
}

const clamp01 = (v: number) => Math.min(1, Math.max(0, v));
const smooth = (v: number) => {
  const x = clamp01(v);
  return x * x * (3 - 2 * x);
};
const easeOut = (v: number) => 1 - (1 - clamp01(v)) ** 3;

/** Base font size in CSS px, from both view dimensions so portrait still fits. */
const baseFontFor = (w: number, h: number) => Math.max(12, Math.min(h * FONT_VH, w * FONT_VW));

/** Size multiplier: small filler words, bigger long words. */
function tierOf(text: string): number {
  const key = text.toLowerCase().replace(/[^\p{L}']/gu, "");
  const letters = (text.match(/\p{L}/gu) ?? []).length;
  if (letters <= 2 || FILLERS.has(key)) return TIER_FILLER;
  if (letters >= LONG_LETTERS) return TIER_LONG;
  return 1;
}

/** The up-to-three-word group of the current line holding word `idx`. */
function groupAt(lines: LensLine[], idx: number): Group | null {
  const li = lineIndexAt(lines, idx);
  if (li < 0) return null;
  const line = lines[li];
  const from = line.from + Math.floor((idx - line.from) / GROUP) * GROUP;
  return { from, to: Math.min(from + GROUP - 1, line.to), line };
}

/** 0..1: how far into a long pause after a line's last word we are. */
function gapDim(words: KineticWord[], idx: number, t: number): number {
  if (idx < 0 || idx >= words.length) return 0;
  const w = words[idx];
  const next = words[idx + 1];
  if (!(w.last || !next)) return 0;
  const gap = next ? next.start - w.end : Infinity;
  if (!(gap > GAP_S)) return 0;
  return smooth((t - w.end) / GAP_FADE_S);
}

/**
 * Atlas pixels per CSS px: sharp at peak magnification within the memory budget,
 * and never below the device resolution unless the GPU's texture size forbids it.
 */
function atlasScale(w: number, height: number, dpr: number, maxTex: number): number {
  const peak = 1 / (1 - Math.min(0.45, LENS.STRENGTH + LENS.BREATH + LAND_BOOST));
  const texMax = Math.min((maxTex - 2) / w, (maxTex - 2) / height);
  const scale = Math.min(dpr * peak, texMax, Math.sqrt(ATLAS_BUDGET / (w * height)));
  return Math.max(Math.min(dpr, texMax), scale);
}

function shown(text: string, upper: boolean): string {
  return upper && !isIndic(text) ? text.toUpperCase() : text;
}

function trackingPx(tracking: string, size: number): number {
  const v = parseFloat(tracking);
  if (!Number.isFinite(v)) return 0;
  return tracking.trim().endsWith("em") ? v * size : v;
}

// Indic text is never letter-spaced: it breaks the headline bar and conjuncts.
function setFont(ctx: CanvasRenderingContext2D, p: MoodPreset, size: number, indic = false): number {
  ctx.font = `${p.italic ? "italic " : ""}${p.heavy} ${size.toFixed(1)}px ${p.font}`;
  const track = indic ? 0 : trackingPx(p.tracking, size);
  if ("letterSpacing" in ctx) {
    ctx.letterSpacing = `${track.toFixed(2)}px`;
    return track;
  }
  return 0;
}

function reducedTransparency(): boolean {
  try {
    return window.matchMedia("(prefers-reduced-transparency: reduce)").matches;
  } catch {
    return false;
  }
}

// ---- Icons: lucide SVG -> decoded image, rasterised once per name, colour and size.

interface IconEntry {
  img: HTMLImageElement | null; // null until loaded, or if it failed
  done: boolean;
  ready: Promise<void>;
}

const iconCache = new Map<string, IconEntry>();
const iconIds = new WeakMap<LucideIcon, string>();
let nextIconId = 0;

function iconName(Icon: LucideIcon): string {
  if (Icon.displayName) return Icon.displayName;
  let id = iconIds.get(Icon);
  if (!id) {
    id = `icon${nextIconId++}`;
    iconIds.set(Icon, id);
  }
  return id;
}

function iconEntry(Icon: LucideIcon, px: number, accent: string): IconEntry {
  const key = `${iconName(Icon)}|${accent}|${px}`;
  const hit = iconCache.get(key);
  if (hit) return hit;
  if (iconCache.size >= ICON_CACHE_MAX) iconCache.clear();
  const entry: IconEntry = { img: null, done: false, ready: Promise.resolve() };
  entry.ready = (async () => {
    try {
      const svg = renderToStaticMarkup(createElement(Icon, { size: px, color: accent, strokeWidth: ICON_STROKE }));
      const img = new Image(px, px);
      img.src = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
      await img.decode();
      entry.img = img;
    } catch {
      entry.img = null; // skip this icon
    }
    entry.done = true;
  })();
  iconCache.set(key, entry);
  return entry;
}

// ---- Atlas

/** Measures the stack: one row per shown word, sizes fitted to the width. */
function planStack(
  ctx: CanvasRenderingContext2D,
  words: KineticWord[],
  group: Group,
  active: number,
  preset: MoodPreset,
  size: Size,
): Plan {
  const base = baseFontFor(size.w, size.h);
  const fitW = size.w * FIT_W;
  const rows: Row[] = [];
  let y = 0;
  // A second pass shrinks every row if the stack is taller than the screen (tall Indic rows).
  let k = 1;
  for (let pass = 0; pass < 2; pass++) {
  rows.length = 0;
  y = 0;
  for (let i = group.from; i <= Math.min(active, group.to); i++) {
    const raw = words[i].text;
    const text = shown(raw, preset.upper);
    const indic = isIndic(raw);
    const Icon = iconFor(raw);
    const extra = (font: number) => 2 * PAD_X * font + (Icon ? (ICON_GAP + ICON_SIZE) * font : 0);

    let font = base * k * tierOf(raw);
    let track = setFont(ctx, preset, font, indic);
    let width = ctx.measureText(text).width - track + extra(font);
    if (width > fitW) {
      font = Math.max(10, (font * fitW) / width);
      track = setFont(ctx, preset, font, indic);
    }
    const m = ctx.measureText(text);
    const textW = Math.max(1, m.width - track);
    // At least cap height, so short lowercase words still get a full box.
    const cap = ctx.measureText("H").actualBoundingBoxAscent || font * 0.7;
    const asc = Math.max(m.actualBoundingBoxAscent || 0, cap);
    const desc = Math.max(m.actualBoundingBoxDescent || 0, 0);
    width = textW + extra(font);
    const h = asc + desc + 2 * PAD_Y * font + ROW_GAP * font;
    rows.push({ idx: i, text, indic, size: font, y0: y, h, textW, asc, desc, contentW: width, Icon, active: i === active });
    y += h;
  }
  if (y <= size.h * MAX_STACK_H) break;
  k *= (size.h * MAX_STACK_H) / y;
  }
  const last = rows[rows.length - 1];
  const litY = y + 2; // a small gap so filtering never bleeds between copies
  return { rows, stackH: y, litY, height: last ? litY + last.h + 2 : 1 };
}

/** The stack never takes more than this share of the screen height. */
const MAX_STACK_H = 0.88;

/** Pixel size each row's icon is rasterised at. */
const iconPx = (r: Row, scale: number) => Math.max(4, Math.round(r.size * ICON_SIZE * scale));

/**
 * Draws the planned stack into `canvas`: rows in stack order, the active row
 * with its text dimmed, then a lit copy of the active row below the stack.
 */
function paintAtlas(
  canvas: HTMLCanvasElement,
  plan: Plan,
  icons: Array<HTMLImageElement | null>,
  group: number,
  active: number,
  preset: MoodPreset,
  accent: string,
  size: Size,
  scale: number,
  solid: boolean,
): AtlasLayout | null {
  const ctx = canvas.getContext("2d");
  if (!ctx) return null;
  const pw = Math.max(1, Math.ceil(size.w * scale));
  const ph = Math.max(1, Math.ceil(plan.height * scale));
  if (canvas.width !== pw || canvas.height !== ph) {
    canvas.width = pw;
    canvas.height = ph;
  }
  const width = pw / scale;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.clearRect(0, 0, pw, ph);
  ctx.setTransform(scale, 0, 0, scale, 0, 0);
  ctx.textBaseline = "alphabetic";
  ctx.textAlign = "left";

  const unsung = solid ? 0.75 : 0.55;
  const cx = size.w / 2;
  let act: [number, number] = [0, 0];
  let span: [number, number] = [0, 0];

  const paintRow = (r: Row, y0: number, icon: HTMLImageElement | null, lit: boolean) => {
    setFont(ctx, preset, r.size, r.indic);
    const cy = y0 + r.h / 2;
    const padX = PAD_X * r.size;
    const padY = PAD_Y * r.size;
    const boxW = r.textW + 2 * padX;
    const xs = cx - r.contentW / 2;
    const tx = xs + padX;
    ctx.save();
    ctx.beginPath();
    ctx.rect(0, y0, width, r.h);
    ctx.clip();
    if (r.active) {
      const boxH = r.asc + r.desc + 2 * padY;
      ctx.fillStyle = "#ffffff";
      ctx.fillStyle = accent; // ignored if not a valid colour, leaving white
      ctx.beginPath();
      ctx.roundRect(xs, cy - boxH / 2, boxW, boxH, BOX_RADIUS * r.size);
      ctx.fill();
      ctx.fillStyle = NEAR_BLACK;
      ctx.globalAlpha = lit ? 1 : unsung;
    } else {
      ctx.fillStyle = "#ffffff";
      ctx.fillStyle = accent;
    }
    ctx.fillText(r.text, tx, cy + (r.asc - r.desc) / 2);
    ctx.globalAlpha = 1;
    if (icon) {
      const s = r.size * ICON_SIZE;
      ctx.drawImage(icon, xs + boxW + ICON_GAP * r.size, cy - s / 2, s, s);
    }
    ctx.restore();
    if (r.active && !lit) span = [tx, tx + r.textW];
  };

  plan.rows.forEach((r, k) => {
    paintRow(r, r.y0, icons[k] ?? null, false);
    if (r.active) {
      act = [r.y0, r.h];
      paintRow(r, plan.litY, icons[k] ?? null, true);
    }
  });

  return { group, active, stackH: plan.stackH, width, height: ph / scale, act, span, litY: plan.litY, solid };
}

interface Frame {
  top: number;
  s: number;
  fill: number;
  pop: number;
  alpha: number;
}

function render(g: GlState, canvas: HTMLCanvasElement, size: Size, layout: AtlasLayout | null, f: Frame) {
  const { gl, u } = g;
  gl.viewport(0, 0, canvas.width, canvas.height);
  const R = LENS_RADIUS * Math.min(size.w, size.h);
  gl.uniform2f(u.uRes, size.w, size.h);
  gl.uniform2f(u.uScale, canvas.width / size.w, canvas.height / size.h);
  gl.uniform2f(u.uCenter, size.w * 0.5, size.h * 0.5);
  gl.uniform1f(u.uRadius, R);
  gl.uniform1f(u.uStrength, f.s);
  gl.uniform1f(u.uSoft, LENS.SOFT * R);
  gl.uniform1f(u.uBarrel, LENS.BARREL);
  gl.uniform1f(u.uFringe, LENS.FRINGE_PX);
  gl.uniform1f(u.uVignette, LENS.VIGNETTE);
  gl.uniform1f(u.uTop, f.top);
  gl.uniform1f(u.uFill, f.fill);
  gl.uniform1f(u.uPop, f.pop);
  gl.uniform1f(u.uAlpha, f.alpha);
  if (layout) {
    gl.uniform2f(u.uAtlas, layout.width, layout.height);
    gl.uniform2f(u.uAct, layout.act[0], layout.act[1]);
    gl.uniform2f(u.uSpan, layout.span[0], layout.span[1]);
    gl.uniform1f(u.uLitY, layout.litY);
  } else {
    // No stack (before the first word, or fonts still loading): draw no text.
    gl.uniform2f(u.uAtlas, 1, 1);
    gl.uniform2f(u.uAct, 0, 0);
    gl.uniform2f(u.uSpan, 0, 0);
    gl.uniform1f(u.uLitY, 0);
  }
  gl.drawArrays(gl.TRIANGLES, 0, 3);
}

export function FisheyeLyrics({ words, now, isPlaying, reduceMotion, preset, accent, amount }: FisheyeLyricsProps): JSX.Element {
  const lines = useMemo(() => lensLines(words), [words]);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const glRef = useRef<GlState | null>(null);
  const atlasRef = useRef<HTMLCanvasElement | null>(null);
  const layoutRef = useRef<AtlasLayout | null>(null);
  const atlasKeyRef = useRef("");
  const seqRef = useRef(0); // newest atlas request; older async ones are dropped
  const sizeRef = useRef<Size>({ w: 0, h: 0, dpr: 1 });
  const fontsReadyRef = useRef(false);
  const topRef = useRef({ pos: NaN, group: -1 });
  const lastTsRef = useRef(0);
  const lastDrawRef = useRef<Frame>({ top: NaN, s: NaN, fill: NaN, pop: NaN, alpha: NaN });
  const dirtyRef = useRef(true);
  const playingRef = useRef(isPlaying);
  const activeRef = useRef(-1);
  const dimRef = useRef(false);
  const [active, setActive] = useState(-1);
  const [dim, setDim] = useState(false);
  const [noGl, setNoGl] = useState(false);

  const draw = useCallback(() => {
    const t = now();
    const idx = activeWordIndex(words, t);
    if (idx !== activeRef.current) {
      activeRef.current = idx;
      setActive(idx);
    }
    const gapAmt = gapDim(words, idx, t);
    if ((gapAmt > 0.5) !== dimRef.current) {
      dimRef.current = gapAmt > 0.5;
      setDim(dimRef.current);
    }
    const g = glRef.current;
    const canvas = canvasRef.current;
    const size = sizeRef.current;
    if (!g || !canvas || size.w <= 0 || size.h <= 0) return;

    // Re-draw the atlas only when the group or its shown words change.
    const group = idx >= 0 ? groupAt(lines, idx) : null;
    const key = `${group ? `${group.from}:${idx}` : "none"}|${size.w}x${size.h}@${size.dpr}`;
    if (fontsReadyRef.current && key !== atlasKeyRef.current) {
      atlasKeyRef.current = key;
      const seq = ++seqRef.current;
      if (!group) {
        layoutRef.current = null;
        dirtyRef.current = true;
      } else {
        const atlas = atlasRef.current ?? document.createElement("canvas");
        atlasRef.current = atlas;
        const ctx = atlas.getContext("2d");
        if (ctx) {
          const plan = planStack(ctx, words, group, idx, preset, size);
          const scale = atlasScale(size.w, plan.height, size.dpr, g.maxTex);
          const entries = plan.rows.map((r) => (r.Icon ? iconEntry(r.Icon, iconPx(r, scale), accent) : null));
          const finish = () => {
            if (seq !== seqRef.current || glRef.current !== g) return; // a newer request won
            const icons = entries.map((e) => e?.img ?? null);
            const layout = paintAtlas(atlas, plan, icons, group.from, idx, preset, accent, size, scale, reducedTransparency());
            if (!layout) return;
            const { gl } = g;
            gl.bindTexture(gl.TEXTURE_2D, g.texture);
            gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, atlas);
            layoutRef.current = layout;
            dirtyRef.current = true;
          };
          // Show the new word at once; icons still decoding are drawn in when they arrive.
          finish();
          if (!entries.every((e) => !e || e.done))
            void Promise.all(entries.map((e) => e?.ready)).then(() => {
              finish();
              drawRef.current();
            });
        }
      }
    }

    const layout = layoutRef.current;
    const ts = performance.now();
    const dt = Math.min(0.1, Math.max(0, (ts - lastTsRef.current) / 1000));
    lastTsRef.current = ts;

    // Keep the stack centred; glide up as words land, snap on a new group.
    const target = layout ? size.h * 0.5 - layout.stackH * 0.5 : size.h * 0.5;
    const tp = topRef.current;
    const group0 = layout ? layout.group : -1;
    if (!Number.isFinite(tp.pos) || tp.group !== group0 || reduceMotion || !playingRef.current) tp.pos = target;
    else tp.pos += (target - tp.pos) * (1 - Math.exp(-TOP_RATE * dt));
    if (Math.abs(target - tp.pos) < 0.05) tp.pos = target;
    tp.group = group0;

    // Entrance and fill follow the word the atlas holds, which can lag a frame behind idx.
    const sw: KineticWord | undefined = layout ? words[layout.active] : undefined;
    const since = sw ? t - sw.start : Infinity;
    const pop = reduceMotion ? 1 : 1 + (POP_FROM - 1) * (1 - easeOut(since / POP_S));
    const fill = sw ? wordProgress(sw, t) : 0;
    const landing = !reduceMotion && idx >= 0 ? 1 - smooth((t - words[idx].start) / LAND_S) : 0;
    const s = Math.min(0.5, lensStrength(words, idx, t, amount, reduceMotion) + LAND_BOOST * landing);
    const dimTo = layout?.solid ? 0.7 : 0.5;
    const alpha = 1 - (1 - dimTo) * gapAmt;

    const last = lastDrawRef.current;
    if (
      !dirtyRef.current &&
      Math.abs(tp.pos - last.top) < 0.05 &&
      Math.abs(s - last.s) < 1e-4 &&
      Math.abs(fill - last.fill) < 1e-3 &&
      Math.abs(pop - last.pop) < 1e-4 &&
      Math.abs(alpha - last.alpha) < 1e-3
    ) return;
    dirtyRef.current = false;
    const frame: Frame = { top: tp.pos, s, fill, pop, alpha };
    lastDrawRef.current = frame;
    render(g, canvas, size, layout, frame);
  }, [accent, amount, lines, now, preset, words, reduceMotion]);

  const drawRef = useRef(draw);
  useEffect(() => {
    drawRef.current = draw;
  }, [draw]);

  useEffect(() => {
    playingRef.current = isPlaying;
  }, [isPlaying]);

  // These run before the frame loop's first draw with new inputs.
  useEffect(() => {
    atlasKeyRef.current = "";
  }, [lines, preset, accent]);

  // A new song: drop the old stack, whose word indexes no longer apply.
  useEffect(() => {
    seqRef.current++;
    layoutRef.current = null;
    dirtyRef.current = true;
  }, [words]);

  useEffect(() => {
    topRef.current = { pos: NaN, group: -1 };
  }, [lines]);

  // WebGL setup, resize and context loss.
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const gl = canvas.getContext("webgl", { premultipliedAlpha: true, antialias: false, alpha: true });
    if (!gl) {
      setNoGl(true);
      return;
    }

    const start = () => {
      const g = initGl(gl);
      glRef.current = g;
      if (!g) {
        if (!gl.isContextLost()) setNoGl(true);
        return;
      }
      atlasKeyRef.current = "";
      layoutRef.current = null;
      dirtyRef.current = true;
      drawRef.current();
    };
    const onLost = (e: Event) => {
      e.preventDefault();
      glRef.current = null; // its objects died with the context
      seqRef.current++; // drop pending atlas work
    };
    const onRestored = () => start();
    canvas.addEventListener("webglcontextlost", onLost);
    canvas.addEventListener("webglcontextrestored", onRestored);

    const resize = () => {
      const dpr = Math.min(window.devicePixelRatio || 1, MAX_DPR);
      const w = canvas.clientWidth;
      const h = canvas.clientHeight;
      sizeRef.current = { w, h, dpr };
      canvas.width = Math.max(1, Math.round(w * dpr));
      canvas.height = Math.max(1, Math.round(h * dpr));
      dirtyRef.current = true;
      drawRef.current();
    };
    const ro = new ResizeObserver(resize);
    ro.observe(canvas);
    resize();
    start();

    return () => {
      ro.disconnect();
      canvas.removeEventListener("webglcontextlost", onLost);
      canvas.removeEventListener("webglcontextrestored", onRestored);
      seqRef.current++;
      const g = glRef.current;
      glRef.current = null;
      if (g && !gl.isContextLost()) destroyGl(g);
      // Free the context now rather than at GC (browsers cap live WebGL contexts), but only
      // once the canvas has really left the page: StrictMode and fast remounts reuse this
      // canvas, and a lost context can't be set up again.
      window.setTimeout(() => {
        if (!canvas.isConnected) gl.getExtension("WEBGL_lose_context")?.loseContext();
      }, 0);
      layoutRef.current = null;
      atlasKeyRef.current = "";
      if (atlasRef.current) {
        // free the atlas backing store
        atlasRef.current.width = 0;
        atlasRef.current.height = 0;
        atlasRef.current = null;
      }
    };
  }, []);

  // Wait for the mood's fonts before the first atlas, and redraw as more load.
  // Every family in the list, with the song's own characters, so the Indic
  // unicode-range subsets load too (canvas text does not reliably start them).
  useEffect(() => {
    let alive = true;
    fontsReadyRef.current = false;
    const fonts = document.fonts;
    const refresh = () => {
      if (!alive) return;
      fontsReadyRef.current = true;
      atlasKeyRef.current = "";
      drawRef.current();
    };
    const w = sizeRef.current.w || window.innerWidth;
    const h = sizeRef.current.h || window.innerHeight;
    const raw = words.map((x) => x.text).join("");
    const text = Array.from(new Set(preset.upper ? raw + raw.toUpperCase() : raw)).join("") || " ";
    const spec = `${preset.italic ? "italic " : ""}${preset.heavy} ${Math.round(baseFontFor(w, h))}px ${preset.font}`;
    fonts.load(spec, text).then(refresh, refresh);
    fonts.addEventListener("loadingdone", refresh);
    return () => {
      alive = false;
      fonts.removeEventListener("loadingdone", refresh);
    };
  }, [preset, words]);

  useFrameLoop(draw, isPlaying);

  // While paused, a slow poll picks up seeks; draw() skips the GL work when nothing moved.
  useEffect(() => {
    if (isPlaying) return;
    const id = window.setInterval(() => drawRef.current(), PAUSED_POLL_MS);
    return () => window.clearInterval(id);
  }, [isPlaying]);

  const group = active >= 0 ? groupAt(lines, active) : null;
  const stack: number[] = [];
  if (group) for (let i = group.from; i <= Math.min(active, group.to); i++) stack.push(i);

  return (
    <div className="kl-lens-root">
      <canvas ref={canvasRef} aria-hidden="true" />
      {noGl && group && (
        <div
          className={`kl-lens-fallback${dim ? " is-dim" : ""}`}
          aria-hidden="true"
          style={
            {
              fontFamily: preset.font,
              fontWeight: preset.heavy,
              fontStyle: preset.italic ? "italic" : "normal",
              letterSpacing: preset.tracking,
              "--kl-lens-accent": accent,
            } as CSSProperties
          }
        >
          {stack.map((i) => {
            const raw = words[i].text;
            const Icon = iconFor(raw);
            return (
              <div key={i} className="kl-lens-row" style={{ "--kl-lens-tier": tierOf(raw) } as CSSProperties}>
                <span className={`kl-lens-word${i === active ? " is-active" : ""}${isIndic(raw) ? " is-indic" : ""}`}>
                  {shown(raw, preset.upper)}
                </span>
                {Icon &&
                  createElement(Icon, {
                    className: "kl-lens-icon",
                    size: "0.7em",
                    color: accent,
                    strokeWidth: ICON_STROKE,
                    "aria-hidden": true,
                  })}
              </div>
            );
          })}
        </div>
      )}
      <span className="kl-sr" aria-live="off">
        {group ? group.line.text : ""}
      </span>
    </div>
  );
}
