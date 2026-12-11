/** Which rows of a list are selected, and the row a Shift-click extends from. */
export interface RowSelection {
  selected: ReadonlySet<number>;
  anchor: number | null;
}

export const NO_SELECTION: RowSelection = { selected: new Set(), anchor: null };

/**
 * The selection after a click on row `index`.
 * - Shift: selects every row from the anchor to this one, added to what is selected.
 * - Otherwise: toggles this row, and it becomes the anchor.
 */
export function clickSelection(current: RowSelection, index: number, shift: boolean): RowSelection {
  const selected = new Set(current.selected);
  if (shift && current.anchor !== null) {
    const from = Math.min(current.anchor, index);
    const to = Math.max(current.anchor, index);
    for (let i = from; i <= to; i++) selected.add(i);
    return { selected, anchor: current.anchor };
  }
  if (selected.has(index)) selected.delete(index);
  else selected.add(index);
  return { selected, anchor: selected.size > 0 ? index : null };
}

/** The selected items, in list order. */
export function selectedItems<T>(items: readonly T[], selection: RowSelection): T[] {
  return items.filter((_, i) => selection.selected.has(i));
}
