import { useEffect, useState } from "react";
import { isDeviceId } from "../../lib/deviceId";
import { artAccent } from "../../lib/artAccent";
import { loadArtworkPalette } from "../../lib/useArtworkPalette";
import { sharperCoverUrl } from "../hooks";
import { INK } from "./stage";

export interface Picture {
  image: HTMLCanvasElement;
  accent: string;
  readable: boolean;
}

/** YouTube answers a missing video frame with a 120×90 grey placeholder, not an error. */
const MIN_REAL_WIDTH = 200;
/** The sharp copy mostly comes right after the first one; waiting this long spares the change from soft to sharp. */
const SHARP_WAIT_MS = 700;

async function decoded(url: string, readable: boolean): Promise<HTMLImageElement> {
  const img = new Image();
  if (readable) img.crossOrigin = "anonymous";
  img.referrerPolicy = "no-referrer";
  img.src = url;
  await img.decode();
  if (img.naturalWidth < MIN_REAL_WIDTH) throw new Error("no real picture");
  return img;
}

/** The picture ready to draw, without the black bars baked into video frames. */
async function pictureOf(url: string, videoId: string | null): Promise<Picture> {
  const palette = await loadArtworkPalette(url);
  // A server that doesn't let the page read a picture may still show it.
  const read = await decoded(url, true).catch(() => null);
  const img = read ?? (await decoded(url, false));
  const height = Math.round(img.naturalHeight / (palette?.zoom ?? 1));
  const image = document.createElement("canvas");
  image.width = img.naturalWidth;
  image.height = height;
  image.getContext("2d")?.drawImage(img, 0, (height - img.naturalHeight) / 2);
  // A picture whose colours can't be read takes them from YouTube's own frame of the song.
  const colours = palette ?? (videoId && !isDeviceId(videoId) ? await loadArtworkPalette(`https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`) : null);
  return { image, accent: artAccent(colours)?.dark ?? INK, readable: read !== null };
}

let plain: Picture | null = null;
/** Stands in for a song without a cover. */
function plainPicture(): Picture {
  if (plain) return plain;
  const image = document.createElement("canvas");
  image.width = image.height = 640;
  const g = image.getContext("2d");
  if (g) {
    const base = g.createLinearGradient(0, 0, 640, 640);
    base.addColorStop(0, "#5d5a78");
    base.addColorStop(0.55, "#9a7f8c");
    base.addColorStop(1, "#d9a77f");
    g.fillStyle = base;
    g.fillRect(0, 0, 640, 640);
    const light = g.createRadialGradient(450, 190, 0, 450, 190, 420);
    light.addColorStop(0, "rgba(243, 226, 206, 0.6)");
    light.addColorStop(1, "rgba(243, 226, 206, 0)");
    g.fillStyle = light;
    g.fillRect(0, 0, 640, 640);
  }
  return (plain = { image, accent: "#e8c3a2", readable: true });
}

const pause = (ms: number) => new Promise<void>((done) => window.setTimeout(done, ms));

/** The cover at the sharpness this display can show; null while it is still loading. */
export function useCover(url: string | null, videoId: string | null): Picture | null {
  const key = `${videoId ?? ""} ${url ?? ""}`;
  const [found, setFound] = useState<{ key: string; picture: Picture } | null>(null);

  useEffect(() => {
    let gone = false;
    const show = (picture: Picture) => {
      window.clearTimeout(late);
      if (!gone) setFound({ key, picture });
    };
    const late = window.setTimeout(() => show(plainPicture()), url ? 5000 : 1200);
    void (async () => {
      if (!url) return;
      const pixels = Math.max(window.innerWidth, window.innerHeight) * (window.devicePixelRatio || 1);
      const sharpUrl = sharperCoverUrl(url, pixels);
      const soft = pictureOf(url, videoId).catch(() => null);
      const sharp = sharpUrl ? pictureOf(sharpUrl, videoId).catch(() => null) : Promise.resolve(null);
      const first = (await Promise.race([sharp, pause(SHARP_WAIT_MS)])) ?? (await soft);
      if (first) show(first);
      const best = await sharp;
      if (best && best !== first) show({ ...best, accent: first?.accent ?? best.accent });
      if (!first && !best) show(plainPicture());
    })();
    return () => {
      gone = true;
      window.clearTimeout(late);
    };
  }, [key, url, videoId]);

  return found?.key === key ? found.picture : null;
}
