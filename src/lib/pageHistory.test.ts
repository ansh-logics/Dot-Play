import { describe, expect, it } from "vitest";
import { EMPTY_HISTORY, stepBack, stepForward, visit, type Page } from "./pageHistory";

const artist = (id: string): Page => ({ kind: "artist", id });
const playlist = (id: string): Page => ({ kind: "playlist", id });

describe("page history", () => {
  it("walks back through every page, then to the list", () => {
    // Home → artist A → album B → artist C
    let history = visit(EMPTY_HISTORY, null);
    history = visit(history, artist("A"));
    history = visit(history, playlist("B"));

    const first = stepBack(history, artist("C"));
    expect(first.target).toEqual(playlist("B"));
    const second = stepBack(first.history, playlist("B"));
    expect(second.target).toEqual(artist("A"));
    const third = stepBack(second.history, artist("A"));
    expect(third.target).toBeNull();
    expect(third.history.forward).toEqual([artist("C"), playlist("B"), artist("A")]);
  });

  it("goes forward again, nearest first", () => {
    const back = stepBack(visit(EMPTY_HISTORY, artist("A")), playlist("B"));
    const forward = stepForward(back.history, artist("A"));
    expect(forward.target).toEqual(playlist("B"));
    expect(forward.history).toEqual({ back: [artist("A")], forward: [] });
  });

  it("reopens the page left for the list, and does nothing with no step forward", () => {
    const left = stepBack(visit(EMPTY_HISTORY, null), playlist("B"));
    expect(stepForward(left.history, null)).toEqual({ target: playlist("B"), history: EMPTY_HISTORY });
    expect(stepForward(EMPTY_HISTORY, artist("A"))).toEqual({ target: null, history: EMPTY_HISTORY });
  });

  it("drops the forward steps when a new page is opened", () => {
    const back = stepBack(visit(EMPTY_HISTORY, artist("A")), playlist("B"));
    expect(visit(back.history, artist("A")).forward).toEqual([]);
    expect(visit(back.history, null)).toEqual(EMPTY_HISTORY);
  });
});
