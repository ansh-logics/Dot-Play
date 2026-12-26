import { useEffect, useLayoutEffect, useRef, useState, type RefObject } from "react";
import { usePresence } from "motion/react";

/**
 * How things open and close, in one place: three sizes, a few curves. Closing is always quicker
 * than opening, and anything can turn round halfway. The reasons are in
 * docs/desktop-motion-study.md.
 */

/** Milliseconds, by the size of what moves. */
export const MOTION_MS = {
  /** Pages, menus, search suggestions, the command palette. */
  small: { in: 140, out: 100 },
  /** Dialogs, toasts, the first page at launch. */
  medium: { in: 240, out: 160 },
  /** The full player. */
  large: { in: 420, out: 320 },
} as const;

export const EASE = {
  /** Anything that appears. */
  arrive: "cubic-bezier(0.22, 1, 0.36, 1)",
  /** The full player and its cover, opening… */
  travel: "cubic-bezier(0.3, 0, 0, 1)",
  /** …and closing. It starts gently, while the player is still fading out on top of it. */
  back: "cubic-bezier(0.5, 0, 0.1, 1)",
} as const;

/** With Reduce motion on nothing moves: it fades, for this long at most. */
export const REDUCED_MS = 120;

export function prefersReducedMotion(): boolean {
  return typeof window !== "undefined" && Boolean(window.matchMedia?.("(prefers-reduced-motion: reduce)").matches);
}

/** An animation starts on the next frame, so it ends this much later than its length says. */
const ONE_FRAME_MS = 17;

/** The last animation `glide` started on each element. */
const running = new WeakMap<Element, Animation>();

/**
 * Animates `el` to `to`. Left without a `from`, it starts from however the element looks at this
 * moment, so a move that turns round halfway never jumps.
 */
export function glide(el: HTMLElement, to: Keyframe, options: KeyframeAnimationOptions, from?: Keyframe): Animation {
  const now = getComputedStyle(el) as unknown as Record<string, string>;
  const start = from ?? Object.fromEntries(Object.keys(to).map((name) => [name, now[name]]));
  const animation = el.animate([start, to], options);
  running.get(el)?.cancel();
  running.set(el, animation);
  return animation;
}

export interface AppearMotion {
  size: keyof typeof MOTION_MS;
  /** The transform it comes in from. Left out, it only fades. */
  from?: string;
  /** The transform it leaves towards. Left out, it only fades. */
  to?: string;
}

/** One entry per kind of thing that opens. Never a scale on a glass surface: it measures itself as it opens. */
export const APPEAR = {
  dialog: { size: "medium", from: "translateY(8px) scale(0.96)", to: "scale(0.98)" },
  palette: { size: "small", from: "translateY(8px) scale(0.96)", to: "scale(0.98)" },
  toast: { size: "medium", from: "translateY(10px)", to: "translateY(6px)" },
  songMenu: { size: "small", from: "translateY(-4px)" },
  /** Opens downwards, out of what it belongs to. */
  dropDown: { size: "small", from: "translateY(-4px)", to: "translateY(-4px)" },
  /** Opens upwards. */
  popUp: { size: "small", from: "translateY(4px)", to: "translateY(4px)" },
} satisfies Record<string, AppearMotion>;

/**
 * Plays `motion` on `ref` when it is added, and backwards when the AnimatePresence around it
 * takes it away. `dimRef` (a dialog's dark backdrop) only fades. Returns true while it is
 * closing: the caller marks it `data-leaving`, so clicks and Esc go to what is underneath.
 */
export function useAppear(
  ref: RefObject<HTMLElement | null>,
  motion: AppearMotion,
  dimRef?: RefObject<HTMLElement | null>,
): boolean {
  const [isPresent, safeToRemove] = usePresence();
  const removeRef = useRef(safeToRemove);
  const motionRef = useRef(motion);
  useLayoutEffect(() => {
    removeRef.current = safeToRemove;
    motionRef.current = motion;
  });

  const opened = useRef(false);
  useLayoutEffect(() => {
    const el = ref.current;
    const dim = dimRef?.current;
    const { size, from = "none", to = "none" } = motionRef.current;
    const still = prefersReducedMotion();
    if (isPresent) {
      const isNew = !opened.current;
      opened.current = true;
      const options = { duration: still ? REDUCED_MS : MOTION_MS[size].in, easing: EASE.arrive };
      const start = isNew ? { opacity: 0, transform: still ? "none" : from } : undefined;
      if (el) glide(el, { opacity: 1, transform: "none" }, options, start);
      if (dim) glide(dim, { opacity: 1 }, options, isNew ? { opacity: 0 } : undefined);
      return;
    }
    const duration = still ? Math.min(REDUCED_MS, MOTION_MS[size].out) : MOTION_MS[size].out;
    // Held at the end until React takes it out of the page.
    const options = { duration, easing: "linear", fill: "forwards" } as const;
    if (el) glide(el, { opacity: 0, transform: still ? "none" : to }, options);
    if (dim) glide(dim, { opacity: 0 }, options);
    // A timer, not the animation's end: animations stand still while the window is hidden.
    const timer = window.setTimeout(() => removeRef.current?.(), duration + ONE_FRAME_MS);
    return () => window.clearTimeout(timer);
  }, [isPresent, ref, dimRef]);

  return !isPresent;
}

/** The name `usePageMotion` knows the "loading…" view by, whatever is on its way. */
export const PAGE_LOADING = "loading";

/**
 * Fades the page in when `page` changes. A new page also rises a little; the loading view and a
 * page reached by going back only fade. The old page goes at once, so a click never waits.
 */
export function usePageMotion(ref: RefObject<HTMLElement | null>, page: string, wentBackRef: RefObject<boolean>): void {
  const shown = useRef(page);
  useLayoutEffect(() => {
    if (shown.current === page) return;
    shown.current = page;
    const rises = page !== PAGE_LOADING && !wentBackRef.current && !prefersReducedMotion();
    if (page !== PAGE_LOADING) wentBackRef.current = false;
    const el = ref.current;
    if (!el) return;
    // A page that is there before the last fade has ended carries it on, instead of blinking.
    const midway = running.get(el)?.playState === "running";
    glide(
      el,
      { opacity: 1, transform: "none" },
      { duration: prefersReducedMotion() ? REDUCED_MS : MOTION_MS.small.in, easing: EASE.arrive },
      midway ? undefined : { opacity: 0, transform: rises ? "translateY(8px)" : "none" },
    );
  }, [page, ref, wentBackRef]);
}

/** True while `open`, and for `ms` after, so what is inside stays drawn while its box closes. */
export function useLinger(open: boolean, ms: number): boolean {
  const [lingers, setLingers] = useState(open);
  if (open && !lingers) setLingers(true);
  useEffect(() => {
    if (open) return;
    const timer = window.setTimeout(() => setLingers(false), ms);
    return () => window.clearTimeout(timer);
  }, [open, ms]);
  return open || lingers;
}
