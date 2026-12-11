import { describe, expect, it } from "vitest";
import { NO_SELECTION, clickSelection, selectedItems } from "./selection";

const rows = (s: { selected: ReadonlySet<number> }) => [...s.selected].sort((a, b) => a - b);

describe("clickSelection", () => {
  it("toggles a row and makes it the anchor", () => {
    const one = clickSelection(NO_SELECTION, 3, false);
    expect(rows(one)).toEqual([3]);
    expect(one.anchor).toBe(3);
    const two = clickSelection(one, 5, false);
    expect(rows(two)).toEqual([3, 5]);
    expect(two.anchor).toBe(5);
  });

  it("clears the anchor when the last row is unselected", () => {
    const none = clickSelection(clickSelection(NO_SELECTION, 2, false), 2, false);
    expect(rows(none)).toEqual([]);
    expect(none.anchor).toBeNull();
  });

  it("extends from the anchor with Shift, in either direction", () => {
    const start = clickSelection(NO_SELECTION, 4, false);
    expect(rows(clickSelection(start, 7, true))).toEqual([4, 5, 6, 7]);
    expect(rows(clickSelection(start, 2, true))).toEqual([2, 3, 4]);
  });

  it("keeps earlier rows and the anchor when extending", () => {
    const start = clickSelection(clickSelection(NO_SELECTION, 0, false), 4, false);
    const extended = clickSelection(start, 6, true);
    expect(rows(extended)).toEqual([0, 4, 5, 6]);
    expect(extended.anchor).toBe(4);
  });

  it("treats Shift with nothing selected as a plain toggle", () => {
    expect(rows(clickSelection(NO_SELECTION, 3, true))).toEqual([3]);
  });

  it("does not change the selection it was given", () => {
    const start = clickSelection(NO_SELECTION, 1, false);
    clickSelection(start, 2, false);
    expect(rows(start)).toEqual([1]);
  });
});

describe("selectedItems", () => {
  it("returns the selected items in list order", () => {
    const selection = clickSelection(clickSelection(NO_SELECTION, 2, false), 0, false);
    expect(selectedItems(["a", "b", "c"], selection)).toEqual(["a", "c"]);
  });
});
