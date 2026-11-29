//! Beat tracking for "sync visuals to the beat": turns a stream of bass-band energy values,
//! one per analysis hop of the tapped playback audio, into a tempo and a predicted beat grid.
//! Pure maths, no I/O, so it is tested on synthetic music.

/// What the tracker knows after a hop.
#[derive(Debug, Clone, Copy, PartialEq)]
pub(crate) struct BeatState {
    /// Tempo in beats per minute, once it is confident enough.
    pub bpm: Option<f64>,
    /// 0..1: how clearly the music has one beat.
    pub confidence: f64,
    /// Song time (seconds) of the next predicted beat.
    pub next_beat: Option<f64>,
    /// Counts predicted beats; advances by one per beat.
    pub beat_index: u64,
    /// A new hit (kick) started at this hop.
    pub onset: bool,
    /// The hit, on its first hop and again on later hops where it turned out stronger.
    pub kick: Option<Kick>,
}

/// A real hit heard in the bass or punch band.
#[derive(Debug, Clone, Copy, PartialEq)]
pub(crate) struct Kick {
    /// Time of the hop the hit started on.
    pub time: f64,
    /// 0.25..1: how hard it hit.
    pub strength: f32,
    /// The bass band fired (not only the band above it, where guitar and voices sit).
    pub bass: bool,
    /// A strong bass hit: hard against the recent bass kicks, and not too soon after the last one.
    pub strong: bool,
}

use std::collections::VecDeque;

/// Gain inside the log compression; expects bass energy roughly in 0..1.
const LOG_GAIN: f32 = 100.0;
/// A hit must rise this much (log units) above the local median of recent rises: in the bass
/// band, level x1.8 within `RISE_HOPS`...
const KICK_FLOOR: f32 = 0.6;
/// ...and x2.5 in the punch band, where voices and guitars live.
const PUNCH_FLOOR: f32 = 0.9;
/// It must also stand this far above that median, relative to it.
const ONSET_RATIO: f32 = 1.5;
/// A rise is measured over this many hops: a Hann window spreads a hit over about four.
const RISE_HOPS: usize = 3;
/// About 2% of the recent peak; below it nothing is a hit.
const KICK_MIN_LOG: f32 = 1.1;
/// The rise (log units) that counts as strength 1.
const KICK_FULL_RISE: f32 = 3.0;
const KICK_MIN_STRENGTH: f32 = 0.25;
/// A hit may keep growing this many hops after its onset.
const KICK_GROW_HOPS: f64 = 3.0;
/// Hops in the local median.
const MEDIAN_HOPS: usize = 17;
/// A hit this soon after the last one waits for the gap to end...
const MIN_ONSET_GAP: f64 = 0.1;
/// ...unless it is this many times harder: a real kick is not held up by a ghost note before it.
const KICK_OVERRIDE: f32 = 2.0;
/// A strong hit is at least this hard...
const STRONG_MIN: f32 = 0.5;
/// ...and at least this share of the median of the recent bass kicks...
const STRONG_RATIO: f32 = 0.8;
/// ...over this many of them...
const STRONG_MEMORY: usize = 8;
/// ...and comes at least this long after the last strong hit.
const STRONG_GAP_S: f64 = 0.25;

/// Seconds of onset envelope the tempo is measured over (older half weighs less).
const WINDOW_S: f64 = 6.0;
/// The tempo is first measured after this much audio, then every `ESTIMATE_EVERY`.
const WARMUP_S: f64 = 3.0;
const ESTIMATE_EVERY: f64 = 0.25;
/// Tempo range searched, as beat periods in seconds (200 BPM ... 60 BPM).
const PERIOD_MIN: f64 = 0.3;
const PERIOD_MAX: f64 = 1.0;
/// Listeners tap along near 120 BPM; a mild preference breaks octave ties (Gaussian in octaves).
const PREFER_BPM: f64 = 120.0;
const PREFER_OCTAVES: f64 = 0.9;
/// A new tempo within this ratio of the current one is the same tempo, drifting.
const SAME_TEMPO: f64 = 0.03;
/// A different tempo is adopted after this many estimates in a row agree on it.
const SWITCH_AFTER: u32 = 3;
/// Below this the tracker doesn't claim a tempo.
const MIN_CONFIDENCE: f64 = 0.3;
/// ...and it needs this many hits in the window.
const MIN_ONSETS: usize = 4;

/// Finds hits in one band: a fast rise of its log-compressed level.
struct KickDetector {
    floor: f32,
    /// Raw (un-gained) levels of the last `RISE_HOPS` hops.
    raws: VecDeque<f32>,
    /// Rises of the last `MEDIAN_HOPS` hops.
    rises: VecDeque<f32>,
    was_hot: bool,
}

impl KickDetector {
    fn new(floor: f32) -> Self {
        Self { floor, raws: VecDeque::new(), rises: VecDeque::new(), was_hot: false }
    }

