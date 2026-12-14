// Renders scripts/story.html (Instagram story, 1080×1920) to ../marketing/instagram-story.png.
// Run `npm run dev` first, then `node scripts/story.mjs`. Needs Google Chrome.
import { mkdirSync } from "node:fs";
import { chromium } from "playwright-core";

const BASE = process.env.SITE_URL ?? "http://localhost:5810";
const DIR = new URL("../../marketing/", import.meta.url).pathname;
const CHROME = process.env.CHROME_PATH ?? "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
mkdirSync(DIR, { recursive: true });

const browser = await chromium.launch({ executablePath: CHROME, headless: true, args: ["--force-color-profile=srgb"] });
const page = await browser.newPage({ viewport: { width: 1080, height: 1920 }, deviceScaleFactor: 1 });
await page.goto(`${BASE}/scripts/story.html`, { waitUntil: "networkidle" });
await page.evaluate(() => document.fonts.ready);
await page.screenshot({ path: DIR + "instagram-story.png", type: "png" });
await browser.close();
console.log("rendered marketing/instagram-story.png");
