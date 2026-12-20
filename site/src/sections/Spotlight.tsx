import { useCallback, useEffect, useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { AnimatePresence, motion, useReducedMotion } from "motion/react";
import { Check, ChevronLeft, ChevronRight, Link2, Lock, Play } from "lucide-react";

const ease = [0.22, 1, 0.36, 1] as const;

/** One big feature in the spotlight. `id` is also its link: `#id` opens it. */
export interface SpotlightSlide {
  id: string;
  label: string;
  /** A small tag on the tab, e.g. "New". */
  badge?: string;
  content: ReactNode;
}

/**
 * The big features, one at a time, so the page stays short: tabs and arrows switch between
 * them. A link to a slide's id (from the nav, or shared) opens that slide.
 */
export function Spotlight({ slides }: { slides: SpotlightSlide[] }) {
  const ref = useRef<HTMLElement>(null);
  const reduce = useReducedMotion();
  const [i, setI] = useState(0);
  const slide = slides[i];

  // #together, #kinetic… pick the slide; the section is then scrolled into view.
  useEffect(() => {
    const open = () => {
      const index = slides.findIndex((s) => `#${s.id}` === window.location.hash);
      if (index === -1) return;
      setI(index);
      // After the slide is in the page; and once more when a fresh page has finished loading,
      // because pictures above this section change its position as they arrive.
      const show = () => ref.current?.scrollIntoView({ block: "start" });
      requestAnimationFrame(show);
      if (document.readyState !== "complete") window.addEventListener("load", show, { once: true });
    };
    open();
    window.addEventListener("hashchange", open);
    return () => window.removeEventListener("hashchange", open);
  }, [slides]);

  // On a phone the tabs scroll sideways: keep the open one in view.
  useEffect(() => {
    const tab = document.getElementById(`spotlight-tab-${slide.id}`);
    const list = tab?.parentElement;
    if (!tab || !list) return;
    list.scrollTo({ left: tab.offsetLeft - (list.clientWidth - tab.offsetWidth) / 2, behavior: "smooth" });
  }, [slide.id]);

  const go = useCallback((to: number) => setI((to + slides.length) % slides.length), [slides.length]);

  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (e.key !== "ArrowRight" && e.key !== "ArrowLeft") return;
    e.preventDefault();
    const to = (i + (e.key === "ArrowRight" ? 1 : -1) + slides.length) % slides.length;
    setI(to);
    document.getElementById(`spotlight-tab-${slides[to].id}`)?.focus();
  };

  return (
    <section ref={ref} className="spotlight" id="spotlight" aria-label="Big features">
      <div className="spotlight-bar">
        <button type="button" className="spotlight-arrow" aria-label="Previous feature" onClick={() => go(i - 1)}>
          <ChevronLeft size={18} />
        </button>
        <div className="spotlight-tabs" role="tablist" aria-label="Big features" onKeyDown={onKeyDown}>
          {slides.map((s, n) => (
            <button
              key={s.id}
              type="button"
              role="tab"
              id={`spotlight-tab-${s.id}`}
              aria-selected={n === i}
              aria-controls="spotlight-panel"
              tabIndex={n === i ? 0 : -1}
              className={n === i ? "is-on" : undefined}
              onClick={() => setI(n)}
            >
              {n === i && (
                <motion.span
                  layoutId="spotlight-pill"
                  className="spotlight-pill"
                  transition={reduce ? { duration: 0 } : { duration: 0.45, ease }}
                />
              )}
              <span className="spotlight-tab-label">{s.label}</span>
              {s.badge && <span className="spotlight-badge">{s.badge}</span>}
            </button>
          ))}
        </div>
        <button type="button" className="spotlight-arrow" aria-label="Next feature" onClick={() => go(i + 1)}>
          <ChevronRight size={18} />
        </button>
      </div>

      <div className="spotlight-panel" role="tabpanel" id="spotlight-panel" aria-labelledby={`spotlight-tab-${slide.id}`}>
        <AnimatePresence mode="wait" initial={false}>
          <motion.div
            key={slide.id}
            initial={{ opacity: 0, y: reduce ? 0 : 14 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: reduce ? 0 : -8 }}
            transition={{ duration: reduce ? 0 : 0.35, ease }}
          >
            {slide.content}
          </motion.div>
        </AnimatePresence>
      </div>

      <div className="spotlight-dots" aria-hidden="true">
        {slides.map((s, n) => (
          <span key={s.id} className={n === i ? "is-on" : undefined} />
        ))}
      </div>
    </section>
  );
}

const PEOPLE = [
  { name: "Riya", role: "Host", hue: 348 },
  { name: "Kabir", role: "Can control", hue: 212 },
  { name: "Maya", role: "Listening", hue: 146 },
] as const;

