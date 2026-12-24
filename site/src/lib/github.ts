import { useEffect, useState } from "react";
import { detectPlatform, pickReleases, type Picked, type Platform, type Release } from "./platforms";

export const REPO = "ansh-logics/Dot-Play";
export const REPO_URL = `https://github.com/${REPO}`;
export const RELEASES_URL = `${REPO_URL}/releases/latest`;
export const ISSUES_URL = `${REPO_URL}/issues`;
/** Fallback when the API is unavailable: Windows, Linux and Android builds are pre-releases. */
export const ALL_RELEASES_URL = `${REPO_URL}/releases`;

export type { Platform };

const UA = typeof navigator !== "undefined" ? navigator.userAgent : "";
const TOUCH_POINTS = typeof navigator !== "undefined" ? navigator.maxTouchPoints : 0;

/** The visitor's device, to put the matching download first; null when it can't run the app. */
export const VISITOR_PLATFORM: Platform | null = detectPlatform(UA, TOUCH_POINTS);

export interface RepoInfo extends Picked {
  stars: number | null;
}

/** The lowest figure the site shows for downloads; the real count was past it in December 2026. */
const DOWNLOADS_FLOOR = 1000;

/** "1,000+", "1,050+"...: the download count rounded down to a 50, never below the floor. */
export function downloadsLabel(downloads: number | null): string {
  const rounded = Math.floor((downloads ?? 0) / 50) * 50;
  return `${Math.max(DOWNLOADS_FLOOR, rounded).toLocaleString()}+`;
}

/** Download link, label details and fallback for one platform. Linux and Android are betas. */
export function downloadFor(info: RepoInfo, platform: Platform) {
  switch (platform) {
    case "windows":
      return {
        url: info.exeUrl ?? ALL_RELEASES_URL,
        label: "Download for Windows",
        version: info.windowsVersion,
        meta: `Windows 10 or 11 · 64-bit · ${info.exeSizeMb ? `${info.exeSizeMb} MB` : "~7 MB"}`,
        beta: false,
      };
    case "linux":
      return {
        url: info.appImageUrl ?? ALL_RELEASES_URL,
        label: "Download for Linux",
        version: info.linuxVersion,
        meta: `64-bit · AppImage or .deb · ${info.linuxSizeMb ? `${info.linuxSizeMb} MB` : "~150 MB"}`,
        beta: true,
      };
    case "android":
      return {
        url: info.apkUrl ?? ALL_RELEASES_URL,
        label: "Download for Android",
        version: info.androidVersion,
        meta: `Android 8 or newer · ${info.apkSizeMb ? `${info.apkSizeMb} MB` : "~10 MB"}`,
        beta: true,
      };
    default:
      return {
        url: info.dmgUrl ?? RELEASES_URL,
        label: "Download for Mac",
        version: info.macVersion,
        meta: `macOS 13+ · Apple silicon & Intel · ${info.dmgSizeMb ? `${info.dmgSizeMb} MB` : "~21 MB"}`,
        beta: false,
      };
  }
}

/** The main download button: the visitor's platform, or the install section if they can't run it. */
export function visitorDownload(info: RepoInfo) {
  if (VISITOR_PLATFORM) return downloadFor(info, VISITOR_PLATFORM);
  return { ...downloadFor(info, "mac"), url: "#install", label: "Get dot(.)music", beta: false };
}

const CACHE_KEY = "dm-site-github-v5";
/** Kept across tabs and visits: the unauthenticated API allows 60 calls an hour per IP. */
const CACHE_MS = 30 * 60 * 1000;
const EMPTY: RepoInfo = { stars: null, ...pickReleases(null) };

function readCache(): RepoInfo | null {
  try {
    const raw = localStorage.getItem(CACHE_KEY);
    if (!raw) return null;
    const { at, info } = JSON.parse(raw) as { at: number; info: RepoInfo };
    return Date.now() - at < CACHE_MS ? info : null;
  } catch {
    return null;
  }
}

async function fetchInfo(): Promise<RepoInfo> {
  const get = (path: string) =>
    fetch(`https://api.github.com/repos/${REPO}${path}`, { headers: { Accept: "application/vnd.github+json" } }).then((r) =>
      r.ok ? r.json() : null,
    );
  // Newest first: one list call covers the Mac release and the Windows, Linux and Android ones.
  const [repo, releases] = await Promise.all([
    get("").catch(() => null),
    get("/releases?per_page=100").catch(() => null) as Promise<Release[] | null>,
  ]);
  return {
    stars: typeof repo?.stargazers_count === "number" ? repo.stargazers_count : null,
    ...pickReleases(releases),
  };
}

/**
 * Live star count and latest release from the GitHub API (unauthenticated, cached for the
 * half an hour). Everything degrades to plain links if the API is unavailable or rate-limited.
 */
export function useRepoInfo(): RepoInfo {
  const [info, setInfo] = useState<RepoInfo>(() => readCache() ?? EMPTY);
  useEffect(() => {
    if (readCache()) return;
    let cancelled = false;
    void fetchInfo().then((next) => {
      if (cancelled) return;
      setInfo(next);
      // A failed or rate-limited fetch isn't cached, so the next visit tries again.
      if (next.macVersion === null && next.stars === null) return;
      try {
        localStorage.setItem(CACHE_KEY, JSON.stringify({ at: Date.now(), info: next }));
      } catch {
        // storage unavailable: fine, just refetch next time
      }
    });
    return () => {
      cancelled = true;
    };
  }, []);
  return info;
}
