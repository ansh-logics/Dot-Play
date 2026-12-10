import { useEffect, useEffectEvent } from "react";
import { actionForEvent, eventCombo } from "./keyBindings";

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
  /** Opens or closes the "go to anything" box. */
  onTogglePalette: () => void;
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
 * In-window shortcuts. Which key does what is in lib/keyBindings.ts (the listener can change
 * it in Settings); Esc always goes back one step. Keys are ignored while typing.
 */
export function useKeyboardShortcuts(options: KeyboardShortcutOptions) {
  const handleKeyDown = useEffectEvent((e: KeyboardEvent) => {
    if (e.key === "Escape" && options.onEscape()) {
      e.preventDefault();
      return;
    }
    const action = actionForEvent(e, "app");
    // The "go to anything" box opens from a text field too, as long as its key is one that
    // can't be typed (⌘K, Ctrl+K), and closes with the same key from its own field.
    if (action === "palette" && !e.defaultPrevented && (!isTyping(e.target) || e.metaKey || e.ctrlKey)) {
      e.preventDefault();
      options.onTogglePalette();
      return;
    }
    // Typing, or a key a focused control (e.g. the Top Picks carousel) already handled.
    if (isTyping(e.target) || e.defaultPrevented) return;
    if (!action) return;

    if (eventCombo(e) === "Space") {
      // A control reached with Tab gets Space as usual (keyboard users press buttons with it);
      // a mouse click doesn't leave a visible focus ring, so Space still works as a shortcut then.
      const target = e.target as HTMLElement | null;
      if (target?.matches?.("button, [role='button'], [role='switch'], [role='checkbox'], a[href]") && target.matches(":focus-visible")) return;
    }
    // Now Playing only opens when something is playing; otherwise the key is left alone.
    if (action === "nowPlaying") {
      if (options.onToggleNowPlaying()) e.preventDefault();
      return;
    }
    e.preventDefault();
    switch (action) {
      case "playPause":
        options.onTogglePlayPause();
        break;
      case "seekBack":
        options.onSeekRelative(-5);
        break;
      case "seekForward":
        options.onSeekRelative(5);
        break;
      case "next":
        options.onNext();
        break;
      case "previous":
        options.onPrevious();
        break;
      case "volumeUp":
        options.onVolumeStep(5);
        break;
      case "volumeDown":
        options.onVolumeStep(-5);
        break;
      case "mute":
        options.onToggleMute();
        break;
      case "shuffle":
        options.onToggleShuffle();
        break;
      case "repeat":
        options.onCycleRepeat();
        break;
      case "like":
        options.onToggleLike();
        break;
      case "goBack":
        options.onGoBack();
        break;
      case "goForward":
        options.onGoForward();
        break;
      case "immersive":
        options.onOpenImmersive();
        break;
      case "search":
        options.onFocusSearch();
        break;
      case "shortcuts":
        options.onShowShortcuts();
        break;
      default:
        break;
    }
  });

  useEffect(() => {
    const listener = (e: KeyboardEvent) => handleKeyDown(e);
    window.addEventListener("keydown", listener);
    return () => window.removeEventListener("keydown", listener);
  }, []);
}
