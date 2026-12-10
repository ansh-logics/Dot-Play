import { describe, expect, it } from "vitest";
import { shouldAnnounce } from "./songNotifications";

const song = { videoId: "abc", title: "One More Time" };

describe("shouldAnnounce", () => {
  it("announces only when turned on and the app is in the background", () => {
    expect(shouldAnnounce(true, false, song)).toBe(true);
    expect(shouldAnnounce(false, false, song)).toBe(false);
    expect(shouldAnnounce(true, true, song)).toBe(false);
  });

  it("never announces nothing", () => {
    expect(shouldAnnounce(true, false, null)).toBe(false);
    expect(shouldAnnounce(true, false, { videoId: "", title: "x" })).toBe(false);
    expect(shouldAnnounce(true, false, { videoId: "abc", title: "  " })).toBe(false);
  });
});
