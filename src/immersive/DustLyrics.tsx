import { useCallback, useEffect, useMemo, useRef, useState, type CSSProperties, type JSX, type RefObject } from "react";
import { activeWordIndex, wordProgress, type KineticWord } from "../lib/kineticWords";
import { lensLines, lineIndexAt, type LensLine } from "../lib/fisheye";
import { isIndic, type MoodPreset } from "../lib/songMood";
import {
  DUST,
  FIELD_STRIDE,
  PARTICLE_STRIDE,
  buildField,
  fieldCount,
  gapDissolveAt,
  makeParticles,
  rippleFires,
  sampleMask,
  wellEnvelope,
  particleShare,
  wordTiming,
} from "../lib/dustMotion";
import { useFrameLoop } from "../components/now-playing/useLyricClock";
import { beatPulse, recentBeats, type BeatLive } from "../lib/beatSync";
import "./DustLyrics.css";

// "Dust" lyrics: up to three words of the current line, stacked and centred.
// Each word gathers out of particles as it is sung, settles into crisp text,
// and lifts away as dust when the next group starts, all over a calm field of
// album-colour dust that ripples on onsets, bends around held notes and moves
// aside for the cursor. Songs with only line timing use line mode: the units
// are a line's 1-3 rows, which gather together and glow in the accent.
// Every word's particles sit in one static vertex buffer built when it first
// appears; per frame only uniforms change. The motion formulas live in
// src/lib/dustMotion.ts (unit-tested) and the shaders below copy them.

export interface DustLyricsProps {
  words: KineticWord[];
  now: () => number;
  isPlaying: boolean;
  reduceMotion: boolean;
  preset: MoodPreset;
  accent: string;
  amount: number;
  /** Line-synced song: each unit is a row of a whole line, lit at once with no fill sweep. */
  lineMode: boolean;
  /** The real beat: while live, beats send the ripples and the bass lifts the bloom. Real kicks always push the dust. */
  beat: RefObject<BeatLive>;
}

const GROUP = 3; // words per stack
const FONT_VH = 0.15; // base font size, x height
const FONT_VW = 0.12; // ...but no more than this x width
const FIT_W = 0.82; // each row fits this share of the width
const FIT_H = 0.86; // the whole stack fits this share of the height
const TIER_FILLER = 0.62;
const TIER_LONG = 1.2;
const LONG_LETTERS = 6;
const PAD_Y = 0.1; // row padding, x font size
const ROW_GAP = 0.14; // space between rows, x font size
const SOFT_WHITE: Rgb = [1, 1, 1];
const SOFT_ALPHA = 0.88; // earlier words in the group
const UNSUNG = 0.55; // brightness of the active word's unsung part
const HANDOVER_S = 0.15; // accent -> soft white once the next word starts
const STILL_FADE = 0.15; // Reduce Motion: plain opacity fades
const PREFETCH_S = 2; // build the next group this long before its first word
const BEAT_HIT_MS = 110; // how fast the glow settles after a beat flare
const BEAT_GLOW = 0.6; // glow under crisp words at the peak of a beat flare
const BLOOM_SIZE = 3; // bloom point, x the core
const BLOOM_ALPHA = 0.1;
const LINE_GLOW = 1; // line mode: the bloom pass stays on under the crisp text, as a soft halo
const FIELD_SEED = 0x2f6e2b1;
const MOUSE_FOLLOW = 10; // 1/s
const MOUSE_IN = 5;
const MOUSE_OUT = 1.5;
const MAX_DPR = 1.5;
const PAUSED_POLL_MS = 200;
const OFF = -1e4; // "not dissolving" / "no ripple"

const FILLERS = new Set(
  (
    "the a an and or but i to of in on at it is my me you we so oh " +
    "i'm im it's its as by be do up no if am are was your our he she his her they them " +
    "yeah ooh ah uh na la"
  ).split(" "),
);

type Rgb = [number, number, number];

// GLSL float literal for a constant.
const f = (n: number) => (Number.isInteger(n) ? `${n}.0` : `${n}`);

const POINT_FRAG = `
precision mediump float;
varying vec4 vColor; // premultiplied
varying float vSoft; // 0 core, 1 bloom
void main() {
  // Round, soft-edged sprite.
  float r = length(gl_PointCoord - 0.5);
  float m = 1.0 - smoothstep(mix(0.2, 0.0, vSoft), 0.5, r);
  gl_FragColor = vColor * m;
}
`;

