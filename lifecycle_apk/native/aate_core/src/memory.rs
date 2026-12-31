//! V5.0.9987 (R409) — the winner memory's match (engine/truth/WinnerMemory9987.kt match9987). Owner, 31 Dec 2026: "bro every
//! winner the bot ever made needs to go in the list", then "build it in rust obviously" and "turn it on but the tokens still go to
//! probation or the watchlist like normal to ensure we actually buy into winners".
//!
//! Each row is one closed position the bot traded: its fingerprint at the buy (FACTS doubles, NaN = not read), the close time
//! (ms), its realised return (%) and its coin's key. A query is compared coin by coin; nothing is averaged. A fact counts only
//! when both sides read it; the distance is the root of the mean squared difference over the shared facts; no shared fact is
//! infinitely far. Rows of the query's own coin, rows closed after `now` and rows without a return are skipped.
//!
//! The verdict, in order:
//!  - REFUSE (3) when two different losing coins stand within NEAR of the query and each is MARGIN times nearer than the nearest
//!    winning coin. One losing look-alike never refuses: on the saved buy reads 3d2rAL's nearest coin was a loser (oldpoor).
//!  - SIZE_UP (2) when two winning coins stand within NEAR and each is MARGIN times nearer than the nearest losing coin.
//!  - RANK_UP (1) when one such winning coin does.
//!  - BUY (0) otherwise.
//! `out` receives the verdict, then the row indices of the (up to) two coins that decided it, nearest first (-1 = none).

pub const FACTS: usize = 14;
pub const ROW: usize = FACTS + 3;   // the facts, then the close time (ms), the return (%) and the coin's key
pub const NEAR: f64 = 0.75;
pub const MARGIN: f64 = 2.0;
pub const BUY: i32 = 0;
pub const RANK_UP: i32 = 1;
pub const SIZE_UP: i32 = 2;
pub const REFUSE: i32 = 3;

#[inline(always)]
pub fn distance(a: &[f64], b: &[f64]) -> f64 {
    let mut sum = 0.0f64;
    let mut n = 0u32;
    let mut i = 0;
    while i < FACTS {
        let (x, y) = (a[i], b[i]);
        if x.is_finite() && y.is_finite() { let d = x - y; sum += d * d; n += 1; }
        i += 1;
    }
    if n == 0 { f64::INFINITY } else { super::sqrt(sum / n as f64) }
}

/// The two nearest of one side kept in order: distance, then the newer close, then the earlier row.
struct Two { d: [f64; 2], at: [f64; 2], i: [i32; 2], key: [f64; 2], m: usize }

impl Two {
    const fn new() -> Two { Two { d: [f64::INFINITY; 2], at: [0.0; 2], i: [-1; 2], key: [f64::NAN; 2], m: 0 } }
    #[inline(always)]
    fn before(d: f64, at: f64, i: i32, d2: f64, at2: f64, i2: i32) -> bool {
        if d < d2 { return true; }
        if d > d2 { return false; }
        if at > at2 { return true; }
        if at < at2 { return false; }
        i < i2
    }
    /// A coin enters once, at its nearest row: a second row of a coin already kept only moves that coin nearer.
    fn offer(&mut self, d: f64, at: f64, i: i32, key: f64) {
        let mut j = 0;
        while j < self.m {
            if self.key[j] == key {
                if Two::before(d, at, i, self.d[j], self.at[j], self.i[j]) { self.d[j] = d; self.at[j] = at; self.i[j] = i; self.sort(); }
                return;
            }
            j += 1;
        }
        if self.m < 2 { self.d[self.m] = d; self.at[self.m] = at; self.i[self.m] = i; self.key[self.m] = key; self.m += 1; self.sort(); return; }
        if Two::before(d, at, i, self.d[1], self.at[1], self.i[1]) { self.d[1] = d; self.at[1] = at; self.i[1] = i; self.key[1] = key; self.sort(); }
    }
    fn sort(&mut self) {
        if self.m == 2 && Two::before(self.d[1], self.at[1], self.i[1], self.d[0], self.at[0], self.i[0]) {
            self.d.swap(0, 1); self.at.swap(0, 1); self.i.swap(0, 1); self.key.swap(0, 1);
        }
    }
    fn nearest(&self) -> f64 { if self.m == 0 { f64::INFINITY } else { self.d[0] } }
    /// How many of the kept coins stand within NEAR and MARGIN times nearer than `other`.
    fn close(&self, other: f64) -> usize {
        let mut c = 0;
        let mut j = 0;
        while j < self.m { if self.d[j] <= NEAR && self.d[j] * MARGIN < other { c += 1; } j += 1; }
        c
    }
}

/// The verdict for `q` (FACTS doubles, coin key `key`) against `n` rows of ROW doubles closed at or before `now`: 0 with `out`
/// written ([verdict, row, row]), or -1 on bad input.
pub fn decide(q: &[f64], key: f64, rows: &[f64], n: usize, now: f64, out: &mut [i32]) -> i32 {
    if q.len() < FACTS || rows.len() < n * ROW || out.len() < 3 { return -1; }
    let mut won = Two::new();
    let mut lost = Two::new();
    let mut r = 0;
    while r < n {
        let row = &rows[r * ROW..r * ROW + ROW];
        let (at, ret, k) = (row[FACTS], row[FACTS + 1], row[FACTS + 2]);
        if at <= now && ret.is_finite() && k != key {
            let d = distance(q, &row[..FACTS]);
            if d.is_finite() { if ret > 0.0 { won.offer(d, at, r as i32, k) } else { lost.offer(d, at, r as i32, k) } }
        }
        r += 1;
    }
    out[1] = -1; out[2] = -1;
    if lost.close(won.nearest()) >= 2 { out[0] = REFUSE; out[1] = lost.i[0]; out[2] = lost.i[1]; return 0; }
    let w = won.close(lost.nearest());
    if w >= 2 { out[0] = SIZE_UP; out[1] = won.i[0]; out[2] = won.i[1]; return 0; }
    if w == 1 { out[0] = RANK_UP; out[1] = won.i[0]; return 0; }   // the nearer of the two is the close one
    out[0] = BUY;
    0
}
