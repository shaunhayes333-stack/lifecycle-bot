#!/usr/bin/env python3
"""Fetch each named coin's own price / volume path from free public sources, coin by coin (pattern matcher test data).

Runs in CI (the phone and CI can reach these hosts; the build sessions cannot). One JSON file per coin, written as it
arrives so a rate limit or a timeout keeps what was already read. Sources, in order, each recorded per coin:
  pump   pump.fun one-minute candles (swap-api v2, then frontend v3) for mints ending in "pump"
  gt     GeckoTerminal pools + one-minute OHLCV (free tier, about 30 calls a minute). Data provided by GeckoTerminal.
Probe mode stores the head of each raw answer for a few coins so the answer shapes are known, not guessed.
No wallet data, no keys. Standard library only.
"""
import json, os, sys, time, urllib.request, urllib.error

UA = {"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126 Safari/537.36", "Accept": "application/json"}
GT = "https://api.geckoterminal.com/api/v2"
T0 = time.time()
BUDGET_S = float(os.environ.get("SHAPE_BUDGET_S", "2400"))
gt_closed_until = 0.0
gt_fail_streak = 0


def get(url, timeout=25):
    """(code, text). Never raises."""
    try:
        req = urllib.request.Request(url, headers=UA)
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.getcode(), r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        try:
            body = e.read().decode("utf-8", "replace")
        except Exception:
            body = ""
        return e.code, body
    except Exception as e:  # noqa
        return 0, type(e).__name__ + ": " + str(e)[:200]


def js(text):
    try:
        return json.loads(text)
    except Exception:
        return None


def num(v):
    try:
        f = float(v)
        return f if f == f else None
    except Exception:
        return None


def ms(v):
    f = num(v)
    if f is None:
        return None
    return int(f * 1000) if f < 1e11 else int(f)


def bars_from_objects(arr):
    out = []
    for o in arr or []:
        if not isinstance(o, dict):
            continue
        t = ms(o.get("timestamp", o.get("time", o.get("t"))))
        vals = [num(o.get(k, o.get(k[0]))) for k in ("open", "high", "low", "close")]
        vol = num(o.get("volume", o.get("v")))
        if t is None or any(x is None or x <= 0 for x in vals):
            continue
        out.append([t] + vals + [vol if vol is not None else 0.0])
    out.sort()
    return out


def pump_candles(mint, created_ms=None):
    tried = []
    routes = [
        ("swap2", f"https://swap-api.pump.fun/v2/coins/{mint}/candles?interval=1m&limit=1000&currency=USD"),
        ("front3", f"https://frontend-api-v3.pump.fun/candlesticks/{mint}?offset=0&limit=1000&timeframe=1"),
    ]
    if created_ms:
        routes.insert(1, ("adv2", f"https://advanced-api-v2.pump.fun/v2/coins/{mint}/candles?interval=1m&limit=1000&currency=USD&createdTs={created_ms}"))
    for name, url in routes:
        code, text = get(url)
        time.sleep(0.7)
        j = js(text)
        arr = j if isinstance(j, list) else ((j or {}).get("candles") or (j or {}).get("data") or []) if isinstance(j, dict) else []
        bars = bars_from_objects(arr)
        tried.append({"route": name, "code": code, "n": len(bars)})
        if bars:
            return bars, tried, name
    return [], tried, None


def gt_get(url):
    global gt_closed_until, gt_fail_streak
    if time.time() < gt_closed_until:
        return 429, ""
    for k in range(3):
        code, text = get(url)
        time.sleep(2.3)
        if code == 200:
            gt_fail_streak = 0
            return code, text
        if code == 404:
            return code, text
        if code == 429:
            time.sleep(25)
        else:
            time.sleep(4)
    gt_fail_streak += 1
    if gt_fail_streak >= 4:
        gt_closed_until = time.time() + 300
        gt_fail_streak = 0
    return code, text


def iso_s(v):
    try:
        import datetime
        return int(datetime.datetime.strptime(v, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=datetime.timezone.utc).timestamp())
    except Exception:
        return None


