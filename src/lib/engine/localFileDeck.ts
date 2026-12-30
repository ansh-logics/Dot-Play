import type { DeckError, DeckStats, DeckTrack, PlaybackDeck, PlaybackState } from "./deck";

/**
 * A deck that plays a file when the song has one (a downloaded song, or one from the listener's
 * own folders), and the YouTube deck otherwise.
 *
 * The file plays in an <audio> element straight from disk, so a lossless or Hi-Res FLAC is
 * decoded at its own sample rate and bit depth (no lossy re-encode on the way). Everything
 * usePlayback does (crossfades, volume, speed, seeking) goes through the same PlaybackDeck
 * calls, so the rest of the app doesn't know which one is playing.
 */

/** The file for a song. */
export interface LocalFile {
  /** URL the webview can load (the file path through the asset protocol). */
  url: string;
  /** Shown in "Stats for nerds", e.g. "Lossless file · 24-bit / 96 kHz". */
  label: string;
  /** The song exists only as this file: when it can't be played, this says why (it ends a
   *  "Skipped …:" sentence) and YouTube is not asked. Null: play it from YouTube then. */
  onlyHere?: string | null;
}

/** A song whose file isn't there any more, and that YouTube doesn't have. */
export interface MissingFile {
  missing: string;
}

export interface LocalAwareDeckEvents {
  onStateChange: (state: PlaybackState) => void;
  onError: (error: DeckError) => void;
}

export interface LocalAwareDeck extends PlaybackDeck {
  /** Whether the song loaded now plays from a downloaded file. */
  isLocal(): boolean;
  /** The YouTube player's own state changes; passed on only while YouTube is playing. */
  youtubeStateChange(state: PlaybackState): void;
  /** The YouTube player's errors; passed on only while YouTube is playing. */
  youtubeError(error: DeckError): void;
  /** Stops the file and drops its listeners (the deck is going away). */
  dispose(): void;
}

