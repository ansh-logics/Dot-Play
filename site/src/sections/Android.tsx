import { useEffect, useState } from "react";
import { motion } from "motion/react";
import { Download, MessagesSquare } from "lucide-react";
import { DISCORD_URL } from "../lib/community";
import { downloadFor, type RepoInfo } from "../lib/github";
import { THEME_EVENT, currentTheme } from "./ThemeToggle";

/**
 * Real screenshots from the Android app, status bar cropped off, playing the same songs as the
 * desktop Flow shots: public/shots/android-<look>[-<variant>]-<screen>.webp. Without them
 * (ANDROID_SHOTS_READY false) the section shows no phones.
 */
const ANDROID_SHOTS_READY = true;

const SCREENS = ["home", "player", "lyrics"] as const;
const SCREEN_LABEL = { home: "Home", player: "Now Playing", lyrics: "Lyrics" } as const;

type Mode = "light" | "dark";

interface Variant {
  id: string;
  label: string;
  /** The file name part before the screen, e.g. "classic-light" or "pod-white". */
  file: string;
}

interface Look {
  id: string;
  label: string;
  /** Light/dark for the colour themes, bodies for Pod; none for one-look skins. */
  variants: Variant[];
  /** "light-dark" variants start in the page's own theme. */
  followsTheme?: boolean;
  /** The first screen's name, when it isn't Home (Pod opens on its menu). */
  homeLabel?: string;
  /** One line for skins with a single look, shown where the variant switch would be. */
  note?: string;
}

const modes = (look: string): Variant[] => [
  { id: "light", label: "Light", file: `${look}-light` },
  { id: "dark", label: "Dark", file: `${look}-dark` },
];

const LOOKS: Look[] = [
  { id: "classic", label: "Classic", variants: modes("classic"), followsTheme: true },
  { id: "coffee", label: "Coffee", variants: modes("coffee"), followsTheme: true },
  { id: "grey", label: "Grey", variants: modes("grey"), followsTheme: true },
  { id: "glass", label: "Glass", variants: [{ id: "glass", label: "Glass", file: "glass" }], note: "Frosted glass, tinted by the cover that's playing." },
  { id: "plain", label: "Plain", variants: [{ id: "plain", label: "Plain", file: "plain" }], note: "True black, nothing in the way of the music." },
  { id: "cassette", label: "Cassette", variants: [{ id: "cassette", label: "Cassette", file: "cassette" }], note: "A tape deck with VU meters, and the lyrics on its display." },
  {
    id: "pod",
    label: "Pod",
    homeLabel: "Menu",
    variants: [
      { id: "black", label: "Black", file: "pod" },
      { id: "white", label: "White", file: "pod-white" },
      { id: "silver", label: "Silver", file: "pod-silver" },
    ],
  },
];

const POINTS = [
  "Your YouTube Music library, playlists and search",
  "Lyrics that glide line by line as the song plays",
  "Three colour themes in light and dark, or glass, a cassette deck and a click wheel",
  "Scrobbles to Last.fm, and tells you when an update is out",
];

/** The page's theme, following the site's light/dark switch. */
function usePageTheme(): Mode {
  const [mode, setMode] = useState<Mode>("light");
  useEffect(() => {
    setMode(currentTheme());
    const follow = (e: Event) => setMode((e as CustomEvent<Mode>).detail);
    window.addEventListener(THEME_EVENT, follow);
    return () => window.removeEventListener(THEME_EVENT, follow);
  }, []);
  return mode;
}

/** A row of pill tabs; the selected one is filled. */
function Tabs({ label, items, value, onPick, className = "" }: { label: string; items: { id: string; label: string }[]; value: string; onPick: (id: string) => void; className?: string }) {
  return (
    <div className={`platform-switch ${className}`} role="tablist" aria-label={label}>
      {items.map((item) => (
        <button
          key={item.id}
          type="button"
          role="tab"
          aria-selected={value === item.id}
          className={value === item.id ? "is-on" : undefined}
          onClick={() => onPick(item.id)}
        >
          {item.label}
        </button>
      ))}
    </div>
  );
}

function Phones() {
  const pageTheme = usePageTheme();
  const [lookId, setLookId] = useState("classic");
  // The variant picked per look; colour themes without a pick follow the page's theme.
  const [picked, setPicked] = useState<Record<string, string>>({});
  const look = LOOKS.find((l) => l.id === lookId) ?? LOOKS[0];
  const variantId = picked[look.id] ?? (look.followsTheme ? pageTheme : look.variants[0].id);
  const variant = look.variants.find((v) => v.id === variantId) ?? look.variants[0];

  return (
    <div className="android-phones-wrap">
      <Tabs label="App look" className="android-looks" items={LOOKS} value={look.id} onPick={setLookId} />
      {look.variants.length > 1 ? (
        <Tabs
          label={`${look.label} variant`}
          className="android-mode"
          items={look.variants}
          value={variant.id}
          onPick={(id) => setPicked((p) => ({ ...p, [look.id]: id }))}
        />
      ) : (
        <p className="android-mode-note">{look.note}</p>
      )}
      <div className="android-phones">
        {SCREENS.map((screen, n) => {
          const label = screen === "home" && look.homeLabel ? look.homeLabel : SCREEN_LABEL[screen];
          return (
            <motion.figure
              key={screen}
              className={`android-phone android-phone--${n}`}
              initial={{ opacity: 0, y: 40 }}
              whileInView={{ opacity: 1, y: 0 }}
              viewport={{ once: true, amount: 0.3 }}
              transition={{ duration: 0.9, delay: 0.1 * n, ease: [0.22, 1, 0.36, 1] }}
            >
              <img
                key={variant.file}
                src={`/shots/android-${variant.file}-${screen}.webp`}
                alt={`dot(.)music for Android, ${look.label}${look.variants.length > 1 ? ` ${variant.label}` : ""}: ${label}`}
                loading="lazy"
                width={571}
                height={1207}
              />
              <figcaption>{label}</figcaption>
            </motion.figure>
          );
        })}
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
