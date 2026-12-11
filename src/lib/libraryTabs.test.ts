import { describe, expect, it } from "vitest";
import { findAndSort } from "./libraryTabs";
import type { SearchResult } from "./search";

const item = (title: string, artist = ""): SearchResult => ({ videoId: "", title, artist, thumbnailUrl: "" });
const titles = (items: SearchResult[]) => items.map((i) => i.title);

describe("findAndSort", () => {
  const items = [item("Discovery", "Daft Punk"), item("abbey road", "The Beatles"), item("Cross", "Justice")];

  it("keeps the given order for recent and leaves the list alone", () => {
    expect(titles(findAndSort(items, "", "recent"))).toEqual(["Discovery", "abbey road", "Cross"]);
  });

  it("sorts A to Z without minding capitals, and does not reorder the original", () => {
    expect(titles(findAndSort(items, "", "az"))).toEqual(["abbey road", "Cross", "Discovery"]);
    expect(titles(items)).toEqual(["Discovery", "abbey road", "Cross"]);
  });

  it("finds by title or by artist", () => {
    expect(titles(findAndSort(items, " ROAD ", "recent"))).toEqual(["abbey road"]);
    expect(titles(findAndSort(items, "justice", "az"))).toEqual(["Cross"]);
    expect(findAndSort(items, "nothing", "az")).toEqual([]);
  });
});
