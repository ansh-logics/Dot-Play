import { describe, expect, it } from "vitest";
import { isLinux, solidRules, type RuleLike } from "./solidGlass";

const style = (cssText: string): RuleLike => ({ cssText });
const media = (conditionText: string, ...cssRules: RuleLike[]): RuleLike => ({ cssText: `@media ${conditionText} { … }`, conditionText, cssRules });

describe("the solid look for Linux", () => {
  it("knows desktop Linux from Android and the others", () => {
    expect(isLinux("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15")).toBe(true);
    expect(isLinux("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")).toBe(false);
    expect(isLinux("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15")).toBe(false);
    expect(isLinux("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Edg/131.0")).toBe(false);
  });

  it("takes the rules out of every reduce-transparency block and nothing else", () => {
    const rules = [
      style(".glass { background: var(--glass-fill); }"),
      media("(prefers-reduced-transparency: reduce)", style(".glass { background: #1c1c20 !important; }"), style(".np-card { background-color: #202024 !important; }")),
      media("(max-width: 640px)", style(".glass { padding: 0; }")),
      media("(prefers-reduced-motion: reduce)", style(".glass { transition: none; }")),
    ];
    expect(solidRules(rules)).toEqual([".glass { background: #1c1c20 !important; }", ".np-card { background-color: #202024 !important; }"]);
  });

  it("finds a block nested inside another rule", () => {
    const nested = media("(min-width: 900px)", media("(prefers-reduced-transparency: reduce)", style(".toast { background: #000 !important; }")));
    expect(solidRules([nested])).toEqual([".toast { background: #000 !important; }"]);
    expect(solidRules([])).toEqual([]);
  });
});
