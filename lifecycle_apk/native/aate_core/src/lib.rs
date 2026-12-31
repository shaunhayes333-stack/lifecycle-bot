//! AATE native core. No runtime, no allocation, no libc: every buffer belongs to the caller and no
//! Java object is made. Nothing here decides a trade; it computes the numbers engine/truth/RunnerHunter9230.kt computes, in the
//! same order of operations, so the two can be compared bit for bit (engine/truth/NativeHunter9765.kt does so on the phone).
#![no_std]

use core::ffi::c_void;

mod chain;
mod copies;
mod corpus;
mod coin_read;
mod coin_window;
mod curve;
mod flow;
mod fuel;
mod life;
mod mem;
mod memory;
mod rows;
mod slim;
mod trees;
mod wallets;
mod report_copy;

#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! { loop {} }

/// V5.0.9968 — rustc 1.100's 32-bit ARM core leaves its unwind tables naming this; with panic = "abort" nothing unwinds, so
/// it is never called. Defined here so the phone has nothing left to supply (build.sh's check).
#[cfg(target_arch = "arm")]
#[no_mangle]
pub extern "C" fn rust_eh_personality() {}

type Env = *mut *const [usize; 232];
const GET_DIRECT_BUFFER_ADDRESS: usize = 230;
const GET_DIRECT_BUFFER_CAPACITY: usize = 231;

/// The caller's direct buffer as words of T, or None when it is not direct or not aligned.
unsafe fn words<'a, T>(env: Env, buf: *mut c_void) -> Option<&'a mut [T]> {
    let w = core::mem::size_of::<T>();
    if env.is_null() || buf.is_null() { return None; }
    let table = &**env;
    let addr: extern "system" fn(Env, *mut c_void) -> *mut c_void = core::mem::transmute(table[GET_DIRECT_BUFFER_ADDRESS]);
    let cap: extern "system" fn(Env, *mut c_void) -> i64 = core::mem::transmute(table[GET_DIRECT_BUFFER_CAPACITY]);
    let p = addr(env, buf) as *mut T;
    let n = cap(env, buf);
    if p.is_null() || n < w as i64 || (p as usize) % w != 0 { return None; }
    Some(core::slice::from_raw_parts_mut(p, (n as usize) / w))
}

/// Four little-endian words of a 32-byte key: 1 on the ed25519 curve (a wallet), 0 off it (a program address).
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_onCurve(_env: Env, _c: *mut c_void, a: i64, b: i64, c: i64, d: i64) -> i32 {
    curve::on_curve([a as u64, b as u64, c as u64, d as u64]) as i32
}

/// One tree grown in the caller's buffers: the node count, or -1.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_growTree(env: Env, _c: *mut c_void, d: *mut c_void, ix: *mut c_void, bins: *mut c_void) -> i32 {
    unsafe { match (words::<f64>(env, d), words::<i32>(env, ix), words::<u8>(env, bins)) { (Some(d), Some(ix), Some(b)) => trees::grow(d, ix, b), _ => -1 } }
}

/// `json` (a byte array) as rows (rows.rs): the words written into `out` (a long array), or a negative code.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_readRows(env: Env, _c: *mut c_void, json: *mut c_void, out: *mut c_void) -> i32 {
    unsafe {
        let lengths = match array_lengths(env, [json, out]) { Some(v) => v, None => return -1 };
        let b = match Pinned::<u8>::open(env, json, lengths[0]) { Some(b) => b, None => return -1 };
        let o = match Pinned::<i64>::open(env, out, lengths[1]) { Some(o) => o, None => return -1 };
        rows::read(b.all(), o.all())
    }
}

/// V5.0.9792 — the whole lines of `input[..len]` (a byte array) as slim research rows into `out` (a byte array): the bytes read
/// << 32 | the bytes written, or a negative code (slim.rs).
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_slimRows(env: Env, _c: *mut c_void, input: *mut c_void, len: i32, out: *mut c_void) -> i64 {
    unsafe {
        let lengths = match array_lengths(env, [input, out]) { Some(v) => v, None => return -2 };
        let b = match Pinned::<u8>::open(env, input, lengths[0]) { Some(b) => b, None => return -2 };
        let o = match Pinned::<u8>::open(env, out, lengths[1]) { Some(o) => o, None => return -2 };
        let all = b.all();
        if len < 0 || len as usize > all.len() { return -2; }
        slim::slim_lines(&all[..len as usize], o.all())
    }
}

