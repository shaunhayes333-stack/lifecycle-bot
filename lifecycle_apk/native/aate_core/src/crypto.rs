//! Deterministic numeric work for the crypto scanners. All observations and permissions stay in Kotlin.
use super::{c_void, words, Env};

// 3 signed keys per row, then n result indices. The final key makes ties stable without allocating a merge buffer.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_cryptoRank9774(
    env: Env, _c: *mut c_void, work: *mut c_void, n: i32,
) -> i32 {
    let Some(w) = (unsafe { words::<i32>(env, work) }) else { return -1 };
    if n < 1 || n as usize > w.len() / 4 { return -1; }
    let (keys, tail) = w.split_at_mut(3 * n as usize);
    let order = &mut tail[..n as usize];
    for (i, slot) in order.iter_mut().enumerate() { *slot = i as i32; }
    order.sort_unstable_by(|&i, &j| {
        let (a, b) = (3 * i as usize, 3 * j as usize);
        keys[b].cmp(&keys[a])
            .then_with(|| keys[b + 1].cmp(&keys[a + 1]))
            .then_with(|| keys[b + 2].cmp(&keys[a + 2]))
            .then_with(|| i.cmp(&j))
    });
    n
}

// Wilder smoothing and cold-start interpolation in the reference's exact operation order.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_cryptoRsi9774(
    env: Env, _c: *mut c_void, work: *mut c_void, n: i32, period: i32,
) -> f64 {
    let Some(w) = (unsafe { words::<f64>(env, work) }) else { return f64::NAN };
    if period < 1 || period > n / 2 || n as usize > w.len() { return f64::NAN; }
    let x = &w[..n as usize];
    let p = period as usize;
    let (mut gain, mut loss) = (0.0, 0.0);
    for i in 1..=p {
        let d = x[i] - x[i - 1];
        if d > 0.0 { gain += d; } else { loss -= d; }
    }
    let k = period as f64;
    gain /= k;
    loss /= k;
    for i in p + 1..x.len() {
        let d = x[i] - x[i - 1];
        gain = (gain * (k - 1.0) + if d > 0.0 { d } else { 0.0 }) / k;
        loss = (loss * (k - 1.0) + if d < 0.0 { -d } else { 0.0 }) / k;
    }
    if gain == 0.0 && loss == 0.0 { return 50.0; }
    let confidence = (n as f64 / (k * 3.0)).min(1.0);
    if loss == 0.0 { return 50.0 + 45.0 * confidence; }
    if gain == 0.0 { return 50.0 - 45.0 * confidence; }
    (100.0 - 100.0 / (1.0 + gain / loss)).clamp(5.0, 95.0)
}

// MACD(12,26,9). Seed each EMA on its own first window. Keep only the two latest aligned points.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_cryptoMacd9774(
    env: Env, _c: *mut c_void, work: *mut c_void, n: i32,
) -> i32 {
    let Some(w) = (unsafe { words::<f64>(env, work) }) else { return -1 };
    if n < 26 || n as usize > w.len() { return -1; }
    let x = &w[..n as usize];
    let seed = |p: usize| x[..p].iter().fold(0.0, |s, v| s + v) / p as f64;
    let (mut fast, mut slow) = (seed(12), seed(26));
    let (mut m0, mut m1, mut s0, mut s1) = (0.0, 0.0, 0.0, 0.0);
    for (i, &v) in x.iter().enumerate().skip(12) {
        fast = (v - fast) * (2.0 / 13.0) + fast;
        if i < 25 { continue; }
        if i > 25 { slow = (v - slow) * (2.0 / 27.0) + slow; }
        m0 = m1;
        m1 = fast - slow;
        if i < 34 {
            s1 += m1;
            if i == 33 { s1 /= 9.0; }
        } else {
            s0 = s1;
            s1 = (m1 - s1) * (2.0 / 10.0) + s1;
        }
    }
    // Codes are explicit on both sides. Without two signal points only the MACD line's sign counts.
    if n < 35 { s1 = 0.0; }
    if n >= 35 && m1 > s1 && m0 <= s0 { 1 }
    else if n >= 35 && m1 < s1 && m0 >= s0 { 2 }
    else if m1 > s1 { 3 }
    else if m1 < s1 { 4 }
    else { 0 }
}
