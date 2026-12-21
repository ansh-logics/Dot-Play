import { describe, expect, it } from "vitest";
import { optimizeThumbnailUrl } from "./imagePipeline";

const id = "abcDEF12345";

describe("optimizeThumbnailUrl keeps covers sharp", () => {
  it("raises tiny video frames to hqdefault", () => {
    expect(optimizeThumbnailUrl(`https://i.ytimg.com/vi/${id}/default.jpg`, id, "hero")).toBe(`https://i.ytimg.com/vi/${id}/hqdefault.jpg`);
    expect(optimizeThumbnailUrl(`https://i.ytimg.com/vi/${id}/mqdefault.jpg`, id, "hero")).toBe(`https://i.ytimg.com/vi/${id}/hqdefault.jpg`);
  });

  it("never lowers a bigger frame to hqdefault", () => {
    for (const name of ["sddefault.jpg", "maxresdefault.jpg", "hq720.jpg"]) {
      const url = `https://i.ytimg.com/vi/${id}/${name}?sqp=x`;
      expect(optimizeThumbnailUrl(url, id, "hero")).toBe(url);
    }
  });

  it("sizes Google covers that carry no size", () => {
    expect(optimizeThumbnailUrl("https://lh3.googleusercontent.com/AbC_123", undefined, "hero")).toBe(
      "https://lh3.googleusercontent.com/AbC_123=w800-h800-l90-rj",
    );
  });

  it("still resizes Google covers that carry a size", () => {
    expect(optimizeThumbnailUrl("https://lh3.googleusercontent.com/AbC=w60-h60-l90-rj", undefined, "hero")).toBe(
      "https://lh3.googleusercontent.com/AbC=w800-h800-l90-rj",
    );
  });
});
