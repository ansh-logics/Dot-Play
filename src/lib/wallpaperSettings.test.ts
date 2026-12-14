import { afterEach, describe, expect, it, vi } from "vitest";

async function freshModule() {
  vi.resetModules();
  return import("./wallpaperSettings");
}

function fakeStorage(initial: Record<string, string> = {}) {
  const map = new Map(Object.entries(initial));
  return {
    map,
    storage: {
      getItem: (key: string) => map.get(key) ?? null,
      setItem: (key: string, value: string) => void map.set(key, value),
    },
  };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("wallpaper settings", () => {
  it("start with the lock screen on and the desktop off", async () => {
    const { getWallpaperSettings } = await freshModule();
    expect(getWallpaperSettings()).toEqual({ lockScreen: true, desktop: false });
  });

  it("change, notify listeners and keep the same snapshot until they change", async () => {
    const settings = await freshModule();
    const heard = vi.fn();
    const unsubscribe = settings.subscribeWallpaperSettings(heard);
    const before = settings.getWallpaperSettings();
    expect(settings.getWallpaperSettings()).toBe(before);

    settings.setWallpaperDesktop(true);
    settings.setWallpaperLockScreen(false);

    expect(settings.getWallpaperSettings()).toEqual({ lockScreen: false, desktop: true });
    expect(heard).toHaveBeenCalledTimes(2);
    unsubscribe();
    settings.setWallpaperDesktop(false);
    expect(heard).toHaveBeenCalledTimes(2);
  });

  it("are saved as 1 and 0 under their own keys", async () => {
    const { map, storage } = fakeStorage();
    vi.stubGlobal("localStorage", storage);
    const settings = await freshModule();

    settings.setWallpaperLockScreen(false);
    settings.setWallpaperDesktop(true);

    expect(map.get("dot_wallpaper_lock_v1")).toBe("0");
    expect(map.get("dot_wallpaper_desktop_v1")).toBe("1");
  });

  it("load what was saved", async () => {
    vi.stubGlobal("localStorage", fakeStorage({ dot_wallpaper_lock_v1: "0", dot_wallpaper_desktop_v1: "1" }).storage);
    const { getWallpaperSettings } = await freshModule();
    expect(getWallpaperSettings()).toEqual({ lockScreen: false, desktop: true });
  });

  it("fall back to the defaults when storage can't be read", async () => {
    vi.stubGlobal("localStorage", {
      getItem: () => {
        throw new Error("blocked");
      },
      setItem: () => {
        throw new Error("blocked");
      },
    });
    const settings = await freshModule();
    expect(settings.getWallpaperSettings()).toEqual({ lockScreen: true, desktop: false });
    settings.setWallpaperDesktop(true);
    expect(settings.getWallpaperSettings().desktop).toBe(true);
  });
});
