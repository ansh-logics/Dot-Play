import { useLayoutEffect, useRef, type RefObject } from "react";
import { usePresence } from "motion/react";
import { EASE, MOTION_MS, REDUCED_MS, glide, prefersReducedMotion } from "../../lib/motion";
import { cachedArtworkPalette } from "../../lib/useArtworkPalette";
import { centredOn, fullPanel, panelTransforms, pictureIn, type Box } from "./growGeometry";
import "./growPlayer.css";

/**
 * The full player grows out of the small one, and shrinks back into it.
 *
 * The player itself only fades. What grows is a plain panel in its colour, behind it, while a
 * copy of the cover flies in front of it from the small player to its place. Only transforms and
 * opacity move: every web view runs those apart from the page, so a busy app doesn't make them
 * stutter (an animated clip-path would, in WebKit). Turning round halfway starts from wherever
 * everything is at that moment.
 */

const SMALL_PLAYER = ".player-pill, .sidebar-player-card";
/** The vinyl player's small cover is a record, and its big one too: neither flies. */
const SMALL_COVER = ".player-pill-art, .sidebar-artwork-container:not(.is-vinyl)";
/** What cuts the big cover into shape, in each player style that has a big cover. */
const BIG_COVER =
  ".sigp-cover-clip, .scp-art, .orb-cover, .wav-cover, .np-art-wrap:has(> .np-art), .flow-card.is-front .flow-card-screen";

/** The panel's corners, for a small player that has square ones. */
const MIN_RADIUS = 16;
/** A move that turns round takes its share of the time, but never less than this of it. */
const SHORTEST_TURN = 0.4;
/** The cover is as good as there (99.8%): the real one takes over. */
const LANDED = 0.92;
const LANDING_MS = 120;
/** How long a copy that has landed waits for the player's own cover to load. */
const PICTURE_CHECK_MS = 60;
const PICTURE_CHECKS = 20;
const ONE_FRAME_MS = 17;

/** One thing that moves, and the transforms that put it at the small player and in the player. */
interface Piece {
  el: HTMLElement;
  shut: string;
  open: string;
}

interface Flight {
  box: HTMLElement;
  /** The two cuts of the picture. */
  small: HTMLElement;
  big: HTMLElement;
  /** The small player's cover, unseen while its copy is away. */
  from: HTMLElement;
}

interface Layers {
  under: HTMLElement;
  dim: HTMLElement;
  panel: HTMLElement;
  pieces: Piece[];
  flight: Flight | null;
}

function layer(className: string, parent?: HTMLElement): HTMLElement {
  const el = document.createElement("div");
  el.className = className;
  parent?.append(el);
  return el;
}

function onScreen(el: Element): boolean {
  const { width, height, bottom, right } = el.getBoundingClientRect();
  return width > 0 && height > 0 && bottom > 0 && right > 0;
}

/** One flat colour close to what the player has behind it. */
function playerColour(root: HTMLElement): string {
  const look = getComputedStyle(root);
  if (root.dataset.skin === "signature") return look.backgroundColor;
  const own = look.getPropertyValue("--np-grow-colour");
  if (own) return own;
  // The song's colours, blended the way .np-backdrop-colour lays them over one another.
  const song = root.querySelector(".np-backdrop-colour.is-ready");
  if (!song) return "#121216";
  const colours = getComputedStyle(song);
  const [c0, c1, c2, c3, base] = ["c0", "c1", "c2", "c3", "base"].map((name) => colours.getPropertyValue(`--np-${name}`));
  const mix = (a: string, b: string, share = 50) => `color-mix(in srgb, ${a} ${share}%, ${b})`;
  const blend = mix(mix(mix(c0, c1), mix(c2, c3)), base, 82);
  return root.dataset.skin === "vinyl" ? mix(blend, "#000", 72) : blend;
}

/** The cover's corners: its own, or those of the card it fills, where they share one. */
function cornersOf(cover: HTMLElement, box: Box): string {
  const own = getComputedStyle(cover);
  const card = cover.closest<HTMLElement>(".scp-stage");
  const cut = card && getComputedStyle(card);
  const edge = card?.getBoundingClientRect();
  const shares = (a: number, b: number) => Math.abs(a - b) < 1;
  return (["TopLeft", "TopRight", "BottomRight", "BottomLeft"] as const)
    .map((corner) => {
      const inCorner =
        edge &&
        (corner.startsWith("Top") ? shares(box.top, edge.top) : shares(box.top + box.height, edge.bottom)) &&
        (corner.endsWith("Left") ? shares(box.left, edge.left) : shares(box.left + box.width, edge.right));
      return (inCorner && cut ? cut : own)[`border${corner}Radius` as const];
    })
    .join(" ");
}

