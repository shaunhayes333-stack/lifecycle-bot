#!/usr/bin/env python3
"""V5.0.9915 — a coin's own pump.fun bonding-curve trades from the chain, from its birth (fixture builder).

Reads each mint's signatures (getSignaturesForAddress on the mint) and each transaction (getTransaction), and decodes
pump.fun's TradeEvent from the program's self-CPI event instructions and its "Program data:" logs: side, SOL, tokens,
wallet, chain time and the curve's virtual and real reserves after the trade. One JSONL per mint:
  {"sig","slot","t","buy","sol","tok","wallet","vSol","vTok","rSol","rTok"}  (sol/vSol/rSol in SOL, tok/vTok/rTok in tokens)
oldest first. Only the coin's own trades; nothing is pooled. Trades after graduation (PumpSwap) are not on the curve
and are not read here.

  python3 tools/chain_tape_9915.py --out DIR MINT [MINT ...]
"""
import argparse, base64, hashlib, json, os, struct, sys, time, urllib.request, urllib.error

PUMP = "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P"
PAMM = "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA"
WSOL = "So11111111111111111111111111111111111111112"
EVENT_IX = bytes.fromhex("e445a52e51cb9a1d")
TRADE = hashlib.sha256(b"event:TradeEvent").digest()[:8]
B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"


def b58enc(b: bytes) -> str:
    n = int.from_bytes(b, "big"); s = ""
    while n: n, r = divmod(n, 58); s = B58[r] + s
    return "1" * (len(b) - len(b.lstrip(b"\0"))) + s


