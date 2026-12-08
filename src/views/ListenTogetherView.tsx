import { memo, useEffect, useRef, useState, type CSSProperties } from "react";
import { Check, Link2, Lock, LockOpen, LogOut, Play, Users, X } from "lucide-react";
import { ArtworkImage } from "../components/ArtworkImage";
import { activateOnKey } from "../lib/a11y";
import { cleanDisplayTitle } from "../lib/displayText";
import { describeChange } from "../lib/listenTogether/describeChange";
import { loadName } from "../lib/listenTogether/identity";
import type { Member, Role } from "../lib/listenTogether/protocol";
import { currentEntry, toSearchResult, upcomingEntries } from "../lib/listenTogether/roomControls";
import type { ListenTogether, RoomSeed } from "../lib/listenTogether/useListenTogether";
import type { SearchResult } from "../lib/search";
import { useArtworkPalette } from "../lib/useArtworkPalette";
import "../components/listenTogether/listenTogether.css";

const ERROR_TEXT: Record<string, string> = {
  locked: "This room is locked.",
  full: "This room is full (15 people).",
  kicked: "You were removed from this room.",
  noRoom: "This room has ended.",
  badSecret: "Couldn't rejoin that room.",
  badName: "Names are 1–32 characters.",
};

const FALLBACK_ERROR_TEXT = "Couldn't connect to the room.";

const ROLE_ORDER: Record<Role, number> = {
  host: 0,
  controller: 1,
  listener: 2,
};

function roleLabel(m: Member): string {
  if (!m.online) return "Away";
  switch (m.role) {
    case "host":
      return "Host";
    case "controller":
      return "Can control";
    case "listener":
      return "Listening";
  }
}

function initial(name: string): string {
  return [...name.trim()][0]?.toUpperCase() ?? "?";
}

interface ListenTogetherViewProps {
  room: ListenTogether;
  /** The song this app has on: shown before a room exists, and offered as the room's first song. */
  currentTrack: SearchResult | null;
  /** Asked when a room is created, for the song and position to start it with. */
  getSeed: () => RoomSeed | null;
  /** These go through the room: a listener's are refused with a message. */
  onSelectUpcoming: (track: SearchResult) => void;
  onRemoveUpcoming: (index: number) => void;
  onClearUpcoming: () => void;
}

