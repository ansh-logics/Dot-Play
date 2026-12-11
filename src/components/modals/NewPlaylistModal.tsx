import { ListPlus } from "lucide-react";
import { Modal } from "./Modal";
import { NewPlaylistForm } from "./NewPlaylistForm";

interface NewPlaylistModalProps {
  onClose: () => void;
  onCreated: (playlistId: string, title: string) => void;
  /** Songs the playlist starts with: the queue, when it is being saved as a playlist. */
  videoIds?: string[];
}

/** Creates a playlist: an empty one from the Library page, or one holding the queue. */
export function NewPlaylistModal({ onClose, onCreated, videoIds }: NewPlaylistModalProps) {
  const count = videoIds?.length ?? 0;
  return (
    <Modal
      title={count > 0 ? `Save ${count} ${count === 1 ? "song" : "songs"} as a playlist` : "New Playlist"}
      icon={<ListPlus size={18} strokeWidth={2} className="modal-title-icon" />}
      onClose={onClose}
      className="new-playlist-modal"
    >
      <NewPlaylistForm
        videoIds={videoIds}
        submitLabel={count > 0 ? "Save" : "Create"}
        onCancel={onClose}
        onCreated={({ playlistId, title }) => onCreated(playlistId, title)}
      />
    </Modal>
  );
}
