import type { SearchResult } from "@app/lib/search";

/**
 * Made-up songs with drawn covers and our own words, for the shots of the Signature players.
 * One colour world each, so the player's colours change with the song.
 */
interface DemoSong {
  title: string;
  artist: string;
  /** Seconds. */
  duration: number;
  /** The cover's drawing, in a 1200 x 1200 box. */
  art: string;
  /** Seconds and the line sung from there. */
  lyrics: [number, string][];
}

const words = (start: number, step: number, lines: string[]): [number, string][] => lines.map((line, i) => [start + i * step, line]);

const SONGS: Record<string, DemoSong> = {
  signature: {
    title: "Paper Suns",
    artist: "Ida Morrow",
    duration: 214,
    art: `<defs>
      <linearGradient id="s" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffc46b"/><stop offset=".45" stop-color="#ff7a45"/><stop offset="1" stop-color="#c2203a"/></linearGradient>
      <radialGradient id="o" cx=".38" cy=".32" r=".8"><stop offset="0" stop-color="#fff3d6"/><stop offset=".55" stop-color="#ffd08a"/><stop offset="1" stop-color="#ff9a52"/></radialGradient>
      <linearGradient id="a" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#f0503f"/><stop offset="1" stop-color="#a5142f"/></linearGradient>
      <linearGradient id="b" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#b81a34"/><stop offset="1" stop-color="#5e0b26"/></linearGradient>
      <linearGradient id="c" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#6d0f2b"/><stop offset="1" stop-color="#2a0616"/></linearGradient></defs>
      <rect width="1200" height="1200" fill="url(#s)"/>
      <circle cx="640" cy="470" r="400" fill="#ffb05c" opacity=".28"/><circle cx="640" cy="470" r="330" fill="#ffc27a" opacity=".35"/>
      <circle cx="640" cy="470" r="250" fill="url(#o)"/>
      <path d="M0 760C180 640 330 640 520 730S900 830 1200 640V1200H0Z" fill="url(#a)"/>
      <path d="M0 900C240 790 420 860 640 920S1000 940 1200 820V1200H0Z" fill="url(#b)"/>
      <path d="M0 1060C260 960 520 1010 760 1060S1080 1060 1200 1000V1200H0Z" fill="url(#c)"/>`,
    lyrics: words(52, 5.2, [
      "We folded up the morning",
      "and hung it by the door",
      "You said the light was borrowed",
      "I said then borrow more",
      "Every window is a sunrise",
      "if you turn the room around",
      "Paper suns above the city",
      "never touching ground",
      "Hold the corners, hold them steady",
      "till the colour settles in",
      "We were never only paper",
      "we were only wearing thin",
      "Every window is a sunrise",
      "and it opens from within",
    ]),
  },
  scurve: {
    title: "Night Swim",
    artist: "Low Harbour",
    duration: 198,
    art: `<defs>
      <linearGradient id="s" x1="0" y1="0" x2=".3" y2="1"><stop offset="0" stop-color="#1b1464"/><stop offset=".5" stop-color="#5b3cc4"/><stop offset="1" stop-color="#0c0a33"/></linearGradient>
      <radialGradient id="m" cx=".4" cy=".35" r=".75"><stop offset="0" stop-color="#ffffff"/><stop offset=".6" stop-color="#d9d0ff"/><stop offset="1" stop-color="#a08bf0"/></radialGradient>
      <linearGradient id="w" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#4a35b8"/><stop offset="1" stop-color="#070521"/></linearGradient></defs>
      <rect width="1200" height="1200" fill="url(#s)"/>
      <circle cx="520" cy="410" r="380" fill="#8f7bff" opacity=".14"/><circle cx="520" cy="410" r="280" fill="#b3a4ff" opacity=".2"/>
      <circle cx="520" cy="410" r="190" fill="url(#m)"/>
      <rect y="660" width="1200" height="540" fill="url(#w)"/>
      <g fill="none" stroke="#e4dcff" stroke-linecap="round" stroke-width="16">
      <path d="M380 716H660" opacity=".95"/><path d="M440 770H730" opacity=".78"/><path d="M330 826H590" opacity=".62"/><path d="M430 884H790" opacity=".48"/><path d="M280 944H560" opacity=".36"/><path d="M470 1006H760" opacity=".26"/></g>
      <g fill="#fff"><circle cx="150" cy="180" r="5"/><circle cx="910" cy="140" r="6"/><circle cx="1040" cy="330" r="4"/><circle cx="820" cy="560" r="4"/><circle cx="210" cy="520" r="4"/><circle cx="1000" cy="560" r="5"/></g>`,
    lyrics: words(46, 4.9, [
      "Leave the car lights on the gravel",
      "leave your watch inside a shoe",
      "There's a moon across the water",
      "and it's halfway home to you",
      "One breath, then under",
      "One breath, then through",
      "The cold is only thunder",
      "that forgot what it could do",
      "Swim until the town goes quiet",
      "swim until the stars come loose",
      "One breath, then under",
      "One breath, then through",
      "We were heavy on the shoreline",
      "now we're light as something new",
    ]),
  },
  orbit: {
    title: "Slow Planet",
    artist: "Juno & the Tides",
    duration: 241,
    art: `<defs>
      <radialGradient id="s" cx=".5" cy=".45" r=".8"><stop offset="0" stop-color="#0f8f86"/><stop offset=".55" stop-color="#06504f"/><stop offset="1" stop-color="#021f24"/></radialGradient>
      <linearGradient id="p" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#d8ffe9"/><stop offset=".45" stop-color="#4fe0b5"/><stop offset="1" stop-color="#04786f"/></linearGradient>
      <clipPath id="c"><circle cx="600" cy="560" r="290"/></clipPath></defs>
      <rect width="1200" height="1200" fill="url(#s)"/>
      <g fill="none" stroke="#8ff5d8"><ellipse cx="600" cy="560" rx="560" ry="170" stroke-width="3" opacity=".35" transform="rotate(-18 600 560)"/><ellipse cx="600" cy="560" rx="470" ry="130" stroke-width="16" opacity=".55" transform="rotate(-18 600 560)"/></g>
      <circle cx="600" cy="560" r="290" fill="url(#p)"/>
      <g clip-path="url(#c)" fill="none" stroke-linecap="round"><path d="M260 470C450 400 700 520 960 400" stroke="#ffffff" stroke-width="34" opacity=".4"/><path d="M260 590C480 520 720 650 960 540" stroke="#04786f" stroke-width="46" opacity=".35"/><path d="M280 720C500 660 700 770 940 670" stroke="#03524f" stroke-width="60" opacity=".45"/></g>
      <path d="M155 705A470 130 -18 0 0 1047 415" fill="none" stroke="#c9fff0" stroke-width="16" opacity=".95"/>
      <circle cx="985" cy="250" r="44" fill="#d8ffe9"/><g fill="#eafff8"><circle cx="190" cy="250" r="6"/><circle cx="300" cy="960" r="5"/><circle cx="960" cy="930" r="7"/><circle cx="760" cy="150" r="5"/><circle cx="110" cy="860" r="4"/></g>`,
    lyrics: words(68, 5.4, [
      "Turn a little slower",
      "there's nowhere we should be",
      "The day is just a shadow",
      "that you're casting onto me",
      "Round and round and easy",
      "round and round we go",
      "Everything worth keeping",
      "is a thing that's moving slow",
      "I'll be your small moon",
      "you be the pull of the sea",
      "Round and round and easy",
      "you come back round to me",
      "Turn a little slower",
      "let the evening find its feet",
    ]),
  },
  wave: {
    title: "Salt and Neon",
    artist: "Pier Eleven",
    duration: 187,
    art: `<defs>
      <linearGradient id="s" x1="0" y1="0" x2=".2" y2="1"><stop offset="0" stop-color="#ffd3a8"/><stop offset=".45" stop-color="#ff7fa0"/><stop offset="1" stop-color="#c22c8d"/></linearGradient>
      <linearGradient id="a" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#ff5f9c"/><stop offset="1" stop-color="#b01f8c"/></linearGradient>
      <linearGradient id="b" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#d12f94"/><stop offset="1" stop-color="#6a1783"/></linearGradient>
      <linearGradient id="c" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#8b1f8f"/><stop offset="1" stop-color="#2f0d57"/></linearGradient></defs>
      <rect width="1200" height="1200" fill="url(#s)"/>
      <circle cx="820" cy="400" r="210" fill="#fff0d9" opacity=".9"/><circle cx="820" cy="400" r="300" fill="#fff0d9" opacity=".2"/>
      <path d="M0 590C150 500 300 500 450 590S750 680 900 590S1100 520 1200 570V1200H0Z" fill="url(#a)"/>
      <path d="M0 720C160 800 320 800 480 720S800 640 960 720S1120 780 1200 750V1200H0Z" fill="url(#b)"/>
      <path d="M0 880C150 800 300 800 450 880S750 960 900 880S1100 820 1200 860V1200H0Z" fill="url(#c)"/>
      <g fill="none" stroke="#ffe3f0" stroke-width="7" stroke-linecap="round" opacity=".55"><path d="M930 650C1010 612 1085 608 1160 634"/><path d="M560 770C680 725 800 720 910 765"/><path d="M140 930C240 885 340 885 440 930"/></g>`,
    lyrics: words(47, 4.8, [
      "Pink light on the pavement",
      "salt along your sleeve",
      "The arcade keeps on singing",
      "long after we leave",
      "Run it back, run it back",
      "to the song beneath the pier",
      "All the neon in the water",
      "spelling out that we were here",
      "You were dancing like the tide does",
      "in and out and never late",
      "Run it back, run it back",
      "let the last train wait",
      "Pink light on the pavement",
      "and the whole sea keeping time",
    ]),
  },
};

export const isDemoSong = (id: string | null): id is string => id !== null && id in SONGS;

const cover = (song: DemoSong) =>
  `data:image/svg+xml,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="1200" viewBox="0 0 1200 1200">${song.art}</svg>`)}`;

const stamp = (s: number) => `[${String(Math.floor(s / 60)).padStart(2, "0")}:${(s % 60).toFixed(2).padStart(5, "0")}]`;

export function demoSong(id: string) {
  const song = SONGS[id];
  const art = cover(song);
  const track: SearchResult = { videoId: `site-demo-${id}`, title: song.title, artist: song.artist, thumbnailUrl: art, itemType: "song" };
  return { track, cover: art, duration: song.duration, lyrics: song.lyrics.map(([at, line]) => `${stamp(at)}${line}`).join("\n") };
}

/** The other songs, as what plays next. */
export const demoQueue = (id: string) => Object.keys(SONGS).filter((other) => other !== id).map((other) => demoSong(other).track);
