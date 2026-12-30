import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { convertFileSrc } from "@tauri-apps/api/core";
import { HiddenYouTubePlayer } from "./HiddenYouTubePlayer";
import type { DeckSlot, PlaybackDeck } from "../lib/engine/deck";
import { youtubeDeck, youtubeError } from "../lib/engine/youtubeDeck";
import { lateDeck, type LateDeck } from "../lib/engine/lateDeck";
import { localAwareDeck, type LocalAwareDeck, type LocalFile, type MissingFile } from "../lib/engine/localFileDeck";
import { isDeviceId } from "../lib/deviceId";
import type { DeviceSong } from "../lib/deviceLibrary";
import { deviceSongNow, findDeviceSong } from "../lib/deviceSongs";
import { DOWNLOADS } from "../lib/features";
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

const GONE: MissingFile = { missing: "its file isn't in your folders any more." };

function deviceFile(song: DeviceSong): LocalFile {
  const quality = formatQualityLabel(song.sampleRate, song.bitDepth);
  return {
    url: convertFileSrc(song.path),
    label: `Your file · ${song.format}${quality ? ` · ${quality}` : ""}`,
    onlyHere: `this ${song.format} file can't be played on this computer.`,
  };
}

/** A song from the listener's own folders: at once, or as soon as the list has been read. */
function findDeviceFile(id: string): LocalFile | Promise<LocalFile | MissingFile> {
  const song = deviceSongNow(id);
  if (song) return deviceFile(song);
  return findDeviceSong(id).then((found) => (found ? deviceFile(found) : GONE));
}

/** The downloaded file for a song, as a URL the webview can play; null when it has none. */
function findDownload(videoId: string): LocalFile | null {
  if (!DOWNLOADS || !videoId || !isTauriEnvironment()) return null;
  const file = offlineFileFor(videoId);
  if (!file) return null;
  const quality = formatQualityLabel(file.sampleRate, file.bitDepth);
  return {
    url: convertFileSrc(file.filePath),
    label: quality ? `Downloaded file · ${quality}` : "Downloaded file",
  };
}

const findLocalFile = (videoId: string) => (isDeviceId(videoId) ? findDeviceFile(videoId) : findDownload(videoId));

/**
 * A deck: the hidden YouTube player plus an <audio> element for files. A song from the
 * listener's own folders, or with a downloaded file, plays from disk at full quality; every
 * other song streams as before.
 */
function DeckView({ slot }: { slot: DeckSlot }) {
  const audioRef = useRef<HTMLAudioElement>(null);
  const deckRef = useRef<LocalAwareDeck | null>(null);
  /** Set when a song from this computer needed the deck before the YouTube player was there. */
  const lateRef = useRef<LateDeck | null>(null);
  const [late, setLate] = useState(false);
  const slotRef = useRef(slot);
  slotRef.current = slot;

  // Re-render when a download finishes or a file is deleted, so the YouTube player is only
  // handed songs that have no file.
  useDownloadsVersion();
  useEffect(() => {
    if (DOWNLOADS && isTauriEnvironment()) void ensureDownloadsLoaded();
  }, []);

  useEffect(
    () => () => {
      deckRef.current?.dispose();
      deckRef.current = null;
      lateRef.current = null;
    },
    [],
  );

  const videoId = slot.track?.videoId;
  const onDevice = isDeviceId(videoId);
  const hasFile = videoId ? onDevice || findDownload(videoId) !== null : false;
  // While the song plays from disk the YouTube player isn't given it, so it can't start it too.
  const youtubeVideoId = hasFile ? undefined : videoId;

  const makeDeck = useCallback((youtube: PlaybackDeck, audio: HTMLAudioElement) => {
    deckRef.current?.dispose();
    const deck = localAwareDeck(youtube, audio, findLocalFile, {
      onStateChange: (state) => slotRef.current.onStateChange(state),
      onError: (error) => slotRef.current.onError(error),
    });
    deckRef.current = deck;
    return deck;
  }, []);

  // A song from this computer doesn't wait for YouTube, which may not come (no internet).
  useEffect(() => {
    const audio = audioRef.current;
    const current = slotRef.current;
    if (!onDevice || !audio || deckRef.current || !current.track) return;
    lateRef.current = lateDeck();
    setLate(true);
    const deck = makeDeck(lateRef.current, audio);
    deck.load(current.track, { startSeconds: current.initialSeconds, autoplay: current.autoplay });
    current.onReady(deck);
  }, [onDevice, makeDeck]);

  const onYouTubeReady = useCallback((player: Parameters<typeof youtubeDeck>[0]) => {
    const audio = audioRef.current;
    const current = slotRef.current;
    if (!audio) {
      current.onReady(youtubeDeck(player));
      return;
    }
    if (lateRef.current && deckRef.current) {
      // The deck is in use already. The YouTube player loads the song it was made with itself.
      lateRef.current.attach(youtubeDeck(player), { skipLoadOf: current.track?.videoId });
      return;
    }
    const deck = makeDeck(youtubeDeck(player), audio);
    // The YouTube player cues its first song by itself; a downloaded first song is ours to load.
    const first = current.track?.videoId;
    if (first && (isDeviceId(first) || findDownload(first))) {
      deck.load({ videoId: first }, { startSeconds: current.initialSeconds, autoplay: current.autoplay });
    }
    current.onReady(deck);
  }, [makeDeck]);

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
        // Once a song from this computer has played, that position is not a YouTube song's.
        initialSeconds={late ? 0 : slot.initialSeconds}
        autoPlayOnMount={slot.autoplay}
        onReady={onYouTubeReady}
        onStateChange={handlers.onStateChange}
        onError={handlers.onError}
        onTrackChange={slot.onTrackInfo}
      />
    </>
  );
}
