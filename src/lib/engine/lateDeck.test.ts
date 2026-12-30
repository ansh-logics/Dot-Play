import { describe, expect, it, vi } from "vitest";
import type { PlaybackDeck } from "./deck";
import { lateDeck } from "./lateDeck";

const player = () =>
  ({ source: "youtube", load: vi.fn(), play: vi.fn(), pause: vi.fn(), seek: vi.fn(), position: () => 7, duration: () => 90, setVolume: vi.fn(), setMuted: vi.fn(), setRate: vi.fn() }) satisfies PlaybackDeck;

describe("lateDeck", () => {
  it("hands the settings and the last song asked for to the player when it arrives", () => {
    const late = lateDeck();
    late.setVolume(40);
    late.setRate(1.25);
    late.load({ videoId: "a" }, { autoplay: true });
    late.load({ videoId: "b" }, { autoplay: true });
    late.seek(12);
    late.pause();
    expect(late.position()).toBe(12);
    const real = player();
    late.attach(real);
    expect(real.setVolume).toHaveBeenCalledWith(40);
    expect(real.setRate).toHaveBeenCalledWith(1.25);
    expect(real.setMuted).not.toHaveBeenCalled();
    expect(real.load.mock.calls).toEqual([[{ videoId: "b" }, { startSeconds: 12, autoplay: false }]]);
    late.play();
    expect(real.play).toHaveBeenCalledOnce();
    expect(late.position()).toBe(7);
  });

  it("leaves a song to the player that loads it itself", () => {
    const late = lateDeck();
    late.load({ videoId: "a" }, { autoplay: true });
    const real = player();
    late.attach(real, { skipLoadOf: "a" });
    expect(real.load).not.toHaveBeenCalled();
  });
});
