//! V3 coin window: exact chronological 30s bars and per-coin p90 SOL sizes.
//! Input is a caller-owned snapshot already selected by the existing venue rule.
const BARS: usize = 30;
const BAR_MS: i64 = 30_000;
const WINDOW_MS: i64 = BARS as i64 * BAR_MS;
const MAX_PRINTS: usize = 800;
const COLS: usize = 7;
pub const OUTPUT_WORDS: usize = COLS * BARS + 2;

#[inline(always)]
fn row_valid(r: &[i64]) -> bool {
    let px = f64::from_bits(r[1] as u64);
    let sol = f64::from_bits(r[2] as u64);
    (0..WINDOW_MS).contains(&r[0]) && px.is_finite() && px > 0.0 && sol.is_finite() && sol >= 0.0
}
/// Returns 0 for no usable window, 1..30 for the bar count, -1 on an invalid contract.
/// Rows: offset from first window boundary, price bits, SOL bits, 0/1 side.
/// Output column stride 30: high low close buy sell whaleBuy whaleSell; two trailer words.
pub fn fold(input: &[i64], n: usize, sizes: &mut [f64], out: &mut [f64]) -> i32 {
    if n > MAX_PRINTS || input.len() < n * 4 || sizes.len() < n || out.len() < OUTPUT_WORDS {
        return -1;
    }
    let mut count = 0usize;
    let mut first = BARS;
    let mut previous = i64::MIN;
    for r in input[..n * 4].chunks_exact(4) {
        if !row_valid(r) { continue; }
        // Never reorder ties or fabricate chronology. Kotlin can sort an unordered source;
        // this particular in-app ring snapshot is already sorted in insertion order for ties.
        if r[0] < previous || !(0..=1).contains(&r[3]) { return -1; }
        previous = r[0];
        if count == 0 { first = (r[0] / BAR_MS) as usize; }
        sizes[count] = f64::from_bits(r[2] as u64);
        count += 1;
    }
    if count == 0 { return 0; }
    // Kotlin's list sorting uses Java total order; p90 selection is equivalent, without a full sort.
    let kth = (count - 1) * 9 / 10;
    let (_, p90, _) = sizes[..count].select_nth_unstable_by(kth, |a, b| a.total_cmp(b));
    let whale = if *p90 > 0.5 { *p90 } else { 0.5 };
    let len = BARS - first;
    out[..3 * BARS].fill(f64::NAN);
    out[3 * BARS..COLS * BARS].fill(0.0);
    for r in input[..n * 4].chunks_exact(4) {
        if !row_valid(r) { continue; }
        let i = (r[0] / BAR_MS) as usize - first;
        let px = f64::from_bits(r[1] as u64);
        let sol = f64::from_bits(r[2] as u64);
        out[i] = if out[i].is_nan() || px > out[i] { px } else { out[i] };
        out[BARS + i] = if out[BARS + i].is_nan() || px < out[BARS + i] { px } else { out[BARS + i] };
        out[2 * BARS + i] = px;
        let side = if r[3] == 1 { 0 } else { 1 };
        out[(3 + side) * BARS + i] += sol;
        if sol >= whale { out[(5 + side) * BARS + i] += sol; }
    }
    let mut traded = 0usize;
    for i in 0..len {
        let close = out[2 * BARS + i];
        if close.is_nan() {
            if i == 0 { return -1; }
            let previous = out[2 * BARS + i - 1];
            out[i] = previous;
            out[BARS + i] = previous;
            out[2 * BARS + i] = previous;
        } else { traded += 1; }
    }
    out[COLS * BARS] = traded as f64;
    out[COLS * BARS + 1] = whale;
    if traded < 5 { 0 } else { len as i32 }
}