    /// Feeds one hop's level and the peak the auto gain divided it by. While a hit is rising:
    /// (its strength so far, whether it just began).
    fn push(&mut self, level: f32, peak: f32) -> Option<(f32, bool)> {
        let level = level.max(0.0);
        let log = (1.0 + LOG_GAIN * level).ln();
        // The rise from the lowest recent level, so a hit smeared over a few hops still counts whole.
        // That level is taken under today's gain, so a hit that sets a new peak still shows its rise.
        let rise = self
            .raws
            .iter()
            .copied()
            .reduce(f32::min)
            .map_or(0.0, |low| (log - (1.0 + LOG_GAIN * low / peak).ln()).max(0.0));
        let threshold = median(self.rises.iter()) * ONSET_RATIO + self.floor;
        let hot = rise > threshold && log >= KICK_MIN_LOG;
        let fresh = hot && !self.was_hot;
        self.was_hot = hot;
        self.raws.push_back(level * peak);
        if self.raws.len() > RISE_HOPS {
            self.raws.pop_front();
        }
        self.rises.push_back(rise);
        if self.rises.len() > MEDIAN_HOPS {
            self.rises.pop_front();
        }
        hot.then(|| ((rise / KICK_FULL_RISE).clamp(KICK_MIN_STRENGTH, 1.0), fresh))
    }
}

pub(crate) struct BeatTracker {
    hop: f64,
    /// Log-compressed energy of the previous hop (None before the first).
    prev_log: Option<f32>,
    /// Hit detectors for the bass band and the punch band above it.
    sub: KickDetector,
    punch: KickDetector,
    last_kick: Option<Kick>,
    /// A hit that began too soon after the last one and waits for the gap to end: its strength so far.
    late_hit: Option<f32>,
    /// Strengths of the recent bass-band kicks, newest last.
    bass_kicks: VecDeque<f32>,
    last_strong: Option<f64>,
    /// Onset envelope: the rise in log energy per hop, newest last.
    env: VecDeque<f32>,
    /// Times of recent detected hits.
    onsets: VecDeque<f64>,
    last_estimate: f64,
    /// Current beat period in seconds and how clear it is.
    period: Option<f64>,
    confidence: f64,
    /// A different period seen in a row, and how many times.
    candidate: Option<(f64, u32)>,
    next_beat: Option<f64>,
    beat_index: u64,
}

impl BeatTracker {
    /// `hop` is the time between energy values, in seconds.
    pub(crate) fn new(hop: f64) -> Self {
        Self {
            hop,
            prev_log: None,
            sub: KickDetector::new(KICK_FLOOR),
            punch: KickDetector::new(PUNCH_FLOOR),
            last_kick: None,
            late_hit: None,
            bass_kicks: VecDeque::new(),
            last_strong: None,
            env: VecDeque::new(),
            onsets: VecDeque::new(),
            last_estimate: f64::NEG_INFINITY,
            period: None,
            confidence: 0.0,
            candidate: None,
            next_beat: None,
            beat_index: 0,
        }
    }

    /// Feeds the bass-band and punch-band levels (roughly 0..1) for the hop at time `t` (seconds).
    /// `peaks` are the peaks the auto gain divided them by (1.0 for levels that were not gained).
    pub(crate) fn push(&mut self, t: f64, bass: f32, punch: f32, peaks: (f32, f32)) -> BeatState {
        let log = (1.0 + LOG_GAIN * bass.max(0.0)).ln();
        let flux = self.prev_log.map_or(0.0, |p| (log - p).max(0.0));
        self.prev_log = Some(log);

        // A hit in either band. The tempo below doesn't use these, only how many there were.
        let hits = [self.sub.push(bass, peaks.0), self.punch.push(punch, peaks.1)];
        let strength = hits.iter().flatten().map(|h| h.0).reduce(f32::max);
        let bass_hit = hits[0].is_some();
        let mut new_kick = false;
        let fresh = hits.iter().flatten().any(|h| h.1);
        let mut onset = false;
        let mut kick = None;
        if let Some(s) = strength {
            let growing = self.last_kick.is_some_and(|k| t - k.time <= KICK_GROW_HOPS * self.hop + self.hop / 2.0);
            match self.last_kick.as_mut() {
                // Still the last hit rising: report it again only if it turned out stronger.
                Some(k) if growing => {
                    if s > k.strength || (bass_hit && !k.bass) {
                        // The first bass report of this kick enters the bass history as a new entry.
                        new_kick = bass_hit && !k.bass;
                        k.strength = k.strength.max(s);
                        k.bass |= bass_hit;
                        kick = Some(*k);
                    }
                }
                // A new hit too soon after the last: it waits for the gap to end, unless it is far harder.
                Some(k) if t - k.time < MIN_ONSET_GAP && s <= k.strength * KICK_OVERRIDE => {
                    if fresh || self.late_hit.is_some() {
                        self.late_hit = Some(self.late_hit.map_or(s, |l| l.max(s)));
                    }
                }
                _ if fresh || self.late_hit.is_some() => {
                    let s = self.late_hit.take().map_or(s, |l| l.max(s));
                    self.last_kick = Some(Kick { time: t, strength: s, bass: bass_hit, strong: false });
                    self.onsets.push_back(t);
                    onset = true;
                    new_kick = true;
                    kick = self.last_kick;
                }
                _ => {}
            }
        } else {
            self.late_hit = None;
        }
        if let Some(mut k) = kick {
            self.judge(&mut k, new_kick);
            self.last_kick = Some(k);
            kick = Some(k);
        }
        while self.onsets.front().is_some_and(|&o| t - o > WINDOW_S) {
            self.onsets.pop_front();
        }

        let cap = (WINDOW_S / self.hop) as usize;
        self.env.push_back(flux);
        if self.env.len() > cap {
            self.env.pop_front();
        }

        if self.env.len() as f64 * self.hop >= WARMUP_S && t - self.last_estimate >= ESTIMATE_EVERY {
            self.last_estimate = t;
            self.estimate(t);
        }

        // Walk the predicted grid forward, counting beats as they pass.
        if let (Some(p), Some(next)) = (self.period, self.next_beat.as_mut()) {
            while *next <= t {
                *next += p;
                self.beat_index += 1;
            }
        }

        let sure = self.period.is_some() && self.confidence >= MIN_CONFIDENCE && self.onsets.len() >= MIN_ONSETS;
        BeatState {
            bpm: if sure { self.period.map(|p| 60.0 / p) } else { None },
            confidence: self.confidence,
            next_beat: if sure { self.next_beat } else { None },
            beat_index: self.beat_index,
            onset,
            kick,
        }
    }

