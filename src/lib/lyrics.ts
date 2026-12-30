import { invoke } from "@tauri-apps/api/core";
import { isTauriEnvironment } from "./search";
import { DEFAULT_PROVIDERS, getPin, providerOrderArg, readProviderSettings } from "./lyricsPrefs";
import { readDeviceLyrics } from "./deviceLyrics";
import { isDeviceId, UNKNOWN_ARTIST } from "./deviceId";
import { DOWNLOADS } from "./features";
import { readOfflineLyrics } from "./offlineLyrics";

export interface LyricWord {
  text: string;
  startTime: number;
  endTime: number;
}

export interface RichLyricLine {
  id: number;
  startTime: number;
  endTime: number;
  text: string;
  words?: LyricWord[]; // Word/syllable-level timing for Apple Music-style fluid karaoke
  /** Backing vocals (TTML `ttm:role="x-bg"`), shown as a softer line under the lead. */
  background?: { text: string; words?: LyricWord[] };
  /** Who sings it (TTML `ttm:agent`, e.g. "v1", "v2"), when the lyrics say. */
  agent?: string;
  /** Duets: the second voice's lines sit on the other side ("end"). */
  side?: "start" | "end";
}

export interface TrackLyrics {
  synced: boolean;
  hasWordTiming: boolean;
  syncType: "word" | "line" | "plain" | "unavailable";
  lines: RichLyricLine[];
  plainText?: string;
  source: string; // e.g. "SimpMusic" | "lrc.red" | "BiniLyrics" | "BetterLyrics" | "LyricsPlus" | "Unison" | "LRCLIB" | "YouTube Music"
  isrc?: string;
}

// Backward compatibility type alias
export type SyncedLyricLine = RichLyricLine;

export interface LyricsPayload {
  source: string;
  isrc?: string;
  ttml?: string;
  syncedLyrics?: string;
  plainLyrics?: string;
  richSyncJson?: string;
  instrumental?: boolean;
}

// In-memory cache by key to avoid duplicate network calls
const lyricsCache = new Map<string, TrackLyrics>();
/** Songs kept in memory; the oldest is dropped first (Rust keeps its own on-disk cache). */
const LYRICS_CACHE_LIMIT = 300;

function rememberLyrics(key: string, lyrics: TrackLyrics) {
  lyricsCache.delete(key);
  lyricsCache.set(key, lyrics);
  if (lyricsCache.size > LYRICS_CACHE_LIMIT) {
    const oldest = lyricsCache.keys().next().value;
    if (oldest !== undefined) lyricsCache.delete(oldest);
  }
}

