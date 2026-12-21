import { describe, expect, it } from "vitest";
import { pickArtist } from "./artistPhotos";

describe("pickArtist", () => {
  const found = [{ title: "Smokey Robinson" }, { title: "Smokey" }];
  it("prefers the exact name, ignoring case", () => expect(pickArtist("smokey", found)).toEqual({ title: "Smokey" }));
  it("falls back to the first artist", () => expect(pickArtist("Pritam", found)).toEqual({ title: "Smokey Robinson" }));
  it("gives nothing for no results", () => expect(pickArtist("X", [])).toBeNull());
});
