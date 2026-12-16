#!/usr/bin/env python3
"""Creator history research for AATE (shadow evidence only; nothing here trades).

For each coin the phone's reports name, find the wallet that created it and what that wallet's EARLIER coins did,
coin by coin, from free public sources (no paid credits):
  - the coin's pump.fun bonding-curve account on a public Solana RPC (creator, curve complete),
  - pump.fun's public coin pages API (creator, the creator's other coins, each coin's caps),
  - RugCheck's public report (creator, creator's tokens).
This file's first job is `probe`: ask every candidate source for a few named coins and keep the raw answers, so the
reader is written against what the sources really return.

Outputs go to --out as JSON. No wallet of the owner, no key and no private data is read or written.
"""
import argparse, hashlib, json, os, sys, time, urllib.request, urllib.error

UA = "Mozilla/5.0 (compatible; creator-history-research)"
PUMP_PROGRAM = "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P"
RPCS = ["https://api.mainnet-beta.solana.com"]
B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"


def b58decode(s):
    n = 0
    for ch in s:
        n = n * 58 + B58.index(ch)
    raw = n.to_bytes((n.bit_length() + 7) // 8, "big") if n else b""
    pad = len(s) - len(s.lstrip("1"))
    return b"\x00" * pad + raw


def b58encode(b):
    n = int.from_bytes(b, "big")
    out = ""
    while n:
        n, r = divmod(n, 58)
        out = B58[r] + out
    pad = len(b) - len(b.lstrip(b"\x00"))
    return "1" * pad + out


_P = 2 ** 255 - 19
_D = (-121665 * pow(121666, _P - 2, _P)) % _P
_I = pow(2, (_P - 1) // 4, _P)


def on_curve(b):
    """True when the 32 bytes are a valid ed25519 point (so NOT a program-derived address)."""
    y = int.from_bytes(b, "little") & ((1 << 255) - 1)
    if y >= _P:
        return False
    y2 = y * y % _P
    x2 = (y2 - 1) * pow((_D * y2 + 1) % _P, _P - 2, _P) % _P
    if x2 == 0:
        return True
    x = pow(x2, (_P + 3) // 8, _P)
    if (x * x - x2) % _P != 0:
        x = x * _I % _P
    return (x * x - x2) % _P == 0


def find_pda(seeds, program):
    pid = b58decode(program).rjust(32, b"\x00")
    for bump in range(255, -1, -1):
        h = hashlib.sha256(b"".join(seeds) + bytes([bump]) + pid + b"ProgramDerivedAddress").digest()
        if not on_curve(h):
            return b58encode(h)
    raise ValueError("no pda")


def curve_address(mint):
    return find_pda([b"bonding-curve", b58decode(mint).rjust(32, b"\x00")], PUMP_PROGRAM)


def http(url, body=None, timeout=25, headers=None):
    """One request. Returns (status, text). Never raises."""
    h = {"User-Agent": UA, "Accept": "application/json"}
    if headers:
        h.update(headers)
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        h["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        try:
            return e.code, e.read().decode("utf-8", "replace")
        except Exception:
            return e.code, ""
    except Exception as e:  # noqa: BLE001 - recorded, not hidden
        return 0, "ERR %s: %s" % (type(e).__name__, e)


def rpc(method, params, url=None):
    return http(url or RPCS[0], {"jsonrpc": "2.0", "id": 1, "method": method, "params": params})


def keep(text, n=6000):
    return text if len(text) <= n else text[:n] + "...[+%d]" % (len(text) - n)


def probe(mints, out):
    os.makedirs(out, exist_ok=True)
    res = {"at": int(time.time()), "mints": {}}
    for m in mints:
        e = {}
        res["mints"][m] = e
        st, tx = http("https://frontend-api-v3.pump.fun/coins/%s" % m)
        e["pump_coin"] = {"status": st, "body": keep(tx)}
        creator = None
        try:
            creator = json.loads(tx).get("creator")
        except Exception:
            pass
        time.sleep(0.5)
        st, tx = http("https://api.rugcheck.xyz/v1/tokens/%s/report" % m)
        e["rugcheck_report"] = {"status": st, "len": len(tx), "body": keep(tx, 3000)}
        try:
            j = json.loads(tx)
            e["rugcheck_keys"] = sorted(j.keys())
            e["rugcheck_creator"] = j.get("creator")
            e["rugcheck_creatorTokens"] = j.get("creatorTokens")
            creator = creator or j.get("creator")
        except Exception:
            pass
        time.sleep(0.5)
        try:
            ca = curve_address(m)
            e["curve"] = ca
            st, tx = rpc("getAccountInfo", [ca, {"encoding": "base64"}])
            e["rpc_curve"] = {"status": st, "body": keep(tx, 1500)}
            try:
                import base64
                v = json.loads(tx)["result"]["value"]
                raw = base64.b64decode(v["data"][0])
                e["curve_owner"] = v["owner"]
                e["curve_len"] = len(raw)
                if len(raw) >= 81:
                    e["curve_complete"] = raw[48]
                    e["curve_creator"] = b58encode(raw[49:81])
                    creator = creator or e["curve_creator"]
            except Exception as ex:  # noqa: BLE001
                e["curve_decode_err"] = str(ex)
        except Exception as ex:  # noqa: BLE001
            e["curve_err"] = str(ex)
        e["creator"] = creator
        time.sleep(0.5)
        st, tx = http("https://api.dexscreener.com/tokens/v1/solana/%s" % m)
        e["dexscreener"] = {"status": st, "body": keep(tx, 1500)}
        st, tx = http("https://api.geckoterminal.com/api/v2/networks/solana/tokens/%s" % m)
        e["gecko_token"] = {"status": st, "body": keep(tx, 1500)}
        if creator:
            for name, url in [
                ("pump_user_created", "https://frontend-api-v3.pump.fun/coins/user-created-coins/%s?offset=0&limit=50&includeNsfw=true" % creator),
                ("pump_user_created_v2", "https://frontend-api-v2.pump.fun/coins/user-created-coins/%s?offset=0&limit=50&includeNsfw=true" % creator),
                ("pump_user", "https://frontend-api-v3.pump.fun/users/%s" % creator),
            ]:
                st, tx = http(url)
                e[name] = {"status": st, "len": len(tx), "body": keep(tx, 9000)}
                time.sleep(0.5)
            st, tx = rpc("getSignaturesForAddress", [creator, {"limit": 1000}])
            try:
                sigs = json.loads(tx)["result"]
                e["rpc_creator_sigs"] = {"status": st, "n": len(sigs), "newest": sigs[0].get("blockTime") if sigs else None,
                                         "oldest": sigs[-1].get("blockTime") if sigs else None}
            except Exception:
                e["rpc_creator_sigs"] = {"status": st, "body": keep(tx, 800)}
            time.sleep(0.5)
            st, tx = rpc("getProgramAccounts", [PUMP_PROGRAM, {"encoding": "base64", "dataSlice": {"offset": 0, "length": 0},
                                                              "filters": [{"memcmp": {"offset": 49, "bytes": creator}}]}])
            e["rpc_gpa_by_creator"] = {"status": st, "len": len(tx), "body": keep(tx, 2500)}
        time.sleep(1.0)
    with open(os.path.join(out, "probe.json"), "w") as f:
        json.dump(res, f, indent=1)
    for m, e in res["mints"].items():
        print(m, "creator", e.get("creator"), {k: (v.get("status") if isinstance(v, dict) else None) for k, v in e.items() if isinstance(v, dict)})


# ───────────────────────── fetch: every named coin's creator and that creator's other coins ─────────────────────────

_last_rpc = [0.0]
_stats = {"rpc_calls": 0, "rpc_retries": 0, "rpc_failed": 0, "rpc_cut_short": 0, "dex_calls": 0, "dex_failed": 0}
RPC_GAP_S = 0.30
ZERO_KEY = "1" * 32
MASS_CURVES = 20000
_deadline = [float("inf")]   # the round's end: a back-off never waits past it


def rpc_ok(method, params, tries=7):
    """A public-RPC call with back-off. Returns the result, or None after [tries] (counted, never hidden)."""
    for i in range(tries):
        gap = RPC_GAP_S - (time.time() - _last_rpc[0])
        if gap > 0:
            time.sleep(gap)
        st, tx = rpc(method, params)
        _last_rpc[0] = time.time()
        _stats["rpc_calls"] += 1
        if st == 200:
            try:
                j = json.loads(tx)
            except Exception:
                j = None
            if isinstance(j, dict) and "result" in j:
                return j["result"]
        _stats["rpc_retries"] += 1
        wait = min(40.0, 1.5 * (2 ** i))
        if time.time() + wait > _deadline[0]:
            _stats["rpc_cut_short"] += 1
            return None
        time.sleep(wait)
    _stats["rpc_failed"] += 1
    return None


def decode_curve(raw):
    """The pump.fun curve account: 8 tag, virtual token, virtual SOL, real token, real SOL, supply (u64 each), complete, creator."""
    if len(raw) < 81:
        return None
    u = lambda o: int.from_bytes(raw[o:o + 8], "little")  # noqa: E731
    return {"vtr": u(8), "vsr": u(16), "rtr": u(24), "rsr": u(32), "complete": raw[48], "creator": b58encode(raw[49:81])}


def chunks(xs, n):
    for i in range(0, len(xs), n):
        yield xs[i:i + n]


def save(state, out):
    state["stats"] = dict(_stats)
    state["saved_at"] = int(time.time())
    tmp = os.path.join(out, "creator_history.json.tmp")
    with open(tmp, "w") as f:
        json.dump(state, f, separators=(",", ":"))
    os.replace(tmp, os.path.join(out, "creator_history.json"))


def fetch(job, out):
    import base64
    os.makedirs(out, exist_ok=True)
    t0 = time.time()
    budget_s = float(job.get("budget_min", 75)) * 60.0
    cap_sig = int(job.get("sig_cap_per_creator", 250))
    short = [False]
    _deadline[0] = t0 + budget_s

    def left():
        r = budget_s - (time.time() - t0)
        return r

    def out_of_time(need):
        if left() < need:
            short[0] = True
            return True
        return False
    path = os.path.join(out, "creator_history.json")
    state = json.load(open(path)) if os.path.exists(path) else {}
    coins = state.setdefault("coins", {})
    creators = state.setdefault("creators", {})
    listed = json.load(open(job["coins"]))["coins"]

    # A. each coin's curve account -> its creator
    todo = [c["mint"] for c in listed if c["mint"] not in coins]
    for part in chunks(todo, 100):
        addrs = [curve_address(m) for m in part]
        vals = (rpc_ok("getMultipleAccounts", [addrs, {"encoding": "base64"}]) or {}).get("value")
        if vals is None:
            continue
        for m, a, v in zip(part, addrs, vals):
            e = {"curve": a}
            if v and v.get("owner") == PUMP_PROGRAM:
                d = decode_curve(base64.b64decode(v["data"][0]))
                if d and d["creator"] == ZERO_KEY:
                    # a curve opened before pump.fun recorded creators: its creator field is empty (millions share it)
                    e.update(creator_source="curve_has_no_creator", complete=d["complete"])
                elif d:
                    e.update(creator=d["creator"], creator_source="curve", complete=d["complete"])
            coins[m] = e
    for m, e in coins.items():   # not a pump.fun curve: RugCheck's public report names the creator
        if e.get("creator") or e.get("rugcheck_asked"):
            continue
        st, tx = http("https://api.rugcheck.xyz/v1/tokens/%s/report" % m)
        e["rugcheck_asked"] = st
        try:
            j = json.loads(tx)
            if j.get("creator"):
                e.update(creator=j["creator"], creator_source="rugcheck", launchpad=(j.get("launchpad") or {}).get("name") if isinstance(j.get("launchpad"), dict) else j.get("launchpad"))
        except Exception:
            pass
        time.sleep(1.0)
    save(state, out)
    print("A coins", len(coins), "with creator", sum(1 for e in coins.values() if e.get("creator")), flush=True)

    # B. every curve the creator opened (one filtered read per creator)
    want = sorted({e["creator"] for e in coins.values() if e.get("creator") and e["creator"] != ZERO_KEY})
    nb = [0]
    for cr in want:
        if cr in creators and creators[cr].get("curves") is not None:
            continue
        if out_of_time(40):
            break
        res = rpc_ok("getProgramAccounts", [PUMP_PROGRAM, {"encoding": "base64", "dataSlice": {"offset": 8, "length": 41},
                                                           "filters": [{"memcmp": {"offset": 49, "bytes": cr}}]}])
        if res is None:
            creators[cr] = {"curves": None, "failed": (creators.get(cr) or {}).get("failed", 0) + 1}
            short[0] = True
            continue
        if len(res) > MASS_CURVES:
            # not one person's launches (a launch service or an empty field): counted, never listed
            creators[cr] = {"curves": {}, "mass": len(res), "mass_grad": sum(1 for r in res if len(base64.b64decode(r["account"]["data"][0])) >= 41 and base64.b64decode(r["account"]["data"][0])[40])}
            continue
        cv = {}
        for r in res:
            raw = base64.b64decode(r["account"]["data"][0])
            if len(raw) < 41:
                continue
            u = lambda o: int.from_bytes(raw[o:o + 8], "little")  # noqa: E731
            cv[r["pubkey"]] = {"vtr": u(0), "vsr": u(8), "rsr": u(24), "c": raw[40]}
        creators[cr] = {"curves": cv}
        nb[0] += 1
        if nb[0] % 10 == 0:
            save(state, out)
    save(state, out)
    print("B creators", len(creators), "curves", sum(len(c["curves"] or {}) for c in creators.values()), "left_s", int(left()),
          "biggest", sorted(((len(c["curves"] or {}) or c.get("mass", 0)), k[:6]) for k, c in creators.items())[-6:], flush=True)

    # D. each named coin's own creation transaction: who signed it and who it named as creator AT BIRTH (the curve's
    #    creator field can be changed later, so the birth event is the proof of who launched the coin)
    CREATE_DISC = bytes([27, 114, 169, 77, 222, 235, 99, 118])
    max_pages = int(job.get("birth_pages", 12))

    def birth_of(mint, e):
        before = e.get("birth_cursor")
        pages = e.get("birth_pages", 0)
        oldest = e.get("birth_oldest")
        while pages < max_pages:
            if out_of_time(15):
                return False
            opt = {"limit": 1000}
            if before:
                opt["before"] = before
            sigs = rpc_ok("getSignaturesForAddress", [e["curve"], opt], tries=5)
            if sigs is None:
                return False
            pages += 1
            e["birth_pages"] = pages
            if sigs:
                oldest = sigs[-1]["signature"]
                before = oldest
                e["birth_cursor"] = before
                e["birth_oldest"] = oldest
            if len(sigs) < 1000:
                break
        else:
            e["birth"] = {"state": "more_than_%d_pages" % max_pages}
            return True
        if not oldest:
            e["birth"] = {"state": "no_signatures"}
            return True
        tx = rpc_ok("getTransaction", [oldest, {"encoding": "json", "maxSupportedTransactionVersion": 0}], tries=5)
        if tx is None:
            return False
        b = {"state": "no_create_event", "sig": oldest, "t": (tx.get("blockTime") or 0) * 1000}
        try:
            keys = tx["transaction"]["message"]["accountKeys"]
            b["signer"] = keys[0]
        except Exception:
            pass
        for line in ((tx.get("meta") or {}).get("logMessages") or []):
            if not line.startswith("Program data: "):
                continue
            try:
                raw = base64.b64decode(line[14:].strip())
            except Exception:
                continue
            if raw[:8] != CREATE_DISC:
                continue
            off = 8
            try:
                for _ in range(3):
                    n = int.from_bytes(raw[off:off + 4], "little")
                    off += 4 + n
                ev_mint = b58encode(raw[off:off + 32]); off += 64
                user = b58encode(raw[off:off + 32]); off += 32
                creator = b58encode(raw[off:off + 32]) if len(raw) >= off + 32 else ""
            except Exception:
                continue
            if ev_mint != mint:
                continue
            b.update(state="ok", user=user, creator=creator)
            break
        e["birth"] = b
        return True

    for c in sorted(listed, key=lambda c: -(c.get("peak_pct") or 0)):
        e = coins.get(c["mint"])
        if not e or not e.get("curve") or e.get("birth") or e.get("creator_source") not in ("curve", "curve_has_no_creator"):
            continue
        if out_of_time(15):
            break
        if not birth_of(c["mint"], e):
            short[0] = True
    save(state, out)
    print("D births", sum(1 for e in coins.values() if e.get("birth")), "left_s", int(left()), flush=True)


    # C1. Dexscreener: a pump.fun curve address is its pair address -> mint, symbol, created time, cap now (30 per call)
    ask = [a for c in creators.values() for a, v in (c["curves"] or {}).items() if "dx" not in v]
    by_addr = {a: v for c in creators.values() for a, v in (c["curves"] or {}).items()}
    n = 0
    for part in chunks(ask, 30):
        if out_of_time(30):
            break
        st, tx = http("https://api.dexscreener.com/latest/dex/pairs/solana/%s" % ",".join(part))
        _stats["dex_calls"] += 1
        if st != 200:
            _stats["dex_failed"] += 1
            time.sleep(5.0 if st == 429 else 1.0)
            continue
        try:
            pairs = json.loads(tx).get("pairs") or []
        except Exception:
            _stats["dex_failed"] += 1
            continue
        got = {}
        for p in pairs:
            got[p.get("pairAddress")] = p
        for a in part:
            p = got.get(a)
            if p is None:
                by_addr[a]["dx"] = 0
                continue
            by_addr[a]["dx"] = 1
            by_addr[a].update(mint=(p.get("baseToken") or {}).get("address"), sym=(p.get("baseToken") or {}).get("symbol"),
                              t=p.get("pairCreatedAt"), fdv=p.get("fdv"), v24=(p.get("volume") or {}).get("h24"), dex=p.get("dexId"))
        n += 1
        if n % 200 == 0:
            save(state, out)
        time.sleep(0.22)
    save(state, out)
    print("C1 dex calls", _stats["dex_calls"], "failed", _stats["dex_failed"], "left_s", int(left()), flush=True)

    # C2. the chain itself for what Dexscreener does not list: a curve's signatures (oldest = its creation when under 1,000)
    order = sorted(creators.items(), key=lambda kv: len(kv[1]["curves"] or {}))
    for cr, c in order:
        done = 0
        for a, v in (c["curves"] or {}).items():
            if out_of_time(20):
                break
            if v.get("t") or "ns" in v:
                continue
            if done >= cap_sig:
                break
            sigs = rpc_ok("getSignaturesForAddress", [a, {"limit": 1000}], tries=5)
            done += 1
            if sigs is None:
                continue
            v["ns"] = len(sigs)
            if sigs:
                v["last"] = sigs[0].get("blockTime")
                if len(sigs) < 1000 and sigs[-1].get("blockTime"):
                    v["t"] = sigs[-1]["blockTime"] * 1000
                    v["tsrc"] = "chain"
                elif sigs[-1].get("blockTime"):
                    v["t_before"] = sigs[-1]["blockTime"] * 1000   # created at or before this (1,000+ transactions)
        if out_of_time(20):
            break
    save(state, out)
    print("C2 rpc", _stats, "left_s", int(left()), flush=True)

    # C3. a completed curve Dexscreener no longer lists as a pump.fun pair: its token account names the mint
    for cr, c in order:
        for a, v in (c["curves"] or {}).items():
            if out_of_time(10):
                break
            if not v.get("c") or v.get("mint") or v.get("mint_asked"):
                continue
            v["mint_asked"] = 1
            for prog in ("TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb", "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"):
                r = rpc_ok("getTokenAccountsByOwner", [a, {"programId": prog}, {"encoding": "jsonParsed"}], tries=4)
                try:
                    v["mint"] = r["value"][0]["account"]["data"]["parsed"]["info"]["mint"]
                    break
                except Exception:
                    continue
    save(state, out)
    # C4. the graduated coins' pools: when the pool opened (= when the curve completed), symbol, cap now
    grads = [(a, v) for c in creators.values() for a, v in (c["curves"] or {}).items() if v.get("c") and v.get("mint") and "gt" not in v]
    for part in chunks(grads, 30):
        if out_of_time(5):
            break
        st, tx = http("https://api.dexscreener.com/tokens/v1/solana/%s" % ",".join(v["mint"] for _, v in part))
        _stats["dex_calls"] += 1
        if st != 200:
            _stats["dex_failed"] += 1
            time.sleep(3.0)
            continue
        try:
            pairs = json.loads(tx)
        except Exception:
            continue
        first = {}
        for p in pairs if isinstance(pairs, list) else []:
            mt = (p.get("baseToken") or {}).get("address")
            if p.get("dexId") == "pumpfun" or not p.get("pairCreatedAt"):
                continue
            if mt not in first or p["pairCreatedAt"] < first[mt]["pairCreatedAt"]:
                first[mt] = p
        for a, v in part:
            p = first.get(v["mint"])
            v["gt"] = p["pairCreatedAt"] if p else 0
            if p:
                v.setdefault("sym", (p.get("baseToken") or {}).get("symbol"))
                v["gfdv"] = p.get("fdv")
        time.sleep(0.25)
    state["complete"] = not short[0]
    save(state, out)
    print("done", _stats, "complete", state["complete"], "left_s", int(left()), flush=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--job", required=True, help="JSON file: {mode, mints|corpus}")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    job = json.load(open(a.job))
    if job["mode"] == "probe":
        probe(job["mints"], a.out)
    elif job["mode"] == "fetch":
        fetch(job, a.out)
    else:
        sys.exit("unknown mode %r" % job["mode"])


if __name__ == "__main__":
    main()
