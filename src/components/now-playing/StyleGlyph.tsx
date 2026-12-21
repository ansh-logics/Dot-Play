import type { PlayerSkinId } from "../../lib/playerSkins";

/**
 * A small drawing of each Signature player style's shape, shown beside its name on the
 * Signature style wheel: the notched cover, the S-curve, the orbit ring, the wave.
 */
export function StyleGlyph({ id }: { id: PlayerSkinId }) {
  const common = { width: 30, height: 30, viewBox: "0 0 30 30", fill: "none", stroke: "currentColor", strokeWidth: 2, strokeLinecap: "round" as const, strokeLinejoin: "round" as const };
  switch (id) {
    case "signature":
      // A cover card with its controls band rising into the bottom.
      return (
        <svg {...common}>
          <rect x="4" y="4" width="22" height="22" rx="6" />
          <path d="M4 19h22" />
        </svg>
      );
    case "scurve":
      return (
        <svg {...common}>
          <path d="M18 3c5 6-6 9-2 15 2 3 4 6 1 9" />
          <circle cx="15.5" cy="16" r="3" fill="currentColor" stroke="none" />
        </svg>
      );
    case "orbit":
      return (
        <svg {...common}>
          <circle cx="15" cy="15" r="11" />
          <circle cx="15" cy="15" r="6" />
          <circle cx="15" cy="26" r="2.5" fill="currentColor" stroke="none" />
        </svg>
      );
    case "wave":
      return (
        <svg {...common}>
          <path d="M3 15c4-6 8-6 12 0s8 6 12 0" />
          <circle cx="21" cy="19.5" r="2.5" fill="currentColor" stroke="none" />
        </svg>
      );
    default:
      return null;
  }
}