const GET_ARRAY_LENGTH: usize = 171;
const GET_CRITICAL: usize = 222;
const RELEASE_CRITICAL: usize = 223;

/// JNI permits nested critical acquisitions, but not GetArrayLength or other ordinary JNI calls
/// while a critical array is pinned. Take ALL lengths before the first acquisition. Stack storage only.
unsafe fn array_lengths<const N: usize>(env: Env, arrays: [*mut c_void; N]) -> Option<[usize; N]> {
    if env.is_null() || arrays.iter().any(|a| a.is_null()) { return None; }
    let len: extern "system" fn(Env, *mut c_void) -> i32 = core::mem::transmute((&**env)[GET_ARRAY_LENGTH]);
    let mut sizes = [0usize; N];
    for i in 0..N {
        let n = len(env, arrays[i]);
        if n < 0 { return None; }
        sizes[i] = n as usize;
    }
    Some(sizes)
}

/// A Java array pinned for one bounded native computation. No ordinary JNI call or wait while pinned.
struct Pinned<T> { env: Env, arr: *mut c_void, p: *mut T, n: usize }
impl<T> Pinned<T> {
    unsafe fn open(env: Env, arr: *mut c_void, n: usize) -> Option<Self> {
        let get: extern "system" fn(Env, *mut c_void, *mut u8) -> *mut c_void = core::mem::transmute((&**env)[GET_CRITICAL]);
        let p = get(env, arr, core::ptr::null_mut()) as *mut T;
        if p.is_null() { None } else { Some(Pinned { env, arr, p, n }) }
    }
    #[allow(clippy::mut_from_ref)]
    unsafe fn all(&self) -> &mut [T] { core::slice::from_raw_parts_mut(self.p, self.n) }
}
impl<T> Drop for Pinned<T> {
    fn drop(&mut self) {
        let release: extern "system" fn(Env, *mut c_void, *mut c_void, i32) = unsafe { core::mem::transmute((&**self.env)[RELEASE_CRITICAL]) };
        release(self.env, self.arr, self.p as *mut c_void, 0);
    }
}

#[cfg(target_arch = "aarch64")]
#[inline(always)]
fn sqrt(x: f64) -> f64 { let r: f64; unsafe { core::arch::asm!("fsqrt {0:d}, {1:d}", out(vreg) r, in(vreg) x, options(pure, nomem, nostack)) }; r }
#[cfg(target_arch = "x86_64")]
#[inline(always)]
fn sqrt(x: f64) -> f64 { let r: f64; unsafe { core::arch::asm!("sqrtsd {0}, {1}", out(xmm_reg) r, in(xmm_reg) x, options(pure, nomem, nostack)) }; r }
#[cfg(target_arch = "arm")]
#[inline(always)]
fn sqrt(x: f64) -> f64 { let r: f64; unsafe { core::arch::asm!("vsqrt.f64 {0}, {1}", out(dreg_low16) r, in(dreg_low16) x, options(pure, nomem, nostack)) }; r }

// java.lang.Math.min / max: NaN wins, and -0.0 < 0.0
#[inline(always)]
fn jmin(a: f64, b: f64) -> f64 { if a.is_nan() || b.is_nan() { f64::NAN } else if a == 0.0 && b == 0.0 { if a.is_sign_negative() { a } else { b } } else if a <= b { a } else { b } }
#[inline(always)]
fn jmax(a: f64, b: f64) -> f64 { if a.is_nan() || b.is_nan() { f64::NAN } else if a == 0.0 && b == 0.0 { if a.is_sign_negative() { b } else { a } } else if a >= b { a } else { b } }

/// One bar: start second, open, high, low, close, buys, sells, SOL bought, SOL sold.
const W: usize = 9;
pub const INPUTS: usize = 45;
const MARKET_INPUTS: usize = 34;

struct Bars<'a> { d: &'a [f64], n: usize }
impl Bars<'_> {
    #[inline(always)]
    fn at(&self, k: usize, f: usize) -> f64 { match self.d.get(k * W + f) { Some(v) => *v, None => f64::NAN } }
    fn win(&self, from: f64) -> [f64; 4] {
        let mut s = [0.0; 4];
        for k in 0..self.n { if self.at(k, 0) + 10.0 > from { for j in 0..4 { s[j] += self.at(k, 5 + j); } } }
        s
    }
    fn ret(&self, to: f64, c: f64) -> f64 {
        let mut p = f64::NAN; let mut seen = false;
        for k in 0..self.n { if self.at(k, 0) + 10.0 <= to { p = self.at(k, 4); seen = true; } }
        if seen && p > 0.0 { c / p - 1.0 } else { f64::NAN }
    }
}