// The field: same drift, ripple, well and mouse formulas as dustMotion.ts.
const FIELD_VERT = `
attribute vec4 aP; // x, y (0..1 of the view), alpha, size (CSS px)
attribute vec4 aQ; // colour index, seeds h1, h2, h3
uniform vec2 uRes;
uniform float uDpr;
uniform float uT;
uniform vec3 uCol0;
uniform vec3 uCol1;
uniform vec3 uCol2;
uniform vec3 uRip[${DUST.RIPPLES}]; // age (s), centre x, y
uniform float uRipPush; // px
uniform vec4 uWell; // centre x, y, held seconds, strength
uniform float uWellR;
uniform vec3 uMouse; // x, y, strength
uniform float uWave; // px
varying vec4 vColor;
varying float vSoft;
const float TAU = 6.2831853;

void main() {
  // Idle drift: layered slow sines.
  float P = ${f(DUST.DRIFT_P_MIN)} + ${f(DUST.DRIFT_P_MAX - DUST.DRIFT_P_MIN)} * aQ.y;
  float A = ${f(DUST.DRIFT_A_MIN)} + ${f(DUST.DRIFT_A_MAX - DUST.DRIFT_A_MIN)} * aQ.z;
  float ph = aQ.w * TAU;
  vec2 pos = aP.xy * uRes;
  pos.x += A * (0.7 * sin(TAU * uT / P + ph) + 0.3 * sin(TAU * uT / (P * 0.57) + ph * 1.7));
  pos.y += A * (0.7 * cos(TAU * uT / (P * 1.21) + ph * 1.3) + 0.3 * cos(TAU * uT / (P * 0.71) + ph * 2.3));

  vec2 off = vec2(0.0);
  // Onset ripples: a gaussian push at each ring's front.
  for (int i = 0; i < ${DUST.RIPPLES}; i++) {
    float age = uRip[i].x;
    if (age < 0.0 || age > ${f(DUST.RIPPLE_LIFE)}) continue;
    vec2 d = pos - uRip[i].yz;
    float r = length(d);
    if (r < 1.0) continue;
    float band = (r - age * ${f(DUST.RIPPLE_SPEED)}) / ${f(DUST.RIPPLE_WIDTH)};
    float fade = 1.0 - smoothstep(0.0, 1.0, age / ${f(DUST.RIPPLE_LIFE)});
    off += d / r * uRipPush * exp(-band * band) * fade;
  }
  // Held-note well: turn around the word and draw in a little.
  if (uWell.w > 0.0) {
    vec2 d = pos - uWell.xy;
    float r = length(d);
    if (r < uWellR && r >= 0.5) {
      float w = smoothstep(0.0, 1.0, 1.0 - r / uWellR);
      float ang = ${f(DUST.WELL_SPIN)} * min(uWell.z, ${f(DUST.WELL_HOLD_MAX)}) * w * uWell.w;
      float c = cos(ang);
      float s = sin(ang);
      float pull = min(${f(DUST.WELL_PULL)} * w * uWell.w, r * 0.5);
      off += vec2(d.x * c - d.y * s, d.x * s + d.y * c) * (1.0 - pull / r) - d;
    }
  }
  // Cursor: push away.
  if (uMouse.z > 0.0) {
    vec2 d = pos - uMouse.xy;
    float r = length(d);
    if (r < ${f(DUST.MOUSE_RADIUS)} && r >= 0.5) {
      float k = 1.0 - r / ${f(DUST.MOUSE_RADIUS)};
      off += d / r * ${f(DUST.MOUSE_PUSH)} * uMouse.z * k * k;
    }
  }
  pos += off;

  float seedPhase = ph;
  pos.y += uWave * sin(pos.x * 0.012 + uT * 2.2 + seedPhase);
  pos.x += uWave * 0.35 * sin(pos.y * 0.017 + uT * 1.7 + seedPhase);

  vec3 col = aQ.x < 0.5 ? uCol0 : (aQ.x < 1.5 ? uCol1 : uCol2);
  vColor = vec4(col * aP.z, aP.z);
  vSoft = 0.0;
  gl_PointSize = max(1.0, aP.w * uDpr * 2.0);
  gl_Position = vec4(pos.x / uRes.x * 2.0 - 1.0, 1.0 - pos.y / uRes.y * 2.0, 0.0, 1.0);
}
`;

// A word's particles: arrival and dissolve, as arrival() and dissolve() in dustMotion.ts.
const DUST_VERT = `
attribute vec4 aA; // target x, y, start x, y (CSS px)
attribute vec4 aB; // delay, duration, lag, seed
attribute float aSize;
uniform vec2 uRes;
uniform float uDpr;
uniform float uT; // seconds since the word's onset
uniform float uScale; // timing scale (fast lyrics)
uniform float uDis; // seconds since the lift began (negative: not yet)
uniform vec4 uColor; // rgb, alpha
uniform vec2 uFill; // fill edge x (CSS px), unsung brightness
uniform float uBloom; // 0 core pass, 1 bloom pass
varying vec4 vColor;
varying float vSoft;
const float TAU = 6.2831853;

float easeOutBack(float x, float s) {
  float y = x - 1.0;
  return 1.0 + (s + 1.0) * y * y * y + s * y * y;
}

void main() {
  float k = clamp((uT - aB.x * uScale) / (aB.y * uScale), 0.0, 1.0);
  vec2 pos = mix(aA.zw, aA.xy, easeOutBack(k, ${f(DUST.OVERSHOOT)}));
  float a = clamp(k / ${f(DUST.FADE_IN)}, 0.0, 1.0);
  float size = aSize;

  // Dissolve: rise, swirl, fade and shrink. All zero until uDis passes the lag.
  float u = max(uDis - aB.z, 0.0);
  float s = min(u / ${f(DUST.LIFT)}, 1.0);
  float h1 = fract(aB.w * 7.13 + 0.31);
  float h2 = fract(aB.w * 13.7 + 0.71);
  float rise = (${f(DUST.RISE_MIN)} + ${f(DUST.RISE_MAX - DUST.RISE_MIN)} * h1) * u * (1.0 + ${f(DUST.RISE_ACCEL)} * u);
  float amp = ${f(DUST.SWIRL)} * s * sqrt(s);
  pos.x += amp * (sin(aA.y * 0.021 + u * 1.9 + h2 * TAU) + 0.5 * sin(aA.y * 0.047 - aA.x * 0.013 + u * 3.1));
  pos.y += amp * 0.6 * (cos(aA.x * 0.017 + u * 1.4 + h1 * TAU) + 0.5 * cos(aA.x * 0.039 + u * 2.6)) - rise;
  a *= 1.0 - smoothstep(0.0, 1.0, s);
  size *= 1.0 - ${f(DUST.SHRINK)} * s;

  // Apple-style fill: the unsung part of the active word is dimmer.
  float lit = aA.x <= uFill.x ? 1.0 : uFill.y;
  float alpha = a * uColor.a * lit * mix(1.0, ${f(BLOOM_ALPHA)}, uBloom);
  vColor = vec4(uColor.rgb * alpha, alpha);
  vSoft = uBloom;
  gl_PointSize = max(1.0, size * uDpr * 2.0 * mix(1.0, ${f(BLOOM_SIZE)}, uBloom));
  gl_Position = vec4(pos.x / uRes.x * 2.0 - 1.0, 1.0 - pos.y / uRes.y * 2.0, 0.0, 1.0);
  if (alpha < 0.002) gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // off screen
}
`;

// Crisp text: one quad per word from the group's atlas.
const TEXT_VERT = `
attribute vec2 aCorner; // 0..1
uniform vec2 uRes;
uniform vec4 uRect; // x, y, w, h (CSS px)
uniform vec4 uUv; // u0, v0, u1, v1
varying vec2 vUv;
varying float vX;
void main() {
  vec2 p = uRect.xy + aCorner * uRect.zw;
  vUv = mix(uUv.xy, uUv.zw, aCorner);
  vX = p.x; // the fill edge stays put while the picture shakes
  gl_Position = vec4(p.x / uRes.x * 2.0 - 1.0, 1.0 - p.y / uRes.y * 2.0, 0.0, 1.0);
}
`;

