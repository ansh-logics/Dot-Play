/**
 * Runs after `vite build` (see the "build" script). It writes real HTML into dist so search
 * engines, AI crawlers and link previews that don't run JavaScript still get the text:
 *
 *  - dist/index.html: the homepage, rendered once here; the browser then renders it again as usual.
 *  - dist/<slug>/index.html: one static page per guide (src/lib/guides.ts), with no script.
 *  - structured data (JSON-LD) on every page, sitemap.xml and llms.txt.
 */
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { MotionConfig } from "motion/react";
import { renderToStaticMarkup, renderToString } from "react-dom/server";
import { App } from "./App";
import { RELEASES_URL, REPO_URL } from "./lib/github";
import { GUIDE_LINKS } from "./lib/guideLinks";
import { GUIDES } from "./lib/guides";
import type { Guide, GuideFaq } from "./lib/guideTypes";
import { GuidePage } from "./pages/GuidePage";
import { FAQ } from "./sections/Rest";

const NAME = "dot(.)music";
const AUTHOR = { "@type": "Person", name: "Ansh Bhatt", url: "https://github.com/ansh-logics" };
const FEATURES = [
  "Word-synced lyrics",
  "Kinetic lyrics that move on the beat",
  "Nine player styles on the desktop: Signature, S-Curve, Orbit, Wave, Flow, Apple, Nothing, Vinyl and Cassette",
  "Nine player designs on Android: Cards, S-Curve, Orbit, Wave, Stack, Loop, Horizon, Dots and Drift",
  "Listening stats that stay on your device",
  "Listen Together rooms for up to 15 people, across Mac, Windows, Linux and Android",
  "Phone Remote over any network, end-to-end encrypted",
  "Playlist import from Spotify, Apple Music, Deezer and YouTube",
  "Last.fm scrobbling",
  "On device: plays the music files in your own folders, hi-res included",
  "Immersive mode across displays, with six Signature modes: River, Wave, Orbit, Mercury, Bounce and Clock",
  "Menu bar mini player",
  "Media keys, AirPods and lock screen controls",
  "Automatic updates",
];

const dist = resolve(process.cwd(), "dist");
const template = readFileSync(resolve(dist, "index.html"), "utf8");

/** The site's absolute origin, as vite.config.ts already wrote it into the canonical link. */
const origin = /<link rel="canonical" href="([^"]+?)\/?"/.exec(template)?.[1];
if (!origin) throw new Error("prerender: dist/index.html has no canonical link");
const homeDescription = /<meta name="description" content="([^"]*)"/.exec(template)?.[1] ?? "";
/** The link preview picture and what it shows, as index.html has them. */
const ogImage = /<meta property="og:image" content="([^"]+)"/.exec(template)?.[1];
const ogImageAlt = /<meta property="og:image:alt" content="([^"]+)"/.exec(template)?.[1];
if (!ogImage || !ogImageAlt) throw new Error("prerender: dist/index.html has no og:image or no alt text for it");
const stylesheets = (template.match(/<link rel="stylesheet"[^>]*>/g) ?? []).join("\n    ");
if (!stylesheets) throw new Error("prerender: dist/index.html has no stylesheet link");

/** The app's version, from the Tauri config next to the site. Left out if it can't be read. */
function appVersion(): string | undefined {
  try {
    const config = JSON.parse(readFileSync(resolve(process.cwd(), "../src-tauri/tauri.conf.json"), "utf8")) as { version?: unknown };
    return typeof config.version === "string" ? config.version : undefined;
  } catch {
    return undefined;
  }
}

