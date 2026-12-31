//! V5.0.9988 (R632) — the pipeline report's readable Copy, ReportBudget8176.forCopy8176 (compact8176 then budget8176), on the
//! report's own UTF-16 text in caller memory. Kotlin built it from ~6,000 split lines, regex matches and joined strings: 71 to 80
//! MB of short-lived objects per Copy on the 9969 and 9973 reports. Here nothing is made on the Java heap but the result.
//!
//! The text rules are the phone's: Kotlin's whitespace for trim/isBlank, Android's regex engine (ICU) for \s, \d, `.`, (?i) and
//! \b. A carriage return is whitespace that `.` does not cross and `$` may stand before, as both engines read it. Text where
//! the two engines or a case rule could part (VT, FF, U+0085, U+2028/9, U+001C-1F, a long s,
//! the Kelvin sign, st ligatures, a non-ASCII decimal digit, a lone surrogate, a code point outside U+1F000-1FAFF above the
//! BMP, or "anr" right after a non-ASCII character) answers FALLBACK, and the Kotlin path runs unchanged.

pub const FALLBACK: i32 = -3;
pub const ROOM: i32 = -4;

pub const BUDGET: usize = 180_000;
const LABELLED_TOP: usize = 60;
const LABELLED_ALARM_EXTRA: usize = 40;
const RECENT_EVENTS: usize = 25;
const RECENT_EVENT_CHARS: usize = 240;
const MAIN_THREAD_SAMPLES: usize = 8;
const MAIN_THREAD_GAP_MS: i64 = 500;
const TOP_INTAKED: usize = 8;
const MATH_EDGE_RECENT: usize = 3;
const CRYPTO_UNIVERSE_LINES: usize = 30;
const PLAYBOOK_MIN_N: i64 = 5;
const PLAYBOOK_TOP: usize = 8;
const PLAYBOOK_LINE_CHARS: usize = 900;
const LIVENESS_LINE_CHARS: usize = 700;
const LINE_CHARS: usize = 1_500;
const DEDUP_MIN_CHARS: usize = 60;
const SALVAGE_LINES: usize = 60;
const SALVAGE_CHARS: usize = 6_000;
const FOOTER_LIST: usize = 80;
const PROTECTED_MIN_LINES: usize = 12;

const LOW_PRIORITY: [&[u8]; 22] = [
    b"Recent events", b"Pre-freeze rolling main-thread sample", b"Labelled counters", b"Crypto Universe Discovery",
    b"Mathematical Edge Engine", b"Top intaked symbols", b"ANR top blocking call sites", b"ENTRY FUNNEL STAGE ACCOUNTING",
    b"LANE_EVAL shadow", b"Tactic Switcher", b"QUALITY-only runtime leak audit", b"PAPER execution telemetry",
    b"Background Runtime Progress", b"Cross-Asset Canonical Funnel", b"STRATEGY-ELIGIBLE PERFORMANCE", b"WR COHORTS",
    b"Token meta cache", b"Endpoint migrations", b"Advisor Timeline", b"Intake by source", b"Decision verdicts", b"(last ",
];
const PROTECTED: [&[u8]; 25] = [
    b"AATE Pipeline Health Snapshot", b"Cortex scoreboard", b"Pipeline funnel", b"EXECUTION AUTHORITY INVARIANTS",
    b"Runtime stall sentinels", b"Canonical active inventory", b"Gate allow / block tally", b"Top block reasons", b"Top V3 reject",
    b"LIVE execution telemetry", b"LIVE QUALITY FUNNEL", b"CANONICAL LIVE PERFORMANCE", b"FORENSIC RECONCILER",
    b"MEME SPECIALIST ROLE LIVENESS", b"MEME SPECIALIST CAUSAL FUNNEL", b"MEME EXECUTION FUNNEL RECEIVERS", b"LIVE PREFLIGHT",
    b"CRITICAL AUTHORITY RECOVERY", b"CORRECTNESS GUARDS", b"WALLET SURFACES", b"ANR / main-thread health", b"API health",
    b"Canonical Correctness", b"LIVE PIPELINE TRACE", b"Interpretation cheat-sheet",
];
const COUNTER_SECTIONS: [&[u8]; 7] = [
    b"Labelled counters", b"ENTRY FUNNEL STAGE ACCOUNTING", b"Intake by source", b"LANE_EVAL", b"Decision verdicts",
    b"QUANTITY / DECIMAL INTEGRITY", b"Top intaked symbols",
];
const ALARM_WORDS: [&[u8]; 16] = [
    b"fail", b"error", b"alarm", b"fault", b"crash", b"stall", b"timeout", b"exception", b"violation", b"mismatch", b"stuck",
    b"zombie", b"leak", b"contradict", b"unexplained", b"diverged",
];
const ELLIPSIS: u16 = 0x2026;

// ── character rules ────────────────────────────────────────────────────────────

/// Kotlin's Char.isWhitespace and ICU's \s, which agree once [screen] has passed the text.
#[inline]
fn ws(c: u16) -> bool {
    matches!(c, 0x20 | 0x09 | 0x0A | 0x0D | 0xA0 | 0x1680 | 0x202F | 0x205F | 0x3000) || (0x2000..=0x200A).contains(&c)
}
#[inline]
fn digit(c: u16) -> bool { (0x30..=0x39).contains(&c) }
#[inline]
fn ascii_word(c: u16) -> bool { digit(c) || (0x41..=0x5A).contains(&c) || (0x61..=0x7A).contains(&c) || c == 0x5F }
/// Kotlin's contains(ignoreCase = true) against an ASCII key: 'I' with dot and dotless 'i' meet 'i' there.
#[inline]
fn kfold(c: u16) -> u16 {
    if (0x41..=0x5A).contains(&c) { c + 32 } else if c == 0x130 || c == 0x131 { 0x69 } else { c }
}
/// ICU's (?i) on an ASCII word once [screen] has passed the text: ASCII letters only.
#[inline]
fn afold(c: u16) -> u16 { if (0x41..=0x5A).contains(&c) { c + 32 } else { c } }

const ND_BMP: [(u16, u16); 37] = [
    (0x0660, 0x0669), (0x06F0, 0x06F9), (0x07C0, 0x07C9), (0x0966, 0x096F), (0x09E6, 0x09EF), (0x0A66, 0x0A6F), (0x0AE6, 0x0AEF),
    (0x0B66, 0x0B6F), (0x0BE6, 0x0BEF), (0x0C66, 0x0C6F), (0x0CE6, 0x0CEF), (0x0D66, 0x0D6F), (0x0DE6, 0x0DEF), (0x0E50, 0x0E59),
    (0x0ED0, 0x0ED9), (0x0F20, 0x0F29), (0x1040, 0x1049), (0x1090, 0x1099), (0x17E0, 0x17E9), (0x1810, 0x1819), (0x1946, 0x194F),
    (0x19D0, 0x19D9), (0x1A80, 0x1A89), (0x1A90, 0x1A99), (0x1B50, 0x1B59), (0x1BB0, 0x1BB9), (0x1C40, 0x1C49), (0x1C50, 0x1C59),
    (0xA620, 0xA629), (0xA8D0, 0xA8D9), (0xA900, 0xA909), (0xA9D0, 0xA9D9), (0xA9F0, 0xA9F9), (0xAA50, 0xAA59), (0xABF0, 0xABF9),
    (0xFF10, 0xFF19), (0x1369, 0x1371),
];

/// What the text needs, read once: FALLBACK when a rule could part from the phone's Kotlin path.
#[derive(Clone, Copy, Default)]
pub struct Plan {
    pub len: usize,
    pub lines: usize,
    pub sections: usize,
    pub max_sec_len: usize,
    pub max_sec_lines: usize,
    pub max_line: usize,
}