    /// Decides whether a kick (new, or the same one reported again stronger) is a strong bass hit.
    fn judge(&mut self, k: &mut Kick, new: bool) {
        if k.bass {
            match self.bass_kicks.back_mut() {
                Some(last) if !new => *last = last.max(k.strength),
                _ => {
                    self.bass_kicks.push_back(k.strength);
                    if self.bass_kicks.len() > STRONG_MEMORY {
                        self.bass_kicks.pop_front();
                    }
                }
            }
        }
        if k.strong || !k.bass {
            return;
        }
        let threshold = STRONG_MIN.max(STRONG_RATIO * median(self.bass_kicks.iter()));
        let spaced = self.last_strong.is_none_or(|last| k.time - last >= STRONG_GAP_S);
        if k.strength >= threshold && spaced {
            k.strong = true;
            self.last_strong = Some(k.time);
        }
    }

    /// Re-measures the tempo and the beat phase from the onset envelope.
    fn estimate(&mut self, t: f64) {
        let n = self.env.len();
        // Older samples weigh less, so a tempo change wins within a few seconds.
        let w: Vec<f32> = self.env.iter().enumerate().map(|(i, &v)| v * (0.25 + 0.75 * i as f32 / n as f32)).collect();
        let mean = w.iter().sum::<f32>() / n as f32;
        let c: Vec<f32> = w.iter().map(|v| v - mean).collect();
        let ac = |lag: usize| -> f64 {
            if lag >= n {
                return 0.0;
            }
            (lag..n).map(|i| (c[i] * c[i - lag]) as f64).sum::<f64>() / (n - lag) as f64
        };

        // Score each candidate period by how strongly the envelope repeats at it.
        let lo = (PERIOD_MIN / self.hop).floor() as usize;
        let hi = (PERIOD_MAX / self.hop).ceil() as usize;
        let scores: Vec<f64> = (lo..=hi)
            .map(|lag| {
                let octaves = (60.0 / (lag as f64 * self.hop) / PREFER_BPM).log2() / PREFER_OCTAVES;
                ac(lag).max(0.0) * (-0.5 * octaves * octaves).exp()
            })
            .collect();
        let (best_i, &best) = scores.iter().enumerate().fold((0, &f64::MIN), |a, b| if b.1 > a.1 { b } else { a });
        if best <= 0.0 {
            self.confidence = 0.0;
            return;
        }
        // Parabolic refinement between neighbouring lags.
        let shift = match (best_i.checked_sub(1).map(|i| scores[i]), scores.get(best_i + 1)) {
            (Some(l), Some(&r)) if l + r - 2.0 * best < 0.0 => 0.5 * (l - r) / (l - 2.0 * best + r),
            _ => 0.0,
        };
        let found = (lo as f64 + best_i as f64 + shift) * self.hop;
        let mean_score = scores.iter().sum::<f64>() / scores.len() as f64;
        self.confidence = ((best - mean_score) / best).clamp(0.0, 1.0);

        // A beat grid of period `p` at its best phase: (mean hit strength on its lines, phase).
        // A hit one hop off a line counts at half weight: human timing still scores, and the
        // exact hop still wins, so the phase doesn't slip.
        let env_at = |back: usize| if back < n { self.env[n - 1 - back] } else { 0.0 };
        let at = |secs_ago: f64| -> f32 {
            let back = (secs_ago / self.hop).round() as usize;
            let near = env_at(back + 1).max(back.checked_sub(1).map_or(0.0, env_at));
            env_at(back).max(0.5 * near)
        };
        let fit = |p: f64| -> (f32, f64) {
            let steps = (p / self.hop).round().max(1.0) as usize;
            let span = n as f64 * self.hop;
            (0..steps)
                .map(|s| {
                    let phase = s as f64 * self.hop;
                    let lines: Vec<f32> = (0..).map(|k| phase + k as f64 * p).take_while(|&ago| ago < span).map(at).collect();
                    (lines.iter().sum::<f32>() / lines.len().max(1) as f32, phase)
                })
                .fold((f32::MIN, 0.0), |a, b| if b.0 > a.0 { b } else { a })
        };
        // Octave check: twice-as-fast pulses (hats) also repeat, but a grid on them lands on
        // weaker hits on average than the real beat's grid does.
        let found = [found, found * 2.0, found / 2.0]
            .into_iter()
            .filter(|q| (PERIOD_MIN..=PERIOD_MAX).contains(q))
            .map(|q| {
                let octaves = (60.0 / q / PREFER_BPM).log2() / PREFER_OCTAVES;
                (q, fit(q).0 as f64 * (-0.5 * octaves * octaves).exp())
            })
            .fold((found, f64::MIN), |a, b| if b.1 > a.1 { b } else { a })
            .0;

        // Same tempo drifting: follow it gently. A new tempo: adopt it once it repeats.
        self.period = match self.period {
            Some(p) if (found / p - 1.0).abs() <= SAME_TEMPO => {
                self.candidate = None;
                Some(0.8 * p + 0.2 * found)
            }
            None => Some(found),
            Some(p) => match self.candidate {
                Some((c, k)) if (found / c - 1.0).abs() <= SAME_TEMPO => {
                    if k + 1 >= SWITCH_AFTER {
                        self.candidate = None;
                        Some(found)
                    } else {
                        self.candidate = Some((c, k + 1));
                        Some(p)
                    }
                }
                _ => {
                    self.candidate = Some((found, 1));
                    Some(p)
                }
            },
        };

        // Phase: the offset whose grid of beats back in time lands on the strongest hits.
        let p = self.period.unwrap_or(found);
        let best_phase = fit(p).1;
        // The last beat was `best_phase` ago, so the next is one period after it.
        let next = t - best_phase + p;
        self.next_beat = Some(match self.next_beat {
            Some(old) => {
                // How far the fit sits from the nearest line of the running grid.
                let off = (next - old) - ((next - old) / p).round() * p;
                // Small: ease the running grid (keeping its count). Large: jump to the fit.
                if off.abs() < 0.1 * p { old + 0.5 * off } else { next }
            }
            None => next,
        });
    }
}

