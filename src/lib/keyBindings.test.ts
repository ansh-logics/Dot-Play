import { beforeEach, describe, expect, it } from "vitest";
import {
  actionForCombo,
  actionForEvent,
  comboFor,
  comboKeys,
  comboProblem,
  conflictFor,
  eventCombo,
  getKeyOverrides,
  isDefaultCombo,
  keyHint,
  resetAllCombos,
  resetCombo,
  setCombo,
} from "./keyBindings";

const press = (key: string, mods: Partial<Record<"metaKey" | "ctrlKey" | "altKey" | "shiftKey", boolean>> = {}, code = "") => ({
  key,
  code,
  metaKey: false,
  ctrlKey: false,
  altKey: false,
  shiftKey: false,
  ...mods,
});

beforeEach(() => resetAllCombos());

describe("eventCombo", () => {
  it("names plain keys", () => {
    expect(eventCombo(press("n"), true)).toBe("N");
    expect(eventCombo(press(" ", {}, "Space"), true)).toBe("Space");
    expect(eventCombo(press("ArrowLeft"), true)).toBe("ArrowLeft");
    expect(eventCombo(press("/"), true)).toBe("/");
  });

  it("puts modifiers first, with Mod meaning ⌘ on a Mac and Ctrl elsewhere", () => {
    expect(eventCombo(press("k", { metaKey: true }), true)).toBe("Mod+K");
    expect(eventCombo(press("k", { ctrlKey: true }), false)).toBe("Mod+K");
    expect(eventCombo(press("k", { ctrlKey: true }), true)).toBe("Ctrl+K");
    expect(eventCombo(press("K", { metaKey: true, altKey: true, shiftKey: true }), true)).toBe("Mod+Alt+Shift+K");
    expect(eventCombo(press("r", { metaKey: true }), false)).toBe("Meta+R");
    expect(eventCombo(press("ArrowUp", { shiftKey: true }), true)).toBe("Shift+ArrowUp");
  });

  it("leaves Shift out of a symbol it only helped type", () => {
    expect(eventCombo(press("?", { shiftKey: true }), true)).toBe("?");
    expect(eventCombo(press("[", { metaKey: true }), true)).toBe("Mod+[");
  });

  it("is nothing for a modifier on its own", () => {
    expect(eventCombo(press("Shift", { shiftKey: true }), true)).toBeNull();
    expect(eventCombo(press("Meta", { metaKey: true }), true)).toBeNull();
  });
});

describe("defaults", () => {
  it("answer to the keys the app has always had", () => {
    expect(actionForCombo("Space", "app")).toBe("playPause");
    expect(actionForCombo("N", "app")).toBe("next");
    expect(actionForCombo("Shift+ArrowDown", "app")).toBe("volumeDown");
    expect(actionForCombo("Mod+[", "app")).toBe("goBack");
    expect(actionForCombo("?", "app")).toBe("shortcuts");
    expect(actionForCombo("Mod+K", "app")).toBe("palette");
    expect(actionForCombo("L", "nowPlaying")).toBe("npLyrics");
    expect(actionForCombo("L", "app")).toBeNull();
  });

  it("let Shift+letter fall back to the letter, but not other keys", () => {
    expect(actionForEvent(press("N", { shiftKey: true }), "app")).toBe("next");
    expect(actionForEvent(press("ArrowLeft", { shiftKey: true }), "app")).toBeNull();
    expect(actionForEvent(press("r", { metaKey: true }), "app")).toBeNull();
  });
});

describe("changing a key", () => {
  it("moves the action to the new combo", () => {
    setCombo("next", "J");
    expect(comboFor("next")).toBe("J");
    expect(actionForCombo("J", "app")).toBe("next");
    expect(actionForCombo("N", "app")).toBeNull();
    expect(isDefaultCombo("next")).toBe(false);
  });

  it("takes the combo from the action that had it", () => {
    expect(conflictFor("next", "M")?.id).toBe("mute");
    setCombo("next", "M");
    expect(comboFor("next")).toBe("M");
    expect(comboFor("mute")).toBeNull();
  });

  it("sees a clash with a Now Playing key too", () => {
    expect(conflictFor("mute", "L")?.id).toBe("npLyrics");
  });

  it("can take a key away and give it back", () => {
    setCombo("shuffle", null);
    expect(comboFor("shuffle")).toBeNull();
    expect(actionForCombo("S", "app")).toBeNull();
    resetCombo("shuffle");
    expect(comboFor("shuffle")).toBe("S");
    expect(getKeyOverrides()).toEqual({});
  });

  it("resets one action, pushing out whoever took its key", () => {
    setCombo("next", "J");
    setCombo("mute", "N");
    resetCombo("next");
    expect(comboFor("next")).toBe("N");
    expect(comboFor("mute")).toBeNull();
  });

  it("shows in tooltips, and disappears from them without a key", () => {
    expect(keyHint("nowPlaying")).toBe(" (F)");
    setCombo("nowPlaying", "Shift+G");
    expect(keyHint("nowPlaying")).toMatch(/G\)$/);
    setCombo("nowPlaying", null);
    expect(keyHint("nowPlaying")).toBe("");
  });

  it("resets everything", () => {
    setCombo("next", "J");
    setCombo("mute", null);
    resetAllCombos();
    expect(comboFor("next")).toBe("N");
    expect(comboFor("mute")).toBe("M");
  });
});

describe("what can be bound and how it is shown", () => {
  it("keeps Esc, Enter and Tab for their usual jobs", () => {
    expect(comboProblem("Escape")).toMatch(/Esc/);
    expect(comboProblem("Mod+Enter")).not.toBeNull();
    expect(comboProblem("Tab")).not.toBeNull();
    expect(comboProblem("Mod+K")).toBeNull();
  });

  it("shows keycaps for each system", () => {
    expect(comboKeys("Mod+Shift+K", true)).toEqual(["⌘", "⇧", "K"]);
    expect(comboKeys("Mod+Shift+K", false)).toEqual(["Ctrl", "Shift", "K"]);
    expect(comboKeys("Shift+ArrowUp", true)).toEqual(["⇧", "↑"]);
    expect(comboKeys("Mod++", true)).toEqual(["⌘", "+"]);
    expect(comboKeys("+", true)).toEqual(["+"]);
  });
});