pub fn screen(t: &[u16]) -> Result<Plan, i32> {
    let n = t.len();
    let mut i = 0;
    while i < n {
        let c = t[i];
        if c < 0x80 {
            if matches!(c, 0x0B | 0x0C) || (0x1C..=0x1F).contains(&c) { return Err(FALLBACK); }
        } else if (0xD800..=0xDBFF).contains(&c) {
            if i + 1 >= n || !(0xDC00..=0xDFFF).contains(&t[i + 1]) { return Err(FALLBACK); }
            let cp = 0x10000 + (((c as u32) - 0xD800) << 10) + ((t[i + 1] as u32) - 0xDC00);
            if !(0x1F000..=0x1FAFF).contains(&cp) { return Err(FALLBACK); }
            i += 2;
            continue;
        } else if (0xDC00..=0xDFFF).contains(&c) || matches!(c, 0x85 | 0x2028 | 0x2029 | 0x017F | 0x212A | 0xFB05 | 0xFB06) {
            return Err(FALLBACK);
        } else if ND_BMP.iter().any(|&(a, b)| c >= a && c <= b) {
            return Err(FALLBACK);
        }
        i += 1;
    }
    let mut p = Plan { len: n, ..Plan::default() };
    let mut ls = 0usize;
    let mut sec_start = 0usize;
    let mut sec_lines = 0usize;
    let mut sections = 0usize;
    let mut lines = 0usize;
    let mut j = 0usize;
    while j <= n {
        if j == n || t[j] == 0x0A {
            if is_header(&t[ls..j]) && lines > 0 {
                p.max_sec_len = p.max_sec_len.max(ls - sec_start);
                p.max_sec_lines = p.max_sec_lines.max(sec_lines);
                sections += 1;
                sec_start = ls;
                sec_lines = 0;
            }
            sec_lines += 1;
            lines += 1;
            p.max_line = p.max_line.max(j - ls);
            ls = j + 1;
        }
        j += 1;
    }
    p.max_sec_len = p.max_sec_len.max(n + 1 - sec_start);
    p.max_sec_lines = p.max_sec_lines.max(sec_lines);
    p.lines = lines;
    p.sections = sections + 1;
    Ok(p)
}

// ── small string helpers (UTF-16 units, as Kotlin counts) ─────────────────────────

fn trim(s: &[u16]) -> &[u16] {
    let mut a = 0;
    let mut b = s.len();
    while a < b && ws(s[a]) { a += 1; }
    while b > a && ws(s[b - 1]) { b -= 1; }
    &s[a..b]
}
fn trim_range(s: &[u16]) -> (usize, usize) {
    let mut a = 0;
    let mut b = s.len();
    while a < b && ws(s[a]) { a += 1; }
    while b > a && ws(s[b - 1]) { b -= 1; }
    (a, b)
}
fn blank(s: &[u16]) -> bool { s.iter().all(|&c| ws(c)) }
fn starts(s: &[u16], k: &[u8]) -> bool { s.len() >= k.len() && k.iter().zip(s.iter()).all(|(&a, &b)| a as u16 == b) }
fn ends(s: &[u16], k: &[u8]) -> bool { s.len() >= k.len() && k.iter().zip(s[s.len() - k.len()..].iter()).all(|(&a, &b)| a as u16 == b) }
fn eq_ascii(s: &[u16], k: &[u8]) -> bool { s.len() == k.len() && starts(s, k) }
fn find(s: &[u16], k: &[u8], from: usize) -> Option<usize> {
    if k.len() > s.len() { return None; }
    let mut i = from;
    while i + k.len() <= s.len() {
        if s[i] == k[0] as u16 && starts(&s[i..], k) { return Some(i); }
        i += 1;
    }
    None
}
fn has(s: &[u16], k: &[u8]) -> bool { find(s, k, 0).is_some() }
fn has_u16(s: &[u16], k: &[u16]) -> bool { k.len() <= s.len() && s.windows(k.len()).any(|w| w == k) }
fn has_ic(s: &[u16], k: &[u8]) -> bool {
    if k.is_empty() { return true; }
    if k.len() > s.len() { return false; }
    let mut i = 0;
    while i + k.len() <= s.len() {
        let mut j = 0;
        while j < k.len() && kfold(s[i + j]) == kfold(k[j] as u16) { j += 1; }
        if j == k.len() { return true; }
        i += 1;
    }
    false
}
fn has_any_ic(s: &[u16], keys: &[&[u8]]) -> bool { keys.iter().any(|k| has_ic(s, k)) }

pub fn is_header(line: &[u16]) -> bool {
    let t = trim(line);
    t.len() > 10 && starts(t, b"=====") && ends(t, b"=====")
}
/// trim, removePrefix("====="), removeSuffix("====="), trim.
fn title_of(line: &[u16]) -> (usize, usize) {
    let (a, b) = trim_range(line);
    let mut s = a;
    let mut e = b;
    if starts(&line[s..e], b"=====") { s += 5; }
    if ends(&line[s..e], b"=====") { e -= 5; }
    let (x, y) = trim_range(&line[s..e]);
    (s + x, s + y)
}

fn parse_long(s: &[u16]) -> Option<i64> {
    let (neg, d) = if !s.is_empty() && s[0] == b'-' as u16 { (true, &s[1..]) } else { (false, s) };
    if d.is_empty() { return None; }
    let mut v: u64 = 0;
    for &c in d {
        if !digit(c) { return None; }
        v = v.checked_mul(10)?.checked_add((c - 0x30) as u64)?;
    }
    if neg { if v > 1u64 << 63 { None } else { Some((v as i64).wrapping_neg()) } } else if v > i64::MAX as u64 { None } else { Some(v as i64) }
}
fn parse_double(s: &[u16]) -> Result<Option<f64>, i32> {
    let mut b = [0u8; 400];
    if s.len() > b.len() { return Err(FALLBACK); }
    for (i, &c) in s.iter().enumerate() { if c >= 0x80 { return Ok(None); } b[i] = c as u8; }
    let st = match core::str::from_utf8(&b[..s.len()]) { Ok(v) => v, Err(_) => return Ok(None) };
    Ok(st.parse::<f64>().ok())
}

// ── the report's regexes, as fixed scans ───────────────────────────────────────────

/// ^\s*\S.*\*\s*:\s*none\s*$
fn none_row(s: &[u16]) -> bool {
    let mut e = s.len();
    while e > 0 && ws(s[e - 1]) { e -= 1; }
    if e < 4 || !eq_ascii(&s[e - 4..e], b"none") { return false; }
    e -= 4;
    while e > 0 && ws(s[e - 1]) { e -= 1; }
    if e == 0 || s[e - 1] != b':' as u16 { return false; }
    e -= 1;
    while e > 0 && ws(s[e - 1]) { e -= 1; }
    if e == 0 || s[e - 1] != b'*' as u16 { return false; }
    let p = e - 1;
    // \S is the first non-space; `.*` from there to the '*' crosses no carriage return
    match s[..p].iter().position(|&c| !ws(c)) { Some(a) => !s[a + 1..p].contains(&0x0D), None => false }
}

fn zero_c(c: u16) -> bool {
    (0x41..=0x5A).contains(&c) || (0x61..=0x7A).contains(&c) || digit(c) ||
        matches!(c, 0x5F | 0x2F | 0x2E | 0x2D | 0x28 | 0x29 | 0x5B | 0x5D | 0x7C | 0x2A | 0x23 | 0x3C | 0x3E | 0x27 | 0x20)
}
fn zero_e(c: u16) -> bool {
    (0x41..=0x5A).contains(&c) || (0x61..=0x7A).contains(&c) || digit(c) || matches!(c, 0x5F | 0x29 | 0x5D | 0x2A)
}
/// ^\s+[A-Za-z0-9_/.\-()\[\]|*#<>' ]*[A-Za-z0-9_)\]*](?:\s*[:=]\s*|\s+)0(?:\.0+)?\s*$
fn zero_row(s: &[u16]) -> bool {
    let n = s.len();
    let mut lead = 0;
    while lead < n && ws(s[lead]) { lead += 1; }
    if lead == 0 { return false; }
    let mut r = n;
    while r > 0 && ws(s[r - 1]) { r -= 1; }
    if r == 0 || s[r - 1] != b'0' as u16 { return false; }
    let mut starts_n = [usize::MAX; 2];
    starts_n[0] = r - 1;
    let mut z = r;
    while z > 0 && s[z - 1] == b'0' as u16 { z -= 1; }
    if z < r && z >= 2 && s[z - 1] == b'.' as u16 && s[z - 2] == b'0' as u16 { starts_n[1] = z - 2; }
    for &n0 in starts_n.iter() {
        if n0 == usize::MAX { continue; }
        // SEP option 1: \s*[:=]\s*
        let mut q = n0;
        while q > 0 && ws(s[q - 1]) { q -= 1; }
        if q > 0 && (s[q - 1] == b':' as u16 || s[q - 1] == b'=' as u16) {
            let mut e = q - 1;
            while e > 0 && ws(s[e - 1]) { e -= 1; }
            if e > 0 && body_ok(s, lead, e - 1) { return true; }
        }
        // SEP option 2: \s+
        let mut w = n0;
        while w > 0 && ws(s[w - 1]) { w -= 1; }
        if w < n0 && w > 0 && body_ok(s, lead, w - 1) { return true; }
    }
    false
}
fn body_ok(s: &[u16], lead: usize, e: usize) -> bool {
    if !zero_e(s[e]) || e < lead { return false; }
    s[lead..e].iter().all(|&c| zero_c(c))
}

