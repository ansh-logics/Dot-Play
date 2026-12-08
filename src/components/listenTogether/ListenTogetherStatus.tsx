import { memo } from "react";
import { Users } from "lucide-react";
import type { ListenTogether } from "../../lib/listenTogether/useListenTogether";
import { describeChange } from "../../lib/listenTogether/describeChange";
import "./listenTogether.css";

/** The sidebar pill while in a room: who's here and what just happened. Opens the panel. */
export const ListenTogetherStatus = memo(function ListenTogetherStatus({
  room,
  onOpen,
}: {
  room: ListenTogether;
  onOpen: () => void;
}) {
  if (!room.state) {
    return null;
  }

  const count = Object.keys(room.state.members).length;
  const line =
    (room.unplayable ? "Not available for you" : null) ??
    (room.status === "reconnecting" ? "Reconnecting…" : null) ??
    (room.lastChange ? describeChange(room.lastChange, room.state, room.me) : null) ??
    (room.role === "listener" ? "The host controls playback" : null);

  return (
    <button type="button" className="lt-status" onClick={onOpen}>
      <span className="lt-status-title">
        <span className={room.status === "live" ? "lt-dot" : "lt-dot is-waiting"} />
        <Users size={14} />
        Listening together · {count}
      </span>
      {line && <span className="lt-status-line">{line}</span>}
    </button>
  );
});
