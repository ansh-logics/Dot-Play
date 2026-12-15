import { invoke } from "@tauri-apps/api/core";
import type { ArtworkPalette } from "./useArtworkPalette";
import { paletteFromImage } from "./useArtworkPalette";
import { isTauriEnvironment } from "./search";
import type { PlayerSkinId } from "./playerSkins";
import type { ThemeMode } from "./artworkTheme";

/**
 * The song poster for the lock screen and the desktop (macOS), drawn on a canvas at a display's
 * exact pixel size and handed to the backend as a JPEG (src-tauri/src/wallpaper).
 *
 * Ambient glow: a dark screen with the cover in the middle, lit from behind by its own colours
 * (a blurred copy that spreads out from it and fades into the dark), and the song name and artist under it. The
 * player style picks the type (Apple: the system font; Nothing: Doto in capitals with a red dot
 * and a softer glow; Vinyl and Cassette use Apple for now), the app colours pick the dark (the
 * album's darkest colour, or near black when Fixed).
 *
 * JPEG, encoded off the main thread with `toBlob`: a full-size PNG takes long enough to encode
 * to stutter the app at every song change. In the app the cover is downloaded by the backend
 * (`wallpaper_artwork`): WebKit won't let a canvas read an image it already cached without CORS,
 * which the Now Playing screen does with the same cover.
 */

export interface Rect {
  x: number;
  y: number;
  w: number;
  h: number;
}

export interface PosterLayout {
  /** The sharp cover. */
  art: Rect;
  title: Rect;
  artist: Rect;
}

export interface PosterInput {
  title: string;
  artist: string;
  artworkUrl: string | null;
  skin: PlayerSkinId;
  theme: ThemeMode;
}

export type PosterStyle = "apple" | "nothing";

export interface PosterKeyInput {
  videoId: string;
  skin: PlayerSkinId;
  theme: ThemeMode;
  width: number;
  height: number;
}

/** A decoded cover, from an <img> (outside the app) or an ImageBitmap (in it). */
interface Cover {
  source: CanvasImageSource;
  width: number;
  height: number;
}

/** Bumped when the poster's design changes, so posters stored on disk are drawn again. */
const POSTER_VERSION = "12";

/** The cover's side and top, and where the song name's middle sits, as fractions of the height. */
// The top quarter is left to the lock screen's clock; the bottom fifth to the user's picture.
const ART_SIZE = 0.36;
const ART_TOP = 0.27;
const TITLE_CENTRE = 0.705;
const TITLE_HEIGHT = 0.042;
const TEXT_GAP = 0.008;
const ARTIST_HEIGHT = 0.028;
/** The text column, as a fraction of the width. */
const TEXT_WIDTH = 0.7;
const POSTER_ART_SIZE = "=w2400-h2400-l90-rj";
const JPEG_QUALITY = 0.9;
/** The glow is blurred at this size, then stretched (about 14 times on a Retina screen). */
const GLOW_PX = 160;
/** Box-blur radius in glow pixels; four passes are close to a Gaussian blur. */
const GLOW_BLUR_RADIUS = 9;
const GLOW_BLUR_PASSES = 4;
/** The glow's size, as a multiple of the cover's side. */
const GLOW_SCALE = 3.2;
/** Grain strength (alpha of a random grey tile): enough to break up banding, too faint to see. */
const GRAIN_ALPHA = 0.035;
const GRAIN_TILE_PX = 128;
/** Decoded covers kept for reuse (current song, next song, a few recent). */
const IMAGE_CACHE_SIZE = 6;

const NOTHING_RED = "#d71921";

export function posterStyle(skin: PlayerSkinId): PosterStyle {
  return skin === "nothing" ? "nothing" : "apple";
}

/** Where the sharp cover, the song name and the artist go on a `width` × `height` poster. */
export function posterLayout(width: number, height: number): PosterLayout {
  const titleH = TITLE_HEIGHT * height;
  const artistH = ARTIST_HEIGHT * height;
  const textW = TEXT_WIDTH * width;
  const textX = (width - textW) / 2;
  const titleY = TITLE_CENTRE * height - titleH / 2;
  // Square and centred, never wider than half the screen (a tall display).
  const side = Math.min(ART_SIZE * height, 0.5 * width);
  return {
    art: { x: (width - side) / 2, y: ART_TOP * height, w: side, h: side },
    title: { x: textX, y: titleY, w: textW, h: titleH },
    artist: { x: textX, y: titleY + titleH + TEXT_GAP * height, w: textW, h: artistH },
  };
}