/// ^\s+(\S.*?):?\s+(-?\d+)\s*$ — group 2 as Kotlin's toLongOrNull reads it; None when no match or no Long.
fn counter_row(s: &[u16]) -> Option<i64> {
    let n = s.len();
    if n == 0 || !ws(s[0]) { return None; }
    let mut r = n;
    while r > 0 && ws(s[r - 1]) { r -= 1; }
    let mut d = r;
    while d > 0 && digit(s[d - 1]) { d -= 1; }
    if d == r { return None; }
    let mut g = d;
    if g > 0 && s[g - 1] == b'-' as u16 && g >= 2 && ws(s[g - 2]) { g -= 1; } else if g == 0 || !ws(s[g - 1]) { return None; }
    if g == 0 || !ws(s[g - 1]) { return None; }
    let mut a = 0;
    while a < n && ws(s[a]) { a += 1; }
    if a >= g - 1 { return None; }
    // group 1 runs from the first non-space to the space run (and an optional ':') before group 2, crossing no '\r'
    let mut w = g;
    while w > a + 1 && ws(s[w - 1]) { w -= 1; }
    let e = if w > a + 1 && s[w - 1] == b':' as u16 { w - 1 } else { w };
    if s[a + 1..e].contains(&0x0D) { return None; }
    parse_long(&s[g..r])
}

/// gap=\s*(\d+)ms\s*(.*)$ found: (gap or 0 when not a Long, frame = group 2 trimmed).
fn gap(s: &[u16]) -> Option<(i64, &[u16])> {
    let mut from = 0;
    while let Some(i) = find(s, b"gap=", from) {
        let mut j = i + 4;
        while j < s.len() && ws(s[j]) { j += 1; }
        let d0 = j;
        while j < s.len() && digit(s[j]) { j += 1; }
        if j > d0 && j + 2 <= s.len() && s[j] == b'm' as u16 && s[j + 1] == b's' as u16 {
            let v = parse_long(&s[d0..j]).unwrap_or(0);
            let mut k = j + 2;
            while k < s.len() && ws(s[k]) { k += 1; }
            // (.*)$: group 2 stops at a '\r', which must then be the line's last character
            let q = s[k..].iter().position(|&c| c == 0x0D).map(|x| k + x).unwrap_or(s.len());
            if q == s.len() || q + 1 == s.len() { return Some((v, trim(&s[k..q]))); }
            from = i + 1;
            continue;
        }
        from = i + 1;
    }
    None
}

fn idle_frame(f: &[u16]) -> bool { blank(f) || has(f, b"nativePollOnce") || has(f, b"MessageQueue.next") || has_ic(f, b"idle") }

/// (?i)(fail|...|\banr) found.
fn alarm_word(s: &[u16]) -> Result<bool, i32> {
    let n = s.len();
    let mut i = 0;
    let mut anr_pending = false;
    while i < n {
        for w in ALARM_WORDS.iter() {
            if i + w.len() <= n && w.iter().enumerate().all(|(j, &b)| afold(s[i + j]) == b as u16) { return Ok(true); }
        }
        if i + 3 <= n && afold(s[i]) == b'a' as u16 && afold(s[i + 1]) == b'n' as u16 && afold(s[i + 2]) == b'r' as u16 {
            if i == 0 { return Ok(true); }
            let p = s[i - 1];
            if p >= 0x80 { anr_pending = true; } else if !ascii_word(p) { return Ok(true); }
        }
        i += 1;
    }
    if anr_pending { Err(FALLBACK) } else { Ok(false) }
}
/// [:=]\s*-?[1-9]|\s[1-9]\d*\s*$ found.
fn nonzero(s: &[u16]) -> bool {
    let n = s.len();
    let one9 = |c: u16| (0x31..=0x39).contains(&c);
    for i in 0..n {
        if s[i] == b':' as u16 || s[i] == b'=' as u16 {
            let mut j = i + 1;
            while j < n && ws(s[j]) { j += 1; }
            if j < n && (one9(s[j]) || (s[j] == b'-' as u16 && j + 1 < n && one9(s[j + 1]))) { return true; }
        }
    }
    let mut r = n;
    while r > 0 && ws(s[r - 1]) { r -= 1; }
    let mut d = r;
    while d > 0 && digit(s[d - 1]) { d -= 1; }
    d < r && one9(s[d]) && d >= 1 && ws(s[d - 1])
}
const ALARM_MARKS: [&[u16]; 4] = [&[0x26A0], &[0xD83D, 0xDED1], &[0x274C], &[0xD83D, 0xDD34]];
fn alarm(s: &[u16]) -> Result<bool, i32> {
    if ALARM_MARKS.iter().any(|m| has_u16(s, m)) { return Ok(true); }
    // Kotlin: ALARM_WORD.containsMatchIn(line) && NONZERO.containsMatchIn(line). A FALLBACK only matters when NONZERO holds.
    let nz = nonzero(s);
    match alarm_word(s) {
        Ok(a) => Ok(a && nz),
        Err(e) => if nz { Err(e) } else { Ok(false) },
    }
}

// ── memory ───────────────────────────────────────────────────────────────────────

pub struct Bump { p: *mut u8, cap: usize, at: usize }
impl Bump {
    pub fn new(buf: &mut [u8]) -> Self { Bump { p: buf.as_mut_ptr(), cap: buf.len(), at: 0 } }
    pub fn take<T: Copy>(&mut self, n: usize) -> Result<*mut T, i32> {
        let al = core::mem::align_of::<T>();
        let start = (self.at + al - 1) / al * al;
        let bytes = n.checked_mul(core::mem::size_of::<T>()).ok_or(ROOM)?;
        if start.checked_add(bytes).ok_or(ROOM)? > self.cap { return Err(ROOM); }
        self.at = start + bytes;
        Ok(unsafe { self.p.add(start) as *mut T })
    }
}

/// Bytes the wrapper and [run] take for a text read by [screen]: the input, then what [run] lays out. An upper bound; a run
/// that still finds no room answers FALLBACK, never ROOM, so a retry cannot loop.
pub fn needed(p: &Plan) -> usize {
    let msl = p.max_sec_lines + 64;
    let keys = p.lines + 10 * p.sections + 64;
    let toks = p.max_line / 4 + 8;
    let nl = keys;
    let secs = p.sections + 64;
    let mut b = 0usize;
    b += 2 * p.len + 8;                                         // input
    b += 4 * (p.lines + 17);                                    // input line starts
    b += 2 * (p.len + 512 * p.sections + 65_536);               // compacted text
    b += 2 * (3 * p.max_sec_len + 128 * p.max_sec_lines + 65_536) + 4; // arena
    b += 12 * msl * 3 + 8 * msl + 4 * msl * 2;                  // line lists, values, orders
    b += 4 * (2 * keys).next_power_of_two() + 8 * keys;         // seen lines
    b += 4 * (2 * p.sections + 4).next_power_of_two() + 8 * (p.sections + 2);
    b += 16 * toks + 8 * toks + 4 * toks * 2;                   // setup tokens
    b += 4 * (nl + 2) + 20 * secs + 24 * (3 * secs + 8) + 4 * secs + secs; // budget tables
    b += 2 * (BUDGET + 262_144);                                // result
    b + 64 * 32
}

#[derive(Clone, Copy, Default)]
#[repr(C)]
struct Ln { s: u32, n: u32, src: u32 }   // src 0 = input, 1 = arena

struct Arr<T: Copy> { p: *mut T, cap: usize, len: usize }
impl<T: Copy> Arr<T> {
    fn new(b: &mut Bump, cap: usize) -> Result<Self, i32> { Ok(Arr { p: b.take::<T>(cap)?, cap, len: 0 }) }
    #[inline] fn get(&self, i: usize) -> T { unsafe { *self.p.add(i) } }
    #[inline] fn set(&mut self, i: usize, v: T) { unsafe { *self.p.add(i) = v } }
    fn push(&mut self, v: T) -> Result<(), i32> { if self.len >= self.cap { return Err(ROOM); } self.set(self.len, v); self.len += 1; Ok(()) }
    fn insert(&mut self, at: usize, v: T) -> Result<(), i32> {
        if self.len >= self.cap { return Err(ROOM); }
        unsafe { core::ptr::copy(self.p.add(at), self.p.add(at + 1), self.len - at); }
        self.set(at, v); self.len += 1; Ok(())
    }
}

