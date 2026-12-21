import { memo, useMemo } from "react";
import { Flame } from "lucide-react";
import "../styles/stats.css";
import { useArtistPhotos } from "../lib/artistPhotos";
import { sharpCoverUrl } from "../lib/playerArtSize";
import {
  AVERAGE_SONG_SECONDS,
  formatMinutes,
  historyEstimate,
  mergeStats,
  summarize,
  useListeningStats,
  type HistoryShelf,
} from "../lib/listeningStats";

interface StatsViewProps {
  /** The listening history's shelves, for the estimate of listening before stats began. */
  history: HistoryShelf[];
}

/** Weeks shown in the listening calendar. */
const WEEKS = 26;

/* The today gauge: a ring open at the bottom (the Orbit player's shape), filling clockwise. */
const R = 44;
const GAP = 0.14;
const START = 0.5 + GAP;
const SPAN = 1 - 2 * GAP;
function ring(turn: number) {
  const a = turn * 2 * Math.PI;
  return { x: 50 + R * Math.sin(a), y: 50 - R * Math.cos(a) };
}
function arc(fraction: number): string {
  const f = Math.min(1, Math.max(0, fraction));
  if (f <= 0) return "";
  const a = ring(START);
  const b = ring(START + f * SPAN);
  return `M ${a.x.toFixed(2)},${a.y.toFixed(2)} A ${R},${R} 0 ${f * SPAN > 0.5 ? 1 : 0} 1 ${b.x.toFixed(2)},${b.y.toFixed(2)}`;
}

/** Initials for an artist bubble. */
function initials(name: string): string {
  const words = name.replace(/[^\p{L}\p{N}\s]/gu, "").split(/\s+/).filter(Boolean);
  return (words.length > 1 ? words[0][0] + words[1][0] : (words[0] ?? "?").slice(0, 2)).toUpperCase();
}

/** One of five levels for a calendar tile, by minutes. */
function level(seconds: number): number {
  const m = seconds / 60;
  if (m <= 0) return 0;
  if (m < 15) return 1;
  if (m < 45) return 2;
  if (m < 90) return 3;
  return 4;
}

/**
 * Listening stats in the Signature look: a poster of total minutes, a today gauge against the
 * daily average, the week / month / plays / streak strip, a 26-week listening calendar, the
 * top songs (the first as a cover card) and the top artists as circles sized by minutes.
 * Measured time and the history from before stats began are shown together; anything that
 * includes an estimate is marked "≈", and estimated days are drawn dotted.
 */
