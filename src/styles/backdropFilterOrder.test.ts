import { describe, expect, it } from "vitest";

// The production CSS minifier keeps only the later of the two when the standard property comes
// first, and Chromium (the Windows web view) ignores the prefixed one: the blur is then lost
// there. Prefixed first, standard second survives the build.
const sheets = import.meta.glob<string>("../**/*.css", { query: "?raw", import: "default", eager: true });

describe("backdrop-filter order", () => {
  it("reads the app's stylesheets", () => {
    expect(Object.keys(sheets).length).toBeGreaterThan(20);
  });

  it("never puts -webkit-backdrop-filter after backdrop-filter in a rule", () => {
    const wrong: string[] = [];
    for (const [file, source] of Object.entries(sheets)) {
      const css = source.replace(/\/\*[\s\S]*?\*\//g, "");
      for (const [, selector, body] of css.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
        const standard = body.search(/(?<![-\w])backdrop-filter\s*:/);
        const prefixed = body.search(/-webkit-backdrop-filter\s*:/);
        if (standard !== -1 && prefixed > standard) wrong.push(`${file}: ${selector.trim()}`);
      }
    }
    expect(wrong).toEqual([]);
  });
});