struct Text { p: *mut u16, cap: usize, len: usize }
impl Text {
    fn new(b: &mut Bump, cap: usize) -> Result<Self, i32> { Ok(Text { p: b.take::<u32>(cap / 2 + 1)? as *mut u16, cap, len: 0 }) }
    #[inline] fn sl(&self, s: usize, n: usize) -> &[u16] { unsafe { core::slice::from_raw_parts(self.p.add(s), n) } }
    fn push(&mut self, c: u16) -> Result<(), i32> { if self.len >= self.cap { return Err(ROOM); } unsafe { *self.p.add(self.len) = c; } self.len += 1; Ok(()) }
    /// [src] may lie in this buffer's written part.
    fn push_all(&mut self, src: &[u16]) -> Result<(), i32> {
        if self.len + src.len() > self.cap { return Err(ROOM); }
        unsafe { core::ptr::copy(src.as_ptr(), self.p.add(self.len), src.len()); }
        self.len += src.len(); Ok(())
    }
    fn push_ascii(&mut self, s: &[u8]) -> Result<(), i32> { for &c in s { self.push(c as u16)?; } Ok(()) }
    fn push_num(&mut self, v: i64) -> Result<(), i32> {
        let mut d = [0u8; 24];
        let mut n = 0;
        let neg = v < 0;
        let mut u = if neg { (v as i128).unsigned_abs() as u128 } else { v as u128 };
        if u == 0 { d[0] = b'0'; n = 1; }
        while u > 0 { d[n] = b'0' + (u % 10) as u8; u /= 10; n += 1; }
        if neg { self.push(b'-' as u16)?; }
        while n > 0 { n -= 1; self.push(d[n] as u16)?; }
        Ok(())
    }
}
fn num_len(v: i64) -> usize {
    let mut n = if v < 0 { 2 } else { 1 };
    let mut u = (v as i128).unsigned_abs();
    while u >= 10 { u /= 10; n += 1; }
    n
}

fn hash(s: &[u16]) -> u32 {
    let mut h: u32 = 0x811C9DC5;
    for &c in s { h ^= c as u32; h = h.wrapping_mul(0x01000193); }
    h
}

/// An insert-only set of texts that live in one buffer.
struct Seen { slots: *mut u32, mask: usize, keys: Arr<(u32, u32)> }
impl Seen {
    fn new(b: &mut Bump, slots: usize, keys: usize) -> Result<Self, i32> {
        let p = b.take::<u32>(slots)?;
        unsafe { core::ptr::write_bytes(p, 0, slots); }
        Ok(Seen { slots: p, mask: slots - 1, keys: Arr::new(b, keys)? })
    }
    /// Kotlin's HashSet.add: true when [s] was not there (and now is).
    fn add(&mut self, base: &[u16], s: usize, n: usize) -> Result<bool, i32> {
        let key = &base[s..s + n];
        let mut i = hash(key) as usize & self.mask;
        loop {
            let v = unsafe { *self.slots.add(i) };
            if v == 0 {
                self.keys.push((s as u32, n as u32))?;
                unsafe { *self.slots.add(i) = self.keys.len as u32; }
                return Ok(true);
            }
            let (ks, kn) = self.keys.get(v as usize - 1);
            if kn as usize == n && &base[ks as usize..ks as usize + n] == key { return Ok(false); }
            i = (i + 1) & self.mask;
        }
    }
}

/// Stable merge sort of `ord` by `less(a, b)` (a goes first), `tmp` the same size.
fn sort_by<F: Fn(u32, u32) -> bool>(ord: &mut [u32], tmp: &mut [u32], less: &F) {
    let n = ord.len();
    let mut w = 1;
    while w < n {
        let mut i = 0;
        while i < n {
            let mid = (i + w).min(n);
            let hi = (i + 2 * w).min(n);
            let (mut a, mut b, mut k) = (i, mid, i);
            while a < mid && b < hi {
                if less(ord[b], ord[a]) { tmp[k] = ord[b]; b += 1; } else { tmp[k] = ord[a]; a += 1; }
                k += 1;
            }
            while a < mid { tmp[k] = ord[a]; a += 1; k += 1; }
            while b < hi { tmp[k] = ord[b]; b += 1; k += 1; }
            i = hi;
        }
        ord.copy_from_slice(&tmp[..n]);
        w *= 2;
    }
}

// ── the run ──────────────────────────────────────────────────────────────────────

struct Ctx {
    inp: Text,
    ls: Arr<u32>,
    c: Text,
    arena: Text,
    body: Arr<Ln>,
    tmp: Arr<Ln>,
    out: Arr<Ln>,
    vals: Arr<i64>,
    ord: Arr<u32>,
    ordt: Arr<u32>,
    seen_lines: Seen,
    seen_bodies: Seen,
    tok: Arr<(u32, u32, u32, u32)>,
    texp: Arr<f64>,
    tord: Arr<u32>,
    tordt: Arr<u32>,
}

impl Ctx {
    #[inline]
    fn view(&self, l: Ln) -> &[u16] {
        if l.src == 0 { self.inp.sl(l.s as usize, l.n as usize) } else { self.arena.sl(l.s as usize, l.n as usize) }
    }
    fn line(&self, i: usize) -> Ln {
        let s = self.ls.get(i);
        Ln { s, n: self.ls.get(i + 1) - 1 - s, src: 0 }
    }
    fn mark(&self) -> u32 { self.arena.len as u32 }
    fn since(&self, m: u32) -> Ln { Ln { s: m, n: self.arena.len as u32 - m, src: 1 } }
    fn note(&mut self, parts: &[Piece]) -> Result<Ln, i32> {
        let m = self.mark();
        for p in parts {
            match p { Piece::A(s) => self.arena.push_ascii(s)?, Piece::N(v) => self.arena.push_num(*v)? }
        }
        Ok(self.since(m))
    }
    fn truncate(&mut self, l: Ln, max: usize) -> Result<Ln, i32> {
        if (l.n as usize) <= max || max < 2 { return Ok(l); }
        let m = self.mark();
        let src = self.view(l);
        let p = src.as_ptr();
        let src2 = unsafe { core::slice::from_raw_parts(p, max - 1) };
        self.arena.push_all(src2)?;
        self.arena.push(ELLIPSIS)?;
        Ok(self.since(m))
    }
}