export const StatsView = memo(function StatsView({ history }: StatsViewProps) {
  const stats = useListeningStats();
  const estimated = useMemo(() => historyEstimate(history, stats.since), [history, stats.since]);
  const all = useMemo(() => mergeStats(stats, estimated), [stats, estimated]);
  // Re-summarised when the stats change (every few seconds while playing).
  const s = useMemo(() => summarize(all), [all]);
  const measured = useMemo(() => summarize(stats), [stats]);
  const calendar = useMemo(() => summarize(all, Date.now(), WEEKS * 7).recent, [all]);
  const calendarMeasured = useMemo(() => summarize(stats, Date.now(), WEEKS * 7).recent, [stats]);

  const estSeconds = s.totalSeconds - measured.totalSeconds;
  const approx = estSeconds > 0 ? "≈ " : "";
  const since = new Date(stats.since).toLocaleDateString(undefined, { day: "numeric", month: "long", year: "numeric" });
  const empty = s.totalSeconds < 60;

  // Today against the average of recent days that had listening.
  const active = s.recent.slice(0, -1).filter((d) => d.seconds > 0);
  const average = active.length ? active.reduce((n, d) => n + d.seconds, 0) / active.length : 0;
  const todayShare = average > 0 ? Math.min(1, s.todaySeconds / (average * 1.25)) : s.todaySeconds > 0 ? 1 : 0;

  // The calendar starts on a Monday so the rows are weekdays.
  const firstDow = (new Date(Date.now() - (WEEKS * 7 - 1) * 86_400_000).getDay() + 6) % 7;
  const top = s.topTracks[0];
  const maxArtist = Math.max(1, ...s.topArtists.map((a) => a.seconds));
  const photos = useArtistPhotos(s.topArtists.map((a) => a.name));
  const photo = (name: string, size: number) => (photos[name] ? sharpCoverUrl(photos[name], size) : null);

  return (
    <div className="stx" aria-label="Listening stats">
      <header className="stx-hero">
        <div className="stx-hero-main">
          <span className="stx-kicker">Your listening</span>
          <div className="stx-total">
            {approx && <span className="stx-approx">≈</span>}
            <span className="stx-total-number">{formatMinutes(s.totalSeconds)}</span>
          </div>
          <span className="stx-total-unit">minutes</span>
          <p className="stx-note">
            {formatMinutes(measured.totalSeconds)} measured since {since}
            {estSeconds > 0 && (
              <>
                {" "}
                · ≈ {formatMinutes(estSeconds)} from your history before that (each song counted as about{" "}
                {Math.round((AVERAGE_SONG_SECONDS / 60) * 10) / 10} min)
              </>
            )}
          </p>
        </div>

        <div className="stx-gauge" aria-label={`Today: ${formatMinutes(s.todaySeconds)} minutes`}>
          <svg viewBox="0 0 100 100" aria-hidden="true">
            <path className="stx-gauge-rail" d={`M ${ring(START).x.toFixed(2)},${ring(START).y.toFixed(2)} A ${R},${R} 0 1 1 ${ring(START + SPAN).x.toFixed(2)},${ring(START + SPAN).y.toFixed(2)}`} />
            <path className="stx-gauge-fill" d={arc(todayShare)} />
          </svg>
          <div className="stx-gauge-text">
            <span className="stx-gauge-number">{formatMinutes(s.todaySeconds)}</span>
            <span className="stx-gauge-label">min today</span>
          </div>
          <span className="stx-gauge-avg">{average > 0 ? `avg ${formatMinutes(average)} min a day` : "no average yet"}</span>
        </div>
      </header>

      {empty ? (
        <p className="stx-empty">Play some music: your minutes, top songs and artists will show up here.</p>
      ) : (
        <>
          <section className="stx-strip" aria-label="Totals">
            <div className="stx-cell">
              <span className="stx-cell-label">This week</span>
              <span className="stx-cell-value">
                {formatMinutes(s.weekSeconds)}
                <small>min</small>
              </span>
            </div>
            <div className="stx-cell">
              <span className="stx-cell-label">This month</span>
              <span className="stx-cell-value">
                {formatMinutes(s.monthSeconds)}
                <small>min</small>
              </span>
            </div>
            <div className="stx-cell">
              <span className="stx-cell-label">Plays</span>
              <span className="stx-cell-value">
                {approx}
                {s.totalPlays.toLocaleString()}
              </span>
            </div>
            <div className="stx-cell is-streak">
              <span className="stx-cell-label">Streak</span>
              <span className="stx-cell-value">
                <Flame size={24} className="stx-flame" />
                {s.streak}
                <small>{s.streak === 1 ? "day" : "days"}</small>
              </span>
            </div>
          </section>

          <section className="stx-card stx-calendar" aria-label={`Last ${WEEKS} weeks`}>
            <div className="stx-card-head">
              <h3 className="stx-card-title">Last {WEEKS} weeks</h3>
              <span className="stx-legend" aria-hidden="true">
                Less
                {[0, 1, 2, 3, 4].map((l) => (
                  <i key={l} className={`stx-tile is-l${l}`} />
                ))}
                More
              </span>
            </div>
            <div className="stx-tiles" style={{ gridTemplateRows: "repeat(7, 1fr)" }}>
              {Array.from({ length: firstDow }, (_, i) => (
                <i key={`pad-${i}`} className="stx-tile is-pad" />
              ))}
              {calendar.map((d, i) => {
                const real = calendarMeasured[i]?.seconds ?? 0;
                const estOnly = d.seconds > 0 && real === 0;
                return (
                  <i
                    key={d.key}
                    className={`stx-tile is-l${level(d.seconds)} ${estOnly ? "is-estimated" : ""} ${d.isToday ? "is-today" : ""}`}
                    title={`${d.key}: ${estOnly ? "≈ " : ""}${formatMinutes(d.seconds)} min`}
                  />
                );
              })}
            </div>
          </section>

          <div className="stx-tops">
            <section className="stx-card stx-songs" aria-label="Top songs">
              <h3 className="stx-card-title">Top songs</h3>
              {top && (
                <div className="stx-first">
                  <span className="stx-first-rank" aria-hidden="true">
                    1
                  </span>
                  {top.thumbnailUrl ? (
                    <img className="stx-first-cover" src={top.thumbnailUrl} alt="" referrerPolicy="no-referrer" />
                  ) : (
                    <span className="stx-first-cover" />
                  )}
                  <div className="stx-first-text">
                    <span className="stx-first-title">{top.title}</span>
                    <span className="stx-first-artist">{top.artist}</span>
                    <span className="stx-first-value">
                      {estimated.tracks[top.videoId] ? "≈ " : ""}
                      {formatMinutes(top.seconds)} min · {top.plays} {top.plays === 1 ? "play" : "plays"}
                    </span>
                  </div>
                </div>
              )}
              <ol className="stx-list" start={2}>
                {s.topTracks.slice(1).map((t, i) => (
                  <li key={t.videoId} className="stx-row">
                    <span className="stx-rank">{i + 2}</span>
                    {t.thumbnailUrl ? <img className="stx-thumb" src={t.thumbnailUrl} alt="" referrerPolicy="no-referrer" /> : <span className="stx-thumb" />}
                    <span className="stx-row-text">
                      <span className="stx-row-title">{t.title}</span>
                      <span className="stx-row-sub">{t.artist}</span>
                      <span className="stx-meter">
                        <span style={{ width: `${(t.seconds / Math.max(1, top?.seconds ?? 1)) * 100}%` }} />
                      </span>
                    </span>
                    <span className="stx-row-value">
                      {estimated.tracks[t.videoId] ? "≈ " : ""}
                      {formatMinutes(t.seconds)}
                      <small>min</small>
                    </span>
                  </li>
                ))}
              </ol>
            </section>

            <section className="stx-card stx-artists" aria-label="Top artists">
              <h3 className="stx-card-title">Top artists</h3>
              <div className="stx-bubbles">
                {s.topArtists.map((a, i) => {
                  // Sized straight by minutes, so the gaps between artists show.
                  const size = Math.round(58 + (a.seconds / maxArtist) * 112);
                  const url = photo(a.name, 400);
                  return (
                    <div key={a.name} className={`stx-bubble ${i === 0 ? "is-first" : ""} ${url ? "has-photo" : ""}`} style={{ width: size, height: size }} title={`${a.name}: ${formatMinutes(a.seconds)} min`}>
                      {url ? <img className="stx-bubble-photo" src={url} alt="" referrerPolicy="no-referrer" /> : <span className="stx-bubble-initials">{initials(a.name)}</span>}
                    </div>
                  );
                })}
              </div>
              <ol className="stx-list is-artists">
                {s.topArtists.map((a, i) => (
                  <li key={a.name} className="stx-row is-compact">
                    <span className="stx-rank">{i + 1}</span>
                    {photo(a.name, 120) ? <img className="stx-avatar" src={photo(a.name, 120)!} alt="" referrerPolicy="no-referrer" /> : <span className="stx-avatar">{initials(a.name)}</span>}
                    <span className="stx-row-text">
                      <span className="stx-row-title">{a.name}</span>
                    </span>
                    <span className="stx-row-value">
                      {estimated.artists[a.name] ? "≈ " : ""}
                      {formatMinutes(a.seconds)}
                      <small>min</small>
                    </span>
                  </li>
                ))}
              </ol>
            </section>
          </div>
        </>
      )}
    </div>
  );
});
