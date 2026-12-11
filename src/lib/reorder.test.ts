import { describe, expect, it } from "vitest";
import { gapAt, isRealMove, moveItem } from "./reorder";

describe("moveItem", () => {
  const list = ["a", "b", "c", "d"];

  it("moves a row down into a gap further on", () => {
    expect(moveItem(list, 0, 3)).toEqual(["b", "c", "a", "d"]);
    expect(moveItem(list, 1, 4)).toEqual(["a", "c", "d", "b"]);
  });

  it("moves a row up into an earlier gap", () => {
    expect(moveItem(list, 3, 0)).toEqual(["d", "a", "b", "c"]);
    expect(moveItem(list, 2, 1)).toEqual(["a", "c", "b", "d"]);
  });

  it("leaves the list alone for a row's own gaps and for positions outside it", () => {
    expect(moveItem(list, 1, 1)).toBe(list);
    expect(moveItem(list, 1, 2)).toBe(list);
    expect(moveItem(list, 9, 0)).toBe(list);
    expect(moveItem(list, 0, 9)).toBe(list);
    expect(list).toEqual(["a", "b", "c", "d"]);
  });
});

describe("isRealMove", () => {
  it("is false for the gaps on either side of the row", () => {
    expect(isRealMove(4, 2, 2)).toBe(false);
    expect(isRealMove(4, 2, 3)).toBe(false);
    expect(isRealMove(4, 2, 0)).toBe(true);
    expect(isRealMove(4, 2, 4)).toBe(true);
  });
});

describe("gapAt", () => {
  const rows = [
    { top: 0, bottom: 40 },
    { top: 40, bottom: 80 },
    { top: 80, bottom: 120 },
  ];

  it("picks the gap before a row above its middle, after it below", () => {
    expect(gapAt(rows, -10)).toBe(0);
    expect(gapAt(rows, 19)).toBe(0);
    expect(gapAt(rows, 21)).toBe(1);
    expect(gapAt(rows, 99)).toBe(2);
    expect(gapAt(rows, 101)).toBe(3);
    expect(gapAt([], 5)).toBe(0);
  });
});
