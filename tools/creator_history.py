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


_retry_after = [0.0]   # the wait the service asked for on its last refusal (seconds; 0 = it did not say)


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
            _retry_after[0] = float(e.headers.get("Retry-After") or 0)
        except Exception:
            _retry_after[0] = 0.0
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
_stats = {"rpc_calls": 0, "rpc_retries": 0, "rpc_failed": 0, "rpc_cut_short": 0, "dex_calls": 0, "dex_failed": 0, "batch_calls": 0, "batch_failed": 0, "batch_answers": 0, "batch_given_up": 0}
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
        asked = _retry_after[0] if st == 429 else 0.0
        _retry_after[0] = 0.0
        wait = min(30.0, asked + 0.5) if asked > 0 else min(40.0, 1.5 * (2 ** i))
        if asked > 0:
            _stats["waits_as_asked"] = _stats.get("waits_as_asked", 0) + 1
        if time.time() + wait > _deadline[0]:
            _stats["rpc_cut_short"] += 1
            return None
        time.sleep(wait)
    _stats["rpc_failed"] += 1
    return None


_batch = [8]   # curves per grouped request; drops to 1 when the service will not answer grouped requests


def rpc_batch(method, params_list):
    """Several calls of one method in one request. Returns {index: result} for those answered; {} when the request failed."""
    gap = RPC_GAP_S - (time.time() - _last_rpc[0])
    if gap > 0:
        time.sleep(gap)
    st, tx = http(RPCS[0], [{"jsonrpc": "2.0", "id": i, "method": method, "params": p} for i, p in enumerate(params_list)], timeout=40)
    _last_rpc[0] = time.time()
    _stats["batch_calls"] += 1
    out = {}
    if st == 200:
        try:
            j = json.loads(tx)
        except Exception:
            j = None
        if isinstance(j, list):
            for r in j:
                if isinstance(r, dict) and "result" in r and isinstance(r.get("id"), int):
                    out[r["id"]] = r["result"]
    if not out:
        _stats["batch_failed"] += 1
    else:
        _stats["batch_answers"] += len(out)
    return out


def decode_curve(raw):
    """The pump.fun curve account: 8 tag, virtual token, virtual SOL, real token, real SOL, supply (u64 each), complete, creator."""
    if len(raw) < 81:
        return None
    u = lambda o: int.from_bytes(raw[o:o + 8], "little")  # noqa: E731
    return {"vtr": u(8), "vsr": u(16), "rtr": u(24), "rsr": u(32), "complete": raw[48], "creator": b58encode(raw[49:81])}


def chunks(xs, n):
    for i in range(0, len(xs), n):
        yield xs[i:i + n]


_saver = [None]   # a shard saves only its own answers (a small delta), the base job saves the whole record


def save(state, out):
    if _saver[0] is not None:
        return _saver[0](state, out)
    state["stats"] = dict(_stats)
    state["saved_at"] = int(time.time())
    tmp = os.path.join(out, "creator_history.json.tmp")
    with open(tmp, "w") as f:
        json.dump(state, f, separators=(",", ":"))
    os.replace(tmp, os.path.join(out, "creator_history.json"))


