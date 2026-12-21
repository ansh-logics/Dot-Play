import { describe, expect, it } from "vitest";
import { keepIndicWordsWhole, keepsLettersWhole } from "./amLyricsScripts";

describe("keepsLettersWhole", () => {
  it("keeps Indic and other shaped scripts whole", () => {
    expect(keepsLettersWhole("तेरा")).toBe(true);
    expect(keepsLettersWhole("हुआ")).toBe(true);
    expect(keepsLettersWhole("मन")).toBe(true); // no vowel sign, still Devanagari
    expect(keepsLettersWhole("ভালো")).toBe(true); // Bengali
    expect(keepsLettersWhole("காதல்")).toBe(true); // Tamil
    expect(keepsLettersWhole("ਪਿਆਰ")).toBe(true); // Gurmukhi
    expect(keepsLettersWhole("รัก")).toBe(true); // Thai
  });

  it("keeps any word with a combining mark whole", () => {
    expect(keepsLettersWhole("cafe\u0301")).toBe(true);
  });

  it("lets Latin, CJK and Hangul animate by letter as before", () => {
    expect(keepsLettersWhole("love")).toBe(false);
    expect(keepsLettersWhole("café")).toBe(false); // precomposed é
    expect(keepsLettersWhole("愛してる")).toBe(false);
    expect(keepsLettersWhole("사랑")).toBe(false);
  });
});

describe("keepIndicWordsWhole", () => {
  const make = () => {
    const calls: string[] = [];
    const ctor = {
      characterMotionMode(text: string, durationMs: number, background = false) {
        calls.push(text);
        return !background && durationMs >= 1000 && text.length <= 7 ? "emphasis" : "none";
      },
    };
    return { ctor, calls };
  };

  it("returns none for Indic words and leaves others to the library", () => {
    const { ctor, calls } = make();
    keepIndicWordsWhole(ctor);
    expect(ctor.characterMotionMode("तेरा", 1500)).toBe("none");
    expect(ctor.characterMotionMode("love", 1500)).toBe("emphasis");
    expect(calls).toEqual(["love"]);
  });

  it("patches only once", () => {
    const { ctor, calls } = make();
    keepIndicWordsWhole(ctor);
    keepIndicWordsWhole(ctor);
    ctor.characterMotionMode("love", 1500);
    expect(calls).toEqual(["love"]);
  });

  it("ignores a missing element or method", () => {
    expect(() => keepIndicWordsWhole(undefined)).not.toThrow();
    expect(() => keepIndicWordsWhole({})).not.toThrow();
  });
});
