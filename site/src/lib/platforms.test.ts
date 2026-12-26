import { describe, expect, it } from "vitest";
import { detectPlatform, pickReleases, type Release } from "./platforms";

const UA = {
  linux: "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
  linuxFirefox: "Mozilla/5.0 (X11; Ubuntu; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0",
  android: "Mozilla/5.0 (Linux; Android 15; Nothing Phone) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36",
  windows: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
  mac: "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Safari/605.1.15",
  iphone: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Mobile/15E148 Safari/604.1",
};

describe("detectPlatform", () => {
  it("gives Linux desktops Linux, not the Mac", () => {
    expect(detectPlatform(UA.linux, 0)).toBe("linux");
    expect(detectPlatform(UA.linuxFirefox, 0)).toBe("linux");
  });
  it("gives Android phones Android", () => expect(detectPlatform(UA.android, 5)).toBe("android"));
  it("gives Windows Windows", () => expect(detectPlatform(UA.windows, 0)).toBe("windows"));
  it("gives a Mac the Mac", () => expect(detectPlatform(UA.mac, 0)).toBe("mac"));
  it("can't install on an iPad (reports as a Mac with touch) or an iPhone", () => {
    expect(detectPlatform(UA.mac, 5)).toBeNull();
    expect(detectPlatform(UA.iphone, 5)).toBeNull();
  });
  it("assumes a Mac when there is no user agent (prerender)", () => expect(detectPlatform("", 0)).toBe("mac"));
  it("can't install on an unknown device", () => expect(detectPlatform("SomeTV/1.0", 0)).toBeNull());
});

const asset = (name: string, download_count = 0, size = 10 * 1024 * 1024) => ({
  name,
  size,
  download_count,
  browser_download_url: `https://example.test/${name}`,
});
const RELEASES: Release[] = [
  { tag_name: "v2.0.0", draft: true, prerelease: false, assets: [asset("dot-music_2.0.0_universal.dmg", 99)] },
  { tag_name: "android-v0.2.0", draft: false, prerelease: false, assets: [asset("dotmusic-android-0.2.0.apk", 5)] },
  { tag_name: "windows-v1.9.0", draft: false, prerelease: true, assets: [asset("dot-music_1.9.0_x64-setup.exe", 10), asset("dot-music_1.9.0_x64-setup.exe.sig", 500)] },
  {
    tag_name: "linux-v1.9.0",
    draft: false,
    prerelease: true,
    assets: [asset("dot-music_1.9.0_amd64.AppImage", 3), asset("dot-music_1.9.0_amd64.AppImage.sig", 400), asset("dot-music_1.9.0_amd64.deb", 2)],
  },
  { tag_name: "v1.9.0", draft: false, prerelease: false, assets: [asset("dot-music_1.9.0_universal.dmg", 20), asset("latest.json", 900)] },
  { tag_name: "android-v0.1.2", draft: false, prerelease: true, assets: [asset("dotmusic-android-0.1.2.apk", 4)] },
  { tag_name: "linux-latest", draft: false, prerelease: true, assets: [asset("latest.json", 300)] },
];

describe("pickReleases", () => {
  const picked = pickReleases(RELEASES);
  it("picks the newest full v* release for the Mac, skipping drafts and a newer Android release", () => {
    expect(picked.macVersion).toBe("v1.9.0");
    expect(picked.dmgUrl).toBe("https://example.test/dot-music_1.9.0_universal.dmg");
    expect(picked.dmgSizeMb).toBe(10);
  });
  it("picks the Windows installer", () => {
    expect(picked.windowsVersion).toBe("v1.9.0");
    expect(picked.exeUrl).toBe("https://example.test/dot-music_1.9.0_x64-setup.exe");
  });
  it("picks the Linux AppImage and .deb", () => {
    expect(picked.linuxVersion).toBe("v1.9.0");
    expect(picked.appImageUrl).toBe("https://example.test/dot-music_1.9.0_amd64.AppImage");
    expect(picked.debUrl).toBe("https://example.test/dot-music_1.9.0_amd64.deb");
    expect(picked.linuxSizeMb).toBe(10);
  });
  it("picks the newest Android APK", () => {
    expect(picked.androidVersion).toBe("v0.2.0");
    expect(picked.apkUrl).toBe("https://example.test/dotmusic-android-0.2.0.apk");
  });
  it("counts only installers, the draft excluded", () => {
    // 10 exe + 3 AppImage + 2 deb + 20 dmg + 5 + 4 apk
    expect(picked.downloads).toBe(44);
  });
  it("is all empty when GitHub doesn't answer", () => {
    expect(Object.values(pickReleases(null)).every((v) => v === null)).toBe(true);
  });
});
