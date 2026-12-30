import { bell, clamp, ease, knock, mix, TAU } from "./ease";
import { COLUMNS, topsOf } from "./lettering";
import { lastStarted, type SungWord } from "./song";

/**
 * How the ball of Bounce moves. It touches a short word and hops on. A long one carries it: it lands
 * at the beginning, bounces on lower and lower, rolls over the letters as long as the word is sung,
 * and leaps from its end to the next word. The longer the word, the slower all of that goes.
 */

/** Words sung closer together than this share one hop. */
const QUICK = 0.14;
/** The longest hop; before it the ball waits on its word. */
const LONGEST = 0.95;
/** A word sung at least this long carries the ball, if that leaves it this much time on the word. */
const LONG = 0.7;
const SHORTEST_RIDE = 0.26;
/** It rides no faster than this (units a second): on a wide word it lands further in. */
const FASTEST = 950;
/** Gravity: a hop of one second would rise this high. */
const RISE = 900;
/** While nobody sings it hops on the spot, slower and slower (seconds a hop). */
const CALM = [0.75, 1, 1.2, 1.35];
/** How deep the letters give way under it. */
export const DIP = 13;

/** A word on the display: its left edge, how wide it is, and the size of its letters. */
export interface Spot {
  word: SungWord;
  left: number;
  width: number;
  size: number;
}

/** A place the ball lands on. */
export interface Stop extends Spot {
  start: number;
  /** Where it lands and where it leaves. On a long word it rides from one to the other. */
  x: number;
  to: number;
  /** When the ride is over. */
  leave: number;
  /** When it takes off for the next stop. */
  go: number;
  /** It comes here with a slow hop. */
  slow?: boolean;
}

export const rides = (stop: Stop) => stop.leave > stop.start;

/** Where the ball lands, word by word. */
export function landingsOf(spots: Spot[], { r, k, rtl }: { r: number; k: number; rtl: boolean }): Stop[] {
  const touched: Spot[] = [];
  for (const spot of spots) {
    const last = touched[touched.length - 1];
    if (!last || spot.word.start - last.word.start >= QUICK) touched.push(spot);
  }
  return touched.map((spot, i) => {
    const { start, end } = spot.word;
    const middle = spot.left + spot.width / 2;
    const next = touched[i + 1]?.word.start ?? Infinity;
    const sung = Math.min(end, next) - start;
    // The leap off a longer word is a slower one.
    const leave = Math.min(end, next - clamp(sung * 0.28, 0.4, 0.58));
    // It lies on the outer letters, but doesn't hang over the edge.
    const reach = spot.width / 2 - 0.7 * r;
    if (sung < LONG || leave - start < SHORTEST_RIDE || reach < 0.6 * r) return { ...spot, start, x: middle, to: middle, leave: start, go: start };
    const way = rtl ? -1 : 1;
    const to = middle + way * reach;
    return { ...spot, start, x: to - way * Math.min(2 * reach, FASTEST * k * (leave - start)), to, leave, go: leave };
  });
}

/** Fills every wait with slow hops on the spot: before the first word, between words, and after the last one until `end`. */
export function hopsOf(landings: Stop[], end: number): Stop[] {
  const stops: Stop[] = [];
  const touch = (stop: Stop, x: number, start: number, slow: boolean) => stops.push({ ...stop, start, x, to: x, leave: start, slow });
  const wait = (stop: Stop, x: number, from: number, until: number) => {
    const hops: number[] = [];
    let sum = 0;
    for (let next = CALM[0]; sum + next * 0.6 < until - from; next = CALM[Math.min(hops.length, CALM.length - 1)]) {
      hops.push(next);
      sum += next;
    }
    let at = from;
    for (const hop of hops) touch(stop, x, (at += (hop * (until - from)) / sum), true);
  };
  landings.forEach((stop, i) => {
    const before = landings[i - 1];
    if (before) wait(before, before.to, before.leave, stop.start - LONGEST);
    else if (stop.start > 0) {
      const from = Math.min(0, stop.start - LONGEST);
      touch(stop, stop.x, from, false);
      wait(stop, stop.x, from, stop.start - LONGEST);
    }
    stops.push(stop);
  });
  const last = landings[landings.length - 1];
  if (last) wait(last, last.to, last.leave, end);
  // A slow hop begins right away, any other one as late as it can.
  return stops.map((stop, i) => {
    const next = stops[i + 1];
    return { ...stop, go: next ? Math.max(stop.leave, next.slow ? 0 : next.start - LONGEST) : Infinity };
  });
}

/** How far the ride has come, 0 to 1. Like anything that was thrown, the ball gets slower on its way. */
export const riddenAt = (stop: Stop, t: number) => (rides(stop) ? 1 - (1 - clamp((t - stop.start) / (stop.leave - stop.start))) ** 1.35 : 1);
/** Where on its word the ball is. */
export const placeOn = (stop: Stop, t: number) => mix(stop.x, stop.to, riddenAt(stop, t));

/** On a long word everything falls more slowly, as if time went slower there. */
const slowness = (stop: Stop) => (rides(stop) ? clamp(0.6 / (stop.leave - stop.start), 0.25, 1) : 1);

/** After the landing it bounces on, half as long and a quarter as high each time. */
function liftAt(stop: Stop, t: number): number {
  let from = stop.start;
  let time = Math.min(0.3 * (stop.leave - stop.start), 0.42);
  for (let i = 0; i < 3 && time > 0 && t > from; i++) {
    const u = (t - from) / time;
    if (u < 1) return 4 * RISE * slowness(stop) * time * time * u * (1 - u);
    from += time;
    time /= 2;
  }
  return 0;
}

