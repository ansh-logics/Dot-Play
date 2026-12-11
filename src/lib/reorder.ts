/**
 * Dragging a row to a new place in a list. A drop position is a gap between rows:
 * 0 is above the first row, `list.length` is below the last.
 */

/** `list` with the item at `from` moved into the gap `to`. The original is left alone. */
export function moveItem<T>(list: T[], from: number, to: number): T[] {
  if (!isRealMove(list.length, from, to)) return list;
  const next = list.slice();
  const [item] = next.splice(from, 1);
  next.splice(to > from ? to - 1 : to, 0, item);
  return next;
}

/** Whether dropping row `from` into gap `to` changes the order (its own two gaps do not). */
export function isRealMove(length: number, from: number, to: number): boolean {
  if (from < 0 || from >= length || to < 0 || to > length) return false;
  return to !== from && to !== from + 1;
}

/**
 * The gap a pointer at `y` is over, given each row's top and bottom edge in order:
 * above a row's middle is the gap before it, below the last middle is the end.
 */
export function gapAt(rows: Array<{ top: number; bottom: number }>, y: number): number {
  const index = rows.findIndex((row) => y < (row.top + row.bottom) / 2);
  return index === -1 ? rows.length : index;
}
