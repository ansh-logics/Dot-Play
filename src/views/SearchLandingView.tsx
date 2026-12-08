import { memo } from "react";
import { Search } from "lucide-react";
import { CardGrid } from "../components/TrackCard";
import { SectionHeader } from "../components/SectionHeader";
import type { SearchResult } from "../lib/search";
import type { BrowseProps } from "./types";

interface SearchLandingViewProps extends BrowseProps {
  /** Latest history shelf; shown when signed in. */
  recentlyPlayed: SearchResult[] | null;
}

/** The Search tab before anything is typed. Recent searches drop down from the search field. */
export const SearchLandingView = memo(function SearchLandingView({
  recentlyPlayed,
  ...browse
}: SearchLandingViewProps) {
  return (
    <div className="search-landing-container" aria-label="Search landing">
      {recentlyPlayed ? (
        <section className="content-section">
          <SectionHeader title="Recently Played on YouTube Music" />
          <CardGrid
            items={recentlyPlayed.slice(0, 6)}
            contextSource={recentlyPlayed}
            {...browse}
          />
        </section>
      ) : (
        <div className="search-landing-card">
          <div className="recent-empty-hint">
            <Search size={16} strokeWidth={1.5} />
            <span>Search for songs, artists, or playlists above.</span>
          </div>
        </div>
      )}
    </div>
  );
});
