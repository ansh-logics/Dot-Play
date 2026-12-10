import { useState, type FormEvent } from "react";
import { Pencil } from "lucide-react";
import { editPlaylist, type PlaylistChanges, type PlaylistPrivacy } from "../../lib/playlists";
import { Modal } from "./Modal";
import { MAX_PLAYLIST_TITLE, PRIVACY_CHOICES } from "./privacyChoices";

interface EditPlaylistModalProps {
  playlistId: string;
  title: string;
  description: string;
  /** Who can see it now; null when YouTube Music didn't say. */
  privacy: PlaylistPrivacy | null;
  onClose: () => void;
  /** Called with only what changed, after YouTube Music accepted it. */
  onSaved: (changes: PlaylistChanges) => void;
}

/** Name, description and privacy of one of the user's own playlists. */
export function EditPlaylistModal({ playlistId, title, description, privacy, onClose, onSaved }: EditPlaylistModalProps) {
  const [name, setName] = useState(title);
  const [about, setAbout] = useState(description);
  const [who, setWho] = useState<PlaylistPrivacy | null>(privacy);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const cleanName = name.trim();
  const changes: PlaylistChanges = {};
  if (cleanName && cleanName !== title) changes.title = cleanName;
  if (about.trim() !== description.trim()) changes.description = about.trim();
  if (who && who !== privacy) changes.privacy = who;
  const hasChanges = Object.keys(changes).length > 0;

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!cleanName || !hasChanges || busy) return;
    setBusy(true);
    setError(null);
    try {
      await editPlaylist(playlistId, changes);
      onSaved(changes);
    } catch (err) {
      setError(String(err));
      setBusy(false);
    }
  };

  const hint = PRIVACY_CHOICES.find((c) => c.value === who)?.hint ?? "";

  return (
    <Modal
      title="Edit Playlist"
      icon={<Pencil size={18} strokeWidth={2} className="modal-title-icon" />}
      onClose={onClose}
      className="new-playlist-modal"
    >
      <form className="new-playlist-form" onSubmit={(e) => void submit(e)}>
        <input
          autoFocus
          className="new-playlist-input"
          type="text"
          placeholder="Playlist name"
          aria-label="Playlist name"
          maxLength={MAX_PLAYLIST_TITLE}
          value={name}
          onChange={(e) => setName(e.target.value)}
          disabled={busy}
        />
        <textarea
          className="new-playlist-input new-playlist-description"
          placeholder="Description"
          aria-label="Description"
          rows={3}
          value={about}
          onChange={(e) => setAbout(e.target.value)}
          disabled={busy}
        />

        <div className="new-playlist-privacy" role="radiogroup" aria-label="Who can see it">
          {PRIVACY_CHOICES.map(({ value, label, icon: Icon }) => (
            <button
              key={value}
              type="button"
              role="radio"
              aria-checked={who === value}
              className={`new-playlist-privacy-option ${who === value ? "is-on" : ""}`}
              onClick={() => setWho(value)}
              disabled={busy}
            >
              <Icon size={13} />
              <span>{label}</span>
            </button>
          ))}
        </div>
        <p className={`new-playlist-hint ${error ? "is-error" : ""}`} role={error ? "alert" : undefined}>
          {error ?? hint}
        </p>

        <div className="new-playlist-actions">
          <button type="button" className="new-playlist-btn" onClick={onClose} disabled={busy}>
            Cancel
          </button>
          <button type="submit" className="new-playlist-btn is-primary" disabled={!cleanName || !hasChanges || busy}>
            {busy ? "Saving…" : "Save"}
          </button>
        </div>
      </form>
    </Modal>
  );
}