const TEXT_FRAG = `
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float; // the fill edge is compared in CSS px
#else
precision mediump float;
#endif
uniform sampler2D uTex;
uniform vec4 uColor; // rgb, alpha
uniform vec2 uFill; // fill edge x (CSS px), unsung brightness
varying vec2 vUv;
varying float vX;
void main() {
  float m = texture2D(uTex, vUv).a;
  float lit = mix(uFill.y, 1.0, clamp(uFill.x - vX + 0.5, 0.0, 1.0));
  float a = m * uColor.a * lit;
  gl_FragColor = vec4(uColor.rgb * a, a);
}
`;

const FIELD_UNIFORMS = ["uRes", "uDpr", "uT", "uCol0", "uCol1", "uCol2", "uRip[0]", "uRipPush", "uWell", "uWellR", "uMouse", "uWave"] as const;
const DUST_UNIFORMS = ["uRes", "uDpr", "uT", "uScale", "uDis", "uColor", "uFill", "uBloom"] as const;
const TEXT_UNIFORMS = ["uRes", "uRect", "uUv", "uTex", "uColor", "uFill"] as const;

interface Prog<N extends string> {
  program: WebGLProgram;
  shaders: WebGLShader[];
  u: Record<N, WebGLUniformLocation | null>;
}

interface GlState {
  gl: WebGLRenderingContext;
  field: Prog<(typeof FIELD_UNIFORMS)[number]>;
  dust: Prog<(typeof DUST_UNIFORMS)[number]>;
  text: Prog<(typeof TEXT_UNIFORMS)[number]>;
  quad: WebGLBuffer;
  fieldBuf: WebGLBuffer;
  fieldN: number;
  maxTex: number;
}

interface Size {
  w: number; // CSS px
  h: number;
  dpr: number;
}

/** One word of a group, laid out on screen. Boxes are in device px. */
interface Row {
  idx: number; // word index
  x0: number; // row box on screen
  y0: number;
  pw: number;
  ph: number;
  ay: number; // row box top in the atlas
  cx: number; // word centre, CSS px
  cy: number;
  fill0: number; // text span for the fill, CSS px
  fill1: number;
  cap: number; // particle budget
}

interface WordGpu {
  buf: WebGLBuffer | null;
  count: number;
  land90: number;
}

/** A group's atlas, layout and the particle buffers of its words. */
interface GroupGpu {
  from: number;
  rows: Row[];
  atlas: HTMLCanvasElement;
  aw: number;
  ah: number;
  scale: number; // device px per CSS px
  tex: WebGLTexture | null; // null if too big for the GPU
  words: Map<number, WordGpu>;
}

interface Group {
  from: number;
  to: number;
  line: LensLine;
}

interface Mouse {
  has: boolean;
  x: number; // CSS px in the canvas
  y: number;
  at: number; // performance.now() of the last move
  sx: number; // smoothed
  sy: number;
  str: number;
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

function link<N extends string>(gl: WebGLRenderingContext, vsSrc: string, fsSrc: string, attribs: string[], names: readonly N[]): Prog<N> | null {
  const vs = compile(gl, gl.VERTEX_SHADER, vsSrc);
  const fs = compile(gl, gl.FRAGMENT_SHADER, fsSrc);
  const program = gl.createProgram();
  if (!vs || !fs || !program) {
    gl.deleteShader(vs);
    gl.deleteShader(fs);
    gl.deleteProgram(program);
    return null;
  }
  gl.attachShader(program, vs);
  gl.attachShader(program, fs);
  attribs.forEach((name, i) => gl.bindAttribLocation(program, i, name));
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    gl.deleteShader(vs);
    gl.deleteShader(fs);
    gl.deleteProgram(program);
    return null;
  }
  const u = {} as Record<N, WebGLUniformLocation | null>;
  for (const name of names) u[name] = gl.getUniformLocation(program, name);
  return { program, shaders: [vs, fs], u };
}

function dropProg<N extends string>(gl: WebGLRenderingContext, p: Prog<N> | null) {
  if (!p) return;
  for (const sh of p.shaders) {
    gl.detachShader(p.program, sh);
    gl.deleteShader(sh);
  }
  gl.deleteProgram(p.program);
}

function initGl(gl: WebGLRenderingContext): GlState | null {
  const field = link(gl, FIELD_VERT, POINT_FRAG, ["aP", "aQ"], FIELD_UNIFORMS);
  const dust = link(gl, DUST_VERT, POINT_FRAG, ["aA", "aB", "aSize"], DUST_UNIFORMS);
  const text = link(gl, TEXT_VERT, TEXT_FRAG, ["aCorner"], TEXT_UNIFORMS);
  const quad = gl.createBuffer();
  const fieldBuf = gl.createBuffer();
  if (!field || !dust || !text || !quad || !fieldBuf) {
    dropProg(gl, field);
    dropProg(gl, dust);
    dropProg(gl, text);
    gl.deleteBuffer(quad);
    gl.deleteBuffer(fieldBuf);
    return null;
  }
  gl.bindBuffer(gl.ARRAY_BUFFER, quad);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([0, 0, 1, 0, 0, 1, 1, 1]), gl.STATIC_DRAW);
  gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
  // Premultiplied, additive-ish.
  gl.enable(gl.BLEND);
  gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  gl.clearColor(0, 0, 0, 0);
  const maxTex = Number(gl.getParameter(gl.MAX_TEXTURE_SIZE)) || 2048;
  return { gl, field, dust, text, quad, fieldBuf, fieldN: 0, maxTex };
}

function destroyGl(g: GlState) {
  const { gl } = g;
  gl.deleteBuffer(g.quad);
  gl.deleteBuffer(g.fieldBuf);
  dropProg(gl, g.field);
  dropProg(gl, g.dust);
  dropProg(gl, g.text);
}

