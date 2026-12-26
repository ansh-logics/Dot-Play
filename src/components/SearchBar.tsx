import { memo, useState } from "react";
import { Clock, Search, X } from "lucide-react";
import { AnimatePresence } from "motion/react";
import { APPEAR } from "../lib/motion";
import { Appear } from "./ui/Appear";

/** The most recent searches the dropdown lists. */
const MAX_RECENTS = 8;
/** How many of YouTube Music's suggestions follow them while typing. */
const MAX_SUGGESTIONS = 6;

interface SearchBarProps {
  ref: React.Ref<HTMLInputElement>;
  query: string;
  onQueryChange: (query: string) => void;
  onClear: () => void;
  onFocus: () => void;
  /** Enter keeps the query in recent searches. */
  onSubmit: (query: string) => void;
  /** Newest first. They drop down from the field while it has focus. */
  recentSearches: string[];
  onSelectRecent: (query: string) => void;
  onDeleteRecent: (query: string) => void;
  onClearRecent: () => void;
  /** YouTube Music's suggestions for what is typed so far. */
  suggestions: string[];
  /** Text was pasted into the field. Return true when it was handled (a link that was opened). */
  onPasteText: (text: string) => boolean;
}

/** The search field, with recent searches in a dropdown joined to it. */
export const SearchBar = memo(function SearchBar({
  ref,
  query,
  onQueryChange,
  onClear,
  onFocus,
  onSubmit,
  recentSearches,
  onSelectRecent,
  onDeleteRecent,
  onClearRecent,
  suggestions,
  onPasteText,
}: SearchBarProps) {
  const [isOpen, setIsOpen] = useState(false);
  const [active, setActive] = useState(-1);

  // Nothing typed: every recent search. While typing: the ones that contain it.
  const typed = query.trim().toLowerCase();
  const matches = (
    typed
      ? recentSearches.filter((s) => s.toLowerCase().includes(typed) && s.toLowerCase() !== typed)
      : recentSearches
  ).slice(0, MAX_RECENTS);
  // Suggestions only while typing, after the recent searches and never repeating one.
  const recentKeys = new Set(matches.map((s) => s.toLowerCase()));
  const suggested = typed
    ? suggestions
        .filter((s) => s.toLowerCase() !== typed && !recentKeys.has(s.toLowerCase()))
        .slice(0, MAX_SUGGESTIONS)
    : [];
  // One list for the arrow keys: recent searches first, then suggestions.
  const rows = [...matches, ...suggested];
  const showPanel = isOpen && rows.length > 0;
  const activeIndex = showPanel && active < rows.length ? active : -1;

  const pick = (recent: string) => {
    onSelectRecent(recent);
    setIsOpen(false);
    setActive(-1);
  };

  return (
    <header className="app-top-bar">
      <div
        className={"top-search-wrap" + (showPanel ? " is-open" : "")}
        onBlur={(e) => {
          if (!e.currentTarget.contains(e.relatedTarget)) {
            setIsOpen(false);
            setActive(-1);
          }
        }}
      >
        <Search size={16} strokeWidth={2.2} className="top-search-svg" />
        <input
          ref={ref}
          type="text"
          className="top-search-input"
          value={query}
          role="combobox"
          aria-expanded={showPanel}
          aria-controls="top-search-recents"
          aria-autocomplete="list"
          aria-activedescendant={activeIndex >= 0 ? `top-search-recent-${activeIndex}` : undefined}
          onChange={(e) => {
            onQueryChange(e.target.value);
            setIsOpen(true);
            setActive(-1);
          }}
          onFocus={() => {
            setIsOpen(true);
            onFocus();
          }}
          onMouseDown={() => setIsOpen(true)}
          onKeyDown={(e) => {
            if (e.key === "ArrowDown" && rows.length > 0) {
              e.preventDefault();
              setIsOpen(true);
              setActive(activeIndex + 1 >= rows.length ? 0 : activeIndex + 1);
            } else if (e.key === "ArrowUp" && showPanel) {
              e.preventDefault();
              setActive(activeIndex <= 0 ? rows.length - 1 : activeIndex - 1);
            } else if (e.key === "Enter") {
              if (activeIndex >= 0) {
                e.preventDefault();
                pick(rows[activeIndex]);
              } else {
                onSubmit(query);
                setIsOpen(false);
              }
            }
          }}
          onPaste={(e) => {
            // A pasted link opens what it points at; the field keeps what was typed.
            if (onPasteText(e.clipboardData.getData("text"))) {
              e.preventDefault();
              setIsOpen(false);
            }
          }}
          placeholder="Search songs, albums, artists or paste a link"
          autoComplete="off"
          spellCheck="false"
        />
        {query && (
          <button type="button" className="search-clear-btn" onClick={onClear} aria-label="Clear search">
            <X size={14} strokeWidth={2.2} />
          </button>
        )}

        <AnimatePresence>
          {showPanel && (
            <Appear
              motion={APPEAR.dropDown}
              className="top-search-panel"
              // Clicks here must not take focus from the field: losing it closes the panel.
              onMouseDown={(e) => e.preventDefault()}
            >
              {matches.length > 0 && (
                <div className="top-search-panel-head">
                  <span>Recent searches</span>
                  <button type="button" className="top-search-clear-all" tabIndex={-1} onClick={onClearRecent}>
                    Clear all
                  </button>
                </div>
              )}
              <ul id="top-search-recents" className="top-search-list" role="listbox" aria-label="Recent searches and suggestions">
                {matches.map((recent, i) => (
                  <li
                    key={recent}
                    id={`top-search-recent-${i}`}
                    role="option"
                    aria-selected={i === activeIndex}
                    className={"top-search-row" + (i === activeIndex ? " is-active" : "")}
                    onMouseEnter={() => setActive(i)}
                    onClick={() => pick(recent)}
                  >
                    <Clock size={14} className="top-search-row-icon" />
                    <span className="top-search-row-text">{recent}</span>
                    <button
                      type="button"
                      className="top-search-row-remove"
                      tabIndex={-1}
                      aria-label={`Remove ${recent} from recent searches`}
                      title="Remove"
                      onClick={(e) => {
                        e.stopPropagation();
                        onDeleteRecent(recent);
                      }}
                    >
                      <X size={13} strokeWidth={2.4} />
                    </button>
                  </li>
                ))}
                {suggested.map((suggestion, n) => {
                  const i = matches.length + n;
                  return (
                    <li
                      key={`suggestion-${suggestion}`}
                      id={`top-search-recent-${i}`}
                      role="option"
                      aria-selected={i === activeIndex}
                      className={"top-search-row" + (i === activeIndex ? " is-active" : "")}
                      onMouseEnter={() => setActive(i)}
                      onClick={() => pick(suggestion)}
                    >
                      <Search size={14} className="top-search-row-icon" />
                      <span className="top-search-row-text">{suggestion}</span>
                    </li>
                  );
                })}
              </ul>
            </Appear>
          )}
        </AnimatePresence>
      </div>
    </header>
  );
});
