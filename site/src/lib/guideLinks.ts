/**
 * The guide pages, as links. Kept apart from their text (guides.ts) so the homepage footer can
 * link to them without shipping every guide's copy in the homepage script.
 */
export const GUIDE_LINKS = [
  { slug: "youtube-music-desktop-app-mac", label: "YouTube Music for Mac" },
  { slug: "youtube-music-desktop-app-windows", label: "YouTube Music for Windows" },
  { slug: "youtube-music-synced-lyrics", label: "Synced lyrics" },
  { slug: "listen-to-youtube-music-together", label: "Listen Together" },
  { slug: "import-spotify-playlist-to-youtube-music", label: "Import playlists" },
  { slug: "youtube-music-phone-remote", label: "Phone Remote" },
] as const;
