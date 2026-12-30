import { describe, expect, it } from "vitest";
import { glyphsOf, MOMENTS, pairsOf, pour, type Stand } from "./flow";

const word = (text: string, x = 0, size = 100) => glyphsOf(text, x, 500, size, 900);
const names = (pairs: ReturnType<typeof pairsOf>) => pairs.map(({ from, to }) => `${from?.text ?? "o"}${to?.text ?? "o"}`);
const still = (stand: Stand) => new Array<Stand>(MOMENTS).fill(stand);

describe("pairsOf", () => {
  it("lets equal letters find each other, so only the others change", () => {
    expect(names(pairsOf(word("loving"), word("living")))).toEqual(["ll", "oi", "vv", "ii", "nn", "gg"]);
    expect(names(pairsOf(word("run run"), word("run", 90)))).toContain("rr");
  });

  it("gives everyone a partner and nobody crosses over", () => {
    const [from, to] = [word("everything"), word("on", 220)];
    const pairs = pairsOf(from, to);
    expect(new Set(pairs.map((pair) => pair.from)).size).toBe(from.length);
    expect(new Set(pairs.map((pair) => pair.to)).size).toBe(to.length);
    const order = pairs.map((pair) => [from.indexOf(pair.from!), to.indexOf(pair.to!)]);
    expect(order.every(([a, b], i) => i === 0 || (a >= order[i - 1][0] && b >= order[i - 1][1]))).toBe(true);
    // However often a letter splits, all its parts together count once.
    for (const letter of from) {
      expect(pairs.filter((pair) => pair.from === letter).reduce((sum, pair) => sum + 1 / pair.shared[0], 0)).toBeCloseTo(1);
    }
  });

  it("knows the drop", () => {
    expect(names(pairsOf([], word("me")))).toEqual(["om", "oe"]);
    expect(names(pairsOf(word("me"), []))).toEqual(["mo", "eo"]);
    expect(names(pairsOf([], []))).toEqual(["oo"]);
  });
});

describe("pour", () => {
  const pairs = pairsOf(word("hold"), word("on", 300, 200));

  it("starts as one word and ends as the other", () => {
    const at = (u: number) => pour(pairs, still({ u, born: 1, radius: 50 }), [250, 400], 0.3);
    for (const { from, box } of at(0)) expect([...box.slice(0, 4)].map((v) => +v.toFixed(2))).toEqual([from!.x, from!.y, from!.width * 100, 100].map((v) => +v.toFixed(2)));
    for (const { to, box } of at(1)) expect([...box.slice(-4)].map((v) => +v.toFixed(2))).toEqual([to!.x, to!.y, to!.width * 200, 200].map((v) => +v.toFixed(2)));
  });

  it("is one drop as long as no letter is born", () => {
    for (const { box, how } of pour(pairs, still({ u: 0.4, born: 0, radius: 50 }), [250, 400], 0.3)) {
      expect([...box.slice(0, 4)]).toEqual([250, 435, 100, 100]);
      expect(how[1]).toBe(1);
      expect(how[2]).toBeCloseTo(1 / pairs.length);
    }
  });
});
