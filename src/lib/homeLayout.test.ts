import { describe, expect, it } from "vitest";
import { arrange, blockLabel, homeBlocks, MOODS_BLOCK, moveBy, shelfKeys } from "./homeLayout";

describe("home layout", () => {
  it("keeps the own order when nothing is saved", () => {
    expect(arrange(["a", "b", "c"], [])).toEqual(["a", "b", "c"]);
  });

  it("follows the saved order and drops keys that are gone", () => {
    expect(arrange(["a", "b", "c"], ["c", "x", "a", "b"])).toEqual(["c", "a", "b"]);
  });

  it("puts a new key where its own order has it", () => {
    expect(arrange(["a", "new", "b", "c"], ["c", "b", "a"])).toEqual(["c", "new", "b", "a"]);
    expect(arrange(["a", "b", "late"], ["b", "a"])).toEqual(["b", "a", "late"]);
  });

  it("gives repeated shelf titles their own keys", () => {
    expect(shelfKeys(["Mixed for you", "Listen again", "Mixed for you"])).toEqual([
      "shelf:Mixed for you",
      "shelf:Listen again",
      "shelf:Mixed for you #2",
    ]);
  });

  it("starts with Moods first, then the shelves, and moves them as saved", () => {
    expect(homeBlocks(["Listen again", "Charts"], [])).toEqual([MOODS_BLOCK, "shelf:Listen again", "shelf:Charts"]);
    expect(homeBlocks(["Listen again", "Charts"], ["shelf:Charts", "shelf:Listen again", MOODS_BLOCK])).toEqual([
      "shelf:Charts",
      "shelf:Listen again",
      MOODS_BLOCK,
    ]);
    expect(blockLabel(MOODS_BLOCK)).toBe("Moods");
    expect(blockLabel("shelf:Charts")).toBe("Charts");
  });

  it("moves an item up or down one place, and not past the ends", () => {
    expect(moveBy(["a", "b", "c"], 2, -1)).toEqual(["a", "c", "b"]);
    expect(moveBy(["a", "b", "c"], 0, 1)).toEqual(["b", "a", "c"]);
    expect(moveBy(["a", "b", "c"], 0, -1)).toEqual(["a", "b", "c"]);
  });
});
