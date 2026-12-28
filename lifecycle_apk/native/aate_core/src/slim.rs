//! V5.0.9792 — one research row in the slim form of engine/truth/HoursSlim9597.kt, read and written in place: the fields a
//! replay over hours reads, copied byte for byte from the row in a fixed order. No object, map or string is made. The Kotlin
//! there is the same algorithm and the reference; the two must give the same bytes.
use crate::rows::J;

const NUMBERS: [&[u8]; 14] = [b"t", b"horizonMs", b"mcap", b"liq", b"cost", b"net", b"gross", b"peakPct", b"heldPeakPct", b"minPct",
    b"age", b"pred", b"v3", b"observationMs9480"];
const TEXTS: [&[u8]; 12] = [b"lane", b"stage", b"setup", b"quality9043", b"witness9075", b"verdict9075", b"mkt9107", b"mode9347",
    b"pathKind9050", b"originalReason9043", b"clockBasis9480", b"labelRecipeOrigin9043"];
const KEYS: usize = 14 + 12 + 4;   // the numbers, the texts, then mint, reason, admitted, path9013
const MINT: usize = 26;
const REASON: usize = 27;
const ADMITTED: usize = 28;
const PATH: usize = 29;
pub const REASON_UNITS: usize = 80;

fn slot(k: &[u8]) -> Option<usize> {
    if let Some(i) = NUMBERS.iter().position(|x| *x == k) { return Some(i); }
    if let Some(i) = TEXTS.iter().position(|x| *x == k) { return Some(14 + i); }
    match k { b"mint" => Some(MINT), b"reason" => Some(REASON), b"admitted" => Some(ADMITTED), b"path9013" => Some(PATH), _ => None }
}

struct Out<'a> { o: &'a mut [u8], n: usize }
impl Out<'_> {
    fn put(&mut self, s: &[u8]) -> Option<()> {
        let end = self.n.checked_add(s.len())?;
        self.o.get_mut(self.n..end)?.copy_from_slice(s);
        self.n = end;
        Some(())
    }
    fn key(&mut self, k: &[u8]) -> Option<()> { self.put(b",\"")?; self.put(k)?; self.put(b"\":") }
}

fn hex4(s: &[u8], at: usize) -> Option<u32> {
    let mut v = 0u32;
    for k in 0..4 { let c = *s.get(at + k)?; v = v * 16 + (c as char).to_digit(16)?; }
    Some(v)
}

/// The bytes of a string's content [s] that make up its first [units] UTF-16 units, as Kotlin's take() counts them (an escape is
/// one unit, an escaped surrogate pair or a four-byte character two), and whether a character cut in half stands there: the
/// writer then put a ? in its place.
pub fn take_units(s: &[u8], units: usize) -> (usize, bool) {
    let (mut i, mut u) = (0usize, 0usize);
    while i < s.len() {
        let (len, w) = match s[i] {
            b'\\' if s.get(i + 1) == Some(&b'u') => match (hex4(s, i + 2), s.get(i + 6), s.get(i + 7), hex4(s, i + 8)) {
                (Some(h), Some(b'\\'), Some(b'u'), Some(l)) if (0xD800..0xDC00).contains(&h) && (0xDC00..0xE000).contains(&l) => (12, 2),
                _ => (6, 1),
            },
            b'\\' => (2, 1),
            c if c < 0x80 => (1, 1),
            c if c < 0xE0 => (2, 1),
            c if c < 0xF0 => (3, 1),
            _ => (4, 2),
        };
        if i + len > s.len() { break; }
        if u + w > units { return (i, w == 2 && u + 1 == units); }
        i += len; u += w;
    }
    (i, false)
}

fn eq_ignore_case(a: &[u8], b: &[u8]) -> bool { a.len() == b.len() && a.iter().zip(b).all(|(x, y)| x.to_ascii_lowercase() == *y) }

/// One row (no newline) slimmed into [o]: the bytes written, 0 when the line is not a row, or -1 when [o] is too small.
pub fn slim(b: &[u8], o: &mut [u8]) -> i64 {
    let mut at = [(0usize, 0usize); KEYS];
    let mut j = J { b, i: 0, depth: 0 };
    let parsed = j.object(|j, k| {
        j.ws();
        let s = j.i;
        j.skip()?;
        if let Some(x) = slot(k) { at[x] = (s, j.i); }
        Some(())
    });
    if parsed.is_none() || j.peek().is_some() { return 0; }
    let v = |x: usize| -> &[u8] { let (s, e) = at[x]; &b[s..e] };
    let set = |x: usize| at[x].1 > at[x].0;
    let text = |x: usize| set(x) && v(x).first() == Some(&b'"') && v(x).len() > 2;
    if !text(MINT) || !set(0) || v(0) == b"null" { return 0; }
    let mut w = Out { o, n: 0 };
    let r = (|| -> Option<()> {
        w.put(b"{\"mint\":")?; w.put(v(MINT))?;
        for (i, k) in NUMBERS.iter().enumerate() { if set(i) && v(i) != b"null" { w.key(k)?; w.put(v(i))?; } }
        for (i, k) in TEXTS.iter().enumerate() { if text(14 + i) { w.key(k)?; w.put(v(14 + i))?; } }
        if text(REASON) {
            let c = v(REASON); let c = &c[1..c.len() - 1];
            let (n, half) = take_units(c, REASON_UNITS);
            w.key(b"reason")?; w.put(b"\"")?; w.put(&c[..n])?; if half { w.put(b"?")?; } w.put(b"\"")?;
        }
        if set(ADMITTED) {
            let a = v(ADMITTED);
            let lit: Option<&[u8]> = if a == b"true" || a == b"false" { Some(a) }
                else if a.len() > 2 && a[0] == b'"' && eq_ignore_case(&a[1..a.len() - 1], b"true") { Some(b"true") }
                else if a.len() > 2 && a[0] == b'"' && eq_ignore_case(&a[1..a.len() - 1], b"false") { Some(b"false") }
                else { None };
            if let Some(l) = lit { w.key(b"admitted")?; w.put(l)?; }
        }
        if set(PATH) && v(PATH).first() == Some(&b'{') { w.key(b"path9013")?; w.put(v(PATH))?; }
        w.put(b"}")
    })();
    if r.is_none() { -1 } else { w.n as i64 }
}

/// Every whole line of [b] (ending in a newline) slimmed into [o], each slim row followed by a newline. Returns the bytes read
/// (up to the last whole line that fitted) << 32 | the bytes written, or -1 when not even the first line fits.
pub fn slim_lines(b: &[u8], o: &mut [u8]) -> i64 {
    let (mut read, mut wrote) = (0usize, 0usize);
    while let Some(nl) = b[read..].iter().position(|c| *c == b'\n') {
        let line = &b[read..read + nl];
        let rest = &mut o[wrote..];
        match slim(line, rest) {
            -1 => break,
            0 => {}
            n => { let n = n as usize; if n >= rest.len() { break; } rest[n] = b'\n'; wrote += n + 1; }
        }
        read += nl + 1;
    }
    if read == 0 && b.contains(&b'\n') { return -1; }
    ((read as i64) << 32) | wrote as i64
}
