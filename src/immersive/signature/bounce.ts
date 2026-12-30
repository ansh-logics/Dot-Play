import { ballAt, DIP, hopsOf, landingsOf, placeOn, pressOn, riddenAt, rides, type Spot, type Stop } from "./ball";
import { bell, clamp, ease, glide, knock, mix, spring, TAU } from "./ease";
import { drawWord, layRow, movesApart, setType, shapeOf } from "./lettering";
import { lastStarted, leadOf, litAt, phrasesOf, type Song } from "./song";
import { BLACK, ink, levelLine, lifted, paintGrown, type Mode } from "./stage";

/** The ball goes on after the last word, for as long as an ending may take. */
const ENDING_S = 300;

function plan(song: Song, W: number, k: number, r: number) {
  const room = W * 0.85;
  const lines = phrasesOf(song.lines, room / (128 * k));
  const rows = lines.map((line, i) => {
    const { places, width } = layRow(line.words, song.rtl);
    const size = Math.min(236 * k, room / width);
    const lead = leadOf(lines[i - 1], line, 0.5);
    return { size, start: line.start - lead, lead, words: places.map(({ word, x, width: wide }) => ({ word, x: (x - width / 2) * size, width: wide * size })) };
  });

  const spots = rows.flatMap(({ size, words }) => words.map(({ word, x, width }): Spot => ({ word, left: W / 2 + x, width, size })));
  const landings = landingsOf(spots, { r, k, rtl: song.rtl });
  const stops = hopsOf(landings, landings[landings.length - 1].start + ENDING_S);
  const ridden = new Map(stops.filter(rides).map((stop) => [stop.word, stop]));
  // A line stays until the ball has ridden to the end of its last word.
  rows.forEach((row, i) => {
    const words = rows[i - 1]?.words;
    const before = words && ridden.get(words[words.length - 1].word);
    if (!before) return;
    const until = lines[i].start;
    row.start = Math.min(until - 0.2, Math.max(row.start, before.leave));
    row.lead = until - row.start;
  });
  return { rows, stops, ridden };
}

/** A long word lights up as far as the ball has come, and its letters give way under it. */
function drawRidden(g: CanvasRenderingContext2D, ride: Stop, t: number, sink: number, inked: (lit: number) => string): void {
  const { word, left, width, size } = ride;
  const x = placeOn(ride, t) - left;
  if (t < ride.leave + 0.1) {
    const way = ride.to < ride.x ? -1 : 1;
    const from = way > 0 ? 0 : width;
    const soft = size * 0.2;
    // The light is with the ball, and through the whole word when the ball leaves.
    const reached = Math.abs(x - from) + riddenAt(ride, t) * (width + soft - Math.abs(ride.to - left - from));
    const head = mix(-soft, reached, ease((t - ride.start + 0.03) / 0.13));
    const light = g.createLinearGradient(from + way * (head - soft), 0, from + way * (head + soft), 0);
    light.addColorStop(0, inked(1));
    light.addColorStop(1, inked(0));
    g.fillStyle = light;
  }
  const apart = movesApart(word.text);
  for (const letter of shapeOf(word.text).letters) {
    const at = letter.at * size;
    g.fillText(letter.text, at, sink * (apart ? bell(at - x, size * 0.45) : 1));
  }
}

/**
 * The dot of dot(.)music sings along: it hops from word to word and rolls over the long ones.
 * While nobody sings the words stay, and it hops slowly where it is.
 */
export const bounce: Mode = (song, W, H) => {
  const k = clamp(W / 1600, 0.62, 1);
  const r = 60 * k;
  const base = H * 0.66;
  const full = Math.hypot(W, H) * 0.66;
  const show = song && plan(song, W, k, r);

  return (f) => {
    const { g, t, life } = f;
    const flood = 1 - glide(f.out * 1.5);
    const seen = 1 - ease(flood * 2.2);
    g.fillStyle = BLACK;
    g.fillRect(0, 0, W, H);

    const under = show?.stops[Math.max(0, lastStarted(show.stops, t))];
    if (show && seen > 0) {
      let sung = 0;
      for (const { start, lead } of show.rows.slice(1)) {
        if (t <= start) break;
        sung += t - start > 3 ? 1 : spring(t - start, 1.3 * clamp(0.5 / lead, 1, 2.1), 0.76);
      }
      show.rows.forEach(({ size, words }, i) => {
        const d = i - sung;
        if (d < -0.56 || d > 1.35) return;
        const scale = d > 0 ? mix(1, 0.36, ease(d)) : 1;
        const y = d > 0 ? mix(base, H * 0.85, ease(d)) : base + d * 800;
        // The buttons take the place of the line that waits; the one that leaves is gone before it reaches the edge.
        const waiting = d > 0 ? mix(1, 1 - ease(f.hand * 2), ease(d * 1.6)) * ease((1.35 - d) / 0.35) : 1 - ease((-d - 0.2) / 0.36);
        if (seen * waiting <= 0.004) return;
        const inked = (lit: number) => ink(lit, 0.25, seen * waiting);
        setType(g, size);
        for (const { word, x } of words) {
          const ride = d < 0.5 && t > word.start - 0.05 ? show.ridden.get(word) : undefined;
          const hit = ((ride ? 0 : knock(t - word.start, 2.6, 0.32)) + (under?.slow && under.word === word ? 0.45 * knock(t - under.start, 1.7, 0.4) : 0)) * life;
          g.save();
          g.translate(W / 2 + x * scale, y + 24 * k * hit);
          g.scale(scale, scale * (1 - 0.1 * hit));
          g.fillStyle = inked(d < 0.5 ? litAt(word, t) : 0);
          if (ride) drawRidden(g, ride, t, DIP * k * life * pressOn(ride, t), inked);
          else drawWord(g, word.text, 0, 0, size);
          g.restore();
        }
      });
    }

    if (flood >= 1 || !show) paintGrown(f, [0, 0, W, H], 1);
    else {
      const ball = ballAt(show.stops, t, { base, r, k, life, rest: f.rest });
      const round = ease(flood * 5);
      const home = ease(flood * 1.6);
      const grow = mix(1, full / r, flood);
      const rx = Math.max(1, mix(ball.rx, r, round) * grow);
      const ry = Math.max(1, mix(ball.ry, r, round) * grow);
      const x = mix(ball.x, W / 2, home);
      const y = mix(ball.y, H / 2, home);
      const box = 4.1 * Math.max(rx, ry);
      g.save();
      g.beginPath();
      g.ellipse(x, y, rx, ry, ball.turn * (1 - round), 0, TAU);
      g.clip();
      // The cover rolls with the ball. As it grows it turns upright the short way.
      g.translate(x, y);
      g.rotate(Math.atan2(Math.sin(ball.spin), Math.cos(ball.spin)) * (1 - round));
      g.translate(-x, -y);
      paintGrown(f, [x - box / 2, y - box / 2, box, box], ease(flood * 1.1));
      g.globalCompositeOperation = "lighten";
      g.fillStyle = `rgb(${lifted(f.cover.accent, 1 - round).join(", ")})`;
      g.fill();
      g.restore();
    }
    return levelLine(f, H - 66, W * 0.425, seen);
  };
};