def gt_trades(pool, mint):
    """Last trades of one pool (free tier: up to 300 from the past 24 h), oldest first IN THE PROVIDER'S OWN ORDER (trades
    inside one second keep their order). Row: [sec, buy 1/0, price in quote token per coin, quote amount, usd, trader]."""
    code, text = gt_get(f"{GT}/networks/solana/pools/{pool}/trades")
    out = []
    for d in ((js(text) or {}).get("data") or []):
        a = d.get("attributes") or {}
        t = iso_s(a.get("block_timestamp"))
        if a.get("to_token_address") == mint:      # the coin was received: a buy of the coin
            buy, px, amt = 1, num(a.get("price_to_in_currency_token")), num(a.get("from_token_amount"))
        elif a.get("from_token_address") == mint:  # the coin was given: a sell
            buy, px, amt = 0, num(a.get("price_from_in_currency_token")), num(a.get("to_token_amount"))
        else:
            continue
        if t is None or px is None or px <= 0:
            continue
        out.append([t, buy, px, amt or 0.0, num(a.get("volume_in_usd")) or 0.0, (a.get("tx_from_address") or "")[:10]])
    out.reverse()                     # the provider lists newest first
    out.sort(key=lambda r: r[0])      # stable: same-second trades keep the provider's order
    return code, out


def gt_path(mint, decision_ms):
    rec = {"pools": [], "code": None, "trades": []}
    code, text = gt_get(f"{GT}/networks/solana/tokens/{mint}/pools?page=1")
    rec["code"] = code
    j = js(text) or {}
    data = j.get("data") or []
    data = sorted(data, key=lambda p: -(num((p.get("attributes") or {}).get("reserve_in_usd")) or 0))
    # the curve pool (pump.fun) first when present: it holds the launch
    data.sort(key=lambda p: 0 if "pump-fun" in json.dumps(p.get("relationships", {})) and "pumpswap" not in json.dumps(p.get("relationships", {})) else 1)
    allbars = {}
    for p in data[:2]:
        a = p.get("attributes") or {}
        dex = (((p.get("relationships") or {}).get("dex") or {}).get("data") or {}).get("id")
        before = int(decision_ms / 1000) + 900 * 60
        before = min(before, int(time.time()))
        code2, text2 = gt_get(f"{GT}/networks/solana/pools/{a.get('address')}/ohlcv/minute?aggregate=1&limit=1000&before_timestamp={before}&currency=usd")
        rows = (((js(text2) or {}).get("data") or {}).get("attributes") or {}).get("ohlcv_list") or []
        n = 0
        for r in rows:
            try:
                t = int(r[0]) * 1000
                o, h, l, c, v = (float(x) for x in r[1:6])
            except Exception:
                continue
            if min(o, h, l, c) <= 0:
                continue
            n += 1
            cur = allbars.get(t)
            if cur is None or v > cur[5]:
                allbars[t] = [t, o, h, l, c, v]
        tcode, trades = (None, [])
        if len(rec["pools"]) < 2:
            tcode, trades = gt_trades(a.get("address"), mint)
            rec["trades"] += trades
        tx = (a.get("transactions") or {}).get("h24") or {}
        rec["pools"].append({"address": a.get("address"), "dex": dex, "reserve_usd": num(a.get("reserve_in_usd")),
                             "created_at": a.get("pool_created_at"), "code": code2, "n": n, "trades_code": tcode,
                             "trades_n": len(trades), "h24_buys": tx.get("buys"), "h24_sells": tx.get("sells"),
                             "h24_traders": tx.get("unique_traders"), "h24_usd": num((a.get("volume_usd") or {}).get("h24"))})
    rec["trades"].sort(key=lambda r: r[0])
    code3, text3 = gt_get(f"{GT}/networks/solana/tokens/{mint}")
    ta = ((js(text3) or {}).get("data") or {}).get("attributes") or {}
    rec["token"] = {"code": code3, "name": ta.get("name"), "symbol": ta.get("symbol"), "supply": num(ta.get("normalized_total_supply")),
                    "launchpad": ta.get("launchpad_details")}
    return sorted(allbars.values()), rec


