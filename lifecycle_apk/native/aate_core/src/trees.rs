//! One regression tree of engine/truth/TreeRanker8737.kt grow(): the same sums in the same order over the same rows.
//! `d` (f64 words): [n, nf, nRows, nFeats, bins, depth, minLeafW, l2, lr], then g[n], w[n], then node output: 6 words a node.
//! `ix` (i32): the sampled rows, a scratch copy of the same length, then the sampled columns. `b` (u8): the bins, column by column.
pub const HEAD: usize = 9;
const MAX_BINS: usize = 256;

struct Fit<'a> { n: usize, feats: &'a [i32], bins: usize, depth: usize, min_leaf: f64, l2: f64, lr: f64, g: &'a [f64], w: &'a [f64], b: &'a [u8], out: &'a mut [f64], nodes: usize }

fn build(f: &mut Fit, rows: &mut [i32], scratch: &mut [i32], depth: usize) -> Option<usize> {
    let node = f.nodes;
    f.nodes += 1;
    let (mut sg, mut sw) = (0.0f64, 0.0f64);
    for &i in rows.iter() { let i = i as usize; let w = *f.w.get(i)?; sg += *f.g.get(i)? * w; sw += w; }
    f.out.get_mut(node * 6..node * 6 + 6)?.copy_from_slice(&[-1.0, 0.0, 0.0, -1.0, -1.0, f.lr * sg / (sw + f.l2)]);
    if depth >= f.depth || sw < 2.0 * f.min_leaf { return Some(node); }
    let parent = sg * sg / (sw + f.l2);
    let (mut best, mut bf, mut bs, mut bnl) = (0.0f64, usize::MAX, 0usize, false);
    for &fi in f.feats {
        let col = f.b.get(fi as usize * f.n..(fi as usize + 1) * f.n)?;
        let mut h = [[0.0f64; 2]; MAX_BINS];
        for &i in rows.iter() { let i = i as usize; let s = &mut h[*col.get(i)? as usize]; let w = f.w[i]; s[0] += f.g[i] * w; s[1] += w; }
        let (mut lg, mut lw) = (0.0f64, 0.0f64);
        let nan = h[f.bins];
        for b in 0..f.bins - 1 {
            lg += h[b][0]; lw += h[b][1];
            for side in 0..2 {
                let (lgg, lww) = if side == 1 { (lg + nan[0], lw + nan[1]) } else { (lg + 0.0, lw + 0.0) };
                let (rgg, rww) = (sg - lgg, sw - lww);
                if lww < f.min_leaf || rww < f.min_leaf { continue; }
                let gain = lgg * lgg / (lww + f.l2) + rgg * rgg / (rww + f.l2) - parent;
                if gain > best { best = gain; bf = fi as usize; bs = b; bnl = side == 1; }
            }
        }
    }
    if bf == usize::MAX { return Some(node); }
    let col = f.b.get(bf * f.n..(bf + 1) * f.n)?;
    let (mut l, mut r) = (0usize, 0usize);
    for k in 0..rows.len() {
        let i = rows[k]; let b = col[i as usize] as usize;
        if if b == f.bins { bnl } else { b <= bs } { rows[l] = i; l += 1; } else { *scratch.get_mut(r)? = i; r += 1; }
    }
    rows.get_mut(l..)?.copy_from_slice(scratch.get(..r)?);
    let (lr, rr) = rows.split_at_mut(l);
    let left = build(f, lr, scratch, depth + 1)?;
    let right = build(f, rr, scratch, depth + 1)?;
    f.out.get_mut(node * 6..node * 6 + 5)?.copy_from_slice(&[bf as f64, bs as f64, bnl as u8 as f64, left as f64, right as f64]);
    Some(node)
}

/// The number of nodes written, or -1 when a size does not add up.
pub fn grow(d: &mut [f64], ix: &mut [i32], b: &[u8]) -> i32 {
    let h: [f64; HEAD] = match d.get(..HEAD) { Some(h) => { let mut o = [0.0; HEAD]; o.copy_from_slice(h); o } None => return -1 };
    let (n, nf, nr, nfe, bins, depth) = (h[0] as usize, h[1] as usize, h[2] as usize, h[3] as usize, h[4] as usize, h[5] as usize);
    if n == 0 || nr == 0 || nr > n || nfe > nf || bins < 2 || bins >= MAX_BINS || depth > 16 { return -1; }
    if b.len() < n * nf || d.len() < HEAD + 2 * n || ix.len() < 2 * nr + nfe { return -1; }
    let (rows, rest) = ix.split_at_mut(nr);
    let (scratch, feats) = rest.split_at_mut(nr);
    let feats = &feats[..nfe];
    if rows.iter().any(|&i| i < 0 || i as usize >= n) || feats.iter().any(|&f| f < 0 || f as usize >= nf) { return -1; }
    let (gw, out) = d[HEAD..].split_at_mut(2 * n);
    let (g, w) = gw.split_at(n);
    let mut f = Fit { n, feats, bins, depth, min_leaf: h[6], l2: h[7], lr: h[8], g, w, b, out, nodes: 0 };
    match build(&mut f, rows, scratch, 0) { Some(_) => f.nodes as i32, None => -1 }
}
