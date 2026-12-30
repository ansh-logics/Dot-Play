import { ease, mix } from "./ease";
import { drawWord, layRow, setType } from "./lettering";
import { lastStarted, leadOf, litAt, opens, phrasesOf, type Song } from "./song";
import { ink } from "./stage";

/** After a break a line comes this much earlier, so there is something to look forward to. */
const EARLY_S = 2.4;

/**
 * One row of small text under the big shape: the line being sung, its words lighting up. It is
 * never wider than `max`; a line that would get smaller than `smallest` comes in two parts.
 * `before` stands there until someone sings, if the song's name is shown.
 */
export function captions(song: Song | null, { size, smallest, weight, max }: { size: number; smallest: number; weight: number; max: number }, before = "") {
  const lines = song ? phrasesOf(song.lines.slice(song.names), max / smallest) : [];
  if (song?.names && before) lines.unshift({ words: [{ text: before, start: 1.9, end: 2, on: 1.9, off: 1e6 }], start: 0, end: 1e6 });
  const rows = lines.map((line, i) => {
    const { places, width } = layRow(line.words, song?.rtl, weight);
    const lead = leadOf(lines[i - 1], line, 0.45);
    const first = i === 0 || (song ? opens(song, line) : true);
    return { places, width, scale: Math.min(size, max / width), start: line.start - lead - (first && i ? EARLY_S : 0), lead, first, end: line.end };
  });

  return (g: CanvasRenderingContext2D, t: number, x: number, y: number, seen: number): void => {
    if (seen <= 0 || !rows.length) return;
    const now = Math.max(0, lastStarted(rows, t));
    const u = (t - rows[now].start) / rows[now].lead;
    // Before a break the line goes when it has been sung.
    const left = rows[now + 1]?.first ? 1 - ease((t - rows[now].end - 1) / 0.8) : 1;
    // The old line is gone before the new one comes, so they never lie on top of each other.
    for (const [row, on, drop] of [
      [rows[now].first ? undefined : rows[now - 1], 1 - ease(u / 0.42), -1],
      [rows[now], ease((u - 0.38) / 0.6) * left, 1],
    ] as const) {
      const visible = seen * on;
      if (!row || visible <= 0.004) continue;
      setType(g, row.scale, weight);
      for (const { word, x: at } of row.places) {
        g.fillStyle = ink(litAt(word, t), 0.34, visible);
        drawWord(g, word.text, x + (at - row.width / 2) * row.scale, y + drop * mix(0.28, 0, on) * size, row.scale, weight);
      }
    }
  };
}