/// How long a loud passage keeps raising the gain's reference level.
const GAIN_MEMORY_S: f64 = 8.0;
/// Levels below this stay near zero: silence and hum are never boosted to full scale.
const GAIN_FLOOR: f32 = 1e-3;

/// Levels a band to roughly 0..1 by its recent peak, so quiet and loud masters track alike.
pub(crate) struct AutoGain {
    peak: f32,
    decay: f32,
}

impl AutoGain {
    /// `hop` is the time between values, in seconds.
    pub(crate) fn new(hop: f64) -> Self {
        Self { peak: GAIN_FLOOR, decay: (-hop / GAIN_MEMORY_S).exp() as f32 }
    }

    pub(crate) fn level(&mut self, x: f32) -> f32 {
        let x = x.max(0.0);
        self.peak = (self.peak * self.decay).max(x).max(GAIN_FLOOR);
        x / self.peak
    }

    /// The peak the last level was divided by.
    pub(crate) fn peak(&self) -> f32 {
        self.peak
    }
}

fn median<'a>(values: impl Iterator<Item = &'a f32>) -> f32 {
    let mut v: Vec<f32> = values.copied().collect();
    if v.is_empty() {
        return 0.0;
    }
    v.sort_by(f32::total_cmp);
    v[v.len() / 2]
}

#[cfg(test)]
mod tests {
    use super::*;

    const HOP: f64 = 512.0 / 48_000.0;

    /// Deterministic noise in 0..1.
    fn noise(i: usize) -> f32 {
        let x = (i as u32).wrapping_mul(2_654_435_761).rotate_left(13) ^ 0x9e37_79b9;
        (x.wrapping_mul(0x85eb_ca6b) >> 8) as f32 / (1u32 << 24) as f32
    }

    /// Bass energy of a song: decaying kicks at `kicks`, smaller hits at `hats` (bass leakage
    /// from hi-hats and snares), and a noise floor.
    fn song(seconds: f64, kicks: &[f64], hats: &[f64]) -> Vec<(f64, f32)> {
        let n = (seconds / HOP) as usize;
        (0..n)
            .map(|i| {
                let t = i as f64 * HOP;
                let hit = |times: &[f64], amp: f32, decay: f64| -> f32 {
                    times.iter().filter(|&&k| k <= t && t - k < 0.4).map(|&k| amp * (-(t - k) / decay).exp() as f32).sum()
                };
                (t, 0.02 + 0.02 * noise(i) + hit(kicks, 1.0, 0.06) + hit(hats, 0.3, 0.03))
            })
            .collect()
    }

    fn grid(from: f64, to: f64, bpm: f64) -> Vec<f64> {
        let step = 60.0 / bpm;
        (0..).map(|k| from + k as f64 * step).take_while(|&t| t < to).collect()
    }

    fn run(samples: &[(f64, f32)]) -> (BeatTracker, Vec<BeatState>) {
        let mut tr = BeatTracker::new(HOP);
        let states = samples.iter().map(|&(t, e)| tr.push(t, e, 0.0, (1.0, 1.0))).collect();
        (tr, states)
    }

    /// Feeds one (bass, punch) pair per hop.
    fn run_bands(levels: &[(f32, f32)]) -> Vec<BeatState> {
        let mut tr = BeatTracker::new(HOP);
        levels.iter().enumerate().map(|(i, &(bass, punch))| tr.push(i as f64 * HOP, bass, punch, (1.0, 1.0))).collect()
    }

    fn onset_count(states: &[BeatState]) -> usize {
        states.iter().filter(|s| s.onset).count()
    }