/**
 * The part of a `sourceW` × `sourceH` cover that fills a `targetW` × `targetH` screen, taken from
 * the middle. `zoom` (from the artwork palette) first crops off baked-in letterbox bars.
 */
export function coverCrop(sourceW: number, sourceH: number, targetW: number, targetH: number, zoom: number): Rect {
  const visibleW = sourceW / Math.max(zoom, 1);
  const visibleH = sourceH / Math.max(zoom, 1);
  const ratio = targetW / targetH;
  const w = visibleW / visibleH > ratio ? visibleH * ratio : visibleW;
  const h = w / ratio;
  return { x: (sourceW - w) / 2, y: (sourceH - h) / 2, w, h };
}

/**
 * The best cover for a full-screen poster: the largest one Google's image server sends, or for a
 * YouTube video the wide `maxresdefault` thumbnail, which has no letterbox bars. Other addresses
 * are left as they are.
 */
export function posterArtworkUrl(url: string): string {
  const video = /^https:\/\/i\.ytimg\.com\/vi\/([^/]+)\/[a-z]*default\.jpg/.exec(url);
  if (video) return `https://i.ytimg.com/vi/${video[1]}/maxresdefault.jpg`;
  if (!/(googleusercontent\.com|ggpht\.com)\//.test(url)) return url;
  return url.replace(/=[wsh]\d[^/]*$/, "") + POSTER_ART_SIZE;
}

/** The name a drawn poster is stored under: 32 hex characters, the same for the same poster. */
export async function posterCacheKey(input: PosterKeyInput): Promise<string> {
  const text = [POSTER_VERSION, input.videoId, input.skin, input.theme, input.width, input.height].join("|");
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0"))
    .join("")
    .slice(0, 32);
}

/** Draws the poster and returns it as JPEG base64 (without the `data:` prefix). */
export async function renderPoster(input: PosterInput, width: number, height: number): Promise<string> {
  const style = posterStyle(input.skin);
  const art = input.artworkUrl ? await loadCover(input.artworkUrl) : null;
  // A cover that didn't load (offline, a moment's network trouble) would leave a black poster
  // stored for good: fail instead, so the next song change tries again.
  if (input.artworkUrl && !art) throw new Error("Poster cover unavailable");
  // Colours (and the `zoom` that crops baked-in letterbox bars) come from the cover already
  // downloaded. Loading it again in the page can be refused by WebKit when Now Playing showed
  // the same cover first, which left some posters black.
  const palette = art ? readPalette(art) : null;
  const fonts = posterFonts(style);
  await Promise.all([document.fonts.load(fonts.title), document.fonts.load(fonts.artist)]).catch(() => {});

  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("No 2D canvas");
  const dark = backgroundColour(style, input.theme, palette);
  const layout = posterLayout(width, height);

  ctx.fillStyle = dark;
  ctx.fillRect(0, 0, width, height);
  if (art) {
    const crop = coverCrop(art.width, art.height, 1, 1, palette?.zoom ?? 1);
    drawGlow(ctx, art, crop, layout.art, style, dark);
    drawArt(ctx, art, crop, layout.art, style);
  }
  drawGrain(ctx, width, height);
  drawText(ctx, input, layout, fonts, style);

  return encodeJpeg(canvas);
}

function readPalette(art: Cover): ArtworkPalette | null {
  try {
    return paletteFromImage(art.source, art.width, art.height);
  } catch {
    return null;
  }
}

/** Lightness of the poster's background in album-colour mode (Now Playing's base is 9%). */
const POSTER_BASE_LIGHTNESS = 14;

/** The dark around the glow: near black for Nothing and Fixed, the album's darkest otherwise. */
function backgroundColour(style: PosterStyle, theme: ThemeMode, palette: ArtworkPalette | null): string {
  if (style === "nothing" || theme === "fixed" || !palette) return "#050505";
  return posterBase(palette.base);
}

/**
 * The palette's base colour a little lighter, so the album's colour still reads on a whole
 * screen instead of looking black. Anything not in the palette's `hsl(h s% l%)` form is kept.
 */
export function posterBase(base: string): string {
  const match = /^hsl\((\d+) (\d+)% \d+%\)$/.exec(base);
  return match ? `hsl(${match[1]} ${match[2]}% ${POSTER_BASE_LIGHTNESS}%)` : base;
}

interface PosterFonts {
  title: string;
  artist: string;
}

function cssFamily(variable: string, fallback: string): string {
  if (typeof document === "undefined") return fallback;
  const value = getComputedStyle(document.documentElement).getPropertyValue(variable).trim();
  return value || fallback;
}

/** Canvas font strings at a 64px reference size; `drawText` scales them to the layout. */
function posterFonts(style: PosterStyle): PosterFonts {
  if (style === "nothing") {
    const dot = cssFamily("--font-dot", '"Doto", monospace');
    return { title: `800 64px ${dot}`, artist: `600 64px ${dot}` };
  }
  const heading = cssFamily("--font-heading", "-apple-system, sans-serif");
  return { title: `700 64px ${heading}`, artist: `500 64px ${heading}` };
}

const covers = new Map<string, Promise<Cover | null>>();

/**
 * Loads and decodes a cover once (the current and next song's stay cached): the poster-sized
 * address first, the original if that one doesn't exist.
 */
function loadCover(url: string): Promise<Cover | null> {
  const cached = covers.get(url);
  if (cached) return cached;
  const best = posterArtworkUrl(url);
  const loading = fetchCover(best)
    .then((cover) => cover ?? (best === url ? null : fetchCover(url)))
    .then((cover) => {
      if (!cover) covers.delete(url);
      return cover;
    });
  covers.set(url, loading);
  while (covers.size > IMAGE_CACHE_SIZE) {
    const oldest = covers.keys().next().value;
    if (oldest === undefined) break;
    covers.delete(oldest);
  }
  return loading;
}

async function fetchCover(url: string): Promise<Cover | null> {
  if (isTauriEnvironment()) {
    try {
      const bytes = await invoke<ArrayBuffer>("wallpaper_artwork", { url });
      const bitmap = await createImageBitmap(new Blob([bytes]));
      return { source: bitmap, width: bitmap.width, height: bitmap.height };
    } catch {
      return null;
    }
  }
  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.decoding = "async";
    img.onload = () => {
      img
        .decode()
        .catch(() => {})
        .then(() => resolve({ source: img, width: img.naturalWidth, height: img.naturalHeight }));
    };
    img.onerror = () => resolve(null);
    img.src = url;
  });
}