PROBES = [
    ("pump_swap2_1m", "https://swap-api.pump.fun/v2/coins/{m}/candles?interval=1m&limit=1000&currency=USD"),
    ("pump_swap2_1s", "https://swap-api.pump.fun/v2/coins/{m}/candles?interval=1s&limit=1000&currency=USD"),
    ("pump_swap2_15s", "https://swap-api.pump.fun/v2/coins/{m}/candles?interval=15s&limit=1000&currency=USD"),
    ("pump_swap2_5s", "https://swap-api.pump.fun/v2/coins/{m}/candles?interval=5s&limit=1000&currency=USD"),
    ("pump_swap1_1m", "https://swap-api.pump.fun/v1/coins/{m}/candles?interval=1m&limit=1000&currency=USD"),
    ("pump_front3_candles", "https://frontend-api-v3.pump.fun/candlesticks/{m}?offset=0&limit=1000&timeframe=1"),
    ("pump_front3_coin", "https://frontend-api-v3.pump.fun/coins/{m}"),
    ("pump_front3_trades", "https://frontend-api-v3.pump.fun/trades/all/{m}?limit=200&offset=0&minimumSize=0"),
    ("pump_swap1_trades", "https://swap-api.pump.fun/v1/coins/{m}/trades?limit=100"),
    ("pump_swap2_trades", "https://swap-api.pump.fun/v2/coins/{m}/trades?limit=100"),
    ("pump_adv2_coin", "https://advanced-api-v2.pump.fun/coins/metadata-and-trades/{m}"),
    ("gt_pools", GT + "/networks/solana/tokens/{m}/pools?page=1"),
    ("gt_token", GT + "/networks/solana/tokens/{m}"),
    ("dexscreener_token", "https://api.dexscreener.com/tokens/v1/solana/{m}"),
]
LISTS = [
    ("pump_front3_latest", "https://frontend-api-v3.pump.fun/coins?offset=0&limit=50&sort=created_timestamp&order=DESC&includeNsfw=true"),
    ("pump_adv2_list", "https://advanced-api-v2.pump.fun/coins/list?sortBy=creationTime&limit=50"),
    ("gt_new_pools", GT + "/networks/solana/new_pools?page=1"),
    ("gt_trending", GT + "/networks/solana/trending_pools?page=1&duration=1h"),
]


def probe(coins, out_dir):
    res = {"at": int(time.time()), "coins": {}, "lists": {}}
    for c in coins:
        m = c["mint"]
        res["coins"][m] = {}
        for name, url in PROBES:
            code, text = get(url.format(m=m))
            time.sleep(2.3 if "geckoterminal" in url else 0.8)
            res["coins"][m][name] = {"code": code, "len": len(text), "head": text[:1500], "tail": text[-400:] if len(text) > 1900 else ""}
    for name, url in LISTS:
        code, text = get(url)
        time.sleep(2.3)
        res["lists"][name] = {"code": code, "len": len(text), "head": text[:2500]}
    with open(os.path.join(out_dir, "probe.json"), "w") as f:
        json.dump(res, f, indent=1)
    print("probe written", {m: {k: v["code"] for k, v in d.items()} for m, d in res["coins"].items()})
    print({k: v["code"] for k, v in res["lists"].items()})


def order(coins):
    run = sorted([c for c in coins if c["kind"] == "runner"], key=lambda c: -(c.get("peak_pct") or 0))
    oth = [c for c in coins if c["kind"] != "runner"]
    out = []
    while run or oth:
        out += run[:3]
        run = run[3:]
        out += oth[:1]
        oth = oth[1:]
    return out


def fetch(coins, out_dir, limit=None):
    paths = os.path.join(out_dir, "paths")
    os.makedirs(paths, exist_ok=True)
    done = 0
    for c in order(coins):
        m = c["mint"]
        fp = os.path.join(paths, m + ".json")
        if os.path.exists(fp):
            try:
                old = json.load(open(fp))
                if old.get("ord") == 1 and (old.get("gt_bars") or old.get("gt_trades") or old.get("tries", 0) >= 2):
                    continue
            except Exception:
                old = {}
        else:
            old = {}
        if time.time() - T0 > BUDGET_S or (limit and done >= limit):
            break
        rec = {"mint": m, "symbol": c.get("symbol"), "kind": c.get("kind"), "decision_ms": c.get("decision_ms"),
               "peak_pct": c.get("peak_pct"), "fetched_at": int(time.time()), "tries": old.get("tries", 0) + 1, "ord": 1}
        # pump.fun candle routes answered 410 / 404 / 530 on 14 Dec 2026 (probe.json), so they are not called per coin
        gbars, grec = gt_path(m, c.get("decision_ms") or int(time.time() * 1000))
        rec["gt_bars"], rec["gt"] = gbars, grec
        rec["gt_trades"] = grec.pop("trades", [])
        with open(fp, "w") as f:
            json.dump(rec, f, separators=(",", ":"))
        done += 1
        print(f"{done} {m[:6]} {c.get('kind')} gt={len(gbars)} trades={len(rec['gt_trades'])} gtcode={grec['code']} t={int(time.time()-T0)}s", flush=True)
    return done


