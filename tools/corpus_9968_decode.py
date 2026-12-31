#!/usr/bin/env python3
"""V5.0.9968 (R627): decode AATE's own pump.fun corpus (files/corpus_9968/runner_*.bin, other_*.bin from the data export)
to one JSON line per coin record: mint, creator, birth, first seen, graduated, runner flag and every trade
(chain ms, side, SOL, tokens, price in SOL per token, wallet). Layout: lifecycle_apk/native/aate_core/src/corpus.rs."""
import json, struct, sys

B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

def b58(b):
    n = int.from_bytes(b, "big"); s = ""
    while n: n, r = divmod(n, 58); s = B58[r] + s
    return "1" * (len(b) - len(b.lstrip(b"\0"))) + s

def var(buf, i):
    v = s = 0
    while True:
        b = buf[i]; i += 1; v |= (b & 0x7F) << s; s += 7
        if b < 0x80: return v, i

def records(buf):
    i = 0
    while i + 8 <= len(buf):
        ln, magic = struct.unpack_from("<II", buf, i)
        if magic != 0x38364341 or ln < 104 or i + ln > len(buf): raise ValueError(f"bad record at byte {i}")
        r = buf[i:i + ln]; flags = r[9]
        mint, creator = r[12:44], r[44:76]
        birth, seen, grad = struct.unpack_from("<qqq", r, 76)
        nw, nt = struct.unpack_from("<II", r, 100)
        ws = [b58(r[108 + k * 32:140 + k * 32]) for k in range(nw)]
        j = 108 + nw * 32; t = birth if birth > 0 else None; trades = []
        for _ in range(nt):
            z, j = var(r, j); d = (z >> 1) ^ -(z & 1)
            if t is None: t = 0
            t += d
            lam, j = var(r, j); units, j = var(r, j); side = r[j]; j += 1; w, j = var(r, j)
            sol, tok = lam / 1e9, units / 1e6
            trades.append({"t": t, "buy": side == 1, "sol": sol, "tokens": tok, "px": sol / tok if tok > 0 else None,
                           "wallet": ws[w - 1] if w else None})
        yield {"mint": b58(mint), "creator": b58(creator) if any(creator) else None, "birthMs": birth, "firstSeenMs": seen,
               "graduatedMs": grad, "runner": bool(flags & 1), "trades": trades}
        i += ln

if __name__ == "__main__":
    for path in sys.argv[1:]:
        with open(path, "rb") as f:
            for rec in records(f.read()): print(json.dumps(rec))
