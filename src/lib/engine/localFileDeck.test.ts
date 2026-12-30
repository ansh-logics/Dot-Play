import { describe, expect, it, vi } from "vitest";
import type { PlaybackDeck, PlaybackState } from "./deck";
import { localAwareDeck } from "./localFileDeck";

/** Enough of an <audio> element for the deck: events, src, time and play/pause. */
class FakeAudio extends EventTarget {
  src = "";
  currentTime = 0;
  duration = 240;
  paused = true;
  ended = false;
  readyState = 0;
  volume = 1;
  muted = false;
  playbackRate = 1;
  play = vi.fn(async () => {
    this.paused = false;
    this.dispatchEvent(new Event("playing"));
  });
  pause = vi.fn(() => {
    this.paused = true;
  });
  load = vi.fn();
  removeAttribute = vi.fn((name: string) => {
    if (name === "src") this.src = "";
  });
  /** The browser has read the file's header. */
  ready() {
    this.readyState = 1;
    this.dispatchEvent(new Event("loadedmetadata"));
  }
}

function fakeYoutube(): PlaybackDeck {
  return {
    source: "youtube",
    load: vi.fn(),
    play: vi.fn(),
    pause: vi.fn(),
    seek: vi.fn(),
    position: () => 12,
    duration: () => 200,
    setVolume: vi.fn(),
    setMuted: vi.fn(),
    setRate: vi.fn(),
  };
}

function setup(files: Record<string, string>) {
  const audio = new FakeAudio();
  const youtube = fakeYoutube();
  const states: PlaybackState[] = [];
  const onError = vi.fn();
  const deck = localAwareDeck(
    youtube,
    audio as unknown as HTMLAudioElement,
    (id) => (files[id] ? { url: files[id], label: "Downloaded file · 24-bit / 96 kHz" } : null),
    { onStateChange: (s) => states.push(s), onError },
  );
  return { audio, youtube, states, onError, deck };
}

