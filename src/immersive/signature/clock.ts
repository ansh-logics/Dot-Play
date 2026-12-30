import { clockParts } from "../hooks";
import { captions } from "./caption";
import { cutOut } from "./cutout";
import { clamp, ease, glide, mix } from "./ease";
import { glyphsOf, type Shape } from "./flow";
import { drawWord, setType, shapeOf } from "./lettering";
import { ink, levelLine, paintCover, restZoom, type Mode } from "./stage";

/** Seconds one minute takes to melt into the next. */
const CHANGE = 1.1;
const WEIGHT = 800;

/** The time is cut from the cover, and every minute melts into the next. The line of the song stands below. */
export const clock: Mode = (song, W, H, { title, artist }) => {
  const caption = captions(song, { size: 58, smallest: 46, weight: 700, max: W * 0.8 });
  const face = (at: Date): Shape => {
    const { hour, minute } = clockParts(at);
    const text = `${hour}:${minute}`;
    // Every time is as big as the widest one could be, so the digits never change their size.
    const size = Math.min(470, H * 0.47, (W * 0.775) / shapeOf("00:00", WEIGHT).width);
    return glyphsOf(text, W / 2 - (shapeOf(text, WEIGHT).width * size) / 2, H * 0.42 + size * 0.35, size, WEIGHT);
  };
  const words = (g: CanvasRenderingContext2D, text: string, y: number, size: number, weight: number, [lit, seen]: [lit: number, seen: number]) => {
    if (!text || seen <= 0.004) return;
    const { width } = shapeOf(text, weight);
    const scale = Math.min(size, (W * 0.8) / width);
    setType(g, scale, weight);
    g.fillStyle = ink(lit, 0.34, seen);
    drawWord(g, text, W / 2 - (width * scale) / 2, y, scale, weight);
  };

  return (f) => {
    const { g, t, flow, melt } = f;
    const now = new Date();
    const age = now.getSeconds() + now.getMilliseconds() / 1000;
    const time = face(now);
    melt?.prepare(f.cover, age > 50 ? [...time, ...face(new Date(now.getTime() + 60_000))] : time);
    // The time also stays while nobody sings.
    const u = 1 - f.here;
    if (u >= 1) {
      paintCover(g, f.cover, [0, 0, W, H], { zoom: restZoom(flow) });
      return levelLine(f, H * 0.85, Math.min(260, W * 0.36), 0);
    }
    cutOut(f, {
      from: age < CHANGE ? face(new Date(now.getTime() - 60_000)) : time,
      to: time,
      drop: [W / 2, H * 0.42],
      at: (ago) => {
        const gone = clamp(u + f.rush * ago);
        return { u: clamp((age - ago) / CHANGE), born: 1 - glide((gone - 0.05) / 0.65), radius: mix(80, Math.hypot(W, H) * 0.7, 1 - (1 - gone) ** 3) };
      },
      since: age - CHANGE,
      zoom: mix(restZoom(flow), 1.08, glide(f.here)),
    });

    // The texts wait until the cover has left their places.
    const seen = 1 - ease(u * 6);
    words(g, clockParts(now).date, H * 0.15, 32, 600, [0.35, seen]);
    // While nobody sings, the song's name stands where its words will be. The buttons take that place, too.
    const free = seen * (1 - ease(f.hand * 2));
    const idle = free * (1 - ease(f.out * 2.5));
    words(g, title, H * 0.756, 54, 700, [0.9, idle]);
    words(g, artist, H * 0.802, 30, 500, [0.35, idle]);
    caption(g, t, W / 2, H * 0.776, free * ease((f.out - 0.45) / 0.55));
    return levelLine(f, H * 0.85, Math.min(260, W * 0.36), seen);
  };
};
