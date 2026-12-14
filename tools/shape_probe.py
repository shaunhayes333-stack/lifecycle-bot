#!/usr/bin/env python3
"""Probe free per-trade sources for one or two coins and store the answers' heads (so answer shapes are read, not guessed)."""
import json, os, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from shape_paths import get, GT

M = ["6LfDExcrN6Z64AXnwYzgmC3HLofpXxx7iavaUT6bpump", "CUfWcpV5Hb2zJaFk8YbrNmqSqFhnwFZ6vJ1ZMxegpump"]
POOL = {"6LfDExcrN6Z64AXnwYzgmC3HLofpXxx7iavaUT6bpump": "FJgefZqW7bTBkFqbMY8XQLnNhSP8RpGd8UHBzSoPXr9H"}
P = "https://frontend-api-v3.pump.fun"
urls = []
for m in M:
    urls += [
        ("t0", f"{P}/trades/all/{m}?limit=100&offset=0&minimumSize=0"),
        ("t100", f"{P}/trades/all/{m}?limit=100&offset=100&minimumSize=0"),
        ("t5000", f"{P}/trades/all/{m}?limit=100&offset=5000&minimumSize=0"),
        ("t50000", f"{P}/trades/all/{m}?limit=100&offset=50000&minimumSize=0"),
        ("tcount", f"{P}/trades/count/{m}?minimumSize=0"),
        ("tasc", f"{P}/trades/all/{m}?limit=100&offset=0&minimumSize=0&order=ASC&sort=timestamp"),
        ("tlatest", f"{P}/trades/latest"),
        ("coin_v2", f"{P}/coins-v2/{m}"),
        ("coin_search", f"{P}/coins/search?searchTerm={m}&limit=1&offset=0&sort=market_cap&order=DESC&includeNsfw=true"),
        ("candles_v2", f"{P}/candlesticks-v2/{m}?offset=0&limit=1000&timeframe=1"),
        ("coins_latest", f"{P}/coins/latest"),
        ("coins_for_you", f"{P}/coins/for-you?offset=0&limit=50&includeNsfw=true"),
        ("coins_cur", f"{P}/coins/currently-live?offset=0&limit=50&includeNsfw=true"),
        ("coins_list2", f"{P}/coins?offset=0&limit=50&sort=created_timestamp&order=DESC&includeNsfw=true&complete=false"),
    ]
for m, pool in POOL.items():
    urls += [("gt_trades", f"{GT}/networks/solana/pools/{pool}/trades"),
             ("gt_ohlcv_1m", f"{GT}/networks/solana/pools/{pool}/ohlcv/minute?aggregate=1&limit=1000&currency=usd"),
             ("gt_ohlcv_1s", f"{GT}/networks/solana/pools/{pool}/ohlcv/second?aggregate=1&limit=1000&currency=usd"),
             ("gt_ohlcv_15s", f"{GT}/networks/solana/pools/{pool}/ohlcv/second?aggregate=15&limit=1000&currency=usd")]
res = []
for name, u in urls:
    code, text = get(u)
    time.sleep(6.5 if "geckoterminal" in u else 1.0)
    res.append({"name": name, "url": u, "code": code, "len": len(text), "head": text[:2200], "tail": text[-700:] if len(text) > 3000 else ""})
    print(name, code, len(text), flush=True)
os.makedirs(sys.argv[1], exist_ok=True)
json.dump(res, open(os.path.join(sys.argv[1], "probe2.json"), "w"), indent=1)
