// Makes public/og.png (1200×630), the picture shown when a link to the site is shared: the app's
// real S-curve player with the headline where its lyrics are, and the Android app in front of the
// cover, on the same song at the same second (scripts/og.html puts them together).
// Run `npm run dev` first, then `npm run og`. Needs Google Chrome.
import { chromium } from "playwright-core";

const BASE = process.env.SITE_URL ?? "http://localhost:5810";
const OUT = new URL("../public/og.png", import.meta.url).pathname;
const CHROME = process.env.CHROME_PATH ?? "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";

const browser = await chromium.launch({ executablePath: CHROME, headless: true, args: ["--hide-scrollbars", "--force-color-profile=srgb"] });
try {
  // A small window, so the player's words and buttons are still readable in a small preview.
  const app = await browser.newPage({ viewport: { width: 1080, height: 567 }, deviceScaleFactor: 2, colorScheme: "dark" });
  await app.goto(`${BASE}/embed/nowplaying.html?skin=scurve&song=signature&time=82&lyrics=1`, { waitUntil: "load" });
  await app.waitForSelector("body[data-ready='1']", { timeout: 20_000 });
  // The headline takes the lyrics' place. The card's grain would only make the file bigger.
  await app.addStyleTag({ content: ".scp-side, .scp-side * { visibility: hidden !important; } * { --sigp-grain: none !important; }" });
  // Let the cover decode, the album colours settle and the entrance finish.
  await app.waitForTimeout(3000);
  const player = await app.screenshot({ type: "png" });

  const card = await browser.newPage({ viewport: { width: 1200, height: 630 }, deviceScaleFactor: 1 });
  await card.route("**/og-player.png", (route) => route.fulfill({ contentType: "image/png", body: player }));
  await card.goto(`${BASE}/scripts/og.html`, { waitUntil: "load" });
  await card.evaluate(() => document.fonts.ready);
  await card.screenshot({ path: OUT, type: "png" });
  console.log("rendered public/og.png");
} finally {
  await browser.close();
}