    /// Distance (seconds) from `t` to the nearest time in `times`.
    fn nearest(times: &[f64], t: f64) -> f64 {
        times.iter().map(|&k| (k - t).abs()).fold(f64::INFINITY, f64::min)
    }

    #[test]
    fn finds_the_tempo_of_a_steady_kick() {
        let kicks = grid(0.5, 12.0, 120.0);
        let (_, states) = run(&song(12.0, &kicks, &[]));
        let last = states.last().unwrap();
        let bpm = last.bpm.expect("a tempo");
        assert!((bpm - 120.0).abs() < 1.0, "bpm {bpm}");
        assert!(last.confidence > 0.5, "confidence {}", last.confidence);
    }

    #[test]
    fn ignores_sixteenth_note_hits_between_kicks() {
        // The spike's case: 128 BPM kicks with bass leakage every sixteenth note.
        let kicks = grid(0.5, 14.0, 128.0);
        let hats: Vec<f64> = grid(0.5, 14.0, 128.0 * 4.0).into_iter().filter(|h| nearest(&kicks, *h) > 0.01).collect();
        let (_, states) = run(&song(14.0, &kicks, &hats));
        let bpm = states.last().unwrap().bpm.expect("a tempo");
        assert!((bpm - 128.0).abs() < 1.0, "bpm {bpm}");
    }

    #[test]
    fn finds_the_beat_of_a_hip_hop_groove_not_its_hats() {
        // 90 BPM: kick on 1 and 3, snare (bass leakage) on 2 and 4, loud eighth-note hats.
        // Plain autocorrelation of this tends to answer 180 BPM (the hats).
        let beat = 60.0 / 90.0;
        let beats = grid(0.5, 16.0, 90.0);
        let kicks: Vec<f64> = beats.iter().step_by(2).copied().collect();
        let snares: Vec<f64> = beats.iter().skip(1).step_by(2).copied().collect();
        let hats: Vec<f64> = beats.iter().map(|b| b + beat / 2.0).collect();
        let n = (16.0 / HOP) as usize;
        let samples: Vec<(f64, f32)> = (0..n)
            .map(|i| {
                let t = i as f64 * HOP;
                let hit = |times: &[f64], amp: f32, decay: f64| -> f32 {
                    times.iter().filter(|&&k| k <= t && t - k < 0.4).map(|&k| amp * (-(t - k) / decay).exp() as f32).sum()
                };
                (t, 0.02 + 0.02 * noise(i) + hit(&kicks, 1.0, 0.08) + hit(&snares, 0.7, 0.05) + hit(&hats, 0.6, 0.03))
            })
            .collect();
        let (_, states) = run(&samples);
        let bpm = states.last().unwrap().bpm.expect("a tempo");
        assert!((bpm - 90.0).abs() < 1.0, "bpm {bpm}");
    }

    #[test]
    fn predicts_beats_that_land_on_the_kicks() {
        let kicks = grid(0.5, 16.0, 120.0);
        let (_, states) = run(&song(15.0, &kicks, &[]));
        // Over the last few seconds, every prediction is within 20 ms of a real kick.
        for s in states.iter().rev().take((3.0 / HOP) as usize) {
            let next = s.next_beat.expect("a prediction");
            assert!(nearest(&kicks, next) < 0.02, "predicted {next}");
        }
    }

    #[test]
    fn copes_with_human_timing() {
        // ±10 ms of jitter on every kick.
        let kicks: Vec<f64> = grid(0.5, 12.0, 100.0).iter().enumerate().map(|(i, &k)| k + (noise(i * 7) as f64 - 0.5) * 0.02).collect();
        let (_, states) = run(&song(12.0, &kicks, &[]));
        let bpm = states.last().unwrap().bpm.expect("a tempo");
        assert!((bpm - 100.0).abs() < 1.0, "bpm {bpm}");
    }

    #[test]
    fn follows_a_tempo_change_within_four_seconds() {
        let mut kicks = grid(0.5, 10.0, 120.0);
        kicks.extend(grid(10.0, 20.0, 140.0));
        let samples = song(20.0, &kicks, &[]);
        let (_, states) = run(&samples);
        let at = |t: f64| states[(t / HOP) as usize];
        let bpm = at(14.0).bpm.expect("a tempo");
        assert!((bpm - 140.0).abs() < 1.5, "bpm at 14 s: {bpm}");
    }

    #[test]
    fn counts_one_beat_per_kick() {
        let kicks = grid(0.5, 16.0, 120.0);
        let (_, states) = run(&song(16.0, &kicks, &[]));
        let at = |t: f64| states[(t / HOP) as usize].beat_index;
        // 10 s to 15 s at 120 BPM is 10 beats.
        let beats = at(15.0) - at(10.0);
        assert!((9..=11).contains(&beats), "beats {beats}");
    }

    #[test]
    fn flags_each_kick_once() {
        let kicks = grid(0.5, 8.0, 120.0);
        let samples = song(8.0, &kicks, &[]);
        let (_, states) = run(&samples);
        let onsets: Vec<f64> = samples.iter().zip(&states).filter(|(_, s)| s.onset).map(|(&(t, _), _)| t).collect();
        assert_eq!(onsets.len(), kicks.len(), "onsets {onsets:?}");
        for t in onsets {
            assert!(nearest(&kicks, t) < 0.03, "onset at {t}");
        }
    }

