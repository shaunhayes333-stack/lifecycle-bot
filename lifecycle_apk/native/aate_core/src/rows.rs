//! A query answer of the shared database (Hrana pipeline JSON), read in place: no object, map or string is made for a cell.
//! Output words (i64): [rows, cols, affected, has_last_id, last_id], then a column name each [offset << 32 | length], then a cell
//! each two words: kind, payload. Anything not exactly of the expected shape returns a negative code and the caller parses the
//! same bytes with the reference parser.
pub const HEAD: usize = 5;
pub const NULL: i64 = 0;
pub const INT: i64 = 1;
pub const FLOAT: i64 = 2;
pub const TEXT: i64 = 3;
/// Text holding an escape: the caller decodes it.
pub const ESCAPED: i64 = 4;

pub(crate) struct J<'a> { pub(crate) b: &'a [u8], pub(crate) i: usize, pub(crate) depth: u32 }
pub(crate) type R<T> = Option<T>;

impl<'a> J<'a> {
    pub(crate) fn ws(&mut self) { while let Some(c) = self.b.get(self.i) { if matches!(c, b' ' | b'\n' | b'\r' | b'\t') { self.i += 1 } else { break } } }
    pub(crate) fn peek(&mut self) -> R<u8> { self.ws(); self.b.get(self.i).copied() }
    pub(crate) fn eat(&mut self, c: u8) -> R<()> { if self.peek()? == c { self.i += 1; Some(()) } else { None } }
    pub(crate) fn is(&mut self, c: u8) -> R<bool> { if self.peek()? == c { self.i += 1; Some(true) } else { Some(false) } }
    /// A string: where its text starts, its length, and whether it holds an escape.
    pub(crate) fn string(&mut self) -> R<(usize, usize, bool)> {
        self.eat(b'"')?;
        let s = self.i;
        let mut esc = false;
        loop {
            match *self.b.get(self.i)? {
                b'"' => { let n = self.i - s; self.i += 1; return Some((s, n, esc)); }
                b'\\' => { esc = true; self.i += 2; }
                c if c < 0x20 => return None,
                _ => self.i += 1,
            }
        }
    }
    fn plain(&mut self) -> R<(usize, usize)> { let (s, n, e) = self.string()?; if e { None } else { Some((s, n)) } }
    fn text(&self, p: (usize, usize)) -> &'a [u8] { &self.b[p.0..p.0 + p.1] }
    /// A bare number, true, false or null.
    fn bare(&mut self) -> R<(usize, usize)> {
        self.ws();
        let s = self.i;
        while let Some(c) = self.b.get(self.i) { if matches!(c, b',' | b'}' | b']' | b' ' | b'\n' | b'\r' | b'\t') { break } self.i += 1; }
        if self.i == s { None } else { Some((s, self.i - s)) }
    }
    pub(crate) fn skip(&mut self) -> R<()> {
        self.depth += 1;
        if self.depth > 32 { return None; }
        match self.peek()? {
            b'"' => { self.string()?; }
            b'{' => self.object(|j, _| j.skip())?,
            b'[' => self.array(|j| j.skip())?,
            _ => { self.bare()?; }
        }
        self.depth -= 1;
        Some(())
    }
    pub(crate) fn object(&mut self, mut f: impl FnMut(&mut Self, &'a [u8]) -> R<()>) -> R<()> {
        self.eat(b'{')?;
        if self.is(b'}')? { return Some(()); }
        loop {
            let k = self.plain()?;
            let k = self.text(k);
            self.eat(b':')?;
            f(self, k)?;
            if self.is(b'}')? { return Some(()); }
            self.eat(b',')?;
        }
    }
    pub(crate) fn array(&mut self, mut f: impl FnMut(&mut Self) -> R<()>) -> R<()> {
        self.eat(b'[')?;
        if self.is(b']')? { return Some(()); }
        loop {
            f(self)?;
            if self.is(b']')? { return Some(()); }
            self.eat(b',')?;
        }
    }
    /// The digits of a value given bare or as a string.
    fn number(&mut self) -> R<&'a str> {
        let p = if self.peek()? == b'"' { self.plain()? } else { self.bare()? };
        core::str::from_utf8(self.text(p)).ok()
    }
}

fn put(o: &mut [i64], at: usize, v: i64) -> R<()> { *o.get_mut(at)? = v; Some(()) }
fn span(p: (usize, usize)) -> i64 { ((p.0 as i64) << 32) | p.1 as i64 }