/// features9230: the 34 market inputs at the last of [n] bars. `ln_cap` is the caller's ln(close x supply).
fn features(d: &[f64], n: usize, thr_idx: f64, ln_cap: f64, out: &mut [f64; MARKET_INPUTS]) {
    let b = Bars { d, n };
    let i = n - 1;
    let sec = b.at(i, 0) + 10.0;
    let c = b.at(i, 4);
    let mut cum = [0.0f64; 4];
    let (mut lo, mut hi, mut pk, mut dd, mut ih) = (f64::INFINITY, 0.0f64, 0.0f64, 0.0f64, 0usize);
    for k in 0..n {
        for j in 0..4 { cum[j] += b.at(k, 5 + j); }
        lo = jmin(lo, b.at(k, 3));
        if b.at(k, 2) > hi { hi = b.at(k, 2); ih = k; }
        pk = jmax(pk, b.at(k, 2));
        dd = jmax(dd, 1.0 - b.at(k, 3) / pk);
    }
    let (w30, w60, w120) = (b.win(sec - 30.0), b.win(sec - 60.0), b.win(sec - 120.0));
    let (mut pb, mut ps) = (0.0f64, 0.0f64);
    for k in 0..n { let e = b.at(k, 0) + 10.0; if e > sec - 120.0 && e <= sec - 60.0 { pb += b.at(k, 5); ps += b.at(k, 7); } }
    // the close-to-close moves of the last 120 s: mean, then spread, in the same order as the Kotlin
    let each = |f: &mut dyn FnMut(f64)| {
        let mut prev = f64::NAN; let mut has = false;
        for k in 0..n { if b.at(k, 0) + 10.0 > sec - 120.0 { let x = b.at(k, 4); if has { f(x / prev - 1.0); } prev = x; has = true; } }
    };
    let (mut m, mut cnt) = (0.0f64, 0u32);
    each(&mut |r| { m += r; cnt += 1; });
    let vol = if cnt > 1 {
        let mean = m / cnt as f64; let mut s = 0.0f64;
        each(&mut |r| { s += (r - mean) * (r - mean); });
        sqrt(s / cnt as f64)
    } else { f64::NAN };
    let span = jmax(sec, 10.0);
    let tot = cum[2] + cum[3];
    let nan = f64::NAN;
    *out = [thr_idx, ln_cap, sec, b.ret(sec - 10.0, c), b.ret(sec - 30.0, c), b.ret(sec - 60.0, c), b.ret(sec - 120.0, c), b.ret(sec - 300.0, c),
        c / lo - 1.0, c / hi, dd, vol,
        cum[0], cum[1], cum[2], cum[3], w30[0], w30[1], w30[2], w30[3], w60[0], w60[2], w60[3], w120[0], w120[2],
        if tot > 0.0 { (cum[2] - cum[3]) / tot } else { nan }, if cum[0] + cum[1] > 0.0 { cum[0] / (cum[0] + cum[1]) } else { nan },
        if cum[0] > 0.0 { cum[2] / cum[0] } else { nan }, (cum[0] + cum[1]) / span * 60.0,
        (w60[0] - pb) / (pb + 1.0), (w60[2] - ps) / (ps + 0.1), n as f64 / (span / 10.0),
        if i > 0 { b.at(i, 0) - b.at(i - 1, 0) } else { nan }, (i - ih) as f64];
}

/// A packed model: [trees, base, root of each tree..., nodes...]; a node is 3 words: value (threshold or leaf value), then
/// feature | missing-goes-left << 8 | leaf << 9, then left | right << 24 (word indexes, exact in an f64).
fn predict(m: &[f64], x: &[f64]) -> f64 {
    let trees = match m.first() { Some(v) => *v as usize, None => return f64::NAN };
    let mut s = match m.get(1) { Some(v) => *v, None => return f64::NAN };
    for t in 0..trees {
        let mut k = match m.get(2 + t) { Some(v) => *v as usize, None => return f64::NAN };
        let mut steps = 0;
        loop {
            let (v, meta, kids) = match m.get(k..k + 3) { Some(n) => (n[0], n[1] as u32, n[2] as u64), None => return f64::NAN };
            if meta & 512 != 0 { s += v; break; }
            let f = match x.get((meta & 255) as usize) { Some(f) => *f, None => return f64::NAN };
            let left = if f.is_nan() { meta & 256 != 0 } else { f <= v };
            k = if left { (kids & 0xFF_FFFF) as usize } else { (kids >> 24) as usize };
            steps += 1;
            if steps > 64 { return f64::NAN; }
        }
    }
    s
}

