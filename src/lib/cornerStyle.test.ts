import { describe, expect, it } from "vitest";
import { getRoundedCorners, setRoundedCorners } from "./cornerStyle";

describe("the corner style", () => {
  it("is rounded until the listener picks square, and back", () => {
    expect(getRoundedCorners()).toBe(true);
    setRoundedCorners(false);
    expect(getRoundedCorners()).toBe(false);
    setRoundedCorners(true);
    expect(getRoundedCorners()).toBe(true);
  });
});
