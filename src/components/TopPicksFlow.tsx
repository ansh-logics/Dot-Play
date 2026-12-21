import { memo, useCallback, useMemo, useState, type MouseEvent as ReactMouseEvent } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { FlowFan, type FlowFanCard } from "./now-playing/FlowStage";
import { FLOW_SIDE, useWarmFlowArt } from "./now-playing/flowArt";
import type { SearchResult } from "../lib/search";

interface TopPicksFlowProps {
  items: SearchResult[];
  onPlay: (item: SearchResult) => void;
  onOpenPlaylist?: (playlistId: string) => void;
  onContextMenu?: (e: ReactMouseEvent, item: SearchResult) => void;
  currentTrackId?: string;
  isPlaying?: boolean;
}

const mod = (n: number, m: number) => ((n % m) + m) % m;

/**
 * Top Picks on Home as the Flow fan. The picks form a ring: going past the last one comes
 * back to the first. Each card is keyed by its place on an endless row, so stepping never
 * makes a card fly across; it glides one place and new ones slide in from the edge.
 * Click the front card to play it (or open it, for a playlist); click a side card or use the
 * arrows to bring another to the front. Over the cards the mouse wheel or a trackpad swipe
 * (either direction) turns the row and the page stays put; press and drag sideways to pull
 * the cards along, and a flick carries on for a few.
 */
export const TopPicksFlow = memo(function TopPicksFlow({ items, onPlay, onOpenPlaylist, onContextMenu, currentTrackId, isPlaying = false }: TopPicksFlowProps) {
  // The front card's place on the endless row; the item is `front mod items.length`.
  const [front, setFront] = useState(0);
  const count = items.length;
  // No item may appear twice at once, so short lists show fewer cards per side.
  const side = Math.min(FLOW_SIDE + 1, Math.floor((count - 1) / 2));

  const cards = useMemo<FlowFanCard[]>(() => {
    if (count === 0) return [];
    const list: FlowFanCard[] = [];
    for (let d = -side; d <= side; d++) {
      const place = front + d;
      const item = items[mod(place, count)];
      const live = Boolean(currentTrackId) && (item.videoId === currentTrackId || item.playlistId === currentTrackId);
      list.push({ key: `p${place}`, track: item, position: d, live });
    }
    return list;
  }, [count, currentTrackId, front, items, side]);

  // The picks are few: have every picture ready so the ring never shows an empty card.
  useWarmFlowArt(items);

  const move = useCallback((dir: number) => setFront((f) => f + dir), []);
  const open = useCallback(
    (item: SearchResult) => {
      if (item.itemType === "playlist" && item.playlistId && onOpenPlaylist) onOpenPlaylist(item.playlistId);
      else onPlay(item);
    },
    [onOpenPlaylist, onPlay],
  );

  if (count === 0) return null;
  return (
    <section className="top-picks-flow" aria-label="Top Picks">
      <div className="carousel-header">
        <div className="carousel-header-title">
          <span className="carousel-heading-label">Top Picks</span>
        </div>
        <div className="carousel-nav-arrows">
          <button type="button" className="carousel-arrow-btn" onClick={() => move(-1)} aria-label="Previous pick">
            <ChevronLeft size={18} />
          </button>
          <button type="button" className="carousel-arrow-btn" onClick={() => move(1)} aria-label="Next pick">
            <ChevronRight size={18} />
          </button>
        </div>
      </div>
      <div className="top-picks-flow-stage">
        <FlowFan
          cards={cards}
          isPlaying={isPlaying}
          reduceMotion={false}
          label="Top Picks"
          // The front card plays; any other comes to the front first.
          onCardClick={(card) => (card.position === 0 ? open(card.track) : move(card.position))}
          onMove={move}
          onActivateFront={() => {
            const card = cards.find((c) => c.position === 0);
            if (card) open(card.track);
          }}
          onCardContextMenu={onContextMenu ? (e, card) => onContextMenu(e, card.track) : undefined}
          wheel="cards"
          draggable
        />
      </div>
    </section>
  );
});