function decodeText(value: string): string {
  return value
    .replace(/&#x([0-9a-f]+);/gi, (_, code) => String.fromCodePoint(Number.parseInt(code, 16)))
    .replace(/&#(\d+);/g, (_, code) => String.fromCodePoint(Number.parseInt(code, 10)))
    .replace(/&nbsp;/gi, " ")
    .replace(/&amp;/gi, "&")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">")
    .replace(/&quot;/gi, '"')
    .replace(/&apos;/gi, "'");
}

export function cleanTrackTitle(title: string): string {
  if (!title) return "";
  return title
    .replace(
      /\s*[([](official\s*(music\s*)?(video|audio|lyric\s*video|visualizer)?|audio|lyrics?|remastered|hd|4k|extended|clean\s*version|hq|full\s*song)[)\]]/gi,
      "",
    )
    .replace(/\s*-\s*official\s*(music\s*)?(video|audio).*/gi, "")
    .trim();
}

export function cleanArtistName(artist: string): {
  cleanArtist: string;
  primaryArtist: string;
} {
  if (!artist) return { cleanArtist: "", primaryArtist: "" };
  const base = artist
    .split(/[•·|/\\]/)[0]
    .replace(/\s*-\s*Topic/i, "")
    .trim();
  const primary = base.split(/&|,|\bfeat\b\.?|\bft\b\.?/i)[0].trim();
  return { cleanArtist: base, primaryArtist: primary || base };
}

/**
 * Parses timestamps from TTML / Apple-style XML into floating seconds.
 * Supports "00:01:23.456", "01:23.456", "12.34s", "12340ms"
 */
export function parseTtmlTime(timeStr: string): number {
  if (!timeStr) return 0;
  const s = timeStr.trim();
  if (s.endsWith("ms")) {
    return parseFloat(s.slice(0, -2)) / 1000;
  }
  if (s.endsWith("s")) {
    return parseFloat(s.slice(0, -1));
  }
  const parts = s.split(":");
  if (parts.length === 3) {
    const hours = parseFloat(parts[0]);
    const minutes = parseFloat(parts[1]);
    const seconds = parseFloat(parts[2]);
    return hours * 3600 + minutes * 60 + seconds;
  }
  if (parts.length === 2) {
    const minutes = parseFloat(parts[0]);
    const seconds = parseFloat(parts[1]);
    return minutes * 60 + seconds;
  }
  return parseFloat(s) || 0;
}

const TTML_METADATA_NS = "http://www.w3.org/ns/ttml#metadata";

const isBackgroundSpan = (el: Element) =>
  (el.getAttribute("ttm:role") ?? el.getAttributeNS(TTML_METADATA_NS, "role")) === "x-bg";

/** Words collected from one TTML line, either the lead or its backing vocals. */
interface WordSink {
  words: LyricWord[];
  /** Whitespace seen since the last word; becomes that next word's leading space. */
  pending: string;
}

const newSink = (): WordSink => ({ words: [], pending: "" });

/** A word's display text: one leading space if whitespace preceded it, never at line start. */
function joinWordText(sink: WordSink, raw: string): string {
  if (sink.words.length === 0) return raw.trimStart();
  if (raw.startsWith(" ")) return raw;
  return sink.pending + raw;
}

/** Joined, whitespace-normalised text of a sink. */
const sinkText = (sink: WordSink) => sink.words.map((w) => w.text).join("").trim();

/**
 * Walks a TTML element's children in document order. Leaf spans become words (with the
 * whitespace before them as a single leading space); `x-bg` spans are routed to `bg`.
 */
function walkTtml(node: Element, sink: WordSink, bg: WordSink | null, begin: string, end: string) {
  for (const child of Array.from(node.childNodes)) {
    if (child.nodeType === 3 /* text */) {
      if (/\s/.test(child.textContent ?? "")) sink.pending = " ";
      continue;
    }
    if (child.nodeType !== 1) continue;
    const el = child as Element;
    if (el.localName !== "span") {
      sink.pending = " ";
      continue;
    }
    const spanBegin = el.getAttribute("begin") || begin;
    const spanEnd = el.getAttribute("end") || end;
    if (bg && isBackgroundSpan(el)) {
      walkTtml(el, bg, null, spanBegin, spanEnd);
      continue;
    }
    if (el.getElementsByTagName("span").length > 0) {
      walkTtml(el, sink, bg, spanBegin, spanEnd);
      continue;
    }
    const raw = decodeText(el.textContent ?? "").replace(/\s+/g, " ");
    if (!raw.trim()) {
      sink.pending = " ";
      continue;
    }
    sink.words.push({
      text: joinWordText(sink, raw),
      startTime: parseTtmlTime(spanBegin),
      endTime: parseTtmlTime(spanEnd),
    });
    sink.pending = "";
  }
}

/** Builds a line from lead + backing-vocal sinks; a backing-only line is promoted to the lead. */
function buildTtmlLine(
  id: number,
  startTime: number,
  endTime: number,
  lead: WordSink,
  bg: WordSink,
  untimedText: string,
): RichLyricLine | null {
  let main = lead;
  let back: WordSink | null = bg.words.length > 0 ? bg : null;
  if (main.words.length === 0 && back) {
    main = back;
    back = null;
  }
  const text = main.words.length > 0 ? sinkText(main) : untimedText.trim();
  if (!text) return null;
  const lastEnd = Math.max(
    0,
    ...main.words.map((w) => w.endTime),
    ...(back?.words.map((w) => w.endTime) ?? []),
  );
  return {
    id,
    startTime,
    endTime: endTime > startTime ? endTime : lastEnd > startTime ? lastEnd : startTime + 3.5,
    text,
    words: main.words.length > 0 ? main.words : undefined,
    background: back ? { text: sinkText(back), words: back.words } : undefined,
  };
}

/**
 * Parses Apple-style TTML XML lyrics into RichLyricLine with word-by-word syllable timing.
 * Backing vocals (`ttm:role="x-bg"`) are kept out of the lead line and returned as `background`.
 */
export function parseTtml(xmlContent: string): RichLyricLine[] {
  if (!xmlContent) return [];
  const lines: RichLyricLine[] = [];

  if (typeof DOMParser !== "undefined") {
    try {
      const doc = new DOMParser().parseFromString(xmlContent, "text/xml");
      let idCounter = 0;
      for (const p of Array.from(doc.getElementsByTagName("p"))) {
        const beginAttr = p.getAttribute("begin") || "0";
        const endAttr = p.getAttribute("end") || "0";
        const lead = newSink();
        const bg = newSink();
        walkTtml(p, lead, bg, beginAttr, endAttr);
        const line = buildTtmlLine(
          idCounter,
          parseTtmlTime(beginAttr),
          parseTtmlTime(endAttr),
          lead,
          bg,
          decodeText(p.textContent || "").replace(/\s+/g, " "),
        );
        if (line) {
          const agent = p.getAttribute("ttm:agent") ?? p.getAttributeNS(TTML_METADATA_NS, "agent");
          if (agent) line.agent = agent;
          lines.push(line);
          idCounter++;
        }
      }

      if (lines.length > 0) {
        lines.sort((a, b) => a.startTime - b.startTime);
        return assignDuetSides(lines, groupAgents(xmlContent));
      }
    } catch (err) {
      console.warn("[DOT Music] DOMParser TTML failed, falling back to regex:", err);
    }
  }

  // Regex fallback for TTML (no DOMParser available or the XML was rejected).
  const pRegex = /<p\b[^>]*\bbegin="([^"]+)"[^>]*\bend="([^"]+)"[^>]*>([\s\S]*?)<\/p>/gi;
  let match: RegExpExecArray | null;
  let id = 0;
  while ((match = pRegex.exec(xmlContent)) !== null) {
    const { main, background } = splitBackgroundSpans(match[3]);
    const lead = regexWords(main);
    const bg = regexWords(background);
    const line = buildTtmlLine(
      id,
      parseTtmlTime(match[1]),
      parseTtmlTime(match[2]),
      lead,
      bg,
      decodeText(main.replace(/<[^>]+>/g, "")).replace(/\s+/g, " "),
    );
    if (line) {
      const agent = match[0].slice(0, match[0].indexOf(">")).match(/\bttm:agent="([^"]+)"/)?.[1];
      if (agent) line.agent = agent;
      lines.push(line);
      id++;
    }
  }

  lines.sort((a, b) => a.startTime - b.startTime);
  return assignDuetSides(lines, groupAgents(xmlContent));
}

