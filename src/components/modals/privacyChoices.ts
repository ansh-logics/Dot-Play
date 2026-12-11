import { Globe, Link2, Lock } from "lucide-react";
import type { PlaylistPrivacy } from "../../lib/playlists";

/** YouTube Music's limit on playlist names. */
export const MAX_PLAYLIST_TITLE = 150;

/** Who can see a playlist, as the playlist dialogs offer it. */
export const PRIVACY_CHOICES: Array<{ value: PlaylistPrivacy; label: string; icon: typeof Lock; hint: string }> = [
  { value: "PRIVATE", label: "Private", icon: Lock, hint: "Only you can see it" },
  { value: "UNLISTED", label: "Unlisted", icon: Link2, hint: "Anyone with the link" },
  { value: "PUBLIC", label: "Public", icon: Globe, hint: "Anyone can find it" },
];
