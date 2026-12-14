import { HelpCircle } from "lucide-react";
import { Modal } from "./Modal";
import { shortcutGroups } from "../../lib/shortcuts";
import { useKeyOverrides } from "../../lib/keyBindings";

export function SupportModal({ onClose }: { onClose: () => void }) {
  const keyOverrides = useKeyOverrides();
  return (
    <Modal
      title="Support & Shortcuts"
      icon={<HelpCircle size={18} strokeWidth={2} className="modal-title-icon" />}
      onClose={onClose}
    >
      {shortcutGroups(keyOverrides).map((group) => (
        <div key={group.title} className="settings-section">
          <span className="settings-section-title">{group.title}</span>
          <div className="shortcuts-grid">
            {group.items.map(({ keys, label }) => (
              <div key={label} className="shortcut-item">
                {keys.map((key, index) => (
                  <kbd key={`${index}-${key}`}>{key}</kbd>
                ))}
                <span>{label}</span>
              </div>
            ))}
          </div>
        </div>
      ))}

      <div className="settings-section">
        <span className="settings-section-title">HELP & COMMUNITY</span>
        <p className="support-desc">
          dot(.)music is a free, lightweight desktop client for YouTube Music. The Discord is where
          updates, beta builds and feature requests happen. If it's useful to you, sponsoring keeps it
          going.
        </p>
        <div className="support-links">
          <a href="https://discord.gg/G9HAeT9eV" target="_blank" rel="noreferrer" className="support-link-btn">
            Join the Discord
          </a>
          <a
            href="https://github.com/sponsors/ansh-logics"
            target="_blank"
            rel="noreferrer"
            className="support-link-btn"
          >
            Sponsor
          </a>
          <a
            href="https://www.thankyouverymuch.co/anshbhatt"
            target="_blank"
            rel="noreferrer"
            className="support-link-btn"
          >
            Tip (UPI or card)
          </a>
          <a
            href="https://github.com/ansh-logics/Dot-Play/issues"
            target="_blank"
            rel="noreferrer"
            className="support-link-btn"
          >
            Report a bug
          </a>
          <a
            href="https://music.youtube.com"
            target="_blank"
            rel="noreferrer"
            className="support-link-btn"
          >
            Open YouTube Music Web
          </a>
        </div>
      </div>
    </Modal>
  );
}