describe("localAwareDeck", () => {
  it("streams songs without a file from YouTube, as before", () => {
    const { deck, youtube, audio } = setup({});
    deck.load({ videoId: "song1" }, { startSeconds: 5, autoplay: true });
    expect(youtube.load).toHaveBeenCalledWith({ videoId: "song1" }, { startSeconds: 5, autoplay: true });
    expect(audio.src).toBe("");
    expect(deck.isLocal()).toBe(false);
    expect(deck.position()).toBe(12);
  });

  it("plays a downloaded song from its file, starting where asked", async () => {
    const { deck, youtube, audio, states } = setup({ song1: "asset://song1.flac" });
    deck.load({ videoId: "song1" }, { startSeconds: 30, autoplay: true });
    expect(youtube.load).not.toHaveBeenCalled();
    expect(youtube.pause).toHaveBeenCalled();
    expect(audio.src).toBe("asset://song1.flac");
    audio.ready();
    await Promise.resolve();
    expect(audio.currentTime).toBe(30);
    expect(audio.play).toHaveBeenCalled();
    expect(states).toContain("playing");
    expect(deck.duration()).toBe(240);
    expect(deck.stats?.()).toMatchObject({ source: "file", quality: "Downloaded file · 24-bit / 96 kHz" });
  });

  it("cues a downloaded song without playing when autoplay is off", () => {
    const { deck, audio, states } = setup({ song1: "asset://song1.flac" });
    deck.load({ videoId: "song1" }, { autoplay: false });
    audio.ready();
    expect(audio.play).not.toHaveBeenCalled();
    expect(states.at(-1)).toBe("cued");
  });

  it("sends controls to the file while it plays and ignores YouTube's own events", () => {
    const { deck, youtube, audio, states } = setup({ song1: "asset://song1.flac" });
    deck.load({ videoId: "song1" }, { autoplay: false });
    audio.ready();
    deck.seek(42);
    deck.setVolume(50);
    deck.setRate(1.25);
    deck.pause();
    expect(audio.currentTime).toBe(42);
    expect(audio.volume).toBe(0.5);
    expect(audio.playbackRate).toBe(1.25);
    expect(youtube.seek).not.toHaveBeenCalled();
    const before = states.length;
    deck.youtubeStateChange("playing");
    expect(states.length).toBe(before);
  });

  it("goes back to YouTube for the next song without a file", () => {
    const { deck, youtube, audio, states } = setup({ song1: "asset://song1.flac" });
    deck.load({ videoId: "song1" }, { autoplay: true });
    deck.load({ videoId: "song2" }, { autoplay: true });
    expect(audio.src).toBe("");
    expect(youtube.load).toHaveBeenCalledWith({ videoId: "song2" }, { startSeconds: 0, autoplay: true });
    deck.youtubeStateChange("playing");
    expect(states.at(-1)).toBe("playing");
  });

  it("plays the song from YouTube when its file can't be read", () => {
    const { deck, youtube, audio } = setup({ song1: "asset://missing.flac" });
    deck.load({ videoId: "song1" }, { startSeconds: 8, autoplay: true });
    audio.dispatchEvent(new Event("error"));
    expect(youtube.load).toHaveBeenCalledWith({ videoId: "song1" }, { startSeconds: 8, autoplay: true });
    expect(deck.isLocal()).toBe(false);
  });

  it("does not report the source swap's pause as the listener pausing", () => {
    const { deck, audio, states } = setup({ song1: "asset://a.flac", song2: "asset://b.flac" });
    deck.load({ videoId: "song1" }, { autoplay: true });
    audio.ready();
    deck.load({ videoId: "song2" }, { autoplay: true });
    audio.dispatchEvent(new Event("pause"));
    expect(states).not.toContain("paused");
  });

  describe("a song that is only on this computer", () => {
    const only = { url: "asset://own.flac", label: "Your file", onlyHere: "it can't be played." };
    function own(find: (id: string) => ReturnType<Parameters<typeof localAwareDeck>[2]>) {
      const audio = new FakeAudio();
      const youtube = fakeYoutube();
      const states: PlaybackState[] = [];
      const onError = vi.fn();
      const deck = localAwareDeck(youtube, audio as unknown as HTMLAudioElement, find, { onStateChange: (s) => states.push(s), onError });
      return { audio, youtube, states, onError, deck };
    }
    const settle = () => new Promise((done) => setTimeout(done, 5));

    it("is skipped with a reason when it can't play, never sent to YouTube", async () => {
      const { deck, audio, youtube, onError } = own(() => only);
      deck.load({ videoId: "device:1" }, { autoplay: true });
      audio.dispatchEvent(new Event("error"));
      expect(onError).not.toHaveBeenCalled();
      await settle();
      expect(onError).toHaveBeenCalledWith(expect.objectContaining({ unplayable: true, reason: "it can't be played." }));
      expect(youtube.load).not.toHaveBeenCalled();
    });

    it("left paused, says so only when asked to play", async () => {
      const { deck, audio, states, onError } = own(() => only);
      deck.load({ videoId: "device:1" }, { autoplay: false });
      audio.dispatchEvent(new Event("error"));
      await settle();
      expect(onError).not.toHaveBeenCalled();
      expect(states.at(-1)).toBe("paused");
      deck.play();
      await settle();
      expect(onError).toHaveBeenCalledOnce();
    });

    it("waits for its file to be found, and starts where asked", async () => {
      const { deck, audio, states } = own(async () => only);
      deck.load({ videoId: "device:1" }, { startSeconds: 40, autoplay: false });
      deck.play();
      expect(audio.play).not.toHaveBeenCalled();
      await settle();
      expect(audio.src).toBe(only.url);
      audio.ready();
      expect(audio.currentTime).toBe(40);
      expect(states.at(-1)).toBe("playing");
    });

    it("a file found late doesn't replace the song picked since", async () => {
      const { deck, audio, youtube } = own((id) => (id === "device:1" ? Promise.resolve(only) : null));
      deck.load({ videoId: "device:1" }, { autoplay: true });
      deck.load({ videoId: "song2" }, { autoplay: true });
      await settle();
      expect(audio.src).toBe("");
      expect(youtube.load).toHaveBeenCalledOnce();
      expect(deck.isLocal()).toBe(false);
    });

    it("a file that is gone is skipped, and the next song plays", async () => {
      const { deck, audio, onError } = own((id) => (id === "device:1" ? Promise.resolve({ missing: "it is gone." }) : only));
      deck.load({ videoId: "device:1" }, { autoplay: true });
      await settle();
      expect(onError).toHaveBeenCalledWith(expect.objectContaining({ reason: "it is gone." }));
      deck.load({ videoId: "device:2" }, { autoplay: true });
      audio.ready();
      expect(audio.play).toHaveBeenCalledOnce();
    });
  });
});
