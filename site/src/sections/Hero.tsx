import { motion, useReducedMotion } from "motion/react";
import { ArrowDown, Download } from "lucide-react";
import { VISITOR_PLATFORM, downloadFor, downloadsLabel, visitorDownload, type Platform, type RepoInfo } from "../lib/github";
import { StarButton } from "./Nav";

const HEADLINE = ["Your music.", "Every mood."];

const PLATFORMS: Platform[] = ["mac", "windows", "linux", "android"];
const PLATFORM_NAME: Record<Platform, string> = { mac: "Mac", windows: "Windows", linux: "Linux", android: "Android" };

/** The green Flow player, the hero's picture. */
const HERO_SHOT = {
  src: "/shots/app-flow.webp",
  srcSet: "/shots/app-flow-1000.webp 1000w, /shots/app-flow.webp 2000w",
  sizes: "(max-width: 1000px) 100vw, 1180px",
};

function TypedHeadline() {
  const reduce = useReducedMotion();
  let i = 0;
  return (
    <h1 className="hero-title" aria-label={HEADLINE.join(" ")}>
      {HEADLINE.map((line) => (
        <span key={line} className="hero-line" aria-hidden="true">
          {Array.from(line).map((ch) => {
            const delay = 0.25 + i++ * 0.045;
            return (
              <motion.span
                key={`${line}-${i}`}
                initial={reduce ? false : { opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ delay, duration: 0.18 }}
                className={ch === "." ? "hero-dot" : undefined}
              >
                {ch === "." ? "." : ch}
              </motion.span>
            );
          })}
        </span>
      ))}
    </h1>
  );
}

export function Hero({ info }: { info: RepoInfo }) {
  // The visitor's own platform goes first; the others are small links under it. A device that
  // can't run the app (an iPhone, an iPad) gets all four.
  const main = visitorDownload(info);
  const others = PLATFORMS.filter((p) => p !== VISITOR_PLATFORM);
  return (
    <section className="hero" id="top">
      <div className="dotgrid" aria-hidden="true" />
      <div className="hero-copy">
        <a className="hero-new" href="#new">
          <span className="beta-tag">New</span> Desktop 2.0 is here
          <ArrowDown size={14} />
        </a>
        <TypedHeadline />
        <p className="hero-sub">
          A YouTube Music player with nine styles, lyrics that light up word by word, and Listen Together rooms for you
          and your friends. On Mac, Windows and Linux, and now on Android. Free and open source.
        </p>
        <div className="hero-ctas">
          <a className="btn btn-red btn-lg" href={main.url}>
            <Download size={18} />
            {main.label}
            {main.beta && <span className="beta-tag">Beta</span>}
          </a>
          <StarButton stars={info.stars} className="btn-lg" />
        </div>
        <p className="hero-meta">
          <strong className="hero-downloads">{downloadsLabel(info.downloads)} downloads</strong>
          {VISITOR_PLATFORM ? <> · {main.version ?? "Latest release"} · {main.meta}</> : <> · Mac, Windows, Linux and Android</>}
        </p>
        <p className="hero-alt">
          {VISITOR_PLATFORM ? "Also for " : "For "}
          {others.map((p, n) => {
            const other = downloadFor(info, p);
            return (
              <span key={p}>
                {n > 0 && (n === others.length - 1 ? " and " : ", ")}
                <a href={other.url}>{PLATFORM_NAME[p]}</a>
                {other.beta && <span className="beta-tag">Beta</span>}
              </span>
            );
          })}
        </p>
      </div>

      <div className="hero-shot">
        <div className="screen ink">
          <img
            {...HERO_SHOT}
            alt="dot(.)music in the Flow style: the queue as a fan of album covers, with the song playing in the middle and a glass control bar"
            width={2000}
            height={1256}
            fetchPriority="high"
          />
        </div>
      </div>
    </section>
  );
}