/**
 * Agents declared as a group (`<ttm:agent type="group" xml:id="…">`), plus Apple's "v1000",
 * which is used for everyone singing together.
 */
export function groupAgents(xml: string): Set<string> {
  const groups = new Set(["v1000"]);
  for (const tag of xml.match(/<ttm:agent\b[^>]*>/gi) ?? []) {
    if (!/\btype="group"/i.test(tag)) continue;
    const id = tag.match(/\bxml:id="([^"]+)"/i)?.[1];
    if (id) groups.add(id);
  }
  return groups;
}

/** Above this share of lines on the "end" side, the song is flipped: the lead belongs at the start. */
const MOSTLY_END = 0.85;

/**
 * Duets: lines move to the other side each time the singer changes, so a conversation reads
 * left-right. Group lines and lines without a singer stay at the start and don't change whose
 * turn it is. Songs with one singer are left alone.
 */
export function assignDuetSides(lines: RichLyricLine[], groups: Set<string>): RichLyricLine[] {
  const singers = new Set(lines.map((l) => l.agent).filter((a): a is string => Boolean(a) && !groups.has(a!)));
  if (singers.size < 2) return lines;
  let side: "start" | "end" = "start";
  let last: string | null = null;
  for (const line of lines) {
    const agent = line.agent;
    if (!agent || groups.has(agent)) {
      line.side = "start";
      continue;
    }
    if (last !== null && agent !== last) side = side === "start" ? "end" : "start";
    last = agent;
    line.side = side;
  }
  const ends = lines.filter((l) => l.side === "end").length;
  if (ends / lines.length > MOSTLY_END) {
    for (const line of lines) if (line.agent && !groups.has(line.agent)) line.side = line.side === "end" ? "start" : "end";
  }
  return lines;
}

