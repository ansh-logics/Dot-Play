import { describe, expect, it } from "vitest";
import { addListening, addPlay, artistNames, dayKey, emptyStats, estimateFromHistory, formatMinutes, historyEstimate, mergeStats, shelfDate, summarize } from "./listeningStats";

const song = { videoId: "a1", title: "Sadqay", artist: "Aashir Wajahat, NAYEL & Nehaal Naseem", thumbnailUrl: "x.jpg" };
const other = { videoId: "b2", title: "Satya", artist: "DIVINE", thumbnailUrl: "y.jpg" };
const DAY = 86_400_000;
const now = new Date(2026, 11, 22, 18, 0, 0).getTime();

describe("listening stats", () => {
  it("adds real seconds to the day, the song and each artist", () => {
    let s = addListening(emptyStats(now), song, 120, now);
    s = addListening(s, song, 30, now);
    expect(s.days[dayKey(now)].s).toBe(150);
    expect(s.tracks.a1.s).toBe(150);
    expect(s.artists["NAYEL"].s).toBe(150);
    expect(s.artists["Aashir Wajahat"].s).toBe(150);
  });

  it("ignores nothing-to-add and songs without an id", () => {
    const s = emptyStats(now);
    expect(addListening(s, song, 0, now)).toBe(s);
    expect(addListening(s, { ...song, videoId: "" }, 10, now)).toBe(s);
  });

  it("keeps counting a new song when the song list is already full", () => {
    let s = emptyStats(now);
    for (let i = 0; i < 500; i += 1) {
      s = addListening(s, { videoId: `old-${i}`, title: `Old ${i}`, artist: `Artist ${i % 40}`, thumbnailUrl: "" }, 600, now);
    }
    expect(Object.keys(s.tracks)).toHaveLength(500);
    s = addListening(s, song, 5, now);
    s = addListening(s, song, 5, now);
    s = addPlay(s, song, now);
    expect(s.tracks.a1).toMatchObject({ s: 10, p: 1 });
    expect(Object.keys(s.tracks)).toHaveLength(500);
  });

  it("counts plays apart from time", () => {
    const s = addPlay(addPlay(emptyStats(now), song, now), song, now);
    expect(s.tracks.a1.p).toBe(2);
    expect(s.tracks.a1.s).toBe(0);
  });

  it("splits a credit line into artists when no list is known", () => {
    expect(artistNames(song)).toEqual(["Aashir Wajahat", "NAYEL", "Nehaal Naseem"]);
    expect(artistNames({ ...song, artists: [{ name: "King" }] })).toEqual(["King"]);
  });

  it("summarises today, the week, the month, the recent days and the top lists", () => {
    let s = emptyStats(now - 30 * DAY);
    s = addListening(s, song, 600, now);
    s = addListening(s, other, 300, now - DAY);
    s = addListening(s, other, 1200, now - 20 * DAY);
    const sum = summarize(s, now);
    expect(sum.todaySeconds).toBe(600);
    expect(sum.weekSeconds).toBe(900);
    expect(sum.totalSeconds).toBe(2100);
    expect(sum.recent).toHaveLength(14);
    expect(sum.recent[13]).toMatchObject({ isToday: true, seconds: 600 });
    expect(sum.topTracks[0].videoId).toBe("b2");
    expect(sum.topArtists[0].name).toBe("DIVINE");
  });

  it("counts a streak of days in a row", () => {
    let s = emptyStats(now - 10 * DAY);
    for (const back of [0, 1, 2, 4]) s = addListening(s, song, 60, now - back * DAY);
    expect(summarize(s, now).streak).toBe(3);
  });

  it("keeps a streak alive until today is over", () => {
    let s = emptyStats(now - 10 * DAY);
    for (const back of [1, 2]) s = addListening(s, song, 60, now - back * DAY);
    expect(summarize(s, now).streak).toBe(2);
  });

  it("estimates time before tracking from the history's plays", () => {
    expect(estimateFromHistory(10)).toBe(2100);
    expect(estimateFromHistory(-1)).toBe(0);
    expect(formatMinutes(2100)).toBe("35");
  });
});

describe("history estimate", () => {
  const since = now - 2 * DAY;
  const shelves = [
    { title: "Today", items: [song] },
    { title: "Last week", items: [other, song] },
    { title: "November", items: [{ ...other, videoId: "c3", title: "Old" }] },
    { title: "Weird", items: [song] },
  ];

  it("dates shelves roughly", () => {
    expect(shelfDate("Yesterday", now)).toBe(now - DAY);
    expect(dayKey(shelfDate("November", now)!)).toBe("2026-11-15");
    expect(dayKey(shelfDate("March", now)!)).toBe("2026-03-15");
    expect(dayKey(shelfDate("December 2025", now)!)).toBe("2025-12-15");
    expect(shelfDate("Weird", now)).toBeNull();
  });

  it("counts each older song once, at an average length, and skips shelves after tracking began", () => {
    const est = historyEstimate(shelves, since, now);
    expect(Object.keys(est.tracks).sort()).toEqual(["a1", "b2", "c3"]);
    expect(est.tracks.b2).toMatchObject({ s: 210, p: 1 });
    expect(summarize(est, now).totalSeconds).toBe(630);
    expect(est.since).toBeLessThan(since);
  });

  it("adds measured and estimated together", () => {
    const real = addListening(emptyStats(since), song, 100, now);
    const both = mergeStats(real, historyEstimate(shelves, since, now));
    expect(both.tracks.a1.s).toBe(310);
    expect(summarize(both, now).totalSeconds).toBe(730);
  });
});