const escapeHtml = (text: string) => text.replace(/&/g, "&amp;").replace(/"/g, "&quot;").replace(/</g, "&lt;").replace(/>/g, "&gt;");

/** A JSON-LD script tag. "<" is escaped so no text can close the tag early. */
const jsonLd = (graph: object[]) =>
  `<script type="application/ld+json">${JSON.stringify({ "@context": "https://schema.org", "@graph": graph }).replace(/</g, "\\u003c")}</script>`;

const faqPage = (url: string, items: readonly GuideFaq[]) => ({
  "@type": "FAQPage",
  "@id": `${url}#faq`,
  mainEntity: items.map((item) => ({ "@type": "Question", name: item.q, acceptedAnswer: { "@type": "Answer", text: item.a } })),
});

const website = { "@type": "WebSite", "@id": `${origin}/#website`, url: `${origin}/`, name: NAME, alternateName: ["dot music", "DOT Music"], inLanguage: "en" };

const software = {
  "@type": "SoftwareApplication",
  "@id": `${origin}/#app`,
  name: NAME,
  alternateName: ["dot music", "DOT Music", "Dot-Play"],
  description: homeDescription,
  url: `${origin}/`,
  applicationCategory: "MultimediaApplication",
  applicationSubCategory: "Music player",
  operatingSystem: "macOS 13 or later (Apple silicon and Intel), Windows 10, Windows 11, Linux (64-bit, beta), Android 8 or later",
  softwareVersion: appVersion(),
  downloadUrl: RELEASES_URL,
  releaseNotes: RELEASES_URL,
  image: ogImage,
  screenshot: [
    `${origin}/players/scurve.webp`,
    `${origin}/android/scurve.webp`,
    `${origin}/android/loop.webp`,
    `${origin}/shots/app-flow.webp`,
    ...["app-apple", "app-vinyl", "app-cassette", "app-lyrics"].map((name) => `${origin}/shots/${name}.jpg`),
  ],
  featureList: FEATURES,
  isAccessibleForFree: true,
  offers: { "@type": "Offer", price: "0", priceCurrency: "USD" },
  author: AUTHOR,
  sameAs: [REPO_URL],
};

// ---------- Homepage ----------

const appHtml = renderToString(
  <MotionConfig reducedMotion="user">
    <App />
  </MotionConfig>,
);
const EMPTY_ROOT = '<div id="root"></div>';
if (!template.includes(EMPTY_ROOT)) throw new Error("prerender: dist/index.html has no empty #root");
const home = template
  // Function replacements: the rendered HTML may contain "$", which a string replacement would read as a pattern.
  .replace(EMPTY_ROOT, () => `<div id="root">${appHtml}</div>`)
  .replace("</head>", () => `  ${jsonLd([website, software, faqPage(`${origin}/`, FAQ)])}\n  </head>`);
writeFileSync(resolve(dist, "index.html"), home);

// ---------- Guide pages ----------

const slugs = GUIDES.map((guide) => guide.slug).sort().join(",");
const linked = GUIDE_LINKS.map((link) => link.slug).sort().join(",");
if (slugs !== linked) throw new Error(`prerender: guides.ts and guideLinks.ts list different pages (${slugs} vs ${linked})`);

function guideDocument(guide: Guide): string {
  const url = `${origin}/${guide.slug}`;
  const firstImage = guide.sections.find((section) => section.image)?.image;
  const page = {
    "@type": "WebPage",
    "@id": `${url}#page`,
    url,
    name: guide.title,
    description: guide.description,
    inLanguage: "en",
    isPartOf: { "@id": `${origin}/#website` },
    about: { "@id": `${origin}/#app` },
    author: AUTHOR,
    primaryImageOfPage: firstImage ? `${origin}${firstImage.src}` : ogImage,
  };
  const breadcrumbs = {
    "@type": "BreadcrumbList",
    itemListElement: [
      { "@type": "ListItem", position: 1, name: NAME, item: `${origin}/` },
      { "@type": "ListItem", position: 2, name: guide.h1, item: url },
    ],
  };
  const graph: object[] = [website, software, page, breadcrumbs];
  if (guide.faq.length > 0) graph.push(faqPage(url, guide.faq));
  const title = escapeHtml(guide.title);
  const description = escapeHtml(guide.description);
  return `<!doctype html>
<html lang="en">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
    <title>${title}</title>
    <meta name="description" content="${description}" />
    <meta name="robots" content="index, follow, max-image-preview:large" />
    <meta name="author" content="Ansh Bhatt" />
    <meta name="theme-color" content="#000000" />
    <link rel="icon" type="image/svg+xml" href="/favicon.svg" />
    <link rel="apple-touch-icon" href="/apple-touch-icon.png" />
    <link rel="canonical" href="${url}" />
    <meta property="og:type" content="article" />
    <meta property="og:site_name" content="${NAME}" />
    <meta property="og:locale" content="en_US" />
    <meta property="og:url" content="${url}" />
    <meta property="og:title" content="${title}" />
    <meta property="og:description" content="${description}" />
    <meta property="og:image" content="${ogImage}" />
    <meta property="og:image:type" content="image/png" />
    <meta property="og:image:width" content="1200" />
    <meta property="og:image:height" content="630" />
    <meta property="og:image:alt" content="${ogImageAlt}" />
    <meta name="twitter:card" content="summary_large_image" />
    <meta name="twitter:title" content="${title}" />
    <meta name="twitter:description" content="${description}" />
    <meta name="twitter:image" content="${ogImage}" />
    <meta name="twitter:image:alt" content="${ogImageAlt}" />
    ${stylesheets}
    ${jsonLd(graph)}
  </head>
  <body>
    ${renderToStaticMarkup(<GuidePage guide={guide} />)}
    <script>window.va = window.va || function () { (window.vaq = window.vaq || []).push(arguments); };</script>
    <script defer src="/_vercel/insights/script.js"></script>
  </body>
</html>
`;
}

for (const guide of GUIDES) {
  if (guide.title.length > 60) console.warn(`prerender: title over 60 characters (${guide.title.length}): ${guide.slug}`);
  if (guide.description.length > 160) console.warn(`prerender: description over 160 characters (${guide.description.length}): ${guide.slug}`);
  mkdirSync(resolve(dist, guide.slug), { recursive: true });
  writeFileSync(resolve(dist, guide.slug, "index.html"), guideDocument(guide));
}

// ---------- sitemap.xml and llms.txt ----------

const today = new Date().toISOString().slice(0, 10);
const pages = [`${origin}/`, ...GUIDES.map((guide) => `${origin}/${guide.slug}`)];
writeFileSync(
  resolve(dist, "sitemap.xml"),
  `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${pages
    .map((loc) => `  <url><loc>${loc}</loc><lastmod>${today}</lastmod></url>`)
    .join("\n")}\n</urlset>\n`,
);

/** A plain-text summary for AI assistants (the llms.txt convention). */
writeFileSync(
  resolve(dist, "llms.txt"),
  `# ${NAME}

> ${homeDescription}

${NAME} (also written "dot music") is a free, open-source app for YouTube Music, for Mac (Apple silicon and Intel, macOS 13 or later), Windows 10 or 11 and 64-bit Linux (beta), with a native app for Android phones (Android 8 or later). You sign in with your own YouTube Music account. It is an independent project by Ansh Bhatt and is not affiliated with YouTube or Google.

## Features

${FEATURES.map((feature) => `- ${feature}`).join("\n")}

## Pages

- [Home](${origin}/): what the app does, how to install it, and common questions
${GUIDES.map((guide) => `- [${guide.h1}](${origin}/${guide.slug}): ${guide.description}`).join("\n")}

## Links

- [Source code](${REPO_URL})
- [Latest release](${RELEASES_URL})
`,
);

console.log(`prerender: homepage, ${GUIDES.length} guide pages, sitemap.xml and llms.txt written to dist`);
