import type { SignatureMode } from "../../lib/signatureModes";
import { bounce } from "./bounce";
import { clock } from "./clock";
import { mercury } from "./mercury";
import { orbit } from "./orbit";
import { river } from "./river";
import { voiceAt, type Song } from "./song";
import type { Mode } from "./stage";
import { wave } from "./wave";

export const MODES: Record<SignatureMode, Mode> = { river, wave, orbit, mercury, bounce, clock };

const whileThereAreWords = (song: Song, t: number) => voiceAt(song.parts, t);

/**
 * How far a mode's shape is out of the cover at a time. Wave and Orbit give the display back to
 * the cover in a break. The others stay: the river keeps the next words in sight, the drop and
 * the dot wait where they are.
 */
export const OUT: Record<SignatureMode, (song: Song, t: number) => number> = {
  river: (song, t) => voiceAt([[0, song.parts[song.parts.length - 1][1]]], t),
  wave: whileThereAreWords,
  orbit: whileThereAreWords,
  mercury: () => 1,
  bounce: () => 1,
  clock: (song, t) => voiceAt(song.sung, t),
};
