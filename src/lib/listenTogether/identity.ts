/** The deployed relay; VITE_DOT_RELAY overrides it at build time (e.g. http://127.0.0.1:8787 for wrangler dev). */
export const BUILT_IN_RELAY = "https://dot-music-remote.anshbhatt140.workers.dev";

const NAME_KEY = "dot.listenTogether.name";
const ROOM_KEY = "dot.listenTogether.room";

/** Generate `bytes` random bytes encoded as lowercase hex. */
export function randomHex(bytes: number): string {
  const buf = new Uint8Array(bytes);
  crypto.getRandomValues(buf);
  let out = "";
  for (let i = 0; i < buf.length; i++) {
    out += buf[i].toString(16).padStart(2, "0");
  }
  return out;
}

/** Generate a 32-character lowercase hex room id. */
export function newRoomId(): string {
  return randomHex(16);
}

/** Generate a 16-character lowercase hex member id. */
export function newMemberId(): string {
  return randomHex(8);
}

/** Generate a 64-character lowercase hex member secret. */
export function newSecret(): string {
  return randomHex(32);
}

/** Return the HTTP base URL for the relay, with any trailing slash removed. */
export function relayHttpBase(): string {
  const raw = (import.meta.env.VITE_DOT_RELAY as string | undefined) || BUILT_IN_RELAY;
  return raw.replace(/\/+$/, "");
}

/** Return the WebSocket URL for joining a party room. */
export function partySocketUrl(roomId: string): string {
  const wsBase = relayHttpBase()
    .replace(/^https:\/\//, "wss://")
    .replace(/^http:\/\//, "ws://");
  return `${wsBase}/party/${roomId}`;
}

/** Return the shareable HTTP invite link for a party room. */
export function inviteLink(roomId: string): string {
  return `${relayHttpBase()}/party/${roomId}`;
}

/** Extract a 32-character lowercase hex room id from a raw id or invite URL, or null if invalid. */
export function parseInvite(text: string): string | null {
  const s = text.trim().toLowerCase();
  if (/^[a-f0-9]{32}$/.test(s)) {
    return s;
  }
  const match = s.match(/\/party\/([a-f0-9]{32})(?:[/?#]|$)/);
  return match ? match[1] : null;
}

/** Persisted room credentials used to rejoin after a disconnect or app restart. */
export interface SavedRoom {
  roomId: string;
  memberId: string;
  secret: string;
  /** Set when the member left on purpose; a saved room without it is offered for rejoining. */
  leftAt?: number;
}

/** How a member appears to the room. */
export interface RoomIdentity {
  name: string;
  /** Link to their profile photo. */
  avatar?: string;
}

/** What a signed-in app shows while the account's real name couldn't be fetched. */
const PLACEHOLDER_PROFILE_NAME = "YouTube Music Account";

/** The name and photo of the signed-in account, or null when there is none to use
 *  (signed out, or the profile didn't load), in which case the app asks for a name. */
export function identityFromProfile(
  profile: { name: string; avatarUrl: string } | null | undefined,
): RoomIdentity | null {
  const name = profile?.name.trim() ?? "";
  if (!profile || name === "" || name === PLACEHOLDER_PROFILE_NAME) return null;
  // Room names are at most 32 characters.
  const short = [...name].slice(0, 32).join("").trim();
  return profile.avatarUrl ? { name: short, avatar: profile.avatarUrl } : { name: short };
}

/** Load the member's saved display name, or null if unavailable. */
export function loadName(): string | null {
  if (typeof localStorage === "undefined") {
    return null;
  }
  try {
    return localStorage.getItem(NAME_KEY);
  } catch {
    return null;
  }
}

/** Save the member's display name to localStorage when available. */
export function saveName(name: string): void {
  if (typeof localStorage === "undefined") {
    return;
  }
  try {
    localStorage.setItem(NAME_KEY, name);
  } catch {
    // Storage may be unavailable or full.
  }
}

/** Load and validate the saved room credentials, or null if missing or invalid. */
export function loadSavedRoom(): SavedRoom | null {
  if (typeof localStorage === "undefined") {
    return null;
  }
  try {
    const raw = localStorage.getItem(ROOM_KEY);
    if (!raw) {
      return null;
    }
    const parsed: unknown = JSON.parse(raw);
    if (typeof parsed !== "object" || parsed === null) {
      return null;
    }
    const candidate = parsed as Record<string, unknown>;
    if (
      typeof candidate.roomId !== "string" ||
      !/^[a-f0-9]{32}$/.test(candidate.roomId) ||
      typeof candidate.memberId !== "string" ||
      !/^[a-f0-9]{16,64}$/.test(candidate.memberId) ||
      typeof candidate.secret !== "string" ||
      !/^[a-f0-9]{64}$/.test(candidate.secret) ||
      (candidate.leftAt !== undefined && typeof candidate.leftAt !== "number")
    ) {
      return null;
    }
    const room: SavedRoom = {
      roomId: candidate.roomId,
      memberId: candidate.memberId,
      secret: candidate.secret,
    };
    if (candidate.leftAt !== undefined) {
      room.leftAt = candidate.leftAt;
    }
    return room;
  } catch {
    return null;
  }
}

/** Save room credentials to localStorage, or remove them when passed null. */
export function saveRoom(room: SavedRoom | null): void {
  if (typeof localStorage === "undefined") {
    return;
  }
  try {
    if (room === null) {
      localStorage.removeItem(ROOM_KEY);
    } else {
      localStorage.setItem(ROOM_KEY, JSON.stringify(room));
    }
  } catch {
    // Storage may be unavailable or full.
  }
}
