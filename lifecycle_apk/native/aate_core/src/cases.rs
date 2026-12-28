//! V5.0.9811 (R272) — the case book's nearest named coins (engine/truth/CaseBook9794.kt nearest9794), computed here from arrays the
//! book packs off the trading loop. Same order of operations as the Kotlin: per fact, only when both sides read it, the squared
//! difference; their sum from 0.0 in order, over their count, square-rooted; no shared fact is infinitely far. The K nearest by
//! distance, then the newer close, then the earlier row (a stable sort's first K).

pub const FACTS: usize = 5;
pub const ROW: usize = FACTS + 1; // the five facts as the book stores them, then the close time (ms) as a double
pub const K_MAX: usize = 8;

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

#[inline(always)]
fn before(d: f64, at: f64, i: usize, d2: f64, at2: f64, i2: usize) -> bool {
    if d < d2 { return true; }
    if d > d2 { return false; }
    if at > at2 { return true; }
    if at < at2 { return false; }
    i < i2
}

/// The row indices of the `k` nearest rows of `rows` (n rows of ROW words) to `q` closed at or before `now`, nearest first,
/// written into `out`; the count written.
pub fn nearest(q: &[f64], rows: &[f64], n: usize, now: f64, k: usize, out: &mut [i32]) -> i32 {
    let k = if k > K_MAX { K_MAX } else { k };
    if q.len() < FACTS || rows.len() < n * ROW || out.len() < k || k == 0 { return -1; }
    let mut bd = [0.0f64; K_MAX];
    let mut ba = [0.0f64; K_MAX];
    let mut bi = [0usize; K_MAX];
    let mut m = 0usize;
    let mut r = 0;
    while r < n {
        let row = &rows[r * ROW..r * ROW + ROW];
        let at = row[FACTS];
        if at <= now {
            let d = distance(q, &row[..FACTS]);
            let mut pos = m;
            while pos > 0 && before(d, at, r, bd[pos - 1], ba[pos - 1], bi[pos - 1]) { pos -= 1; }
            if pos < k {
                let mut j = if m < k { m } else { k - 1 };
                while j > pos { bd[j] = bd[j - 1]; ba[j] = ba[j - 1]; bi[j] = bi[j - 1]; j -= 1; }
                bd[pos] = d; ba[pos] = at; bi[pos] = r;
                if m < k { m += 1; }
            }
        }
        r += 1;
    }
    let mut j = 0;
    while j < m { out[j] = bi[j] as i32; j += 1; }
    m as i32
}