    #[test]
    fn auto_gain_lets_a_quiet_song_track_like_a_loud_one() {
        // Real taps deliver bass levels of a few hundredths; the same song at 1% must still track.
        let kicks = grid(0.5, 12.0, 120.0);
        let quiet: Vec<(f64, f32)> = song(12.0, &kicks, &[]).into_iter().map(|(t, e)| (t, e * 0.01)).collect();
        let mut gain = AutoGain::new(HOP);
        let levelled: Vec<(f64, f32)> = quiet.iter().map(|&(t, e)| (t, gain.level(e))).collect();
        let (_, states) = run(&levelled);
        let bpm = states.last().unwrap().bpm.expect("a tempo");
        assert!((bpm - 120.0).abs() < 1.0, "bpm {bpm}");
        // Without it, the quiet song is below the tracker's floor.
        let (_, raw) = run(&quiet);
        assert!(raw.last().unwrap().bpm.is_none(), "raw quiet input should not track");
    }

    #[test]
    fn auto_gain_keeps_silence_silent() {
        let mut gain = AutoGain::new(HOP);
        for _ in 0..2000 {
            assert_eq!(gain.level(0.0), 0.0);
        }
        // A tiny hum stays tiny, not boosted to full scale.
        for _ in 0..2000 {
            assert!(gain.level(1e-5) < 0.05);
        }
    }

    #[test]
    fn stays_quiet_on_silence() {
        let (_, states) = run(&song(10.0, &[], &[]));
        assert!(states.iter().all(|s| !s.onset));
        let last = states.last().unwrap();
        assert!(last.bpm.is_none() && last.next_beat.is_none(), "{last:?}");
    }

    /// Per-hop level of hits as the tap really sees them: the Hann window smears each start
    /// over four hops (x0.09, 0.5, 0.91, 1.0) before the decay.
    fn smeared(seconds: f64, hits: &[f64], amp: f32) -> Vec<f32> {
        let n = (seconds / HOP) as usize;
        (0..n)
            .map(|i| {
                hits.iter()
                    .map(|&k| match i as i64 - (k / HOP).ceil() as i64 {
                        d if d < 0 => 0.0,
                        d if d < 4 => amp * [0.09, 0.5, 0.91, 1.0][d as usize],
                        d => amp * (-((d - 3) as f64 * HOP) / 0.06).exp() as f32,
                    })
                    .sum()
            })
            .collect()
    }

    /// Checks there is exactly one onset per hit, each within 35 ms after the hit's start.
    fn assert_one_onset_per_hit(states: &[BeatState], hits: &[f64]) {
        let onsets: Vec<f64> = states.iter().enumerate().filter(|(_, s)| s.onset).map(|(i, _)| i as f64 * HOP).collect();
        assert_eq!(onsets.len(), hits.len(), "onsets {onsets:?}");
        for (o, k) in onsets.iter().zip(hits) {
            assert!((0.0..0.035).contains(&(o - k)), "onset at {o} for the hit at {k}");
        }
    }

    #[test]
    fn finds_kicks_under_a_held_bass_note() {
        let kicks = grid(0.5, 8.0, 120.0);
        let samples: Vec<(f64, f32)> =
            smeared(8.0, &kicks, 1.0).into_iter().enumerate().map(|(i, k)| (i as f64 * HOP, 0.15 + 0.01 * noise(i) + k)).collect();
        let (_, states) = run(&samples);
        assert_one_onset_per_hit(&states, &kicks);
    }

    /// Feeds raw bass levels through the auto gain, as the engine does.
    fn run_gained(raw: &[f32]) -> Vec<BeatState> {
        let mut tr = BeatTracker::new(HOP);
        let mut gain = AutoGain::new(HOP);
        raw.iter()
            .enumerate()
            .map(|(i, &e)| {
                let level = gain.level(e);
                tr.push(i as f64 * HOP, level, 0.0, (gain.peak(), 1.0))
            })
            .collect()
    }

    #[test]
    fn finds_soft_kicks_after_a_loud_section() {
        let loud = grid(0.5, 4.0, 120.0);
        let soft = grid(4.0, 8.0, 120.0);
        let raw: Vec<f32> = smeared(8.0, &loud, 1.0).into_iter().zip(smeared(8.0, &soft, 0.05)).map(|(a, b)| 0.002 + a + b).collect();
        let all: Vec<f64> = loud.iter().chain(&soft).copied().collect();
        assert_one_onset_per_hit(&run_gained(&raw), &all);
    }

    #[test]
    fn finds_the_first_kick_after_a_quiet_stretch() {
        // 6 s of a quiet pad the gain has settled on, then kicks 30 times louder.
        let kicks = grid(6.0, 9.0, 120.0);
        let raw: Vec<f32> = smeared(9.0, &kicks, 0.3).into_iter().map(|k| 0.01 + k).collect();
        assert_one_onset_per_hit(&run_gained(&raw), &kicks);
    }

    /// The strength each kick ended on, after its growth reports.
    fn kicks_of(states: &[BeatState]) -> Vec<Kick> {
        let mut out: Vec<Kick> = Vec::new();
        for kick in states.iter().filter_map(|s| s.kick) {
            match out.last_mut() {
                Some(last) if last.time == kick.time => *last = kick,
                _ => out.push(kick),
            }
        }
        out
    }

