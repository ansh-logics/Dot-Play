/** Quiet pairs of colours for songs that have no picture. */
const PAIRS = [
  ["#3a3d44", "#17181b"],
  ["#4a3f3a", "#1b1715"],
  ["#36433d", "#141a17"],
  ["#44394a", "#19151c"],
  ["#3a4350", "#14181d"],
  ["#4b4536", "#1c1914"],
]

/** A drawn cover (a note on a soft two-tone square), the same one for the same name every time. */
export function plainCover(name: string): string {
  let sum = 0
  for (const char of name) sum = (sum * 31 + (char.codePointAt(0) ?? 0)) % 9973
  const [light, dark] = PAIRS[sum % PAIRS.length]
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="600" height="600" viewBox="0 0 600 600"><defs><linearGradient id="a" x1="0" y1="0" x2="1" y2="1"><stop stop-color="${light}"/><stop offset="1" stop-color="${dark}"/></linearGradient></defs><path fill="url(#a)" d="M0 0h600v600H0z"/><g fill="#fff" opacity=".82"><path d="M254 188l150-34v44l-150 34z"/><path d="M254 190h22v200h-22zM382 158h22v204h-22z"/><ellipse cx="236" cy="392" rx="42" ry="33" transform="rotate(-18 236 392)"/><ellipse cx="364" cy="364" rx="42" ry="33" transform="rotate(-18 364 364)"/></g></svg>`
  return `data:image/svg+xml,${encodeURIComponent(svg)}`
}
