//! V5.0.9926 — the Cortex's read of one coin, from that coin's own executed trades and nothing else (engine/truth/CoinCortex9926.kt).
//! No lane record, no other coin, no pooled mean: what this coin's buyers and sellers did up to `now`, read the way a trader reads
//! a pump.fun chart: where it is against its own high and how old that high is, which way it moved over 30 s, 2 min and 10 min,
//! who is buying (SOL share, distinct and brand-new buyers), whether the first buyers are selling into it, and whether the tape
//! is speeding up or drying out. The rows are the caller's (oldest first, chain time); nothing is allocated and nothing panics.
//!
//! Wallets come in as the caller's ids (0 for none). They are made dense here, in order of first appearance, in the caller's
//! table (2 * cap i32, cap a power of two, filled with i32::MIN), with one flag byte per wallet in the caller's `first_buy`.

pub const OUT: usize = 19;
/// A high needs the coin's own trades in two different slots of this length (CoinRecord9909's and CoinLife9603's rule).
pub const SLOT_MS: i64 = 5_000;
/// The first buyers whose selling is read as the launch's own supply coming back.
pub const EARLY_WALLETS: usize = 20;

pub const THIN: i32 = 0;
pub const BUILDING: i32 = 1;
pub const NEUTRAL: i32 = 2;
pub const DISTRIBUTING: i32 = 3;
pub const FADED: i32 = 4;

#[inline(always)]
fn slot_of(at: i64) -> i64 { (at as f64 / SLOT_MS as f64) as i64 }

#[inline(always)]
fn dense(t: &mut [i32], w: i32, next: &mut usize) -> Option<(usize, bool)> {
    let cap = t.len() / 2;
    if cap == 0 || cap & (cap - 1) != 0 { return None; }
    let mask = cap - 1;
    let mut h = (w as u32).wrapping_mul(0x9E37_79B9) as usize & mask;
    let mut probes = 0;
    loop {
        let k = *t.get(2 * h)?;
        if k == i32::MIN {
            *t.get_mut(2 * h)? = w; *t.get_mut(2 * h + 1)? = *next as i32; *next += 1;
            return Some((*next - 1, true));
        }
        if k == w { return Some((*t.get(2 * h + 1)? as usize, false)); }
        h = (h + 1) & mask;
        probes += 1;
        if probes > cap { return None; }
    }
}

/// The coin's read at `now` into `out[..OUT]` (NaN where unread):
///   0 trades at or before now, 1 s since its first trade, 2 s since its newest, 3 newest price,
///   4 its corroborated high (below), 5 that high's age in s (the later of its two slots), 6 newest / high,
///   7 move over 30 s, 8 over 120 s, 9 over 600 s (newest / last price at or before then, minus 1),
///   10 buy share of SOL over 60 s, 11 over 300 s, 12 distinct buyers over 300 s, 13 brand-new buyers over 120 s
///   (wallets whose first trade on this coin is a buy in that window), 14 share of the 300 s sell SOL sold by the coin's
///   first EARLY_WALLETS wallets that opened with a buy, 15 trades a minute over 120 s, 16 trades in the last 120 s over
///   the 120 s before (at least 1 below), 17 SOL traded over 300 s, 18 move over 300 s, or since its first trade when
///   it has traded under 300 s and 3+ times (V5.0.9943: the lanes' own-trade 5 minute change).
/// The high is the top of the coin's best slot when another slot traded within 2 % of it, else the top of its second-best slot:
/// one trade, or one 5 s burst, never sets the high on its own. Returns the verdict (THIN .. FADED), or -1 on bad input.
#[allow(clippy::too_many_arguments)]
pub fn read(at: &[i64], px: &[f64], sol: &[f64], buy: &[u8], wid: &[i32], n: usize, now: i64,
            table: &mut [i32], first_buy: &mut [u8], out: &mut [f64]) -> i32 {
    if at.len() < n || px.len() < n || sol.len() < n || buy.len() < n || wid.len() < n || out.len() < OUT { return -1; }
    read_by(n, |i| (at[i], px[i], sol[i], buy[i] == 1, wid[i]), now, table, first_buy, out)
}

