import { describe, expect, it } from "vitest";
import type { RichLyricLine } from "./lyrics";
import {
  activeWordIndex,
  buildKineticWords,
  buildLineUnits,
  wordProgress,
  type KineticWord,
} from "./kineticWords";

describe("buildKineticWords", () => {
  it("joins syllables back into whole words when the source marks word breaks with spaces", () => {
    const line: RichLyricLine = {
      id: 0,
      startTime: 1,
      endTime: 4,
      text: "oh baby",
      words: [
        { text: "oh", startTime: 1, endTime: 1.5 },
        { text: " bab", startTime: 2, endTime: 2.4 },
        { text: "y", startTime: 2.4, endTime: 3.2 },
      ],
    };
    expect(buildKineticWords([line])).toEqual([
      { text: "oh", start: 1, end: 1.5, line: 0, first: true, last: false },
      { text: "baby", start: 2, end: 3.2, line: 0, first: false, last: true },
    ]);
  });

  it("produces lead words with times, ignores background words, sets first/last flags, and skips empty words", () => {
    const line: RichLyricLine = {
      id: 1,
      startTime: 5,
      endTime: 10,
      text: "  Hello world test  ",
      words: [
        { text: "   ", startTime: 5, endTime: 5.2 },
        { text: "Hello", startTime: 5.2, endTime: 6.0 },
        { text: "world", startTime: 6.0, endTime: 6.0 }, // endTime <= startTime fallback
        { text: "test", startTime: 7.0, endTime: 8.5 },
      ],
      background: {
        text: "ooh ooh",
        words: [{ text: "ooh", startTime: 5.5, endTime: 6.5 }],
      },
    };

    const words = buildKineticWords([line]);
    expect(words).toEqual([
      { text: "Hello", start: 5.2, end: 6.0, line: 0, first: true, last: false },
      { text: "world", start: 6.0, end: 6.3, line: 0, first: false, last: false },
      { text: "test", start: 7.0, end: 8.5, line: 0, first: false, last: true },
    ]);
  });

  it("handles line-timed line 'a b c' from 10 to 13: starts 10, 11, 12; ends 11, 12, 13", () => {
    const line: RichLyricLine = {
      id: 0,
      startTime: 10,
      endTime: 13,
      text: "a b c",
    };

    const words = buildKineticWords([line]);
    expect(words).toEqual([
      { text: "a", start: 10, end: 11, line: 0, first: true, last: false },
      { text: "b", start: 11, end: 12, line: 0, first: false, last: false },
      { text: "c", start: 12, end: 13, line: 0, first: false, last: true },
    ]);
  });

  it("uses a 2 s span for zero-length line-timed line", () => {
    const zeroSpanLine: RichLyricLine = {
      id: 0,
      startTime: 4,
      endTime: 4,
      text: "one two",
    };

    const words = buildKineticWords([zeroSpanLine]);
    expect(words).toEqual([
      { text: "one", start: 4, end: 5, line: 0, first: true, last: false },
      { text: "two", start: 5, end: 6, line: 0, first: false, last: true },
    ]);
  });

  it("skips '♪' line", () => {
    const lines: RichLyricLine[] = [
      { id: 0, startTime: 0, endTime: 4, text: "♪" },
      { id: 1, startTime: 4, endTime: 8, text: "   ♫ ♩ ♬  " },
      { id: 2, startTime: 8, endTime: 12, text: "Real lyric" },
    ];

    const words = buildKineticWords(lines);
    expect(words).toEqual([
      { text: "Real", start: 8, end: 10, line: 2, first: true, last: false },
      { text: "lyric", start: 10, end: 12, line: 2, first: false, last: true },
    ]);
  });

  it("preserves input order for equal start times", () => {
    const lineA: RichLyricLine = { id: 0, startTime: 10, endTime: 12, text: "first" };
    const lineB: RichLyricLine = { id: 1, startTime: 10, endTime: 12, text: "second" };
    const words = buildKineticWords([lineA, lineB]);
    expect(words.map((w) => w.text)).toEqual(["first", "second"]);
  });
});