enum Piece { A(&'static [u8]), N(i64) }

/// [text] lives in caller memory that outlasts the run (the wrapper copies the Java string there first).
pub fn run(buf: &mut [u8], plan: &Plan, text: &[u16]) -> Result<(*const u16, usize), i32> {
    let mut b = Bump::new(buf);
    let p = *plan;
    let mut cx = Ctx {
        inp: Text { p: text.as_ptr() as *mut u16, cap: text.len(), len: text.len() },
        ls: Arr::new(&mut b, p.lines + 17)?,
        c: Text::new(&mut b, p.len + 512 * p.sections + 65_536)?,
        arena: Text::new(&mut b, 3 * p.max_sec_len + 128 * p.max_sec_lines + 65_536)?,
        body: Arr::new(&mut b, p.max_sec_lines + 64)?,
        tmp: Arr::new(&mut b, p.max_sec_lines + 64)?,
        out: Arr::new(&mut b, p.max_sec_lines + 64)?,
        vals: Arr::new(&mut b, p.max_sec_lines + 64)?,
        ord: Arr::new(&mut b, p.max_sec_lines + 64)?,
        ordt: Arr::new(&mut b, p.max_sec_lines + 64)?,
        seen_lines: Seen::new(&mut b, (2 * (p.lines + 10 * p.sections + 64)).next_power_of_two(), p.lines + 10 * p.sections + 64)?,
        seen_bodies: Seen::new(&mut b, (2 * p.sections + 4).next_power_of_two(), p.sections + 2)?,
        tok: Arr::new(&mut b, p.max_line / 4 + 8)?,
        texp: Arr::new(&mut b, p.max_line / 4 + 8)?,
        tord: Arr::new(&mut b, p.max_line / 4 + 8)?,
        tordt: Arr::new(&mut b, p.max_line / 4 + 8)?,
    };
    if p.len == 0 { return Ok((cx.inp.p as *const u16, 0)); }
    // line starts; the sentinel is len + 1
    cx.ls.push(0)?;
    for i in 0..p.len { if text[i] == 0x0A { cx.ls.push(i as u32 + 1)?; } }
    cx.ls.push(p.len as u32 + 1)?;
    let nlines = cx.ls.len - 1;
    compact(&mut cx, nlines)?;
    collapse_blank(&mut cx.c);
    if cx.c.len <= BUDGET { return Ok((cx.c.p as *const u16, cx.c.len)); }
    budget(&mut cx, &mut b)
}

fn compact(cx: &mut Ctx, nlines: usize) -> Result<(), i32> {
    let mut cur_a = 0usize;
    let mut started = false;
    let mut first = true;
    for i in 0..nlines {
        if is_header(cx.view(cx.line(i))) {
            if started || i > cur_a { section(cx, cur_a, i, started, first)?; first = false; }
            cur_a = i;
            started = true;
        }
    }
    section(cx, cur_a, nlines, started, first)
}

fn section(cx: &mut Ctx, a: usize, b: usize, at_header: bool, first: bool) -> Result<(), i32> {
    cx.arena.len = 0;
    let (ts, te) = if at_header { let l = cx.line(a); let (x, y) = title_of(cx.view(l)); (l.s as usize + x, l.s as usize + y) } else { (0, 0) };
    let title: &[u16] = unsafe { core::slice::from_raw_parts(cx.inp.p.add(ts), te - ts) };
    if !first { cx.c.push(0x0A)?; }
    if !title.is_empty() {
        let s0 = cx.ls.get(a) as usize;
        let e0 = cx.ls.get(b) as usize - 1;
        let (x, y) = trim_range(cx.inp.sl(s0, e0 - s0));
        let inp_all: &[u16] = unsafe { core::slice::from_raw_parts(cx.inp.p, cx.inp.len) };
        if !cx.seen_bodies.add(inp_all, s0 + x, y - x)? {
            let h = cx.line(a);
            let hv: &[u16] = unsafe { core::slice::from_raw_parts(cx.view(h).as_ptr(), h.n as usize) };
            cx.c.push_all(hv)?;
            cx.c.push(0x0A)?;
            cx.c.push_ascii(b"  (duplicate of an earlier identical section omitted 8176)")?;
            cx.c.push(0x0A)?;
            return Ok(());
        }
    }
    // compactSection8176
    let header = if !title.is_empty() { Some(cx.line(a)) } else { None };
    cx.body.len = 0;
    let from = if header.is_some() { a + 1 } else { a };
    for i in from..b { let l = cx.line(i); cx.body.push(l)?; }
    let mut notes: [Ln; 8] = [Ln::default(); 8];
    let mut nn = 0usize;

    let mut none_rows = 0i64;
    {
        let mut w = 0;
        for i in 0..cx.body.len { let l = cx.body.get(i); if none_row(cx.view(l)) { none_rows += 1; } else { cx.body.set(w, l); w += 1; } }
        cx.body.len = w;
    }
    if none_rows > 0 { notes[nn] = cx.note(&[Piece::A(b"  ("), Piece::N(none_rows), Piece::A(b" empty '* : none' row(s) omitted)")])?; nn += 1; }

    if has_ic(title, b"Labelled counters") { if let Some(n) = labelled(cx)? { notes[nn] = n; nn += 1; } }
    else if has_ic(title, b"Recent events") { if let Some(n) = recent(cx)? { notes[nn] = n; nn += 1; } }
    else if has_ic(title, b"Pre-freeze rolling main-thread sample") { if let Some(n) = main_thread(cx)? { notes[nn] = n; nn += 1; } }
    else if has_ic(title, b"Top intaked symbols") { if let Some(n) = cap_rows(cx, TOP_INTAKED, b"symbol")? { notes[nn] = n; nn += 1; } }
    else if has_ic(title, b"Mathematical Edge Engine") { if let Some(n) = math_edge(cx)? { notes[nn] = n; nn += 1; } }
    else if has_ic(title, b"Crypto Universe Discovery") { if let Some(n) = cap_rows(cx, CRYPTO_UNIVERSE_LINES, b"discovery")? { notes[nn] = n; nn += 1; } }

    if has_any_ic(title, &COUNTER_SECTIONS) {
        let mut zeros = 0i64;
        let mut w = 0;
        for i in 0..cx.body.len { let l = cx.body.get(i); if zero_row(cx.view(l)) { zeros += 1; } else { cx.body.set(w, l); w += 1; } }
        cx.body.len = w;
        if zeros > 0 { notes[nn] = cx.note(&[Piece::A(b"  ("), Piece::N(zeros), Piece::A(b" zero counters omitted)")])?; nn += 1; }
    }

    let cap = if has_ic(title, b"MEME SPECIALIST ROLE LIVENESS") { LIVENESS_LINE_CHARS } else { LINE_CHARS };
    for i in 0..cx.body.len {
        let l = cx.body.get(i);
        let r = playbook(cx, l)?;
        let t = cx.truncate(r, cap)?;
        cx.body.set(i, t);
    }
    cx.out.len = 0;
    if let Some(h) = header { cx.out.push(h)?; }
    for i in 0..cx.body.len { let l = cx.body.get(i); cx.out.push(l)?; }
    for k in 0..nn {
        let mut at = cx.out.len;
        while at > 0 && blank(cx.view(cx.out.get(at - 1))) { at -= 1; }
        cx.out.insert(at, notes[k])?;
    }
    emit(cx)
}

/// dedupLines8176, written straight into the compacted text.
fn emit(cx: &mut Ctx) -> Result<(), i32> {
    let mut dropped = 0i64;
    let mut kept = 0usize;
    let base = cx.c.len;
    // the kept lines' starts in c, reusing `ord`
    cx.ord.len = 0;
    for j in 0..cx.out.len {
        let l = cx.out.get(j);
        let mark = cx.c.len;
        if kept > 0 { cx.c.push(0x0A)?; }
        let st = cx.c.len;
        let v: &[u16] = unsafe { core::slice::from_raw_parts(cx.view(l).as_ptr(), l.n as usize) };
        cx.c.push_all(v)?;
        let line = cx.c.sl(st, cx.c.len - st);
        let (x, y) = trim_range(line);
        if y - x >= DEDUP_MIN_CHARS && !is_header(line) {
            let all: &[u16] = unsafe { core::slice::from_raw_parts(cx.c.p, cx.c.len) };
            if !cx.seen_lines.add(all, st + x, y - x)? { cx.c.len = mark; dropped += 1; continue; }
        }
        cx.ord.push(st as u32)?;
        kept += 1;
    }
    let _ = base;
    if dropped > 0 {
        let mut m = [0u16; 96];
        let mut t = Text { p: m.as_mut_ptr(), cap: m.len(), len: 0 };
        t.push_ascii(b"  (")?; t.push_num(dropped)?; t.push_ascii(b" duplicate line(s) omitted - already shown above)")?;
        let note: &[u16] = unsafe { core::slice::from_raw_parts(m.as_ptr(), t.len) };
        // after the last kept line that is not blank
        let mut at = kept;
        while at > 0 {
            let s = cx.ord.get(at - 1) as usize;
            let e = if at < kept { cx.ord.get(at) as usize - 1 } else { cx.c.len };
            if !blank(cx.c.sl(s, e - s)) { break; }
            at -= 1;
        }
        if at == kept {
            if kept > 0 { cx.c.push(0x0A)?; }
            cx.c.push_all(note)?;
        } else {
            let ins = cx.ord.get(at) as usize;
            let move_n = cx.c.len - ins;
            let add = note.len() + 1;
            if cx.c.len + add > cx.c.cap { return Err(ROOM); }
            unsafe {
                core::ptr::copy(cx.c.p.add(ins), cx.c.p.add(ins + add), move_n);
                core::ptr::copy_nonoverlapping(note.as_ptr(), cx.c.p.add(ins), note.len());
                *cx.c.p.add(ins + note.len()) = 0x0A;
            }
            cx.c.len += add;
        }
    }
    Ok(())
}

fn collapse_blank(c: &mut Text) {
    let n = c.len;
    let mut r = 0usize;
    let mut w = 0usize;
    let mut run = 0usize;
    let mut i = 0usize;
    loop {
        let mut e = r;
        while e < n && unsafe { *c.p.add(e) } != 0x0A { e += 1; }
        let isb = blank(c.sl(r, e - r));
        let skip = if isb { run += 1; run > 1 } else { run = 0; false };
        if !skip {
            if i > 0 { unsafe { *c.p.add(w) = 0x0A; } w += 1; }
            unsafe { core::ptr::copy(c.p.add(r), c.p.add(w), e - r); }
            w += e - r;
        }
        i += 1;
        if e >= n { break; }
        r = e + 1;
    }
    c.len = w;
}

fn labelled(cx: &mut Ctx) -> Result<Option<Ln>, i32> {
    // rows (line, value) and other lines, in order
    cx.tmp.len = 0;   // other
    cx.vals.len = 0;
    cx.ord.len = 0;   // indices into body of rows, then of nonzero rows
    let mut rows = 0i64;
    let mut zeros = 0i64;
    let n = cx.body.len;
    for i in 0..n {
        let l = cx.body.get(i);
        match counter_row(cx.view(l)) {
            Some(v) => { rows += 1; if v == 0 { zeros += 1; } else { cx.ord.push(i as u32)?; cx.vals.push(v)?; } }
            None => cx.tmp.push(l)?,
        }
    }
    // sort the nonzero rows by value, highest first, ties in order
    let m = cx.ord.len;
    {
        let ord: &mut [u32] = unsafe { core::slice::from_raw_parts_mut(cx.ordt.p, m) };
        for k in 0..m { ord[k] = k as u32; }
        let vals: &[i64] = unsafe { core::slice::from_raw_parts(cx.vals.p, cx.vals.len) };
        let tbuf: &mut [u32] = unsafe { core::slice::from_raw_parts_mut(cx.tord_scratch(m)?, m) };
        sort_by(ord, tbuf, &|a, b| vals[a as usize] > vals[b as usize]);
    }
    let top = m.min(LABELLED_TOP);
    // build the result in `out` then copy back to body
    let mut res_len = 0usize;
    cx.out.len = 0;
    for k in 0..top { let bi = cx.ord.get(cx.ordt.get(k) as usize) as usize; let l = cx.body.get(bi); cx.out.push(l)?; res_len += 1; }
    let mut alarms = 0usize;
    let mut alarm_lines: [u32; LABELLED_ALARM_EXTRA] = [0; LABELLED_ALARM_EXTRA];
    let mut k = top;
    while k < m && alarms < LABELLED_ALARM_EXTRA {
        let bi = cx.ord.get(cx.ordt.get(k) as usize) as usize;
        if alarm(cx.view(cx.body.get(bi)))? { alarm_lines[alarms] = bi as u32; alarms += 1; }
        k += 1;
    }
    if alarms > 0 {
        let h = cx.note(&[Piece::A(b"  -- nonzero fault/alarm counters below the top "), Piece::N(LABELLED_TOP as i64), Piece::A(b" --")])?;
        cx.out.push(h)?;
        for a in 0..alarms { let l = cx.body.get(alarm_lines[a] as usize); cx.out.push(l)?; }
    }
    for i in 0..cx.tmp.len { let l = cx.tmp.get(i); cx.out.push(l)?; }
    let _ = res_len;
    let omitted = m as i64 - top as i64 - alarms as i64;
    cx.body.len = 0;
    for i in 0..cx.out.len { let l = cx.out.get(i); cx.body.push(l)?; }
    if omitted > 0 || zeros > 0 {
        return Ok(Some(cx.note(&[
            Piece::A(b"  (copy budget 8176: top "), Piece::N(LABELLED_TOP as i64), Piece::A(b" of "), Piece::N(rows),
            Piece::A(b" counters by value; "), Piece::N(omitted), Piece::A(b" lower nonzero + "), Piece::N(zeros),
            Piece::A(b" zero counters omitted)"),
        ])?));
    }
    Ok(None)
}

impl Ctx {
    fn tord_scratch(&mut self, m: usize) -> Result<*mut u32, i32> {
        // a second order buffer of the section's size: `tmp` holds Ln (12 bytes) and is in use; take room after the arena
        let at = (self.arena.len + 1) & !1;
        if at + 2 * m + 2 > self.arena.cap { return Err(ROOM); }
        Ok(unsafe { self.arena.p.add(at) as *mut u32 })
    }
}

fn recent(cx: &mut Ctx) -> Result<Option<Ln>, i32> {
    let mut events = 0i64;
    let mut w = 0usize;
    for i in 0..cx.body.len {
        let l = cx.body.get(i);
        if blank(cx.view(l)) { continue; }
        events += 1;
        if (w as usize) < RECENT_EVENTS { let t = cx.truncate(l, RECENT_EVENT_CHARS)?; cx.body.set(w, t); w += 1; }
    }
    cx.body.len = w;
    let e = cx.since(cx.mark());
    cx.body.push(e)?;
    if events > w as i64 {
        return Ok(Some(cx.note(&[Piece::A(b"  ("), Piece::N(events - w as i64), Piece::A(b" older event(s) omitted; newest "),
            Piece::N(RECENT_EVENTS as i64), Piece::A(b" kept)")])?));
    }
    Ok(None)
}

fn main_thread(cx: &mut Ctx) -> Result<Option<Ln>, i32> {
    let mut samples = 0i64;
    let mut w = 0usize;
    for i in 0..cx.body.len {
        let l = cx.body.get(i);
        let v = cx.view(l);
        if blank(v) { continue; }
        samples += 1;
        let keep = match gap(v) { None => true, Some((g, frame)) => g > MAIN_THREAD_GAP_MS || !idle_frame(frame) };
        if keep && w < MAIN_THREAD_SAMPLES { cx.body.set(w, l); w += 1; }
    }
    cx.body.len = w;
    let e = cx.since(cx.mark());
    cx.body.push(e)?;
    if samples > w as i64 {
        return Ok(Some(cx.note(&[Piece::A(b"  ("), Piece::N(samples - w as i64), Piece::A(b" idle / short-gap sample(s) omitted)")])?));
    }
    Ok(None)
}

fn cap_rows(cx: &mut Ctx, max: usize, what: &'static [u8]) -> Result<Option<Ln>, i32> {
    let mut rows = 0usize;
    for i in 0..cx.body.len { if !blank(cx.view(cx.body.get(i))) { rows += 1; } }
    if rows <= max { return Ok(None); }
    let mut w = 0usize;
    for i in 0..cx.body.len {
        let l = cx.body.get(i);
        if blank(cx.view(l)) { continue; }
        if w < max { cx.body.set(w, l); w += 1; }
    }
    cx.body.len = w;
    let e = cx.since(cx.mark());
    cx.body.push(e)?;
    Ok(Some(cx.note(&[Piece::A(b"  ("), Piece::N((rows - max) as i64), Piece::A(b" more "), Piece::A(what), Piece::A(b" row(s) omitted)")])?))
}

fn math_edge(cx: &mut Ctx) -> Result<Option<Ln>, i32> {
    let mut in_recent = false;
    let mut kept = 0usize;
    let mut dropped = 0i64;
    let mut w = 0usize;
    for i in 0..cx.body.len {
        let l = cx.body.get(i);
        let v = cx.view(l);
        if eq_ascii(trim(v), b"recent:") { in_recent = true; cx.body.set(w, l); w += 1; continue; }
        if in_recent && starts(v, b"    ") && !blank(v) {
            if kept < MATH_EDGE_RECENT { cx.body.set(w, l); w += 1; kept += 1; } else { dropped += 1; }
            continue;
        }
        in_recent = false;
        cx.body.set(w, l); w += 1;
    }
    cx.body.len = w;
    if dropped > 0 { return Ok(Some(cx.note(&[Piece::A(b"  ("), Piece::N(dropped), Piece::A(b" older Mathematical Edge recent row(s) omitted)")])?)); }
    Ok(None)
}

/// compactPlaybookRecord8176, then its own 900-character cap.
fn playbook(cx: &mut Ctx, l: Ln) -> Result<Ln, i32> {
    let line: &[u16] = unsafe { core::slice::from_raw_parts(cx.view(l).as_ptr(), l.n as usize) };
    let idx = match find(line, b" record: ", 0) { Some(i) => i, None => return Ok(l) };
    let head = &line[..idx + 9];
    let rec = &line[idx + 9..];
    // ([A-Za-z0-9_]+)\[([^\]]*)\]
    cx.tok.len = 0;
    let n = rec.len();
    let mut i = 0usize;
    while i < n {
        if !ascii_word(rec[i]) { i += 1; continue; }
        let mut j = i;
        while j < n && ascii_word(rec[j]) { j += 1; }
        if j < n && rec[j] == b'[' as u16 {
            let mut k = j + 1;
            while k < n && rec[k] != b']' as u16 { k += 1; }
            if k >= n { break; }
            cx.tok.push((i as u32, (k + 1) as u32, (j + 1) as u32, k as u32))?;
            i = k + 1;
        } else {
            i = j;
        }
    }
    let nt = cx.tok.len;
    if nt < 3 { return Ok(l); }
    let tail = trim(&rec[cx.tok.get(nt - 1).1 as usize..]);
    cx.texp.len = 0;
    cx.tord.len = 0;
    for t in 0..nt {
        let (_, _, is, ie) = cx.tok.get(t);
        let inner = &rec[is as usize..ie as usize];
        // ^n(\d+)\s
        if inner.is_empty() || inner[0] != b'n' as u16 { continue; }
        let mut d = 1;
        while d < inner.len() && digit(inner[d]) { d += 1; }
        if d == 1 || d >= inner.len() || !ws(inner[d]) { continue; }
        let nv = match parse_long(&inner[1..d]) { Some(v) if v <= i32::MAX as i64 => v, _ => continue };
        if nv < PLAYBOOK_MIN_N { continue; }
        // exp ([+-]?\d+(?:\.\d+)?)
        let mut exp = 0.0f64;
        let mut from = 0;
        while let Some(e) = find(inner, b"exp ", from) {
            let mut q = e + 4;
            if q < inner.len() && (inner[q] == b'+' as u16 || inner[q] == b'-' as u16) { q += 1; }
            let d0 = q;
            while q < inner.len() && digit(inner[q]) { q += 1; }
            if q > d0 {
                if q + 1 < inner.len() && inner[q] == b'.' as u16 && digit(inner[q + 1]) {
                    q += 1;
                    while q < inner.len() && digit(inner[q]) { q += 1; }
                }
                exp = parse_double(&inner[e + 4..q])?.unwrap_or(0.0);
                break;
            }
            from = e + 1;
        }
        cx.texp.push(if exp < 0.0 { -exp } else { exp })?;
        cx.tord.push(t as u32)?;
    }
    let m = cx.tord.len;
    {
        let ord: &mut [u32] = unsafe { core::slice::from_raw_parts_mut(cx.tordt.p, m) };
        for k in 0..m { ord[k] = k as u32; }
        let tb = cx.tord_scratch(m)?;
        let tbuf: &mut [u32] = unsafe { core::slice::from_raw_parts_mut(tb, m) };
        let ab: &[f64] = unsafe { core::slice::from_raw_parts(cx.texp.p, cx.texp.len) };
        sort_by(ord, tbuf, &|a, b| ab[a as usize] > ab[b as usize]);
    }
    let keep = m.min(PLAYBOOK_TOP);
    let omitted = nt as i64 - keep as i64;
    let mk = cx.mark();
    // the arena may hold `line`; copy pieces by pointer (they lie below the write point)
    let pa = |s: &[u16]| unsafe { core::slice::from_raw_parts(s.as_ptr(), s.len()) };
    cx.arena.push_all(pa(head))?;
    if keep == 0 { cx.arena.push(b'-' as u16)?; }
    for k in 0..keep {
        if k > 0 { cx.arena.push(b' ' as u16)?; }
        let t = cx.tord.get(cx.tordt.get(k) as usize) as usize;
        let (s, e, _, _) = cx.tok.get(t);
        cx.arena.push_all(pa(&rec[s as usize..e as usize]))?;
    }
    if omitted > 0 {
        cx.arena.push_ascii(b" (+")?; cx.arena.push_num(omitted)?; cx.arena.push_ascii(b" setups omitted: n<")?;
        cx.arena.push_num(PLAYBOOK_MIN_N)?; cx.arena.push_ascii(b" or beyond top ")?; cx.arena.push_num(PLAYBOOK_TOP as i64)?;
        cx.arena.push_ascii(b" by |exp|)")?;
    }
    if !tail.is_empty() { cx.arena.push(b' ' as u16)?; cx.arena.push_all(pa(tail))?; }
    let r = cx.since(mk);
    cx.truncate(r, PLAYBOOK_LINE_CHARS)
}

// ── budget8176 ──────────────────────────────────────────────────────────────────

#[derive(Clone, Copy, Default)]
struct Sec { la: u32, lb: u32, ts: u32, tn: u32, alive: u32 }
#[derive(Clone, Copy, Default)]
struct Trim { kind: u32, sec: u32, a: i64, b: i64 }

struct Bud {
    cl: Arr<u32>,
    secs: Arr<Sec>,
    trimmed: Arr<Trim>,
    salvage: [(u32, u32, u32); SALVAGE_LINES],
    ns: usize,
    raw: i64,
}
impl Bud {
    fn ch(&self, s: &Sec) -> i64 { (self.cl.get(s.lb as usize) - self.cl.get(s.la as usize)) as i64 }
    fn title_len(&self, s: &Sec, preamble: bool) -> i64 { if preamble && s.tn == 0 { 10 } else { s.tn as i64 } }
    fn footer_len(&self) -> i64 {
        let n = self.trimmed.len;
        if n == 0 { return 0; }
        let mut f = b"\n===== COPY BUDGET 8176 =====\n".len() as i64;
        f += b"  budget=".len() as i64 + num_len(BUDGET as i64) as i64 + b" chars; compacted report was ".len() as i64 + num_len(self.raw) as i64
            + b" chars. Trimmed ".len() as i64 + num_len(n as i64) as i64 + b" section(s), lowest priority first".len() as i64
            + b" (full report: Share Full File):\n".len() as i64;
        for i in 0..n.min(FOOTER_LIST) { f += 4 + self.item_len(&self.trimmed.get(i)) + 1; }
        if n > FOOTER_LIST { f += b"  - (+".len() as i64 + num_len((n - FOOTER_LIST) as i64) as i64 + b" more)\n".len() as i64; }
        if self.ns > 0 {
            f += b"  nonzero alarm lines salvaged from trimmed sections:\n".len() as i64;
            for i in 0..self.ns { f += 4 + (self.salvage[i].1 + self.salvage[i].2) as i64 + 1; }
        }
        f
    }
    fn item_len(&self, t: &Trim) -> i64 {
        let s = self.secs.get(t.sec as usize);
        if t.kind == 0 { self.title_len(&s, false) + 2 + num_len(t.a) as i64 + 7 }
        else { self.title_len(&s, true) + 7 + num_len(t.a) as i64 + 10 + num_len(t.b) as i64 + 7 }
    }
}

fn budget(cx: &mut Ctx, bump: &mut Bump) -> Result<(*const u16, usize), i32> {
    let clen = cx.c.len;
    let c: &[u16] = unsafe { core::slice::from_raw_parts(cx.c.p, clen) };
    let mut nl = 1usize;
    for &ch in c { if ch == 0x0A { nl += 1; } }
    let mut heads = 0usize;
    {
        let mut ls = 0usize;
        for i in 0..=clen { if i == clen || c[i] == 0x0A { if is_header(&c[ls..i]) { heads += 1; } ls = i + 1; } }
    }
    let mut bd = Bud {
        cl: Arr::new(bump, nl + 2).map_err(|_| FALLBACK)?,
        secs: Arr::new(bump, heads + 2).map_err(|_| FALLBACK)?,
        trimmed: Arr::new(bump, 0)?,
        salvage: [(0, 0, 0); SALVAGE_LINES],
        ns: 0,
        raw: clen as i64,
    };
    bd.cl.push(0)?;
    for (i, &ch) in c.iter().enumerate() { if ch == 0x0A { bd.cl.push(i as u32 + 1)?; } }
    bd.cl.push(clen as u32 + 1)?;
    let line = |bd: &Bud, i: usize| -> (usize, usize) { let s = bd.cl.get(i) as usize; (s, bd.cl.get(i + 1) as usize - 1 - s) };
    // split8176
    {
        let mut cur_a = 0usize;
        let mut started = false;
        let mut title = (0u32, 0u32);
        for i in 0..nl {
            let (s, n) = line(&bd, i);
            let l = &c[s..s + n];
            if is_header(l) {
                if started || i > cur_a { bd.secs.push(Sec { la: cur_a as u32, lb: i as u32, ts: title.0, tn: title.1, alive: 1 })?; }
                let (x, y) = title_of(l);
                title = ((s + x) as u32, (y - x) as u32);
                cur_a = i;
                started = true;
            }
        }
        bd.secs.push(Sec { la: cur_a as u32, lb: nl as u32, ts: title.0, tn: title.1, alive: 1 })?;
    }
    let ns = bd.secs.len;
    bd.trimmed = Arr::new(bump, 3 * ns + 8)?;
    let title = |s: &Sec| -> &[u16] { &c[s.ts as usize..(s.ts + s.tn) as usize] };
    let protected = |i: usize, s: &Sec| -> bool { i == 0 || s.tn == 0 || has_any_ic(title(s), &PROTECTED) };
    let mut body: i64 = -1;
    for i in 0..ns { body += bd.ch(&bd.secs.get(i)); }
    let max = BUDGET as i64;
    // trimOrder8176
    let order = Arr::<u32>::new(bump, ns)?;
    let mut order = order;
    let inlow = bump.take::<u8>(ns)?;
    unsafe { core::ptr::write_bytes(inlow, 0, ns); }
    for key in LOW_PRIORITY.iter() {
        for i in 0..ns {
            let s = bd.secs.get(i);
            if unsafe { *inlow.add(i) } == 0 && !protected(i, &s) && has_ic(title(&s), key) { order.push(i as u32)?; unsafe { *inlow.add(i) = 1; } }
        }
    }
    let mut i = ns;
    while i > 0 { i -= 1; let s = bd.secs.get(i); if unsafe { *inlow.add(i) } == 0 && !protected(i, &s) { order.push(i as u32)?; } }
    let mut salvage_chars = 0usize;
    for k in 0..order.len {
        if body + bd.footer_len() <= max { break; }
        let si = order.get(k) as usize;
        let mut s = bd.secs.get(si);
        s.alive = 0;
        bd.secs.set(si, s);
        let ch = bd.ch(&s);
        body -= ch;
        bd.trimmed.push(Trim { kind: 0, sec: si as u32, a: ch, b: 0 })?;
        for li in s.la as usize..s.lb as usize {
            if bd.ns >= SALVAGE_LINES || salvage_chars >= SALVAGE_CHARS { break; }
            let (ls, ln) = line(&bd, li);
            let l = &c[ls..ls + ln];
            if is_header(l) || !alarm(l)? { continue; }
            let (x, y) = trim_range(l);
            let tl = y - x;
            let (n, ell) = if tl <= RECENT_EVENT_CHARS { (tl, 0) } else { (RECENT_EVENT_CHARS - 1, 1) };
            bd.salvage[bd.ns] = ((ls + x) as u32, n as u32, ell);
            bd.ns += 1;
            salvage_chars += n + ell as usize + 5;
        }
    }
    let mut guard: i64 = ns as i64 * 2 + 4;
    loop {
        if body + bd.footer_len() <= max { break; }
        let g = guard; guard -= 1;
        if g <= 0 { break; }
        let mut best: Option<usize> = None;
        let mut best_ch = 0i64;
        for i in 0..ns {
            let s = bd.secs.get(i);
            if s.alive == 1 && (s.lb - s.la) as usize > PROTECTED_MIN_LINES {
                let ch = bd.ch(&s);
                if best.is_none() || best_ch < ch { best = Some(i); best_ch = ch; }
            }
        }
        let idx = match best { Some(v) => v, None => break };
        let s = bd.secs.get(idx);
        let total = (s.lb - s.la) as usize;
        let mut keep = total;
        let s_ch = bd.ch(&s);
        let mut chars = s_ch;
        let over = body + bd.footer_len() + 400 - max;
        while keep > PROTECTED_MIN_LINES && s_ch - chars < over {
            keep -= 1;
            chars -= line(&bd, s.la as usize + keep).1 as i64 + 1;
        }
        let mut sh = s;
        sh.lb = s.la + keep as u32;
        body += chars - s_ch;
        bd.secs.set(idx, sh);
        bd.trimmed.push(Trim { kind: 1, sec: idx as u32, a: (total - keep) as i64, b: s_ch - chars })?;
    }
    // the result: lineCut(join(kept).trimEnd('\n'), max - footer), then + footer.trimEnd('\n'), lineCut(max)
    let flen = bd.footer_len();
    let limit = if max - flen > 0 { (max - flen) as usize } else { 0 };
    let mut out = Text::new(bump, BUDGET + 262_144)?;
    // kept lines, trailing empty lines dropped while more than one remains
    let mut last_sec = ns;
    let mut last_line = 0usize;
    let mut total_lines = 0usize;
    for i in 0..ns { let s = bd.secs.get(i); if s.alive == 1 { total_lines += (s.lb - s.la) as usize; } }
    // find the last line that survives trimEnd('\n'): walk back over empty lines
    let mut drop_tail = 0usize;
    {
        let mut i = ns;
        'outer: while i > 0 {
            i -= 1;
            let s = bd.secs.get(i);
            if s.alive == 0 { continue; }
            let mut li = s.lb as usize;
            while li > s.la as usize {
                li -= 1;
                if line(&bd, li).1 == 0 && total_lines - drop_tail > 1 { drop_tail += 1; continue; }
                last_sec = i; last_line = li; break 'outer;
            }
        }
    }
    let keep_lines = total_lines - drop_tail;
    let mut jlen = 0usize;
    {
        let mut cnt = 0usize;
        for i in 0..ns {
            let s = bd.secs.get(i);
            if s.alive == 0 { continue; }
            for li in s.la as usize..s.lb as usize { if cnt >= keep_lines { break; } jlen += line(&bd, li).1; cnt += 1; }
        }
        jlen += keep_lines.saturating_sub(1);
    }
    let _ = (last_sec, last_line);
    {
        let whole = jlen <= limit;
        let mut cnt = 0usize;
        'w: for i in 0..ns {
            let s = bd.secs.get(i);
            if s.alive == 0 { continue; }
            for li in s.la as usize..s.lb as usize {
                if cnt >= keep_lines { break 'w; }
                let (ls, ln) = line(&bd, li);
                if whole {
                    if cnt > 0 { out.push(0x0A)?; }
                    out.push_all(&c[ls..ls + ln])?;
                } else {
                    let need = if out.len == 0 { ln } else { ln + 1 };
                    if out.len + need > limit { break 'w; }
                    if out.len > 0 { out.push(0x0A)?; }
                    out.push_all(&c[ls..ls + ln])?;
                }
                cnt += 1;
            }
        }
    }
    // footer, its last '\n' left off
    if bd.trimmed.len > 0 {
        let st = out.len;
        out.push_ascii(b"\n===== COPY BUDGET 8176 =====\n")?;
        out.push_ascii(b"  budget=")?; out.push_num(max)?; out.push_ascii(b" chars; compacted report was ")?; out.push_num(bd.raw)?;
        out.push_ascii(b" chars. Trimmed ")?; out.push_num(bd.trimmed.len as i64)?; out.push_ascii(b" section(s), lowest priority first")?;
        out.push_ascii(b" (full report: Share Full File):\n")?;
        for k in 0..bd.trimmed.len.min(FOOTER_LIST) {
            let t = bd.trimmed.get(k);
            let s = bd.secs.get(t.sec as usize);
            out.push_ascii(b"  - ")?;
            if t.kind == 0 {
                out.push_all(title(&s))?; out.push_ascii(b" [")?; out.push_num(t.a)?; out.push_ascii(b" chars]")?;
            } else {
                if s.tn == 0 { out.push_ascii(b"(preamble)")?; } else { out.push_all(title(&s))?; }
                out.push_ascii(b" [tail ")?; out.push_num(t.a)?; out.push_ascii(b" line(s), ")?; out.push_num(t.b)?; out.push_ascii(b" chars]")?;
            }
            out.push(0x0A)?;
        }
        if bd.trimmed.len > FOOTER_LIST { out.push_ascii(b"  - (+")?; out.push_num((bd.trimmed.len - FOOTER_LIST) as i64)?; out.push_ascii(b" more)\n")?; }
        if bd.ns > 0 {
            out.push_ascii(b"  nonzero alarm lines salvaged from trimmed sections:\n")?;
            for k in 0..bd.ns {
                let (s, n, e) = bd.salvage[k];
                out.push_ascii(b"    ")?; out.push_all(&c[s as usize..(s + n) as usize])?;
                if e == 1 { out.push(ELLIPSIS)?; }
                out.push(0x0A)?;
            }
        }
        if (out.len - st) as i64 != flen { return Err(FALLBACK); }
        while out.len > st && unsafe { *out.p.add(out.len - 1) } == 0x0A { out.len -= 1; }
    }
    if out.len > BUDGET { line_cut_in_place(&mut out, BUDGET); }
    Ok((out.p as *const u16, out.len))
}

/// lineCut8176 over the buffer's own text: whole lines while they fit, the first kept line taking no newline.
fn line_cut_in_place(t: &mut Text, max: usize) {
    let n = t.len;
    let mut r = 0usize;
    let mut w = 0usize;
    loop {
        let mut e = r;
        while e < n && unsafe { *t.p.add(e) } != 0x0A { e += 1; }
        let ln = e - r;
        let need = if w == 0 { ln } else { ln + 1 };
        if w + need > max { break; }
        if w > 0 { unsafe { *t.p.add(w) = 0x0A; } w += 1; }
        unsafe { core::ptr::copy(t.p.add(r), t.p.add(w), ln); }
        w += ln;
        if e >= n { break; }
        r = e + 1;
    }
    t.len = w;
}
