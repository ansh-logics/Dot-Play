import { getCurrentWindow } from "@tauri-apps/api/window";
import { isTauriEnvironment } from "./search";

/**
 * Lets the drawing rest while nobody is looking. The web view on Windows goes on drawing at the
 * screen's full speed when the window is minimised or behind a game, so the app marks it itself:
 * <html class="is-away"> while another window is in use (the slow backdrops hold still) and
 * "is-minimized" while the window is down (everything does; see styles/base.css).
 */
let minimized = false;

export const isMinimized = (): boolean => minimized;

/** For a loop that draws at most `fps` times a second: the time since it last drew, or null to skip. */
export function frameGate(fps: number) {
  // A little early is on time: a 60 Hz screen's frames are never exactly 16.7 ms apart.
  const gap = 1000 / fps - 2;
  let waited = 0;
  return (dt: number): number | null => {
    waited += dt;
    if (minimized || waited < gap) return null;
    const since = Math.min(waited, 100);
    waited = 0;
    return since;
  };
}

function mark(name: "is-away" | "is-minimized", on: boolean) {
  document.documentElement.classList.toggle(name, on);
}

function setMinimized(on: boolean) {
  minimized = on;
  mark("is-minimized", on);
}

export function watchWindowAway(): void {
  const look = () => {
    // Focus inside the hidden player's frame also "blurs" the page; the document still has it.
    mark("is-away", !document.hasFocus());
    if (document.hasFocus()) setMinimized(false);
    if (!isTauriEnvironment()) return;
    getCurrentWindow().isMinimized().then(setMinimized, () => setMinimized(false));
  };
  window.addEventListener("focus", look);
  window.addEventListener("blur", () => window.setTimeout(look, 0));
  if (isTauriEnvironment()) void getCurrentWindow().onResized(look).catch(() => {});
}
