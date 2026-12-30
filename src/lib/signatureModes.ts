/** The Signature look's immersive modes, and which one each display shows. */
export type SignatureMode = "river" | "wave" | "orbit" | "mercury" | "bounce" | "clock";

/** What a song has to have for a mode: synced lines, or a time for every word. */
export type Needs = "nothing" | "lines" | "words";

/** When a song can't fill the mode a display shows, the first one it can fill steps in. */
export const SIGNATURE_MODES: Array<{ id: SignatureMode; label: string; needs: Needs }> = [
  { id: "river", label: "River", needs: "lines" },
  { id: "wave", label: "Wave", needs: "lines" },
  { id: "orbit", label: "Orbit", needs: "lines" },
  { id: "mercury", label: "Mercury", needs: "words" },
  { id: "bounce", label: "Bounce", needs: "words" },
  { id: "clock", label: "Clock", needs: "nothing" },
];

const KEY = "dot_immersive_signature_modes";
const isMode = (v: unknown): v is SignatureMode => SIGNATURE_MODES.some((m) => m.id === v);

/** The display dot(.)music is on opens with River; the others start with something else. */
export const defaultMode = (index: number): SignatureMode => (index === 0 ? "river" : index === 1 ? "clock" : "orbit");

/** Modes picked per display key. */
export function loadModes(): Record<string, SignatureMode> {
  try {
    const raw = JSON.parse(localStorage.getItem(KEY) ?? "{}") as Record<string, unknown>;
    return Object.fromEntries(Object.entries(raw).filter((e): e is [string, SignatureMode] => isMode(e[1])));
  } catch {
    return {};
  }
}

export function saveMode(display: string, mode: SignatureMode): void {
  try {
    localStorage.setItem(KEY, JSON.stringify({ ...loadModes(), [display]: mode }));
  } catch {
    // storage unavailable: the choice lasts until immersive mode closes
  }
}
