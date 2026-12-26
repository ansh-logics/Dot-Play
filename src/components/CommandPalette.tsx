import { useMemo, useRef, useState } from "react";
import { Search } from "lucide-react";
import { useDialogFocus } from "../lib/a11y";
import { findCommands, type PaletteCommand } from "../lib/commandPalette";
import { APPEAR, useAppear } from "../lib/motion";

interface CommandPaletteProps {
  commands: PaletteCommand[];
  /** Searches YouTube Music for what was typed (the last row). */
  onSearch: (query: string) => void;
  onClose: () => void;
}

/** One row of the list: a command, or the "search for this" row at the end. */
type Row = { key: string; title: string; group: string; keys?: string[]; run: () => void };

/**
 * A box to reach any page, action or playlist by typing a few letters. ↑ and ↓ move, Enter
 * runs, Esc closes (the app's Esc handler closes it, like every other sheet).
 */
export function CommandPalette({ commands, onSearch, onClose }: CommandPaletteProps) {
  const cardRef = useRef<HTMLDivElement>(null);
  const dimRef = useRef<HTMLDivElement>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const leaving = useAppear(cardRef, APPEAR.palette, dimRef);
  useDialogFocus(cardRef, !leaving);
  const [query, setQuery] = useState("");
  const [picked, setPicked] = useState(0);

  const rows = useMemo<Row[]>(() => {
    const found: Row[] = findCommands(commands, query).map((command) => ({
      key: command.id,
      title: command.title,
      group: command.group,
      keys: command.keys,
      run: command.run,
    }));
    const text = query.trim();
    if (text) {
      found.push({
        key: "search-everything",
        title: `Search YouTube Music for "${text}"`,
        group: "Search",
        run: () => onSearch(text),
      });
    }
    return found;
  }, [commands, query, onSearch]);
  const active = Math.min(picked, Math.max(rows.length - 1, 0));

  const run = (row: Row | undefined) => {
    if (!row) return;
    onClose();
    row.run();
  };
  const move = (to: number) => {
    if (rows.length === 0) return;
    const next = (to + rows.length) % rows.length;
    setPicked(next);
    listRef.current?.querySelector<HTMLElement>(`[data-row="${next}"]`)?.scrollIntoView({ block: "nearest" });
  };

  return (
    <div className="nothing-modal-backdrop command-palette-backdrop" data-leaving={leaving || undefined} onClick={onClose}>
      <div ref={dimRef} className="nothing-modal-dim" aria-hidden="true" />
      <div
        ref={cardRef}
        className="command-palette"
        role="dialog"
        tabIndex={-1}
        aria-modal="true"
        aria-label="Go to anything"
        onClick={(e) => e.stopPropagation()}
      >
        <label className="command-palette-field">
          <Search size={16} />
          <input
            type="text"
            role="combobox"
            aria-expanded="true"
            aria-controls="command-palette-list"
            aria-activedescendant={rows[active] ? `command-palette-row-${active}` : undefined}
            aria-label="Go to a page, action or playlist"
            placeholder="Go to a page, action or playlist"
            autoComplete="off"
            spellCheck={false}
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              setPicked(0);
            }}
            onKeyDown={(e) => {
              if (e.key === "ArrowDown") {
                e.preventDefault();
                move(active + 1);
              } else if (e.key === "ArrowUp") {
                e.preventDefault();
                move(active - 1);
              } else if (e.key === "Enter") {
                e.preventDefault();
                run(rows[active]);
              }
            }}
          />
        </label>
        <div ref={listRef} id="command-palette-list" className="command-palette-list" role="listbox" aria-label="Results">
          {rows.length === 0 && <p className="command-palette-empty">Nothing to show.</p>}
          {rows.map((row, index) => (
            <div key={row.key}>
              {(index === 0 || rows[index - 1].group !== row.group) && (
                <span className="command-palette-group">{row.group}</span>
              )}
              <button
                type="button"
                id={`command-palette-row-${index}`}
                data-row={index}
                role="option"
                aria-selected={index === active}
                tabIndex={-1}
                className={`command-palette-row ${index === active ? "active" : ""}`}
                onMouseMove={() => setPicked(index)}
                onClick={() => run(row)}
              >
                <span className="command-palette-title">{row.title}</span>
                {row.keys && (
                  <span className="command-palette-keys">
                    {row.keys.map((key, at) => (
                      <kbd key={`${at}-${key}`}>{key}</kbd>
                    ))}
                  </span>
                )}
              </button>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
