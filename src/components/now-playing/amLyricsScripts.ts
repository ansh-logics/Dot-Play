/**
 * Keeps Indic and other complex-script words whole in am-lyrics.
 *
 * am-lyrics animates some words letter by letter (a word sung for a second or more with at
 * most 7 characters "grows"), and to do that it cuts the word with `Array.from(text)`: one
 * span per code point, each its own inline block. That is fine for Latin, but in Devanagari
 * (and Bengali, Tamil, Thai...) a vowel sign or virama is its own code point that has to be
 * shaped together with the letter before it. Cut apart, every sign is drawn alone on a dotted
 * circle ("त ेर ा" for "तेरा"). The library already keeps Arabic and Hebrew whole for the same
 * reason; this adds these scripts to that rule, so such words get the normal word wipe.
 */

/** Scripts whose letters are shaped together: Devanagari to Sinhala, Thai, Lao, Tibetan,
 * Myanmar, Khmer; and any combining mark at all, whatever the script. */
const SHAPED_TOGETHER = /[\u0900-\u0dff\u0e00-\u0eff\u0f00-\u109f\u1780-\u17ff]|\p{M}/u;

/** True when cutting this word into single characters would break how it is drawn. */
export function keepsLettersWhole(text: string): boolean {
  return SHAPED_TOGETHER.test(text);
}

type MotionMode = "none" | "rise" | "emphasis";
type MotionFn = (text: string, durationMs: number, background?: boolean) => MotionMode;

const PATCHED = Symbol.for("dot-music.amLyricsScripts");

/**
 * Wraps am-lyrics' (private, static) characterMotionMode so these words are never cut into
 * letters. Safe to call more than once; does nothing if the library no longer has the method.
 */
export function keepIndicWordsWhole(ctor: unknown): void {
  const target = ctor as { characterMotionMode?: MotionFn; [PATCHED]?: boolean } | undefined;
  if (!target || target[PATCHED] || typeof target.characterMotionMode !== "function") return;
  const original = target.characterMotionMode.bind(target);
  target.characterMotionMode = (text, durationMs, background) =>
    keepsLettersWhole(text) ? "none" : original(text, durationMs, background);
  target[PATCHED] = true;
}