#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_abi(_env: Env, _c: *mut c_void) -> i32 { 9988 }

/// `work`: 45 inputs (the 11 facts at 34.. are the caller's), then `n` bars. Fills the 34 market inputs and returns the score.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_hunterScore(
    env: Env, _c: *mut c_void, model: *mut c_void, work: *mut c_void, n: i32, thr_idx: i32, ln_cap: f64) -> f64 {
    let (m, w) = unsafe { match (words::<f64>(env, model), words::<f64>(env, work)) { (Some(m), Some(w)) => (m, w), _ => return f64::NAN } };
    if n < 1 || w.len() < INPUTS + n as usize * W { return f64::NAN; }
    let (x, bars) = w.split_at_mut(INPUTS);
    let mut out = [0.0f64; MARKET_INPUTS];
    features(bars, n as usize, thr_idx as f64, ln_cap, &mut out);
    for (a, b) in x.iter_mut().zip(out.iter()) { *a = *b; }
    predict(m, x)
}

/// V5.0.9987 (R409) — the winner memory's verdict for `q` against `n` closed rows (memory.rs): 0 with `out` written, or negative.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_winnerMatch(
    env: Env, _c: *mut c_void, q: *mut c_void, key: f64, rows: *mut c_void, n: i32, now: f64, out: *mut c_void) -> i32 {
    if n < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [q, rows, out]) { Some(v) => v, None => return -2 };
        let q = match Pinned::<f64>::open(env, q, lengths[0]) { Some(v) => v, None => return -2 };
        let r = match Pinned::<f64>::open(env, rows, lengths[1]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<i32>::open(env, out, lengths[2]) { Some(v) => v, None => return -2 };
        memory::decide(q.all(), key, r.all(), n as usize, now, o.all())
    }
}

/// V5.0.9822 — the coin's last-minute buyer flow (flow.rs), read in place from BuyerFlow8666's own store: 1 with `out` filled, 0 for
/// no fresh view, negative on bad input. `timed` reads only source-timed rows and adds the research evidence (readForLearning9056).
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_flowRead(
    env: Env, _c: *mut c_void, at: *mut c_void, sol: *mut c_void, wid: *mut c_void, flags: *mut c_void, n: i32,
    now: i64, min_age: i64, timed: u8, table: *mut c_void, scratch: *mut c_void, out: *mut c_void) -> i32 {
    if n < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [at, sol, wid, flags, table, scratch, out]) { Some(v) => v, None => return -2 };
        let a = match Pinned::<i64>::open(env, at, lengths[0]) { Some(v) => v, None => return -2 };
        let s = match Pinned::<f64>::open(env, sol, lengths[1]) { Some(v) => v, None => return -2 };
        let w = match Pinned::<i32>::open(env, wid, lengths[2]) { Some(v) => v, None => return -2 };
        let f = match Pinned::<u8>::open(env, flags, lengths[3]) { Some(v) => v, None => return -2 };
        let t = match Pinned::<i32>::open(env, table, lengths[4]) { Some(v) => v, None => return -2 };
        let sc = match Pinned::<f64>::open(env, scratch, lengths[5]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<f64>::open(env, out, lengths[6]) { Some(v) => v, None => return -2 };
        flow::read(a.all(), s.all(), w.all(), f.all(), n as usize, now, min_age, timed != 0, t.all(), sc.all(), o.all())
    }
}

/// V5.0.9844 (R305) — the fuel fade on the coin's own chart buckets (fuel.rs): the firing bucket's index, -1 for none, negative on bad input.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_fuelFade(
    env: Env, _c: *mut c_void, buckets: *mut c_void, n: i32, entry_sec: f64, entry_x: f64, arm: f64) -> i32 {
    if n < 0 { return -2; }
    unsafe {
        let lengths = match array_lengths(env, [buckets]) { Some(v) => v, None => return -3 };
        let b = match Pinned::<f64>::open(env, buckets, lengths[0]) { Some(v) => v, None => return -3 };
        fuel::fade(b.all(), n as usize, entry_sec, entry_x, arm)
    }
}

