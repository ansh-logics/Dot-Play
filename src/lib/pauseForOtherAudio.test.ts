import { describe, expect, it } from "vitest";
import { getPauseForOtherAudio, setPauseForOtherAudio } from "./pauseForOtherAudio";

describe("pause when another app plays", () => {
  it("is on until the listener turns it off, and back", () => {
    expect(getPauseForOtherAudio()).toBe(true);
    setPauseForOtherAudio(false);
    expect(getPauseForOtherAudio()).toBe(false);
    setPauseForOtherAudio(true);
    expect(getPauseForOtherAudio()).toBe(true);
  });
});
