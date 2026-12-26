/**
 * Which device a visitor is on, and which file of which release each platform downloads.
 * Pure, so it can be tested without a browser or the network (platforms.test.ts).
 */

export type Platform = "mac" | "windows" | "linux" | "android";

/**
 * The platform to offer first, or null when this device can't run the app (iPhone, iPad, a TV,
 * anything unknown): those visitors are sent to the install section instead. With no user agent
 * (the prerender), a Mac is assumed.
 */
export function detectPlatform(ua: string, maxTouchPoints: number): Platform | null {
  if (ua === "") return "mac";
  if (/Android/i.test(ua)) return "android";
  if (/iPhone|iPad|iPod/i.test(ua)) return null;
  if (/Windows/i.test(ua)) return "windows";
  // iPadOS reports itself as a Mac; a touch screen gives it away.
  if (/Macintosh/i.test(ua)) return maxTouchPoints > 1 ? null : "mac";
  if (/Linux|X11|CrOS/i.test(ua)) return "linux";
  return null;
}

export interface Asset {
  name: string;
  size: number;
  browser_download_url: string;
  download_count?: number;
}

export interface Release {
  tag_name: string;
  prerelease: boolean;
  draft: boolean;
  assets: Asset[];
}

export interface Picked {
  macVersion: string | null;
  dmgUrl: string | null;
  dmgSizeMb: number | null;
  windowsVersion: string | null;
  exeUrl: string | null;
  exeSizeMb: number | null;
  linuxVersion: string | null;
  appImageUrl: string | null;
  debUrl: string | null;
  linuxSizeMb: number | null;
  androidVersion: string | null;
  apkUrl: string | null;
  apkSizeMb: number | null;
  /** Installer downloads across every release, when GitHub answers. */
  downloads: number | null;
}

const sizeMb = (asset: Asset | undefined) => (asset ? Math.round((asset.size / 1024 / 1024) * 10) / 10 : null);
const INSTALLER = /\.(dmg|exe|AppImage|deb|apk)$/;

/** The newest release whose tag matches and that has an asset ending in `suffix`. */
function newest(releases: Release[], tag: RegExp, suffix: string) {
  const release = releases.find((r) => tag.test(r.tag_name) && r.assets.some((a) => a.name.endsWith(suffix)));
  return { release, asset: release?.assets.find((a) => a.name.endsWith(suffix)) };
}

/**
 * The releases list comes newest first. The Mac app is the newest full release with a plain v* tag;
 * Windows, Linux and Android are windows-v*, linux-v* and android-v*, full or pre-release.
 */
export function pickReleases(list: Release[] | null): Picked {
  if (!Array.isArray(list)) {
    return {
      macVersion: null,
      dmgUrl: null,
      dmgSizeMb: null,
      windowsVersion: null,
      exeUrl: null,
      exeSizeMb: null,
      linuxVersion: null,
      appImageUrl: null,
      debUrl: null,
      linuxSizeMb: null,
      androidVersion: null,
      apkUrl: null,
      apkSizeMb: null,
      downloads: null,
    };
  }
  const releases = list.filter((r) => !r.draft);
  const mac = releases.find((r) => !r.prerelease && /^v\d/.test(r.tag_name));
  const dmg = mac?.assets.find((a) => a.name.endsWith(".dmg"));
  const win = newest(releases, /^windows-v\d/, "-setup.exe");
  const linux = newest(releases, /^linux-v\d/, ".AppImage");
  const deb = linux.release?.assets.find((a) => a.name.endsWith(".deb"));
  const android = newest(releases, /^android-v\d/, ".apk");
  const version = (release: Release | undefined, prefix: string) => (release ? release.tag_name.replace(prefix, "") : null);
  return {
    macVersion: mac?.tag_name ?? null,
    dmgUrl: dmg?.browser_download_url ?? null,
    dmgSizeMb: sizeMb(dmg),
    windowsVersion: version(win.release, "windows-"),
    exeUrl: win.asset?.browser_download_url ?? null,
    exeSizeMb: sizeMb(win.asset),
    linuxVersion: version(linux.release, "linux-"),
    appImageUrl: linux.asset?.browser_download_url ?? null,
    debUrl: deb?.browser_download_url ?? null,
    linuxSizeMb: sizeMb(linux.asset),
    androidVersion: version(android.release, "android-"),
    apkUrl: android.asset?.browser_download_url ?? null,
    apkSizeMb: sizeMb(android.asset),
    downloads: releases
      .flatMap((r) => r.assets ?? [])
      .filter((a) => INSTALLER.test(a.name))
      .reduce((sum, a) => sum + (a.download_count ?? 0), 0),
  };
}