function encodeJpeg(canvas: HTMLCanvasElement): Promise<string> {
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (!blob) {
          reject(new Error("The poster couldn't be encoded"));
          return;
        }
        const reader = new FileReader();
        reader.onload = () => resolve(String(reader.result).split(",")[1] ?? "");
        reader.onerror = () => reject(reader.error ?? new Error("The poster couldn't be read"));
        reader.readAsDataURL(blob);
      },
      "image/jpeg",
      JPEG_QUALITY,
    );
  });
}

/**
 * Blurs RGBA pixels in place with one horizontal and one vertical box pass of `radius`. Done in
 * code because the app's WebKit ignores canvas `filter`; on a small glow it takes a millisecond.
 */
export function boxBlur(data: Uint8ClampedArray, width: number, height: number, radius: number): void {
  const copy = new Float32Array(data.length);
  const span = radius * 2 + 1;
  for (const horizontal of [true, false]) {
    copy.set(data);
    for (let y = 0; y < height; y += 1) {
      for (let x = 0; x < width; x += 1) {
        const sum = [0, 0, 0, 0];
        for (let k = -radius; k <= radius; k += 1) {
          const sx = horizontal ? Math.min(width - 1, Math.max(0, x + k)) : x;
          const sy = horizontal ? y : Math.min(height - 1, Math.max(0, y + k));
          const i = (sy * width + sx) * 4;
          sum[0] += copy[i];
          sum[1] += copy[i + 1];
          sum[2] += copy[i + 2];
          sum[3] += copy[i + 3];
        }
        const o = (y * width + x) * 4;
        data[o] = sum[0] / span;
        data[o + 1] = sum[1] / span;
        data[o + 2] = sum[2] / span;
        data[o + 3] = sum[3] / span;
      }
    }
  }
}

