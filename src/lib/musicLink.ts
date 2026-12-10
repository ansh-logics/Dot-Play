/** What a pasted YouTube or YouTube Music link points at. */
export type MusicLink =
  | { kind: "song"; videoId: string }
  | { kind: "playlist"; id: string }
  | { kind: "album"; id: string }
  | { kind: "artist"; id: string };

const HOSTS = ["music.youtube.com", "www.youtube.com", "youtube.com", "m.youtube.com", "youtu.be"];
const VIDEO_ID = /^[\w-]{11}$/;

/**
 * Reads a YouTube Music or YouTube link (a song, playlist, album or artist channel).
 * Null for anything else, including ordinary search text.
 */
export function parseMusicLink(text: string): MusicLink | null {
  const input = text.trim();
  if (!input || /\s/.test(input)) return null;
  let url: URL;
  try {
    url = new URL(/^https?:\/\//i.test(input) ? input : `https://${input}`);
  } catch {
    return null;
  }
  const host = url.hostname.toLowerCase();
  if (!HOSTS.includes(host)) return null;
  const parts = url.pathname.split("/").filter(Boolean);

  if (host === "youtu.be") {
    return parts.length === 1 && VIDEO_ID.test(parts[0]) ? { kind: "song", videoId: parts[0] } : null;
  }
  if (parts[0] === "watch") {
    const videoId = url.searchParams.get("v") ?? "";
    return VIDEO_ID.test(videoId) ? { kind: "song", videoId } : null;
  }
  if (parts[0] === "playlist") {
    const id = url.searchParams.get("list") ?? "";
    // "OLAK5uy_…" is how YouTube Music links an album from outside the app.
    return id.length >= 2 ? { kind: "playlist", id } : null;
  }
  if (parts[0] === "browse" && parts[1]) {
    const id = parts[1];
    if (id.startsWith("MPRE")) return { kind: "album", id };
    if (id.startsWith("UC")) return { kind: "artist", id };
    if (id.startsWith("VL")) return { kind: "playlist", id: id.slice(2) };
    return null;
  }
  if (parts[0] === "channel" && parts[1]?.startsWith("UC")) return { kind: "artist", id: parts[1] };
  return null;
}
