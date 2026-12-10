import { useCallback, useEffect, useRef, useState } from "react";
import {
  clearRecentSearches,
  countSearchResults,
  EMPTY_SEARCH_RESULTS,
  getRecentSearches,
  removeRecentSearch,
  saveRecentSearch,
  searchAll,
  type SearchKind,
  type SearchResults,
} from "./search";
import { cacheTracks } from "./trackCache";

export type SearchFilter = "all" | SearchKind;

const SEARCH_DEBOUNCE_MS = 350;

/** What one request (a query under one filter) came back with. */
interface LoadedSearch {
  query: string;
  filter: SearchFilter;
  results: SearchResults;
}

/** Live, debounced search plus the recent-searches list. */
export function useSearch() {
  const [searchQuery, setSearchQuery] = useState("");
  const [searchFilter, setSearchFilter] = useState<SearchFilter>("all");
  // The current query's results, one entry per filter opened so far.
  const [loaded, setLoaded] = useState<LoadedSearch[]>([]);
  const [recentSearches, setRecentSearches] = useState<string[]>(getRecentSearches);

  // An empty query shows nothing; derived here rather than reset from an effect.
  const cleanQuery = searchQuery.trim();
  const hasQuery = cleanQuery.length > 0;
  const current = hasQuery
    ? loaded.find((entry) => entry.query === cleanQuery && entry.filter === searchFilter)
    : undefined;
  const isLoaded = current !== undefined;

  const queryRef = useRef(searchQuery);
  const handleQueryChange = useCallback((query: string) => {
    // The same query again starts no new request.
    if (query === queryRef.current) return;
    queryRef.current = query;
    setSearchQuery(query);
  }, []);

  // The query the last request was for: opening another filter on it needs no typing pause.
  const requestedQueryRef = useRef("");

  useEffect(() => {
    if (!cleanQuery || isLoaded) return;

    // A slower, older request must not overwrite the results of a newer query.
    let isStale = false;
    const delay = requestedQueryRef.current === cleanQuery ? 0 : SEARCH_DEBOUNCE_MS;
    const timer = setTimeout(async () => {
      requestedQueryRef.current = cleanQuery;
      let results = EMPTY_SEARCH_RESULTS;
      try {
        results = await searchAll(cleanQuery, searchFilter === "all" ? undefined : searchFilter);
      } catch {
        // A failed search shows as no results.
      }
      if (isStale) return;
      cacheTracks([...results.songs, ...results.videos]);
      if (results.top || countSearchResults(results) > 0) {
        setRecentSearches(saveRecentSearch(cleanQuery));
      }
      // Keep what this query already loaded under other filters; drop older queries.
      setLoaded((entries) => [
        ...entries.filter((entry) => entry.query === cleanQuery && entry.filter !== searchFilter),
        { query: cleanQuery, filter: searchFilter, results },
      ]);
    }, delay);

    return () => {
      isStale = true;
      clearTimeout(timer);
    };
  }, [cleanQuery, searchFilter, isLoaded]);

  const rememberSearch = useCallback((query: string) => {
    const clean = query.trim();
    if (clean) setRecentSearches(saveRecentSearch(clean));
  }, []);

  const selectRecentSearch = useCallback((query: string) => {
    handleQueryChange(query);
    setRecentSearches(saveRecentSearch(query));
  }, [handleQueryChange]);

  const deleteRecentSearch = useCallback((query: string) => {
    setRecentSearches(removeRecentSearch(query));
  }, []);

  const clearAllRecentSearches = useCallback(() => {
    clearRecentSearches();
    setRecentSearches([]);
  }, []);

  return {
    searchQuery,
    setSearchQuery: handleQueryChange,
    searchFilter,
    setSearchFilter,
    isSearching: hasQuery && !isLoaded,
    searchResults: current?.results ?? EMPTY_SEARCH_RESULTS,
    recentSearches,
    rememberSearch,
    selectRecentSearch,
    deleteRecentSearch,
    clearAllRecentSearches,
  };
}