def fetch(job, out, shard=None, base=None):
    """shard None: everything in one job. shard "base": creators and their curves only (A, B).
    shard k (1..shards): the per-coin and per-curve reads (D, C2, C3, C4) for its share of the keys, on the base job's record."""
    import base64
    import hashlib as _hh
    nsh = int(job.get("shards", 1))
    do_base = shard in (None, "base")

    def mine(key):
        return shard in (None, "base") or int.from_bytes(_hh.sha256(key.encode()).digest()[:4], "big") % nsh == shard - 1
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
    path = base if isinstance(shard, int) else os.path.join(out, "creator_history.json")
    state = json.load(open(path)) if os.path.exists(path) else {}
    coins = state.setdefault("coins", {})
    creators = state.setdefault("creators", {})
    BIRTH_KEYS = ("birth", "birth_cursor", "birth_pages", "birth_oldest", "meta", "meta_tried")
    CURVE_KEYS = ("ns", "last", "t", "tsrc", "t_before", "mint", "mint_asked", "gt", "sym", "gfdv")
    if isinstance(shard, int):
        base_complete = bool(state.get("complete"))
        dpath = os.path.join(out, "delta_%d.json" % shard)
        delta = json.load(open(dpath)) if os.path.exists(dpath) else {}
        for m, b in (delta.get("births") or {}).items():
            if m in coins:
                coins[m].update(b)
        idx = {a: v for c in creators.values() for a, v in (c.get("curves") or {}).items()}
        for a, f in (delta.get("curves") or {}).items():
            if a in idx:
                idx[a].update(f)

        def save_delta(st, o):
            d = {"shard": shard, "shards": nsh, "saved_at": int(time.time()), "stats": dict(_stats),
                 "base_saved_at": st.get("saved_at"), "complete": bool(st.get("shard_complete")),
                 "births": {m: {k: e[k] for k in BIRTH_KEYS if k in e} for m, e in coins.items() if mine(m) and any(k in e for k in BIRTH_KEYS)},
                 "curves": {a: {k: v[k] for k in CURVE_KEYS if k in v} for c in creators.values() for a, v in (c.get("curves") or {}).items()
                            if mine(a) and any(k in v for k in CURVE_KEYS)}}
            tmp = dpath + ".tmp"
            with open(tmp, "w") as f:
                json.dump(d, f, separators=(",", ":"))
            os.replace(tmp, dpath)
        _saver[0] = save_delta
    listed = json.load(open(job["coins"]))["coins"]

    # A. each coin's curve account -> its creator
    todo = [c["mint"] for c in listed if c["mint"] not in coins] if do_base else []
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
    for m, e in (coins.items() if do_base else []):   # not a pump.fun curve: RugCheck's public report names the creator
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
    want = sorted({e["creator"] for e in coins.values() if e.get("creator") and e["creator"] != ZERO_KEY}) if do_base else []
    # a coin whose creation record names another creator than its curve shows now: that creator's coins are read too
    extra = job.get("extra_creators")
    if do_base and extra and os.path.exists(extra):
        want = sorted(set(want) | {c for c in json.load(open(extra)) if isinstance(c, str) and c != ZERO_KEY})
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

    if shard == "base":
        state["complete"] = (not short[0]) and all(c in creators and creators[c].get("curves") is not None for c in want)
        save(state, out)
        print("base done", _stats, "complete", state["complete"], flush=True)
        return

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
        return birth_from(mint, e, oldest, via="curve")

    def birth_from(mint, e, oldest, via="metadata"):
        tx = rpc_ok("getTransaction", [oldest, {"encoding": "json", "maxSupportedTransactionVersion": 0}], tries=5)
        if tx is None:
            return False
        b = {"state": "no_create_event", "sig": oldest, "t": (tx.get("blockTime") or 0) * 1000, "via": via}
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

    # D0. the short route: a coin made with the classic token program has a metadata account that only its creation
    #     (and a rare later edit) touches, so that account's oldest signature is the coin's creation transaction
    METAPLEX = "metaqbxxUerdq28cj1RbAWkYQm3ybzjb6a8bt518x1s"
    todo_meta = [c["mint"] for c in listed if c["mint"] in coins and mine(c["mint"]) and "meta" not in coins[c["mint"]]
                 and not coins[c["mint"]].get("birth") and coins[c["mint"]].get("curve")]
    for part in chunks(todo_meta, 100):
        if out_of_time(20):
            break
        metas = [find_pda([b"metadata", b58decode(METAPLEX).rjust(32, b"\x00"), b58decode(m).rjust(32, b"\x00")], METAPLEX) for m in part]
        vals = (rpc_ok("getMultipleAccounts", [metas, {"encoding": "base64", "dataSlice": {"offset": 0, "length": 0}}]) or {}).get("value")
        if vals is None:
            short[0] = True
            continue
        for m, a, v in zip(part, metas, vals):
            coins[m]["meta"] = a if v else ""
    for c in sorted(listed, key=lambda c: (not ("CREATOR_REPEAT" in ((c.get("gate") or "") + (c.get("admission") or "") + (c.get("fdg") or ""))), -(c.get("peak_pct") or 0))):
        e = coins.get(c["mint"]) or {}
        if not mine(c["mint"]) or e.get("birth") or not e.get("meta") or e.get("meta_tried"):
            continue
        if out_of_time(15):
            break
        sigs = rpc_ok("getSignaturesForAddress", [e["meta"], {"limit": 1000}], tries=5)
        if sigs is None:
            short[0] = True
            continue
        e["meta_tried"] = len(sigs)
        if not sigs or len(sigs) >= 1000:
            continue
        if not birth_from(c["mint"], e, sigs[-1]["signature"]):
            short[0] = True
            e.pop("meta_tried", None)
        elif (e.get("birth") or {}).get("state") != "ok":
            e.pop("birth", None)   # that transaction was not the creation: the long route below still applies
    save(state, out)
    print("D0 births by metadata", sum(1 for e in coins.values() if (e.get("birth") or {}).get("via") == "metadata"),
          "coins with metadata", sum(1 for e in coins.values() if e.get("meta")), "left_s", int(left()), flush=True)

    def is_rep(c):
        return "CREATOR_REPEAT" in ((c.get("gate") or "") + (c.get("admission") or "") + (c.get("fdg") or "") + (c.get("binding") or ""))

    def births(pick, pages):
        nonlocal max_pages
        max_pages = pages
        for c in sorted(listed, key=lambda c: -(c.get("peak_pct") or 0)):
            e = coins.get(c["mint"])
            if not pick(c) or not e or not e.get("curve") or e.get("creator_source") not in ("curve", "curve_has_no_creator") or not mine(c["mint"]):
                continue
            b = e.get("birth")
            if b and not (str(b.get("state", "")).startswith("more_than_") and e.get("birth_pages", 0) < pages):
                continue
            e.pop("birth", None)
            if out_of_time(15):
                break
            if not birth_of(c["mint"], e):
                short[0] = True
        save(state, out)
        print("D births", sum(1 for e in coins.values() if e.get("birth")), "left_s", int(left()), flush=True)

    # the coins the live rule refused as a repeat creator come first, read as deep as it takes
    births(is_rep, int(job.get("birth_pages_refused", 60)))

    # then the coins whose creator shows one to three coins: the creation record says whether that is who launched it
    def few(c):
        e = coins.get(c["mint"]) or {}
        cv = (creators.get(e.get("creator")) or {}).get("curves")
        return cv is not None and 0 < len(cv) <= 3
    if int(job.get("birth_pages_few", 30)) > 0:
        births(few, int(job.get("birth_pages_few", 30)))

    # C2. the chain itself, one read per curve: its newest 1,000 signatures. The newest = the curve's last activity (for a
    #     completed curve that is when it graduated); the oldest = its creation when it has under 1,000.
    #     Order: every graduated curve first (a creator's proven outcomes), then every curve of a creator with few coins,
    #     then a fixed sample of each big creator's other curves (chosen by a hash of the address, not by outcome).
    import hashlib as _h
    sample_n = int(job.get("sample_per_creator", 40))
    small_n = int(job.get("date_all_up_to", 60))
    order = sorted(creators.items(), key=lambda kv: len(kv[1]["curves"] or {}))

    def date_curve(a, v):
        sigs = rpc_ok("getSignaturesForAddress", [a, {"limit": 1000}], tries=5)
        if sigs is None:
            return False
        v["ns"] = len(sigs)
        if sigs:
            v["last"] = sigs[0].get("blockTime")
            if len(sigs) < 1000 and sigs[-1].get("blockTime"):
                v["t"] = sigs[-1]["blockTime"] * 1000
                v["tsrc"] = "chain"
            elif sigs[-1].get("blockTime"):
                v["t_before"] = sigs[-1]["blockTime"] * 1000   # created at or before this (1,000+ transactions)
        return True

    def want_passes():
        for cr, c in order:   # 1: graduated curves
            for a, v in (c["curves"] or {}).items():
                if v.get("c") and "ns" not in v and mine(a):
                    yield a, v
        for cr, c in order:   # 2: every curve of a creator with few coins
            if len(c["curves"] or {}) <= small_n:
                for a, v in (c["curves"] or {}).items():
                    if "ns" not in v and mine(a):
                        yield a, v
        for cr, c in order:   # 3: a fixed sample of a big creator's curves
            cv = c["curves"] or {}
            if len(cv) > small_n:
                pick = sorted(cv, key=lambda a: _h.sha256(a.encode()).digest())[:sample_n]
                c["sample"] = pick
                for a in pick:
                    if "ns" not in cv[a] and mine(a):
                        yield a, cv[a]

    def take(v, sigs):
        v["ns"] = len(sigs)
        if sigs:
            v["last"] = sigs[0].get("blockTime")
            if len(sigs) < 1000 and sigs[-1].get("blockTime"):
                v["t"] = sigs[-1]["blockTime"] * 1000
                v["tsrc"] = "chain"
            elif sigs[-1].get("blockTime"):
                v["t_before"] = sigs[-1]["blockTime"] * 1000   # created at or before this (1,000+ transactions)

    n = 0
    fails = 0
    todo = list(want_passes())
    i = 0
    while i < len(todo):
        if out_of_time(12):
            break
        if _batch[0] > 1:
            part = todo[i:i + _batch[0]]
            got = rpc_batch("getSignaturesForAddress", [[a, {"limit": 1000}] for a, _ in part])
            if not got:
                fails += 1
                if fails >= 3:
                    _batch[0] = 1   # the service will not answer grouped requests: one curve per request from here
                    _stats["batch_given_up"] += 1
                else:
                    time.sleep(min(20.0, 3.0 * fails))
                continue
            fails = 0
            for k, (a, v) in enumerate(part):
                if isinstance(got.get(k), list):
                    take(v, got[k])
                else:
                    short[0] = True   # left for the next round
            i += len(part)
            n += len(part)
        else:
            a, v = todo[i]
            if not date_curve(a, v):
                short[0] = True
            i += 1
            n += 1
        if n % 150 < (_batch[0] if _batch[0] > 1 else 1):
            save(state, out)
    save(state, out)
    print("C2 dated", sum(1 for c in creators.values() for v in (c["curves"] or {}).values() if "ns" in v), "rpc", _stats, "left_s", int(left()), flush=True)

    # D again: every other named coin's creation transaction, biggest runner first
    if int(job.get("birth_pages", 12)) > 0:
        births(lambda c: True, int(job.get("birth_pages", 12)))

    # C3. a completed curve Dexscreener no longer lists as a pump.fun pair: its token account names the mint
    name_n = int(job.get("name_graduates_per_creator", 8))
    top = sorted(listed, key=lambda c: -(c.get("peak_pct") or 0))[:int(job.get("name_graduates_top_coins", 20))]
    named_cr = set()
    for c in list(top) + [c for c in listed if is_rep(c)]:
        e = coins.get(c["mint"]) or {}
        for k in (e.get("creator"), (e.get("birth") or {}).get("creator")):
            if k:
                named_cr.add(k)
    for cr in sorted(named_cr):
        cv = (creators.get(cr) or {}).get("curves") or {}
        gs = sorted([(a, v) for a, v in cv.items() if v.get("c") and v.get("last")], key=lambda av: -av[1]["last"])[:name_n]
        for a, v in gs:
            if out_of_time(10):
                break
            if v.get("mint") or v.get("mint_asked") or not mine(a):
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
    grads = [(a, v) for c in creators.values() for a, v in (c["curves"] or {}).items() if v.get("c") and v.get("mint") and "gt" not in v and mine(a)]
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
    if isinstance(shard, int):
        state["shard_complete"] = (not short[0]) and base_complete
    save(state, out)
    print("done", _stats, "complete", state["complete"], "left_s", int(left()), flush=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--job", required=True, help="JSON file: {mode, mints|corpus}")
    ap.add_argument("--out", required=True)
    ap.add_argument("--shard", default=None, help='"base" or 1..shards')
    ap.add_argument("--base", default=None, help="the base job's creator_history.json (read only) for a numbered shard")
    a = ap.parse_args()
    job = json.load(open(a.job))
    if job["mode"] == "probe":
        probe(job["mints"], a.out)
    elif job["mode"] == "fetch":
        sh = None if a.shard is None else ("base" if a.shard == "base" else int(a.shard))
        fetch(job, a.out, sh, a.base)
    else:
        sys.exit("unknown mode %r" % job["mode"])


if __name__ == "__main__":
    main()
