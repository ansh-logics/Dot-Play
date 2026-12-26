import { useLayoutEffect } from "react";
import { EASE, glide, MOTION_MS, prefersReducedMotion, REDUCED_MS } from "./motion";

let launched = false;

/**
 * When the first page is drawn it fades in from the colour of the app's frame.
 *
 * What fades is a cover over the page, not the page: glass panels lose what is behind them while
 * anything around them is see-through.
 *
 * The window itself is there from the start. Hidden until the page was ready, it stayed empty for
 * good whenever that took longer than the wait (test builds of 2.1, on Linux and Intel Macs).
 */
export function useLaunch(): void {
  useLayoutEffect(() => {
    if (launched) return;
    launched = true;
    const cover = document.createElement("div");
    cover.className = "launch-cover";
    (document.querySelector(".music-app-layout") ?? document.body).append(cover);
    const duration = prefersReducedMotion() ? REDUCED_MS : MOTION_MS.medium.in;
    glide(cover, { opacity: 0 }, { duration, easing: EASE.arrive, fill: "forwards" }, { opacity: 1 });
    // A timer, not the animation's end: animations stand still while the window is hidden.
    window.setTimeout(() => cover.remove(), duration + 50);
  }, []);
}