/// V5.0.9844 (R305) — the coin's fuel now (fuel.rs): branching ratio and buy rates into `out`; 1, or negative on bad input.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_fuelRead(
    env: Env, _c: *mut c_void, at: *mut c_void, flags: *mut c_void, n: i32, now: i64, window_ms: i64, counts: *mut c_void, out: *mut c_void) -> i32 {
    if n < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [at, flags, counts, out]) { Some(v) => v, None => return -2 };
        let a = match Pinned::<i64>::open(env, at, lengths[0]) { Some(v) => v, None => return -2 };
        let f = match Pinned::<u8>::open(env, flags, lengths[1]) { Some(v) => v, None => return -2 };
        let c = match Pinned::<u32>::open(env, counts, lengths[2]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<f64>::open(env, out, lengths[3]) { Some(v) => v, None => return -2 };
        fuel::branching(a.all(), f.all(), n as usize, now, window_ms, c.all(), o.all())
    }
}

/// V5.0.9844 (R306, R307) — the copy verdict of launch row `me` (copies.rs): 0 none, 1 farm, 2 leader, 3 follower, 4 / 5 waiting.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_copyVerdict(env: Env, _c: *mut c_void, rows: *mut c_void, n: i32, me: i32) -> i32 {
    if n < 0 || me < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [rows]) { Some(v) => v, None => return -2 };
        let r = match Pinned::<i64>::open(env, rows, lengths[0]) { Some(v) => v, None => return -2 };
        copies::verdict(r.all(), n as usize, me as usize)
    }
}

/// V5.0.9863 — wallet churn on one completed launch path, same rule as SmartMoney8756.bumpWallets9855.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_walletBumps(
    env: Env, _c: *mut c_void, wallet: *mut c_void, sol: *mut c_void, buy: *mut c_void, n: i32,
    keys: *mut c_void, counts: *mut c_void, totals: *mut c_void, out: *mut c_void) -> i32 {
    if n < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [wallet, sol, buy, keys, counts, totals, out]) { Some(v) => v, None => return -2 };
        let w = match Pinned::<i32>::open(env, wallet, lengths[0]) { Some(v) => v, None => return -2 };
        let s = match Pinned::<f64>::open(env, sol, lengths[1]) { Some(v) => v, None => return -2 };
        let b = match Pinned::<u8>::open(env, buy, lengths[2]) { Some(v) => v, None => return -2 };
        let k = match Pinned::<i32>::open(env, keys, lengths[3]) { Some(v) => v, None => return -2 };
        let c = match Pinned::<i32>::open(env, counts, lengths[4]) { Some(v) => v, None => return -2 };
        let t = match Pinned::<f64>::open(env, totals, lengths[5]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<i32>::open(env, out, lengths[6]) { Some(v) => v, None => return -2 };
        wallets::bump_wallets(w.all(), s.all(), b.all(), n as usize, k.all(), c.all(), t.all(), o.all())
    }
}

/// Lossless fixed layout reader; 0 = not a trade, 1 = legacy, 2 = real reserves.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_pumpTradeFields(
    env: Env, _c: *mut c_void, input: *mut c_void, out: *mut c_void) -> i32 {
    unsafe {
        let lengths = match array_lengths(env, [input, out]) { Some(v) => v, None => return -2 };
        let b = match Pinned::<u8>::open(env, input, lengths[0]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<i64>::open(env, out, lengths[1]) { Some(v) => v, None => return -2 };
        chain::pump_trade(b.all(), o.all())
    }
}

/// Exact V3 CoinTapeWindow9838 fold, over an already selected bounded tape snapshot.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_coinWindow(
    env: Env, _c: *mut c_void, input: *mut c_void, n: i32, sizes: *mut c_void, out: *mut c_void) -> i32 {
    if n < 0 || n > 800 || env.is_null() || sizes.is_null() || out.is_null() { return -1; }
    unsafe {
        let same: extern "system" fn(Env, *mut c_void, *mut c_void) -> u8 = core::mem::transmute((&**env)[24]);
        if same(env, sizes, out) != 0 { return -1; }
        let lengths = match array_lengths(env, [input, sizes, out]) { Some(v) => v, None => return -2 };
        let i = match Pinned::<i64>::open(env, input, lengths[0]) { Some(v) => v, None => return -2 };
        let s = match Pinned::<f64>::open(env, sizes, lengths[1]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<f64>::open(env, out, lengths[2]) { Some(v) => v, None => return -2 };
        coin_window::fold(i.all(), n as usize, s.all(), o.all())
    }
}

mod packed_addr;
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_addressBatch(
 env:Env,_c:*mut c_void, input:*mut c_void,offset:i32,n:i32,out:*mut c_void)->i32{
 if offset<0 || !(0..=512).contains(&n){return -1;}
 unsafe {
    let lengths=match array_lengths(env,[input,out]){Some(v)=>v,None=>return -1};
    let i=match Pinned::<i64>::open(env,input,lengths[0]){Some(v)=>v,None=>return -2};
    let o=match Pinned::<u8>::open(env,out,lengths[1]){Some(v)=>v,None=>return -2};
    packed_addr::encode_many(i.all(),offset as usize,n as usize,o.all())
 }
}

/// V5.0.9909 — one executed trade folded into a coin's own life in CoinRecord9909's arrays (life.rs): 1 folded, 0 ignored, negative on bad input.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_lifeMark(
    env: Env, _c: *mut c_void, d: *mut c_void, l: *mut c_void, slot: i32, px: f64, at: i64) -> i32 {
    if slot < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [d, l]) { Some(v) => v, None => return -2 };
        let dd = match Pinned::<f64>::open(env, d, lengths[0]) { Some(v) => v, None => return -2 };
        let ll = match Pinned::<i64>::open(env, l, lengths[1]) { Some(v) => v, None => return -2 };
        life::mark(dd.all(), ll.all(), slot as usize, px, at)
    }
}

