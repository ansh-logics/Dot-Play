// Renders scripts/discord-story.html (Instagram story, 1080×1920) to ../marketing/discord/instagram-story.png.
// Run `node scripts/discord-story.mjs` from site/. Needs Google Chrome. No dev server needed.
import { mkdirSync } from "node:fs";
import { chromium } from "playwright-core";

const HTML = new URL("./discord-story.html", import.meta.url).href;
const DIR = new URL("../../marketing/discord/", import.meta.url).pathname;
const CHROME = process.env.CHROME_PATH ?? "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
mkdirSync(DIR, { recursive: true });

const browser = await chromium.launch({ executablePath: CHROME, headless: true, args: ["--force-color-profile=srgb"] });
const page = await browser.newPage({ viewport: { width: 1080, height: 1920 }, deviceScaleFactor: 1 });
await page.goto(HTML, { waitUntil: "networkidle" });
await page.evaluate(() => document.fonts.ready);
await page.screenshot({ path: DIR + "instagram-story.png", type: "png" });
await browser.close();
console.log("rendered marketing/discord/instagram-story.png");
