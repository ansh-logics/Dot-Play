import { activateOnKey } from "../lib/a11y";
import { memo } from "react";
import { Clapperboard, Disc3, ListMusic, Music, Play, SearchX, UserRound, X } from "lucide-react";
import { ArtworkImage } from "../components/ArtworkImage";
import { ArtistLinks } from "../components/ArtistLinks";
import { CardGrid } from "../components/TrackCard";
import { playableOnly } from "../lib/trackItems";
import { SkeletonGrid } from "../components/SkeletonGrid";
import { cleanDisplayTitle } from "../lib/displayText";
import {
  countSearchResults,
  resultsOfKind,
  type SearchKind,
  type SearchResult,
  type SearchResults,
} from "../lib/search";
import type { SearchFilter } from "../lib/useSearch";
import type { BrowseProps } from "./types";

interface SearchResultsViewProps extends BrowseProps {
  query: string;
  isSearching: boolean;
  /** What the current filter loaded: every group under "All", one group under the others. */
  results: SearchResults;
  filter: SearchFilter;
  onFilterChange: (filter: SearchFilter) => void;
  onClear: () => void;
  /** A one-kind list has another page. */
  canLoadMore: boolean;
  isLoadingMore: boolean;
  onLoadMore: () => void;
}

const FILTERS: Array<{ value: SearchFilter; label: string; icon?: typeof Music }> = [
  { value: "all", label: "All" },
  { value: "song", label: "Songs", icon: Music },
  { value: "artist", label: "Artists", icon: UserRound },
  { value: "album", label: "Albums", icon: Disc3 },
  { value: "playlist", label: "Playlists", icon: ListMusic },
  { value: "video", label: "Videos", icon: Clapperboard },
];

/** The groups under "All", in page order, and how many cards each shows there. */
const SECTIONS: Array<{ kind: SearchKind; title: string; limit: number }> = [
  { kind: "song", title: "Songs", limit: 8 },
  { kind: "artist", title: "Artists", limit: 6 },
  { kind: "album", title: "Albums", limit: 6 },
  { kind: "playlist", title: "Playlists", limit: 6 },
  { kind: "video", title: "Videos", limit: 6 },
];

const sameItem = (a: SearchResult, b: SearchResult) =>
  a.videoId ? a.videoId === b.videoId : Boolean(a.playlistId) && a.playlistId === b.playlistId;

const typeLabel = (item: SearchResult) =>
  item.itemType === "artist"
    ? "Artist"
    : item.itemType === "album"
      ? "Album"
      : item.itemType === "playlist"
        ? "Playlist"
        : "Song";

