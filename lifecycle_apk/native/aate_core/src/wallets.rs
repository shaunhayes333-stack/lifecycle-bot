//! SmartMoney8756's coin-local churn classifier, with caller-owned scratch. No new trading rule.
//! Exact Kotlin reference: accumulate gross and signed SOL in print order, count each identified print,
//! classify only a wallet with >=6 prints and gross / abs(net) >50 (or exactly flat net).
//! Unknown wallet IDs never enter the table. No per-print allocation.
pub fn bump_wallets(wallet: &[i32], sol: &[f64], buy: &[u8], n: usize,
                    keys: &mut [i32], counts: &mut [i32], totals: &mut [f64], out: &mut [i32]) -> i32 {
    let cap = keys.len();
    if n > wallet.len() || n > sol.len() || n > buy.len() || n > out.len() ||
        cap == 0 || cap & (cap - 1) != 0 || n > cap / 2 || counts.len() < cap || totals.len() / 2 < cap { return -1; }
    for k in keys.iter_mut() { *k = -1; }
    let mask = cap - 1;
    for i in 0..n {
        let w = wallet[i];
        if w < 0 { continue; }
        let mut slot = (w as u32).wrapping_mul(0x9E37_79B9) as usize & mask;
        while keys[slot] != -1 && keys[slot] != w { slot = (slot + 1) & mask; }
        if keys[slot] == -1 {
            keys[slot] = w; counts[slot] = 0; totals[2 * slot] = 0.0; totals[2 * slot + 1] = 0.0;
        }
        let v = sol[i];
        counts[slot] += 1;
        totals[2 * slot] += v;
        totals[2 * slot + 1] += if buy[i] != 0 { v } else { -v };
    }
    let mut written = 0usize;
    for slot in 0..cap {
        if keys[slot] < 0 || counts[slot] < 6 { continue; }
        let net = totals[2 * slot + 1].abs();
        if net <= 0.0 || totals[2 * slot] / net > 50.0 {
            out[written] = keys[slot]; written += 1;
        }
    }
    written as i32
}
