import type { ArtworkPalette } from "./useArtworkPalette";

/**
 * One accent colour taken from the cover ("dynamic colour"): the progress fill, its knob and
 * the play button take it, the rest of the player keeps its plain colours. The palette's
 * colours are tuned to sit behind white text, so the accent is rebuilt from their hue and
 * saturation at a lightness that stands out on the card: light on the dark card, deep on the
 * light one. Each comes with an ink for icons drawn on it. Grey covers give no accent.
 */
export interface ArtAccent {
  dark: string;
  darkInk: string;
  light: string;
  lightInk: string;
}

function parseHsl(color: string): [number, number, number] | null {
  const m = /hsl\(\s*([\d.]+)\s+([\d.]+)%\s+([\d.]+)%\s*\)/.exec(color);
  return m ? [Number(m[1]), Number(m[2]), Number(m[3])] : null;
}

export function artAccent(palette: ArtworkPalette | null | undefined): ArtAccent | null {
  if (!palette) return null;
  const parsed = palette.colors.map(parseHsl).filter((c): c is [number, number, number] => c !== null);
  if (!parsed.length) return null;
  // The most prominent colour that has some colour in it; a mostly grey cover gives none.
  const pick = parsed.find(([, s]) => s >= 25) ?? parsed[0];
  const [h, s] = pick;
  if (s < 15) return null;
  const sat = Math.round(Math.min(85, Math.max(45, s)));
  const hue = Math.round(h);
  return {
    dark: `hsl(${hue} ${sat}% 66%)`,
    darkInk: "#121212",
    light: `hsl(${hue} ${sat}% 38%)`,
    lightInk: "#ffffff",
  };
}

/** The accent as CSS variables for a player's root (scurve-player.css reads them). */
export function artAccentStyle(palette: ArtworkPalette | null | undefined): Record<string, string> {
  const a = artAccent(palette);
  if (!a) return {};
  return {
    "--art-dark": a.dark,
    "--art-dark-ink": a.darkInk,
    "--art-light": a.light,
    "--art-light-ink": a.lightInk,
  };
}
