//! V5.0.9909 — a coin's own life, kept in the coin's record (engine/truth/CoinRecord9909.kt): its corroborated peak, its first
//! and newest executed trade, all in SOL per token and all on the chain's own clock. Nothing here reads a mark from another
//! source, a price in another unit or the time the phone heard it; a coin's life is what its own trades did.
//!
//! One coin's state is ND doubles and NL longs at slot * ND / slot * NL in the caller's two arrays:
//!   d: 0 top price, 1 run price, 2 newest price, 3 first price
//!   l: 0 top time, 1 run time, 2 newest time, 3 first time, 4 birth (chain), 5 birth source, 6 trades folded, 7 seeded at
//! No index here can panic: every slot is taken whole with get / get_mut, and a bad slot is refused.
pub const ND: usize = 4;
pub const NL: usize = 8;
/// A peak needs marks in two different slots of this length: one trade cannot set a coin's life high (CoinLife9603's rule).
pub const SLOT_MS: i64 = 5_000;

#[inline(always)]
fn coin_mut<'a>(d: &'a mut [f64], l: &'a mut [i64], slot: usize) -> Option<(&'a mut [f64; ND], &'a mut [i64; NL])> {
    let bd = slot.checked_mul(ND)?;
    let bl = slot.checked_mul(NL)?;
    let dd: &mut [f64; ND] = d.get_mut(bd..bd.checked_add(ND)?)?.try_into().ok()?;
    let ll: &mut [i64; NL] = l.get_mut(bl..bl.checked_add(NL)?)?.try_into().ok()?;
    Some((dd, ll))
}

#[inline(always)]
fn coin<'a>(d: &'a [f64], l: &'a [i64], slot: usize) -> Option<(&'a [f64; ND], &'a [i64; NL])> {
    let bd = slot.checked_mul(ND)?;
    let bl = slot.checked_mul(NL)?;
    let dd: &[f64; ND] = d.get(bd..bd.checked_add(ND)?)?.try_into().ok()?;
    let ll: &[i64; NL] = l.get(bl..bl.checked_add(NL)?)?.try_into().ok()?;
    Some((dd, ll))
}

/// The 5 s slot of a positive chain time, the same integer Kotlin's `atMs / 5000` gives (exact below 2^53 ms). Done in f64
/// because a 64-bit integer division on 32-bit ARM calls a runtime helper that would need an unwinder the phone does not supply.
#[inline(always)]
fn slot_of(at: i64) -> i64 { (at as f64 / SLOT_MS as f64) as i64 }

#[inline(always)]
fn mark_one(d: &mut [f64; ND], l: &mut [i64; NL], px: f64, at: i64) -> i32 {
    if !(px.is_finite() && px > 0.0) || at <= 0 { return 0; }
    let slot = slot_of(at);
    // A higher price wins; at an equal price the later trade wins, so ties give the same life whatever order they arrive in.
    let beats = |p: f64, t: i64, q: f64, u: i64| p > q || (p == q && t > u);
    let (top, top_at, run, run_at) = (d[0], l[0], d[1], l[1]);
    if top > 0.0 && slot == slot_of(top_at) {
        if beats(px, at, top, top_at) { d[0] = px; l[0] = at; }
    } else if beats(px, at, top, top_at) {
        if top > 0.0 { d[1] = top; l[1] = top_at; }
        d[0] = px; l[0] = at;
    } else if run > 0.0 && slot == slot_of(run_at) {
        if beats(px, at, run, run_at) { d[1] = px; l[1] = at; }
    } else if beats(px, at, run, run_at) {
        d[1] = px; l[1] = at;
    }
    // the newest trade by chain time (the higher price at an equal time) and the first (the lower at an equal time)
    if at > l[2] || (at == l[2] && px > d[2]) { d[2] = px; l[2] = at; }
    if l[3] <= 0 || at < l[3] || (at == l[3] && px < d[3]) { d[3] = px; l[3] = at; }
    l[6] = l[6].wrapping_add(1);
    1
}

/// Fold one executed trade into the coin at `slot`. The answer depends on the trades, not on the order they arrive in:
/// the top slot and the best other slot are kept; the newest and first trades by chain time. 1 folded, 0 ignored, -1 bad slot.
pub fn mark(d: &mut [f64], l: &mut [i64], slot: usize, px: f64, at: i64) -> i32 {
    match coin_mut(d, l, slot) { Some((dd, ll)) => mark_one(dd, ll, px, at), None => -1 }
}

/// Fold `n` of the coin's own stored trades (prices and chain times, any order). The trades folded, or -1.
pub fn fold(prices: &[f64], times: &[i64], n: usize, d: &mut [f64], l: &mut [i64], slot: usize) -> i32 {
    let (Some(p), Some(t)) = (prices.get(..n), times.get(..n)) else { return -1 };
    let Some((dd, ll)) = coin_mut(d, l, slot) else { return -1 };
    let mut k = 0;
    for (px, at) in p.iter().zip(t.iter()) { k += mark_one(dd, ll, *px, *at); }
    k
}

/// Read the coin at `slot` at `now` into `out`:
///   0 share of the corroborated peak (newest / run price), 1 the peak's age in minutes (the later of its two slots),
///   2 age from the chain birth in minutes, 3 seconds since the newest trade, 4 peak price, 5 newest price,
///   6 minutes since the first trade folded, 7 trades folded.
/// An unread value is NaN. 1 when the coin has a corroborated peak, 0 when it has trades but none, -1 for no trade, -2 bad input.
pub fn read(d: &[f64], l: &[i64], slot: usize, now: i64, out: &mut [f64]) -> i32 {
    let Some((dd, ll)) = coin(d, l, slot) else { return -2 };
    let Some(o) = out.get_mut(..8) else { return -2 };
    let o: &mut [f64; 8] = match o.try_into() { Ok(v) => v, Err(_) => return -2 };
    *o = [f64::NAN; 8];
    let (run, last) = (dd[1], dd[2]);
    if ll[4] > 0 && now >= ll[4] { o[2] = (now - ll[4]) as f64 / 60_000.0; }
    o[7] = ll[6] as f64;
    if ll[2] <= 0 || !(last > 0.0) { return -1; }
    o[3] = (now - ll[2]).max(0) as f64 / 1000.0;
    o[5] = last;
    if ll[3] > 0 { o[6] = (now - ll[3]).max(0) as f64 / 60_000.0; }
    if !(run > 0.0) { return 0; }
    let peak_at = if ll[0] > ll[1] { ll[0] } else { ll[1] };
    o[0] = last / run;
    o[1] = (now - peak_at).max(0) as f64 / 60_000.0;
    o[4] = run;
    1
}