/// V5.0.9958 — the same read over any `n` rows the caller hands out by index, oldest first (`get(i)`: chain ms, price, SOL, buy,
/// wallet id). [read] gives it the caller's arrays; [ring_read] gives it a coin's ring in the trade ring, sorted by time.
#[allow(clippy::too_many_arguments)]
pub fn read_by<F: Fn(usize) -> (i64, f64, f64, bool, i32)>(n: usize, get: F, now: i64,
            table: &mut [i32], first_buy: &mut [u8], out: &mut [f64]) -> i32 {
    if out.len() < OUT { return -1; }
    let cap = table.len() / 2;
    if cap == 0 || cap & (cap - 1) != 0 || first_buy.len() < cap { return -1; }
    for v in out.iter_mut().take(OUT) { *v = f64::NAN; }
    let mut next = 0usize;
    let (mut count, mut first_at, mut newest_at, mut newest_px) = (0i64, i64::MAX, i64::MIN, f64::NAN);
    let mut first_px = f64::NAN;
    // best and second-best 5 s slots: (top price, its time, slot)
    let (mut b_px, mut b_at, mut b_slot) = (0.0f64, 0i64, i64::MIN);
    let (mut r_px, mut r_at, mut r_slot) = (0.0f64, 0i64, i64::MIN);
    let mut before = [f64::NAN; 4];
    let ago = [30_000i64, 120_000, 600_000, 300_000];
    let (mut buy60, mut all60, mut buy300, mut all300, mut sell300, mut early_sell300) = (0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    let (mut buyers300, mut new120, mut last120, mut prev120) = (0i64, 0i64, 0i64, 0i64);
    // first_buy per dense wallet: bit 0 its first trade on this coin was a buy, bit 1 already counted as a 300 s buyer
    let mut i = 0usize;
    while i < n {
        let (t, p, s, b, w) = get(i);
        i += 1;
        if t > now || t <= 0 || !(p.is_finite() && p > 0.0) { continue; }
        count += 1;
        if t < first_at { first_at = t; first_px = p; }
        if t > newest_at || (t == newest_at && p > newest_px) { newest_at = t; newest_px = p; }
        let sl = slot_of(t);
        if sl == b_slot { if p >= b_px { b_px = p; b_at = t; } }
        else if p > b_px { if b_px > 0.0 { r_px = b_px; r_at = b_at; r_slot = b_slot; } b_px = p; b_at = t; b_slot = sl; }
        else if sl == r_slot { if p >= r_px { r_px = p; r_at = t; } }
        else if p > r_px { r_px = p; r_at = t; r_slot = sl; }
        for k in 0..4 { if t <= now - ago[k] { before[k] = p; } }
        let age = now - t;
        let sv = if s.is_finite() && s > 0.0 { s } else { 0.0 };
        let mut d: Option<usize> = None;
        let mut fresh = false;
        if w != 0 {
            if let Some((slot, new)) = dense(table, w, &mut next) {
                if new { if let Some(f) = first_buy.get_mut(slot) { *f = if b { 1 } else { 0 }; } }
                d = Some(slot); fresh = new;
            }
        }
        if age <= 60_000 { all60 += sv; if b { buy60 += sv; } }
        if age <= 300_000 {
            all300 += sv;
            if b {
                buy300 += sv;
                if let Some(slot) = d {
                    if let Some(f) = first_buy.get_mut(slot) { if *f & 2 == 0 { *f |= 2; buyers300 += 1; } }
                }
            } else {
                sell300 += sv;
                if let Some(slot) = d {
                    if slot < EARLY_WALLETS && first_buy.get(slot).map(|f| f & 1 == 1).unwrap_or(false) { early_sell300 += sv; }
                }
            }
        }
        if age <= 120_000 { last120 += 1; if b && fresh { new120 += 1; } }
        else if age <= 240_000 { prev120 += 1; }
    }
    if count == 0 { return THIN; }
    out[0] = count as f64;
    out[1] = (now - first_at) as f64 / 1_000.0;
    out[2] = (now - newest_at) as f64 / 1_000.0;
    out[3] = newest_px;
    if r_px > 0.0 {
        let (hp, ha) = if r_px >= b_px * 0.98 { (b_px, b_at.max(r_at)) } else { (r_px, r_at) };
        out[4] = hp; out[5] = (now - ha) as f64 / 1_000.0; out[6] = newest_px / hp;
    }
    for k in 0..3 { if before[k] > 0.0 { out[7 + k] = newest_px / before[k] - 1.0; } }
    if all60 > 0.0 { out[10] = buy60 / all60; }
    if all300 > 0.0 { out[11] = buy300 / all300; }
    out[12] = buyers300 as f64;
    out[13] = new120 as f64;
    if sell300 > 0.0 { out[14] = early_sell300 / sell300; }
    out[15] = last120 as f64 / 2.0;
    out[16] = last120 as f64 / (prev120.max(1)) as f64;
    out[17] = all300;
    if before[3] > 0.0 { out[18] = newest_px / before[3] - 1.0; }
    else if count >= 3 && first_px > 0.0 { out[18] = newest_px / first_px - 1.0; }
    verdict(out)
}

/// The coin's state from its own read (pure; the Kotlin reference is CoinCortex9926.verdict9926):
/// THIN under 8 trades or under 20 s of its own tape; FADED at 0.60 or less of a high 10+ min old; DISTRIBUTING when sellers hold
/// the last 5 min (buy share under 0.40) and the first buyers sold half of it or the tape is falling over 2 min; BUILDING when
/// it is rising over 2 min, buyers hold the last minute (0.55+), 3+ brand-new buyers came in 2 min and it is within 0.80 of its
/// own high; else NEUTRAL.
pub fn verdict(o: &[f64]) -> i32 {
    let g = |k: usize| o.get(k).copied().unwrap_or(f64::NAN);
    if !(g(0) >= 8.0) || !(g(1) >= 20.0) { return THIN; }
    if g(6) <= 0.60 && g(5) >= 600.0 { return FADED; }
    if g(11) < 0.40 && (g(14) >= 0.50 || g(8) < 0.0) { return DISTRIBUTING; }
    if g(8) > 0.0 && g(10) >= 0.55 && g(13) >= 3.0 && !(g(6) < 0.80) { return BUILDING; }
    NEUTRAL
}

/// Words a trade takes in the trade ring (TradeRing9958.kt): chain ms; the price's f64 bits; the SOL's f32 bits in the low half and
/// in the high half the wallet's 31-bit id with bit 63 set for a buy; the trade's own key (signature and side), read by Kotlin only.
pub const RING_STRIDE: usize = 4;
/// The most trades one coin holds in the ring (and so the widest sort here).
pub const RING_MAX: usize = 16_384;
const SEQ_BITS: u32 = 14;

/// V5.0.9958 (R618) — the Cortex's read of one coin from its run in the trade ring: `words` is one size class's block, the coin's
/// `count` trades at word `base` in no order. The ones at or after `from` (chain ms) are put in time order (ties by slot) in the
/// caller's `keys` (at least `count` i64), then read as [read] reads its rows. Returns the verdict, -1 on bad input.
#[allow(clippy::too_many_arguments)]
pub fn ring_read(words: &[u64], base: usize, count: usize, from: i64, now: i64, keys: &mut [i64],
                 table: &mut [i32], first_buy: &mut [u8], out: &mut [f64]) -> i32 {
    if count > RING_MAX || keys.len() < count { return -1; }
    let end = match count.checked_mul(RING_STRIDE).and_then(|w| base.checked_add(w)) { Some(e) => e, None => return -1 };
    if end > words.len() { return -1; }
    let mut m = 0usize;
    for slot in 0..count {
        let t = words.get(base + slot * RING_STRIDE).copied().unwrap_or(0) as i64;
        if t <= 0 || t < from || t >= (1i64 << (63 - SEQ_BITS)) { continue; }
        if let Some(k) = keys.get_mut(m) { *k = (t << SEQ_BITS) | slot as i64; m += 1; }
    }
    let sorted = match keys.get_mut(..m) { Some(k) => k, None => return -1 };
    heap_sort(sorted);
    let ks: &[i64] = sorted;
    read_by(m, |i| {
        let slot = (ks.get(i).copied().unwrap_or(0) & ((1i64 << SEQ_BITS) - 1)) as usize;
        let w = base + slot * RING_STRIDE;
        let t = words.get(w).copied().unwrap_or(0) as i64;
        let p = f64::from_bits(words.get(w + 1).copied().unwrap_or(0));
        let x = words.get(w + 2).copied().unwrap_or(0);
        let s = f32::from_bits((x & 0xFFFF_FFFF) as u32) as f64;
        let b = (x >> 63) & 1 == 1;
        let id = ((x >> 32) & 0x7FFF_FFFF) as i32;
        (t, p, s, b, id)
    }, now, table, first_buy, out)
}

/// In-place ascending heap sort (no allocation, no recursion).
fn heap_sort(a: &mut [i64]) {
    let n = a.len();
    if n < 2 { return; }
    let mut i = n / 2;
    while i > 0 { i -= 1; sift(a, i, n); }
    let mut end = n;
    while end > 1 { end -= 1; a.swap(0, end); sift(a, 0, end); }   // swap indices are < n: never out of range
}

fn sift(a: &mut [i64], mut root: usize, end: usize) {
    let end = end.min(a.len());
    loop {
        let l = 2 * root + 1;
        if l >= end { return; }
        let r = l + 1;
        let (vl, vr) = (a.get(l).copied().unwrap_or(i64::MIN), a.get(r).copied().unwrap_or(i64::MIN));
        let c = if r < end && vr > vl { r } else { l };
        if a.get(c).copied().unwrap_or(i64::MIN) <= a.get(root).copied().unwrap_or(i64::MAX) { return; }
        a.swap(root, c);
        root = c;
    }
}

/// Words of one minute bar written by [ring_bars]: minute start (ms), the coin's venue index, open, high, low, close (f64 bits,
/// SOL per token), SOL traded (f64 bits), the last trade's own key (TradeRing's fourth word).
pub const BAR_WORDS: usize = 8;
const MINUTE: i64 = 60_000;

/// V5.0.9959 (R619) — the coin's closed one-minute bars in [start, end) from its run in the trade ring, as TapeCandles9291's SQL
/// built them: only trades with a venue (index 1..127 in the key word's bits 1..7), SOL above 0 and a price above 0; open and close
/// by chain time (ties by slot); a minute that traded on two venues is written with venue 0 and no prices (the caller drops it,
/// and no quiet minute is carried across it). Returns the bars written to `out`, or -1.
pub fn ring_bars(words: &[u64], base: usize, count: usize, start: i64, end: i64, keys: &mut [i64], out: &mut [u64]) -> i32 {
    if count > RING_MAX || keys.len() < count || end <= start { return -1; }
    let last = match count.checked_mul(RING_STRIDE).and_then(|w| base.checked_add(w)) { Some(e) => e, None => return -1 };
    if last > words.len() { return -1; }
    let mut m = 0usize;
    for slot in 0..count {
        let w = base + slot * RING_STRIDE;
        let t = words.get(w).copied().unwrap_or(0) as i64;
        if t < start || t >= end || t <= 0 || t >= (1i64 << (63 - SEQ_BITS)) { continue; }
        if let Some(k) = keys.get_mut(m) { *k = (t << SEQ_BITS) | slot as i64; m += 1; }
    }
    let sorted = match keys.get_mut(..m) { Some(k) => k, None => return -1 };
    heap_sort(sorted);
    let cap = out.len() / BAR_WORDS;
    let mut n = 0usize;
    let mut cur: i64 = i64::MIN; let mut venue = 0u64; let mut mixed = false;
    let (mut o, mut h, mut l, mut c, mut v) = (0.0f64, 0.0f64, 0.0f64, 0.0f64, 0.0f64);
    let mut last_key = 0u64;
    let mut flush = |n: &mut usize, cur: i64, venue: u64, mixed: bool, o: f64, h: f64, l: f64, c: f64, v: f64, k: u64| {
        if cur == i64::MIN || *n >= cap { return; }
        let b = *n * BAR_WORDS;
        let row = if mixed { [cur as u64, 0, 0, 0, 0, 0, 0, 0] } else { [cur as u64, venue, o.to_bits(), h.to_bits(), l.to_bits(), c.to_bits(), v.to_bits(), k] };
        for (i, x) in row.iter().enumerate() { if let Some(d) = out.get_mut(b + i) { *d = *x; } }
        *n += 1;
    };
    for &key in sorted.iter() {
        let slot = (key & ((1i64 << SEQ_BITS) - 1)) as usize;
        let w = base + slot * RING_STRIDE;
        let t = words.get(w).copied().unwrap_or(0) as i64;
        let p = f64::from_bits(words.get(w + 1).copied().unwrap_or(0));
        let x = words.get(w + 2).copied().unwrap_or(0);
        let s = f32::from_bits((x & 0xFFFF_FFFF) as u32) as f64;
        let k = words.get(w + 3).copied().unwrap_or(0);
        let ven = (k >> 1) & 0x7F;
        if ven == 0 || !(s > 0.0) || !(p > 0.0) || !p.is_finite() { continue; }
        let minute = t / MINUTE * MINUTE;
        if minute != cur {
            flush(&mut n, cur, venue, mixed, o, h, l, c, v, last_key);
            cur = minute; venue = ven; mixed = false; o = p; h = p; l = p; v = 0.0;
        } else if ven != venue { mixed = true; }
        if p > h { h = p; }
        if p < l { l = p; }
        c = p; v += s; last_key = k;
    }
    flush(&mut n, cur, venue, mixed, o, h, l, c, v, last_key);
    n as i32
}
