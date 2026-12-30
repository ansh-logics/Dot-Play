import { describe, expect, it } from "vitest";
import { isKept, restore, snapshot } from "./settingsStore";

function storage(start: Record<string, string> = {}) {
  const map = new Map(Object.entries(start));
  return {
    map,
    get length() {
      return map.size;
    },
    key: (i: number) => [...map.keys()][i] ?? null,
    getItem: (key: string) => map.get(key) ?? null,
    setItem: (key: string, value: string) => void map.set(key, value),
    removeItem: (key: string) => void map.delete(key),
  };
}

describe("settings kept in a file", () => {
  it("brings the choices back into an empty storage (another port, or after an update)", () => {
    const before = storage({ dot_app_skin: "glass", dot_crossfade_s: "6", dot_highres_image_cache_v2: "{}" });
    const after = storage();
    expect(restore(after, { stamp: 5, values: snapshot(before) })).toBe(true);
    expect(Object.fromEntries(after.map)).toEqual({ dot_app_skin: "glass", dot_crossfade_s: "6", dot_settings_stamp: "5" });
  });

  it("an old storage gives way to a newer file, defaults included", () => {
    const old = storage({ dot_app_skin: "signature", dot_crossfade_s: "6", dot_settings_stamp: "3", other: "x" });
    restore(old, { stamp: 9, values: { dot_app_skin: "glass" } });
    expect(old.getItem("dot_app_skin")).toBe("glass");
    expect(old.getItem("dot_crossfade_s")).toBeNull();
    expect(old.getItem("other")).toBe("x");
  });

  it("leaves a storage alone that is as new as the file", () => {
    const now = storage({ dot_app_skin: "glass", dot_settings_stamp: "9" });
    expect(restore(now, { stamp: 9, values: { dot_app_skin: "signature" } })).toBe(false);
    expect(now.getItem("dot_app_skin")).toBe("glass");
  });

  it("keeps choices, not caches", () => {
    expect(["dot_app_skin", "dot_player_skin_glass", "dot.installId", "dot_playback_volume"].every(isKept)).toBe(true);
    expect(["dot_music_track_metadata_cache", "dot_music_queue_session", "dot_settings_stamp", "theme"].some(isKept)).toBe(false);
  });
});
