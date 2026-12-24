import { useCallback, useEffect, useMemo, useRef } from "react";
import { convertFileSrc } from "@tauri-apps/api/core";
import { HiddenYouTubePlayer } from "./HiddenYouTubePlayer";
import type { DeckSlot } from "../lib/engine/deck";
import { youtubeDeck, youtubeError } from "../lib/engine/youtubeDeck";
import { localAwareDeck, type LocalAwareDeck, type LocalFile } from "../lib/engine/localFileDeck";
import { ensureDownloadsLoaded, formatQualityLabel, offlineFileFor, useDownloadsVersion } from "../lib/downloads";
import { isTauriEnvironment } from "../lib/search";

/** The app's playback decks: one plays, the other gets the next song ready for crossfades. */
export function PlaybackDecks({ slots }: { slots: DeckSlot[] }) {
  return (
    <>
      {slots.map((slot) => (
        <DeckView key={slot.key} slot={slot} />
      ))}
    </>
  );
}

/** The downloaded file for a song, as a URL the webview can play; null when it has none. */
function findLocalFile(videoId: string): LocalFile | null {
  if (!videoId || !isTauriEnvironment()) return null;
  const file = offlineFileFor(videoId);
  if (!file) return null;
  const quality = formatQualityLabel(file.sampleRate, file.bitDepth);
  return {
    url: convertFileSrc(file.filePath),
    label: quality ? `Downloaded file · ${quality}` : "Downloaded file",
  };
}

/**
 * A deck: the hidden YouTube player plus an <audio> element for downloaded files. A song
 * with a downloaded file plays from disk at full quality; every other song streams as before.
 */
function DeckView({ slot }: { slot: DeckSlot }) {
  const audioRef = useRef<HTMLAudioElement>(null);
  const deckRef = useRef<LocalAwareDeck | null>(null);
  const slotRef = useRef(slot);
  slotRef.current = slot;

  // Re-render when a download finishes or a file is deleted, so the YouTube player is only
  // handed songs that have no file.
  useDownloadsVersion();
  useEffect(() => {
    if (isTauriEnvironment()) void ensureDownloadsLoaded();
  }, []);

  useEffect(
    () => () => {
      deckRef.current?.dispose();
      deckRef.current = null;
    },
    [],
  );

  const videoId = slot.track?.videoId;
  const hasFile = videoId ? findLocalFile(videoId) !== null : false;
  // While the song plays from disk the YouTube player isn't given it, so it can't start it too.
  const youtubeVideoId = hasFile ? undefined : videoId;

  const onYouTubeReady = useCallback((player: Parameters<typeof youtubeDeck>[0]) => {
    const audio = audioRef.current;
    const current = slotRef.current;
    if (!audio) {
      current.onReady(youtubeDeck(player));
      return;
    }
    deckRef.current?.dispose();
    const deck = localAwareDeck(youtubeDeck(player), audio, findLocalFile, {
      onStateChange: (state) => slotRef.current.onStateChange(state),
      onError: (error) => slotRef.current.onError(error),
    });
    deckRef.current = deck;
    // The YouTube player cues its first song by itself; a downloaded first song is ours to load.
    const first = current.track?.videoId;
    if (first && findLocalFile(first)) {
      deck.load({ videoId: first }, { startSeconds: current.initialSeconds, autoplay: current.autoplay });
    }
    current.onReady(deck);
  }, []);

  const handlers = useMemo(
    () => ({
      onStateChange: (state: Parameters<DeckSlot["onStateChange"]>[0]) => {
        const deck = deckRef.current;
        if (deck) deck.youtubeStateChange(state);
        else slotRef.current.onStateChange(state);
      },
      onError: (code: number) => {
        const deck = deckRef.current;
        if (deck) deck.youtubeError(youtubeError(code));
        else slotRef.current.onError(youtubeError(code));
      },
    }),
    [],
  );

  return (
    <>
      <audio ref={audioRef} preload="auto" hidden />
      <HiddenYouTubePlayer
        videoId={youtubeVideoId}
        initialSeconds={slot.initialSeconds}
        autoPlayOnMount={slot.autoplay}
        onReady={onYouTubeReady}
        onStateChange={handlers.onStateChange}
        onError={handlers.onError}
        onTrackChange={slot.onTrackInfo}
      />
    </>
  );
}