/** The Listen Together page: the room's song and queue on the left, the people on the right. */
export const ListenTogetherView = memo(function ListenTogetherView(props: ListenTogetherViewProps) {
  const { room, currentTrack, getSeed, onSelectUpcoming, onRemoveUpcoming, onClearUpcoming } = props;
  const s = room.state;
  const entry = s ? currentEntry(s) : null;
  const art = entry
    ? { src: entry.thumb, videoId: entry.videoId }
    : currentTrack
      ? { src: currentTrack.thumbnailUrl, videoId: currentTrack.videoId }
      : null;
  const palette = useArtworkPalette(art?.src || undefined);
  const tint = palette
    ? ({
        "--hero-c1": palette.colors[0],
        "--hero-c2": palette.colors[1],
        "--hero-c3": palette.colors[2],
      } as CSSProperties)
    : undefined;

  const [name, setName] = useState(() => loadName() ?? "");
  const [invite, setInvite] = useState("");
  const [localError, setLocalError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [suggestLock, setSuggestLock] = useState(false);
  const copyTimerRef = useRef<number | null>(null);

  useEffect(() => {
    return () => {
      if (copyTimerRef.current !== null) {
        window.clearTimeout(copyTimerRef.current);
      }
    };
  }, []);

  const handleCopyInvite = () => {
    if (!room.inviteLink) return;
    void navigator.clipboard.writeText(room.inviteLink).then(() => {
      setCopied(true);
      if (copyTimerRef.current !== null) {
        window.clearTimeout(copyTimerRef.current);
      }
      copyTimerRef.current = window.setTimeout(() => {
        copyTimerRef.current = null;
        setCopied(false);
      }, 1500);
    });
  };

  const members = s ? Object.values(s.members) : [];
  const count = members.length;
  const statusText =
    room.status === "live"
      ? "Live · in sync"
      : room.status === "syncing"
        ? "Syncing clocks…"
        : room.status === "reconnecting"
          ? "Reconnecting…"
          : "Connecting…";

  const canControl = room.role === "host" || room.role === "controller";
  const upcoming = s ? upcomingEntries(s) : [];
  const sortedMembers = [...members].sort(
    (a, b) => ROLE_ORDER[a.role] - ROLE_ORDER[b.role] || a.joinedAt - b.joinedAt,
  );
  const activity = s && room.lastChange ? describeChange(room.lastChange, s, room.me) : null;

  return (
    <div className="lt-page" style={tint}>
      <header className="lt-hero">
        {art?.src && (
          <img className="lt-hero-blur" src={art.src} alt="" aria-hidden="true" referrerPolicy="no-referrer" />
        )}
        <div className="lt-hero-tint" aria-hidden="true" />
        <div className="lt-cover">
          {art ? (
            <ArtworkImage src={art.src} videoId={art.videoId} alt="" className="lt-cover-img" variant="card" />
          ) : (
            <Users size={44} strokeWidth={1.5} />
          )}
        </div>
        <div className="lt-hero-info">
          <span className="lt-kind">
            {s ? (
              <>
                <span className={room.status === "live" ? "lt-dot" : "lt-dot is-waiting"} />
                {`Listen Together · ${statusText}`}
              </>
            ) : (
              "Listen Together"
            )}
          </span>
          <h1 className="lt-title">
            {s ? (entry ? cleanDisplayTitle(entry.title) : "Nothing playing yet") : "Listen with friends"}
          </h1>
          <p className="lt-sub">
            {s
              ? [entry?.artist, `${count} ${count === 1 ? "person" : "people"} listening`].filter(Boolean).join(" · ")
              : "Up to 15 people hear the same song at the same moment, each in their own dot(.)music."}
          </p>
          {s && (
            <div className="lt-hero-actions">
              <button type="button" className="lt-primary-btn" onClick={handleCopyInvite}>
                {copied ? <Check size={15} /> : <Link2 size={15} />}
                {copied ? "Link copied" : "Copy invite link"}
              </button>
              {room.role === "host" && (
                <button
                  type="button"
                  className={"lt-ghost-btn" + (s.locked ? " is-on" : "")}
                  aria-pressed={s.locked}
                  title="While locked, nobody new can join. People already here stay."
                  onClick={() => {
                    room.send({ t: s.locked ? "unlock" : "lock" });
                    setSuggestLock(false);
                  }}
                >
                  {s.locked ? <Lock size={15} /> : <LockOpen size={15} />}
                  {s.locked ? "Room locked" : "Lock room"}
                </button>
              )}
              <button type="button" className="lt-ghost-btn" onClick={room.leave}>
                <LogOut size={15} />
                Leave room
              </button>
            </div>
          )}
        </div>
      </header>

      <div className="lt-body">
        {s ? (
          <>
            <div>
              <section className="lt-panel">
                <div className="lt-panel-head">
                  <span className="lt-panel-title">Now playing</span>
                </div>
                {entry ? (
                  <div className="lt-queue-row is-current">
                    <span className="lt-queue-num">
                      <Play size={12} fill="currentColor" strokeWidth={0} />
                    </span>
                    <ArtworkImage
                      src={entry.thumb}
                      videoId={entry.videoId}
                      alt=""
                      className="lt-queue-thumb"
                      variant="thumbnail"
                    />
                    <div className="lt-queue-text">
                      <span className="lt-queue-title">{cleanDisplayTitle(entry.title)}</span>
                      <span className="lt-queue-artist">
                        {room.unplayable ? "Not available for you. You'll rejoin on the next song." : entry.artist}
                      </span>
                    </div>
                    <span />
                  </div>
                ) : (
                  <p className="lt-empty">
                    {canControl
                      ? "Play any song in dot(.)music and everyone here will hear it."
                      : "Waiting for the host to pick a song."}
                  </p>
                )}

                <div className="lt-panel-head" style={{ marginTop: 14 }}>
                  <span className="lt-panel-title">{`Up next · ${upcoming.length}`}</span>
                  {canControl && upcoming.length > 0 && (
                    <button type="button" className="lt-text-btn" onClick={onClearUpcoming}>
                      Clear
                    </button>
                  )}
                </div>
                {upcoming.length === 0 ? (
                  <p className="lt-empty">
                    {canControl
                      ? "Nothing queued. Use Add to Queue or Play Next anywhere in the app."
                      : "Nothing queued yet."}
                  </p>
                ) : (
                  upcoming.map((e, i) => (
                    <div
                      key={e.entryId}
                      className={"lt-queue-row" + (canControl ? " is-clickable" : "")}
                      role={canControl ? "button" : undefined}
                      tabIndex={canControl ? 0 : undefined}
                      onClick={canControl ? () => onSelectUpcoming(toSearchResult(e)) : undefined}
                      onKeyDown={canControl ? activateOnKey(() => onSelectUpcoming(toSearchResult(e))) : undefined}
                      aria-label={canControl ? `Play ${e.title} by ${e.artist}` : undefined}
                    >
                      <span className="lt-queue-num">{i + 1}</span>
                      <ArtworkImage
                        src={e.thumb}
                        videoId={e.videoId}
                        alt=""
                        className="lt-queue-thumb"
                        variant="thumbnail"
                      />
                      <div className="lt-queue-text">
                        <span className="lt-queue-title">{cleanDisplayTitle(e.title)}</span>
                        <span className="lt-queue-artist">{e.artist}</span>
                      </div>
                      {canControl ? (
                        <button
                          type="button"
                          className="lt-icon-btn"
                          aria-label={`Remove ${e.title} from the queue`}
                          title="Remove"
                          onClick={(ev) => {
                            ev.stopPropagation();
                            onRemoveUpcoming(i);
                          }}
                        >
                          <X size={14} />
                        </button>
                      ) : (
                        <span />
                      )}
                    </div>
                  ))
                )}
              </section>
            </div>

            <aside>
              <section className="lt-panel lt-people">
                <div className="lt-panel-head">
                  <span className="lt-panel-title">{`People · ${count} of 15`}</span>
                </div>
                {sortedMembers.map((m) => (
                  <div key={m.id} className={"lt-person" + (m.online ? "" : " is-away")}>
                    <span className="lt-avatar">{initial(m.name)}</span>
                    <div className="lt-person-text">
                      <span className="lt-person-name">
                        {m.name}
                        {m.id === room.me ? " (you)" : ""}
                      </span>
                      <span className="lt-person-role">{roleLabel(m)}</span>
                    </div>
                    {room.role === "host" && m.id !== room.me && (
                      <div className="lt-person-actions">
                        {m.role === "listener" && (
                          <button
                            type="button"
                            className="lt-chip-btn"
                            onClick={() => room.send({ t: "grant", memberId: m.id })}
                          >
                            Allow control
                          </button>
                        )}
                        {m.role === "controller" && (
                          <button
                            type="button"
                            className="lt-chip-btn"
                            onClick={() => room.send({ t: "revoke", memberId: m.id })}
                          >
                            Revoke
                          </button>
                        )}
                        <button
                          type="button"
                          className="lt-chip-btn"
                          onClick={() => {
                            room.send({ t: "kick", memberId: m.id });
                            setSuggestLock(true);
                          }}
                        >
                          Remove
                        </button>
                      </div>
                    )}
                  </div>
                ))}

                {room.role === "host" && suggestLock && !s.locked && (
                  <div className="lt-note lt-note-row">
                    <span>Lock the room so they can't rejoin?</span>
                    <button
                      type="button"
                      className="lt-chip-btn"
                      onClick={() => {
                        room.send({ t: "lock" });
                        setSuggestLock(false);
                      }}
                    >
                      Lock
                    </button>
                  </div>
                )}

                {activity && <p className="lt-note">{activity}</p>}

                <p className="lt-note">
                  {room.role === "host"
                    ? "You control playback. Allow others to control it from this list."
                    : room.role === "controller"
                      ? "The host lets you control playback."
                      : "The host controls playback."}
                </p>
              </section>
            </aside>
          </>
        ) : (
          <>
            <div>
              <section className="lt-panel">
                {room.status === "connecting" || room.status === "reconnecting" ? (
                  <>
                    <p className="lt-empty">Connecting…</p>
                    <button type="button" className="lt-ghost-btn" onClick={room.leave}>
                      Cancel
                    </button>
                  </>
                ) : (
                  <div className="lt-form">
                    {room.error && <p className="lt-error">{ERROR_TEXT[room.error] ?? FALLBACK_ERROR_TEXT}</p>}
                    {localError && <p className="lt-error">{localError}</p>}

                    <div className="lt-form-block">
                      <label className="lt-form-label" htmlFor="lt-name">
                        Your name
                      </label>
                      <input
                        id="lt-name"
                        className="new-playlist-input"
                        maxLength={32}
                        placeholder="How others see you"
                        value={name}
                        onChange={(e) => setName(e.target.value)}
                      />
                    </div>

                    <div className="lt-form-block">
                      <span className="lt-form-label">Start a room</span>
                      <p className="lt-form-hint">
                        {currentTrack
                          ? `Starts with “${cleanDisplayTitle(currentTrack.title)}”, right where it is now.`
                          : "Start it, then play any song."}
                      </p>
                      <div>
                        <button
                          type="button"
                          className="lt-primary-btn"
                          disabled={!name.trim()}
                          onClick={() => room.start(name.trim(), getSeed)}
                        >
                          <Users size={15} />
                          Start a room
                        </button>
                      </div>
                    </div>

                    <div className="lt-form-block">
                      <label className="lt-form-label" htmlFor="lt-invite">
                        Join a room
                      </label>
                      <div className="lt-field">
                        <input
                          id="lt-invite"
                          className="new-playlist-input"
                          placeholder="Paste an invite link"
                          value={invite}
                          onChange={(e) => {
                            setInvite(e.target.value);
                            setLocalError(null);
                          }}
                        />
                        <button
                          type="button"
                          className="lt-ghost-btn"
                          disabled={!invite.trim() || !name.trim()}
                          onClick={() => {
                            setLocalError(null);
                            if (!room.join(invite, name.trim())) {
                              setLocalError("That isn't a Listen Together link.");
                            }
                          }}
                        >
                          Join
                        </button>
                      </div>
                    </div>
                  </div>
                )}
              </section>
            </div>

            <aside>
              <section className="lt-panel">
                <span className="lt-panel-title">How it works</span>
                <ul className="lt-steps" style={{ marginTop: 10 }}>
                  <li>
                    <strong>Start a room</strong> and send the invite link.
                  </li>
                  <li>
                    <strong>Everyone hears the same moment</strong> of the same song, in their own app.
                  </li>
                  <li>
                    <strong>You control playback</strong>, and can let others control it too.
                  </li>
                </ul>
              </section>
            </aside>
          </>
        )}
      </div>
    </div>
  );
});
