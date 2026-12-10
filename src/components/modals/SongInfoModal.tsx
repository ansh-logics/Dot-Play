import { useEffect, useState } from "react";
import { Info } from "lucide-react";
import { Modal } from "./Modal";
import { ArtworkImage } from "../ArtworkImage";
import { getSongCredits, type CreditSection, type SearchResult } from "../../lib/search";
import { shareUrl } from "../../lib/shareLink";

interface SongInfoModalProps {
  track: SearchResult;
  onClose: () => void;
  /** Copies the song's YouTube Music link. */
  onCopyLink: (track: SearchResult) => void;
}

/** The credits lookup for one song: still loading, failed, or the sections it found. */
type Credits = { videoId: string; sections: CreditSection[] | "failed" };

/** "Song Info": what the app knows about a song, and the credits YouTube Music lists for it. */
export function SongInfoModal({ track, onClose, onCopyLink }: SongInfoModalProps) {
  const [credits, setCredits] = useState<Credits | null>(null);

  useEffect(() => {
    let cancelled = false;
    getSongCredits(track.videoId)
      .then((sections) => {
        if (!cancelled) setCredits({ videoId: track.videoId, sections });
      })
      .catch(() => {
        if (!cancelled) setCredits({ videoId: track.videoId, sections: "failed" });
      });
    return () => {
      cancelled = true;
    };
  }, [track.videoId]);

  // An answer for another song (the sheet was reused) counts as still loading.
  const sections = credits?.videoId === track.videoId ? credits.sections : null;
  const artists = track.artists?.length ? track.artists.map((artist) => artist.name).join(", ") : track.artist;
  const link = shareUrl(track);

  return (
    <Modal title="Song Info" icon={<Info size={18} strokeWidth={2} className="modal-title-icon" />} onClose={onClose} className="song-info-modal">
      <div className="song-info-head">
        <ArtworkImage
          src={track.thumbnailUrl}
          videoId={track.videoId}
          alt=""
          className="song-info-art"
          variant="thumbnail"
        />
        <div className="song-info-names">
          <span className="song-info-title">{track.title}</span>
          <span className="song-info-artist">{artists}</span>
        </div>
      </div>

      {sections === null && <p className="song-info-note">Loading credits…</p>}
      {sections === "failed" && (
        <p className="song-info-note">Couldn't load the credits. Check your connection and open this again.</p>
      )}
      {Array.isArray(sections) && sections.length === 0 && (
        <p className="song-info-note">YouTube Music lists no credits for this one.</p>
      )}
      <dl className="song-info-list">
        {Array.isArray(sections) &&
          sections.map((section) => (
            <div key={section.title} className="song-info-row">
              <dt>{section.title}</dt>
              <dd>
                {section.names.map((name) => (
                  <span key={name}>{name}</span>
                ))}
              </dd>
            </div>
          ))}
        {link && (
          <div className="song-info-row">
            <dt>Link</dt>
            <dd>
              <span className="song-info-link">{link}</span>
            </dd>
          </div>
        )}
      </dl>

      {link && (
        <div className="song-info-actions">
          <button type="button" className="settings-action-btn" onClick={() => onCopyLink(track)}>
            Copy Link
          </button>
        </div>
      )}
    </Modal>
  );
}