/** Separates `x-bg` span blocks (which contain nested spans) from the rest of a line's XML. */
function splitBackgroundSpans(inner: string): { main: string; background: string } {
  const openRe = /<span\b[^>]*ttm:role="x-bg"[^>]*>/gi;
  let main = "";
  let background = "";
  let cursor = 0;
  let open: RegExpExecArray | null;
  while ((open = openRe.exec(inner)) !== null) {
    main += inner.slice(cursor, open.index);
    // Find the matching </span>, counting nested spans.
    const tagRe = /<\/?span\b[^>]*>/gi;
    tagRe.lastIndex = open.index + open[0].length;
    let depth = 1;
    let tag: RegExpExecArray | null;
    let close = inner.length;
    while ((tag = tagRe.exec(inner)) !== null) {
      depth += tag[0].startsWith("</") ? -1 : tag[0].endsWith("/>") ? 0 : 1;
      if (depth === 0) {
        close = tag.index;
        cursor = tag.index + tag[0].length;
        break;
      }
    }
    background += " " + inner.slice(open.index + open[0].length, close);
    if (depth !== 0) cursor = inner.length;
    openRe.lastIndex = cursor;
  }
  main += inner.slice(cursor);
  return { main, background };
}

/** Timed leaf spans from a TTML fragment, with whitespace between them as leading spaces. */
function regexWords(fragment: string): WordSink {
  const sink = newSink();
  const spanRe = /<span\b[^>]*\bbegin="([^"]+)"[^>]*\bend="([^"]+)"[^>]*>([^<]*)<\/span>/gi;
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = spanRe.exec(fragment)) !== null) {
    if (/\s/.test(fragment.slice(last, m.index).replace(/<[^>]+>/g, ""))) sink.pending = " ";
    last = m.index + m[0].length;
    const raw = decodeText(m[3]).replace(/\s+/g, " ");
    if (!raw.trim()) {
      sink.pending = " ";
      continue;
    }
    sink.words.push({
      text: joinWordText(sink, raw),
      startTime: parseTtmlTime(m[1]),
      endTime: parseTtmlTime(m[2]),
    });
    sink.pending = "";
  }
  return sink;
}

/**
 * Parses SimpMusic's richSyncLyrics JSON structure into RichLyricLine.
 */
export function parseRichSyncJson(jsonStr: string): RichLyricLine[] {
  if (!jsonStr) return [];
  try {
    const parsed = JSON.parse(jsonStr);
    if (!Array.isArray(parsed)) return [];

    const lines: RichLyricLine[] = [];
    let idCounter = 0;

    for (const item of parsed) {
      const text = item.text || item.line || "";
      let start = Number(item.startTime ?? item.start ?? 0);
      let end = Number(item.endTime ?? item.end ?? 0);

      // Normalize milliseconds to seconds if values are large
      if (start > 1000) start /= 1000;
      if (end > 1000) end /= 1000;

      let words: LyricWord[] | undefined;
      if (Array.isArray(item.words) && item.words.length > 0) {
        words = item.words.map((w: any) => {
          let wStart = Number(w.startTime ?? w.start ?? start);
          let wEnd = Number(w.endTime ?? w.end ?? end);
          if (wStart > 1000) wStart /= 1000;
          if (wEnd > 1000) wEnd /= 1000;
          return {
            text: w.text || w.word || "",
            startTime: wStart,
            endTime: wEnd,
          };
        });
      }

      if (text.trim()) {
        lines.push({
          id: idCounter++,
          startTime: start,
          endTime: end > start ? end : start + 3.5,
          text: text.trim(),
          words,
        });
      }
    }

    lines.sort((a, b) => a.startTime - b.startTime);
    return lines;
  } catch (err) {
    console.warn("[DOT Music] Failed to parse richSyncLyrics JSON:", err);
    return [];
  }
}

/**
 * Parses Enhanced LRC (with syllable timestamps) or standard LRC into RichLyricLine.
 */
