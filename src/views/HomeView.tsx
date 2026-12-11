import { memo } from "react";
import { MoodTiles } from "../components/MoodTiles";
import { TopPicksCarousel } from "../components/TopPicksCarousel";
import { CardGrid } from "../components/TrackCard";
import { playableOnly } from "../lib/trackItems";
import { SectionHeader } from "../components/SectionHeader";
import type { MoodTile } from "../lib/moods";
import type { HomeSection, SearchResult } from "../lib/search";
import type { BrowseProps } from "./types";
import { CloudOff, RefreshCw } from "lucide-react";
import { homeProblem } from "../lib/homeStatus";

interface HomeViewProps extends BrowseProps {
  sections: HomeSection[];
  topPicksItems: SearchResult[];
  /** The shelf the carousel came from; it is left out of the list below. */
  topPicksShelfIndex: number;
  isLoadingMore: boolean;
  isPlaying: boolean;
  onPlay: (track: SearchResult) => void;
  onOpenPlaylist: (playlistId: string) => void;
  moodTiles: MoodTile[];
  onOpenMood: (tile: MoodTile) => void;
  /** The feed couldn't be loaded: offline, or YouTube Music didn't answer. */
  unavailable: boolean;
  isRetrying: boolean;
  onRetry: () => void;
}

/** Personalised home feed: Top Picks carousel, the mood tiles, then the recommendation shelves. */
export const HomeView = memo(function HomeView({
  sections,
  topPicksItems,
  topPicksShelfIndex,
  isLoadingMore,
  isPlaying,
  onPlay,
  onOpenPlaylist,
  moodTiles,
  onOpenMood,
  unavailable,
  isRetrying,
  onRetry,
  ...browse
}: HomeViewProps) {
  const hasTopPicks = topPicksItems.length > 0;
  const problem = unavailable && sections.length === 0 ? homeProblem(navigator.onLine) : null;
  return (
    <div className="home-shelves-container">
      {problem && (
        <div className="history-auth-prompt home-problem" role="status">
          <div className="history-auth-icon-wrap">
            <CloudOff size={28} strokeWidth={1.8} />
          </div>
          <h3 className="history-auth-title">{problem.title}</h3>
          <p className="history-auth-desc">{problem.detail}</p>
          <button type="button" className="history-signin-btn" disabled={isRetrying} onClick={onRetry}>
            <RefreshCw size={14} className={isRetrying ? "history-spin" : ""} />
            <span>{isRetrying ? "Trying…" : "Try again"}</span>
          </button>
        </div>
      )}
      {hasTopPicks && (
        <TopPicksCarousel
          items={topPicksItems}
          onPlay={onPlay}
          onOpenPlaylist={onOpenPlaylist}
          onContextMenu={(e, item) =>
            browse.onContextMenu(e, item, "top-picks", {
              contextList: playableOnly(topPicksItems),
            })
          }
          currentTrackId={browse.currentVideoId}
          isPlaying={isPlaying}
        />
      )}

      <MoodTiles tiles={moodTiles} onOpen={onOpenMood} />

      {sections.map((section, idx) =>
        hasTopPicks && idx === topPicksShelfIndex ? null : (
          <section key={idx} className="content-section">
            <SectionHeader title={section.title} />
            <CardGrid items={section.items} keyPrefix={`${idx}-`} {...browse} />
          </section>
        ),
      )}

      {isLoadingMore && (
        <div className="shelves-loading-indicator">
          <span className="loading-spinner" />
          <span>Loading more recommendations...</span>
        </div>
      )}
    </div>
  );
});
