import { Users } from "lucide-react";
import { Modal } from "../modals/Modal";
import "./listenTogether.css";

/** Offered on launch when the app closed while in a room. */
export function RejoinPrompt({ onRejoin, onDismiss }: { onRejoin: () => void; onDismiss: () => void }) {
  return (
    <Modal
      title="Rejoin Listen Together?"
      icon={<Users size={18} strokeWidth={2} className="modal-title-icon" />}
      onClose={onDismiss}
    >
      <p className="settings-desc">You were in a room when dot(.)music closed.</p>
      <div className="lt-field">
        <button type="button" className="settings-action-btn" onClick={onRejoin}>
          Rejoin
        </button>
        <button type="button" className="settings-action-btn" onClick={onDismiss}>
          Not now
        </button>
      </div>
    </Modal>
  );
}