    /// Bass level of kicks at `kicks` (amplitudes per kick), with a noise floor.
    fn bass_song(seconds: f64, kicks: &[(f64, f32)]) -> Vec<(f32, f32)> {
        let n = (seconds / HOP) as usize;
        (0..n)
            .map(|i| {
                let t = i as f64 * HOP;
                let level: f32 = kicks
                    .iter()
                    .filter(|&&(k, _)| k <= t && t - k < 0.4)
                    .map(|&(k, a)| a * (-(t - k) / 0.06).exp() as f32)
                    .sum();
                (0.02 + 0.02 * noise(i) + level, 0.0)
            })
            .collect()
    }

    fn strong_times(states: &[BeatState]) -> Vec<f64> {
        kicks_of(states).into_iter().filter(|k| k.strong).map(|k| k.time).collect()
    }

    #[test]
    fn every_kick_of_a_steady_bass_run_is_strong() {
        let times = grid(0.5, 8.0, 120.0);
        let kicks: Vec<(f64, f32)> = times.iter().map(|&t| (t, 1.0)).collect();
        let found = kicks_of(&run_bands(&bass_song(8.0, &kicks)));
        assert_eq!(found.len(), times.len());
        assert!(found.iter().skip(3).all(|k| k.strong && k.bass), "{found:?}");
    }

    #[test]
    fn bass_ghost_notes_are_not_strong() {
        let mut kicks = Vec::new();
        for &t in &grid(0.5, 8.0, 120.0) {
            kicks.push((t, 1.0));
            kicks.push((t + 0.25, 0.4));
        }
        let states = run_bands(&bass_song(8.0, &kicks));
        for t in strong_times(&states) {
            let on_beat = grid(0.5, 8.0, 120.0).iter().any(|&b| (b - t).abs() < 0.03);
            assert!(on_beat, "ghost at {t} counted as strong");
        }
        assert!(strong_times(&states).len() >= 10);
    }

    #[test]
    fn punch_band_hits_are_never_strong() {
        let levels: Vec<(f32, f32)> = bass_song(6.0, &grid(0.5, 6.0, 120.0).iter().map(|&t| (t, 1.0)).collect::<Vec<_>>())
            .into_iter()
            .map(|(b, _)| (0.0, b))
            .collect();
        let states = run_bands(&levels);
        assert!(!kicks_of(&states).is_empty(), "punch hits are still kicks");
        assert!(strong_times(&states).is_empty());
    }

    #[test]
    fn strong_hits_are_at_least_a_quarter_second_apart() {
        let mut kicks: Vec<(f64, f32)> = grid(0.5, 3.0, 120.0).iter().map(|&t| (t, 1.0)).collect();
        kicks.push((3.0, 1.0));
        kicks.push((3.15, 1.0));
        let strong = strong_times(&run_bands(&bass_song(4.0, &kicks)));
        assert!(strong.windows(2).all(|w| w[1] - w[0] >= 0.25 - 1e-9), "{strong:?}");
    }

    #[test]
    fn softer_kicks_become_strong_again_after_a_loud_section() {
        let mut kicks: Vec<(f64, f32)> = grid(0.5, 4.5, 120.0).iter().map(|&t| (t, 1.0)).collect();
        let soft = grid(4.5, 9.0, 120.0);
        kicks.extend(soft.iter().map(|&t| (t, 0.5)));
        let strong = strong_times(&run_bands(&bass_song(9.0, &kicks)));
        let late_soft = &soft[8..];
        for t in late_soft {
            assert!(strong.iter().any(|s| (s - t).abs() < 0.03), "soft kick at {t} not strong: {strong:?}");
        }
    }

    #[test]
    fn a_weak_hit_just_before_a_kick_does_not_swallow_it() {
        // A soft hit in the punch band (a sung syllable) 64 ms before a full bass kick.
        let levels: Vec<(f32, f32)> =
            smeared(2.0, &[1.0], 1.0).into_iter().zip(smeared(2.0, &[1.0 - 6.0 * HOP], 0.06)).map(|(b, p)| (0.02 + b, 0.02 + p)).collect();
        let kicks = kicks_of(&run_bands(&levels));
        assert_eq!(kicks.len(), 2, "kicks {kicks:?}");
        assert!(kicks[0].strength < 0.5 && kicks[0].time < 1.0, "the weak hit comes first: {kicks:?}");
        assert!(kicks[1].strength >= 0.9, "kicks {kicks:?}");
        assert!((0.0..0.035).contains(&(kicks[1].time - 1.0)), "kicks {kicks:?}");
    }

    #[test]
    fn a_second_equal_kick_inside_the_gap_waits_for_it_to_end() {
        let levels: Vec<(f32, f32)> = smeared(2.0, &[1.0, 1.0 + 7.0 * HOP], 1.0).into_iter().map(|k| (0.02 + k, 0.0)).collect();
        let states = run_bands(&levels);
        let onsets: Vec<f64> = states.iter().enumerate().filter(|(_, s)| s.onset).map(|(i, _)| i as f64 * HOP).collect();
        assert_eq!(onsets.len(), 2, "onsets {onsets:?}");
        assert!(onsets[1] - onsets[0] >= MIN_ONSET_GAP, "onsets {onsets:?}");
    }

