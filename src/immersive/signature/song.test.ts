import { describe, expect, it } from "vitest";
import type { RichLyricLine } from "../../lib/lyrics";
import { lettersOf } from "./lettering";
import { wordsOf } from "./mercury";
import { smoothThrough } from "./paths";
import { buildSong, lastStarted, leadOf, splitEvenly, voiceAt } from "./song";

const word = (text: string, startTime: number, endTime: number) => ({ text, startTime, endTime });
const line = (id: number, startTime: number, endTime: number, text: string, words?: RichLyricLine["words"]): RichLyricLine => ({
  id,
  startTime,
  endTime,
  text,
  words,
});

describe("buildSong", () => {
  it("keeps the sung times and joins syllables", () => {
    const song = buildSong({
      hasWordTiming: true,
      lines: [line(0, 1, 3, "Hello baby", [word("Hello", 1, 1.5), word(" ba", 1.6, 1.9), word("by", 1.9, 2.4)])],
    })!;
    expect(song.lines[0].words.map((w) => [w.text, w.start, w.end])).toEqual([
      ["Hello", 1, 1.5],
      ["baby", 1.6, 2.4],
    ]);
  });

  it("lights a line that has no word times all at once and doesn't stretch it over a long gap", () => {
    const song = buildSong({ hasWordTiming: false, lines: [line(0, 2, 20, "All the small lights")] })!;
    expect(song.lines[0].end).toBeLessThan(5);
    expect(song.words[3].on - song.words[0].on).toBeLessThan(0.2);
    expect(song.words.every((w, i) => i === 0 || w.start > song.words[i - 1].start)).toBe(true);
  });

  it("goes back to the cover in a break, and is open when the first word comes", () => {
    const song = buildSong({ hasWordTiming: false, lines: [line(0, 3, 5, "One line here"), line(1, 6, 8, "And another"), line(2, 30, 32, "After the break")] })!;
    expect(song.parts).toHaveLength(2);
    expect([1, 3, 5.5, 20, 30].map((t) => voiceAt(song.parts, t))).toEqual([0, 1, 1, 0, 1]);
  });

  it("keeps the name until someone sings, however long the intro is", () => {
    const song = buildSong({ hasWordTiming: false, lines: [line(0, 24, 26, "First words")] }, { title: "Night Swim", artist: "Low Harbour" })!;
    expect(song.names).toBe(2);
    expect([2, 10, 20, 23.9].map((t) => voiceAt(song.parts, t))).toEqual([1, 1, 1, 1]);
    // The title has most of the time; the artist comes just before the first line.
    expect(song.lines[1].start).toBeGreaterThan(19);
    // That is nobody singing.
    expect(song.sung).toEqual([[24, song.lines[2].end]]);
    expect(voiceAt(song.sung, 10)).toBe(0);
  });

  it("shows the title only when the intro has room for it", () => {
    const lines = [line(0, 12, 14, "First words")];
    const name = { title: "Night Swim", artist: "Low Harbour" };
    expect(buildSong({ hasWordTiming: false, lines }, name)!.lines).toHaveLength(3);
    expect(buildSong({ hasWordTiming: false, lines: [line(0, 4, 6, "First words")] }, name)!.lines).toHaveLength(1);
  });

  it("has nothing to show without words", () => {
    expect(buildSong({ hasWordTiming: false, lines: [line(0, 0, 9, "♪")] })).toBeNull();
  });
});

describe("splitEvenly", () => {
  it("keeps the order and makes the widest row as narrow as it can", () => {
    const words = ["is", "a", "thing", "that's", "moving", "slow"];
    const rows = splitEvenly(words, words.map((w) => w.length), 2, 1);
    expect(rows.flat()).toEqual(words);
    expect(Math.max(...rows.map((r) => r.join(" ").length))).toBe(17);
  });

  it("never makes more groups than there are items", () => {
    expect(splitEvenly(["one"], [3], 4)).toEqual([["one"]]);
  });
});

describe("smoothThrough", () => {
  it("meets every pair and never runs backwards", () => {
    const keys: Array<[number, number]> = [[0, 0], [0.1, 300], [2, 320], [2.05, 900], [5, 1000]];
    const at = smoothThrough(keys);
    for (const [t, v] of keys) expect(at(t)).toBeCloseTo(v, 6);
    let last = -1;
    for (let t = 0; t <= 5; t += 0.01) {
      expect(at(t)).toBeGreaterThanOrEqual(last - 1e-9);
      last = at(t);
    }
  });
});

describe("lastStarted", () => {
  it("finds the item that started last", () => {
    const items = [{ start: 1 }, { start: 2 }, { start: 2 }, { start: 5 }];
    expect([0, 1, 2.5, 9].map((t) => lastStarted(items, t))).toEqual([-1, 0, 2, 3]);
  });
});

describe("lettersOf", () => {
  it("keeps Hindi syllables together and Urdu words whole", () => {
    expect(lettersOf("light")).toEqual(["l", "i", "g", "h", "t"]);
    expect(lettersOf("मुस्कुराहटें")).toEqual(["मु", "स्कु", "रा", "ह", "टें"]);
    expect(lettersOf("شہر")).toEqual(["شہر"]);
  });
});

describe("wordsOf", () => {
  const sung = (id: number, start: number, step: number, text: string) => {
    const words = text.split(" ").map((w, i) => word(w, start + i * step, start + (i + 1) * step));
    return line(id, start, start + words.length * step, text, words);
  };

  it("shows words sung too fast to read together, and the others alone", () => {
    const song = buildSong({ hasWordTiming: true, lines: [sung(0, 1, 0.16, "run run run run"), sung(1, 3, 0.6, "hold on")] })!;
    expect(wordsOf(song).map((w) => w.text)).toEqual(["run run run", "run", "hold", "on", null]);
  });

  it("becomes a drop in a break and after the last word, and leaves the name out", () => {
    const song = buildSong({ hasWordTiming: true, lines: [sung(0, 9, 0.6, "one two"), sung(1, 20, 0.6, "three four")] }, { title: "Night Swim", artist: "Low Harbour" })!;
    expect(wordsOf(song).map((w) => w.text)).toEqual(["one", "two", null, "three", "four", null]);
  });
});

describe("leadOf", () => {
  it("leaves the last word of the line before time to be seen", () => {
    const { lines } = buildSong({
      hasWordTiming: true,
      lines: [line(0, 1, 2, "a b", [word("a", 1, 1.4), word("b", 1.5, 2)]), line(1, 2, 3, "c", [word("c", 2, 3)]), line(2, 6, 7, "d", [word("d", 6, 7)])],
    })!;
    expect(leadOf(undefined, lines[0], 0.5)).toBe(0.5);
    expect(leadOf(lines[0], lines[1], 0.5)).toBeCloseTo(0.3);
    expect(leadOf(lines[1], lines[2], 0.5)).toBe(0.5);
  });
});
