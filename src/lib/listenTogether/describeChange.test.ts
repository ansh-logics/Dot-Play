import { describe, expect, it } from "vitest";
import type { PublicState } from "./protocol";
import { clockText, describeChange } from "./describeChange";

const sampleState: PublicState = {
  members: {
    a: { id: "a", name: "Ansh", role: "host", joinedAt: 1, online: true },
    b: { id: "b", name: "Riya", role: "controller", joinedAt: 2, online: true },
  },
  queue: [{ entryId: "e1", videoId: "v1", title: "Song X", artist: "", thumb: "", duration: 0 }],
  current: 0,
  anchor: { entryId: "e1", playing: true, position: 75.9, at: 0 },
  seq: 1,
  locked: false,
};

describe("describeChange", () => {
  it("formats room activity lines", () => {
    expect(describeChange({ by: "b", kind: "next" }, sampleState, "a")).toBe("Riya skipped to Song X");
    expect(describeChange({ by: "a", kind: "pause" }, sampleState, "a")).toBe("You paused");
    expect(describeChange({ by: "b", kind: "seek" }, sampleState, "a")).toBe("Riya jumped to 1:15");
    expect(describeChange({ by: "zzzz", kind: "left" }, sampleState, "a")).toBe("Someone left");
    expect(describeChange({ by: null, kind: "hostChanged" }, sampleState, "b")).toBe("Ansh is now the host");
    expect(describeChange({ by: null, kind: "ended" }, sampleState, "a")).toBe("Up next: Song X");
  });

  it("formats clockText", () => {
    expect(clockText(5)).toBe("0:05");
  });
});
