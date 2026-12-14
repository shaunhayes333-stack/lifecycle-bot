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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--job", required=True, help="JSON file: {mode, mints|corpus}")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    job = json.load(open(a.job))
    if job["mode"] == "probe":
        probe(job["mints"], a.out)
    else:
        sys.exit("unknown mode %r" % job["mode"])


if __name__ == "__main__":
    main()
