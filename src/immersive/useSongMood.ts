import { useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { isTauriEnvironment } from "../lib/search";
import { moodFromTags, moodFromWords, useMoodOverride, type Mood } from "../lib/songMood";
import type { KineticWord } from "../lib/kineticWords";
import type { NowPlaying } from "../tray/types";

export interface SongMood {
  mood: Mood;
  auto: Mood;
  overridden: boolean;
  genre: string | null;
  source: "itunes" | "lastfm" | "musicbrainz" | "lyrics";
}

/** The song's mood: the listener's choice for this song, else from its genre tags, else from how fast the words come. */
export function useSongMood(np: NowPlaying | null, words: KineticWord[], wanted: boolean): SongMood {
  const artist = np?.artist ?? "";
  const title = np?.title ?? "";
  const duration = np?.duration || null;
  const key = np ? `${artist}\n${title}` : null;
  const [state, setState] = useState<{ key: string; tags: string[]; source: string } | null>(null);

  useEffect(() => {
    if (!key || !wanted || !isTauriEnvironment()) return;
    let cancelled = false;
    invoke<{ tags: string[]; source: string }>("song_tags", { artist, title, duration })
      .then((res) => {
        if (!cancelled) setState({ key, tags: res.tags, source: res.source });
      })
      .catch(() => {
        if (!cancelled) setState({ key, tags: [], source: "" });
      });
    return () => {
      cancelled = true;
    };
  }, [key, wanted, artist, title, duration]);

  const tags = state?.key === key ? state.tags : [];
  const tagMood = moodFromTags(tags);
  const auto = tagMood ?? moodFromWords(words);
  const genre = tags[0] ?? null;
  const tagSource = state?.key === key ? state.source : "";
  const source: "itunes" | "lastfm" | "musicbrainz" | "lyrics" =
    tagMood !== null && (tagSource === "itunes" || tagSource === "lastfm" || tagSource === "musicbrainz")
      ? tagSource
      : "lyrics";
  const override = useMoodOverride(np?.videoId ?? undefined);

  return {
    mood: override ?? auto,
    auto,
    overridden: override !== null,
    genre,
    source,
  };
}
