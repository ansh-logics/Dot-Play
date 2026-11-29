import { describe, expect, it } from "vitest";
import { iconFor } from "./lyricIcons";
import {
  Clock,
  Flower2,
  Heart,
  Hourglass,
  Car,
  Phone,
} from "lucide-react";

describe("iconFor", () => {
  it("maps lyric words to matching lucide icons", () => {
    expect(iconFor("Minute")).toBe(Clock);
    expect(iconFor("wait,")).toBe(Hourglass);
    expect(iconFor("dil")).toBe(Heart);
    expect(iconFor("दिल")).toBe(Heart);
    expect(iconFor("roses")).toBe(Flower2);
    expect(iconFor("the")).toBe(null);
    expect(iconFor("waiting")).toBe(Hourglass);
    expect(iconFor("heart's")).toBe(Heart);
    expect(iconFor("minutes")).toBe(Clock);
    expect(iconFor("xyz")).toBe(null);
  });

  it("handles plurals by trying word with trailing s removed when longer than 3 letters", () => {
    expect(iconFor("cars")).toBe(Car);
    expect(iconFor("phones")).toBe(Phone);
    expect(iconFor("bus")).toBe(null);
    expect(iconFor("gas")).toBe(null);
  });

  it("returns null for empty strings or non-matching inputs", () => {
    expect(iconFor("")).toBe(null);
    expect(iconFor("   ")).toBe(null);
    expect(iconFor("?!.")).toBe(null);
    expect(iconFor("'s")).toBe(null);
  });
});
