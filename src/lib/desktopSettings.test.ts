import { describe, expect, it } from "vitest";
import { defaultGlobalKeys, globalKeyProblem, globalKeys, globalShortcutsHint, systemKey } from "./desktopSettings";

describe("globalShortcutsHint", () => {
  it("uses the Mac's key symbols on a Mac", () => {
    const hint = globalShortcutsHint(true, null);
    expect(hint).toContain("⌃⌥Space");
    expect(hint).toContain("⌃⌥N");
    expect(hint).not.toContain("Ctrl");
  });

  it("spells the keys out elsewhere", () => {
    const hint = globalShortcutsHint(false, null);
    expect(hint).toContain("Ctrl+Alt+Space");
    expect(hint).toContain("Ctrl+Alt+P");
  });
});

describe("system-wide keys", () => {
  it("start as Control+Option on a Mac and Ctrl+Alt elsewhere", () => {
    expect(defaultGlobalKeys(true)).toEqual(["Ctrl+Alt+Space", "Ctrl+Alt+N", "Ctrl+Alt+P"]);
    expect(defaultGlobalKeys(false)).toEqual(["Mod+Alt+Space", "Mod+Alt+N", "Mod+Alt+P"]);
    expect(globalKeys(true, null)).toEqual(defaultGlobalKeys(true));
    expect(globalKeys(true, ["Mod+Shift+J", "", "Ctrl+Alt+P"])).toEqual(["Mod+Shift+J", "", "Ctrl+Alt+P"]);
  });

  it("are written the way the system reads them", () => {
    expect(systemKey("Ctrl+Alt+Space", true)).toBe("Control+Alt+Space");
    expect(systemKey("Mod+Shift+J", true)).toBe("Command+Shift+J");
    expect(systemKey("Mod+Alt+N", false)).toBe("Control+Alt+N");
    expect(systemKey("Meta+Alt+ArrowLeft", false)).toBe("Super+Alt+ArrowLeft");
    expect(systemKey("", true)).toBe("");
  });

  it("need a key that typing doesn't use", () => {
    expect(globalKeyProblem("N")).not.toBeNull();
    expect(globalKeyProblem("Shift+N")).not.toBeNull();
    expect(globalKeyProblem("Ctrl+Alt+N")).toBeNull();
    expect(globalKeyProblem("Mod+Shift+J")).toBeNull();
  });

  it("say so in Settings when they are the listener's own", () => {
    expect(globalShortcutsHint(true, ["Mod+Shift+J", "", ""])).toContain("Your own keys");
  });
});
