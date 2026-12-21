/**
 * The size the player's cover is asked for. The image pipeline's "hero" size is 800px, made
 * for cards; the player's cover fills about half the window, which on a Retina screen is
 * 1,500-2,000 real pixels, so an 800px cover is stretched and looks soft. Google's image
 * server sends any size up to the original (never stretched), so the player asks for the
 * size it will actually draw.
 */

/** Smallest and largest cover the player asks for, in real pixels. */
export const PLAYER_ART_MIN = 800;
export const PLAYER_ART_MAX = 2400;

/** Real pixels across the player's cover: about 55% of the window's width, rounded up. */
export function playerArtSize(
  windowWidth: number = typeof window === "undefined" ? 1440 : window.innerWidth,
  pixelRatio: number = typeof window === "undefined" ? 2 : window.devicePixelRatio || 1,
): number {
  const px = Math.ceil((windowWidth * 0.55 * pixelRatio) / 200) * 200;
  return Math.min(PLAYER_ART_MAX, Math.max(PLAYER_ART_MIN, px));
}

const isGoogleImage = (url: string) => url.includes("googleusercontent.com") || url.includes("ggpht.com");

/**
 * The same cover at `size` pixels, for Google-hosted covers (album art). Other images (video
 * frames on i.ytimg.com) come in fixed sizes and are returned as they are.
 */
export function sharpCoverUrl(url: string, size: number): string {
  if (!url || !isGoogleImage(url)) return url;
  if (/=w\d+-h\d+/.test(url)) return url.replace(/=w\d+-h\d+/, `=w${size}-h${size}`);
  if (/=s\d+/.test(url)) return url.replace(/=s\d+/, `=s${size}`);
  return url;
}
