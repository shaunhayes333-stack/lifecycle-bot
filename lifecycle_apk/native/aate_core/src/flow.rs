//! V5.0.9822 — each coin's last-minute buyer flow read straight from the coin's own print store (engine/market/BuyerFlow8666.kt
//! MintWindow: time-ordered primitive rows, no row object). The Kotlin keeps the rows; this reads them in place, once per question,
//! and answers both the live view and the research (learning) evidence in the same pass. Same order of operations as the Kotlin
//! it replaced (BuyerFlow8666.calculate, BuyerFlowEvidence9056.Builder.add), so every sum is the same to the bit.
//!
//! Row flags (the store's): 1 buy, 2 first-seen buyer, 4 signed swap, 8 source time known. `wid` is the store's wallet id per row,
//! 0 for no decoded wallet and negative for a blank one (never an identified buyer). Wallets are made dense here, in the caller's table, per call.

pub const WINDOW_MS: i64 = 60_000;
pub const FRESH_MS: i64 = 20_000;
pub const VIEW: usize = 13;
pub const EVIDENCE: usize = 14;
pub const OUT: usize = VIEW + EVIDENCE;

const BUY: u8 = 1;
const FIRST: u8 = 2;
const SIGNED: u8 = 4;
const TIMED: u8 = 8;

/// The dense slot of wallet `w` in an open-addressed table of `t.len() / 2` (key, slot) pairs, made on first sight (then `true`).
#[inline(always)]
fn dense(t: &mut [i32], w: i32, next: &mut usize) -> Option<(usize, bool)> {
    let cap = t.len() / 2;
    if cap == 0 || cap & (cap - 1) != 0 { return None; }
    let mask = cap - 1;
    let mut h = (w as u32).wrapping_mul(0x9E37_79B9) as usize & mask;
    let mut probes = 0;
    loop {
        let k = t[2 * h];
        if k == i32::MIN { t[2 * h] = w; t[2 * h + 1] = *next as i32; *next += 1; return Some((*next - 1, true)); }
        if k == w { return Some((t[2 * h + 1] as usize, false)); }
        h = (h + 1) & mask;
        probes += 1;
        if probes > cap { return None; }
    }
}

/// Writes the view into `out[..VIEW]` (and, with `timed_only`, the research evidence into `out[VIEW..]`) and returns 1; 0 when the
/// coin has no fresh view (the Kotlin's null); -1 on bad input. `timed_only` reads only rows whose source time is known, from
/// `min_age` 0, exactly as BuyerFlow8666.readForLearning9056 did; otherwise every row from `min_age` (the live read's skew).
#[allow(clippy::too_many_arguments)]
pub fn read(at: &[i64], sol: &[f64], wid: &[i32], flags: &[u8], n: usize, now: i64, min_age: i64, timed_only: bool,
            table: &mut [i32], scratch: &mut [f64], out: &mut [f64]) -> i32 {
    if at.len() < n || sol.len() < n || wid.len() < n || flags.len() < n || out.len() < OUT || table.len() < 4 { return -1; }
    let need: u8 = if timed_only { TIMED } else { 0 };
    let mut count = 0i64;
    let mut first = i64::MAX;
    let mut last = i64::MIN;
    let mut last_row = 0usize;
    let mut i = 0;
    while i < n {
        let a = now.wrapping_sub(at[i]);
        if flags[i] & need == need && a >= min_age && a <= WINDOW_MS && sol[i].is_finite() && sol[i] > 0.0 {
            count += 1;
            if at[i] < first { first = at[i]; }
            if at[i] > last { last = at[i]; last_row = i; }
        }
        i += 1;
    }
    if count == 0 || now.wrapping_sub(last) > FRESH_MS { return 0; }
    let mut j = 0;
    while j < table.len() { table[j] = i32::MIN; j += 2; }
    let mut slots = 0usize;
    let (mut distinct, mut repeat, mut newb, mut prior_count, mut buy15, mut buy_prev15) = (0i32, 0i32, 0i32, 0i32, 0i32, 0i32);
    let (mut total, mut bought, mut recent_vol, mut prior_vol, mut recent_net, mut prior_net, mut recent_bought, mut largest) =
        (0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64);
    i = 0;
    while i < n {
        let raw = now.wrapping_sub(at[i]);
        let s = sol[i];
        let f = flags[i];
        if f & need != need || !(raw >= min_age && raw <= WINDOW_MS) || !s.is_finite() || s <= 0.0 { i += 1; continue; }
        let age = if raw < 0 { 0 } else { raw };
        let buy = f & BUY != 0;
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
            let (d, fresh) = match dense(table, wid[i], &mut slots) { Some(d) => d, None => return -1 };
            let b = 3 * d;
            if b + 2 >= scratch.len() { return -1; }
            if fresh { scratch[b] = 0.0; scratch[b + 1] = 0.0; scratch[b + 2] = 0.0; }
            scratch[b] += 1.0;
            if wid[i] > 0 {
                if scratch[b] == 1.0 { distinct += 1; } else if scratch[b] == 2.0 { repeat += 1; }
                if age < 15_000 && f & FIRST != 0 && scratch[b + 1] == 0.0 { scratch[b + 1] = 1.0; newb += 1; }
            }
            if age < 15_000 { scratch[b + 2] += s; largest = super::jmax(largest, scratch[b + 2]); }
        }
        i += 1;
    }
    let mut span = now.wrapping_sub(first);
    if span < 15_000 { span = 15_000; }
    if span > WINDOW_MS { span = WINDOW_MS; }
    let sold = total - bought;
    let accel = if prior_count >= 2 && prior_vol > 0.0 {
        let v = (recent_vol / prior_vol - 1.0) * 200.0;
        if v < 0.0 { 0.0 } else if v > 100.0 { 100.0 } else { v }
    } else { f64::NAN };
    out[0] = last_row as f64;   // the row that holds the newest event: the caller reads its time, exact as a long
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
    if timed_only { evidence(at, sol, wid, flags, n, now, &mut out[VIEW..]); }
    1
}

