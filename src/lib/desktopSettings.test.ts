import { describe, expect, it } from "vitest";
import { globalShortcutsHint } from "./desktopSettings";

describe("globalShortcutsHint", () => {
  it("uses the Mac's key symbols on a Mac", () => {
    const hint = globalShortcutsHint(true);
    expect(hint).toContain("⌃⌥Space");
    expect(hint).toContain("⌃⌥N");
    expect(hint).not.toContain("Ctrl");
  });

  it("spells the keys out elsewhere", () => {
    const hint = globalShortcutsHint(false);
    expect(hint).toContain("Ctrl+Alt+Space");
    expect(hint).toContain("Ctrl+Alt+P");
  });
});
