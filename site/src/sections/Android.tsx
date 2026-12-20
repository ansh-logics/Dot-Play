import { useEffect, useState } from "react";
import { motion } from "motion/react";
import { Download, MessagesSquare } from "lucide-react";
import { DISCORD_URL } from "../lib/community";
import { downloadFor, type RepoInfo } from "../lib/github";
import { THEME_EVENT, currentTheme } from "./ThemeToggle";

/**
 * Real screenshots from the Android app (Home, Now Playing, Lyrics), light and dark, in
 * public/shots/android-<screen>-<mode>.webp, status bar cropped off. Without them
 * (ANDROID_SHOTS_READY false) the section shows no phones.
 */
const ANDROID_SHOTS_READY = true;

const SCREENS = [
  { id: "home", label: "Home" },
  { id: "player", label: "Now Playing" },
  { id: "lyrics", label: "Lyrics" },
] as const;

type Mode = "light" | "dark";

const POINTS = [
  "Your YouTube Music library, playlists and search",
  "Lyrics that glide line by line as the song plays",
  "Light and dark, in calm colours, or a cassette deck and a click wheel if you like",
  "Scrobbles to Last.fm, and tells you when an update is out",
];

/** The phones show the page's theme and follow the theme switch; their own switch shows the other one. */
function useStartMode(): [Mode, (m: Mode) => void] {
  const [mode, setMode] = useState<Mode>("light");
  useEffect(() => {
    setMode(currentTheme());
    const follow = (e: Event) => setMode((e as CustomEvent<Mode>).detail);
    window.addEventListener(THEME_EVENT, follow);
    return () => window.removeEventListener(THEME_EVENT, follow);
  }, []);
  return [mode, setMode];
}

function Phones() {
  const [mode, setMode] = useStartMode();
  return (
    <div className="android-phones-wrap">
      <div className="platform-switch android-mode" role="tablist" aria-label="Phone theme">
        {(["light", "dark"] as const).map((m) => (
          <button
            key={m}
            type="button"
            role="tab"
            aria-selected={mode === m}
            className={mode === m ? "is-on" : undefined}
            onClick={() => setMode(m)}
          >
            {m === "light" ? "Light" : "Dark"}
          </button>
        ))}
      </div>
      <div className="android-phones">
        {SCREENS.map((s, n) => (
          <motion.figure
            key={s.id}
            className={`android-phone android-phone--${n}`}
            initial={{ opacity: 0, y: 40 }}
            whileInView={{ opacity: 1, y: 0 }}
            viewport={{ once: true, amount: 0.3 }}
            transition={{ duration: 0.9, delay: 0.1 * n, ease: [0.22, 1, 0.36, 1] }}
          >
            <img
              src={`/shots/android-${s.id}-${mode}.webp`}
              alt={`dot(.)music for Android: ${s.label}, ${mode} mode`}
              loading="lazy"
              width={571}
              height={1207}
            />
            <figcaption>{s.label}</figcaption>
          </motion.figure>
        ))}
      </div>
    </div>
  );
}

export function Android({ info }: { info: RepoInfo }) {
  const apk = downloadFor(info, "android");
  return (
    <section className="section android-show" id="android" aria-labelledby="android-title">
      <div className={`android-card${ANDROID_SHOTS_READY ? "" : " is-text"}`}>
        <div className="android-copy">
          <p className="kicker">
            <span className="red-dot" /> Android <span className="beta-tag">Beta</span>
          </p>
          <h2 id="android-title" className="section-title">
            Now in your pocket.
          </h2>
          <p className="android-text">
            dot(.)music for Android is a native app, built to be smooth on fast and older phones alike. It's a beta: tell us
            what breaks and it gets fixed fast.
          </p>
          <ul className="android-points">
            {POINTS.map((p) => (
              <li key={p}>{p}</li>
            ))}
          </ul>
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
            {apk.version ?? "Latest beta"} · {apk.meta} · Install it from the file; Android asks you to allow it once.
          </p>
        </div>
        {ANDROID_SHOTS_READY && <Phones />}
      </div>
    </section>
  );
}
