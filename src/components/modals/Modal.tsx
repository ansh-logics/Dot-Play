import { useRef } from "react";
import { X } from "lucide-react";
import { useDialogFocus } from "../../lib/a11y";
import { APPEAR, useAppear } from "../../lib/motion";

interface ModalProps {
  title: string;
  icon: React.ReactNode;
  onClose: () => void;
  children: React.ReactNode;
  /** Extra class on the card, for dialogs that need their own width or layout. */
  className?: string;
}

/** Nothing-style dialog shell; clicking the backdrop closes it. Focus stays inside while open. */
export function Modal({ title, icon, onClose, children, className = "" }: ModalProps) {
  const cardRef = useRef<HTMLDivElement>(null);
  const dimRef = useRef<HTMLDivElement>(null);
  const leaving = useAppear(cardRef, APPEAR.dialog, dimRef);
  useDialogFocus(cardRef, !leaving);
  return (
    <div className="nothing-modal-backdrop" data-leaving={leaving || undefined} onClick={onClose}>
      <div ref={dimRef} className="nothing-modal-dim" aria-hidden="true" />
      <div
        ref={cardRef}
        className={`nothing-modal-card ${className}`}
        role="dialog"
        tabIndex={-1}
        aria-modal="true"
        aria-label={title}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="nothing-modal-header">
          <div className="nothing-modal-title-row">
            {icon}
            <h3 className="nothing-modal-title">{title}</h3>
          </div>
          <button type="button" className="nothing-modal-close-btn" onClick={onClose} aria-label="Close" data-dialog-close>
            <X size={18} />
          </button>
        </div>
        <div className="nothing-modal-body">{children}</div>
      </div>
    </div>
  );
}
