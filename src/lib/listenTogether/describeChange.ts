import type { PublicState, UpdateKind } from "./protocol";
import { currentEntry } from "./roomControls";

/** The activity line for the room's last change, e.g. "Riya skipped to Song X"; null when there's nothing worth saying. */
export function describeChange(
  change: { by: string | null; kind: UpdateKind },
  state: PublicState,
  me: string | null,
): string | null {
  const name =
    change.by !== null && change.by === me
      ? "You"
      : change.by !== null
        ? (state.members[change.by]?.name ?? "Someone")
        : "Someone";
  const title = currentEntry(state)?.title || "a song";

  switch (change.kind) {
    case "setTrack":
    case "playEntry":
    case "previous":
      return `${name} played ${title}`;
    case "next":
      return `${name} skipped to ${title}`;
    case "ended":
      return `Up next: ${title}`;
    case "play":
      return `${name} pressed play`;
    case "pause":
      return `${name} paused`;
    case "seek":
      return `${name} jumped to ${clockText(state.anchor?.position ?? 0)}`;
    case "queueAdd":
      return `${name} added to the queue`;
    case "queueRemove":
    case "queueMove":
    case "queueClear":
      return `${name} changed the queue`;
    case "joined":
      return `${name} joined`;
    case "left":
      return `${name} left`;
    case "away":
      return `${name} lost connection`;
    case "back":
      return `${name} is back`;
    case "hostChanged": {
      const host = Object.values(state.members).find((m) => m.role === "host");
      if (!host) {
        return null;
      }
      const hostName = host.id === me ? "You" : host.name;
      return `${hostName} is now the host`;
    }
    case "grant":
    case "revoke":
      return `${name} changed who can control`;
    case "kick":
      return `${name} removed someone`;
    case "lock":
      return `${name} locked the room`;
    case "unlock":
      return `${name} unlocked the room`;
    default:
      return null;
  }
}

/** m:ss for a position in seconds. */
export function clockText(seconds: number): string {
  const total = Number.isFinite(seconds) ? Math.max(0, Math.floor(seconds)) : 0;
  const mins = Math.floor(total / 60);
  const secs = total % 60;
  return `${mins}:${String(secs).padStart(2, "0")}`;
}
