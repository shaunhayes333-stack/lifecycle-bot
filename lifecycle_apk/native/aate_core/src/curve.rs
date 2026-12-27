//! ed25519 field arithmetic (p = 2^255 - 19, five 51-bit limbs): is a 32-byte key a point of the curve? The rule of
//! engine/truth/EdCurve9765.kt: y >= p is off the curve; else x^2 = (y^2 - 1) / (d y^2 + 1) must be a square.
type Fe = [u64; 5];
const M: u64 = (1 << 51) - 1;
/// d = -121665 / 121666 mod p
const D: Fe = [929955233495203, 466365720129213, 1662059464998953, 2033849074728123, 1442794654840575];
const ONE: Fe = [1, 0, 0, 0, 0];

fn mul(a: &Fe, b: &Fe) -> Fe {
    let w = |x: u64, y: u64| x as u128 * y as u128;
    let b19 = [b[0], b[1] * 19, b[2] * 19, b[3] * 19, b[4] * 19];
    let r0 = w(a[0], b[0]) + w(a[1], b19[4]) + w(a[2], b19[3]) + w(a[3], b19[2]) + w(a[4], b19[1]);
    let r1 = w(a[0], b[1]) + w(a[1], b[0]) + w(a[2], b19[4]) + w(a[3], b19[3]) + w(a[4], b19[2]);
    let r2 = w(a[0], b[2]) + w(a[1], b[1]) + w(a[2], b[0]) + w(a[3], b19[4]) + w(a[4], b19[3]);
    let r3 = w(a[0], b[3]) + w(a[1], b[2]) + w(a[2], b[1]) + w(a[3], b[0]) + w(a[4], b19[4]);
    let r4 = w(a[0], b[4]) + w(a[1], b[3]) + w(a[2], b[2]) + w(a[3], b[1]) + w(a[4], b[0]);
    let mut o = [0u64; 5];
    let mut c: u128 = 0;
    for (k, r) in [r0, r1, r2, r3, r4].iter().enumerate() { let t = r + c; o[k] = (t as u64) & M; c = t >> 51; }
    let t = o[0] as u128 + c * 19;
    o[0] = (t as u64) & M;
    o[1] += (t >> 51) as u64;
    o
}
fn squares(a: &Fe, n: u32) -> Fe { let mut r = *a; for _ in 0..n { r = mul(&r, &r); } r }

/// The least residue.
fn canon(a: &Fe) -> Fe {
    let mut t = *a;
    for _ in 0..2 { let mut c = 0; for v in t.iter_mut() { *v += c; c = *v >> 51; *v &= M; } t[0] += c * 19; }
    let mut s = t; // t + 19 overflows 2^255 exactly when t >= p
    let mut c = 19;
    for v in s.iter_mut() { *v += c; c = *v >> 51; *v &= M; }
    if c != 0 { s } else { t }
}

/// a^((p - 1) / 2) = a^(2^254 - 10), by the usual 2^n - 1 ladder.
fn euler(z: &Fe) -> Fe {
    let z2 = mul(z, z);
    let z9 = mul(&squares(&z2, 2), z);
    let z11 = mul(&z9, &z2);
    let e5 = mul(&mul(&z11, &z11), &z9); // 2^5 - 1
    let e10 = mul(&squares(&e5, 5), &e5);
    let e20 = mul(&squares(&e10, 10), &e10);
    let e40 = mul(&squares(&e20, 20), &e20);
    let e50 = mul(&squares(&e40, 10), &e10);
    let e100 = mul(&squares(&e50, 50), &e50);
    let e200 = mul(&squares(&e100, 100), &e100);
    let e250 = mul(&squares(&e200, 50), &e50);
    // 2^254 - 10 = (2^250 - 1) * 2^4 + 6
    mul(&squares(&e250, 4), &mul(&squares(&z2, 1), &z2))
}

/// The key as four little-endian 64-bit words.
pub fn on_curve(k: [u64; 4]) -> bool {
    let k = [k[0], k[1], k[2], k[3] & 0x7fff_ffff_ffff_ffff];
    if k[3] == 0x7fff_ffff_ffff_ffff && k[2] == u64::MAX && k[1] == u64::MAX && k[0] >= 0xffff_ffff_ffff_ffed { return false; }
    let y: Fe = [k[0] & M, (k[0] >> 51 | k[1] << 13) & M, (k[1] >> 38 | k[2] << 26) & M, (k[2] >> 25 | k[3] << 39) & M, k[3] >> 12];
    let y2 = mul(&y, &y);
    // u = y^2 - 1 (2p added so no limb goes below zero), v = d y^2 + 1
    let u: Fe = [y2[0] + 2 * (M - 18) - 1, y2[1] + 2 * M, y2[2] + 2 * M, y2[3] + 2 * M, y2[4] + 2 * M];
    let mut v = mul(&D, &y2);
    v[0] += 1;
    // u/v is a square exactly when u*v is (they differ by the square v^2; v is never 0, as -1/d is not a square)
    let uv = mul(&u, &v);
    canon(&uv) == [0; 5] || canon(&euler(&uv)) == ONE
}