/** A picture as wide as `width`, in the middle of what holds it. */
function pictureOf(source: HTMLImageElement, width: number): HTMLImageElement {
  const img = document.createElement("img");
  img.alt = "";
  img.decoding = "sync";
  img.referrerPolicy = "no-referrer";
  img.crossOrigin = source.crossOrigin;
  img.src = source.currentSrc || source.src;
  img.style.width = `${width}px`;
  return img;
}

/** The copy of the cover that flies, or null when there is no cover at one of the two ends. */
function buildFlight(root: HTMLElement, from: HTMLElement | null, opening: boolean): { flight: Flight; piece: Piece } | null {
  const cover = root.querySelector<HTMLElement>(BIG_COVER);
  const smallImg = from?.querySelector("img");
  const bigImg = Array.from(cover?.querySelectorAll<HTMLImageElement>("img") ?? []).at(-1);
  // Opening, the player's own cover may still be loading. The small player's is the same picture.
  const source = [opening ? smallImg : bigImg, smallImg].find((img) => img?.complete && img.naturalWidth > 0);
  if (!from || !smallImg || !cover || !source || !onScreen(from) || !onScreen(cover)) return null;
  // Faded out behind the open queue: it has nowhere to be seen leaving from.
  if (cover.closest("main[aria-hidden='true']")) return null;

  const natural = { width: source.naturalWidth, height: source.naturalHeight };
  const start = from.getBoundingClientRect();
  const end = cover.getBoundingClientRect();
  // Laid out at the cover's own size: the Flow cards are drawn scaled.
  const drawn = end.width / cover.offsetWidth;
  const smallWidth = pictureIn(smallImg.getBoundingClientRect(), natural).width;
  const bigWidth = bigImg
    ? pictureIn(bigImg.getBoundingClientRect(), natural).width / drawn
    : pictureIn({ width: cover.offsetWidth, height: cover.offsetHeight }, natural).width *
      (cachedArtworkPalette(source.currentSrc)?.zoom ?? 1);
  const scale = smallWidth / bigWidth;

  const box = layer("np-fly");
  const mover = layer("np-fly-cover", box);
  const width = cover.offsetWidth;
  const height = cover.offsetHeight;
  const laidOut = { left: end.left + (end.width - width) / 2, top: end.top + (end.height - height) / 2, width, height };
  Object.assign(mover.style, {
    left: `${laidOut.left}px`,
    top: `${laidOut.top}px`,
    width: `${width}px`,
    height: `${height}px`,
  });

  const big = layer("np-fly-look", mover);
  Object.assign(big.style, { width: "100%", height: "100%", borderRadius: cornersOf(cover, end) });
  const cut = layer("", big);
  cut.style.clipPath = getComputedStyle(cover).clipPath;
  cut.append(pictureOf(source, bigWidth));

  const small = layer("np-fly-look", mover);
  const radius = getComputedStyle(from).borderTopLeftRadius;
  Object.assign(small.style, {
    width: `${start.width / scale}px`,
    height: `${start.height / scale}px`,
    borderRadius: radius.endsWith("%") ? radius : `${parseFloat(radius) / scale}px`,
  });
  small.append(pictureOf(source, bigWidth));

  return {
    flight: { box, small, big, from },
    piece: { el: mover, shut: centredOn(laidOut, start, scale), open: centredOn(laidOut, laidOut, drawn) },
  };
}

