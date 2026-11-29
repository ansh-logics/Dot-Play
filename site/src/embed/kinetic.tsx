import "@fontsource/anton";
import "@fontsource/cormorant-garamond/500.css";
import "@fontsource/cormorant-garamond/500-italic.css";
import "@fontsource/cormorant-garamond/600.css";
import "@fontsource/cormorant-garamond/600-italic.css";
import "@fontsource/pinyon-script";
import "@fontsource/inter/400.css";
import "./kinetic.css";
import { useEffect, useMemo, useRef, useState, type CSSProperties, type RefObject } from "react";
import { createRoot } from "react-dom/client";
import { KineticLyrics } from "@app/immersive/KineticLyrics";
import { MOODS, motionAmount, type Mood } from "@app/lib/songMood";
import { BEAT_IDLE, type BeatLive } from "@app/lib/beatSync";
import type { RichLyricLine, TrackLyrics } from "@app/lib/lyrics";
import type { KineticStyle } from "@app/lib/songMood";

/**
 * The homepage's live kinetic lyrics demo: the app's real KineticLyrics view, playing original
 * demo lyrics on a loop with a steady beat standing in for the app's beat sync.
 * `?style=edit&mood=hiphop` or `?style=fade&mood=romantic`; `?still=1` holds one frame.
 */
const params = new URLSearchParams(location.search);

interface Song {
  title: string;
  artist: string;
  bpm: number;
  intro: number; // seconds before the first word
  /** Each line: words with their length in beats. */
  lines: Array<Array<[string, number]>>;
  /** Beats of rest after each line. */
  rest: number;
  colours: [string, string];
}

// Original lines written for the demo.
const SONGS: Record<"edit" | "fade", Song> = {
  edit: {
    title: "Night Shift",
    artist: "dot(.)music demo",
    bpm: 96,
    intro: 2.6,
    lines: [
      [["Late", 0.5], ["night", 0.5], ["city", 1], ["we", 0.5], ["keep", 0.5], ["it", 0.5], ["moving", 1.5]],
      [["Bass", 1], ["in", 0.5], ["the", 0.5], ["floor", 1], ["whole", 0.5], ["block", 0.5], ["grooving", 1.5]],
      [["Head", 0.5], ["up", 0.5], ["eyes", 0.5], ["on", 0.5], ["the", 0.5], ["gold", 1], ["no", 0.5], ["losing", 1.5]],
      [["Every", 0.5], ["word", 0.5], ["on", 0.5], ["the", 0.5], ["beat", 1], ["that's", 0.5], ["the", 0.5], ["music", 2]],
    ],
    rest: 1,
    colours: ["rgba(255, 207, 63, 0.28)", "rgba(215, 25, 33, 0.22)"],
  },
  fade: {
    title: "Slow Light",
    artist: "dot(.)music demo",
    bpm: 72,
    intro: 3,
    lines: [
      [["You", 0.5], ["are", 0.5], ["the", 0.5], ["song", 1.5], ["I", 0.5], ["keep", 0.5], ["humming", 2]],
      [["Every", 1], ["quiet", 1], ["night", 1.5], ["I", 0.5], ["hear", 0.5], ["you", 0.5], ["coming", 2]],
      [["Stay", 1], ["a", 0.5], ["little", 1], ["longer", 2], ["with", 0.5], ["me", 1.5]],
      [["Two", 1], ["hearts", 1.5], ["one", 0.5], ["slow", 1], ["melody", 2.5]],
    ],
    rest: 1.5,
    colours: ["rgba(255, 143, 163, 0.26)", "rgba(120, 90, 200, 0.22)"],
  },
};

/** Lyrics with word timing, and how long the song runs before it loops. */
function build(song: Song): { data: TrackLyrics; length: number } {
  const beat = 60 / song.bpm;
  let t = song.intro;
  const lines: RichLyricLine[] = song.lines.map((spec, id) => {
    const start = t;
    const words = spec.map(([text, beats]) => {
      const w = { text, startTime: t, endTime: t + beats * beat * 0.9 };
      t += beats * beat;
      return w;
    });
    const line = { id, startTime: start, endTime: t, text: spec.map(([w]) => w).join(" "), words };
    t += song.rest * beat;
    return line;
  });
  return {
    data: { synced: true, hasWordTiming: true, syncType: "word", lines, source: "demo" },
    length: t + 2.5,
  };
}

/** A steady beat in the shape the app's beat sync produces: kicks, a bass level, a grid. */
function useDemoBeat(bpm: number, clock: () => number, running: boolean): RefObject<BeatLive> {
  const ref = useRef<BeatLive>({ ...BEAT_IDLE });
  useEffect(() => {
    if (!running) return;
    const period = 60000 / bpm;
    let lastBeat = -1;
    let raf = 0;
    const tick = () => {
      const now = performance.now();
      const songMs = clock() * 1000;
      const n = Math.floor(songMs / period);
      const sinceBeat = songMs - n * period;
      const b = ref.current;
      if (n !== lastBeat) {
        lastBeat = n;
        // Every beat is a kick; the first of each bar is the strong bass hit.
        b.kicks = [...b.kicks.filter((k) => now - k.at < 1500), { at: now, strength: n % 2 === 0 ? 1 : 0.7, strong: n % 2 === 0 }];
      }
      const bass = Math.exp(-sinceBeat / 140);
      ref.current = {
        ...b,
        live: true,
        bpm,
        confidence: 1,
        period,
        nextBeatAt: now + (period - sinceBeat),
        beatIndex: n + 1,
        bass,
        bassSmooth: b.bassSmooth + (bass - b.bassSmooth) * 0.08,
        mid: bass * 0.6,
        high: 0.3,
        lastFrameAt: now,
      };
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [bpm, clock, running]);
  return ref;
}

function Demo() {
  const style: KineticStyle = params.get("style") === "fade" ? "fade" : "edit";
  const mood: Mood = style === "fade" ? "romantic" : "hiphop";
  const song = SONGS[style];
  const still = params.get("still") === "1";
  const reduceMotion = useMemo(() => matchMedia("(prefers-reduced-motion: reduce)").matches, []);
  const { data, length } = useMemo(() => build(song), [song]);

  // The song clock loops; the page reports its position a few times a second, like the player.
  const startedAt = useRef(performance.now());
  const startAt = still ? song.intro + 4.2 : 0;
  const clock = useMemo(
    () => () => (still ? startAt : (startAt + (performance.now() - startedAt.current) / 1000) % length),
    [still, startAt, length],
  );
  const [position, setPosition] = useState(startAt);
  useEffect(() => {
    if (still) return;
    const id = window.setInterval(() => setPosition(clock()), 250);
    return () => window.clearInterval(id);
  }, [clock, still]);

  const beat = useDemoBeat(song.bpm, clock, !still && !reduceMotion);
  const preset = MOODS[mood];

  return (
    <div className="kd-stage" style={{ "--kd-a": song.colours[0], "--kd-b": song.colours[1] } as CSSProperties}>
      <KineticLyrics
        data={data}
        position={position}
        isPlaying={!still}
        trackKey={`demo-${style}`}
        reduceMotion={reduceMotion}
        kineticStyle={style}
        mood={mood}
        amount={motionAmount(mood, "calm")}
        accent={preset.accent}
        beat={beat}
        title={song.title}
        artist={song.artist}
      />
    </div>
  );
}

createRoot(document.getElementById("root")!).render(<Demo />);
