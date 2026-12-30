import { bell, clamp, ease, glide, mix, spread, spring } from "./ease";
import { layRow, setType, shapeOf } from "./lettering";
import { beside, measure, smoothThrough, trace, type Point } from "./paths";
import { knockAt, lastStarted, leadOf, litAt, phrasesOf, type Song, type SungWord } from "./song";
import { BLACK, drawLine, ink, paintCover, REST_Y, restZoom, type Mode } from "./stage";

const LENS = 0.62;
const STEP = 8;
/** The water goes on past the sides of the display. */
const PAST = 40;

/** The lines one by one, each with its letters around the middle of the display and the place that is sung. */
function rowsOf(song: Song, size: number, room: number) {
  const lines = phrasesOf(song.lines, room / size);
  const turn = song.rtl ? -1 : 1;
  return lines.map((line, i) => {
    const { places, width } = layRow(line.words, song.rtl);
    const scale = Math.min(size, room / width);
    const letters: Array<{ text: string; at: number; word: SungWord }> = [];
    const keys: Array<[time: number, place: number]> = [];
    const note = (time: number, place: number) => {
      if (!keys.length || time > keys[keys.length - 1][0] + 0.02) keys.push([time, place]);
    };
    places.forEach(({ word, x, width: wide }, n) => {
      const middle = (x + wide / 2 - width / 2) * scale;
      if (n === 0) note(line.start - 0.9, middle - 60 * turn);
      note(word.start + 0.07, middle);
      if (n === places.length - 1) note(Math.max(line.end, word.start) + 0.5, middle + 30 * turn);
      for (const letter of shapeOf(word.text).letters) letters.push({ text: letter.text, at: (x - width / 2 + letter.at) * scale, word });
    });
    const lead = leadOf(lines[i - 1], line, 0.78);
    return { letters, size: scale, crest: smoothThrough(keys), end: line.end, start: line.start - lead, lead };
  });
}

/** The word being sung lifts the water and rises into the light. */
export const wave: Mode = (song, W, H) => {
  const k = clamp(W / 1600, 0.66, 1);
  const reach = 175 * k;
  const rows = song ? rowsOf(song, 92 * k, W - 150 * k - 1.78 * LENS * reach) : [];

  return (f) => {
    const { g, t, flow, life } = f;
    const out = glide(f.out);
    const hand = glide(f.hand);
    const up = Math.max(out, hand * 0.84);
    const level = mix(H + 120, H * 0.596, up);
    paintCover(g, f.cover, [0, 0, W, H], { zoom: restZoom(flow), y: mix(REST_Y, 0.33, up) });

    const index = Math.max(0, lastStarted(rows, t));
    const now = rows[index];
    const before = rows[index - 1];
    // The hill glides from the last word of one line to the first of the next, a little lower on the way.
    const hop = before ? glide((t - now.start) / (now.lead * 0.72)) : 1;
    const crest = now ? mix(before && hop < 1 ? before.crest(t) : 0, now.crest(t), hop) : 0;
    const quiet = now ? ease((t - now.end - 0.5) / 0.9) : 0;
    const voice = ease((f.out - 0.45) / 0.55) * mix(1, 0.35, 4 * hop * (1 - hop)) * mix(1, 0.6, quiet);
    const lift = (150 * k + 22 * life * (song ? knockAt(song, t) : 0)) * voice;
    const surface = (x: number) =>
      level +
      life * (11 * Math.sin(x / 150 + flow * 1.2) + 6 * Math.sin(x / 67 - flow * 1.9)) -
      mix(lift * bell(x - W / 2 - crest, 235 * k), 140 * bell(x - W / 2, 300), hand);

    const top: Point[] = [];
    for (let x = -PAST; x <= W + PAST; x += STEP) top.push([x, surface(x)]);
    if (up > 0) {
      g.beginPath();
      trace(g, top);
      g.lineTo(W + PAST, H + 200);
      g.lineTo(-PAST, H + 200);
      g.closePath();
      g.fillStyle = BLACK;
      g.fill();
    }

    const shown = (1 - ease(f.hand * 2)) * (1 - ease((1 - out) * 3));
    for (const row of shown > 0 && now ? [before, now] : []) {
      if (!row) continue;
      const swift = clamp(0.78 / row.lead, 1, 2.2);
      const rise = 340 * (1 - spring(t - row.start - 0.2 * row.lead, 1.3 * swift, 0.78));
      const sink = row === before ? 340 * glide((t - now.start) / (0.54 * now.lead)) : 0;
      const seen = shown * (1 - ease(rise / 240)) * (1 - ease(sink / 170));
      if (seen <= 0.004) continue;
      setType(g, row.size);
      const sung = row.crest(t);
      for (const { text, at, word } of row.letters) {
        const d = at - sung;
        const n = bell(d, reach);
        const x = W / 2 + at + spread(d, LENS, reach);
        const scale = 1 + LENS * n;
        g.save();
        g.translate(x, level + (214 - 128 * n * voice) * k + rise + sink);
        g.rotate(((surface(x + 6) - surface(x - 6)) / 12) * 0.5);
        g.scale(scale, scale);
        g.fillStyle = ink(litAt(word, t) * mix(0.55, 1, n), 0.27, seen);
        g.fillText(text, 0, 0);
        g.restore();
      }
    }

    const edge = beside(top, () => 20);
    const { lengths } = measure(edge);
    const at = (x: number) => lengths[Math.round((x + PAST) / STEP)];
    return {
      ...drawLine(f, edge, { ends: [at(56), at(W - 56)], seen: ease((up - 0.55) / 0.3) }),
      buttons: [-128, 0, 128].map((d): Point => [W / 2 + d, surface(W / 2 + d) + 98]) as [Point, Point, Point],
    };
  };
};
