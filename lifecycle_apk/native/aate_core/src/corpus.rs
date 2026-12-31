//! V5.0.9968 (R627) — AATE's own pump.fun corpus: one coin's executed trades as one compact record (CoinCorpus9968.kt). Owner, 31 Dec:
//! "just make our own rust versions" (of the public pump.fun trade corpus and launch file). The record is the coin's own tape,
//! nothing pooled: chain time, side, SOL, tokens and the trader's wallet for every trade, about ten bytes a trade.
//!
//! Layout (little endian): u32 record length (this word included) · "AC68" · u8 version 1 · u8 flags · u16 0 · mint[32] ·
//! creator[32] · i64 birth ms · i64 first seen ms · i64 graduated ms · u32 wallets · u32 trades · wallets[32 each] · then per
//! trade: varint zigzag(ms since the previous trade, the first since birth or 0) · varint lamports · varint token units (1e-6) ·
//! u8 side (1 buy, 0 sell) · varint wallet index + 1 (0 none). A trade's price is its lamports over its token units.

pub const MAGIC: u32 = 0x3836_4341; // "AC68"
pub const STATS: usize = 11;

struct W<'a> { out: &'a mut [u8], n: usize, over: bool }
impl<'a> W<'a> {
    fn byte(&mut self, b: u8) { match self.out.get_mut(self.n) { Some(x) => { *x = b; self.n += 1 } None => self.over = true } }
    fn bytes(&mut self, b: &[u8]) { for &x in b { self.byte(x); } }
    fn u32(&mut self, v: u32) { self.bytes(&v.to_le_bytes()); }
    fn i64(&mut self, v: i64) { self.bytes(&v.to_le_bytes()); }
    fn var(&mut self, mut v: u64) { loop { let b = (v & 0x7F) as u8; v >>= 7; if v == 0 { self.byte(b); break } self.byte(b | 0x80); } }
}

#[inline(always)]
fn zig(v: i64) -> u64 { ((v << 1) ^ (v >> 63)) as u64 }

fn units(x: f64, scale: f64) -> u64 { if x.is_finite() && x > 0.0 { let v = x * scale; if v >= 1.8e19 { u64::MAX } else { (v + 0.5) as u64 } } else { 0 } }

/// Encodes one coin (trades oldest first) into `out`. `head` = [birth, first seen, graduated, flags]; `ids` = mint[32] ·
/// creator[32] · wallets[32 each]. `stats` gets: trades, first-10-min buys, sells, distinct buyers, distinct sellers, buy SOL,
/// sell SOL, peak price, peak ms, first price, last price (prices in SOL per token, NaN where none). Bytes written, or -1.
#[allow(clippy::too_many_arguments)]
pub fn encode(head: &[i64], ids: &[u8], t: &[i64], sol: &[f64], tokens: &[f64], buy: &[u8], wid: &[i32], n: usize,
              seen: &mut [u8], out: &mut [u8], stats: &mut [f64]) -> i32 {
    if head.len() < 4 || ids.len() < 64 || ids.len() % 32 != 0 || stats.len() < STATS { return -1; }
    if t.len() < n || sol.len() < n || tokens.len() < n || buy.len() < n || wid.len() < n { return -1; }
    let wallets = ids.len() / 32 - 2;
    if seen.len() < wallets * 2 { return -1; }
    for s in seen.iter_mut() { *s = 0; }
    let (birth, first_seen, grad, flags) = (head[0], head[1], head[2], head[3]);
    let mut w = W { out, n: 0, over: false };
    w.u32(0);
    w.u32(MAGIC);
    w.byte(1); w.byte((flags & 0xFF) as u8); w.byte(0); w.byte(0);
    match ids.get(..64) { Some(x) => w.bytes(x), None => return -1 }
    w.i64(birth); w.i64(first_seen); w.i64(grad);
    w.u32(wallets as u32); w.u32(n as u32);
    match ids.get(64..) { Some(x) => w.bytes(x), None => return -1 }
    let mut prev = if birth > 0 { birth } else { t.first().copied().unwrap_or(0) };
    let (mut b10, mut s10, mut buyers, mut sellers, mut bsol, mut ssol) = (0f64, 0f64, 0f64, 0f64, 0f64, 0f64);
    let (mut peak, mut peak_at, mut first_px, mut last_px) = (f64::NAN, 0i64, f64::NAN, f64::NAN);
    let ten = if birth > 0 { birth + 600_000 } else { prev + 600_000 };
    for i in 0..n {
        let (ti, si, ki, bi, wi) = match (t.get(i), sol.get(i), tokens.get(i), buy.get(i), wid.get(i)) {
            (Some(&a), Some(&b), Some(&c), Some(&d), Some(&e)) => (a, b, c, d == 1, e), _ => return -1 };
        w.var(zig(ti - prev)); prev = ti;
        w.var(units(si, 1e9)); w.var(units(ki, 1e6));
        w.byte(bi as u8);
        let idx = if wi >= 0 && (wi as usize) < wallets { wi as u64 + 1 } else { 0 };
        w.var(idx);
        let px = if si.is_finite() && ki.is_finite() && si > 0.0 && ki > 0.0 { si / ki } else { f64::NAN };
        if px.is_finite() {
            if first_px.is_nan() { first_px = px; }
            last_px = px;
            if peak.is_nan() || px > peak { peak = px; peak_at = ti; }
        }
        if ti <= ten {
            if bi { b10 += 1.0; if si.is_finite() { bsol += si; } } else { s10 += 1.0; if si.is_finite() { ssol += si; } }
            if idx > 0 {
                let slot = (idx as usize - 1) * 2 + if bi { 0 } else { 1 };
                if let Some(f) = seen.get_mut(slot) { if *f == 0 { *f = 1; if bi { buyers += 1.0 } else { sellers += 1.0 } } }
            }
        }
    }
    if w.over || w.n > u32::MAX as usize { return -1; }
    let len = (w.n as u32).to_le_bytes();
    for (k, b) in len.iter().enumerate() { if let Some(x) = w.out.get_mut(k) { *x = *b; } }
    let s = [n as f64, b10, s10, buyers, sellers, bsol, ssol, peak, peak_at as f64, first_px, last_px];
    for (k, v) in s.iter().enumerate() { if let Some(x) = stats.get_mut(k) { *x = *v; } }
    w.n as i32
}
