import { describe, expect, it } from "vitest";
import { homeProblem } from "./homeStatus";

describe("homeProblem", () => {
  it("says offline when there is no network", () => {
    expect(homeProblem(false).title).toBe("You're offline");
  });

  it("blames YouTube Music when the network is up", () => {
    expect(homeProblem(true).title).toBe("Can't reach YouTube Music");
    expect(homeProblem(true).detail).not.toBe(homeProblem(false).detail);
  });
});