def snapshot(out_dir, pages=5):
    """Newest Solana pools right now, whatever they turn into: the natural mix to test against (no runner label)."""
    fp = os.path.join(out_dir, "controls_snapshot.json")
    if os.path.exists(fp):
        return
    pools = []
    for pg in range(1, pages + 1):
        code, text = gt_get(f"{GT}/networks/solana/new_pools?page={pg}")
        for d in ((js(text) or {}).get("data") or []):
            a = d.get("attributes") or {}
            rel = d.get("relationships") or {}
            base = (((rel.get("base_token") or {}).get("data") or {}).get("id") or "").replace("solana_", "")
            dex = (((rel.get("dex") or {}).get("data") or {}).get("id"))
            pools.append({"pool": a.get("address"), "mint": base, "dex": dex, "created_at": a.get("pool_created_at"), "name": a.get("name")})
    seen, uniq = set(), []
    for p in pools:
        if p["pool"] and p["pool"] not in seen:
            seen.add(p["pool"])
            uniq.append(p)
    with open(fp, "w") as f:
        json.dump({"at": int(time.time()), "pools": uniq}, f, indent=1)
    print("snapshot", len(uniq), flush=True)


def controls(out_dir, min_age_s=2400, limit=None):
    """Read each snapshot pool's own trades and minute bars once it is at least min_age_s old."""
    fp = os.path.join(out_dir, "controls_snapshot.json")
    if not os.path.exists(fp):
        print("fetched 0")
        return
    snap = json.load(open(fp))
    if time.time() - snap["at"] < min_age_s:
        print("controls too young", int(time.time() - snap["at"]))
        return
    cdir = os.path.join(out_dir, "controls")
    os.makedirs(cdir, exist_ok=True)
    done = 0
    for p in snap["pools"]:
        out = os.path.join(cdir, p["pool"] + ".json")
        if os.path.exists(out):
            continue
        if time.time() - T0 > BUDGET_S or (limit and done >= limit):
            break
        tcode, trades = gt_trades(p["pool"], p["mint"])
        code3, text3 = gt_get(f"{GT}/networks/solana/tokens/{p['mint']}")
        ta = ((js(text3) or {}).get("data") or {}).get("attributes") or {}
        code2, text2 = gt_get(f"{GT}/networks/solana/pools/{p['pool']}/ohlcv/minute?aggregate=1&limit=1000&currency=usd")
        rows = (((js(text2) or {}).get("data") or {}).get("attributes") or {}).get("ohlcv_list") or []
        bars = []
        for r in rows:
            try:
                bars.append([int(r[0]) * 1000] + [float(x) for x in r[1:6]])
            except Exception:
                pass
        bars.sort()
        rec = dict(p)
        rec.update({"kind": "control", "snapshot_at": snap["at"], "fetched_at": int(time.time()), "trades_code": tcode,
                    "gt_trades": trades, "ohlcv_code": code2, "gt_bars": bars, "ord": 1, "symbol": ta.get("symbol"),
                    "token": {"code": code3, "supply": num(ta.get("normalized_total_supply")), "launchpad": ta.get("launchpad_details")}})
        with open(out, "w") as f:
            json.dump(rec, f, separators=(",", ":"))
        done += 1
        print(f"control {done} {p['mint'][:6]} trades={len(trades)} bars={len(bars)} t={int(time.time()-T0)}s", flush=True)
    print("fetched", done)


def main():
    mode, coins_file, out_dir = sys.argv[1], sys.argv[2], sys.argv[3]
    os.makedirs(out_dir, exist_ok=True)
    coins = json.load(open(coins_file))["coins"]
    if mode == "snapshot":
        snapshot(out_dir)
    elif mode == "controls":
        controls(out_dir, limit=int(sys.argv[4]) if len(sys.argv) > 4 else None)
    elif mode == "probe":
        pick = [c for c in order(coins) if c["mint"].endswith("pump")][:2] + [c for c in coins if c["kind"] == "scanned"][:1]
        probe(pick, out_dir)
    elif mode == "fetch":
        n = fetch(coins, out_dir, limit=int(sys.argv[4]) if len(sys.argv) > 4 else None)
        print("fetched", n)


if __name__ == "__main__":
    main()