export function parseEnhancedLrc(lrcContent: string): RichLyricLine[] {
  if (!lrcContent) return [];
  const lines = lrcContent.split("\n");
  const result: RichLyricLine[] = [];
  const timestampRegex = /\[(\d{1,3}):(\d{2}(?:[.:]\d+)?)\]/g;
  const wordRegex = /<(\d{1,3}):(\d{2}(?:[.:]\d+)?)>([^<]+)/g;
  const offset = Number(lrcContent.match(/^\[offset:([+-]?\d+)\]/im)?.[1] ?? 0) / 1000;

  let idCounter = 0;
  for (const rawLine of lines) {
    const trimmed = decodeText(rawLine.trim());
    if (!trimmed) continue;
    const timestamps = [...trimmed.matchAll(timestampRegex)];
    if (timestamps.length > 0) {
      const lastTimestamp = timestamps.at(-1)!;
      const rest = trimmed.slice((lastTimestamp.index ?? 0) + lastTimestamp[0].length).trim();

      // Check if line contains word-level syllable tags <mm:ss.xx>
      const words: LyricWord[] = [];
      let wordMatch: RegExpExecArray | null;
      let cleanText = rest;

      if (rest.includes("<")) {
        while ((wordMatch = wordRegex.exec(rest)) !== null) {
          const wMin = parseInt(wordMatch[1], 10);
          const wSec = parseFloat(wordMatch[2].replace(":", "."));
          const wStart = wMin * 60 + wSec + offset;
          const wText = wordMatch[3];
          words.push({
            text: wText,
            startTime: wStart,
            endTime: wStart + 0.8, // will be smoothed
          });
        }
        cleanText = rest.replace(/<[^>]+>/g, "").trim();
      }

      // Smooth word end times
      if (words.length > 0) {
        for (let i = 0; i < words.length - 1; i++) {
          words[i].endTime = Math.max(words[i].startTime, words[i + 1].startTime);
        }
      }

      for (const timestamp of timestamps) {
        const minutes = Number.parseInt(timestamp[1], 10);
        const seconds = Number.parseFloat(timestamp[2].replace(":", "."));
        const lineStart = minutes * 60 + seconds + offset;
        result.push({
          id: idCounter++,
          startTime: lineStart,
          endTime: lineStart + 3.5,
          text: cleanText || "♪",
          words: words.length > 0 ? words.map((word) => ({ ...word })) : undefined,
        });
      }
    }
  }

  // Smooth line end times to next line start
  result.sort((a, b) => a.startTime - b.startTime);
  for (let i = 0; i < result.length - 1; i++) {
    result[i].endTime = Math.min(result[i].startTime + 8, result[i + 1].startTime);
  }

  return result;
}

export function parsePlainLyrics(plain: string): RichLyricLine[] {
  if (!plain) return [];
  const rawLines = plain
    .split("\n")
    .map((l) => l.trim())
    .filter((l) => l.length > 0);

  if (rawLines.length === 0) return [];

  return rawLines.map((text, idx) => ({
    id: idx,
    startTime: 0,
    endTime: 0,
    text,
  }));
}

/** One provider's answer, parsed the same way whether it came from a lookup or the picker. */
function parsePayload(payload: LyricsPayload, duration?: number): TrackLyrics | null {
  const parsed = processLyricsPayload(payload, duration);
  return parsed.lines.length > 0 ? parsed : null;
}

/**
 * Multi-provider Rich-Synced Lyrics Fetcher (BitChord Architecture).
 *
 * Waterfall Hierarchy:
 * 1. SimpMusic (by YouTube video ID, supports richSyncLyrics)
 * 2. BiniLyrics (recording identification, ISRC & TTML)
 * 3. lrc.red (Apple-style TTML / syllable timing by ISRC or search)
 * 4. BetterLyrics & QQ Karaoke
 * 5. LyricsPlus Mirrors (with last-working mirror cache)
 * 6. Unison
 */