/** How far the letters under it give way: 1 under its weight. They ring a little when it lands and when it leaves. */
export function pressOn(stop: Stop, t: number): number {
  if (!rides(stop) || t <= stop.start) return 0;
  const weight = t < stop.go ? ease((t - stop.start) / 0.05) * (1 - clamp(liftAt(stop, t) / 18)) : 1 - ease((t - stop.go) / 0.1);
  return weight + 0.7 * knock(t - stop.start, 2.6, 0.32) - 0.5 * knock(t - stop.go, 2.6, 0.32);
}

/**
 * How high above the baseline the middle of a ball is when it lies on a word, `x` from the word's
 * left edge. It is never lower than on small letters, so a dash or a comma is no hole.
 */
export function heightOn(tops: ArrayLike<number>, size: number, r: number, x: number): number {
  const column = size / COLUMNS;
  let height = size * 0.5 + r;
  for (let i = Math.max(0, Math.ceil((x - r) / column)); i < tops.length && i * column <= x + r; i++) {
    height = Math.max(height, tops[i] * size + Math.sqrt(Math.max(0, r * r - (i * column - x) ** 2)));
  }
  return height;
}

/** The way over uneven ground, given at even steps of time: it jumps up to what is higher, and falls no faster than gravity allows. */
export const rideOver = (ground: number[], step: number, gravity: number): number[] =>
  ground.map((_, i) => ground.reduce((most, height, j) => Math.max(most, height - 0.5 * gravity * ((i - j) * step) ** 2), -Infinity));

const ways = new WeakMap<Stop, number[]>();
/** How high the ball is on its word at this time, without its little bounces. */
function heightAt(stop: Stop, t: number, r: number): number {
  let way = ways.get(stop);
  const time = stop.leave - stop.start;
  if (!way) {
    const tops = topsOf(stop.word.text);
    const steps = clamp(Math.ceil(time * 60), 0, 240);
    const step = time / Math.max(1, steps);
    const ground = Array.from({ length: steps + 1 }, (_, i) => heightOn(tops, stop.size, r, placeOn(stop, stop.start + i * step) - stop.left));
    ways.set(stop, (way = rideOver(ground, step, 8 * RISE * slowness(stop))));
  }
  const at = time > 0 ? clamp((t - stop.start) / time) * (way.length - 1) : 0;
  const i = Math.floor(at);
  return mix(way[i], way[Math.min(i + 1, way.length - 1)], at - i);
}

export interface Ball {
  x: number;
  y: number;
  /** Half its length and its width, and which way it is stretched. */
  rx: number;
  ry: number;
  turn: number;
  /** How far it has rolled. */
  spin: number;
}

/** The ball at this time. While the music is paused (`rest`) it comes down on its word. */
export function ballAt(stops: Stop[], t: number, { base, r, k, life, rest }: { base: number; r: number; k: number; life: number; rest: number }): Ball {
  const i = Math.max(0, lastStarted(stops, t));
  const a = stops[i];
  const b = stops[i + 1];
  const lying = (stop: Stop, time: number) => base - heightAt(stop, time, r) - 2 + DIP * k * life * pressOn(stop, time);
  const rolled = (time: number) => (placeOn(a, time) - a.x) / r;

  let x = placeOn(a, t);
  let y = lying(a, Math.min(t, a.go)) - liftAt(a, t) * k * life * (1 - rest);
  let spin = rolled(t);
  let [rx, ry, turn] = [r, r, 0];
  if (b && t >= a.go) {
    const time = b.start - a.go;
    const u = clamp((t - a.go) / Math.max(0.05, time));
    const height = (b.slow ? 40 + 85 * time : clamp(RISE * time * time, 60, 280)) * k * life;
    const [from, to] = [y, lying(b, b.start)];
    // In the air it turns on until it is upright again.
    const upright = Math.sign(spin) * Math.ceil((Math.abs(spin) - 1) / TAU) * TAU;
    const fall = to - from - 4 * height * (1 - 2 * u);
    const speed = Math.min(1, Math.hypot(b.x - a.to, fall) / 1500) * (1 - rest);
    turn = Math.atan2(fall, b.x - a.to);
    rx = r * (1 + 0.24 * speed);
    ry = r * (1 - 0.17 * speed);
    const near = u < 0.5 ? 0 : 1;
    x = mix(mix(a.to, b.x, u), near ? b.x : a.to, rest);
    y = mix(mix(from, to, u) - 4 * height * u * (1 - u), near ? to : from, rest);
    spin = mix(mix(spin, upright, u), near ? upright : spin, rest);
  }

  // It gives a little where it lands, less after a slow hop and least where a long word catches it, but it always stays a ball.
  let [close, depth] = [0, 0];
  const squeeze = (at: number, width: number, most: number) => {
    const now = bell(t - at, width);
    if (now * most > close * depth) [close, depth] = [now, most];
  };
  for (const stop of b ? [a, b] : [a]) {
    if (rides(stop)) {
      squeeze(stop.start, 0.06, 0.4);
      squeeze(stop.go, 0.08, 0.35);
    } else squeeze(stop.start, stop.slow ? 0.1 : 0.055, stop.slow ? 0.45 : 0.65);
  }
  close *= life * (1 - rest);
  if (close > 0.02) {
    turn *= 1 - close;
    rx = mix(rx, r * (1 + 0.32 * depth), close);
    ry = mix(ry, r * (1 - 0.34 * depth), close);
    y += (r - ry) * close;
  }
  return { x, y, rx, ry, turn, spin: spin * life };
}