export const SearchResultsView = memo(function SearchResultsView({
  query,
  isSearching,
  results,
  filter,
  onFilterChange,
  onClear,
  canLoadMore,
  isLoadingMore,
  onLoadMore,
  ...browse
}: SearchResultsViewProps) {
  const showAll = filter === "all";
  const filteredItems = showAll ? [] : resultsOfKind(results, filter);
  const topMatch = showAll ? (results.top ?? results.songs[0]) : undefined;
  const resultCount = showAll ? countSearchResults(results) : filteredItems.length;
  const hasResults = resultCount > 0 || Boolean(topMatch);

  return (
    <div className="search-view-container" aria-label="Search results">
      <div className="search-header-panel">
        <div className="search-header-meta">
          <span className="dot-red-accent" />
          <h2 className="search-header-title">
            {isSearching ? "Searching..." : `Results for "${query}"`}
          </h2>
          {!isSearching && resultCount > 0 && (
            <span className="search-count-badge">
              {resultCount} {resultCount === 1 ? "item" : "items"}
            </span>
          )}
        </div>

        <div className="search-header-actions">
          <div className="search-filter-pills">
            {FILTERS.map(({ value, label, icon: Icon }) => (
              <button
                key={value}
                type="button"
                className={`search-filter-pill ${filter === value ? "active" : ""}`}
                onClick={() => onFilterChange(value)}
              >
                {Icon ? (
                  <>
                    <Icon size={11} />
                    <span>{label}</span>
                  </>
                ) : (
                  label
                )}
              </button>
            ))}
          </div>

          <button
            type="button"
            className="search-clear-action-btn"
            onClick={onClear}
            title="Clear search query"
          >
            <X size={13} strokeWidth={2.2} />
            <span>Clear</span>
          </button>
        </div>
      </div>

      {isSearching ? (
        <SkeletonGrid count={8} />
      ) : !hasResults ? (
        <div className="search-empty-state">
          <div className="search-empty-icon-wrap">
            <SearchX size={34} strokeWidth={1.5} />
          </div>
          <h3 className="search-empty-title">No matches found</h3>
          <p className="search-empty-desc">
            We couldn&apos;t find any results for &ldquo;{query}&rdquo;. Try checking your spelling or
            searching for something else.
          </p>
          <button type="button" className="search-empty-clear-btn" onClick={onClear}>
            Clear Search
          </button>
        </div>
      ) : (
        <div className="search-results-content">
          {topMatch && (
            <div className="search-top-spotlight">
              <span className="search-subheading-label">Top Match</span>
              <div
                className={`top-match-card ${topMatch.itemType === "artist" ? "artist" : ""}`}
                onClick={() => browse.onCardClick(topMatch)}
                onContextMenu={(e) =>
                  browse.onContextMenu(e, topMatch, "card", { contextList: playableOnly(results.songs) })
                }
                onKeyDown={activateOnKey(() => browse.onCardClick(topMatch))}
                role="button"
                tabIndex={0}
                aria-label={`${topMatch.title}${topMatch.artist ? ` by ${topMatch.artist}` : ""}`}
              >
                <div className="top-match-cover-wrap">
                  <ArtworkImage
                    src={topMatch.thumbnailUrl}
                    videoId={topMatch.videoId}
                    alt={topMatch.title}
                    className="top-match-cover"
                    priority
                  />
                  {topMatch.videoId && (
                    <button
                      type="button"
                      className="top-match-play-btn"
                      onClick={(e) => {
                        e.stopPropagation();
                        browse.onCardClick(topMatch, playableOnly(results.songs));
                      }}
                      aria-label="Play Top Match"
                    >
                      <Play size={20} fill="currentColor" strokeWidth={0} style={{ marginLeft: 2 }} />
                    </button>
                  )}
                </div>

                <div className="top-match-meta">
                  <span className={`card-type-pill ${topMatch.itemType || "song"}`}>{typeLabel(topMatch)}</span>
                  <h3 className="top-match-title" title={topMatch.title}>
                    {cleanDisplayTitle(topMatch.title)}
                  </h3>
                  <p className="top-match-artist">
                    <ArtistLinks artist={topMatch.artist} artists={topMatch.artists} />
                  </p>
                </div>
              </div>
            </div>
          )}

          {showAll ? (
            SECTIONS.map(({ kind, title, limit }) => {
              const group = resultsOfKind(results, kind);
              // The top match is already shown above; don't repeat it as the first card.
              const items = topMatch ? group.filter((item) => !sameItem(item, topMatch)) : group;
              if (items.length === 0) return null;
              return (
                <section className="search-grid-section" key={kind} aria-label={title}>
                  <div className="search-section-head">
                    <span className="search-subheading-label">{title}</span>
                    <button type="button" className="search-show-all-btn" onClick={() => onFilterChange(kind)}>
                      Show all
                    </button>
                  </div>
                  <CardGrid
                    items={items.slice(0, limit)}
                    className="search-cards-grid"
                    keyPrefix={`${kind}-`}
                    contextSource={group}
                    {...browse}
                  />
                </section>
              );
            })
          ) : (
            <div className="search-grid-section">
              <CardGrid items={filteredItems} className="search-cards-grid" {...browse} />
              {canLoadMore && (
                <button type="button" className="search-load-more-btn" onClick={onLoadMore} disabled={isLoadingMore}>
                  {isLoadingMore ? "Loading…" : "Load more"}
                </button>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
});