/**
 * How much of the glow is kept at a point of its square (-1…1 on both axes): all of it in the
 * middle, none at the edge, easing out with a long soft tail. The distance is measured as a
 * rounded square (a superellipse), so the light keeps the cover's shape without a hard outline.
 */
export function glowMask(x: number, y: number): number {
  const d = Math.min(1, (x ** 4 + y ** 4) ** 0.25);
  const t = Math.min(1, Math.max(0, (d - 0.25) / 0.75));
  const eased = t * t * (3 - 2 * t);
  return (1 - eased) ** 1.5;
}

/**
 * A faint random grain over the whole poster. Dark, smooth gradients stored at 8 bits per colour
 * (and then as JPEG) show steps like contour lines; a little noise hides them, as film grain does.
 */
function drawGrain(ctx: CanvasRenderingContext2D, width: number, height: number): void {
  const tile = document.createElement("canvas");
  tile.width = GRAIN_TILE_PX;
  tile.height = GRAIN_TILE_PX;
  const tileCtx = tile.getContext("2d");
  if (!tileCtx) return;
  const noise = tileCtx.createImageData(GRAIN_TILE_PX, GRAIN_TILE_PX);
  for (let i = 0; i < noise.data.length; i += 4) {
    const grey = Math.random() * 255;
    noise.data[i] = grey;
    noise.data[i + 1] = grey;
    noise.data[i + 2] = grey;
    noise.data[i + 3] = 255;
  }
  tileCtx.putImageData(noise, 0, 0);
  const pattern = ctx.createPattern(tile, "repeat");
  if (!pattern) return;
  ctx.save();
  ctx.globalAlpha = GRAIN_ALPHA;
  ctx.fillStyle = pattern;
  ctx.fillRect(0, 0, width, height);
  ctx.restore();
}

/**
 * The light behind the cover: a small copy of the cover on the background colour, blurred so its
 * colours spread out and fade into that same colour, lifted a little away from it so the light
 * reads as light, then stretched to almost three times the cover's size behind it. Fading into
 * the background itself (not into transparent black) leaves no dark ring where the glow ends.
 */
function drawGlow(
  ctx: CanvasRenderingContext2D,
  art: Cover,
  crop: Rect,
  rect: Rect,
  style: PosterStyle,
  dark: string,
): void {
  const layer = document.createElement("canvas");
  layer.width = GLOW_PX;
  layer.height = GLOW_PX;
  const layerCtx = layer.getContext("2d", { willReadFrequently: true });
  if (!layerCtx) return;
  layerCtx.fillStyle = dark;
  layerCtx.fillRect(0, 0, GLOW_PX, GLOW_PX);
  const lit = Math.round(GLOW_PX * 0.36);
  const at = (GLOW_PX - lit) / 2;
  layerCtx.imageSmoothingEnabled = true;
  layerCtx.imageSmoothingQuality = "high";
  layerCtx.globalAlpha = style === "nothing" ? 0.55 : 0.9;
  layerCtx.drawImage(art.source, crop.x, crop.y, crop.w, crop.h, at, at, lit, lit);

  const pixels = layerCtx.getImageData(0, 0, GLOW_PX, GLOW_PX);
  const data = pixels.data;
  // The background as the canvas stores it, read before the blur from a corner it never reaches.
  const base = [data[0], data[1], data[2]];
  for (let pass = 0; pass < GLOW_BLUR_PASSES; pass += 1) boxBlur(data, GLOW_PX, GLOW_PX, GLOW_BLUR_RADIUS);
  for (let y = 0; y < GLOW_PX; y += 1) {
    for (let x = 0; x < GLOW_PX; x += 1) {
      // Lifted a little away from the background, then faded out smoothly towards the edge.
      const strength = 1.3 * glowMask(((x + 0.5) / GLOW_PX) * 2 - 1, ((y + 0.5) / GLOW_PX) * 2 - 1);
      const i = (y * GLOW_PX + x) * 4;
      for (let c = 0; c < 3; c += 1) data[i + c] = base[c] + (data[i + c] - base[c]) * strength;
      data[i + 3] = 255;
    }
  }
  layerCtx.putImageData(pixels, 0, 0);

  const size = rect.w * GLOW_SCALE;
  ctx.save();
  ctx.imageSmoothingEnabled = true;
  ctx.imageSmoothingQuality = "high";
  ctx.drawImage(layer, rect.x + rect.w / 2 - size / 2, rect.y + rect.h / 2 - size / 2, size, size);
  ctx.restore();
}

