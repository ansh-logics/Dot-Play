import { describe, expect, it } from "vitest";
import { commandScore, findCommands, uniqueCommands } from "./commandPalette";

const commands = [
  { id: "home", title: "Home", group: "Go to" },
  { id: "history", title: "History", group: "Go to", keywords: "recently played" },
  { id: "np", title: "Now Playing", group: "Playback", keywords: "player full screen" },
  { id: "next", title: "Next song", group: "Playback", keywords: "skip" },
  { id: "pl-road", title: "Road trip", group: "Playlists" },
  { id: "pl-cafe", title: "Café évenings", group: "Playlists" },
];
const ids = (query: string) => findCommands(commands, query).map((c) => c.id);

describe("findCommands", () => {
  it("lists everything in order when nothing is typed", () => {
    expect(ids("")).toEqual(commands.map((c) => c.id));
    expect(ids("   ")).toHaveLength(commands.length);
  });

  it("puts a title that starts with the text first", () => {
    expect(ids("h")).toEqual(["home", "history"]);
    expect(ids("ne")).toEqual(["next"]);
  });

  it("finds by a later word, by keyword and without accents", () => {
    expect(ids("play")).toEqual(["np", "history"]);
    expect(ids("skip")).toEqual(["next"]);
    expect(ids("cafe even")).toEqual(["pl-cafe"]);
  });

  it("needs every typed word to fit", () => {
    expect(ids("road trip")).toEqual(["pl-road"]);
    expect(ids("road home")).toEqual([]);
  });

  it("accepts skipped letters only for three letters or more", () => {
    expect(ids("npl")).toEqual(["np"]);
    expect(commandScore({ title: "Now Playing" }, "nw")).toBe(0);
  });

  it("keeps to the limit", () => {
    expect(findCommands(commands, "", 2)).toHaveLength(2);
  });
});

describe("uniqueCommands", () => {
  it("keeps the first of each id", () => {
    expect(uniqueCommands([{ id: "a", n: 1 }, { id: "b", n: 2 }, { id: "a", n: 3 }])).toEqual([
      { id: "a", n: 1 },
      { id: "b", n: 2 },
    ]);
  });
});
