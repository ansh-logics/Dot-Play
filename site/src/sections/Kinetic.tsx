import { useRef, useState, type ReactNode } from "react";
import { motion, useInView } from "motion/react";

const ease = [0.22, 1, 0.36, 1] as const;

function Reveal({ children, delay = 0, className }: { children: ReactNode; delay?: number; className?: string }) {
  return (
    <motion.div
      className={className}
      initial={{ opacity: 0, y: 32 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, amount: 0.3 }}
      transition={{ duration: 0.9, delay, ease }}
    >
      {children}
    </motion.div>
  );
}

const STYLES = [
  { id: "edit", label: "Rap · Edit", note: "Big words, a camera that moves with them, and a hit on every kick." },
  { id: "fade", label: "Love song · Fade", note: "A few words at a time in script and serif, each fading from soft to sharp." },
] as const;

const POINTS = [
  {
    title: "On the real beat",
    text: "dot(.)music listens to its own audio on your Mac and finds the beat, so the words hit when the drums do. Nothing else is captured.",
  },
  {
    title: "A mood for every song",
    text: "Hip hop, romantic, rock, pop, electronic, indie, desi or sufi, from the song's genre. Each sets the fonts, colours, grain and motion.",
  },
  {
    title: "Five styles",
    text: "Edit, Fade, Lens, Dust and Typewriter. Auto picks the one that suits the song; press K to try the next.",
  },
  {
    title: "Your song's colours, everywhere",
    text: "The whole app takes on the colours of the playing cover and eases from one song to the next.",
  },
];

/** Kinetic lyrics, live: the app's real view in a frame (kinetic.html), one style at a time. */
export function Kinetic() {
  const ref = useRef<HTMLDivElement>(null);
  // The demo only starts once the screen is near; then it keeps playing.
  const near = useInView(ref, { once: true, margin: "200px" });
  const [i, setI] = useState(0);
  const [loaded, setLoaded] = useState<string | null>(null);
  const style = STYLES[i];

  return (
    <section className="showcase kinetic-show" id="kinetic">
      <Reveal>
        <p className="kicker">
          <span className="red-dot" /> Kinetic lyrics · New in 1.6
        </p>
        <h2 className="showcase-title centered-title">Your lyrics, cut like a music video.</h2>
        <p className="showcase-text centered">
          In Immersive mode the words move with the song: punchy for rap, soft for a love song, always on the beat.
        </p>
      </Reveal>

      <Reveal className="kinetic-stage" delay={0.1}>
        <div className="mood-tabs" role="tablist" aria-label="Kinetic style">
          {STYLES.map((s, n) => (
            <button
              key={s.id}
              type="button"
              role="tab"
              id={`kinetic-tab-${s.id}`}
              aria-selected={n === i}
              aria-controls="kinetic-panel"
              className={n === i ? "is-on" : undefined}
              onClick={() => setI(n)}
            >
              {s.label}
            </button>
          ))}
        </div>
        <div ref={ref} className="monitor">
          <div className="screen kinetic-screen" role="tabpanel" id="kinetic-panel" aria-labelledby={`kinetic-tab-${style.id}`}>
            {near && (
              <iframe
                key={style.id}
                src={`/kinetic.html?style=${style.id}`}
                title={`Kinetic lyrics in the ${style.label} style, playing demo lyrics`}
                loading="lazy"
                tabIndex={-1}
                className={loaded === style.id ? "is-loaded" : undefined}
                onLoad={() => setLoaded(style.id)}
              />
            )}
          </div>
          <span className="monitor-stand" aria-hidden="true" />
        </div>
        <p className="mood-note" aria-live="polite">
          <b>{style.label}.</b> {style.note}
        </p>
      </Reveal>

      <div className="immersive-points">
        {POINTS.map((point, n) => (
          <Reveal key={point.title} delay={0.08 * n} className="immersive-point">
            <h3>{point.title}</h3>
            <p>{point.text}</p>
          </Reveal>
        ))}
      </div>
    </section>
  );
}