/** Points the first few attribute slots at `buffer`; [slot, floats, offset]. Unused slots are switched off. */
function attribs(gl: WebGLRenderingContext, buffer: WebGLBuffer, stride: number, parts: Array<[number, number, number]>) {
  gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
  for (let slot = 0; slot < 3; slot++) {
    const p = parts.find((x) => x[0] === slot);
    if (p) {
      gl.enableVertexAttribArray(slot);
      gl.vertexAttribPointer(slot, p[1], gl.FLOAT, false, stride * 4, p[2] * 4);
    } else {
      gl.disableVertexAttribArray(slot);
    }
  }
}

const clamp01 = (v: number) => Math.min(1, Math.max(0, v));
const smooth = (v: number) => {
  const x = clamp01(v);
  return x * x * (3 - 2 * x);
};
const mixRgb = (a: Rgb, b: Rgb, k: number): Rgb => [a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k];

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
  ctx.font = `${p.italic ? "italic " : ""}${p.heavy} ${size.toFixed(2)}px ${p.font}`;
  const track = indic ? 0 : trackingPx(p.tracking, size);
  if ("letterSpacing" in ctx) {
    ctx.letterSpacing = `${track.toFixed(2)}px`;
    return track;
  }
  return 0;
}

// ---- Colours

let scratch: CanvasRenderingContext2D | null = null;

/** Any CSS colour as 0..1 RGB, or `fallback` if it does not parse. */
function cssRgb(color: string, fallback: Rgb): Rgb {
  if (!color) return fallback;
  scratch ??= document.createElement("canvas").getContext("2d");
  if (!scratch) return fallback;
  scratch.fillStyle = "#010203";
  scratch.fillStyle = color;
  const v = String(scratch.fillStyle);
  if (v === "#010203" && color.trim().toLowerCase() !== "#010203") return fallback;
  if (v.startsWith("#") && v.length === 7) {
    return [parseInt(v.slice(1, 3), 16) / 255, parseInt(v.slice(3, 5), 16) / 255, parseInt(v.slice(5, 7), 16) / 255];
  }
  // Only rgb()/rgba() holds 0..255 channels; wide-gamut forms like
  // color(display-p3 ...) or oklch(...) would be misread, so they fall back.
  const m = v.startsWith("rgb") ? v.match(/[\d.]+/g) : null;
  const rgb = m && m.length >= 3 ? [Number(m[0]) / 255, Number(m[1]) / 255, Number(m[2]) / 255] : [];
  if (rgb.length === 3 && rgb.every(Number.isFinite)) return rgb as Rgb;
  return fallback;
}

/** Album colours are often dark: keep the hue, lift them enough to read as light dust. */
function lift(c: Rgb): Rgb {
  const top = Math.max(c[0], c[1], c[2]);
  const base: Rgb = top > 0.02 ? (c.map((v) => v * Math.max(1, 0.72 / top)) as Rgb) : [0.72, 0.72, 0.72];
  return mixRgb(base, [1, 1, 1], 0.15);
}

// ---- Groups

/**
 * Lays out a whole group (every word, sung or not, so nothing moves as words
 * arrive), draws it white into an atlas at device scale and uploads it. The
 * same raster is sampled for particles later, so dust and crisp text match.
 */
function buildGroup(g: GlState, words: KineticWord[], group: Group, preset: MoodPreset, size: Size, lineMode: boolean): GroupGpu | null {
  const atlas = document.createElement("canvas");
  const ctx = atlas.getContext("2d", { willReadFrequently: true });
  if (!ctx) return null;
  const s = size.dpr;
  const base = baseFontFor(size.w, size.h);
  const fitW = size.w * FIT_W;

  interface Measured {
    idx: number;
    text: string;
    indic: boolean;
    font: number;
    textW: number;
    left: number; // ink extents around the text origin
    right: number;
    asc: number;
    desc: number;
    rowH: number;
  }
  const measure = (k: number): Measured[] => {
    const out: Measured[] = [];
    for (let i = group.from; i <= group.to; i++) {
      const raw = words[i].text;
      const text = shown(raw, preset.upper);
      const indic = isIndic(raw);
      let font = base * k * (lineMode ? 1 : tierOf(raw));
      let track = setFont(ctx, preset, font, indic);
      const width = ctx.measureText(text).width - track;
      if (width > fitW) {
        font = Math.max(10, (font * fitW) / width);
        track = setFont(ctx, preset, font, indic);
      }
      const m = ctx.measureText(text);
      const textW = Math.max(1, m.width - track);
      const cap = ctx.measureText("H").actualBoundingBoxAscent || font * 0.7;
      const asc = Math.max(m.actualBoundingBoxAscent || 0, cap);
      const desc = Math.max(m.actualBoundingBoxDescent || 0, 0);
      const pad = 0.08 * font + 2; // room for italic overhang
      const left = Math.max(m.actualBoundingBoxLeft || 0, 0) + pad;
      const right = Math.max(m.actualBoundingBoxRight || 0, textW) + pad;
      out.push({ idx: i, text, indic, font, textW, left, right, asc, desc, rowH: asc + desc + 2 * PAD_Y * font });
    }
    return out;
  };
  const stackH = (ms: Measured[]) => ms.reduce((sum, m, k) => sum + m.rowH + (k > 0 ? ROW_GAP * m.font : 0), 0);

  let ms = measure(1);
  // Rows of one line share a size: the smallest that fits every row.
  if (lineMode) ms = measure(Math.min(...ms.map((m) => m.font)) / base);
  const h0 = stackH(ms);
  if (h0 > size.h * FIT_H) ms = measure((size.h * FIT_H) / h0);

  // Screen boxes in whole device px, so the crisp quads land pixel for pixel.
  const cx = size.w / 2;
  let y = (size.h - stackH(ms)) / 2;
  let ay = 0;
  let aw = 1;
  const placed = ms.map((m, k) => {
    if (k > 0) y += ROW_GAP * m.font;
    const textX = cx - m.textW / 2;
    const x0 = Math.floor((textX - m.left) * s);
    const x1 = Math.ceil((textX + m.right) * s);
    const y0 = Math.floor(y * s);
    const y1 = Math.ceil((y + m.rowH) * s);
    const row: Row = {
      idx: m.idx,
      x0,
      y0,
      pw: Math.max(1, x1 - x0),
      ph: Math.max(1, y1 - y0),
      ay,
      cx,
      cy: y + m.rowH / 2,
      fill0: textX,
      fill1: textX + m.textW,
      cap: 0,
    };
    const baseline = y + PAD_Y * m.font + m.asc;
    y += m.rowH;
    ay += row.ph + 2; // a small gap so filtering never bleeds between rows
    aw = Math.max(aw, row.pw);
    return { m, row, textX, baseline };
  });
  const ah = Math.max(1, ay);

  // Particle budget per word, by area, within the group's share of the total.
  const area = placed.reduce((sum, p) => sum + p.row.pw * p.row.ph, 0) || 1;
  for (const p of placed) {
    const byArea = Math.floor((DUST.GROUP_CAP * p.row.pw * p.row.ph) / area);
    p.row.cap = Math.floor(Math.min(DUST.WORD_CAP, byArea) * particleShare(words, p.row.idx));
  }

  atlas.width = aw;
  atlas.height = ah;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.clearRect(0, 0, aw, ah);
  ctx.textBaseline = "alphabetic";
  ctx.textAlign = "left";
  ctx.fillStyle = "#ffffff";
  for (const { m, row, textX, baseline } of placed) {
    setFont(ctx, preset, m.font * s, m.indic);
    ctx.fillText(m.text, textX * s - row.x0, row.ay + baseline * s - row.y0);
  }

  const { gl } = g;
  let tex: WebGLTexture | null = null;
  if (aw <= g.maxTex && ah <= g.maxTex) {
    tex = gl.createTexture();
    if (tex) {
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, tex);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, atlas);
    }
  }
  return { from: group.from, rows: placed.map((p) => p.row), atlas, aw, ah, scale: s, tex, words: new Map() };
}

