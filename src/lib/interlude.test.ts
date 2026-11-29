import { describe, expect, it } from "vitest";
import type { KineticWord } from "./kineticWords";
import {
  BREAK_MIN_S,
  INTRO_MIN_S,
  LEAD_OUT_S,
  SETTLE_S,
  interludeAt,
} from "./interlude";

function word(
  text: string,
  start: number,
  end: number,
  opts?: Partial<KineticWord>,
): KineticWord {
  return {
    text,
    start,
    end,
    line: opts?.line ?? 0,
    first: opts?.first ?? false,
    last: opts?.last ?? false,
    ...(opts?.unit ? { unit: opts.unit } : {}),
  };
}

describe("interlude timing logic", () => {
  it("returns null when words array is empty", () => {
    expect(interludeAt([], 0)).toBeNull();
    expect(interludeAt([], 5)).toBeNull();
  });

  describe("intro", () => {
    it("handles intro for first word at 10 s and short intro at 1.5 s", () => {
      const words = [word("hello", 10, 11, { line: 0 })];

      // at t=0 kind intro progress 0
      expect(interludeAt(words, 0)).toEqual({
        kind: "intro",
        progress: 0,
        endsAt: 9.6,
        nextLine: "hello",
      });

      // at t=4.8 progress 0.5 (end = 9.6)
      expect(interludeAt(words, 4.8)).toEqual({
        kind: "intro",
        progress: 0.5,
        endsAt: 9.6,
        nextLine: "hello",
      });

      // at t=9.7 null
      expect(interludeAt(words, 9.7)).toBeNull();

      // first word at 1.5 s: null at t=0.5
      const shortIntroWords = [word("quick", 1.5, 2.0, { line: 0 })];
      expect(interludeAt(shortIntroWords, 0.5)).toBeNull();
    });

    it("joins all words belonging to the first line for the intro preview", () => {
      const words = [
        word("intro", 10, 10.4, { line: 0, first: true, last: false }),
        word("preview", 10.5, 11, { line: 0, first: false, last: true }),
        word("next", 15, 16, { line: 1, first: true, last: true }),
      ];

      expect(interludeAt(words, 0)).toEqual({
        kind: "intro",
        progress: 0,
        endsAt: 9.6,
        nextLine: "intro preview",
      });
    });
  });

  describe("break", () => {
    it("handles break between word groups", () => {
      // words "a"(1-1.5, line 0) "b"(1.6-2, line 0) then "c"(8-8.4, line 1) "d"(8.5-9, line 1)
      const words = [
        word("a", 1, 1.5, { line: 0, first: true, last: false }),
        word("b", 1.6, 2, { line: 0, first: false, last: true }),
        word("c", 8, 8.4, { line: 1, first: true, last: false }),
        word("d", 8.5, 9, { line: 1, first: false, last: true }),
      ];

      // at t=2.3 null (settling)
      expect(interludeAt(words, 2.3)).toBeNull();

      // at t=2.6 kind break progress 0
      expect(interludeAt(words, 2.6)).toEqual({
        kind: "break",
        progress: 0,
        endsAt: 7.6,
        nextLine: "c d",
      });

      // at t=5.1 progress 0.5 (start 2.6, end 7.6)
      expect(interludeAt(words, 5.1)).toEqual({
        kind: "break",
        progress: expect.closeTo(0.5, 9),
        endsAt: 7.6,
        nextLine: "c d",
      });

      // at t=7.7 null
      expect(interludeAt(words, 7.7)).toBeNull();
    });

    it("gives no break for a 2 s gap", () => {
      const words = [
        word("a", 1, 2, { line: 0 }),
        word("b", 4, 5, { line: 1 }), // gap = 4 - 2 = 2s < BREAK_MIN_S (3)
      ];
      expect(interludeAt(words, 2.5)).toBeNull();
      expect(interludeAt(words, 3.0)).toBeNull();
      expect(interludeAt(words, 3.5)).toBeNull();
    });

    it("returns null after the last word", () => {
      const words = [
        word("a", 1, 1.5, { line: 0 }),
        word("b", 1.6, 2, { line: 0 }),
        word("c", 8, 8.4, { line: 1 }),
        word("d", 8.5, 9, { line: 1 }),
      ];
      expect(interludeAt(words, 9.0)).toBeNull();
      expect(interludeAt(words, 9.1)).toBeNull();
      expect(interludeAt(words, 15.0)).toBeNull();
    });
  });

  describe("constants", () => {
    it("exports the required timing constants", () => {
      expect(INTRO_MIN_S).toBe(2);
      expect(BREAK_MIN_S).toBe(3);
      expect(LEAD_OUT_S).toBe(0.4);
      expect(SETTLE_S).toBe(0.6);
    });
  });
});
