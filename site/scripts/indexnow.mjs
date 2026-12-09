// Tells Bing (and the other IndexNow search engines) that the site's pages changed, so they
// re-crawl now instead of on their own schedule. Run by .github/workflows/indexnow.yml after a
// push to main that touches the site, or by hand: `node site/scripts/indexnow.mjs [--dry-run]`.
//
// The key is public by design: IndexNow checks that the same key is served from the site
// (site/public/<key>.txt), which proves the request comes from the site's owner.
const SITE = "https://dot-music.anshbhatt.space";
const KEY = "e57147b92c64060c30ffad9927f57e35";
const KEY_URL = `${SITE}/${KEY}.txt`;
const dryRun = process.argv.includes("--dry-run");

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** The key file only exists once a deploy that includes it is live; wait for it (up to 5 minutes). */
async function keyIsLive() {
  for (let attempt = 0; attempt < 30; attempt++) {
    const response = await fetch(KEY_URL).catch(() => null);
    if (response?.ok && (await response.text()).trim() === KEY) return true;
    if (dryRun) return false;
    await sleep(10_000);
  }
  return false;
}

const live = await keyIsLive();
if (!live && !dryRun) {
  console.error(`indexnow: ${KEY_URL} is not live, so the request would be rejected`);
  process.exit(1);
}

// The live sitemap is the list of pages (src/prerender.tsx writes it on every build).
const sitemap = await fetch(`${SITE}/sitemap.xml`).then((response) => (response.ok ? response.text() : ""));
const urlList = [...sitemap.matchAll(/<loc>([^<]+)<\/loc>/g)].map((match) => match[1]);
if (urlList.length === 0) {
  console.error("indexnow: no pages found in the live sitemap");
  process.exit(1);
}

const body = { host: new URL(SITE).host, key: KEY, keyLocation: KEY_URL, urlList };
if (dryRun) {
  console.log(`indexnow (dry run): key file live: ${live}; would submit ${urlList.length} pages`);
  console.log(JSON.stringify(body, null, 2));
  process.exit(0);
}

const response = await fetch("https://api.indexnow.org/indexnow", {
  method: "POST",
  headers: { "Content-Type": "application/json; charset=utf-8" },
  body: JSON.stringify(body),
});
// 200 and 202 both mean the pages were accepted.
if (!response.ok) {
  console.error(`indexnow: rejected with ${response.status} ${await response.text()}`);
  process.exit(1);
}
console.log(`indexnow: submitted ${urlList.length} pages (${response.status})`);