/** The sharp cover: a rounded square with a soft shadow, almost square corners for Nothing. */
function drawArt(ctx: CanvasRenderingContext2D, art: Cover, crop: Rect, rect: Rect, style: PosterStyle): void {
  const radius = rect.w * (style === "nothing" ? 0.012 : 0.035);
  ctx.save();
  roundedSquare(ctx, rect, radius);
  ctx.shadowColor = "rgba(0, 0, 0, 0.5)";
  ctx.shadowBlur = rect.w * 0.1;
  ctx.shadowOffsetY = rect.w * 0.025;
  ctx.fillStyle = "#000000";
  ctx.fill();
  ctx.restore();

  ctx.save();
  roundedSquare(ctx, rect, radius);
  ctx.clip();
  ctx.imageSmoothingQuality = "high";
  ctx.drawImage(art.source, crop.x, crop.y, crop.w, crop.h, rect.x, rect.y, rect.w, rect.h);
  ctx.restore();
}

/** Starts a path for `rect` with rounded corners (square ones on WebKit before Safari 16). */
function roundedSquare(ctx: CanvasRenderingContext2D, rect: Rect, radius: number): void {
  ctx.beginPath();
  if (typeof ctx.roundRect === "function") ctx.roundRect(rect.x, rect.y, rect.w, rect.h, radius);
  else ctx.rect(rect.x, rect.y, rect.w, rect.h);
}

function sizedFont(font: string, px: number): string {
  return font.replace("64px", `${Math.round(px)}px`);
}

/** Cuts `text` with an ellipsis so it fits `maxWidth` in the current font. */
function fit(ctx: CanvasRenderingContext2D, text: string, maxWidth: number): string {
  if (ctx.measureText(text).width <= maxWidth) return text;
  let end = text.length;
  while (end > 1 && ctx.measureText(`${text.slice(0, end).trimEnd()}…`).width > maxWidth) end -= 1;
  return `${text.slice(0, end).trimEnd()}…`;
}

function drawText(
  ctx: CanvasRenderingContext2D,
  input: PosterInput,
  layout: PosterLayout,
  fonts: PosterFonts,
  style: PosterStyle,
): void {
  const nothing = style === "nothing";
  const title = nothing ? input.title.toUpperCase() : input.title;
  const artist = nothing ? input.artist.toUpperCase() : input.artist;
  ctx.save();
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.shadowColor = "rgba(0, 0, 0, 0.45)";
  ctx.shadowBlur = layout.title.h * 0.5;

  ctx.font = sizedFont(fonts.title, layout.title.h * 0.82);
  ctx.fillStyle = "#ffffff";
  const titleText = fit(ctx, title, layout.title.w);
  const centreX = layout.title.x + layout.title.w / 2;
  const titleMid = layout.title.y + layout.title.h / 2;
  ctx.fillText(titleText, centreX, titleMid);

  if (nothing) {
    // The Nothing red dot, just left of the title.
    const titleWidth = ctx.measureText(titleText).width;
    const dot = layout.title.h * 0.16;
    ctx.shadowBlur = 0;
    ctx.fillStyle = NOTHING_RED;
    ctx.beginPath();
    ctx.arc(centreX - titleWidth / 2 - dot * 3, titleMid, dot, 0, Math.PI * 2);
    ctx.fill();
  }

  ctx.font = sizedFont(fonts.artist, layout.artist.h * 0.78);
  ctx.fillStyle = nothing ? "rgba(255, 255, 255, 0.62)" : "rgba(255, 255, 255, 0.78)";
  ctx.fillText(fit(ctx, artist, layout.artist.w), centreX, layout.artist.y + layout.artist.h / 2);
  ctx.restore();
}