fn cell(j: &mut J, o: &mut [i64], at: usize) -> R<()> {
    let (mut kind, mut val): (&[u8], usize) = (b"", 0);
    let mut b64 = 0usize;
    j.object(|j, k| match k {
        b"type" => { let p = j.plain()?; kind = j.text(p); Some(()) }
        b"value" => { j.ws(); val = j.i + 1; j.skip() }
        b"base64" => { j.ws(); b64 = j.i + 1; j.skip() }
        _ => j.skip(),
    })?;
    let mut v = J { b: j.b, i: val.max(1) - 1, depth: 0 };
    match kind {
        b"null" => put(o, at, NULL),
        b"integer" if val > 0 => { put(o, at, INT)?; put(o, at + 1, v.number()?.parse::<i64>().ok()?) }
        b"float" if val > 0 => {
            let s = v.number()?;
            // only a plain decimal is read here; words such as "inf" go to the reference parser
            if !s.bytes().all(|c| c.is_ascii_digit() || matches!(c, b'.' | b'-' | b'+' | b'e' | b'E')) { return None; }
            let x = s.parse::<f64>().ok()?;
            if !x.is_finite() { return None; }
            put(o, at, FLOAT)?;
            put(o, at + 1, x.to_bits() as i64)
        }
        b"text" if val > 0 => { let (s, n, e) = v.string()?; put(o, at, if e { ESCAPED } else { TEXT })?; put(o, at + 1, span((s, n))) }
        b"blob" if b64 > 0 => { v.i = b64 - 1; let p = v.plain()?; put(o, at, TEXT)?; put(o, at + 1, span(p)) }
        _ => None,
    }
}

/// The words written, or a negative code: -1 another shape, -2 [o] too small.
pub fn read(b: &[u8], o: &mut [i64]) -> i32 {
    if o.len() < HEAD || b.len() > i32::MAX as usize { return -2; }
    let mut j = J { b, i: 0, depth: 0 };
    let (mut rows, mut cols, mut first) = (-1i64, -1i64, true);
    let (mut affected, mut last) = (0i64, None);
    let mut small = false;
    let ok = j.object(|j, k| {
        if k != b"results" { return j.skip(); }
        j.array(|j| {
            if !first { return j.skip(); }
            first = false;
            let mut good = false;
            j.object(|j, k| match k {
                b"type" => { let p = j.plain()?; good = j.text(p) == b"ok"; Some(()) }
                b"response" => j.object(|j, k| match k {
                    b"type" => { let p = j.plain()?; if j.text(p) == b"execute" { Some(()) } else { None } }
                    b"result" => j.object(|j, k| match k {
                        b"cols" => {
                            if cols >= 0 { return None; }
                            let mut n = 0usize;
                            j.array(|j| {
                                let mut name = None;
                                j.object(|j, k| if k == b"name" { name = Some(j.plain()?); Some(()) } else { j.skip() })?;
                                if HEAD + n >= o.len() { small = true; return None; }
                                put(o, HEAD + n, span(name?))?;
                                n += 1;
                                Some(())
                            })?;
                            cols = n as i64;
                            Some(())
                        }
                        b"rows" => {
                            if cols < 1 || rows >= 0 { return None; }
                            let (c, mut n) = (cols as usize, 0usize);
                            j.array(|j| {
                                let base = HEAD + c + n * c * 2;
                                if base + c * 2 > o.len() { small = true; return None; }
                                let mut x = 0usize;
                                j.array(|j| { if x >= c { return None; } cell(j, o, base + x * 2)?; x += 1; Some(()) })?;
                                if x != c { return None; }
                                n += 1;
                                Some(())
                            })?;
                            rows = n as i64;
                            Some(())
                        }
                        b"affected_row_count" => { affected = j.number()?.parse().ok()?; Some(()) }
                        b"last_insert_rowid" => { let s = j.number()?; last = if s == "null" { None } else { Some(s.parse::<i64>().ok()?) }; Some(()) }
                        _ => j.skip(),
                    }),
                    _ => j.skip(),
                }),
                _ => j.skip(),
            })?;
            if good { Some(()) } else { None }
        })
    });
    if small { return -2; }
    if ok.is_none() || first || rows < 0 || cols < 1 || j.peek().is_some() { return -1; }
    o[..HEAD].copy_from_slice(&[rows, cols, affected, last.is_some() as i64, last.unwrap_or(0)]);
    (HEAD as i64 + cols + rows * cols * 2) as i32
}