/** A word's particles, sampled from its row of the atlas the first time it is needed. */
function wordGpu(g: GlState, gg: GroupGpu, row: Row, screenW: number): WordGpu {
  const hit = gg.words.get(row.idx);
  if (hit) return hit;
  const entry: WordGpu = { buf: null, count: 0, land90: 0 };
  const ctx = gg.atlas.getContext("2d", { willReadFrequently: true });
  if (ctx) {
    const seed = Math.imul(row.idx + 1, 2654435761) >>> 0;
    const mask = ctx.getImageData(0, row.ay, row.pw, row.ph).data;
    const pts = sampleMask(mask, row.pw, row.ph, DUST.STEP, seed, row.cap);
    const { data, count, land90 } = makeParticles(pts, {
      ox: row.x0,
      oy: row.y0,
      scale: gg.scale,
      cx: row.cx,
      cy: row.cy,
      halfW: row.pw / gg.scale / 2,
      halfH: row.ph / gg.scale / 2,
      screenW,
      seed,
    });
    const buf = count > 0 ? g.gl.createBuffer() : null;
    if (buf) {
      g.gl.bindBuffer(g.gl.ARRAY_BUFFER, buf);
      g.gl.bufferData(g.gl.ARRAY_BUFFER, data, g.gl.STATIC_DRAW);
      entry.buf = buf;
      entry.count = count;
      entry.land90 = land90;
    }
  }
  gg.words.set(row.idx, entry);
  return entry;
}

function freeGroup(g: GlState | null, gg: GroupGpu) {
  if (g && !g.gl.isContextLost()) {
    g.gl.deleteTexture(gg.tex);
    for (const w of gg.words.values()) g.gl.deleteBuffer(w.buf);
  }
  gg.words.clear();
  // free the atlas backing store
  gg.atlas.width = 0;
  gg.atlas.height = 0;
}

/** How a word is drawn this frame. */
interface Look {
  color: Rgb;
  alpha: number;
  fillX: number; // CSS px; right of this is unsung
  dim: number;
}