    #[test]
    fn finds_hits_that_are_only_in_the_punch_band() {
        let hits = grid(0.5, 8.0, 120.0);
        let levels: Vec<(f32, f32)> = smeared(8.0, &hits, 1.0).into_iter().map(|p| (0.02, 0.02 + p)).collect();
        assert_one_onset_per_hit(&run_bands(&levels), &hits);
    }

    #[test]
    fn finds_sparse_kicks_without_a_tempo() {
        let kicks = grid(1.0, 10.0, 30.0);
        let levels: Vec<(f32, f32)> = smeared(10.0, &kicks, 1.0).into_iter().map(|k| (0.02 + k, 0.0)).collect();
        let states = run_bands(&levels);
        assert_one_onset_per_hit(&states, &kicks);
        assert!(states.iter().all(|s| s.bpm.is_none()), "no tempo for a kick every 2 s");
    }

    #[test]
    fn steady_swelling_and_pumping_bass_is_not_a_hit() {
        let n = (6.0 / HOP) as usize;
        let t = |i: usize| i as f64 * HOP;
        let steady: Vec<f32> = (0..n).map(|i| 0.5 * (0.9 + 0.2 * noise(i))).collect();
        // 0.1 until 2 s, a straight line up to 1.0 at 3 s, then held.
        let swell: Vec<f32> = (0..n).map(|i| 0.1 + 0.9 * (t(i) - 2.0).clamp(0.0, 1.0) as f32).collect();
        // Sidechain: drops to 0.2 every 500 ms and climbs back to 1.0 over 300 ms.
        let pump: Vec<f32> = (0..n).map(|i| 0.2 + 0.8 * ((t(i) % 0.5) / 0.3).min(1.0) as f32).collect();
        let hum: Vec<f32> = (0..n).map(|i| 0.01 * noise(i)).collect();
        for (name, levels) in [("steady", steady), ("swell", swell), ("pump", pump), ("hum", hum)] {
            let both: Vec<(f32, f32)> = levels.iter().map(|&l| (l, l)).collect();
            assert_eq!(onset_count(&run_bands(&both)), 0, "{name}");
        }
    }

    #[test]
    fn a_doubling_is_a_hit_in_the_bass_but_not_in_the_punch_band() {
        let step: Vec<f32> = (0..400).map(|i| if i < 200 { 0.2 } else { 0.4 }).collect();
        let bass: Vec<(f32, f32)> = step.iter().map(|&l| (l, 0.2)).collect();
        let punch: Vec<(f32, f32)> = step.iter().map(|&l| (0.2, l)).collect();
        assert_eq!(onset_count(&run_bands(&bass)), 1);
        assert_eq!(onset_count(&run_bands(&punch)), 0);
    }

    #[test]
    fn hits_of_a_fast_roll_are_at_least_100_ms_apart() {
        // Hits 60 ms apart, by turns in the bass and the punch band, so each one is a clear rise.
        let roll: Vec<f64> = (0..20).map(|k| 0.5 + k as f64 * 0.06).collect();
        let low: Vec<f64> = roll.iter().step_by(2).copied().collect();
        let mid: Vec<f64> = roll.iter().skip(1).step_by(2).copied().collect();
        let levels: Vec<(f32, f32)> =
            smeared(3.0, &low, 1.0).into_iter().zip(smeared(3.0, &mid, 1.0)).map(|(b, p)| (0.02 + b, 0.02 + p)).collect();
        let onsets: Vec<f64> = run_bands(&levels).iter().enumerate().filter(|(_, s)| s.onset).map(|(i, _)| i as f64 * HOP).collect();
        assert!(onsets.len() >= 5, "onsets {onsets:?}");
        for pair in onsets.windows(2) {
            assert!(pair[1] - pair[0] >= 0.1, "onsets {onsets:?}");
        }
    }

    #[test]
    fn a_harder_hit_reports_a_higher_strength() {
        // The strength each kick ends on, after its growth reports.
        let last_strengths = |amp: f32| -> Vec<f32> {
            let kicks = grid(0.5, 4.0, 120.0);
            let levels: Vec<(f32, f32)> = smeared(4.0, &kicks, amp).into_iter().map(|k| (0.02 + k, 0.0)).collect();
            let mut out: Vec<Kick> = Vec::new();
            let mut grew = false;
            for (i, s) in run_bands(&levels).iter().enumerate() {
                let Some(kick) = s.kick else {
                    assert!(!s.onset, "an onset without its kick");
                    continue;
                };
                assert!((KICK_MIN_STRENGTH..=1.0).contains(&kick.strength), "strength {}", kick.strength);
                if s.onset {
                    assert_eq!(kick.time, i as f64 * HOP);
                    out.push(kick);
                } else {
                    // A growth report: the same kick (its onset hop's time), stronger.
                    let last = out.last_mut().expect("growth follows an onset");
                    assert_eq!(kick.time, last.time);
                    assert!(kick.strength > last.strength);
                    *last = kick;
                    grew = true;
                }
            }
            assert_eq!(out.len(), kicks.len());
            assert!(grew, "a smeared hit keeps growing after its onset hop");
            out.iter().map(|k| k.strength).collect()
        };
        let hard = last_strengths(1.0);
        let soft = last_strengths(0.2);
        assert!(hard.iter().all(|&s| s >= 0.9), "hard {hard:?}");
        assert!(soft.iter().all(|&s| s < 0.9), "soft {soft:?}");
    }
}
