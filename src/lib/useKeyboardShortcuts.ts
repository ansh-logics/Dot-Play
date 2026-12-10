import { useEffect, useEffectEvent } from "react";

interface KeyboardShortcutOptions {
  /** Closes the top-most popup; returns false when there was nothing to close. */
  onEscape: () => boolean;
  onTogglePlayPause: () => void;
  onSeekRelative: (seconds: number) => void;
  /** Returns false when nothing is playing, so the key is left alone. */
  onToggleNowPlaying: () => boolean;
  onFocusSearch: () => void;
  onOpenImmersive: () => void;
  onShowShortcuts: () => void;
  onNext: () => void;
  onPrevious: () => void;
  /** Volume up or down by this many points out of 100. */
  onVolumeStep: (delta: number) => void;
  onToggleMute: () => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onToggleLike: () => void;
  /** Back and forward through the pages opened, like a browser. */
  onGoBack: () => void;
  onGoForward: () => void;
}

const isTyping = (target: EventTarget | null) => {
  if (!(target instanceof HTMLElement)) return false;
  const tag = target.tagName.toLowerCase();
  return (
    tag === "input" ||
    tag === "textarea" ||
    target.isContentEditable ||
    target.getAttribute("role") === "textbox"
  );
};

/**
 * In-window shortcuts: Space play/pause, ←/→ seek 5 s, N/P next and previous, Shift+↑/↓ volume,
 * M mute, S shuffle, R repeat, H like, ⌘[ and ⌘] back and forward, F Now Playing, I immersive mode,
 * / search, ? the shortcut list, Esc back one step. The full list is in lib/shortcuts.ts. Playback keys are ignored while typing.
 */
export function useKeyboardShortcuts(options: KeyboardShortcutOptions) {
  const handleKeyDown = useEffectEvent((e: KeyboardEvent) => {
    if (e.key === "Escape" && options.onEscape()) {
      e.preventDefault();
      return;
    }
    // Typing, or a key a focused control (e.g. the Top Picks carousel) already handled.
    if (isTyping(e.target) || e.defaultPrevented) return;

    // A letter with ⌘, Ctrl or Alt belongs to the system (⌘R, ⌘M, ⌘H…), never to these.
    const plain = !e.metaKey && !e.ctrlKey && !e.altKey;
    const letter = plain ? e.key.toLowerCase() : "";

    if ((e.metaKey || e.ctrlKey) && !e.altKey && (e.key === "[" || e.key === "]")) {
      e.preventDefault();
      if (e.key === "[") options.onGoBack();
      else options.onGoForward();
    } else if (plain && e.shiftKey && (e.key === "ArrowUp" || e.key === "ArrowDown")) {
      e.preventDefault();
      options.onVolumeStep(e.key === "ArrowUp" ? 5 : -5);
    } else if (letter === "n") {
      e.preventDefault();
      options.onNext();
    } else if (letter === "p") {
      e.preventDefault();
      options.onPrevious();
    } else if (letter === "m") {
      e.preventDefault();
      options.onToggleMute();
    } else if (letter === "s") {
      e.preventDefault();
      options.onToggleShuffle();
    } else if (letter === "r") {
      e.preventDefault();
      options.onCycleRepeat();
    } else if (letter === "h") {
      e.preventDefault();
      options.onToggleLike();
    } else if (e.code === "Space") {
      // A control reached with Tab gets Space as usual (keyboard users press buttons with it);
      // a mouse click doesn't leave a visible focus ring, so Space still plays and pauses then.
      const target = e.target as HTMLElement | null;
      if (target?.matches?.("button, [role='button'], [role='switch'], [role='checkbox'], a[href]") && target.matches(":focus-visible")) return;
      e.preventDefault();
      options.onTogglePlayPause();
    } else if (e.key === "ArrowLeft") {
      e.preventDefault();
      options.onSeekRelative(-5);
    } else if (e.key === "ArrowRight") {
      e.preventDefault();
      options.onSeekRelative(5);
    } else if (e.key.toLowerCase() === "f" && !e.metaKey && !e.ctrlKey && !e.altKey) {
      if (options.onToggleNowPlaying()) e.preventDefault();
    } else if (e.key.toLowerCase() === "i" && !e.metaKey && !e.ctrlKey && !e.altKey) {
      e.preventDefault();
      options.onOpenImmersive();
    } else if (e.key === "?") {
      e.preventDefault();
      options.onShowShortcuts();
    } else if (e.key === "/") {
      e.preventDefault();
      options.onFocusSearch();
    }
  });

  useEffect(() => {
    const listener = (e: KeyboardEvent) => handleKeyDown(e);
    window.addEventListener("keydown", listener);
    return () => window.removeEventListener("keydown", listener);
  }, []);
}