const QUEUE = [
  { title: "Paper Lanterns", artist: "Sona & the Skyline", by: 0, hue: 28 },
  { title: "Slow Monsoon", artist: "Neel Varma", by: 1, hue: 196 },
  { title: "Last Train Home", artist: "The Night Shift", by: 2, hue: 268 },
] as const;

const TOGETHER_POINTS = [
  {
    title: "The same second",
    text: "Play, pause or skip and everyone's player follows. Each app plays the song itself, so the sound stays clean.",
  },
  {
    title: "Starts with your song",
    text: "Start a room and it begins with what you're already playing, right where it is. Send the link and friends join.",
  },
  {
    title: "You decide who controls",
    text: "The host runs playback and the queue, can let others control it too, and can lock the room or remove someone.",
  },
  {
    title: "Faces in the room",
    text: "See everyone's name and photo, and who added each song to the queue. Up to 15 people, on Mac, Windows and Linux.",
  },
];

function Face({ person, small }: { person: (typeof PEOPLE)[number]; small?: boolean }) {
  return (
    <span
      className={"together-face" + (small ? " is-small" : "")}
      style={{ background: `linear-gradient(140deg, hsl(${person.hue} 70% 58%), hsl(${person.hue + 40} 65% 36%))` }}
    >
      {person.name[0]}
    </span>
  );
}

/** Listen Together: a picture of the room page, drawn in code. */
export function Together() {
  return (
    <section className="showcase together-show" id="together">
      <div>
        <p className="kicker">
          <span className="red-dot" /> Listen Together · New in 1.7
        </p>
        <h2 className="showcase-title centered-title">One song. Every friend. The same second.</h2>
        <p className="showcase-text centered">
          Start a room, send the link, and up to 15 friends hear the same moment of the same song, each in their own
          dot(.)music.
        </p>
      </div>

      <div className="together-demo" role="img" aria-label="A Listen Together room: the song playing, the queue with who added each song, and the three people listening">
        <div className="together-hero">
          <span className="together-cover">
            <span className="together-bars">
              <i />
              <i />
              <i />
              <i />
            </span>
          </span>
          <div className="together-hero-text">
            <span className="together-kind">
              <i className="together-live" /> Listen Together · Live · in sync
            </span>
            <span className="together-title">Golden Hour Drive</span>
            <span className="together-sub">Aria Kapoor · 3 people listening</span>
            <span className="together-actions">
              <span className="together-btn is-primary">
                <Link2 size={13} /> Copy invite link
              </span>
              <span className="together-btn">
                <Lock size={13} /> Lock room
              </span>
            </span>
          </div>
        </div>

        <div className="together-body">
          <div className="together-panel">
            <span className="together-label">Now playing</span>
            <div className="together-row is-current">
              <span className="together-num">
                <Play size={10} fill="currentColor" strokeWidth={0} />
              </span>
              <span className="together-thumb" style={{ background: "linear-gradient(140deg, #f2a65a, #7a1f2b)" }} />
              <span className="together-text">
                <b>Golden Hour Drive</b>
                <span>Aria Kapoor</span>
              </span>
              <Face person={PEOPLE[0]} small />
            </div>
            <span className="together-label">Up next · {QUEUE.length}</span>
            {QUEUE.map((song, n) => (
              <div className="together-row" key={song.title}>
                <span className="together-num">{n + 1}</span>
                <span
                  className="together-thumb"
                  style={{ background: `linear-gradient(140deg, hsl(${song.hue} 70% 60%), hsl(${song.hue + 50} 60% 28%))` }}
                />
                <span className="together-text">
                  <b>{song.title}</b>
                  <span>{song.artist}</span>
                </span>
                <Face person={PEOPLE[song.by]} small />
              </div>
            ))}
          </div>

          <div className="together-panel">
            <span className="together-label">People · {PEOPLE.length} of 15</span>
            {PEOPLE.map((person) => (
              <div className="together-person" key={person.name}>
                <Face person={person} />
                <span className="together-text">
                  <b>{person.name}</b>
                  <span>{person.role}</span>
                </span>
                {person.role === "Can control" && (
                  <span className="together-chip">
                    <Check size={11} /> Control
                  </span>
                )}
              </div>
            ))}
            <p className="together-note">Kabir added Slow Monsoon to the queue.</p>
          </div>
        </div>
      </div>

      <div className="immersive-points">
        {TOGETHER_POINTS.map((point) => (
          <div key={point.title} className="immersive-point">
            <h3>{point.title}</h3>
            <p>{point.text}</p>
          </div>
        ))}
      </div>
    </section>
  );
}
