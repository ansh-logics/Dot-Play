import { useEffect, useState } from "react";
import {
  KEY_ACTIONS,
  comboFor,
  comboKeys,
  comboProblem,
  conflictFor,
  eventCombo,
  isDefaultCombo,
  resetAllCombos,
  resetCombo,
  setCombo,
  useKeyOverrides,
  type KeyAction,
  type KeyActionInfo,
} from "../../lib/keyBindings";
import {
  GLOBAL_KEY_LABELS,
  globalKeyProblem,
  globalKeys,
  setGlobalKeys,
  useChosenGlobalKeys,
  useGlobalShortcutsEnabled,
} from "../../lib/desktopSettings";
import { IS_MAC } from "../../lib/immersive";
import { isTauriEnvironment } from "../../lib/search";

const SCOPES: { scope: KeyActionInfo["scope"]; title: string }[] = [
  { scope: "app", title: "Everywhere" },
  { scope: "nowPlaying", title: "Now Playing" },
];

/** One of the three system-wide keys, by its place in the list. */
type GlobalSlot = `global-${number}`;
const globalSlot = (index: number): GlobalSlot => `global-${index}`;
const slotIndex = (slot: KeyAction | GlobalSlot): number | null => (slot.startsWith("global-") ? Number(slot.slice(7)) : null);

/** Settings → Shortcuts: every shortcut with its key, which the listener can change. */
export function ShortcutSettings() {
  const overrides = useKeyOverrides();
  // The action waiting for a key press, and what the last press was refused for.
  const [recording, setRecording] = useState<KeyAction | GlobalSlot | null>(null);
  const chosenGlobal = useChosenGlobalKeys();
  const globalOn = useGlobalShortcutsEnabled();
  const systemWide = globalKeys(IS_MAC, chosenGlobal);
  const [note, setNote] = useState<string | null>(null);

  useEffect(() => {
    if (!recording) return;
    // Capture on the window, ahead of every other key handler: the press is the new
    // shortcut, not a command. Esc gives up; Backspace takes the key away.
    const onKey = (e: KeyboardEvent) => {
      e.preventDefault();
      e.stopImmediatePropagation();
      if (e.key === "Escape") {
        setRecording(null);
        setNote(null);
        return;
      }
      const slot = slotIndex(recording);
      const clear = e.key === "Backspace" || e.key === "Delete";
      const combo = clear ? "" : eventCombo(e);
      if (combo === null) return;
      if (slot !== null) {
        // A system-wide key: the system has to accept it, so the answer comes back later.
        const problem =
          combo === ""
            ? null
            : (comboProblem(combo) ??
              globalKeyProblem(combo) ??
              (systemWide.some((key, index) => index !== slot && key === combo) ? "Another system-wide key already uses that." : null));
        if (problem) {
          setNote(problem);
          return;
        }
        setRecording(null);
        setNote(null);
        void setGlobalKeys(systemWide.map((key, index) => (index === slot ? combo : key))).then(setNote);
        return;
      }
      const action = recording as KeyAction;
      if (clear) {
        setCombo(action, null);
        setRecording(null);
        setNote(null);
        return;
      }
      const problem = comboProblem(combo);
      if (problem) {
        setNote(problem);
        return;
      }
      const taken = conflictFor(action, combo);
      setCombo(action, combo);
      setRecording(null);
      setNote(taken ? `"${taken.label}" had that key and now has none.` : null);
    };
    window.addEventListener("keydown", onKey, true);
    return () => window.removeEventListener("keydown", onKey, true);
  }, [recording, systemWide]);

  const changed = Object.keys(overrides).length > 0;

  return (
    <>
      {SCOPES.map(({ scope, title }) => (
        <div key={scope} className="settings-section">
          <span className="settings-section-title">{title}</span>
          {KEY_ACTIONS.filter((action) => action.scope === scope).map((action) => {
            const combo = comboFor(action.id, overrides);
            const isRecording = recording === action.id;
            return (
              <div key={action.id} className="settings-row shortcut-row">
                <div className="settings-row-text">
                  <span className="settings-label">{action.label}</span>
                </div>
                <div className="shortcut-row-actions">
                  {!isDefaultCombo(action.id, overrides) && !isRecording && (
                    <button
                      type="button"
                      className="shortcut-reset-btn"
                      onClick={() => {
                        resetCombo(action.id);
                        setNote(null);
                      }}
                    >
                      Reset
                    </button>
                  )}
                  <button
                    type="button"
                    className={`shortcut-key-btn ${isRecording ? "recording" : ""}`}
                    aria-label={`${action.label}: ${combo ? comboKeys(combo).join(" ") : "no key"}. Click to change`}
                    onClick={() => {
                      setNote(null);
                      setRecording(isRecording ? null : action.id);
                    }}
                  >
                    {isRecording ? (
                      <span>Press a key…</span>
                    ) : combo ? (
                      comboKeys(combo).map((key, index) => <kbd key={`${index}-${key}`}>{key}</kbd>)
                    ) : (
                      <span className="shortcut-none">None</span>
                    )}
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      ))}

      {isTauriEnvironment() && (
        <div className="settings-section">
          <span className="settings-section-title">System-wide{globalOn ? "" : " (off)"}</span>
          {GLOBAL_KEY_LABELS.map((label, index) => {
            const combo = systemWide[index];
            const isRecording = recording === globalSlot(index);
            return (
              <div key={label} className="settings-row shortcut-row">
                <div className="settings-row-text">
                  <span className="settings-label">{label}</span>
                </div>
                <div className="shortcut-row-actions">
                  <button
                    type="button"
                    className={`shortcut-key-btn ${isRecording ? "recording" : ""}`}
                    aria-label={`${label}, system-wide: ${combo ? comboKeys(combo).join(" ") : "no key"}. Click to change`}
                    onClick={() => {
                      setNote(null);
                      setRecording(isRecording ? null : globalSlot(index));
                    }}
                  >
                    {isRecording ? (
                      <span>Press a key…</span>
                    ) : combo ? (
                      comboKeys(combo).map((key, at) => <kbd key={`${at}-${key}`}>{key}</kbd>)
                    ) : (
                      <span className="shortcut-none">None</span>
                    )}
                  </button>
                </div>
              </div>
            );
          })}
          <span className="settings-note">
            These work while another app is in front.{" "}
            {globalOn ? "" : "They are off: turn on System-wide playback keys in Connections. "}
            {chosenGlobal && (
              <button type="button" className="shortcut-reset-btn" onClick={() => void setGlobalKeys(null).then(setNote)}>
                Reset these three
              </button>
            )}
          </span>
        </div>
      )}

      <div className="settings-section">
        <span className="settings-note" role="status">
          {note ??
            (recording
              ? "Press the new key. Esc cancels, Backspace leaves it without a key."
              : "Click a key to change it. Esc always goes back one step, and keys do nothing while you type.")}
        </span>
        <div className="settings-row">
          <div className="settings-row-text">
            <span className="settings-label">Reset all shortcuts</span>
            <span className="settings-desc">Every key goes back to the one the app came with.</span>
          </div>
          <button
            type="button"
            className="settings-action-btn"
            disabled={!changed}
            onClick={() => {
              resetAllCombos();
              setRecording(null);
              setNote(null);
            }}
          >
            Reset
          </button>
        </div>
      </div>
    </>
  );
}