/// V5.0.9909 — the coin's own stored trades folded into its life at once (life.rs): the trades folded, negative on bad input.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_lifeFold(
    env: Env, _c: *mut c_void, prices: *mut c_void, times: *mut c_void, n: i32, d: *mut c_void, l: *mut c_void, slot: i32) -> i32 {
    if n < 0 || slot < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [prices, times, d, l]) { Some(v) => v, None => return -2 };
        let p = match Pinned::<f64>::open(env, prices, lengths[0]) { Some(v) => v, None => return -2 };
        let t = match Pinned::<i64>::open(env, times, lengths[1]) { Some(v) => v, None => return -2 };
        let dd = match Pinned::<f64>::open(env, d, lengths[2]) { Some(v) => v, None => return -2 };
        let ll = match Pinned::<i64>::open(env, l, lengths[3]) { Some(v) => v, None => return -2 };
        life::fold(p.all(), t.all(), n as usize, dd.all(), ll.all(), slot as usize)
    }
}

/// V5.0.9909 — the coin's life at `now` into `out` (life.rs): 1 with a corroborated peak, 0 traded without one, -1 untraded.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_lifeRead(
    env: Env, _c: *mut c_void, d: *mut c_void, l: *mut c_void, slot: i32, now: i64, out: *mut c_void) -> i32 {
    if slot < 0 { return -3; }
    unsafe {
        let lengths = match array_lengths(env, [d, l, out]) { Some(v) => v, None => return -4 };
        let dd = match Pinned::<f64>::open(env, d, lengths[0]) { Some(v) => v, None => return -4 };
        let ll = match Pinned::<i64>::open(env, l, lengths[1]) { Some(v) => v, None => return -4 };
        let o = match Pinned::<f64>::open(env, out, lengths[2]) { Some(v) => v, None => return -4 };
        life::read(dd.all(), ll.all(), slot as usize, now, o.all())
    }
}

