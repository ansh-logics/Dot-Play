/**
 * The command palette's list: pages, playback actions and the listener's playlists, found by
 * typing a few letters. What each command does is supplied by the app; this file only ranks.
 */

export interface PaletteCommand {
  id: string;
  title: string;
  /** The heading it sits under while nothing is typed. */
  group: string;
  /** Extra words it can be found by. */
  keywords?: string;
  /** Its keyboard shortcut, as keycaps. */
  keys?: string[];
  run: () => void;
}

const fold = (text: string) =>
  text
    .normalize("NFD")
    .replace(/[̀-ͯ]/g, "")
    .toLowerCase()
    .trim();

/** Whether every letter of `word` appears in `text`, in order. */
function hasInOrder(text: string, word: string): boolean {
  let at = 0;
  for (const letter of word) {
    at = text.indexOf(letter, at);
    if (at === -1) return false;
    at += 1;
  }
  return true;
}

/** How well one typed word fits a command: 0 means not at all. */
function wordScore(title: string, keywords: string, word: string): number {
  if (title.startsWith(word)) return 100;
  if (title.split(/[\s/&:,.()-]+/).some((part) => part.startsWith(word))) return 70;
  if (title.includes(word)) return 50;
  if (keywords.includes(word)) return 30;
  // Skipped letters ("npl" for "Now Playing") only count for words long enough to mean it.
  if (word.length >= 3 && hasInOrder(title, word)) return 10;
  return 0;
}

/** How well a command fits what was typed: every word has to fit; 0 means it doesn't. */
export function commandScore(command: Pick<PaletteCommand, "title" | "keywords">, query: string): number {
  const words = fold(query).split(/\s+/).filter(Boolean);
  if (words.length === 0) return 1;
  const title = fold(command.title);
  const keywords = fold(command.keywords ?? "");
  let total = 0;
  for (const word of words) {
    const score = wordScore(title, keywords, word);
    if (score === 0) return 0;
    total += score;
  }
  return total;
}

/** The commands that fit, best first; ones that fit equally keep their order. Nothing typed: all of them. */
export function findCommands<T extends Pick<PaletteCommand, "title" | "keywords">>(commands: T[], query: string, limit = 40): T[] {
  if (!query.trim()) return commands.slice(0, limit);
  return commands
    .map((command, index) => ({ command, index, score: commandScore(command, query) }))
    .filter((entry) => entry.score > 0)
    .sort((a, b) => b.score - a.score || a.index - b.index)
    .slice(0, limit)
    .map((entry) => entry.command);
}

/** Drops later commands that repeat an id (a playlist that is both pinned and in the Library). */
export function uniqueCommands<T extends { id: string }>(commands: T[]): T[] {
  const seen = new Set<string>();
  return commands.filter((command) => {
    if (seen.has(command.id)) return false;
    seen.add(command.id);
    return true;
  });
}
