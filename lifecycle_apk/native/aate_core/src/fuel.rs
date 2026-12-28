//! V5.0.9844 (R305) — FUEL FADE. Owner, 29 Dec 2026 03:19: "honestly just build all that in rust bro". The lab's first find
//! (lab/LAB_NOTES.md #1): a held runner is sold when its price makes a new high while its buyers arrive at under half the rate of
//! the window before. The pump has stopped feeding itself; the new high is the last of it.
//!
//! Two reads, both on the coin's own prints and nothing pooled:
//!  - [fade]: the rule exactly as the lab graded it, on the coin's own chart buckets (RunnerChart9521.CHECKPOINTS: 5 s, 15 s, 30 s,
//!    1 m, 2 m, 5 m, 10 m, 20 m, 30 m, 1 h, 2 h, ...). This is what sells.
//!  - [branching]: how much each buy sets off more buys right now (a Hawkes branching ratio, moment estimate from 1 s bins of
//!    buys: n = 1 - 1/sqrt(var/mean)) and the buy rate of the last half window against the half before. Read at buy, through the
//!    hold and at the sell (his "setup and stage at time of buy, during hold and at time of sell"). Recorded only: it is not
//!    proven second by second yet, so it sells nothing.

/// The fade fires only with at least this many buys in the bucket (the lab: 3).
pub const MIN_BUYS: f64 = 3.0;

/// `b` holds `n` buckets as (end second, close multiple, buys) triples, oldest first. A bucket with no close is skipped and the
/// next one spans it (the lab read the same report rows, where such a bucket prints "-"). From the first bucket ending after
/// `entry_sec`, with the running high starting at `entry_x`: the first bucket whose close is a new high (at or over the high so
/// far), at least `arm` x `entry_x` (the lab: 1.3, FuelFade9844.ARM_X_9844), with [MIN_BUYS]+ buys and a buy rate (buys over its length) under half the previous
/// bucket's. Its index, -1 when none fires, -2 on bad input.
pub fn fade(b: &[f64], n: usize, entry_sec: f64, entry_x: f64, arm: f64) -> i32 {
    if b.len() < 3 * n || !(entry_x > 0.0) || !entry_x.is_finite() || !entry_sec.is_finite() || !(arm > 0.0) { return -2; }
    let mut prev_t = 0.0f64;
    let mut prev: f64 = f64::NAN;   // NaN: no earlier bucket yet
    let mut hi = entry_x;
    let mut k = 0;
    while k < n {
        let t = b[3 * k];
        let x = b[3 * k + 1];
        let nb = b[3 * k + 2];
        k += 1;
        if !t.is_finite() || !x.is_finite() || !(x > 0.0) || !nb.is_finite() { continue; }
        let dur = t - prev_t;
        prev_t = t;
        let rate = if dur > 0.0 { nb / dur } else { 0.0 };
        if t <= entry_sec { prev = rate; continue; }
        let new_hi = x >= hi;
        if x > hi { hi = x; }
        if !prev.is_nan() && new_hi && nb >= MIN_BUYS && rate < 0.5 * prev && x >= arm * entry_x { return (k - 1) as i32; }
        prev = rate;
    }
    -1
}

/// The fuel read over the last `window_ms` of the coin's own executed prints (`at` ms, `flags` bit 1 = buy, bit 2 = price only):
/// out[0] = branching ratio n in [0, 0.99] (NaN under 8 buys), out[1] = buys a second in the newer half of the window,
/// out[2] = buys a second in the older half, out[3] = buys in the window. 1 when read, -1 on bad input.
pub fn branching(at: &[i64], flags: &[u8], n: usize, now: i64, window_ms: i64, counts: &mut [u32], out: &mut [f64]) -> i32 {
    if at.len() < n || flags.len() < n || out.len() < 4 || window_ms < 2_000 { return -1; }
    // whole seconds by f64, so no 64-bit division (armv7 has no divide for it, and its helper pulls in an unwinder)
    let bins = (window_ms as f64 * 0.001) as usize;
    if counts.len() < bins { return -1; }
    let mut j = 0;
    while j < bins { counts[j] = 0; j += 1; }
    let start = now - window_ms;
    let half = now - (window_ms >> 1);
    let (mut total, mut newer, mut older) = (0u32, 0u32, 0u32);
    let mut i = 0;
    while i < n {
        let a = at[i];
        let f = flags[i];
        i += 1;
        if a < start || a >= now || f & 1 == 0 || f & 2 != 0 { continue; }
        let bin = ((a - start) as f64 * 0.001) as usize;
        if bin >= bins { continue; }
        counts[bin] += 1;
        total += 1;
        if a >= half { newer += 1 } else { older += 1 }
    }
    let half_s = (window_ms as f64) / 2000.0;
    out[1] = newer as f64 / half_s;
    out[2] = older as f64 / half_s;
    out[3] = total as f64;
    if total < 8 { out[0] = f64::NAN; return 1; }
    let mean = total as f64 / bins as f64;
    let mut var = 0.0f64;
    j = 0;
    while j < bins { let d = counts[j] as f64 - mean; var += d * d; j += 1; }
    var /= bins as f64;
    let fano = var / mean;
    out[0] = if fano <= 1.0 { 0.0 } else {
        let v = 1.0 - 1.0 / super::sqrt(fano);
        if v < 0.0 { 0.0 } else if v > 0.99 { 0.99 } else { v }
    };
    1
}
