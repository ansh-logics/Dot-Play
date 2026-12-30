import { Monitor } from "lucide-react";
import { setDisplayOn } from "../lib/immersive";
import { SCREEN, type DisplaysState } from "./hooks";

/**
 * One chip per connected display, numbered in order: lit where immersive mode shows, dim
 * where it doesn't. Click to turn a display on or off; the chip with the dot under it is the
 * display you're looking at.
 */
export function DisplayChips({ state }: { state: DisplaysState }) {
  const { displays, off, count } = state;
  return (
    <div className="im-displays-chips" role="group" aria-label="Show on displays">
      <Monitor size={16} className="im-displays-icon" aria-hidden="true" />
      {displays.map((display, index) => {
        const on = !off.has(display.key);
        const here = display.key === SCREEN.screenKey;
        // The last display showing it stays on; ✕ leaves instead.
        const locked = on && count <= 1;
        return (
          <button
            key={display.key}
            type="button"
            aria-pressed={on}
            aria-label={`${display.name}${here ? " (this display)" : ""}`}
            className={`im-display-chip${on ? " is-on" : ""}${here ? " is-here" : ""}`}
            disabled={locked}
            title={`${display.name} · ${display.pixelWidth}×${display.pixelHeight}${here ? " · this display" : ""}\n${
              locked ? "The last display stays on (✕ leaves)" : on ? "Click to stop showing here" : "Click to show here"
            }`}
            onClick={() => setDisplayOn(display.key, index, !on)}
          >
            {index + 1}
          </button>
        );
      })}
    </div>
  );
}