/** Everything that moves, in place but not moving yet. Null when no small player is on screen. */
function buildLayers(root: HTMLElement, opening: boolean): Layers | null {
  const smallPlayer = Array.from(document.querySelectorAll<HTMLElement>(SMALL_PLAYER)).find(onScreen);
  if (!smallPlayer) return null;
  const from = smallPlayer.getBoundingClientRect();
  const view = { width: window.innerWidth, height: window.innerHeight };
  const radius = Math.min(
    Math.max(parseFloat(getComputedStyle(smallPlayer).borderTopLeftRadius) || 0, MIN_RADIUS),
    from.height / 2,
  );
  const cover = smallPlayer.querySelector<HTMLElement>(SMALL_COVER);
  const flown = buildFlight(root, cover, opening);

  const under = layer("np-grow");
  under.style.setProperty("--np-grow-colour", playerColour(root));
  under.style.setProperty("--np-grow-radius", `${radius}px`);
  const dim = layer("np-grow-dim", under);
  const panel = layer("np-grow-panel", under);
  const open = panelTransforms(fullPanel(view, radius), radius, view);
  const pieces = panelTransforms(from, radius, view).map((shut, i): Piece => {
    const el = document.createElement("i");
    if (i > 1) el.className = "is-corner";
    panel.append(el);
    return { el, shut, open: open[i] };
  });
  if (flown) pieces.push(flown.piece);

  under.setAttribute("aria-hidden", "true");
  flown?.flight.box.setAttribute("aria-hidden", "true");
  root.before(under);
  if (flown) root.after(flown.flight.box);
  return { under, dim, panel, pieces, flight: flown?.flight ?? null };
}

/** How far open the panel is at this moment, from 0 to 1. */
function openness({ pieces }: Layers): number {
  const { el, shut, open } = pieces[0];
  const [now, a, b] = [getComputedStyle(el).transform, shut, open].map((t) => new DOMMatrixReadOnly(t).d);
  return Math.min(1, Math.max(0, (now - a) / (b - a)));
}

function twoFrames(run: () => void): () => void {
  let frame = requestAnimationFrame(() => {
    frame = requestAnimationFrame(go);
  });
  // No frames come while the window is hidden.
  const timer = window.setTimeout(go, 150);
  function stop() {
    cancelAnimationFrame(frame);
    window.clearTimeout(timer);
  }
  function go() {
    stop();
    run();
  }
  return stop;
}

