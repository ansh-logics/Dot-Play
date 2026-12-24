import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { AnimatePresence, animate, motion, useInView, useReducedMotion } from "motion/react";
import { Flame, Moon, Pause, Sun } from "lucide-react";
import { PLAYERS, PlayerStage, type PlayerId } from "./PlayerStage";

const ease = [0.22, 1, 0.36, 1] as const;

/** `tint` is the panel's colour while the player is on: a dark shade of its cover. */
const STYLES: Record<PlayerId, { name: string; note: string; tint: string }> = {
  signature: { name: "Signature", note: "The cover on one side, lyrics or the queue on the other.", tint: "#3a1216" },
  scurve: { name: "S-Curve", note: "The cover is cut along a curve, and the song runs down its edge.", tint: "#1d1650" },
  orbit: { name: "Orbit", note: "The song goes round the cover like a gauge.", tint: "#063533" },
  wave: { name: "Wave", note: "The cover sits on a wave, and the song rides along it.", tint: "#45123c" },
};

function Rise({ children, className, delay = 0 }: { children: ReactNode; className?: string; delay?: number }) {
  return (
    <motion.div
      className={className}
      initial={{ opacity: 0, y: 32 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, amount: 0.2 }}
      transition={{ duration: 0.9, delay, ease }}
    >
      {children}
    </motion.div>
  );
}

/** The player's name in big letters; a new one rolls in letter by letter. */
function BigName({ player }: { player: PlayerId }) {
  const reduce = useReducedMotion();
  return (
    <div className="tz-name" aria-hidden="true">
      <AnimatePresence initial={false}>
        <motion.span key={player} className="tz-word" initial="below" animate="on" exit="above">
          {Array.from(STYLES[player].name).map((letter, n) => (
            <span key={n} className="tz-letter">
              <motion.span
                variants={{ below: { y: "110%" }, on: { y: 0 }, above: { y: "-110%" } }}
                transition={reduce ? { duration: 0 } : { duration: 0.75, delay: n * 0.028, ease }}
              >
                {letter}
              </motion.span>
            </span>
          ))}
        </motion.span>
      </AnimatePresence>
    </div>
  );
}

/* ---------- Stats ---------- */

const WEEKS = 26;
/** An example half year, 0 to 4 for how much was played that day: quieter at first, busier lately. */
const DAYS = Array.from({ length: WEEKS * 7 }, (_, i) => {
  const wave = Math.sin(i * 0.9) + Math.sin(i * 0.37 + 1) + Math.sin(i * 2.3);
  const lately = i / (WEEKS * 7);
  return Math.max(0, Math.min(4, Math.round(1.1 + wave * 0.95 + lately * 1.5)));
});

function StatsCard() {
  const ref = useRef<HTMLDivElement>(null);
  const seen = useInView(ref, { once: true, amount: 0.45 });
  const reduce = useReducedMotion();
  const [part, setPart] = useState(0);
  useEffect(() => {
    if (!seen) return;
    const run = animate(0, 1, { duration: reduce ? 0 : 2, ease, onUpdate: setPart });
    return () => run.stop();
  }, [seen, reduce]);

  return (
    <article className="tz-card">
      <div ref={ref} className={`tz-stats ${seen ? "is-in" : ""}`} aria-hidden="true">
        <div className="tz-stats-top">
          <div>
            <p className="tz-total">{Math.round(8412 * part).toLocaleString("en-US")}</p>
            <p className="tz-unit">minutes</p>
          </div>
          <div className="tz-gauge">
            <svg viewBox="0 0 100 100">
              <circle cx="50" cy="50" r="44" pathLength="100" className="tz-gauge-rail" />
              <circle cx="50" cy="50" r="44" pathLength="100" className="tz-gauge-fill" style={{ strokeDasharray: `${(48 * part).toFixed(1)} 100` }} />
            </svg>
            <p>
              <b>{Math.round(38 * part)}</b>
              min today
            </p>
          </div>
        </div>
        <div className="tz-days">
          {DAYS.map((level, i) => (
            <i
              key={i}
              className={`is-${level}${i === DAYS.length - 1 ? " is-today" : ""}`}
              style={{ "--at": `${(Math.floor(i / 7) * 34 + (i % 7) * 26).toFixed(0)}ms` } as CSSProperties}
            />
          ))}
        </div>
        <p className="tz-days-foot">
          <span>Last 26 weeks</span>
          <span className="tz-streak">
            <Flame size={15} /> 12 days in a row
          </span>
        </p>
      </div>
      <h3>Your own Stats page</h3>
      <p>Minutes, streaks, top songs and top artists, and the last 26 weeks at a glance. It all stays on your device.</p>
    </article>
  );
}

/* ---------- Colours ---------- */

/** The app's own colours, from src/styles/signature.css. */
const FAMILIES = [
  {
    name: "Classic",
    dark: { base: "#000000", sheet: "#151517", high: "#212124", text: "#edeae2", dim: "#7a7773", accent: "#ff5a5f", pill: "#212124" },
    light: { base: "#0b0b0c", sheet: "#f0ede6", high: "#e5e1d8", text: "#151413", dim: "#85807a", accent: "#d71921", pill: "#151413" },
  },
  {
    name: "Coffee",
    dark: { base: "#080504", sheet: "#1c1511", high: "#2c211a", text: "#f3eae0", dim: "#8a7867", accent: "#e3a86f", pill: "#2c211a" },
    light: { base: "#1a120d", sheet: "#d9c3a9", high: "#c9b193", text: "#2a1d15", dim: "#6f5946", accent: "#7a3f18", pill: "#2a1d15" },
  },
  {
    name: "Grey",
    dark: { base: "#050506", sheet: "#17181a", high: "#27292b", text: "#f1f1ef", dim: "#7c7f82", accent: "#ff6b6b", pill: "#27292b" },
    light: { base: "#141516", sheet: "#ececea", high: "#dfdfdc", text: "#1a1b1c", dim: "#7f8285", accent: "#c4262e", pill: "#1a1b1c" },
  },
] as const;