describe("activeWordIndex", () => {
  const sampleWords: KineticWord[] = [
    { text: "a", start: 10, end: 11, line: 0, first: true, last: false },
    { text: "b", start: 11, end: 12, line: 0, first: false, last: false },
    { text: "c", start: 12, end: 13, line: 0, first: false, last: true },
  ];

  it("returns -1 before the first start, correct index exactly at a start, last index after the end", () => {
    expect(activeWordIndex(sampleWords, 9.9)).toBe(-1);
    expect(activeWordIndex(sampleWords, 10)).toBe(0);
    expect(activeWordIndex(sampleWords, 10.5)).toBe(0);
    expect(activeWordIndex(sampleWords, 11)).toBe(1);
    expect(activeWordIndex(sampleWords, 12)).toBe(2);
    expect(activeWordIndex(sampleWords, 15)).toBe(2);
  });
});

describe("wordProgress", () => {
  const word: KineticWord = {
    text: "word",
    start: 10,
    end: 12,
    line: 0,
    first: true,
    last: true,
  };

  it("is 0 before, 0.5 halfway, 1 after; zero-length word doesn't divide by zero", () => {
    expect(wordProgress(word, 9)).toBe(0);
    expect(wordProgress(word, 10)).toBe(0);
    expect(wordProgress(word, 11)).toBe(0.5);
    expect(wordProgress(word, 12)).toBe(1);
    expect(wordProgress(word, 13)).toBe(1);

    const zeroWord: KineticWord = {
      text: "quick",
      start: 10,
      end: 10,
      line: 0,
      first: true,
      last: true,
    };

    expect(Number.isFinite(wordProgress(zeroWord, 10))).toBe(true);
    expect(wordProgress(zeroWord, 9)).toBe(0);
    expect(wordProgress(zeroWord, 10)).toBe(0);
    expect(wordProgress(zeroWord, 10.025)).toBeCloseTo(0.5);
    expect(wordProgress(zeroWord, 10.05)).toBe(1);
    expect(wordProgress(zeroWord, 11)).toBe(1);
  });
});

describe("buildLineUnits", () => {
  const line = (text: string, startTime: number, endTime: number, id = 0): RichLyricLine => ({ id, startTime, endTime, text });

  it("keeps a short line as one unit", () => {
    expect(buildLineUnits([line("short line", 2, 4)])).toEqual([
      { text: "short line", start: 2, end: 4, line: 0, first: true, last: true, unit: "line" },
    ]);
  });

  it("splits a 30-character line into two balanced rows", () => {
    const text = "hold me closer tiny dancer now";
    expect(text.length).toBe(30);
    const rows = buildLineUnits([line(text, 0, 3)]);
    expect(rows.map((r) => r.text)).toEqual(["hold me closer", "tiny dancer now"]);
  });

  it("splits a long line into three even rows without breaking a word", () => {
    const text = "I can see the stars from way up here tonight my love";
    const rows = buildLineUnits([line(text, 0, 5)]);
    expect(rows).toHaveLength(3);
    expect(rows.map((r) => r.text).join(" ")).toBe(text);
    const lens = rows.map((r) => r.text.length);
    expect(Math.max(...lens) - Math.min(...lens)).toBeLessThanOrEqual(8);
    expect(rows.map((r) => [r.first, r.last])).toEqual([
      [true, false],
      [false, false],
      [false, true],
    ]);
  });

  it("never splits inside a word and never makes more than three rows", () => {
    const text = "supercalifragilisticexpialidocious antidisestablishmentarianism pneumonoultramicroscopicsilicovolcanoconiosis floccinaucinihilipilification";
    const rows = buildLineUnits([line(text, 0, 5)]);
    expect(rows.length).toBeLessThanOrEqual(3);
    const words = text.split(" ");
    for (const r of rows) for (const w of r.text.split(" ")) expect(words).toContain(w);
    expect(rows.map((r) => r.text).join(" ")).toBe(text);
  });

  it("skips empty and instrumental lines and keeps line indices", () => {
    const rows = buildLineUnits([line("♪ ♪", 0, 2), line("", 2, 3, 1), line("hello there", 3, 5, 2)]);
    expect(rows).toHaveLength(1);
    expect(rows[0].line).toBe(2);
  });

  it("cascades row starts by 0.06 s and ends them all with the line", () => {
    const rows = buildLineUnits([line("I can see the stars from way up here tonight my love", 10, 14)]);
    expect(rows[0].start).toBeCloseTo(10);
    expect(rows[1].start).toBeCloseTo(10.06);
    expect(rows[2].start).toBeCloseTo(10.12);
    for (const r of rows) {
      expect(r.end).toBe(14);
      expect(r.unit).toBe("line");
    }
  });

  it("gives a line with no length a two-second end", () => {
    expect(buildLineUnits([line("hey", 5, 5)])[0].end).toBe(7);
  });
});
