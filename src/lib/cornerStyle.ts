import { useSyncExternalStore } from "react";

/**
 * Rounded or square corners on the app's two big panels (the sidebar and the page). Rounded is
 * the default; square fills the window edge to edge. Applied as a class on the page root, which
 * base.css turns into a zero corner radius.
 */

const KEY = "dot_rounded_corners_v1";
const SQUARE_CLASS = "square-corners";

function load(): boolean {
  try {
    return typeof localStorage === "undefined" || localStorage.getItem(KEY) !== "0";
  } catch {
    return true;
  }
}

let rounded = load();
const listeners = new Set<() => void>();

function apply(): void {
  if (typeof document !== "undefined") document.documentElement.classList.toggle(SQUARE_CLASS, !rounded);
}

/** Puts the saved corner style on the page; call once at start-up. */
export function applyCornerStyle(): void {
  apply();
}

export function getRoundedCorners(): boolean {
  return rounded;
}

/** Changes the corner style, saves it and applies it straight away. */
export function setRoundedCorners(on: boolean): void {
  rounded = on;
  try {
    if (typeof localStorage !== "undefined") localStorage.setItem(KEY, on ? "1" : "0");
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
  apply();
  listeners.forEach((fn) => fn());
}

export function useRoundedCorners(): boolean {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    getRoundedCorners,
    getRoundedCorners,
  );
}
