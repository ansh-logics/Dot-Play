/** Visual styles for the full-screen player. Same layout and behaviour; only the look changes. */
export type PlayerSkinId = "signature" | "apple" | "nothing" | "vinyl" | "cassette" | "flow"

export interface PlayerSkin {
  id: PlayerSkinId
  label: string
  /** Shown on the wheel as a teaser but not selectable yet. */
  soon?: boolean
}

/** Wheel order, top to bottom. */
export const PLAYER_SKINS: PlayerSkin[] = [
  { id: "cassette", label: "Cassette" },
  { id: "flow", label: "Flow" },
  { id: "signature", label: "Signature" },
  { id: "apple", label: "Apple" },
  { id: "nothing", label: "Nothing" },
  { id: "vinyl", label: "Vinyl" },
]

const STORAGE_KEY = "dot_player_skin"
export const DEFAULT_SKIN: PlayerSkinId = "apple"

/** Until a style is picked: the Signature player in the Signature app look, Apple in Glass. */
function defaultSkin(): PlayerSkinId {
  try {
    return document.documentElement.dataset.appSkin === "signature" ? "signature" : DEFAULT_SKIN
  } catch {
    return DEFAULT_SKIN
  }
}

const isSelectable = (id: unknown): id is PlayerSkinId =>
  PLAYER_SKINS.some((s) => s.id === id && !s.soon)

export function loadSkin(): PlayerSkinId {
  try {
    const v = localStorage.getItem(STORAGE_KEY)
    return isSelectable(v) ? v : defaultSkin()
  } catch {
    return defaultSkin()
  }
}

const listeners = new Set<() => void>()
let current: PlayerSkinId | null = null

/** The chosen style, read from storage once and then kept in memory. */
export function getSkin(): PlayerSkinId {
  current ??= loadSkin()
  return current
}

export function saveSkin(id: PlayerSkinId): void {
  if (!isSelectable(id)) return
  current = id
  try {
    localStorage.setItem(STORAGE_KEY, id)
  } catch {
    // ignore
  }
  listeners.forEach((fn) => fn())
}

/** Notifies when the style is changed in this window (the sidebar card follows it). */
export function subscribeSkin(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

const N = PLAYER_SKINS.length

/** Wraps any (possibly negative) wheel position to a skin index. */
export const wrapIndex = (i: number) => ((Math.round(i) % N) + N) % N

/**
 * The wheel loops, so `pos` is unbounded. Returns the integer position closest to `pos`
 * whose skin is selectable, so snapping never spins the long way round.
 */
export function nearestSelectablePosition(pos: number): number {
  const base = Math.round(pos)
  for (let step = 0; step <= N; step++) {
    // Prefer the side `pos` is already leaning towards on ties.
    const order = pos >= base ? [base + step, base - step] : [base - step, base + step]
    for (const candidate of order) {
      if (!PLAYER_SKINS[wrapIndex(candidate)].soon) return candidate
    }
  }
  return base
}
