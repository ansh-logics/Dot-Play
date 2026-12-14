import type { MouseEvent } from "react";
import { invoke } from "@tauri-apps/api/core";
import { ArrowUpRight, Bug, Coffee, Heart, HelpCircle, MessageCircle, type LucideIcon } from "lucide-react";
import { Modal } from "./Modal";
import { shortcutGroups } from "../../lib/shortcuts";
import { useKeyOverrides } from "../../lib/keyBindings";
import { isTauriEnvironment } from "../../lib/search";

/** The app's window can't open new tabs: send the link to the browser (the backend only opens
 * these exact addresses). */
function openInBrowser(event: MouseEvent<HTMLAnchorElement>): void {
  if (!isTauriEnvironment()) return;
  event.preventDefault();
  void invoke("open_support_link", { url: event.currentTarget.getAttribute("href") }).catch(() => {});
}

type SupportLink = {
  href: string;
  title: string;
  detail: string;
  icon: LucideIcon;
  tone: "discord" | "sponsor" | "tip" | "bug";
};

const SUPPORT_LINKS: SupportLink[] = [
  {
    href: "https://discord.gg/G9HAeT9eV",
    title: "Join the Discord",
    detail: "Updates, beta builds and requests",
    icon: MessageCircle,
    tone: "discord",
  },
  {
    href: "https://github.com/sponsors/ansh-logics",
    title: "Sponsor",
    detail: "Monthly or one-time, on GitHub",
    icon: Heart,
    tone: "sponsor",
  },
  {
    href: "https://www.thankyouverymuch.co/anshbhatt",
    title: "Leave a tip",
    detail: "UPI or card, any amount",
    icon: Coffee,
    tone: "tip",
  },
  {
    href: "https://github.com/ansh-logics/Dot-Play/issues",
    title: "Report a bug",
    detail: "Opens an issue on GitHub",
    icon: Bug,
    tone: "bug",
  },
];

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
        <div className="support-card">
          <p className="support-desc">
            dot(.)music is free and made by one person. The Discord is where updates, beta builds and
            feature requests happen. If it's useful to you, sponsoring keeps it going.
          </p>
          <div className="support-grid">
            {SUPPORT_LINKS.map(({ href, title, detail, icon: Icon, tone }) => (
              <a
                key={href}
                href={href}
                target="_blank"
                rel="noreferrer"
                onClick={openInBrowser}
                className={`support-tile is-${tone}`}
              >
                <span className="support-tile-icon">
                  <Icon size={18} strokeWidth={2} />
                </span>
                <span className="support-tile-text">
                  <span className="support-tile-title">{title}</span>
                  <span className="support-tile-detail">{detail}</span>
                </span>
                <ArrowUpRight size={16} strokeWidth={2} className="support-tile-go" />
              </a>
            ))}
          </div>
          <a
            href="https://music.youtube.com"
            target="_blank"
            rel="noreferrer"
            onClick={openInBrowser}
            className="support-web-link"
          >
            Open YouTube Music on the web
            <ArrowUpRight size={14} strokeWidth={2} />
          </a>
        </div>
      </div>
    </Modal>
  );
}
