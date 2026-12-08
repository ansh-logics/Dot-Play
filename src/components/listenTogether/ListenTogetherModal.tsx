import { useState } from "react";
import { Users } from "lucide-react";
import { loadName } from "../../lib/listenTogether/identity";
import type { Role } from "../../lib/listenTogether/protocol";
import type { ListenTogether } from "../../lib/listenTogether/useListenTogether";
import { Modal } from "../modals/Modal";
import "./listenTogether.css";

const ERROR_TEXT: Record<string, string> = {
  locked: "This room is locked.",
  full: "This room is full (15 people).",
  kicked: "You were removed from this room.",
  noRoom: "This room has ended.",
  badSecret: "Couldn't rejoin that room.",
  badName: "Names are 1–32 characters.",
};

const FALLBACK_ERROR = "Couldn't connect to the room.";

const ROLE_ORDER: Record<Role, number> = {
  host: 0,
  controller: 1,
  listener: 2,
};

/** The Listen Together panel: start or join a room, and inside one, the invite, members and controls. */
export function ListenTogetherModal({ room, onClose }: { room: ListenTogether; onClose: () => void }) {
  const [name, setName] = useState(() => loadName() ?? "");
  const [invite, setInvite] = useState("");
  const [localError, setLocalError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [suggestLock, setSuggestLock] = useState(false);

  const copyLink = () => {
    if (!room.inviteLink) {
      return;
    }
    void navigator.clipboard.writeText(room.inviteLink).then(() => {
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    });
  };

  const renderDisconnected = () => {
    if (room.status === "connecting" || room.status === "reconnecting") {
      return (
        <div className="settings-section">
          <p className="settings-desc">Connecting…</p>
          <button type="button" className="settings-action-btn" onClick={room.leave}>
            Cancel
          </button>
        </div>
      );
    }

    const trimmedName = name.trim();
    const trimmedInvite = invite.trim();

    return (
      <>
        {room.error && <p className="lt-error">{ERROR_TEXT[room.error] ?? FALLBACK_ERROR}</p>}
        {localError && <p className="lt-error">{localError}</p>}

        <div className="settings-section">
          <span className="settings-section-title">YOUR NAME</span>
          <input
            className="new-playlist-input"
            maxLength={32}
            placeholder="How others see you"
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
        </div>

        <div className="settings-section">
          <span className="settings-section-title">START A ROOM</span>
          <p className="settings-desc">
            Up to 15 people hear the same song at the same moment, each in their own dot(.)music. You control playback and can let others control it too.
          </p>
          <button
            type="button"
            className="settings-action-btn"
            disabled={!trimmedName}
            onClick={() => room.start(trimmedName)}
          >
            Start a room
          </button>
        </div>

        <div className="settings-section">
          <span className="settings-section-title">JOIN A ROOM</span>
          <div className="lt-field">
            <input
              className="new-playlist-input"
              placeholder="Paste an invite link"
              value={invite}
              onChange={(e) => setInvite(e.target.value)}
            />
            <button
              type="button"
              className="settings-action-btn"
              disabled={!trimmedInvite || !trimmedName}
              onClick={() => {
                setLocalError(null);
                if (!room.join(invite, trimmedName)) {
                  setLocalError("That isn't a Listen Together link.");
                }
              }}
            >
              Join
            </button>
          </div>
        </div>
      </>
    );
  };

  const renderInRoom = () => {
    if (!room.state) {
      return null;
    }
    const s = room.state;
    const isHost = room.role === "host";
    const members = Object.values(s.members).sort(
      (a, b) => ROLE_ORDER[a.role] - ROLE_ORDER[b.role] || a.joinedAt - b.joinedAt,
    );
    const count = members.length;
    const statusText =
      room.status === "live"
        ? "Live · in sync"
        : room.status === "syncing"
          ? "Syncing clocks…"
          : room.status === "reconnecting"
            ? "Reconnecting…"
            : "Connecting…";

    return (
      <>
        <div className="settings-section">
          <span className="settings-section-title">ROOM</span>
          <p className="settings-desc">{statusText}</p>
          <div className="lt-field">
            <input
              className="new-playlist-input"
              readOnly
              value={room.inviteLink ?? ""}
              onFocus={(e) => e.currentTarget.select()}
              aria-label="Invite link"
            />
            <button type="button" className="settings-action-btn" onClick={copyLink}>
              {copied ? "Copied" : "Copy Link"}
            </button>
          </div>

          {isHost && (
            <div className="settings-row">
              <div className="settings-row-text">
                <span className="settings-label">Lock the room</span>
                <span className="settings-desc">Nobody new can join. People already here stay.</span>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={s.locked}
                className={`settings-switch ${s.locked ? "on" : ""}`}
                onClick={() => {
                  room.send({ t: s.locked ? "unlock" : "lock" });
                  setSuggestLock(false);
                }}
              >
                <span className="settings-switch-knob" />
              </button>
            </div>
          )}

          {isHost && suggestLock && !s.locked && (
            <div className="settings-row">
              <div className="settings-row-text">
                <span className="settings-label">Lock the room so they can&apos;t rejoin?</span>
              </div>
              <button
                type="button"
                className="settings-action-btn"
                onClick={() => {
                  room.send({ t: "lock" });
                  setSuggestLock(false);
                }}
              >
                Lock
              </button>
            </div>
          )}

          {!isHost && (
            <p className="settings-desc">
              {room.role === "listener"
                ? "The host controls playback."
                : "The host lets you control playback."}
            </p>
          )}
        </div>

        <div className="settings-section">
          <span className="settings-section-title">{`PEOPLE · ${count} OF 15`}</span>
          <ul className="lt-members">
            {members.map((m) => (
              <li key={m.id} className={`settings-row${m.online ? "" : " lt-away"}`}>
                <div className="lt-member-name">
                  <span className="settings-label">
                    {m.name}
                    {m.id === room.me ? " (you)" : ""}
                  </span>
                  {m.role === "host" && <span className="lt-badge">Host</span>}
                  {m.role === "controller" && <span className="lt-badge">Can control</span>}
                  {!m.online && <span className="lt-badge">away</span>}
                </div>
                {isHost && m.id !== room.me && (
                  <div className="lt-member-actions">
                    {m.role === "listener" && (
                      <button
                        type="button"
                        className="settings-action-btn"
                        onClick={() => room.send({ t: "grant", memberId: m.id })}
                      >
                        Allow control
                      </button>
                    )}
                    {m.role === "controller" && (
                      <button
                        type="button"
                        className="settings-action-btn"
                        onClick={() => room.send({ t: "revoke", memberId: m.id })}
                      >
                        Revoke
                      </button>
                    )}
                    <button
                      type="button"
                      className="settings-action-btn"
                      onClick={() => {
                        room.send({ t: "kick", memberId: m.id });
                        setSuggestLock(true);
                      }}
                    >
                      Remove
                    </button>
                  </div>
                )}
              </li>
            ))}
          </ul>
        </div>

        <div className="settings-section">
          <button type="button" className="settings-action-btn" onClick={room.leave}>
            Leave room
          </button>
        </div>
      </>
    );
  };

  return (
    <Modal
      title="Listen Together"
      icon={<Users size={18} strokeWidth={2} className="modal-title-icon" />}
      onClose={onClose}
    >
      {room.state ? renderInRoom() : renderDisconnected()}
    </Modal>
  );
}