export async function fetchLyricsMultiProvider(
  title: string,
  artist: string,
  duration?: number,
  videoId?: string,
  album?: string,
): Promise<TrackLyrics> {
  const providerOrder = providerOrderArg(readProviderSettings(DEFAULT_PROVIDERS));
  const pinned = videoId ? getPin(videoId) : undefined;
  const baseKey = videoId || `${title}::${artist}`;
  const cacheKey = `${baseKey}::${providerOrder?.join("|") ?? "default"}::${pinned ?? ""}`;
  if (lyricsCache.has(cacheKey)) {
    return lyricsCache.get(cacheKey)!;
  }

  // A downloaded song uses the lyrics saved with it (works offline). A version the listener
  // picked by hand ("Wrong lyrics?") still comes from the providers.
  if (DOWNLOADS && videoId && !pinned) {
    const saved = await readOfflineLyrics(videoId);
    if (saved) {
      rememberLyrics(cacheKey, saved);
      return saved;
    }
  }

  // A song from this computer: timed words that came with the file, then the providers (asked by
  // name), then the file's plain words.
  const onDevice = isDeviceId(videoId);
  let plainFromFile: TrackLyrics | null = null;
  if (videoId && onDevice && !pinned) {
    const own = await readDeviceLyrics(videoId);
    const fromFile = own.payload ? parsePayload(own.payload, duration) : null;
    const timed = own.saved && own.saved.syncType !== "plain" ? own.saved : fromFile?.synced ? fromFile : null;
    plainFromFile = own.saved ?? fromFile;
    const answer = timed ?? (artist === UNKNOWN_ARTIST ? plainFromFile : null);
    if (answer) {
      rememberLyrics(cacheKey, answer);
      return answer;
    }
  }

  const cleanTitle = cleanTrackTitle(title);
  const { cleanArtist, primaryArtist } = cleanArtistName(artist);

  // A failed lookup (offline, timeout) isn't an answer: it isn't cached, so the song tries again.
  let failed = false;
  // 1. Native Tauri multi-provider orchestrator
  if (isTauriEnvironment() && !(onDevice && artist === UNKNOWN_ARTIST)) {
    try {
      const payload = await invoke<LyricsPayload | null>("get_lyrics", {
        videoId: videoId && !isDeviceId(videoId) ? videoId : null,
        title: cleanTitle,
        artist: primaryArtist || cleanArtist,
        album: album || null,
        duration: duration || null,
        providerOrder,
        pinned,
      });

      if (payload) {
        const parsed = parsePayload(payload, duration);
        if (parsed) {
          rememberLyrics(cacheKey, parsed);
          return parsed;
        }
      }
    } catch (err) {
      failed = true;
      console.warn("[DOT Music] Tauri multi-provider get_lyrics failed:", err);
    }
  }

  if (plainFromFile) {
    if (!failed) rememberLyrics(cacheKey, plainFromFile);
    return plainFromFile;
  }

  // Not found. Providers are intentionally called only through Tauri so the
  // desktop app has one observable, rate-limited network boundary.
  const notFound: TrackLyrics = {
    synced: false,
    hasWordTiming: false,
    syncType: "unavailable",
    lines: [],
    source: "unavailable",
  };
  if (!failed) rememberLyrics(cacheKey, notFound);
  return notFound;
}

/**
 * Every provider's answer for a song, best-ranked first, for the "Wrong lyrics?" picker.
 *
 * Like the normal lookup, providers are only asked through Tauri. Candidates are not cached:
 * the picker is opened rarely, and a provider's answer can change between songs.
 */
export async function fetchLyricsCandidates(
  title: string,
  artist: string,
  duration?: number,
  videoId?: string,
  album?: string,
): Promise<TrackLyrics[]> {
  if (!isTauriEnvironment()) return [];

  const cleanTitle = cleanTrackTitle(title);
  const { cleanArtist, primaryArtist } = cleanArtistName(artist);
  const providerOrder = providerOrderArg(readProviderSettings(DEFAULT_PROVIDERS));

  const payloads = await invoke<LyricsPayload[]>("get_lyrics_candidates", {
    videoId: videoId && !isDeviceId(videoId) ? videoId : null,
    title: cleanTitle,
    artist: primaryArtist || cleanArtist,
    album: album || null,
    duration: duration || null,
    providerOrder,
  });

  if (!Array.isArray(payloads)) return [];
  return payloads
    .map((payload) => parsePayload(payload, duration))
    .filter((candidate): candidate is TrackLyrics => candidate !== null);
}

/**
 * Whether timed lines carry real timing. Some sources wrap plain lyrics in LRC with every
 * line at [00:00.00] (or a handful of identical stamps); shown as synced, the last line
 * would count as "current" from the first second and the panel would sit at the bottom.
 */
export function hasRealTiming(lines: RichLyricLine[]): boolean {
  if (lines.length < 2) return lines.length === 1 && lines[0].startTime > 0;
  const starts = lines.map((l) => l.startTime);
  const distinct = new Set(starts.map((t) => Math.round(t * 10))).size;
  const span = Math.max(...starts) - Math.min(...starts);
  // Real lyrics move through the song: most lines start at their own time, spread over it.
  return distinct >= Math.max(2, Math.ceil(lines.length * 0.5)) && span >= Math.min(10, lines.length);
}