export function localAwareDeck(
  youtube: PlaybackDeck,
  audio: HTMLAudioElement,
  findFile: (videoId: string) => LocalFile | MissingFile | null | Promise<LocalFile | MissingFile>,
  events: LocalAwareDeckEvents,
): LocalAwareDeck {
  let local: { videoId: string; file: LocalFile } | null = null;
  /** Why the song loaded now can't play, kept until the listener asks to hear it. */
  let broken: string | null = null;
  /** Where to start the file once its length is known (a seek before metadata is lost). */
  let pendingStart = 0;
  let pendingAutoplay = false;
  /** A new file is loading: swapping the source fires a "pause" that isn't the listener's. */
  let loading = false;
  let bufferingEvents = 0;
  let hasPlayed = false;
  let volume = 100;
  let muted = false;

  const emit = (state: PlaybackState) => {
    if (local) events.onStateChange(state);
  };

  const stopFile = () => {
    audio.pause();
    audio.removeAttribute("src");
    audio.load();
  };

  /** After the current call: the queue moves to this song only once `load` has returned. */
  const reportBroken = () => {
    const song = local;
    setTimeout(() => {
      if (song && local === song && broken) {
        events.onError({ message: `Can't play this song: ${broken}`, unplayable: true, reason: broken });
      }
    }, 0);
  };

  const playFile = () => {
    if (broken) return reportBroken();
    void audio.play().catch(() => {
      // Autoplay refused or the file vanished: the "error" listener handles a broken file;
      // a refused play just leaves the song paused.
      emit("paused");
    });
  };

  const onMeta = () => {
    if (!local) return;
    loading = false;
    if (pendingStart > 0 && pendingStart < (audio.duration || Infinity)) audio.currentTime = pendingStart;
    pendingStart = 0;
    if (pendingAutoplay) playFile();
    else emit("cued");
  };
  const onPlaying = () => {
    hasPlayed = true;
    emit("playing");
  };
  const onPause = () => {
    if (!loading && !audio.ended) emit("paused");
  };
  const onWaiting = () => {
    if (hasPlayed) bufferingEvents += 1;
    emit("buffering");
  };
  const onEnded = () => emit("ended");
  /** The file can't be read: play the same song from YouTube instead. */
  const onFileError = () => {
    if (!local) return;
    const { videoId, file } = local;
    if (file.onlyHere) {
      if (broken) return;
      broken = file.onlyHere;
      loading = false;
      if (pendingAutoplay || !audio.paused) reportBroken();
      else emit("paused");
      return;
    }
    const startSeconds = audio.currentTime || pendingStart;
    const autoplay = pendingAutoplay || !audio.paused;
    local = null;
    loading = false;
    stopFile();
    youtube.load({ videoId }, { startSeconds, autoplay });
  };

  audio.addEventListener("loadedmetadata", onMeta);
  audio.addEventListener("playing", onPlaying);
  audio.addEventListener("pause", onPause);
  audio.addEventListener("waiting", onWaiting);
  audio.addEventListener("ended", onEnded);
  audio.addEventListener("error", onFileError);

  const applyVolume = () => {
    audio.volume = Math.min(1, Math.max(0, volume / 100));
    audio.muted = muted;
  };

  const startFile = (file: LocalFile | MissingFile) => {
    if ("missing" in file) {
      broken = file.missing;
      loading = false;
      if (pendingAutoplay) reportBroken();
      else emit("paused");
      return;
    }
    audio.src = file.url;
    audio.load();
  };

  const deck: LocalAwareDeck = {
    source: "youtube",
    isLocal: () => local !== null,
    load: (track: DeckTrack, { startSeconds = 0, autoplay }) => {
      const file = findFile(track.videoId);
      if (!file) {
        if (local) {
          local = null;
          broken = null;
          stopFile();
        }
        youtube.load(track, { startSeconds, autoplay });
        return;
      }
      if (!local) youtube.pause();
      const known = file instanceof Promise || "missing" in file ? { url: "", label: "" } : file;
      const song = { videoId: track.videoId, file: known };
      // The song before goes quiet at once, not when this one's file has been found.
      if (file instanceof Promise && local) stopFile();
      local = song;
      broken = null;
      bufferingEvents = 0;
      hasPlayed = false;
      pendingStart = startSeconds;
      pendingAutoplay = autoplay;
      loading = true;
      applyVolume();
      if (file instanceof Promise) {
        void file.then((found) => {
          if (local !== song) return;
          if (!("missing" in found)) song.file = found;
          startFile(found);
        });
      } else startFile(file);
      emit(autoplay ? "buffering" : "unstarted");
    },
    play: () => {
      if (!local) return youtube.play();
      pendingAutoplay = true;
      // Still being found: it starts by itself then.
      if (broken || local.file.url) playFile();
    },
    pause: () => {
      if (!local) return youtube.pause();
      pendingAutoplay = false;
      audio.pause();
    },
    seek: (seconds) => {
      if (!local) return youtube.seek(seconds);
      if (audio.readyState >= 1) audio.currentTime = Math.max(0, seconds);
      else pendingStart = Math.max(0, seconds);
    },
    position: () => (local ? audio.currentTime || pendingStart : youtube.position()),
    duration: () => (local ? (Number.isFinite(audio.duration) ? audio.duration : 0) : youtube.duration()),
    setVolume: (next) => {
      volume = next;
      applyVolume();
      youtube.setVolume(next);
    },
    setMuted: (next) => {
      muted = next;
      applyVolume();
      youtube.setMuted(next);
    },
    setRate: (rate) => {
      audio.playbackRate = rate;
      youtube.setRate(rate);
    },
    stats: (): DeckStats => {
      if (!local) {
        return (
          youtube.stats?.() ?? {
            source: "youtube",
            videoId: null,
            loadedFraction: null,
            quality: null,
            rate: 1,
            bufferingEvents: 0,
          }
        );
      }
      return {
        source: "file",
        videoId: local.videoId,
        loadedFraction: 1,
        quality: local.file.label,
        rate: audio.playbackRate || 1,
        bufferingEvents,
      };
    },
    youtubeStateChange: (state) => {
      if (!local) events.onStateChange(state);
    },
    youtubeError: (error) => {
      if (!local) events.onError(error);
    },
    dispose: () => {
      audio.removeEventListener("loadedmetadata", onMeta);
      audio.removeEventListener("playing", onPlaying);
      audio.removeEventListener("pause", onPause);
      audio.removeEventListener("waiting", onWaiting);
      audio.removeEventListener("ended", onEnded);
      audio.removeEventListener("error", onFileError);
      local = null;
      stopFile();
    },
  };
  return deck;
}
