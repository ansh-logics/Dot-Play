import { bell, clamp, ease, glide, mix, spread, TAU } from "./ease";
import { setType, shapeOf, spaceWidth, type Letter } from "./lettering";
import { beside, measure, smoothThrough, spotOn, trace, type Point } from "./paths";
import { knockAt, litAt, voiceAt, type Song, type SungWord } from "./song";
import { BLACK, buttonsOn, drawLine, ink, paintCover, restZoom, swell, type Mode } from "./stage";

/** Half the height of the closed river: a black line with the progress inside. */
const CLOSED = 13;
const LENS = 0.62;
/** The longest straight piece that stays inside the river's bends. */
const STRAIGHT = 330;
const STEP = 10;
/** The curve goes on past the sides of the display. */
const PAST = 160;

/**
 * All words of the song in a row, and what is at the sung place at any time. The name rests
 * there until someone sings, and in a break the next words are already in sight.
 */
function row(song: Song, size: number, W: number) {
  const letters: Array<Letter & { word: SungWord }> = [];
  const keys: Array<[time: number, place: number]> = [];
  const note = (time: number, place: number) => {
    if (!keys.length || time > keys[keys.length - 1][0] + 0.02) keys.push([time, place]);
  };
  const space = spaceWidth() * 1.15 * size;
  let x = 0;
  let part = -1;
  song.lines.forEach((line, n) => {
    const here = song.parts.findIndex(([start, end]) => line.start >= start && line.start <= end);
    const opens = here !== part;
    if (opens && part >= 0) {
      note(song.parts[part][1] + 1.6, x - size * 0.6);
      x += size * 3.2;
    }
    const name = n < song.names;
    const from = x;
    line.words.forEach((word, i) => {
      const { letters: shape, width } = shapeOf(word.text);
      const middle = x + (width * size) / 2;
      if (opens && i === 0 && !name) {
        if (part < 0) note(0, middle - size * 4.2);
        note(line.start - 1.1, middle - size * 2.6);
      }
      for (const letter of shape) letters.push({ text: letter.text, at: x + letter.at * size, width: letter.width * size, word });
      if (!name) note(word.start + Math.min(0.2, (word.end - word.start) / 2), middle);
      x += width * size + space;
    });
    if (name) {
      // All of the name is in sight. One that is too long runs through.
      const room = Math.min((x - space - from) / 2, W * 0.36);
      note(n ? line.start + 0.7 : 0, from + room - size * 0.4);
      note(line.end - 1, x - space - room + size * 0.4);
    }
    part = here;
    x += size * 1.4;
  });
  const last = song.parts[song.parts.length - 1];
  note(last[1] + 1.6, x);
  return { letters, place: smoothThrough(keys) };
}

/** The progress line opens, and the words run through it. */
export const river: Mode = (song, W, H) => {
  const k = clamp(W / 1600, 0.66, 1);
  const size = 92 * k;
  const reach = 300 * k;
  const words = song && row(song, size, W);
  const turn = song?.rtl ? -1 : 1;
  const middleIndex = Math.round((W * 0.494 + PAST) / STEP);

  return (f) => {
    const { g, t, flow, life } = f;
    paintCover(g, f.cover, [0, 0, W, H], { zoom: restZoom(flow) });

    const bed: Point[] = [];
    for (let x = -PAST; x <= W + PAST; x += STEP) {
      bed.push([x, H * 0.52 + 158 * Math.sin((TAU * 0.92 * x) / W + 0.55 + 0.16 * Math.sin(flow * 0.45)) + 18 * Math.sin(x / 210 - flow * 0.5)]);
    }
    const track = measure(bed);
    const middle = track.lengths[middleIndex];
    const far = Math.max(middle, track.total - middle);
    // It opens from the sung place outwards, and closes from both sides back to it.
    const open = (d: number) => glide(f.out * 1.5 - 0.5 * Math.min(1, Math.abs(d) / far));
    const knock = song ? knockAt(song, t) * life : 0;
    const hand = glide(f.hand);
    const line = ease(f.here * 2);
    // In a break it runs calm and even.
    const voice = song ? ease(voiceAt(song.parts, t)) : 0;
    const lens = LENS * mix(0.25, 1, voice);
    const half = (i: number) => {
      const d = track.lengths[i] - middle;
      const sung = open(d) * k * (57 + 58 * mix(0.3, 1, voice) * bell(d, 330 * k) + 9 * knock * bell(d, 260) + 4 * life * Math.sin(track.lengths[i] / 88 - flow * 2.1));
      return (CLOSED + mix(sung, swell(d), hand)) * Math.max(line, hand);
    };
    const halves = bed.map((_, i) => half(i));

    g.save();
    g.beginPath();
    trace(g, beside(bed, (i) => -halves[i]));
    trace(g, beside(bed, (i) => halves[i]).reverse(), "line");
    g.closePath();
    g.fillStyle = BLACK;
    g.fill();
    if (words && f.out > 0 && f.hand < 0.5) {
      g.clip();
      setType(g, size);
      const now = words.place(t);
      const shown = 1 - ease(f.hand * 2);
      for (const letter of words.letters) {
        const d = turn * (letter.at - now);
        if (d < -far - 200 || d > far + 200) continue;
        const s = middle + d + spread(d, lens, reach);
        if (s < 20 || s > track.total - 20) continue;
        const { x, y, angle } = spotOn(track, s);
        const o = open(s - middle);
        const seen = shown * ease((o - 0.35) / 0.5) * ease((x - 46) / 130) * ease((W - 46 - x) / 130);
        if (seen <= 0) continue;
        // A word that can't bend stays short enough for the bend it is in.
        const scale = Math.min(1 + lens * bell(d, reach), (STRAIGHT * k) / letter.width) * mix(0.62, 1, o);
        const { word } = letter;
        const lit = t < word.on ? 0.04 : t < word.off ? litAt(word, t) : mix(1, 0.3, ease((t - word.off) / 0.5));
        g.save();
        g.translate(x, y);
        g.rotate(angle);
        g.scale(scale, scale);
        g.fillStyle = ink(Math.max(0.04, lit), 0.34, seen);
        g.fillText(letter.text, 0, size * 0.293);
        g.restore();
      }
    }
    g.restore();

    const edge = beside(bed, (i) => Math.max(0, halves[i] - CLOSED));
    const at = (x: number) => Math.round((x + PAST) / STEP);
    const lower = measure(edge);
    return {
      ...drawLine(f, edge, { ends: [lower.lengths[at(56)], lower.lengths[at(W - 56)]], seen: Math.max(line, hand) }),
      buttons: buttonsOn(track, middle),
    };
  };
};
