import { loadAppSkin, subscribeTheme, type AppSkin } from "./appTheme"

/** Visual styles for the full-screen player. Same behaviour; only the look changes. */
export type PlayerSkinId = "signature" | "scurve" | "orbit" | "wave" | "apple" | "nothing" | "vinyl" | "cassette" | "flow"

export interface PlayerSkin {
  id: PlayerSkinId
  label: string
  /** Shown on the wheel as a teaser but not selectable yet. */
  soon?: boolean
}

export interface PlayerLook {
  /** The look's player styles, in picker order. */
  styles: PlayerSkin[]
  /** The style shown until one is picked. */
  fallback: PlayerSkinId
  /** How the player switches styles: the spinning wheel, or a button that steps to the next. */
  picker: "wheel" | "step"
}

/**
 * Player styles per app look. Each look offers only its own styles and remembers its own
 * pick, so switching between Signature and Glass brings back that look's player as it was
 * left. To add a style, add it to its look here (and render it in NowPlaying).
 */
export const PLAYER_LOOKS: Record<AppSkin, PlayerLook> = {
  signature: {
    styles: [
      { id: "signature", label: "Signature" },
      { id: "scurve", label: "S-Curve" },
      { id: "orbit", label: "Orbit" },
      { id: "wave", label: "Wave" },
    ],
    fallback: "signature",
    picker: "wheel",
  },
  glass: {
    styles: [
      { id: "cassette", label: "Cassette" },
      { id: "flow", label: "Flow" },
      { id: "apple", label: "Apple" },
      { id: "nothing", label: "Nothing" },
      { id: "vinyl", label: "Vinyl" },
    ],
    fallback: "apple",
    picker: "wheel",
  },
}

/** The wheel's styles (Glass), top to bottom. */
export const PLAYER_SKINS: PlayerSkin[] = PLAYER_LOOKS.glass.styles

export const DEFAULT_SKIN: PlayerSkinId = PLAYER_LOOKS.glass.fallback

const storageKey = (look: AppSkin) => `dot_player_skin_${look}`
/** Before 2.0 one style was kept for both looks; Glass inherits it. */
const LEGACY_KEY = "dot_player_skin"

/** The look a style belongs to. */
export function lookOf(id: PlayerSkinId): AppSkin {
  return PLAYER_LOOKS.signature.styles.some((s) => s.id === id) ? "signature" : "glass"
}

const selectableIn = (look: AppSkin, id: unknown): id is PlayerSkinId =>
  PLAYER_LOOKS[look].styles.some((s) => s.id === id && !s.soon)

/** The style picked for `look` (by default the app's current look). */
export function loadSkin(look: AppSkin = loadAppSkin()): PlayerSkinId {
  try {
    const saved = localStorage.getItem(storageKey(look)) ?? (look === "glass" ? localStorage.getItem(LEGACY_KEY) : null)
    return selectableIn(look, saved) ? saved : PLAYER_LOOKS[look].fallback
  } catch {
    return PLAYER_LOOKS[look].fallback
  }
}

const listeners = new Set<() => void>()
const picked = new Map<AppSkin, PlayerSkinId>()

/** The current look's style, read from storage once per look and then kept in memory. */
export function getSkin(): PlayerSkinId {
  const look = loadAppSkin()
  let id = picked.get(look)
  if (!id) {
    id = loadSkin(look)
    picked.set(look, id)
  }
  return id
}

/** Remembers a style for the look it belongs to. */
export function saveSkin(id: PlayerSkinId): void {
  const look = lookOf(id)
  if (!selectableIn(look, id)) return
  picked.set(look, id)
  try {
    localStorage.setItem(storageKey(look), id)
  } catch {
    // ignore
  }
  listeners.forEach((fn) => fn())
}

/** The style after `id` within its own look, wrapping round (the step picker). */
export function nextSkin(id: PlayerSkinId): PlayerSkinId {
  const styles = PLAYER_LOOKS[lookOf(id)].styles.filter((s) => !s.soon)
  const i = styles.findIndex((s) => s.id === id)
  return styles[(i + 1) % styles.length].id
}

/** Notifies when the style changes in this window, or the app's look changes. */
export function subscribeSkin(listener: () => void): () => void {
  listeners.add(listener)
  const stopTheme = subscribeTheme(listener)
  return () => {
    listeners.delete(listener)
    stopTheme()
  }
}

/** Forgets the in-memory picks (tests). */
export function resetSkinMemory(): void {
  picked.clear()
}

const N = PLAYER_SKINS.length

/** Wraps any (possibly negative) wheel position to an index in a wheel of `n` styles. */
export const wrapIndex = (i: number, n: number = N) => ((Math.round(i) % n) + n) % n

/**
 * The wheel loops, so `pos` is unbounded. Returns the integer position closest to `pos`
 * whose skin is selectable, so snapping never spins the long way round.
 */
export function nearestSelectablePosition(pos: number, skins: PlayerSkin[] = PLAYER_SKINS): number {
  const n = skins.length
  const base = Math.round(pos)
  for (let step = 0; step <= n; step++) {
    // Prefer the side `pos` is already leaning towards on ties.
    const order = pos >= base ? [base + step, base - step] : [base - step, base + step]
    for (const candidate of order) {
      if (!skins[wrapIndex(candidate, n)].soon) return candidate
    }
  }
  return base
}