def b58dec(s: str) -> bytes:
    n = 0
    for c in s: n = n * 58 + B58.index(c)
    raw = n.to_bytes((n.bit_length() + 7) // 8, "big") if n else b""
    return b"\0" * (len(s) - len(s.lstrip("1"))) + raw


_P = 2 ** 255 - 19
_D = (-121665 * pow(121666, _P - 2, _P)) % _P


def _on_curve(b: bytes) -> bool:
    y = int.from_bytes(b, "little") & ((1 << 255) - 1)
    if y >= _P: return False
    u, v = (y * y - 1) % _P, (_D * y * y + 1) % _P
    x2 = u * pow(v, _P - 2, _P) % _P
    return x2 == 0 or pow(x2, (_P - 1) // 2, _P) == 1


def pda(seeds, program: str) -> str:
    """Pure: Solana's find_program_address (highest bump whose hash is off the ed25519 curve)."""
    prog = b58dec(program)
    for bump in range(255, -1, -1):
        h = hashlib.sha256(b"".join(seeds) + bytes([bump]) + prog + b"ProgramDerivedAddress").digest()
        if not _on_curve(h): return b58enc(h)
    raise ValueError("no PDA")


def curve_of(mint: str) -> str:
    """The coin's own pump.fun bonding-curve account: every curve trade writes it, bot noise on the mint does not."""
    return pda([b"bonding-curve", b58dec(mint)], PUMP)


def pool_of(mint: str) -> str:
    """The coin's own canonical PumpSwap pool after graduation (index 0, quote WSOL, created by pump's pool authority)."""
    auth = pda([b"pool-authority", b58dec(mint)], PUMP)
    return pda([b"pool", struct.pack("<H", 0), b58dec(auth), b58dec(mint), b58dec(WSOL)], PAMM)


def pool_trades_of_tx(tx, mint: str, pool: str):
    """Pure, layout-free: one row per transaction from the pool's own vault balances (base = the coin, quote = WSOL).
    SOL into the quote vault is a buy. Several swaps in one transaction net to one row; the wallet is the fee payer."""
    if not tx or (tx.get("meta") or {}).get("err") is not None:
        return []
    meta = tx["meta"]
    def vaults(key):
        out = {}
        for b in meta.get(key) or []:
            if b.get("owner") == pool and b.get("mint") in (mint, WSOL):
                out[(b["mint"], b["accountIndex"])] = float(b["uiTokenAmount"].get("uiAmountString") or 0)
        return out
    pre, post = vaults("preTokenBalances"), vaults("postTokenBalances")
    def total(d, m): return sum(v for (mm, _), v in d.items() if mm == m)
    if not any(m == WSOL for m, _ in post) or not any(m == mint for m, _ in post):
        return []
    dq, db = total(post, WSOL) - total(pre, WSOL), total(post, mint) - total(pre, mint)
    if abs(dq) < 1e-9 or abs(db) < 1e-9 or (dq > 0) == (db > 0):
        return []
    keys = tx["transaction"]["message"]["accountKeys"]
    payer = keys[0] if isinstance(keys[0], str) else keys[0].get("pubkey")
    rs, rt = total(post, WSOL), total(post, mint)
    return [{"mint": mint, "t": (tx.get("blockTime") or 0) * 1000, "buy": dq > 0, "sol": abs(dq), "tok": abs(db),
             "wallet": payer, "vSol": rs, "vTok": rt, "rSol": rs, "rTok": rt, "venue": "pumpswap"}]


def decode_trade(payload: bytes):
    """Pure: a TradeEvent body (after its 8-byte discriminator) to one row, or None."""
    if len(payload) < 32 + 8 + 8 + 1 + 32 + 8 + 32:
        return None
    o = 0
    mint = b58enc(payload[o:o + 32]); o += 32
    sol, tok = struct.unpack_from("<QQ", payload, o); o += 16
    buy = payload[o] == 1; o += 1
    user = b58enc(payload[o:o + 32]); o += 32
    ts, = struct.unpack_from("<q", payload, o); o += 8
    vs, vt, rs, rt = struct.unpack_from("<QQQQ", payload, o)
    return {"mint": mint, "t": ts * 1000, "buy": buy, "sol": sol / 1e9, "tok": tok / 1e6, "wallet": user,
            "vSol": vs / 1e9, "vTok": vt / 1e6, "rSol": rs / 1e9, "rTok": rt / 1e6}


def trades_of_tx(tx, mint: str):
    """Pure: every TradeEvent of [mint] in one getTransaction (json) result."""
    out, seen = [], set()
    if not tx or (tx.get("meta") or {}).get("err") is not None:
        return out
    keys = tx["transaction"]["message"]["accountKeys"]
    keys = [k if isinstance(k, str) else k.get("pubkey") for k in keys]
    lk = (tx.get("meta") or {}).get("loadedAddresses") or {}
    keys = keys + lk.get("writable", []) + lk.get("readonly", [])
    blobs = []
    for grp in (tx.get("meta") or {}).get("innerInstructions") or []:
        for ix in grp.get("instructions", []):
            pid = keys[ix["programIdIndex"]] if ix.get("programIdIndex", 99999) < len(keys) else ""
            if pid == PUMP:
                d = b58dec(ix.get("data", ""))
                if d[:8] == EVENT_IX: blobs.append(d[8:])
    for line in (tx.get("meta") or {}).get("logMessages") or []:
        if line.startswith("Program data: "):
            try: blobs.append(base64.b64decode(line[14:]))
            except Exception: pass
    for d in blobs:
        if d[:8] != TRADE: continue
        r = decode_trade(d[8:])
        if r and r["mint"] == mint:
            k = (r["sol"], r["tok"], r["buy"], r["wallet"])
            if k in seen: continue
            seen.add(k); out.append(r)
    return out


class Rpc:
    def __init__(self, url, rps):
        self.url, self.gap, self.last = url, 1.0 / rps, 0.0

    def call(self, method, params):
        for attempt in range(8):
            wait = self.gap - (time.time() - self.last)
            if wait > 0: time.sleep(wait)
            self.last = time.time()
            body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": params}).encode()
            req = urllib.request.Request(self.url, body, {"Content-Type": "application/json"})
            try:
                with urllib.request.urlopen(req, timeout=40) as r:
                    j = json.loads(r.read())
                if "error" in j:
                    if j["error"].get("code") in (429, -32005, -32429): time.sleep(2 ** attempt); continue
                    raise RuntimeError(j["error"])
                return j["result"]
            except urllib.error.HTTPError as e:
                if e.code == 429 or e.code >= 500: time.sleep(min(30, 2 ** attempt)); continue
                raise
            except (urllib.error.URLError, TimeoutError):
                time.sleep(min(30, 2 ** attempt))
        raise RuntimeError(f"{method} failed")


def batch(rpc, sigs):
    """getTransaction for several signatures in JSON-RPC batches; only the calls refused for rate are asked again."""
    out, todo = [None] * len(sigs), list(range(len(sigs)))
    for attempt in range(12):
        wait = rpc.gap * len(todo) - (time.time() - rpc.last)
        if wait > 0: time.sleep(wait)
        rpc.last = time.time()
        body = json.dumps([{"jsonrpc": "2.0", "id": i, "method": "getTransaction",
                            "params": [sigs[i], {"encoding": "json", "maxSupportedTransactionVersion": 1}]} for i in todo]).encode()
        req = urllib.request.Request(rpc.url, body, {"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                js = json.loads(r.read())
        except urllib.error.HTTPError as e:
            if e.code == 429 or e.code >= 500: time.sleep(min(20, 2 ** attempt)); continue
            raise
        except (urllib.error.URLError, TimeoutError):
            time.sleep(min(20, 2 ** attempt)); continue
        if isinstance(js, dict): js = [js]
        left = []
        for j in js:
            if "result" in j: out[j["id"]] = j["result"]
            elif j.get("error", {}).get("code") in (429, -32005, -32429): left.append(j["id"])
        todo = sorted(set(left) | {i for i in todo if i not in {j.get("id") for j in js}})
        if not todo: return out
        time.sleep(2.5)
    raise RuntimeError("getTransaction batch failed")


def tape(rpc, mint, max_sigs=60000, span_ms=2 * 3_600_000, size=4):
    sigs, before = [], None
    while len(sigs) < max_sigs:
        p = {"limit": 1000}
        if before: p["before"] = before
        page = rpc.call("getSignaturesForAddress", [mint, p])
        if not page: break
        sigs += [s for s in page if s.get("err") is None]
        before = page[-1]["signature"]
        if len(page) < 1000: break
    sigs.reverse()
    born = next((s["blockTime"] for s in sigs if s.get("blockTime")), None)
    if born is not None and span_ms > 0:
        sigs = [s for s in sigs if (s.get("blockTime") or born) * 1000 - born * 1000 <= span_ms]
    rows = []
    for i in range(0, len(sigs), size):
        part = sigs[i:i + size]
        for s, tx in zip(part, batch(rpc, [x["signature"] for x in part])):
            for r in trades_of_tx(tx, mint):
                r.pop("mint"); r["sig"] = s["signature"]; r["slot"] = s.get("slot")
                rows.append(r)
        if i and i % 500 == 0: print(f"  {mint[:8]} {i}/{len(sigs)}", file=sys.stderr, flush=True)
    rows.sort(key=lambda r: (r["slot"] or 0, r["t"]))
    return rows, len(sigs)


def sigs_of(rpc, mint, cache, account=None):
    """All of a mint's signatures, oldest first, cached beside its tape (one getSignaturesForAddress page per 1,000)."""
    if os.path.exists(cache):
        return json.load(open(cache))
    out, before = [], None
    while True:
        p = {"limit": 1000}
        if before: p["before"] = before
        page = rpc.call("getSignaturesForAddress", [account or curve_of(mint), p])
        if not page: break
        out += [[x["signature"], x.get("slot"), x.get("blockTime")] for x in page if x.get("err") is None]
        before = page[-1]["signature"]
        if len(page) < 1000: break
    out.reverse()
    json.dump(out, open(cache + ".part", "w")); os.replace(cache + ".part", cache)
    return out


def window(rpc, mint, out_dir, from_s, to_s, deadline, size=4, venue="curve"):
    """Resumable: decodes this mint's transactions from [from_s] to [to_s] seconds after its first signature, appending
    every row to MINT.rows.jsonl and every finished signature to MINT.seen, so a later run carries on where it stopped."""
    curve = sigs_of(rpc, mint, os.path.join(out_dir, f"{mint}.sigs.json"))
    pool = pool_of(mint) if venue == "amm" else None
    sigs = sigs_of(rpc, mint, os.path.join(out_dir, f"{mint}.amm.sigs.json"), pool) if pool else curve
    if not sigs: return 0, 0, True
    born = next((x[2] for x in (curve or sigs) if x[2]), 0)
    tag = ".amm" if pool else ""
    seen_p, rows_p = os.path.join(out_dir, f"{mint}{tag}.seen"), os.path.join(out_dir, f"{mint}{tag}.rows.jsonl")
    seen = set(open(seen_p).read().split()) if os.path.exists(seen_p) else set()
    todo = [x for x in sigs if from_s <= (x[2] or born) - born <= to_s and x[0] not in seen]
    got = 0
    with open(rows_p, "a") as rf, open(seen_p, "a") as sf:
        for i in range(0, len(todo), size):
            if time.time() > deadline: return got, len(todo) - i, False
            part = todo[i:i + size]
            for x, tx in zip(part, batch(rpc, [y[0] for y in part])):
                if tx is None: continue
                for r in (pool_trades_of_tx(tx, mint, pool) if pool else trades_of_tx(tx, mint)):
                    r.pop("mint"); r["sig"] = x[0]; r["slot"] = x[1]
                    rf.write(json.dumps(r) + "\n"); got += 1
                sf.write(x[0] + "\n")
            rf.flush(); sf.flush()
    return got, 0, True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--rpc", default="https://api.mainnet-beta.solana.com")
    ap.add_argument("--rps", type=float, default=4.0)
    ap.add_argument("--hours", type=float, default=2.0, help="from birth; 0 = all")
    ap.add_argument("mints", nargs="+")
    ap.add_argument("--from-s", type=float, default=None, help="resumable window mode: seconds after the first signature")
    ap.add_argument("--to-s", type=float, default=None)
    ap.add_argument("--budget-s", type=float, default=540.0)
    ap.add_argument("--venue", choices=("curve", "amm"), default="curve")
    a = ap.parse_args()
    if a.from_s is not None:
        os.makedirs(a.out, exist_ok=True)
        rpc = Rpc(a.rpc, a.rps); deadline = time.time() + a.budget_s
        for m in a.mints:
            got, left, done = window(rpc, m, a.out, a.from_s, a.to_s, deadline, venue=a.venue)
            print(f"{m} +{got} trades, {left} left, {'done' if done else 'stopped'}", flush=True)
            if not done and time.time() > deadline: break
        return
    os.makedirs(a.out, exist_ok=True)
    rpc = Rpc(a.rpc, a.rps)
    for m in a.mints:
        path = os.path.join(a.out, f"{m}.jsonl")
        if os.path.exists(path): print(f"{m} kept"); continue
        try:
            rows, n = tape(rpc, m, span_ms=int(a.hours * 3_600_000))
        except Exception as e:
            print(f"{m} FAILED {e}", flush=True); continue
        with open(path + ".part", "w") as f:
            for r in rows: f.write(json.dumps(r) + "\n")
        os.replace(path + ".part", path)
        print(f"{m} sigs={n} trades={len(rows)}", flush=True)


if __name__ == "__main__":
    main()
