import type { SignatureMode } from "../../lib/signatureModes";
import { clamp, ease, glide, mix } from "./ease";
import { createMelter } from "./melt";
import { MODES, OUT } from "./modes";
import type { Song } from "./song";
import type { Cover, Draw, Layout } from "./stage";
import type { Picture } from "./useCover";

/** What should be on the screen. */
export interface Wish {
  track: string | null;
  /** The track's cover, once it has loaded. */
  picture: Picture | null;
  song: Song | null;
  name: { title: string; artist: string };
  mode: SignatureMode;
  playing: boolean;
  /** The buttons should be out. */
  hands: boolean;
  /** The system asks for less motion. */
  still: boolean;
  duration: number;
  /** Seconds the lyrics are shifted by (the listener's own correction). */
  offset: number;
  /** The song's position in seconds. */
  time: () => number;
}

interface Scene {
  track: string | null;
  song: Song | null;
  name: Wish["name"];
  mode: SignatureMode;
  cover: Cover;
  draw: Draw;
}

// Seconds.
const CLOSE = 0.4;
const OPEN = 0.9;
const GROW = 0.8;
const HAND = 0.42;
const FADE = 0.5;
/** A jump in the song's time longer than this is a seek. */
const SEEK = 0.7;

/** At most as many pixels as a 4K display has. */
const MOST_PIXELS = 3840 * 2160;
/** Slower than this (seconds a picture, on average), and the picture gets a step less sharp. */
const SLOW = 1 / 45;
const STEP = 0.8;

const coverOf = ({ image, accent, readable }: Picture, under: HTMLCanvasElement | null = null): Cover => ({
  image,
  accent,
  readable,
  under,
  fade: under ? 0 : 1,
});

const toward = (value: number, target: number, step: number) => (value < target ? Math.min(target, value + step) : Math.max(target, value - step));

/**
 * Runs the picture. Whatever changes (another song, another mode, a jump in the song) goes the
 * same way: the shape flows back into the cover, and the new one grows out of it. A new cover
 * grows over the old one from a dot in the middle, which is also how immersive mode opens.
 * `below` is a second canvas under the picture, for the shapes that melt.
 */
