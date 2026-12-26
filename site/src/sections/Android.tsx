import { useEffect, useRef, useState } from "react";
import { motion, useInView, useReducedMotion } from "motion/react";
import { Download, MessagesSquare, Pause, Play } from "lucide-react";
import { DISCORD_URL } from "../lib/community";
import { downloadFor, type RepoInfo } from "../lib/github";

/**
 * Four of the app's player designs, filmed frame by frame in the real app with made-up songs:
 * public/android/<id>.mp4, with its first picture as <id>.webp. All loops are equally long and each starts a
 * quarter after the one before, so one phone after another closes to the home page and opens again.
 */
const PLAYERS = [
  { id: "scurve", name: "S-Curve", text: "One long line, top to bottom", alt: "The S-Curve player: a sunset cover cut by one long S-shaped line, with the words in the corner" },
  { id: "loop", name: "Loop", text: "The song ties a loop around play", alt: "The Loop player: the timeline runs once around the play button, under a pink sunset cover" },
  { id: "horizon", name: "Horizon", text: "The song rises and sets", alt: "The Horizon player: a green planet above a curved timeline, with the words below" },
  { id: "dots", name: "Dots", text: "The cover turns to dots", alt: "The Dots player: a violet night cover that breaks up into dots, with a row of dots as the timeline" },
];

const POINTS = [
  "Your YouTube Music library, playlists and search",
  "Eight player designs, four of them with the lyrics built in",
  "Three colour themes in light and dark, or glass, a cassette deck and a click wheel",
  "Listen Together rooms, Last.fm, and a note when an update is out",
];

function Phone({ player, n, shown, near, on }: { player: (typeof PLAYERS)[number]; n: number; shown: boolean; near: boolean; on: boolean }) {
  const ref = useRef<HTMLDivElement>(null);
  const video = useRef<HTMLVideoElement>(null);
  const seen = useInView(ref, { amount: 0.25 });
  useEffect(() => {
    const film = video.current;
    if (!film) return;
    // Browsers only start a film by themselves when it is muted, and React leaves that out of the prerendered page.
    film.muted = true;
    if (on && seen) void film.play().catch(() => {});
    else film.pause();
  }, [near, on, seen]);

  return (
    <motion.figure
      className="android-phone"
      initial={{ opacity: 0, y: 40 }}
      animate={shown ? { opacity: 1, y: 0 } : undefined}
      transition={{ duration: 0.9, delay: 0.08 * n, ease: [0.22, 1, 0.36, 1] }}
    >
      <div ref={ref} className="android-screen">
        <img src={`/android/${player.id}.webp`} alt={player.alt} loading="lazy" width={540} height={1200} />
        {near && <video ref={video} src={`/android/${player.id}.mp4`} muted loop playsInline preload="none" aria-hidden="true" tabIndex={-1} />}
      </div>
      <figcaption>
        <strong>{player.name}</strong>
        {player.text}
      </figcaption>
    </motion.figure>
  );
}

function Phones() {
  const ref = useRef<HTMLDivElement>(null);
  const near = useInView(ref, { once: true, margin: "300px" });
  // All four together: in the strip on a phone the next one must already show at the edge.
  const shown = useInView(ref, { once: true, amount: 0.12 });
  const reduce = useReducedMotion();
  const [paused, setPaused] = useState(false);
  const label = paused ? "Play the phones" : "Pause the phones";

  return (
    <div ref={ref} className="android-stage">
      <div className="android-phones">
        {PLAYERS.map((player, n) => (
          <Phone key={player.id} player={player} n={n} shown={shown} near={near && !reduce} on={!paused} />
        ))}
      </div>
      {near && !reduce && (
        <button type="button" className="android-pause" aria-label={label} title={label} onClick={() => setPaused((p) => !p)}>
          {paused ? <Play size={16} /> : <Pause size={16} />}
        </button>
      )}
    </div>
  );
}

export function Android({ info }: { info: RepoInfo }) {
  const apk = downloadFor(info, "android");
  return (
    <section className="section android-show" id="android" aria-labelledby="android-title">
      <div className="android-card">
        <div className="android-copy">
          <p className="kicker">
            <span className="red-dot" /> Android
          </p>
          <h2 id="android-title" className="section-title">
            Now in your pocket.
          </h2>
          <p className="android-text">
            dot(.)music for Android is a native app, built to be smooth on fast and older phones alike. Tell us what breaks
            and it gets fixed fast.
          </p>
          <div className="hero-ctas android-ctas">
            <a className="btn btn-red btn-lg" href={apk.url}>
              <Download size={18} />
              Download the APK
            </a>
            <a className="btn btn-ghost btn-lg" href={DISCORD_URL} target="_blank" rel="noreferrer">
              <MessagesSquare size={18} />
              #android on Discord
            </a>
          </div>
          <p className="android-meta">
            {apk.version ?? "Latest version"} · {apk.meta} · Install it from the file; Android asks you to allow it once.
          </p>
        </div>
        <ul className="android-points">
          {POINTS.map((p) => (
            <li key={p}>{p}</li>
          ))}
        </ul>
        <Phones />
      </div>
    </section>
  );
}
