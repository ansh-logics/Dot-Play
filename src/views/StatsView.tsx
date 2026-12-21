import { memo, useMemo } from "react";
import { Flame } from "lucide-react";
import "../styles/stats.css";
import { AVERAGE_SONG_SECONDS, formatMinutes, historyEstimate, mergeStats, summarize, useListeningStats, type HistoryShelf } from "../lib/listeningStats";

interface StatsViewProps {
  /** The listening history's shelves, for the estimate of listening before stats began. */
  history: HistoryShelf[];
}

/**
 * Listening stats: total minutes (big, like the posters), today / this week / this month, the
 * last two weeks as bars, the listening streak, and the top songs and artists by minutes.
 * Measured time (kept on this device since stats began) and the history from before that
 * (each song as one play of an average length) are shown together; the estimated part is
 * marked "≈" and drawn lighter in the bars.
 */
export const StatsView = memo(function StatsView({ history }: StatsViewProps) {
  const stats = useListeningStats();
  const estimated = useMemo(() => historyEstimate(history, stats.since), [history, stats.since]);
  // Re-summarised when the stats change (every few seconds while playing).
  const s = useMemo(() => summarize(mergeStats(stats, estimated)), [stats, estimated]);
  const measured = useMemo(() => summarize(stats), [stats]);
  const estSeconds = s.totalSeconds - measured.totalSeconds;
  const approx = estSeconds > 0 ? "≈ " : "";
  const peak = Math.max(60, ...s.recent.map((d) => d.seconds));
  const since = new Date(stats.since).toLocaleDateString(undefined, { day: "numeric", month: "long", year: "numeric" });
  const empty = s.totalSeconds < 60;

  return (
    <div className="stats-view" aria-label="Listening stats">
      <header className="stats-hero">
        <span className="stats-kicker">Your listening</span>
        <div className="stats-total">
          <span className="stats-total-number">
            {approx && <span className="stats-approx">≈</span>}
            {formatMinutes(s.totalSeconds)}
          </span>
          <span className="stats-total-unit">minutes</span>
        </div>
        <p className="stats-since">
          {formatMinutes(measured.totalSeconds)} min measured since {since}
          {s.totalPlays > 0 && ` · ${approx}${s.totalPlays.toLocaleString()} plays`}
        </p>
        {estSeconds > 0 && (
          <p className="stats-estimate">
            ≈ {formatMinutes(estSeconds)} min from your history before that, counting each song as about{" "}
            {Math.round(AVERAGE_SONG_SECONDS / 60 * 10) / 10} minutes. Lighter in the bars.
          </p>
        )}
      </header>

      {empty ? (
        <p className="stats-empty">Play some music: your minutes, top songs and artists will show up here.</p>
      ) : (
        <>
          <section className="stats-cards" aria-label="Recent totals">
            {[
              ["Today", s.todaySeconds],
              ["This week", s.weekSeconds],
              ["This month", s.monthSeconds],
            ].map(([label, seconds]) => (
              <div key={label as string} className="stats-card">
                <span className="stats-card-label">{label}</span>
                <span className="stats-card-value">
                  {formatMinutes(seconds as number)}
                  <small> min</small>
                </span>
              </div>
            ))}
            <div className="stats-card is-streak">
              <span className="stats-card-label">Streak</span>
              <span className="stats-card-value">
                <Flame size={22} className="stats-flame" />
                {s.streak}
                <small> {s.streak === 1 ? "day" : "days"}</small>
              </span>
            </div>
          </section>

          <section className="stats-panel" aria-label="Last two weeks">
            <h3 className="stats-panel-title">Last two weeks</h3>
            <div className="stats-bars">
              {s.recent.map((d, i) => {
                const real = measured.recent[i]?.seconds ?? 0;
                const est = Math.max(0, d.seconds - real);
                return (
                <div key={d.key} className={`stats-bar ${d.isToday ? "is-today" : ""}`} title={`${d.key}: ${est > 0 ? "≈ " : ""}${formatMinutes(d.seconds)} min`}>
                  <div className="stats-bar-track">
                    <div className="stats-bar-stack" style={{ height: `${(d.seconds / peak) * 100}%` }}>
                      {est > 0 && <div className="stats-bar-fill is-estimated" style={{ flexGrow: est }} />}
                      {real > 0 && <div className="stats-bar-fill" style={{ flexGrow: real }} />}
                    </div>
                  </div>
                  <span className="stats-bar-label">{d.label.slice(0, 2)}</span>
                </div>
                );
              })}
            </div>
          </section>

          <div className="stats-lists">
            <section className="stats-panel" aria-label="Top songs">
              <h3 className="stats-panel-title">Top songs</h3>
              <ol className="stats-list">
                {s.topTracks.map((t, i) => (
                  <li key={t.videoId} className="stats-row">
                    <span className="stats-rank">{i + 1}</span>
                    {t.thumbnailUrl ? <img className="stats-thumb" src={t.thumbnailUrl} alt="" referrerPolicy="no-referrer" /> : <span className="stats-thumb" />}
                    <span className="stats-row-text">
                      <span className="stats-row-title">{t.title}</span>
                      <span className="stats-row-sub">{t.artist}</span>
                    </span>
                    <span className="stats-row-value">
                      {estimated.tracks[t.videoId] ? "≈ " : ""}
                      {formatMinutes(t.seconds)} min
                      <small>{t.plays} {t.plays === 1 ? "play" : "plays"}</small>
                    </span>
                  </li>
                ))}
              </ol>
            </section>
            <section className="stats-panel" aria-label="Top artists">
              <h3 className="stats-panel-title">Top artists</h3>
              <ol className="stats-list">
                {s.topArtists.map((a, i) => (
                  <li key={a.name} className="stats-row">
                    <span className="stats-rank">{i + 1}</span>
                    <span className="stats-row-text">
                      <span className="stats-row-title">{a.name}</span>
                    </span>
                    <span className="stats-row-value">
                      {estimated.artists[a.name] ? "≈ " : ""}
                      {formatMinutes(a.seconds)} min
                      <small>{a.plays} {a.plays === 1 ? "play" : "plays"}</small>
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
