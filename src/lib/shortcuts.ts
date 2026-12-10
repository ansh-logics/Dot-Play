import { IS_MAC } from "./immersive";
import { KEY_ACTIONS, comboFor, comboKeys, type KeyActionInfo, type KeyOverrides } from "./keyBindings";

export interface ShortcutGroup {
  title: string;
  items: Array<{ keys: string[]; label: string }>;
}

/** The rows for the actions of one scope, with the keys they answer to now. One without a key is left out. */
function rowsFor(scope: KeyActionInfo["scope"], changes: KeyOverrides): ShortcutGroup["items"] {
  return KEY_ACTIONS.filter((action) => action.scope === scope).flatMap((action) => {
    const combo = comboFor(action.id, changes);
    return combo ? [{ keys: comboKeys(combo), label: action.label }] : [];
  });
}

/** Every keyboard shortcut, grouped by where it works. Support (and the ? key) shows these. */
export const shortcutGroups = (changes: KeyOverrides): ShortcutGroup[] => [
  {
    title: "EVERYWHERE",
    items: [
      ...rowsFor("app", changes),
      { keys: ["Esc"], label: "Back one step: close, then Home, then minimise (full screen stops at Home)" },
    ],
  },
  {
    title: "NOW PLAYING",
    items: [...rowsFor("nowPlaying", changes), { keys: ["Esc"], label: "Close" }],
  },
  {
    title: "IMMERSIVE MODE",
    items: [
      { keys: ["Space"], label: "Play / pause" },
      { keys: ["←", "→"], label: "Previous / next song" },
      { keys: ["V"], label: "Switch this display: clock, lyrics, artwork" },
      { keys: ["1", "–", "9"], label: "Show or hide on display 1 to 9" },
      { keys: ["Esc"], label: "Back to the app, with the player open" },
    ],
  },
  // F while minimised uses a macOS key monitor (src-tauri/src/shortcuts.rs).
  ...(IS_MAC
    ? [{ title: "WHILE MINIMISED", items: [{ keys: ["F"], label: "Bring the window back with the player open" }] }]
    : []),
];
