import { useEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { Moon, Sun } from "lucide-react";

export type Theme = "light" | "dark";

const STORAGE_KEY = "dm-site-theme";
/** Sent on window when the theme changes, so other parts (the Android phones) can follow. */
export const THEME_EVENT = "dm-theme";

/** The theme the page shows now: the visitor's choice, or their system's. */
export function currentTheme(): Theme {
  if (typeof document === "undefined") return "light";
  const chosen = document.documentElement.dataset.theme;
  if (chosen === "light" || chosen === "dark") return chosen;
  return window.matchMedia?.("(prefers-color-scheme: light)").matches ? "light" : "dark";
}

/**
 * Light / dark switch. The new theme spreads from the button as a growing circle (a view
 * transition, as in Magic UI's animated theme toggler); browsers without view transitions, and
 * visitors who prefer less motion, get the switch at once. The choice is remembered; a small
 * script in index.html applies it before the page paints.
 */
export function ThemeToggle() {
  const ref = useRef<HTMLButtonElement>(null);
  const [theme, setTheme] = useState<Theme>("dark");

  useEffect(() => {
    setTheme(currentTheme());
    // Until the visitor picks a theme, the page follows their system, and so does the button.
    const system = window.matchMedia("(prefers-color-scheme: light)");
    const follow = () => {
      if (document.documentElement.dataset.theme) return;
      const next = currentTheme();
      setTheme(next);
      window.dispatchEvent(new CustomEvent(THEME_EVENT, { detail: next }));
    };
    system.addEventListener("change", follow);
    return () => system.removeEventListener("change", follow);
  }, []);

  const toggle = async () => {
    const next: Theme = theme === "dark" ? "light" : "dark";
    const apply = () => {
      flushSync(() => setTheme(next));
      document.documentElement.dataset.theme = next;
      try {
        localStorage.setItem(STORAGE_KEY, next);
      } catch {
        // storage unavailable: the choice lasts for this visit
      }
      window.dispatchEvent(new CustomEvent(THEME_EVENT, { detail: next }));
    };

    const button = ref.current;
    const reduce = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
    if (!button || reduce || typeof document.startViewTransition !== "function") {
      apply();
      return;
    }

    await document.startViewTransition(apply).ready;
    const { top, left, width, height } = button.getBoundingClientRect();
    const x = left + width / 2;
    const y = top + height / 2;
    const radius = Math.hypot(Math.max(x, window.innerWidth - x), Math.max(y, window.innerHeight - y));
    document.documentElement.animate(
      { clipPath: [`circle(0px at ${x}px ${y}px)`, `circle(${radius}px at ${x}px ${y}px)`] },
      { duration: 650, easing: "cubic-bezier(0.22, 1, 0.36, 1)", pseudoElement: "::view-transition-new(root)" },
    );
  };

  const label = theme === "dark" ? "Switch to light mode" : "Switch to dark mode";
  return (
    <button
      ref={ref}
      type="button"
      className="btn btn-ghost btn-icon theme-toggle"
      onClick={() => void toggle()}
      aria-label={label}
      title={label}
    >
      {theme === "dark" ? <Sun size={16} /> : <Moon size={16} />}
    </button>
  );
}
