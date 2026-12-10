/** A detail page that can be reopened by id. */
export interface Page {
  kind: "artist" | "playlist";
  id: string;
}

/** The pages Back and Forward lead to, nearest last. */
export interface PageHistory {
  back: Page[];
  forward: Page[];
}

export const EMPTY_HISTORY: PageHistory = { back: [], forward: [] };

/** How many steps back are kept. */
const MAX_STEPS = 50;

/**
 * A page was opened by the listener. Opened from another page, that page becomes the
 * next step back; opened from a list (Home, Search, Library), there is nothing behind it.
 * Either way the forward steps are gone, as in a browser.
 */
export function visit(history: PageHistory, from: Page | null): PageHistory {
  return { back: from ? [...history.back, from].slice(-MAX_STEPS) : [], forward: [] };
}

/** Back: the page to reopen (null: back to the list), and `current` becomes a step forward. */
export function stepBack(history: PageHistory, current: Page | null): { history: PageHistory; target: Page | null } {
  return {
    target: history.back[history.back.length - 1] ?? null,
    history: {
      back: history.back.slice(0, -1),
      forward: current ? [...history.forward, current] : history.forward,
    },
  };
}

/** Forward: the page to reopen, or null (and nothing changes) when there is none. */
export function stepForward(history: PageHistory, current: Page | null): { history: PageHistory; target: Page | null } {
  const target = history.forward[history.forward.length - 1] ?? null;
  if (!target) return { history, target: null };
  return {
    target,
    history: {
      back: current ? [...history.back, current] : history.back,
      forward: history.forward.slice(0, -1),
    },
  };
}
