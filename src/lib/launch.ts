import { useLayoutEffect } from "react";
import { invoke } from "@tauri-apps/api/core";
import { EASE, glide, MOTION_MS, prefersReducedMotion, REDUCED_MS } from "./motion";
import { isTauriEnvironment } from "./search";

/** The page never stays covered for longer than this, whatever happens to the window. */
const UNCOVER_ANYWAY_MS = 3000;

let launched = false;

/**
 * The app window starts hidden, so nobody watches it fill up (see desktop.rs). When the first
 * page is drawn this asks for the window, and once it is up the page fades in from the colour of
 * the app's frame.
 *
 * What fades is a cover over the page, not the page: glass panels lose what is behind them while
 * anything around them is see-through.
 */
export function useLaunch(): void {
  useLayoutEffect(() => {
    if (launched) return;
    launched = true;
    const cover = document.createElement("div");
    cover.className = "launch-cover";
    (document.querySelector(".music-app-layout") ?? document.body).append(cover);

    let lifted = false;
    const lift = () => {
      if (lifted) return;
      lifted = true;
      const duration = prefersReducedMotion() ? REDUCED_MS : MOTION_MS.medium.in;
      glide(cover, { opacity: 0 }, { duration, easing: EASE.arrive, fill: "forwards" }, { opacity: 1 });
      window.setTimeout(() => cover.remove(), duration + 50);
    };
    const windowIsUp = isTauriEnvironment() ? invoke("main_window_ready") : Promise.resolve();
    windowIsUp.then(lift, lift);
    window.setTimeout(lift, UNCOVER_ANYWAY_MS);
  }, []);
}