/// V5.0.9926 — the Cortex's read of one coin from its own trades (coin_read.rs): the verdict (0 THIN .. 4 FADED), -1 on bad input,
/// -2 when an array cannot be read.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_coinRead(
    env: Env, _c: *mut c_void, at: *mut c_void, px: *mut c_void, sol: *mut c_void, buy: *mut c_void, wid: *mut c_void, n: i32,
    now: i64, table: *mut c_void, first_buy: *mut c_void, out: *mut c_void) -> i32 {
    if n < 0 { return -1; }
    unsafe {
        let lengths = match array_lengths(env, [at, px, sol, buy, wid, table, first_buy, out]) { Some(v) => v, None => return -2 };
        let a = match Pinned::<i64>::open(env, at, lengths[0]) { Some(v) => v, None => return -2 };
        let p = match Pinned::<f64>::open(env, px, lengths[1]) { Some(v) => v, None => return -2 };
        let s = match Pinned::<f64>::open(env, sol, lengths[2]) { Some(v) => v, None => return -2 };
        let b = match Pinned::<u8>::open(env, buy, lengths[3]) { Some(v) => v, None => return -2 };
        let w = match Pinned::<i32>::open(env, wid, lengths[4]) { Some(v) => v, None => return -2 };
        let t = match Pinned::<i32>::open(env, table, lengths[5]) { Some(v) => v, None => return -2 };
        let fb = match Pinned::<u8>::open(env, first_buy, lengths[6]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<f64>::open(env, out, lengths[7]) { Some(v) => v, None => return -2 };
        coin_read::read(a.all(), p.all(), s.all(), b.all(), w.all(), n as usize, now, t.all(), fb.all(), o.all())
    }
}

/// V5.0.9958 (R618) — the Cortex's read of one coin from its ring in the trade ring (a direct buffer, coin_read.rs ring_read): the
/// verdict, -1 on bad input, -2 when the ring is not a direct buffer or an array cannot be read.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_ringRead(
    env: Env, _c: *mut c_void, ring: *mut c_void, base: i32, count: i32, from: i64, now: i64,
    keys: *mut c_void, table: *mut c_void, first_buy: *mut c_void, out: *mut c_void) -> i32 {
    if base < 0 || count < 0 { return -1; }
    unsafe {
        let words = match words::<u64>(env, ring) { Some(w) => w, None => return -2 };
        let lengths = match array_lengths(env, [keys, table, first_buy, out]) { Some(v) => v, None => return -2 };
        let k = match Pinned::<i64>::open(env, keys, lengths[0]) { Some(v) => v, None => return -2 };
        let t = match Pinned::<i32>::open(env, table, lengths[1]) { Some(v) => v, None => return -2 };
        let fb = match Pinned::<u8>::open(env, first_buy, lengths[2]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<f64>::open(env, out, lengths[3]) { Some(v) => v, None => return -2 };
        coin_read::ring_read(words, base as usize, count as usize, from, now, k.all(), t.all(), fb.all(), o.all())
    }
}

/// V5.0.9959 (R619) — a coin's closed minute bars from its run in TradeRing9958's [ring] (coin_read.rs ring_bars): the bars written
/// into `out` (8 longs a bar), -1 on bad input, -2 when the ring is not a direct buffer or an array cannot be read.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_ringBars(
    env: Env, _c: *mut c_void, ring: *mut c_void, base: i32, count: i32, start: i64, end: i64, keys: *mut c_void, out: *mut c_void) -> i32 {
    if base < 0 || count < 0 { return -1; }
    unsafe {
        let words = match words::<u64>(env, ring) { Some(w) => w, None => return -2 };
        let lengths = match array_lengths(env, [keys, out]) { Some(v) => v, None => return -2 };
        let k = match Pinned::<i64>::open(env, keys, lengths[0]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<u64>::open(env, out, lengths[1]) { Some(v) => v, None => return -2 };
        coin_read::ring_bars(words, base as usize, count as usize, start, end, k.all(), o.all())
    }
}

/// V5.0.9968 (R627) — one coin's trades as one corpus record (corpus.rs): bytes written into `out`, -1 bad input or too small,
/// -2 when an array cannot be read.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_corpusEncode(
    env: Env, _c: *mut c_void, head: *mut c_void, ids: *mut c_void, t: *mut c_void, sol: *mut c_void, tokens: *mut c_void,
    buy: *mut c_void, wid: *mut c_void, n: i32, seen: *mut c_void, out: *mut c_void, stats: *mut c_void) -> i32 {
    if n < 0 { return -1; }
    unsafe {
        let l = match array_lengths(env, [head, ids, t, sol, tokens, buy, wid, seen, out, stats]) { Some(v) => v, None => return -2 };
        let h = match Pinned::<i64>::open(env, head, l[0]) { Some(v) => v, None => return -2 };
        let i = match Pinned::<u8>::open(env, ids, l[1]) { Some(v) => v, None => return -2 };
        let tt = match Pinned::<i64>::open(env, t, l[2]) { Some(v) => v, None => return -2 };
        let s = match Pinned::<f64>::open(env, sol, l[3]) { Some(v) => v, None => return -2 };
        let k = match Pinned::<f64>::open(env, tokens, l[4]) { Some(v) => v, None => return -2 };
        let b = match Pinned::<u8>::open(env, buy, l[5]) { Some(v) => v, None => return -2 };
        let w = match Pinned::<i32>::open(env, wid, l[6]) { Some(v) => v, None => return -2 };
        let se = match Pinned::<u8>::open(env, seen, l[7]) { Some(v) => v, None => return -2 };
        let o = match Pinned::<u8>::open(env, out, l[8]) { Some(v) => v, None => return -2 };
        let st = match Pinned::<f64>::open(env, stats, l[9]) { Some(v) => v, None => return -2 };
        corpus::encode(h.all(), i.all(), tt.all(), s.all(), k.all(), b.all(), w.all(), n as usize, se.all(), o.all(), st.all())
    }
}