export function DustLyrics({ words, now, isPlaying, reduceMotion, preset, accent, amount, lineMode, beat }: DustLyricsProps): JSX.Element {
  const lines = useMemo(() => lensLines(words), [words]);
  const fires = useMemo(() => {
    if (!lineMode) return rippleFires(words);
    // Line mode: only a line's first row sends a ripple, still at most three a second.
    const firsts = words.flatMap((w, i) => (w.first ? [i] : []));
    const fire = rippleFires(firsts.map((i) => words[i]));
    const out = words.map(() => false);
    firsts.forEach((i, k) => (out[i] = fire[k]));
    return out;
  }, [words, lineMode]);
  const accentRgb = useMemo(() => cssRgb(accent, [1, 1, 1]), [accent]);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const glRef = useRef<GlState | null>(null);
  const groupsRef = useRef<Map<number, GroupGpu>>(new Map());
  const layoutKeyRef = useRef("");
  const sizeRef = useRef<Size>({ w: 0, h: 0, dpr: 1 });
  const fontsReadyRef = useRef(false);
  const colsRef = useRef<Rgb[]>([lift(accentRgb), lift(accentRgb), lift(accentRgb)]);
  const mouseRef = useRef<Mouse>({ has: false, x: 0, y: 0, at: -Infinity, sx: 0, sy: 0, str: 0 });
  const lastTsRef = useRef(0);
  const lastSigRef = useRef("");
  const dirtyRef = useRef(true);
  const playingRef = useRef(isPlaying);
  const tailRef = useRef(0); // paused-mouse frame request
  const activeRef = useRef(-1);
  const [active, setActive] = useState(-1);
  const [noGl, setNoGl] = useState(false);

  const freeAll = useCallback(() => {
    for (const gg of groupsRef.current.values()) freeGroup(glRef.current, gg);
    groupsRef.current.clear();
  }, []);

  /** Draws one frame; returns true while the cursor effect still needs frames. */
  const draw = useCallback((): boolean => {
    const t = now();
    const idx = activeWordIndex(words, t);
    if (idx !== activeRef.current) {
      activeRef.current = idx;
      setActive(idx);
    }
    const g = glRef.current;
    const canvas = canvasRef.current;
    const size = sizeRef.current;
    if (!g || !canvas || size.w <= 0 || size.h <= 0) return false;
    const { gl } = g;

    // Cursor: follow smoothly, fade out after it rests.
    const ts = performance.now();
    const dt = Math.min(0.1, Math.max(0, (ts - lastTsRef.current) / 1000));
    lastTsRef.current = ts;
    const m = mouseRef.current;
    const want = !reduceMotion && m.has && ts - m.at < DUST.MOUSE_IDLE * 1000 ? 1 : 0;
    m.str += (want - m.str) * (1 - Math.exp(-dt * (want > m.str ? MOUSE_IN : MOUSE_OUT)));
    if (Math.abs(want - m.str) < 0.003) m.str = want;
    const follow = 1 - Math.exp(-dt * MOUSE_FOLLOW);
    m.sx += (m.x - m.sx) * follow;
    m.sy += (m.y - m.sy) * follow;
    const busy = m.str !== want || (m.str > 0 && Math.hypot(m.x - m.sx, m.y - m.sy) > 0.3) || want > 0;

    // Nothing moved (paused, no cursor): keep the last frame.
    const sig = `${t}|${m.sx.toFixed(1)},${m.sy.toFixed(1)},${m.str.toFixed(3)}`;
    if (!dirtyRef.current && sig === lastSigRef.current) return busy;
    dirtyRef.current = false;
    lastSigRef.current = sig;

    // A new size, mood, song or font: every group is laid out again.
    const key = `${size.w}x${size.h}@${size.dpr}`;
    if (key !== layoutKeyRef.current) {
      freeAll();
      layoutKeyRef.current = key;
    }

    // Groups on screen: the one being sung and the one dissolving before it.
    const total = reduceMotion ? STILL_FADE : DUST.UNFADE + DUST.LAG_MAX + DUST.LIFT;
    const shows: Array<{ group: Group; D: number; prev: boolean }> = [];
    const cur = idx >= 0 ? groupAt(lines, idx) : null;
    if (cur) {
      const prev = cur.from > 0 ? groupAt(lines, cur.from - 1) : null;
      if (prev) {
        const D = Math.min(gapDissolveAt(words, prev.to), words[cur.from].start);
        if (t < D + total) shows.push({ group: prev, D, prev: true });
      }
      const D = gapDissolveAt(words, cur.to);
      if (t < D + total) shows.push({ group: cur, D, prev: false });
    }
    // The next group is built ahead of its first word, so fast lines never build on the frame
    // a word is sung (that's where the hitches came from).
    const upcoming = cur ? (cur.to + 1 < words.length ? groupAt(lines, cur.to + 1) : null) : words.length ? groupAt(lines, 0) : null;
    const prefetch = upcoming && words[upcoming.from].start - t < PREFETCH_S ? upcoming : null;
    const groups = groupsRef.current;
    for (const [from, gg] of groups) {
      if (!shows.some((x) => x.group.from === from) && prefetch?.from !== from) {
        freeGroup(g, gg);
        groups.delete(from);
      }
    }
    if (fontsReadyRef.current) {
      let built = 0;
      for (const { group } of shows) {
        if (groups.has(group.from)) continue;
        const gg = buildGroup(g, words, group, preset, size, lineMode);
        if (gg) groups.set(group.from, gg);
        built++;
      }
      // At most one piece of ahead-of-time work per frame: this group's coming words, then
      // the next group, then its words.
      if (!reduceMotion && built === 0) {
        const now = cur ? groups.get(cur.from) : undefined;
        const coming = now?.rows.find((r) => r.idx > idx && !now.words.has(r.idx));
        if (now && coming) wordGpu(g, now, coming, size.w);
        else if (prefetch) {
          const ready = groups.get(prefetch.from);
          if (!ready) {
            const gg = buildGroup(g, words, prefetch, preset, size, lineMode);
            if (gg) groups.set(prefetch.from, gg);
          } else {
            const row = ready.rows.find((r) => !ready.words.has(r.idx));
            if (row) wordGpu(g, ready, row, size.w);
          }
        }
      }
    }

    // A word's centre, or with `whole` the centre of its whole group (line mode's well).
    const centreOf = (j: number, whole = false): [number, number] => {
      const grp = groupAt(lines, j);
      const gg = grp ? groups.get(grp.from) : undefined;
      if (gg && whole && gg.rows.length > 0) {
        const last = gg.rows[gg.rows.length - 1];
        return [gg.rows[0].cx, (gg.rows[0].y0 + last.y0 + last.ph) / gg.scale / 2];
      }
      const row = gg?.rows.find((r) => r.idx === j);
      return row ? [row.cx, row.cy] : [size.w / 2, size.h / 2];
    };

    const b = beat.current;
    const amt = clamp01(Number.isFinite(amount) ? amount : 1);

    gl.viewport(0, 0, canvas.width, canvas.height);
    gl.clear(gl.COLOR_BUFFER_BIT);

    // ---- Field
    const fp = g.field;
    gl.useProgram(fp.program);
    attribs(gl, g.fieldBuf, FIELD_STRIDE, [
      [0, 4, 0],
      [1, 4, 4],
    ]);
    gl.uniform2f(fp.u.uRes, size.w, size.h);
    gl.uniform1f(fp.u.uDpr, size.dpr);
    gl.uniform1f(fp.u.uT, reduceMotion ? 0 : t);
    const cols = colsRef.current;
    gl.uniform3f(fp.u.uCol0, ...cols[0]);
    gl.uniform3f(fp.u.uCol1, ...cols[1]);
    gl.uniform3f(fp.u.uCol2, ...cols[2]);
    // Ripples from the last few firing onsets (ages, so precision stays high).
    // While the real beat is live, the (capped) beats send them instead, from the stack's centre.
    // If any strong kick exists in b.kicks within the ripple life, use strong kicks instead of the predicted grid.
    const rip = new Float32Array(DUST.RIPPLES * 3).fill(OFF);
    const live = b.live && !reduceMotion;
    if (!reduceMotion) {
      const strongKicks = b.kicks.filter(
        (k) => k.strong && k.at <= ts && ts - k.at <= DUST.RIPPLE_LIFE * 1000,
      );
      if (strongKicks.length > 0) {
        const [x, y] = idx >= 0 ? centreOf(idx, true) : [size.w / 2, size.h / 2];
        let n = 0;
        for (let k = strongKicks.length - 1; k >= 0 && n < DUST.RIPPLES; k--, n++) {
          rip.set([(ts - strongKicks[k].at) / 1000, x, y], n * 3);
        }
      } else if (live) {
        const beats = recentBeats(b, ts, DUST.RIPPLE_LIFE * 1000);
        const [x, y] = idx >= 0 ? centreOf(idx, true) : [size.w / 2, size.h / 2];
        let n = 0;
        for (let k = beats.length - 1; k >= 0 && n < DUST.RIPPLES; k--, n++) rip.set([(ts - beats[k]) / 1000, x, y], n * 3);
      } else {
        let n = 0;
        for (let j = idx; j >= 0 && n < DUST.RIPPLES; j--) {
          const age = t - words[j].start;
          if (age > DUST.RIPPLE_LIFE) break;
          if (!fires[j]) continue;
          const [x, y] = centreOf(j);
          rip.set([age, x, y], n * 3);
          n++;
        }
      }
    }
    gl.uniform3fv(fp.u["uRip[0]"], rip);
    gl.uniform1f(fp.u.uRipPush, DUST.RIPPLE_PUSH * amt);
    // Held-note well: the active word, or the one before while it eases out.
    let well: [number, number, number, number] = [0, 0, 0, 0];
    if (!reduceMotion) {
      for (const j of [idx - 1, idx]) {
        if (j < 0) continue;
        const e = wellEnvelope(words[j], t);
        if (e.strength > well[3]) well = [...centreOf(j, lineMode), e.held, e.strength];
      }
    }
    gl.uniform4f(fp.u.uWell, ...well);
    gl.uniform1f(fp.u.uWellR, DUST.WELL_RADIUS * Math.min(size.w, size.h));
    gl.uniform3f(fp.u.uMouse, m.sx, m.sy, reduceMotion ? 0 : m.str);
    const stale = b.lastFrameAt === 0 || ts - b.lastFrameAt > 1500;
    const uWave = reduceMotion || stale ? 0 : 16 * b.bassSmooth * amt;
    gl.uniform1f(fp.u.uWave, uWave);
    gl.drawArrays(gl.POINTS, 0, g.fieldN);

    // While the beat is live the glow flares the instant a beat lands (the ripple is a slower
    // wave, so on its own it reads late), and the bass lifts it in between.
    const hit = live ? beatPulse(ts, recentBeats(b, ts, 400), BEAT_HIT_MS) * amt : 0;
    const bloomBoost = live ? 1 + 0.5 * b.bass * amt + 0.8 * hit : 1;

    // ---- Words
    // The sung word in the accent with the fill; earlier ones ease to soft white.
    // A dissolving group's last word keeps the accent it was sung in.
    // Line mode: every row is the accent and fully lit, with no sweep.
    const lookOf = (row: Row, keepAccent: boolean): Look => {
      if (lineMode) return { color: accentRgb, alpha: 1, fillX: 1e4, dim: 1 };
      const i = row.idx;
      const hand = i < idx && !keepAccent ? smooth((t - words[i + 1].start) / HANDOVER_S) : 0;
      const color = mixRgb(accentRgb, SOFT_WHITE, hand);
      const alpha = 1 + (SOFT_ALPHA - 1) * hand;
      if (i !== idx) return { color, alpha, fillX: 1e4, dim: 1 };
      const fill = wordProgress(words[i], t);
      return { color, alpha, fillX: row.fill0 + (row.fill1 - row.fill0) * fill, dim: UNSUNG };
    };

    for (const { group, D, prev } of shows) {
      const gg = groups.get(group.from);
      if (!gg) continue;
      const dis = t - D; // seconds since this group began to dissolve
      for (const row of gg.rows) {
        const w = words[row.idx];
        if (w.start > t) continue;
        const age = t - w.start;
        const look = lookOf(row, prev && row.idx === group.to);

        let textA: number;
        let partA: number;
        let wg: WordGpu | null = null;
        let scale = 1;
        if (reduceMotion) {
          textA = smooth(age / STILL_FADE) * (dis >= 0 ? 1 - smooth(dis / STILL_FADE) : 1);
          partA = 0;
        } else {
          wg = wordGpu(g, gg, row, size.w);
          const timing = wordTiming(words, row.idx);
          scale = timing.scale;
          // Cross-fade to crisp text once ~90% have landed (never later than readBy),
          // and back to particles just before the lift.
          const crispAt = Math.min(wg.land90 * scale, timing.readBy);
          textA = gg.tex ? smooth((age - crispAt) / DUST.CROSSFADE) : 0;
          if (dis >= 0) textA *= 1 - clamp01(dis / DUST.UNFADE);
          partA = 1 - textA;
        }

        // Line mode keeps the bloom under the crisp text too: a soft glow in the accent.
        // A live beat flares it under crisp words as well, so the hit shows once a word has landed.
        const bloomA = partA + textA * ((lineMode ? LINE_GLOW : 0) + BEAT_GLOW * hit);
        if (wg?.buf && bloomA > 0.003) {
          const dp = g.dust;
          gl.useProgram(dp.program);
          attribs(gl, wg.buf, PARTICLE_STRIDE, [
            [0, 4, 0],
            [1, 4, 4],
            [2, 1, 8],
          ]);
          gl.uniform2f(dp.u.uRes, size.w, size.h);
          gl.uniform1f(dp.u.uDpr, size.dpr);
          gl.uniform1f(dp.u.uT, age);
          gl.uniform1f(dp.u.uScale, scale);
          gl.uniform1f(dp.u.uDis, dis >= 0 ? dis - DUST.UNFADE : OFF);
          gl.uniform4f(dp.u.uColor, ...look.color, look.alpha * bloomA * bloomBoost);
          gl.uniform2f(dp.u.uFill, look.fillX, look.dim);
          // A faint, larger bloom point first, then the core.
          gl.uniform1f(dp.u.uBloom, 1);
          gl.drawArrays(gl.POINTS, 0, wg.count);
          if (partA > 0.003) {
            gl.uniform4f(dp.u.uColor, ...look.color, look.alpha * partA);
            gl.uniform1f(dp.u.uBloom, 0);
            gl.drawArrays(gl.POINTS, 0, wg.count);
          }
        }

        if (gg.tex && textA > 0.003) {
          const tp = g.text;
          gl.useProgram(tp.program);
          attribs(gl, g.quad, 2, [[0, 2, 0]]);
          gl.activeTexture(gl.TEXTURE0);
          gl.bindTexture(gl.TEXTURE_2D, gg.tex);
          gl.uniform1i(tp.u.uTex, 0);
          gl.uniform2f(tp.u.uRes, size.w, size.h);
          const s = gg.scale;
          gl.uniform4f(tp.u.uRect, row.x0 / s, row.y0 / s, row.pw / s, row.ph / s);
          gl.uniform4f(tp.u.uUv, 0, row.ay / gg.ah, row.pw / gg.aw, (row.ay + row.ph) / gg.ah);
          gl.uniform4f(tp.u.uColor, ...look.color, look.alpha * textA);
          gl.uniform2f(tp.u.uFill, look.fillX, look.dim);
          gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
        }
      }
    }
    return busy;
  }, [accentRgb, amount, beat, fires, freeAll, lineMode, lines, now, preset, reduceMotion, words]);

  const drawRef = useRef(draw);
  useEffect(() => {
    drawRef.current = draw;
    dirtyRef.current = true;
  }, [draw]);

  useEffect(() => {
    playingRef.current = isPlaying;
    dirtyRef.current = true; // redraw once on pause
  }, [isPlaying]);

  // A new song or mood: lay every group out again.
  useEffect(() => {
    layoutKeyRef.current = "";
    dirtyRef.current = true;
  }, [words, preset]);

  /** Keeps frames coming while paused, until the cursor effect settles. */
  const kick = useCallback(() => {
    if (playingRef.current || tailRef.current) return;
    const tick = () => {
      tailRef.current = 0;
      if (playingRef.current) return;
      const busy = document.hidden ? false : drawRef.current();
      if (busy) tailRef.current = requestAnimationFrame(tick);
    };
    tailRef.current = requestAnimationFrame(tick);
  }, []);

  // WebGL setup, resize and context loss.
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const gl = canvas.getContext("webgl", { premultipliedAlpha: true, antialias: false, alpha: true });
    if (!gl) {
      setNoGl(true);
      return;
    }
    const groups = groupsRef.current; // one Map for the component's life

    const fillField = (g: GlState) => {
      const n = fieldCount(sizeRef.current.w, sizeRef.current.h);
      if (n === g.fieldN) return;
      gl.bindBuffer(gl.ARRAY_BUFFER, g.fieldBuf);
      gl.bufferData(gl.ARRAY_BUFFER, buildField(n, FIELD_SEED), gl.STATIC_DRAW);
      g.fieldN = n;
    };
    const start = () => {
      const g = initGl(gl);
      glRef.current = g;
      if (!g) {
        if (!gl.isContextLost()) setNoGl(true);
        return;
      }
      fillField(g);
      groups.clear();
      layoutKeyRef.current = "";
      dirtyRef.current = true;
      drawRef.current();
    };
    const onLost = (e: Event) => {
      e.preventDefault();
      glRef.current = null; // its objects died with the context
      for (const gg of groups.values()) freeGroup(null, gg);
      groups.clear();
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
      if (glRef.current) fillField(glRef.current);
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
      if (tailRef.current) cancelAnimationFrame(tailRef.current);
      tailRef.current = 0;
      const g = glRef.current;
      for (const gg of groups.values()) freeGroup(g, gg);
      groups.clear();
      layoutKeyRef.current = "";
      glRef.current = null;
      if (g && !gl.isContextLost()) destroyGl(g);
      // Free the context now rather than at GC (browsers cap live WebGL contexts), but only
      // once the canvas has really left the page: StrictMode and fast remounts reuse this
      // canvas, and a lost context can't be set up again.
      window.setTimeout(() => {
        if (!canvas.isConnected) gl.getExtension("WEBGL_lose_context")?.loseContext();
      }, 0);
    };
  }, []);

  // Album colours from the immersive root, read again whenever the palette changes.
  useEffect(() => {
    const canvas = canvasRef.current;
    const root = canvas?.closest<HTMLElement>(".im-root") ?? null;
    const read = () => {
      const css = root ? getComputedStyle(root) : null;
      colsRef.current = ["--im-a", "--im-b", "--im-c"].map((name) =>
        lift(cssRgb(css?.getPropertyValue(name).trim() ?? "", accentRgb)),
      );
      dirtyRef.current = true;
      drawRef.current();
    };
    read();
    if (!root) return;
    const mo = new MutationObserver(read);
    mo.observe(root, { attributes: true, attributeFilter: ["style", "class", "data-skin"] });
    return () => mo.disconnect();
  }, [accentRgb]);

  // Cursor, in the canvas's own coordinates.
  useEffect(() => {
    const onMove = (e: PointerEvent) => {
      const canvas = canvasRef.current;
      if (!canvas) return;
      const rect = canvas.getBoundingClientRect();
      const m = mouseRef.current;
      m.x = e.clientX - rect.left;
      m.y = e.clientY - rect.top;
      if (!m.has || m.str === 0) {
        m.sx = m.x;
        m.sy = m.y;
      }
      m.has = true;
      m.at = performance.now();
      kick();
    };
    window.addEventListener("pointermove", onMove);
    return () => window.removeEventListener("pointermove", onMove);
  }, [kick]);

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
      layoutKeyRef.current = "";
      dirtyRef.current = true;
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
    <div className="kl-dust-root">
      <canvas ref={canvasRef} aria-hidden="true" />
      {noGl && group && (
        <div
          className="kl-dust-fallback"
          aria-hidden="true"
          style={
            {
              fontFamily: preset.font,
              fontWeight: preset.heavy,
              fontStyle: preset.italic ? "italic" : "normal",
              letterSpacing: preset.tracking,
              "--kl-dust-accent": accent,
            } as CSSProperties
          }
        >
          {stack.map((i) => {
            const raw = words[i].text;
            return (
              <span
                key={i}
                className={`kl-dust-word${i === active || lineMode ? " is-active" : ""}${isIndic(raw) ? " is-indic" : ""}`}
                style={{ "--kl-dust-tier": lineMode ? 1 : tierOf(raw) } as CSSProperties}
              >
                {shown(raw, preset.upper)}
              </span>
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