/**
 * Whether the timing fits the song that's actually playing. Lyrics timed for another
 * version (an extended mix, a music video with a long intro) run past the end of the song
 * or start most of the way through it, and would highlight the wrong lines all along.
 */
export function timingFitsSong(lines: RichLyricLine[], duration?: number): boolean {
  if (!duration || duration < 30 || lines.length === 0) return true;
  const first = lines[0].startTime;
  const last = lines[lines.length - 1].startTime;
  return last <= duration + 5 && first <= duration * 0.6;
}

/** Timed lyrics without real timing, or timed for a different version of the song, are
 *  shown as plain lyrics in their written order. */
function untimedAsPlain(result: TrackLyrics, duration?: number): TrackLyrics {
  if (!result.synced || (hasRealTiming(result.lines) && timingFitsSong(result.lines, duration))) return result;
  return asPlain(result);
}

/** The same lyrics as plain text. The source's own plain lyrics are used as they are when it
 *  sent them; otherwise the timed lines, without their timing. */
export function asPlain(result: TrackLyrics): TrackLyrics {
  const fromSource = result.plainText ? parsePlainLyrics(result.plainText) : [];
  return {
    ...result,
    synced: false,
    hasWordTiming: false,
    syncType: "plain",
    lines:
      fromSource.length > 0
        ? fromSource
        : result.lines.map((line, id) => ({
            id,
            startTime: 0,
            endTime: 0,
            text: line.text,
            background: line.background ? { ...line.background, words: undefined } : undefined,
          })),
  };
}

/** `duration` (seconds) is the playing song's length, used to catch timing for another version. */
export function processLyricsPayload(payload: LyricsPayload, duration?: number): TrackLyrics {
  return untimedAsPlain(processRawLyricsPayload(payload), duration);
}

function processRawLyricsPayload(payload: LyricsPayload): TrackLyrics {
  // A. TTML (Apple-style syllable timing)
  if (payload.ttml) {
    const lines = parseTtml(payload.ttml);
    if (lines.length > 0) {
      const hasWordTiming = lines.some((l) => Boolean(l.words && l.words.length > 0));
      return {
        synced: true,
        hasWordTiming,
        syncType: hasWordTiming ? "word" : "line",
        lines,
        plainText: payload.plainLyrics,
        source: payload.source,
        isrc: payload.isrc,
      };
    }
  }

  // B. RichSync JSON (SimpMusic syllable timing)
  if (payload.richSyncJson) {
    const lines = (() => {
      const jsonLines = parseRichSyncJson(payload.richSyncJson!);
      return jsonLines.length > 0 ? jsonLines : parseEnhancedLrc(payload.richSyncJson!);
    })();
    if (lines.length > 0) {
      const hasWordTiming = lines.some((l) => Boolean(l.words && l.words.length > 0));
      return {
        synced: true,
        hasWordTiming,
        syncType: hasWordTiming ? "word" : "line",
        lines,
        plainText: payload.plainLyrics,
        source: payload.source,
        isrc: payload.isrc,
      };
    }
  }

  // C. Enhanced / Standard LRC
  if (payload.syncedLyrics) {
    const lines = parseEnhancedLrc(payload.syncedLyrics);
    if (lines.length > 0) {
      const hasWordTiming = lines.some((l) => Boolean(l.words && l.words.length > 0));
      return {
        synced: true,
        hasWordTiming,
        syncType: hasWordTiming ? "word" : "line",
        lines,
        plainText: payload.plainLyrics,
        source: payload.source,
        isrc: payload.isrc,
      };
    }
  }

  // D. Plain text lyrics
  if (payload.plainLyrics) {
    const lines = parsePlainLyrics(payload.plainLyrics);
    return {
      synced: false,
      hasWordTiming: false,
      syncType: "plain",
      lines,
      plainText: payload.plainLyrics,
      source: payload.source,
      isrc: payload.isrc,
    };
  }

  if (payload.instrumental) {
    return {
      synced: false,
      hasWordTiming: false,
      syncType: "plain",
      lines: [
        {
          id: 0,
          startTime: 0,
          endTime: 9999,
          text: "♪ Instrumental Track",
        },
      ],
      source: "instrumental",
    };
  }

  return {
    synced: false,
    hasWordTiming: false,
    syncType: "unavailable",
    lines: [],
    source: "unavailable",
  };
}
