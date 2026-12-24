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
});