/// BuyerFlowEvidence9056.Builder(cutoff = now).add over the timed rows in order, then the undated rows of the last minute.
/// out: rows, buys, identified buys, buys 15 s, identified buys 15 s, signed, the oldest's row, the newest's row (-1: none), buys 5 s, net 5 s, net 15 s,
/// net previous 15 s, undated rows, undated buys.
fn evidence(at: &[i64], sol: &[f64], wid: &[i32], flags: &[u8], n: usize, now: i64, out: &mut [f64]) {
    let (mut cnt, mut b, mut ids, mut b15, mut ids15, mut signed, mut b5) = (0i64, 0i64, 0i64, 0i64, 0i64, 0i64, 0i64);
    let (mut oldest, mut newest) = (i64::MAX, 0i64);
    let (mut oldest_row, mut newest_row) = (-1i64, -1i64);
    let (mut net5, mut net15, mut net_prev15) = (0.0f64, 0.0f64, 0.0f64);
    let (mut undated, mut undated_buy) = (0i64, 0i64);
    let mut i = 0;
    while i < n {
        let f = flags[i];
        let a = at[i];
        if f & TIMED == 0 {
            let age = now.wrapping_sub(a);
            if age >= 0 && age <= WINDOW_MS { undated += 1; if f & BUY != 0 { undated_buy += 1; } }
            i += 1; continue;
        }
        let s = sol[i];
        if now <= 0 || a <= 0 || a > now || now.wrapping_sub(a) > WINDOW_MS || !s.is_finite() || s <= 0.0 { i += 1; continue; }
        let age = now.wrapping_sub(a);
        let buy = f & BUY != 0;
        let net = if buy { s } else { -s };
        cnt += 1;
        if f & SIGNED != 0 { signed += 1; }
        if a < oldest { oldest = a; oldest_row = i as i64; }
        if a > newest { newest = a; newest_row = i as i64; }
        if buy { b += 1; if wid[i] > 0 { ids += 1; } }
        if age < 15_000 { net15 += net; if buy { b15 += 1; if wid[i] > 0 { ids15 += 1; } } } else if age < 30_000 { net_prev15 += net; }
        if age < 5_000 { net5 += net; if buy { b5 += 1; } }
        i += 1;
    }
    out[0] = cnt as f64; out[1] = b as f64; out[2] = ids as f64; out[3] = b15 as f64; out[4] = ids15 as f64; out[5] = signed as f64;
    out[6] = oldest_row as f64; out[7] = newest_row as f64; out[8] = b5 as f64;
    out[9] = net5; out[10] = net15; out[11] = net_prev15; out[12] = undated as f64; out[13] = undated_buy as f64;
}
