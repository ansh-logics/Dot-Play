import type { PlaybackDeck } from "./deck";

export interface LateDeck extends PlaybackDeck {
  /** The real player has arrived: it gets the settings, and the song asked for last. */
  attach(real: PlaybackDeck, options?: { skipLoadOf?: string }): void;
}

/**
 * Stands in for the YouTube player until it is there, so a song from this computer can play
 * before YouTube has loaded, or without internet at all. It remembers the sound settings and the
 * last song asked for.
 */
export function lateDeck(): LateDeck {
  let real: PlaybackDeck | null = null;
  let wanted: { videoId: string; startSeconds: number; autoplay: boolean } | null = null;
  let volume: number | null = null;
  let muted: boolean | null = null;
  let rate: number | null = null;

  return {
    source: "youtube",
    load: ({ videoId }, { startSeconds = 0, autoplay }) => {
      if (real) real.load({ videoId }, { startSeconds, autoplay });
      else wanted = { videoId, startSeconds, autoplay };
    },
    play: () => {
      if (real) real.play();
      else if (wanted) wanted.autoplay = true;
    },
    pause: () => {
      if (real) real.pause();
      else if (wanted) wanted.autoplay = false;
    },
    seek: (seconds) => {
      if (real) real.seek(seconds);
      else if (wanted) wanted.startSeconds = seconds;
    },
    position: () => real?.position() ?? wanted?.startSeconds ?? 0,
    duration: () => real?.duration() ?? 0,
    setVolume: (next) => {
      volume = next;
      real?.setVolume(next);
    },
    setMuted: (next) => {
      muted = next;
      real?.setMuted(next);
    },
    setRate: (next) => {
      rate = next;
      real?.setRate(next);
    },
    stats: () =>
      real?.stats?.() ?? { source: "youtube", videoId: null, loadedFraction: null, quality: null, rate: rate ?? 1, bufferingEvents: 0 },
    attach: (player, { skipLoadOf } = {}) => {
      real = player;
      if (volume !== null) player.setVolume(volume);
      if (muted !== null) player.setMuted(muted);
      if (rate !== null) player.setRate(rate);
      if (wanted && wanted.videoId !== skipLoadOf) {
        const { videoId, startSeconds, autoplay } = wanted;
        player.load({ videoId }, { startSeconds, autoplay });
      }
      wanted = null;
    },
  };
}
