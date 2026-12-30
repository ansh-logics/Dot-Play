import { memo } from "react";
import { BarChart3, Download, HardDrive, HelpCircle, History, Home, Library, Search, Settings, Users } from "lucide-react";
import { DOWNLOADS } from "../../lib/features";
import { isTauriEnvironment } from "../../lib/search";
import type { CardContextMenuHandler, NavTab } from "../../views/types";
import { ArtworkImage } from "../ArtworkImage";
import { pinAsCard, usePinnedPlaylists } from "../../lib/pinnedPlaylists";
import { coverOrFirstSong } from "../../lib/playlistCovers";

interface SidebarNavProps {
  activeNav: NavTab;
  hasSearchQuery: boolean;
  hasOpenPlaylist: boolean;
  isSupportOpen: boolean;
  isSettingsOpen: boolean;
  onNavigate: (tab: NavTab) => void;
  onOpenSupport: () => void;
  onOpenSettings: () => void;
  /** The id of the playlist or album page that is open, to mark its pin. */
  openPlaylistId?: string;
  /** Opens a pinned playlist or album. */
  onOpenPinned: (playlistId: string) => void;
  /** Right-click on a pin: the same menu as its card (Unpin from Sidebar is in it). */
  onPinnedContextMenu: CardContextMenuHandler;
}

/** The same list under either form of its id (a page's id can carry a "VL" prefix). */
const sameList = (a: string | undefined, b: string) => a !== undefined && a.replace(/^VL/, "") === b.replace(/^VL/, "");

interface NavItemProps {
  label: string;
  icon: typeof Home;
  active: boolean;
  onClick: () => void;
}

function NavItem({ label, icon: Icon, active, onClick }: NavItemProps) {
  return (
    <button type="button" className={`sidebar-nav-item ${active ? "active" : ""}`} onClick={onClick}>
      <Icon size={17} strokeWidth={2} className="nav-svg-icon" />
      <span className="nav-item-label">{label}</span>
    </button>
  );
}

export const SidebarNav = memo(function SidebarNav({
  activeNav,
  hasSearchQuery,
  hasOpenPlaylist,
  isSupportOpen,
  isSettingsOpen,
  onNavigate,
  onOpenSupport,
  onOpenSettings,
  openPlaylistId,
  onOpenPinned,
  onPinnedContextMenu,
}: SidebarNavProps) {
  const pins = usePinnedPlaylists();
  return (
    <nav className="sidebar-nav">
      <span className="nav-group-label">Discover</span>
      <NavItem
        label="Home"
        icon={Home}
        active={activeNav === "home" && !hasSearchQuery}
        onClick={() => onNavigate("home")}
      />
      <NavItem
        label="Search"
        icon={Search}
        active={activeNav === "search" || hasSearchQuery}
        onClick={() => onNavigate("search")}
      />

      <span className="nav-group-label">Collections</span>
      <NavItem
        label="Playlists"
        icon={Library}
        active={activeNav === "library" && !hasOpenPlaylist}
        onClick={() => onNavigate("library")}
      />
      <NavItem
        label="History"
        icon={History}
        active={activeNav === "history" && !hasOpenPlaylist}
        onClick={() => onNavigate("history")}
      />
      <NavItem
        label="Stats"
        icon={BarChart3}
        active={activeNav === "stats" && !hasSearchQuery && !hasOpenPlaylist}
        onClick={() => onNavigate("stats")}
      />
      {isTauriEnvironment() && (
        <NavItem
          label="On device"
          icon={HardDrive}
          active={activeNav === "device" && !hasSearchQuery && !hasOpenPlaylist}
          onClick={() => onNavigate("device")}
        />
      )}
      {DOWNLOADS && isTauriEnvironment() && (
        <NavItem
          label="Downloads"
          icon={Download}
          active={activeNav === "downloads" && !hasSearchQuery && !hasOpenPlaylist}
          onClick={() => onNavigate("downloads")}
        />
      )}
      <NavItem
        label="Listen Together"
        icon={Users}
        active={activeNav === "together" && !hasSearchQuery && !hasOpenPlaylist}
        onClick={() => onNavigate("together")}
      />

      {pins.length > 0 && <span className="nav-group-label">Pinned</span>}
      {pins.map((pin) => (
        <button
          key={pin.playlistId}
          type="button"
          className={`sidebar-nav-item sidebar-pin ${sameList(openPlaylistId, pin.playlistId) ? "active" : ""}`}
          title={pin.title}
          onClick={() => onOpenPinned(pin.playlistId)}
          onContextMenu={(e) => onPinnedContextMenu(e, pinAsCard(pin), "card")}
        >
          <ArtworkImage
            src={coverOrFirstSong(pin.playlistId, pin.thumbnailUrl)}
            alt=""
            className="sidebar-pin-art"
            variant="thumbnail"
          />
          <span className="nav-item-label">{pin.title}</span>
        </button>
      ))}

      <span className="nav-group-label">General</span>
      <NavItem label="Support" icon={HelpCircle} active={isSupportOpen} onClick={onOpenSupport} />
      <NavItem label="Settings" icon={Settings} active={isSettingsOpen} onClick={onOpenSettings} />
    </nav>
  );
});
