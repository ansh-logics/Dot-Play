import { captions } from "./caption";
import { cutOut } from "./cutout";
import { clamp, ease, glide, mix } from "./ease";
import { glyphsOf, type Shape } from "./flow";
import { shapeOf } from "./lettering";
import { lastStarted, type Song } from "./song";
import { levelLine, paintCover, restZoom, type Mode } from "./stage";

const WEIGHT = 900;
/** Words are shown together until they have been there this long, or are this many letters. */
const SHORTEST = 0.5;
const LETTERS = 13;
/** Seconds one word takes to melt into the next, and a word to come out of the drop. */
const MELT = 0.5;
const DRIP = 0.75;
/** The drop's radius while it waits. */
const DROP = 195;

/** What to show one after the other: a word, very short ones together, or the drop (null) while nobody sings. */
export function wordsOf(song: Song): Array<{ text: string | null; start: number }> {
  const shown: Array<{ text: string | null; start: number }> = song.sung.map(([, end]) => ({ text: null, start: end + 0.5 }));
  for (const { words } of song.lines.slice(song.names)) {
    let [text, start] = ["", 0];
    words.forEach((word, i) => {
      if (!text) start = word.start;
      text = text ? `${text} ${word.text}` : word.text;
      const next = words[i + 1];
      if (next && next.start - start < SHORTEST && `${text} ${next.text}`.length <= LETTERS) return;
      shown.push({ text, start });
      text = "";
    });
  }
  return shown.sort((a, b) => a.start - b.start);
}

/** Every shape with the one before it, when it begins to form, and how long that takes. */
function plan(song: Song, W: number, H: number) {
  let to: Shape = [];
  let last = -Infinity;
  return wordsOf(song).map(({ text, start }) => {
    const from = to;
    if (text) {
      const { width } = shapeOf(text, WEIGHT);
      const size = Math.min(520, H * 0.52, (W * 0.84) / width);
      to = glyphsOf(text, W / 2 - (width * size) / 2, H * 0.42 + size * 0.35, size, WEIGHT);
    } else to = [];
    const melt = Math.min(from.length && to.length ? MELT : DRIP, Math.max(0.16, (start - last) * 0.8));
    last = start;
    // A word is half there when it is sung. Out of the drop, where no word has to leave first, it is nearly whole by then.
    return { from, to, start: text ? start - melt * (from.length ? 0.53 : 0.85) : start, melt };
  });
}

/** One big word at a time, made of the cover. Each melts into the next, and into a drop while nobody sings. */
export const mercury: Mode = (song, W, H, { title, artist }) => {
  const words = song ? plan(song, W, H) : [];
  const caption = captions(song, { size: 40, smallest: 30, weight: 600, max: W * 0.86 }, [title, artist].filter(Boolean).join(" · "));

  return (f) => {
    const { g, t, flow, melt } = f;
    const seen = ease((f.out - 0.62) / 0.38);
    const index = lastStarted(words, t);
    if (f.out <= 0 || !words.length) paintCover(g, f.cover, [0, 0, W, H], { zoom: restZoom(flow) });
    else {
      const now = words[index] ?? { from: [], to: [], start: t, melt: 1 };
      cutOut(f, {
        from: now.from,
        to: now.to,
        drop: [W / 2, H * 0.42],
        at: (ago) => {
          const u = glide(f.out - f.rush * ago);
          const along = clamp((t - ago - now.start) / now.melt);
          return {
            u: mix(along, Math.round(along), f.rest),
            // The whole cover draws together into the drop, and the word grows out of it.
            born: glide((u - 0.42) / 0.58),
            radius: mix(Math.hypot(W, H) * 0.8, DROP, 1 - (1 - Math.min(1, u * 1.25)) ** 3),
          };
        },
        since: t - now.start - now.melt,
        zoom: mix(restZoom(flow), 1.12, glide(f.out)),
      });
    }
    if (words.length) melt?.prepare(f.cover, words.slice(Math.max(0, index), index + 5).flatMap((word) => word.to));
    caption(g, t, W / 2, H - 128, seen * (1 - ease(f.hand * 2)));
    return levelLine(f, H - 74, Math.min(380, W * 0.4), seen);
  };
};