function createGrow(root: HTMLElement) {
  let layers: Layers | null = null;
  /** The player has been shown: until then it is laid out, but nobody has seen it. */
  let seen = false;
  let stopWaiting = () => {};
  const timers = new Set<number>();
  const later = (ms: number, run: () => void) => void timers.add(window.setTimeout(run, ms));

  const halt = () => {
    stopWaiting();
    timers.forEach((timer) => window.clearTimeout(timer));
    timers.clear();
  };
  const swallowClicks = (ms: number) => {
    root.dataset.busy = "";
    later(ms, () => delete root.dataset.busy);
  };
  const clear = () => {
    layers?.under.remove();
    layers?.flight?.box.remove();
    if (layers?.flight) layers.flight.from.style.opacity = "";
    delete root.dataset.flying;
    layers = null;
  };
  /** The copy is in place: once the player's own cover is there to be seen, it fades away. */
  const land = (checks = PICTURE_CHECKS) => {
    const cover = root.querySelector(BIG_COVER);
    const img = Array.from(cover?.querySelectorAll("img") ?? []).at(-1);
    const ready = img?.complete && img.naturalWidth > 0 && Number(getComputedStyle(img).opacity) > 0.99;
    if (!ready && checks > 0) return later(PICTURE_CHECK_MS, () => land(checks - 1));
    delete root.dataset.flying;
    if (layers?.flight) glide(layers.flight.box, { opacity: 0 }, { duration: LANDING_MS, fill: "forwards" });
    later(LANDING_MS + ONE_FRAME_MS, clear);
  };

  const grow = () => {
    const still = prefersReducedMotion();
    const fresh = !seen;
    seen = true;
    const midway = layers !== null;
    if (!still) layers ??= buildLayers(root, true);
    if (!layers) {
      const duration = still ? REDUCED_MS : MOTION_MS.medium.in;
      glide(root, { opacity: 1 }, { duration, easing: EASE.arrive }, fresh ? { opacity: 0 } : undefined);
      return;
    }
    const time = MOTION_MS.large.in * (midway ? Math.max(SHORTEST_TURN, 1 - openness(layers)) : 1);
    const { dim, panel, pieces, flight } = layers;
    for (const { el, shut, open } of pieces) {
      glide(el, { transform: open }, { duration: time, easing: EASE.travel, fill: "both" }, midway ? undefined : { transform: shut });
    }
    const hidden = midway ? undefined : { opacity: 0 };
    glide(dim, { opacity: 1 }, { duration: time * 0.6, fill: "both" }, hidden);
    glide(panel, { opacity: 1 }, { duration: time * 0.2, fill: "both" }, hidden);
    glide(root, { opacity: 1 }, { duration: time * 0.38, delay: time * 0.4, fill: "backwards" }, fresh ? { opacity: 0 } : undefined);
    if (flight) {
      flight.from.style.opacity = "0";
      root.dataset.flying = "";
      if (midway) glide(flight.box, { opacity: 1 }, { duration: time * 0.2, fill: "both" });
      // The big cut comes up under the small one, which then goes: all while the cover is fastest.
      glide(flight.big, { opacity: 1 }, { duration: time * 0.22, fill: "both" }, hidden);
      glide(flight.small, { opacity: 0 }, { duration: time * 0.2, delay: time * 0.16, fill: "both" }, midway ? undefined : { opacity: 1 });
      later(time * LANDED, land);
    } else {
      later(time + ONE_FRAME_MS, clear);
    }
  };

  return {
    open() {
      halt();
      swallowClicks(300);
      if (seen) return grow();
      // Unseen for two frames, so laying it out and painting it is over before anything moves.
      glide(root, { opacity: 0 }, { duration: 1000 }, { opacity: 0 });
      stopWaiting = twoFrames(grow);
    },

    close(done: () => void) {
      halt();
      swallowClicks(200);
      if (!seen) return done();
      const still = prefersReducedMotion();
      const midway = layers !== null;
      if (!still) layers ??= buildLayers(root, false);
      if (!layers) {
        const duration = still ? REDUCED_MS : MOTION_MS.medium.out;
        glide(root, { opacity: 0 }, { duration, fill: "forwards" });
        return later(duration + ONE_FRAME_MS, done);
      }
      const time = MOTION_MS.large.out * (midway ? Math.max(SHORTEST_TURN, openness(layers)) : 1);
      const { dim, panel, pieces, flight } = layers;
      for (const { el, shut, open } of pieces) {
        glide(el, { transform: shut }, { duration: time, easing: EASE.back, fill: "both" }, midway ? undefined : { transform: open });
      }
      const shown = midway ? undefined : { opacity: 1 };
      glide(root, { opacity: 0 }, { duration: time * 0.28, fill: "forwards" });
      glide(dim, { opacity: 0 }, { duration: time, fill: "both" }, shown);
      glide(panel, { opacity: 0 }, { duration: time * 0.28, delay: time * 0.72, fill: "both" }, shown);
      if (flight) {
        flight.from.style.opacity = "0";
        // The copy comes up over the player's own cover, and over the buttons on it.
        glide(flight.box, { opacity: 1 }, { duration: time * 0.15, fill: "both" }, midway ? undefined : { opacity: 0 });
        glide(flight.small, { opacity: 1 }, { duration: time * 0.16, delay: time * 0.22, fill: "both" }, midway ? undefined : { opacity: 0 });
        glide(flight.big, { opacity: 0 }, { duration: time * 0.2, delay: time * 0.36, fill: "both" }, shown);
      }
      later(time + ONE_FRAME_MS, () => {
        clear();
        done();
      });
    },

    end() {
      halt();
      clear();
      delete root.dataset.busy;
    },
  };
}

/**
 * Plays the move on the player's root when it is added, and backwards when the AnimatePresence
 * around it takes it away. Returns true while it is closing.
 */
export function useGrow(rootRef: RefObject<HTMLElement | null>): boolean {
  const [isPresent, safeToRemove] = usePresence();
  const removeRef = useRef(safeToRemove);
  useLayoutEffect(() => {
    removeRef.current = safeToRemove;
  });

  const growRef = useRef<ReturnType<typeof createGrow> | null>(null);
  useLayoutEffect(() => {
    if (!rootRef.current) return;
    const grow = createGrow(rootRef.current);
    growRef.current = grow;
    return () => grow.end();
  }, [rootRef]);
  useLayoutEffect(() => {
    if (isPresent) growRef.current?.open();
    else growRef.current?.close(() => removeRef.current?.());
  }, [isPresent]);

  return !isPresent;
}
