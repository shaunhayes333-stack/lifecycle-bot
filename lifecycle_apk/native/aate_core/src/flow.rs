//! V5.0.9814 — the coin's buyer flow over its last minute (engine/market/BuyerFlow8666.kt calculate), from rows the caller packs
//! in its own reused arrays: event ms, SOL, a dense wallet index (the caller's, per call), flags (1 buy, 2 first-seen buyer). Same
//! order of operations as the Kotlin; per-wallet totals live in the caller's scratch (3 doubles a wallet: buys, new-in-15s, 15 s SOL).

pub const WINDOW_MS: i64 = 60_000;
pub const FRESH_MS: i64 = 20_000;
pub const OUT: usize = 13;

#[inline(always)]
fn in_window(now: i64, at: i64, min_age: i64) -> bool { let a = now - at; a >= min_age && a <= WINDOW_MS }

/// Writes [OUT] values into `out` and returns 1, or 0 when the coin has no fresh view (the Kotlin's null), or -1 on bad input.
#[allow(clippy::too_many_arguments)]
pub fn calculate(at: &[i64], sol: &[f64], widx: &[i32], flags: &[u8], n: usize, identified: &[u8], k: usize,
                 scratch: &mut [f64], now: i64, min_age: i64, out: &mut [f64]) -> i32 {
    if at.len() < n || sol.len() < n || widx.len() < n || flags.len() < n || identified.len() < k || scratch.len() < 3 * k || out.len() < OUT { return -1; }
    let mut count = 0i64;
    let mut first = i64::MAX;
    let mut last = i64::MIN;
    let mut i = 0;
    while i < n {
        if in_window(now, at[i], min_age) && sol[i].is_finite() && sol[i] > 0.0 {
            count += 1;
            if at[i] < first { first = at[i]; }
            if at[i] > last { last = at[i]; }
        }
        i += 1;
    }
    if count == 0 || now - last > FRESH_MS { return 0; }
    let mut j = 0;
    while j < 3 * k { scratch[j] = 0.0; j += 1; }
    let (mut distinct, mut repeat, mut newb, mut prior_count, mut buy15, mut buy_prev15) = (0i32, 0i32, 0i32, 0i32, 0i32, 0i32);
    let (mut total, mut bought, mut recent_vol, mut prior_vol, mut recent_net, mut prior_net, mut recent_bought, mut largest) =
        (0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64);
    i = 0;
    while i < n {
        let raw = now - at[i];
        let s = sol[i];
        if !(raw >= min_age && raw <= WINDOW_MS) || !s.is_finite() || s <= 0.0 { i += 1; continue; }
        let age = if raw < 0 { 0 } else { raw };
        let buy = flags[i] & 1 != 0;
        total += s;
        if age < 15_000 {
            recent_vol += s;
            recent_net += if buy { s } else { -s };
            if buy { buy15 += 1; recent_bought += s; }
        } else if age <= 29_999 {
            prior_count += 1;
            prior_vol += s;
            prior_net += if buy { s } else { -s };
            if buy { buy_prev15 += 1; }
        }
        if buy {
            bought += s;
            let w = widx[i];
            if w < 0 || w as usize >= k { return -1; }
            let b = 3 * w as usize;
            scratch[b] += 1.0;
            if identified[w as usize] != 0 {
                if scratch[b] == 1.0 { distinct += 1; } else if scratch[b] == 2.0 { repeat += 1; }
                if age < 15_000 && flags[i] & 2 != 0 && scratch[b + 1] == 0.0 { scratch[b + 1] = 1.0; newb += 1; }
            }
            if age < 15_000 { scratch[b + 2] += s; largest = super::jmax(largest, scratch[b + 2]); }
        }
        i += 1;
    }
    let mut span = now - first;
    if span < 15_000 { span = 15_000; }
    if span > WINDOW_MS { span = WINDOW_MS; }
    let sold = total - bought;
    let accel = if prior_count >= 2 && prior_vol > 0.0 {
        let v = (recent_vol / prior_vol - 1.0) * 200.0;
        if v < 0.0 { 0.0 } else if v > 100.0 { 100.0 } else { v }
    } else { f64::NAN };
    out[0] = last as f64;
    out[1] = distinct as f64;
    out[2] = newb as f64;
    out[3] = distinct as f64 * 60_000.0 / span as f64;
    out[4] = if count >= 3 && total > 0.0 { bought / total * 100.0 } else { f64::NAN };
    out[5] = bought - sold;
    out[6] = buy15 as f64;
    out[7] = buy_prev15 as f64;
    out[8] = repeat as f64;
    out[9] = count as f64;
    out[10] = accel;
    out[11] = if newb >= 2 && prior_count >= 2 && prior_net > 0.0 && recent_net > 0.0 && largest <= recent_bought * 0.5 { 1.0 } else { 0.0 };
    out[12] = 0.0;
    1
}
