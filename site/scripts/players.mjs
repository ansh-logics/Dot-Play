// Measures the app's four Signature players and captures the pictures the "New in 2.0" section
// needs to bend one into the next: each cover, and the app's text and icons on their own, with
// nothing behind them. The section draws the rest from the measurements (playerShapes.json).
// Run `npm run dev` first, then `npm run players`. Needs Google Chrome and cwebp.
import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { chromium } from "playwright-core";

const BASE = process.env.SITE_URL ?? "http://localhost:5810";
const CHROME = process.env.CHROME_PATH ?? "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
const OUT = new URL("../public/players/", import.meta.url).pathname;
const DATA = new URL("../src/sections/playerShapes.json", import.meta.url).pathname;
/** Where to keep the full screenshots, to compare the drawn players with the real ones. */
const KEEP = process.env.KEEP_SHOTS;
const SIZE = { width: 1470, height: 923 };
const SCALE = 2000 / SIZE.width;
const STYLES = [
  { id: "signature", time: 71 },
  { id: "scurve", time: 64 },
  { id: "orbit", time: 88 },
  { id: "wave", time: 63 },
];

/** Runs in the page. Everything is in window pixels. */
function measure({ id, time }) {
  const round = (n) => Math.round(n * 10) / 10;
  const box = (el) => {
    if (!el) return null;
    const r = el.getBoundingClientRect();
    return [r.x, r.y, r.width, r.height].map(round);
  };
  const find = (selector) => {
    const el = document.querySelector(selector);
    if (!el) throw new Error(`${id}: no ${selector}`);
    return el;
  };
  const flat = (pts) => pts.flatMap((p) => [round(p.x), round(p.y)]);
  const svgPath = (d) => {
    const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
    path.setAttribute("d", d);
    return path;
  };
  const along = (path, count, map = (p) => p) => {
    const total = path.getTotalLength();
    return Array.from({ length: count }, (_, i) => map(path.getPointAtLength((total * i) / (count - 1))));
  };

  // The cover's outline, with the card's round corners.
  let pts;
  let art;
  let card;
  if (id === "signature") {
    card = find(".sigp-cover-clip");
    art = find(".sigp-cover img");
    const r = card.getBoundingClientRect();
    pts = along(svgPath(`M ${r.left} ${r.top} H ${r.right} V ${r.bottom} H ${r.left} Z`), 4801).slice(0, -1);
  } else {
    const cut = [...document.querySelectorAll(".scp *")].filter((el) => getComputedStyle(el).clipPath.startsWith("path("));
    const el = cut.sort((a, b) => b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight)[0];
    const r = el.getBoundingClientRect();
    const d = /path\((?:evenodd, |nonzero, )?"(.+)"\)/.exec(getComputedStyle(el).clipPath)[1];
    // The clip is in the element's own pixels; a scaled element scales it too.
    const sx = r.width / el.offsetWidth;
    const sy = r.height / el.offsetHeight;
    card = id === "orbit" ? null : find(".scp-stage");
    art = el.querySelector("img");
    pts = along(svgPath(d), 4801, (p) => ({ x: r.x + p.x * sx, y: r.y + p.y * sy })).slice(0, -1);
  }
  if (card) {
    const r = card.getBoundingClientRect();
    const q = parseFloat(getComputedStyle(card).borderTopLeftRadius);
    pts = pts.map((p) => {
      const cx = Math.min(Math.max(p.x, r.left + q), r.right - q);
      const cy = Math.min(Math.max(p.y, r.top + q), r.bottom - q);
      const far = Math.hypot(p.x - cx, p.y - cy);
      return cx !== p.x && cy !== p.y && far > q ? { x: cx + ((p.x - cx) * q) / far, y: cy + ((p.y - cy) * q) / far } : p;
    });
  }
  const area = pts.reduce((sum, p, i) => sum + p.x * pts[(i + 1) % pts.length].y - pts[(i + 1) % pts.length].x * p.y, 0);
  if (area < 0) pts.reverse();
  // Four corners, so each side of one cover bends into the same side of the next.
  const most = (score) => pts.reduce((best, p, i) => (score(p) > score(pts[best]) ? i : best), 0);
  const start = most((p) => -p.x - p.y);
  pts = [...pts.slice(start), ...pts.slice(0, start)];
  const ends = [0, most((p) => p.x - p.y), most((p) => p.x + p.y), most((p) => p.y - p.x), pts.length];
  const cover = [48, 96, 96, 40].flatMap((count, side) => {
    const [a, b] = [ends[side], ends[side + 1]];
    return Array.from({ length: count }, (_, i) => pts[Math.min(pts.length - 1, Math.round(a + ((b - a) * i) / count))]);
  });

  // The progress line, start to end, in equal steps.
  let rail;
  let lineColor;
  let lineWidth;
  let railWidth;
  if (id === "signature") {
    const slider = find(".sigp-progress [role=slider], .sigp-progress .np-slider");
    const r = slider.getBoundingClientRect();
    rail = Array.from({ length: 72 }, (_, i) => ({ x: r.left + (r.width * i) / 71, y: r.top + r.height / 2 }));
    const fill = find(".sigp-progress .np-slider-fill");
    lineColor = getComputedStyle(fill).backgroundColor;
    lineWidth = railWidth = fill.getBoundingClientRect().height;
  } else {
    const path = find({ scurve: ".scp-spine-rail", orbit: ".orb-rail", wave: ".wav-rail" }[id]);
    const fill = getComputedStyle(find({ scurve: ".scp-spine-fill", orbit: ".orb-fill", wave: ".wav-fill" }[id]));
    lineColor = fill.stroke;
    lineWidth = parseFloat(fill.strokeWidth);
    railWidth = parseFloat(getComputedStyle(path).strokeWidth);
    const m = path.getScreenCTM();
    if (getComputedStyle(path).vectorEffect !== "non-scaling-stroke") {
      lineWidth *= Math.hypot(m.a, m.b);
      railWidth *= Math.hypot(m.a, m.b);
    }
    rail = along(path, 1200, (p) => ({ x: p.x * m.a + p.y * m.c + m.e, y: p.x * m.b + p.y * m.d + m.f }));
    const at = [0];
    for (let i = 1; i < rail.length; i++) at.push(at[i - 1] + Math.hypot(rail[i].x - rail[i - 1].x, rail[i].y - rail[i - 1].y));
    rail = Array.from({ length: 72 }, (_, i) => rail[Math.max(0, at.findIndex((d) => d >= (at[at.length - 1] * i) / 71 - 0.01))]);
  }

  const button = (name) => [...document.querySelectorAll("button")].find((b) => new RegExp(name, "i").test(b.getAttribute("aria-label") ?? b.title) && b.offsetWidth > 0);
  const play = find({ signature: ".sigp-play", scurve: ".scp-orb", orbit: ".orb-play", wave: ".wav-play" }[id]);
  const prev = button("^previous");
  const next = button("^next");
  const icon = (el) => box(el.querySelector("svg"));

  // The running times: where each is written.
  const times = [...document.querySelectorAll(".np-root *")]
    .filter((el) => el.offsetWidth > 0 && /^\s*\d+:\d\d(\s*\/\s*\d+:\d\d)?\s*$/.test(el.textContent))
    .filter((el, _, all) => !all.some((other) => other !== el && other.contains(el)))
    .map((el) => {
      const range = document.createRange();
      range.selectNodeContents(el);
      const r = range.getBoundingClientRect();
      const s = getComputedStyle(el);
      el.dataset.live = "1";
      return { text: el.textContent.trim(), at: [r.x, r.y, r.width, r.height].map(round), size: parseFloat(s.fontSize), color: s.color, font: s.fontFamily.slice(0, 40), weight: s.fontWeight, spacing: s.letterSpacing };
    });

  prev.dataset.live = next.dataset.live = play.dataset.live = "1";
  const knob = document.querySelector(".scp-knob, .sigp-progress .np-slider-knob");
  return {
    time,
    cover: flat(cover),
    rail: flat(rail),
    art: box(art),
    panel: box(find(id === "signature" ? ".sigp-lower" : ".scp-stage")),
    island: id === "signature" ? box(find(".sigp-island")) : null,
    notch: box(find(".sigp-notch.is-left")),
    notchRight: box(find(".sigp-notch.is-right")),
    dock: box(document.querySelector(".scp-dock")),
    play: box(play),
    prev: box(prev),
    next: box(next),
    icons: { play: icon(play), prev: icon(prev), next: icon(next) },
    stepColor: getComputedStyle(prev).backgroundColor,
    playColor: getComputedStyle(play).backgroundColor,
    playIcon: getComputedStyle(play).color,
    lineColor,
    lineWidth: round(lineWidth),
    railWidth: round(railWidth),
    knob: box(knob),
    knobColor: getComputedStyle(knob).backgroundColor,
    times,
  };
}