const NEW_STRING: usize = 163;
const GET_STRING_LENGTH: usize = 164;
const GET_STRING_CRITICAL: usize = 224;
const RELEASE_STRING_CRITICAL: usize = 225;

/// V5.0.9988 (R632) — ReportBudget8176.forCopy8176 on the report string (report_copy.rs). The string's characters are copied into
/// `scratch` (a direct buffer) under the shortest critical hold, then everything runs there and the result comes back as a new
/// string. `info[0]`: 0 done, -3 Kotlin must run it (a text rule could part from the phone's), -4 `scratch` is under `info[1]`
/// bytes, -2 a buffer could not be read. A null return is never a result.
#[no_mangle]
pub extern "system" fn Java_com_lifecyclebot_engine_truth_NativeCore9765_reportCopy(
    env: Env, _c: *mut c_void, raw: *mut c_void, scratch: *mut c_void, info: *mut c_void) -> *mut c_void {
    unsafe {
        if env.is_null() || raw.is_null() { return core::ptr::null_mut(); }
        let table = &**env;
        let lengths = match array_lengths(env, [info]) { Some(v) => v, None => return core::ptr::null_mut() };
        if lengths[0] < 2 { return core::ptr::null_mut(); }
        let set = |code: i32, v: i64| {
            if let Some(o) = Pinned::<i32>::open(env, info, lengths[0]) {
                let a = o.all(); a[0] = code; a[1] = if v > i32::MAX as i64 { i32::MAX } else { v as i32 };
            }
        };
        let buf = match words::<u8>(env, scratch) { Some(b) => b, None => { set(-2, 0); return core::ptr::null_mut(); } };
        let slen: extern "system" fn(Env, *mut c_void) -> i32 = core::mem::transmute(table[GET_STRING_LENGTH]);
        let n = slen(env, raw);
        if n < 0 { set(-2, 0); return core::ptr::null_mut(); }
        let n = n as usize;
        let get: extern "system" fn(Env, *mut c_void, *mut u8) -> *const u16 = core::mem::transmute(table[GET_STRING_CRITICAL]);
        let rel: extern "system" fn(Env, *mut c_void, *const u16) = core::mem::transmute(table[RELEASE_STRING_CRITICAL]);
        let chars = get(env, raw, core::ptr::null_mut());
        if chars.is_null() && n > 0 { set(-2, 0); return core::ptr::null_mut(); }
        let text = if n == 0 { &[][..] } else { core::slice::from_raw_parts(chars, n) };
        let plan = match report_copy::screen(text) {
            Ok(p) => p,
            Err(e) => { if !chars.is_null() { rel(env, raw, chars); } set(e, 0); return core::ptr::null_mut(); }
        };
        let need = report_copy::needed(&plan);
        let base = buf.as_mut_ptr();
        let align = (4 - (base as usize) % 4) % 4;
        if buf.len() < need + align + 8 {
            if !chars.is_null() { rel(env, raw, chars); }
            set(report_copy::ROOM, (need + align + 8) as i64);
            return core::ptr::null_mut();
        }
        let inp = base.add(align) as *mut u16;
        if n > 0 { core::ptr::copy_nonoverlapping(chars, inp, n); }
        if !chars.is_null() { rel(env, raw, chars); }
        let in_bytes = (2 * n + 8 + 3) / 4 * 4;
        let input = core::slice::from_raw_parts(inp as *const u16, n);
        let rest = core::slice::from_raw_parts_mut(base.add(align + in_bytes), buf.len() - align - in_bytes);
        match report_copy::run(rest, &plan, input) {
            Ok((p, len)) => {
                set(0, len as i64);
                let ns: extern "system" fn(Env, *const u16, i32) -> *mut c_void = core::mem::transmute(table[NEW_STRING]);
                ns(env, p, len as i32)
            }
            Err(e) => { set(if e == report_copy::ROOM { report_copy::FALLBACK } else { e }, 0); core::ptr::null_mut() }
        }
    }
}
