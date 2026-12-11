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
          dot(.)music is a lightweight desktop client for YouTube Music built with Tauri and React,
          featuring an OLED-black aesthetic.
        </p>
        <div className="support-links">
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