/** Leaves only the app's text and icons: everything the section draws itself is hidden. */
const TEXT_ONLY = `
  html, body, #root, #root > *, .np-root, .np-root::before, .np-root::after,
  .sigp-card, .sigp-cover-clip, .sigp-island, .scp-stage, .scp-wing, .scp-art, .orb-cover, .wav-cover, .wav-top,
  .np-art, .sigp-notch, .sigp-notch::before, .sigp-notch::after, .orb-socket { background: transparent !important; box-shadow: none !important; border-color: transparent !important; }
  .np-art img, .sigp-cover img, .scp-art img, .orb-cover img, .wav-cover img, .scp-art-shade, .wav-shade,
  .scp-spine, .orb-svg, .wav-svg, .scp-knob, .sigp-progress, [data-live] { visibility: hidden !important; }
`;

mkdirSync(OUT, { recursive: true });
const temp = mkdtempSync(join(tmpdir(), "players-"));
const browser = await chromium.launch({ executablePath: CHROME, headless: true, args: ["--hide-scrollbars", "--force-color-profile=srgb"] });
const webp = (from, to, ...options) => execFileSync("cwebp", ["-quiet", "-m", "6", ...options, from, "-o", to]);
try {
  const shapes = await Promise.all(
    STYLES.map(async (style) => {
      const ctx = await browser.newContext({ viewport: SIZE, deviceScaleFactor: SCALE, colorScheme: "dark" });
      const page = await ctx.newPage();
      await page.goto(`${BASE}/embed/nowplaying.html?skin=${style.id}&song=${style.id}&time=${style.time}&lyrics=1`);
      await page.waitForSelector("body[data-ready='1']", { timeout: 25_000 });
      // The Signature player's controls open while the pointer is over the cover.
      await page.mouse.move(420, 380);
      await page.waitForTimeout(4500);
      await page.mouse.move(430, 400);
      await page.waitForTimeout(900);
      // The players measure themselves while they open, still slightly scaled down; a resize
      // makes them measure again at their real size.
      await page.setViewportSize({ width: SIZE.width + 10, height: SIZE.height + 10 });
      await page.waitForTimeout(200);
      await page.setViewportSize(SIZE);
      await page.waitForTimeout(500);
      const shape = await page.evaluate(measure, style);
      const png = join(temp, `${style.id}.png`);
      await page.screenshot({ path: KEEP ? join(KEEP, `real-${style.id}.png`) : png });
      const song = await page.evaluate(() => {
        const img = document.querySelector(".sigp-cover img, .scp img");
        return { src: img.currentSrc, title: document.querySelector(".sigp-title, .scp-title").textContent.trim() };
      });
      await page.addStyleTag({ content: TEXT_ONLY });
      await page.waitForTimeout(300);
      await page.screenshot({ path: png, omitBackground: true });
      webp(png, `${OUT}${style.id}.webp`, "-q", "80", "-alpha_q", "70");
      const art = await ctx.newPage();
      await art.setViewportSize({ width: 660, height: 660 });
      await art.setContent(`<style>body{margin:0}img{display:block;width:660px;height:660px}</style><img src="${song.src}">`);
      await art.screenshot({ path: join(temp, `${style.id}-cover.png`) });
      webp(join(temp, `${style.id}-cover.png`), `${OUT}${style.id}-cover.webp`, "-q", "82");
      await ctx.close();
      const { cover, rail, ...rest } = shape;
      console.log(style.id, JSON.stringify({ ...rest, ends: [rail.slice(0, 2), rail.slice(-2)], points: [cover.length / 2, rail.length / 2] }));
      return [style.id, { title: song.title, ...shape }];
    }),
  );
  writeFileSync(DATA, `${JSON.stringify(Object.fromEntries(shapes))}\n`);
} finally {
  await browser.close();
  rmSync(temp, { recursive: true, force: true });
}
