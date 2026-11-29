import type { CSSProperties } from "react";
import { isIndic } from "../lib/songMood";
import type { KineticWord } from "../lib/kineticWords";
import type { MotionCard, MotionTrack } from "../lib/kineticMotion";
import { BREAK_MIN_S } from "../lib/interlude";
import "./FadeLyrics.css";

/**
 * Fade style, for romantic songs. It uses the Edit style's cards (a few words at a time, big, with a
 * focal word on its own row and uneven row sizes), but always centred, with no camera, and set in a
 * romantic font pair: a copperplate script for the focal word, a refined serif italic for the
 * other words, and the same serif in small tracked capitals for words like "the", "ki", "tu".
 * Each word fades in from soft to sharp as it is sung; the old card blurs away as the next arrives.
 */
export function FadeView({ words, track, active }: { words: KineticWord[]; track: MotionTrack; active: number }) {
  const ci = active >= 0 && active < track.n ? track.cardOf[active] : -1;
  if (ci < 0) return <div className="kl-fade" />;

  // Both cards share one grid cell, keyed by card index: when the card changes, the element that was
  // current stays mounted as the leaving card and plays its fade out. After an instrumental break the
  // old card has already faded away slowly, so it is not brought back to fade out a second time:
  // the next word simply appears.
  const prev = ci > 0 ? track.cards[ci - 1] : null;
  const afterBreak = prev !== null && words[track.cards[ci].from].start - words[prev.to].end >= BREAK_MIN_S;
  const shown = prev && !afterBreak ? [ci - 1, ci] : [ci];

  return (
    <div className="kl-fade">
      {shown.map((k) => (
        <FadeCard key={k} card={track.cards[k]} words={words} active={active} out={k !== ci} />
      ))}
    </div>
  );
}

function FadeCard({ card, words, active, out }: { card: MotionCard; words: KineticWord[]; active: number; out: boolean }) {
  return (
    <div className={`fd-card${out ? " is-out" : ""}`}>
      {card.rows.map((row) => (
        <div
          key={row.from}
          className="fd-row"
          data-tier={row.tier}
          data-heavy={row.heavy || undefined}
          style={{ "--ch": row.chars } as CSSProperties}
        >
          {words.slice(row.from, row.to + 1).map((word, wi) => {
            const i = row.from + wi;
            const state = out || i < active ? "is-past" : i === active ? "is-on" : "is-future";
            return (
              <span key={i} className={`fd-word ${state}${isIndic(word.text) ? " is-indic" : ""}`}>
                <span className="fd-in">{word.text}</span>
              </span>
            );
          })}
        </div>
      ))}
    </div>
  );
}