export function createShow(canvas: HTMLCanvasElement, below: HTMLCanvasElement, onFrame: (layout: Layout, hand: number, unit: number) => void) {
  const g = canvas.getContext("2d");
  const melt = createMelter(below);
  let wish: Wish | null = null;
  let scene: Scene | null = null;
  let next: { scene: Scene; grown: number } | null = null;
  let layout: Layout | null = null;
  let [here, rush, hand, out, flow, pace, t] = [0, 0, 0, 0, 0, 0, 0];
  let seeking = false;
  let [W, H, unit, density, quality] = [1600, 1000, 1, 1, 1];
  let [raf, last, minute] = [0, 0, 0];
  let timing = { sum: 0, count: 0, before: 0, steps: 0 };

  const prepare = (w: Wish, cover: Cover): Scene => ({
    track: w.track,
    song: w.song,
    name: w.name,
    mode: w.mode,
    cover,
    draw: MODES[w.mode](w.song, W, H, w.name),
  });

  const wake = () => {
    if (raf || !g) return;
    window.clearTimeout(minute);
    last = 0;
    raf = requestAnimationFrame(frame);
  };

  const resize = () => {
    const { clientWidth: width, clientHeight: height } = canvas;
    if (!width || !height) return;
    unit = Math.min(width, height) / 1000;
    W = width / unit;
    H = height / unit;
    density = Math.min(window.devicePixelRatio || 1, Math.sqrt(MOST_PIXELS / (width * height))) * quality;
    canvas.width = Math.round(width * density);
    canvas.height = Math.round(height * density);
    melt?.resize(canvas.width, canvas.height, W, H);
    for (const s of [scene, next?.scene]) if (s) s.draw = MODES[s.mode](s.song, W, H, s.name);
    wake();
  };

  /** Lowers the sharpness a step when the computer can't keep up, and takes it back if that didn't help. */
  const keepUp = (dt: number) => {
    if (timing.steps > 3) return;
    timing.sum += dt;
    if (++timing.count < 90) return;
    const mean = timing.sum / timing.count;
    const { before, steps } = timing;
    if (before && mean > before * 0.85) {
      quality /= STEP;
      timing = { sum: 0, count: 0, before: 0, steps: 9 };
      resize();
    } else if (mean > SLOW) {
      quality *= STEP;
      timing = { sum: 0, count: 0, before: mean, steps: steps + 1 };
      resize();
    } else {
      timing = { sum: 0, count: 0, before: 0, steps };
    }
  };

  const paint = (s: Scene, w: Wish, at: { t: number; out: number; here: number; rush: number }): Layout | null => {
    if (!g) return null;
    g.save();
    const drawn = s.draw({
      g,
      W,
      H,
      t: at.t + w.offset,
      out: at.out,
      here: at.here,
      rush: at.rush,
      hand,
      flow,
      life: w.still ? 0 : 1,
      rest: 1 - ease(pace),
      played: w.duration > 0 ? clamp(at.t / w.duration) : 0,
      cover: s.cover,
      melt,
    });
    g.restore();
    return drawn;
  };

  function frame(now: number) {
    raf = 0;
    const w = wish;
    if (!w || !g) return;
    const gap = last ? (now - last) / 1000 : 0;
    const dt = Math.min(gap || 1 / 60, 0.1);
    last = now;
    if (gap && gap < 0.25 && w.playing) keepUp(gap);

    const live = w.time();
    pace = toward(pace, w.playing ? 1 : 0, dt / 0.8);
    if (!w.still) flow += dt * ease(pace);

    if (!scene && !next && w.picture) next = { scene: prepare(w, coverOf(w.picture)), grown: 0 };
    if (scene) {
      const newTrack = scene.track !== w.track;
      // The clock goes on through a jump: only its small line changes.
      if (!newTrack && !seeking && scene.mode !== "clock" && Math.abs(live - t - (w.playing ? gap : 0)) > SEEK) seeking = true;
      const newMode = scene.mode !== w.mode;
      // Words that arrive while nothing is out need no change to see.
      if (!newTrack && !newMode && scene.song !== w.song && out === 0) scene = prepare(w, scene.cover);
      const leaving = seeking || newTrack || newMode || scene.song !== w.song;
      const before = here;
      here = toward(here, leaving || next ? 0 : 1, dt / (leaving ? CLOSE : OPEN));
      rush = (here - before) / dt;
      hand = toward(hand, w.hands && !newMode ? 1 : 0, dt / HAND);
      if (!leaving) t = live;
      else if (here === 0 && !next && (!newMode || hand === 0)) {
        if (!newTrack) {
          scene = prepare(w, scene.cover);
          seeking = false;
          t = live;
        } else if (w.picture) {
          next = { scene: prepare(w, coverOf(w.picture)), grown: 0 };
          seeking = false;
        }
      }
    }
    if (next) {
      // Songs skipped quickly: this one makes room sooner.
      next.grown += dt / (next.scene.track === w.track ? GROW : GROW / 3);
      if (next.grown >= 1) {
        scene = next.scene;
        next = null;
        here = 0;
        t = live;
      }
    }

    let fading = false;
    for (const s of [scene, next?.scene]) {
      if (!s) continue;
      // The same song with a better picture: it fades in over the first one.
      if (s.track === w.track && w.picture && s.cover.image !== w.picture.image) s.cover = coverOf(w.picture, s.cover.image);
      if (s.cover.fade < 1) {
        s.cover.fade = Math.min(1, s.cover.fade + dt / FADE);
        if (s.cover.fade === 1) s.cover.under = null;
        else fading = true;
      }
    }

    g.setTransform(unit * density, 0, 0, unit * density, 0, 0);
    if (!scene) g.clearRect(0, 0, W, H);
    else {
      out = scene.song ? Math.min(here, OUT[scene.mode](scene.song, t + w.offset)) : 0;
      layout = paint(scene, w, { t, out, here, rush });
    }
    if (next) {
      g.save();
      g.beginPath();
      g.arc(W / 2, H / 2, mix(0, Math.hypot(W, H) / 2 + 4, glide(next.grown)), 0, 7);
      g.clip();
      layout = paint(next.scene, w, { t: live, out: 0, here: 0, rush: 0 });
      g.restore();
    }
    if (layout) onFrame(layout, hand, unit);

    const waiting = scene && scene.track !== w.track && !w.picture;
    const settling = !scene || seeking || (here < 1 && !waiting) || hand !== (w.hands ? 1 : 0);
    const ticking = scene?.mode === "clock" && Date.now() % 60_000 < 2000;
    if (w.playing || pace > 0 || next || fading || settling || ticking) {
      if (scene || next || w.picture) raf = requestAnimationFrame(frame);
    } else if (scene?.mode === "clock") {
      // The music rests, but the time goes on.
      minute = window.setTimeout(wake, 60_010 - (Date.now() % 60_000));
    }
  }

  const observer = new ResizeObserver(resize);
  observer.observe(canvas);
  resize();

  return {
    update(w: Wish) {
      wish = w;
      wake();
    },
    /** How far into the song the line is at this place (in pixels), or null beside the line. */
    lineAt(x: number, y: number): number | null {
      if (!layout) return null;
      const { line, ends } = layout;
      let best = { distance: 28, at: -1 };
      line.points.forEach(([px, py], i) => {
        const distance = Math.hypot(px - x / unit, py - y / unit);
        if (distance < best.distance) best = { distance, at: line.lengths[i] };
      });
      return best.at < 0 ? null : clamp((best.at - ends[0]) / (ends[1] - ends[0]));
    },
    stop() {
      cancelAnimationFrame(raf);
      window.clearTimeout(minute);
      raf = 0;
      wish = null;
      observer.disconnect();
      melt?.stop();
    },
  };
}

export type Show = ReturnType<typeof createShow>;