function ColoursCard() {
  const ref = useRef<HTMLDivElement>(null);
  const inView = useInView(ref, { amount: 0.45 });
  const reduce = useReducedMotion();
  // 0 to 5: each family dark, then light.
  const [look, setLook] = useState(0);
  const [picked, setPicked] = useState(false);
  useEffect(() => {
    if (!inView || reduce || picked) return;
    const id = window.setInterval(() => setLook((n) => (n + 1) % 6), 2000);
    return () => window.clearInterval(id);
  }, [inView, reduce, picked]);
  const family = Math.floor(look / 2);
  const light = look % 2 === 1;
  const colours = FAMILIES[family][light ? "light" : "dark"];
  const pick = (next: number) => {
    setLook(next);
    setPicked(true);
  };

  return (
    <article className="tz-card">
      <div
        ref={ref}
        className="tz-app"
        aria-hidden="true"
        style={Object.fromEntries(Object.entries(colours).map(([k, v]) => [`--a-${k}`, v])) as CSSProperties}
      >
        <div className="tz-app-menu">
          <span className="tz-app-logo">
            dot(<i />)music
          </span>
          <b />
          <b />
          <b />
          <b />
        </div>
        <div className="tz-app-sheet">
          <p>Home</p>
          <div className="tz-app-row">
            {PLAYERS.map((id) => (
              <span key={id}>
                <img src={`/players/${id}-cover.webp`} alt="" width={660} height={660} loading="lazy" />
                <b />
                <b />
              </span>
            ))}
          </div>
          <div className="tz-app-pill">
            <img src="/players/orbit-cover.webp" alt="" width={660} height={660} loading="lazy" />
            <span>
              <strong>Slow Planet</strong>
              <em />
            </span>
            <u>
              <Pause size={13} fill="currentColor" strokeWidth={0} />
            </u>
          </div>
        </div>
      </div>
      <div className="tz-pick">
        <div className="mood-tabs" role="group" aria-label="Colour family">
          {FAMILIES.map((f, n) => (
            <button key={f.name} type="button" aria-pressed={n === family} className={n === family ? "is-on" : undefined} onClick={() => pick(n * 2 + (light ? 1 : 0))}>
              {f.name}
            </button>
          ))}
        </div>
        <button type="button" className="tz-mode" aria-label={light ? "Show it dark" : "Show it light"} title={light ? "Dark" : "Light"} onClick={() => pick(family * 2 + (light ? 0 : 1))}>
          {light ? <Moon size={16} /> : <Sun size={16} />}
        </button>
      </div>
      <h3>Three colour families, light or dark</h3>
      <p>Classic, Coffee or Grey. Liked the old look? It's still here as Glass, in Settings under Appearance.</p>
    </article>
  );
}

/** What's new in the desktop app's 2.0: the four Signature players, Stats and the colours. */
export function TwoPointZero() {
  const [player, setPlayer] = useState<PlayerId>("signature");
  const [picked, setPicked] = useState(false);
  const step = (by: number) => setPlayer((p) => PLAYERS[(PLAYERS.indexOf(p) + by + PLAYERS.length) % PLAYERS.length]);
  const style = STYLES[player];

  return (
    <section className="tz" id="new">
      <Rise className="tz-head">
        <div>
          <p className="kicker">
            <span className="red-dot" /> New in 2.0
          </p>
          <h2 className="showcase-title">A whole new look, drawn around your cover.</h2>
        </div>
        <p className="showcase-text">
          It's called Signature: big covers, huge titles and smooth curves. It brings four new players, and in each one the
          song's progress is part of the drawing.
        </p>
      </Rise>

      <Rise className="tz-panel ink" delay={0.05}>
        <div className="tz-tint" style={{ backgroundColor: style.tint }} aria-hidden="true" />
        <div className="tz-bar">
          <BigName player={player} />
          <div className="mood-tabs" role="tablist" aria-label="New player styles">
            {PLAYERS.map((id) => (
              <button
                key={id}
                type="button"
                role="tab"
                id={`new-tab-${id}`}
                aria-selected={id === player}
                aria-controls="new-panel"
                className={id === player ? "is-on" : undefined}
                onClick={() => {
                  setPlayer(id);
                  setPicked(true);
                }}
              >
                {STYLES[id].name}
              </button>
            ))}
          </div>
        </div>
        <div className="tz-stage" role="tabpanel" id="new-panel" aria-labelledby={`new-tab-${player}`}>
          <PlayerStage
            player={player}
            name={style.name}
            auto={!picked}
            onAuto={() => step(1)}
            onStep={(by) => {
              step(by);
              setPicked(true);
            }}
          />
        </div>
        <div className="tz-foot">
          <p className="mood-note" aria-live={picked ? "polite" : "off"}>
            <b>{style.name}.</b> {style.note}
          </p>
          <p className="mood-note tz-hint">Try it: drag the line, or press next.</p>
        </div>
      </Rise>

      <div className="tz-cards">
        <Rise>
          <StatsCard />
        </Rise>
        <Rise delay={0.08}>
          <ColoursCard />
        </Rise>
      </div>
    </section>
  );
}
