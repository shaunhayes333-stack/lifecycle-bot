#!/usr/bin/env python3
"""AATE growth replay: the measuring stick for R134 / R135 / R150.

Owner, 14 December Brisbane: "this work actually has to have an end resulting in actual profitable doubling!!! no
exceptions" and "we have to lift everything". R135 scores every part of the meme trader on one objective: the expected
log-growth of the balance per trade after fees, mean ln(1 + f*r), at the stake fraction f the bot trades from $25.

This tool grades a build on that objective from true market prices, coin by coin:

  corpus   read the phone's pipeline reports and write one record per coin the bot saw, bought or refused:
           when it was first heard and first decided, the lane, what stopped it, and what was banked.
  fetch    pull true 1-minute prices for every corpus coin from GeckoTerminal's public API (free, 30 calls a
           minute; "Data provided by GeckoTerminal"). Runs on GitHub Actions; the bot's phone is not involved.
  grade    replay every decision on those prices with the exits the build ships (read from its Kotlin source),
           after the measured fixed costs, venue fees, app fee, price impact and rung slip, and score:
             * the build as it decided: the coins it bought, each run on its own path with this build's exit;
             * every refusing door: what its refused coins would have done to a $25 balance, the coins that ran
               (4x+) and the coins that did not, separately;
             * coin by coin for every runner: when it was buyable, what its chart showed before the decision,
               what stopped the bot, and what this build's exit banks on it.
  test     python3 tools/test_growth_replay.py

The order of reading follows the owner's 12 December data standard: start from the coins that ran, coin by coin,
then test the same signals on coins that did not run; nothing is graded on averages over every coin seen.

Pure standard library. No live authority: this grades; it changes no gate, size or exit (R130).
"""
import argparse
import datetime as _dt
import hashlib
import json
import math
import os
import re
import sys
import time
import urllib.error
import urllib.request
from collections import defaultdict

BRISBANE = _dt.timezone(_dt.timedelta(hours=10))

# ── Money model (each figure is measured or read from source; see docs/forensics/growth-replay.md) ──
START_USD = 25.0
GOAL_USD = 1_000_000.0
SOL_USD = 57.27                 # 9512 replay's SOL price (docs/forensics/9512-growth-replay.md)
MIN_TICKET_SOL = 0.0515         # route-minimum ticket, owner's 8370 small-stakes choice
STAKE_FRACTION = MIN_TICKET_SOL * SOL_USD / START_USD   # 0.118: the f R135 grades at
FIXED_ROUND_TRIP_SOL = 0.000756  # CostMeter measured fixed round trip (tips, priority, base), R2:2432
APP_FEE = 0.005                 # 0.5 % of every buy (CostTrim8151.kt:35)
# Venue fee per side, charged by the pool on top of the price the candles show.
VENUE_FEE = {"pump-fun": 0.0125, "pumpswap": 0.0030, "pump-swap": 0.0030, "meteora": 0.0025, "default": 0.0025}
RUNNER_PEAK_PCT = 300.0         # a runner: +300 % (4x) over the price at the bot's first decision (RunnerCapture8017)
DEFAULT_LATENCY_MS = 5_000      # R133: decision to landing target; measured p50 buys 5.1-5.2 s (exec5s9115)

GT_BASE = "https://api.geckoterminal.com/api/v2"


# ═════════════════════════════════════════ the build's exit, read from its source ═════════════════════════════════════════

ENGINE = "app/src/main/kotlin/com/lifecyclebot/engine/"
DOCTRINE_SOURCES = {
    # name: (file under lifecycle_apk/, regex, fallback)
    "stop_pct": (ENGINE + "CoinExit9452.kt", r"DOCTRINE_STOP_PCT_9462\s*=\s*([0-9.]+)", 15.0),
    "stop_max_pct": (ENGINE + "CoinExit9452.kt", r"DOCTRINE_STOP_MAX_PCT_9462\s*=\s*([0-9.]+)", 25.0),
    "r_default_pct": (ENGINE + "CoinExit9452.kt", r"R_DEFAULT_PCT_9452\s*=\s*([0-9.]+)", 12.0),
    "take_r": (ENGINE + "CoinExit9452.kt", r"TAKE_R_9452\s*=\s*([0-9.]+)", 2.0),
    "take_frac": (ENGINE + "CoinExit9452.kt", r"TAKE_FRAC_9452\s*=\s*([0-9.]+)", 0.5),
    "trail_share": (ENGINE + "CoinExit9452.kt", r"TRAIL_SHARE_9452\s*=\s*([0-9.]+)", 0.30),
    "trail_arm_pct": (ENGINE + "RunnerDoctrine8584.kt", r"TRAIL_ARM_PEAK_PCT_8630\s*=\s*([0-9.]+)", 25.0),
    "keep": (ENGINE + "RunnerDoctrine8584.kt", r"KEEP_8584\s*=\s*([0-9.]+)", 0.55),
    "ramp_from": (ENGINE + "RunnerDoctrine8584.kt", r"RAMP_FROM_8784\s*=\s*([0-9.]+)", 1.8),
    "launch_ride_from_pct": (ENGINE + "RunnerDoctrine8584.kt", r"LAUNCH_RIDE_FROM_PCT_8941\s*=\s*([0-9.]+)", 900.0),
    "rung_slip": (ENGINE + "SpikeCapture7943.kt", r"CAPTURE_SLIP_7945\s*=\s*([0-9.]+)", 0.05),
}
LADDER_SOURCE = (ENGINE + "RunnerGrab7967.kt", r"TIERS_7967[^=]*=\s*listOf\(([^)]*)\)",
                 [(100.0, 0.25), (400.0, 0.18), (900.0, 0.25), (2900.0, 0.25), (9900.0, 0.25), (29900.0, 0.22)])
# Lanes whose green side the runner doctrine owns (RunnerDoctrine8584.memeLane8584 / CoinExit9452 V5.0.9456).
DOCTRINE_LANES = {"SHITCOIN", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "MANIPULATED", "DIP_HUNTER"}


def _read(path):
    with open(path, encoding="utf-8") as fh:
        return fh.read()


def _num(text):
    return float(text.replace("_", ""))


def read_doctrine(apk_root):
    """The exit this build ships, read from its own Kotlin constants. Returns (doctrine, provenance)."""
    d, prov = {}, {}
    for name, (rel, rx, fallback) in DOCTRINE_SOURCES.items():
        path = os.path.join(apk_root, rel) if apk_root else None
        val, src = fallback, "fallback"
        if path and os.path.exists(path):
            m = re.search(rx, _read(path))
            if m:
                val, src = _num(m.group(1)), rel
        d[name], prov[name] = val, src
    rel, rx, fallback = LADDER_SOURCE
    ladder, src = fallback, "fallback"
    path = os.path.join(apk_root, rel) if apk_root else None
    if path and os.path.exists(path):
        m = re.search(rx, _read(path), re.S)
        if m:
            pairs = re.findall(r"([0-9_.]+)\s+to\s+([0-9_.]+)", m.group(1))
            if pairs:
                ladder, src = [(_num(a), _num(b)) for a, b in pairs], rel
    d["ladder"], prov["ladder"] = ladder, src
    return d, prov


def doctrine_hash(d):
    return hashlib.sha256(json.dumps(d, sort_keys=True).encode()).hexdigest()[:12]


# ═════════════════════════════════════════ reading the phone's reports ═════════════════════════════════════════

MINT = r"[1-9A-HJ-NP-Za-km-z]{32,44}"
RUNNER_ROW = re.compile(r"^\s+(" + MINT + r")\s+(.*?)\s+([+-]\d+)%\s+lane=(\S+)\s+stage=(\S+)\s+gate=(\S+)\s+downstream=(\S+)(.*)$")
EXEC_ROW = re.compile(r"^\s+(BUY|SELL)\s+(.+?)\s+(\S+):\s+decided->call.*?\bmint=(" + MINT + r")\s+confirmMs=(\d+)")
RECENT_ROW = re.compile(r"^\s+(\d\d:\d\d:\d\d)\.\d+\s+(BUY|SELL)\s+LIVE\s+(\S+)\s+sol=([0-9.]+)\s+pnl=([+-][0-9.]+).*?\blane=(\S+).*?\bcost=([0-9.]+)")
SELECTED_ROW = re.compile(r"^\s+selected\s+(" + MINT + r")\s+symbol=(.*?)\s+cap=(\S+)\s+liq=(\S+)\s+ageMin=(\S+)\s+chg1h=(\S+)\s+tx1h=(\S+)")


def _kv(rest):
    """key=value fields of a report row; bracketed values keep their spaces."""
    out, i, n = {}, 0, len(rest)
    while i < n:
        m = re.compile(r"([A-Za-z][A-Za-z0-9_]*)=").search(rest, i)
        if not m:
            break
        key, j = m.group(1), m.end()
        if j < n and rest[j] == "[":
            depth, k = 0, j
            while k < n:
                if rest[k] == "[":
                    depth += 1
                elif rest[k] == "]":
                    depth -= 1
                    if depth == 0:
                        break
                k += 1
            out[key], i = rest[j + 1:k], k + 1
        else:
            k = j
            while k < n and rest[k] != " ":
                k += 1
            out[key], i = rest[j:k], k
    return out


def _ms(v):
    try:
        x = int(v)
        return x if x > 1_600_000_000_000 else None
    except (TypeError, ValueError):
        return None


def _pct(v):
    if v is None:
        return None
    m = re.match(r"^([+-]?[0-9.]+)%?$", str(v))
    return float(m.group(1)) if m else None


def capture_ms(path, text):
    m = re.search(r"(\d{8})_\d{6}", os.path.basename(path))
    c = re.search(r"Captured at:\s+(\d\d):(\d\d):(\d\d)\.(\d+)", text)
    if not (m and c):
        return None
    day = _dt.datetime.strptime(m.group(1), "%Y%m%d")
    t = _dt.datetime(day.year, day.month, day.day, int(c.group(1)), int(c.group(2)), int(c.group(3)), tzinfo=BRISBANE)
    return int(t.timestamp() * 1000)


def parse_report(path):
    """One report -> {meta, runners[], trades[], selected[]}. Every value is the phone's own, with its line."""
    text = open(path, encoding="utf-8", errors="replace").read()
    lines = text.splitlines()
    cap = capture_ms(path, text)
    b = re.search(r"Build:\s+(\S+)", text)
    meta = {"report": os.path.basename(path), "captured_ms": cap, "build": b.group(1) if b else None}
    section, runners, buys, sells, recent, selected = "", [], [], [], [], []
    full_mints = set(re.findall(r"\b(" + MINT + r")\b", text))
    for no, line in enumerate(lines, 1):
        if line.startswith("===== "):
            section = line
            continue
        if "RUNNERS, COIN BY COIN" in section:
            m = RUNNER_ROW.match(line)
            if m:
                mint, sym, peak, lane, stage, gate, down, rest = m.groups()
                kv = _kv(rest.replace(" | ", " "))
                runners.append({
                    "mint": mint, "symbol": sym.strip(), "peak_pct": float(peak), "lane": lane, "stage": stage,
                    "gate": gate, "downstream": down, "line": no,
                    "position_lane": kv.get("positionLane"), "setup": kv.get("setup"),
                    "banked_pct": _pct(kv.get("banked")), "entry_ms": _ms(kv.get("entryMs")),
                    "close_ms": _ms(kv.get("closeMs")), "peak_ms": _ms(kv.get("peakMs")),
                    "detected_ms": _ms(kv.get("detectedMs")), "first_heard_ms": _ms(kv.get("firstHeardMs9479")),
                    "first_decision_ms": _ms(kv.get("firstDecisionMs9479")), "native_ms": _ms(kv.get("nativeMs")),
                    "window_ms": _ms(kv.get("windowMs")), "liq_usd": _pct((kv.get("liq") or "").lstrip("$")),
                    "qualified": [q for q in (kv.get("qualified") or "").split(",") if q],
                    "admission": kv.get("admission"), "fdg": kv.get("fdg"), "binding": kv.get("binding"),
                    "route": kv.get("route"), "window_cost_pct": _pct(kv.get("windowCost")),
                    "hard_safety_passed": kv.get("hardSafetyPassed") == "true", "src": kv.get("src"),
                    "birth": kv.get("birth"),
                })
            continue
        m = EXEC_ROW.match(line)
        if m:
            side, sym, lane_or_reason, mint, conf = m.groups()
            (buys if side == "BUY" else sells).append(
                {"mint": mint, "symbol": sym.strip(), "lane" if side == "BUY" else "reason": lane_or_reason,
                 "confirm_ms": int(conf), "line": no})
            continue
        m = RECENT_ROW.match(line)
        if m and cap:
            hhmmss, side, pref, sol, pnl, lane, cost = m.groups()
            day = _dt.datetime.fromtimestamp(cap / 1000, BRISBANE)
            hh, mm, ss = (int(x) for x in hhmmss.split(":"))
            at = int(day.replace(hour=hh, minute=mm, second=ss, microsecond=0).timestamp() * 1000)
            if at > cap:
                at -= 86_400_000
            full = sorted(x for x in full_mints if x.startswith(pref))
            reason = re.search(r"\breason=(\S+)", line)
            recent.append({"side": side, "prefix": pref, "mint": full[0] if len(full) == 1 else None, "at_ms": at,
                           "sol": float(sol), "pnl_sol": float(pnl), "lane": lane, "cost_sol": float(cost),
                           "reason": reason.group(1) if reason else None, "line": no})
            continue
        if "BOT IMPROVEMENT EVIDENCE" in section:
            m = SELECTED_ROW.match(line)
            if m:
                mint, sym, capu, liq, age, chg, tx = m.groups()
                sweep = re.search(r"sweepAgeMs=(\d+)", text)
                selected.append({"mint": mint, "symbol": sym, "cap_usd": float(capu), "liq_usd": float(liq),
                                 "age_min": float(age), "chg1h_pct": float(chg), "tx1h": float(tx), "line": no,
                                 "at_ms": cap - int(sweep.group(1)) if (cap and sweep) else cap})
    return {"meta": meta, "runners": runners, "buys": buys, "sells": sells, "recent": recent, "selected": selected}


def build_corpus(reports):
    """Merge reports into one record per coin. A coin's first decision and verdict are the earliest seen."""
    coins = {}

    def coin(mint, symbol):
        c = coins.get(mint)
        if c is None:
            c = coins[mint] = {"mint": mint, "symbol": symbol, "sources": [], "runner": None, "trades": [],
                               "scanner": None}
        return c

    builds = []
    for path in reports:
        r = parse_report(path)
        builds.append(r["meta"])
        tag = r["meta"]["report"]
        for row in r["runners"]:
            c = coin(row["mint"], row["symbol"])
            c["sources"].append(f"{tag}:{row['line']}")
            prev = c["runner"]
            if prev is None or (row.get("first_decision_ms") or 9e18) < (prev.get("first_decision_ms") or 9e18) \
                    or (row.get("entry_ms") and not prev.get("entry_ms")):
                c["runner"] = dict(row, report=tag, build=r["meta"]["build"])
        sells = {s["mint"]: s for s in r["sells"]}
        for b in r["buys"]:
            c = coin(b["mint"], b["symbol"])
            s = sells.get(b["mint"])
            pnl = next((x for x in r["recent"] if x["side"] == "SELL" and x["mint"] == b["mint"]), None)
            t = {"lane": b["lane"], "entry_ms": b["confirm_ms"], "build": r["meta"]["build"],
                 "exit_ms": s["confirm_ms"] if s and s["confirm_ms"] > b["confirm_ms"] else None,
                 "exit_reason": s["reason"] if s else None, "source": f"{tag}:{b['line']}",
                 "banked_pct": round(100.0 * pnl["pnl_sol"] / pnl["cost_sol"], 2) if pnl and pnl["cost_sol"] else None}
            if not any(x["entry_ms"] == t["entry_ms"] for x in c["trades"]):
                c["trades"].append(t)
                c["sources"].append(t["source"])
        for s in r["selected"]:
            c = coin(s["mint"], s["symbol"])
            if c["scanner"] is None:
                c["scanner"] = dict(s, report=tag)
                c["sources"].append(f"{tag}:{s['line']}")
    out = []
    for c in coins.values():
        rn = c["runner"] or {}
        decision = rn.get("first_decision_ms") or rn.get("native_ms") or rn.get("detected_ms")
        first_trade = min((t["entry_ms"] for t in c["trades"]), default=None)
        scan_at = (c["scanner"] or {}).get("at_ms")
        anchor = min(x for x in (decision, first_trade, scan_at) if x) if any((decision, first_trade, scan_at)) else None
        c["decision_ms"] = decision or first_trade or scan_at
        c["window_from_ms"] = anchor
        c["kind"] = ("runner" if c["runner"] else "traded" if c["trades"] else "scanned")
        out.append(c)
    out.sort(key=lambda c: (-(c["runner"] or {}).get("peak_pct", -1e9), c["mint"]))
    return {"builds": builds, "coins": out}


# ═════════════════════════════════════════ true prices ═════════════════════════════════════════

def _get(url, tries=4, pause=2.2):
    last = None
    for k in range(tries):
        try:
            req = urllib.request.Request(url, headers={"Accept": "application/json;version=20230302",
                                                       "User-Agent": "aate-growth-replay/1"})
            with urllib.request.urlopen(req, timeout=30) as resp:
                time.sleep(pause)        # 30 calls a minute, the free tier
                return json.load(resp)
        except urllib.error.HTTPError as e:
            last = e
            if e.code == 404:
                time.sleep(pause)
                return None
            time.sleep(15 if e.code == 429 else 4 * (k + 1))
        except Exception as e:   # network
            last = e
            time.sleep(4 * (k + 1))
    raise RuntimeError(f"GET failed {url}: {last}")


def fetch_prices(corpus, out_path, before_min=30, after_min=960, max_pools=2):
    """1-minute OHLCV for every corpus coin from its decision window, stitched across its pools (curve, then pool)."""
    prices = {}
    if os.path.exists(out_path):
        prices = json.load(open(out_path)).get("coins", {})
    coins = [c for c in corpus["coins"] if c.get("window_from_ms")]
    for i, c in enumerate(coins):
        mint = c["mint"]
        if mint in prices and prices[mint].get("bars"):
            continue
        rec = {"pools": [], "bars": [], "error": None}
        try:
            pools = _get(f"{GT_BASE}/networks/solana/tokens/{mint}/pools?page=1") or {}
            data = sorted(pools.get("data", []), key=lambda p: -float(p["attributes"].get("reserve_in_usd") or 0))
            frm = c["window_from_ms"] // 1000 - before_min * 60
            until = frm + (before_min + after_min) * 60
            merged = {}
            for p in data[:max_pools]:
                a = p["attributes"]
                dex = ((p.get("relationships") or {}).get("dex") or {}).get("data", {}).get("id", "")
                base_is_mint = ((p.get("relationships") or {}).get("base_token") or {}).get("data", {}).get("id", "") \
                    .endswith(mint)
                rec["pools"].append({"address": a["address"], "dex": dex, "reserve_usd": a.get("reserve_in_usd"),
                                     "created": a.get("pool_created_at"), "base_is_mint": base_is_mint})
                ohlcv = _get(f"{GT_BASE}/networks/solana/pools/{a['address']}/ohlcv/minute?aggregate=1&limit=1000"
                             f"&before_timestamp={until}&currency=usd&token={'base' if base_is_mint else 'quote'}")
                for row in ((ohlcv or {}).get("data", {}).get("attributes", {}).get("ohlcv_list") or []):
                    ts, o, h, l, cl, v = row
                    if ts < frm or not (o and h and l and cl):
                        continue
                    have = merged.get(ts)
                    if have is None or v > have[5]:
                        merged[ts] = [int(ts), float(o), float(h), float(l), float(cl), float(v or 0), dex]
            rec["bars"] = [merged[t] for t in sorted(merged)]
        except Exception as e:  # recorded, never hidden
            rec["error"] = str(e)[:300]
        prices[mint] = rec
        if i % 10 == 0:
            json.dump({"source": "GeckoTerminal public API (Data provided by GeckoTerminal)",
                       "fetched_utc": _dt.datetime.utcnow().isoformat() + "Z", "coins": prices}, open(out_path, "w"))
            print(f"fetched {i + 1}/{len(coins)}", flush=True)
    json.dump({"source": "GeckoTerminal public API (Data provided by GeckoTerminal)",
               "fetched_utc": _dt.datetime.utcnow().isoformat() + "Z", "coins": prices}, open(out_path, "w"))
    return prices


# ═════════════════════════════════════════ the replay ═════════════════════════════════════════

def line8584(peak_mult, keep):
    return max(1.05, 1.0 + 0.5 * (peak_mult - 1.0)) if peak_mult < 2.0 else max(1.5, peak_mult * keep)


def line_with_stop(peak_mult, stop_pct, keep, ramp_from):
    """RunnerDoctrine8584.lineWithStop8719, mirrored."""
    half = line8584(peak_mult, keep)
    if not (stop_pct > 0):
        return half
    with_stop = peak_mult * (1.0 - min(stop_pct, 95.0) / 100.0)
    if peak_mult >= 2.0:
        return half
    base = max(1.05, min(half, with_stop))
    if peak_mult <= ramp_from:
        return base
    t = (peak_mult - ramp_from) / (2.0 - ramp_from)
    return max(base, min(half, base + (line8584(2.0, keep) - base) * t))


def venue_fee(dex):
    d = (dex or "").lower()
    for k, v in VENUE_FEE.items():
        if k != "default" and k in d:
            return v
    return VENUE_FEE["default"]


def impact(stake_usd, liq_usd):
    """Constant-product price impact of one side: stake against half the pool's liquidity."""
    if not liq_usd or liq_usd <= 0:
        return 0.0
    x = liq_usd / 2.0
    return stake_usd / (x + stake_usd)


def simulate_exit(bars, i0, entry_px, doctrine, lane, rider=False, worst_case=True):
    """Run the build's exit on 1-minute bars from bar i0. Returns (gross multiple banked, exit bar index, tags).

    Doctrine lanes (CoinExit9452 V5.0.9456): the loss side is the stop at -stop_pct; the green side is the doctrine
    ladder (TIERS_7967, rung_slip per rung) and the doctrine trail (lineWithStop8719 armed from +trail_arm_pct).
    Other lanes: CoinExit9452 R units — stop -R, break-even after +R, half at +take_r*R, then trail max(R, share*peak).
    Inside a bar the order of high and low is unknown: worst_case=True takes the low first (stops before rungs).
    """
    stop = doctrine["stop_pct"]
    held, banked, peak, tags, taken, armed_be = 1.0, 0.0, 1.0, [], False, False
    ladder = list(doctrine["ladder"])
    slip = doctrine["rung_slip"]
    doctrine_lane = lane in DOCTRINE_LANES
    r = doctrine["r_default_pct"]
    for i in range(i0, len(bars)):
        _, o, h, l, c = bars[i][:5]
        mo, mh, ml, mc = o / entry_px, h / entry_px, l / entry_px, c / entry_px
        seq = ([ml, mh] if worst_case else [mh, ml]) if i > i0 else [mh, ml]
        for m in [mo] + seq + [mc]:
            if doctrine_lane:
                if m <= 1.0 - stop / 100.0 and peak < 1.0 + doctrine["trail_arm_pct"] / 100.0:
                    px = min(m, 1.0 - stop / 100.0) if m is mo else 1.0 - stop / 100.0
                    return banked + held * px, i, tags + ["STOP"]
                peak = max(peak, m)
                gain = (peak - 1.0) * 100.0
                while ladder and gain >= ladder[0][0] and not (rider and gain < doctrine["launch_ride_from_pct"]):
                    lv, share = ladder.pop(0)
                    sell = held * share
                    banked += sell * (1.0 + lv / 100.0) * (1.0 - slip)
                    held -= sell
                    tags.append(f"RUNG+{int(lv)}")
                arm = doctrine["trail_arm_pct"] if not rider else doctrine["launch_ride_from_pct"]
                if gain >= arm:
                    line = line_with_stop(peak, stop, doctrine["keep"], doctrine["ramp_from"])
                    if m <= line:
                        return banked + held * min(m, line) if m is mo else banked + held * line, i, tags + ["TRAIL"]
            else:
                peak = max(peak, m)
                g = (m - 1.0) * 100.0
                pk = (peak - 1.0) * 100.0
                if not taken:
                    if pk >= r:
                        armed_be = True
                    if armed_be and g <= 0.0:
                        return banked + held * (min(m, 1.0) if m is mo else 1.0), i, tags + ["BREAKEVEN"]
                    if not armed_be and g <= -r:
                        return banked + held * (min(m, 1 - r / 100) if m is mo else 1 - r / 100), i, tags + ["STOP"]
                    if g >= doctrine["take_r"] * r:
                        sell = held * doctrine["take_frac"]
                        banked += sell * (1.0 + doctrine["take_r"] * r / 100.0)
                        held -= sell
                        taken = True
                        tags.append("TAKE2R")
                else:
                    give = max(r, doctrine["trail_share"] * pk)
                    floor = max(0.0, pk - give)
                    if g <= floor:
                        return banked + held * (min(m, 1 + floor / 100) if m is mo else 1 + floor / 100), i, tags + ["TRAIL"]
    last = bars[-1][4] / entry_px if bars else 1.0
    return banked + held * last, len(bars) - 1, tags + ["OPEN_AT_END"]


def replay_trade(bars, at_ms, doctrine, lane, liq_usd=None, stake_usd=None, latency_ms=DEFAULT_LATENCY_MS,
                 rider=False, worst_case=True, horizon_min=None):
    """One entry at at_ms + latency on the coin's own path. Returns a dict with the net return after every cost."""
    if not bars:
        return None
    land = (at_ms + latency_ms) // 1000
    i0 = next((i for i, b in enumerate(bars) if b[0] + 60 > land), None)
    if i0 is None:
        return None
    if bars[i0][0] - land > 600:          # no print within 10 minutes of landing: not buyable then
        return {"buyable": False, "gap_s": bars[i0][0] - land}
    b = bars[i0]
    # landing inside the bar: the worse of open and close (a buy pays up); after it, the bar's open
    entry = max(b[1], b[4]) if b[0] <= land else b[1]
    use = bars[i0 + 1:] if b[0] <= land else bars[i0:]
    if horizon_min:
        use = [x for x in use if x[0] <= land + horizon_min * 60]
    if not use:
        return {"buyable": True, "no_path_after": True}
    stake = stake_usd if stake_usd is not None else START_USD * STAKE_FRACTION
    fee = venue_fee(b[6] if len(b) > 6 else "")
    imp = impact(stake, liq_usd)
    gross, j, tags = simulate_exit(use, 0, entry, doctrine, lane, rider=rider, worst_case=worst_case)
    fixed = FIXED_ROUND_TRIP_SOL * SOL_USD / stake
    out_fee = venue_fee(use[j][6] if len(use[j]) > 6 else "")
    net_mult = gross * (1 - out_fee) * (1 - imp) / ((1 + fee) * (1 + imp) * (1 + APP_FEE))
    net = net_mult - 1.0 - fixed
    peak = max(x[2] for x in use) / entry
    trough = min(x[3] for x in use[:max(1, [k for k, x in enumerate(use) if x[2] / entry >= peak][0] + 1)]) / entry
    return {"buyable": True, "entry_px": entry, "entry_ts": b[0], "exit_ts": use[j][0], "gross_pct": (gross - 1) * 100,
            "net_pct": net * 100, "tags": tags, "peak_pct": (peak - 1) * 100, "dd_before_peak_pct": (trough - 1) * 100,
            "hold_min": (use[j][0] - b[0]) / 60.0, "costs_pct": (1 - net_mult / gross) * 100 + fixed * 100}


def chart_before(bars, at_ms):
    """What the coin's chart showed before the decision: change and volume over 5 and 15 minutes."""
    t = at_ms // 1000
    prev = [b for b in bars if b[0] < t]
    if not prev:
        return {"bars_before": 0}
    last = prev[-1][4]
    out = {"bars_before": len(prev)}
    for m in (5, 15):
        w = [b for b in prev if b[0] >= t - m * 60]
        if w:
            out[f"chg{m}m_pct"] = round((last / w[0][1] - 1) * 100, 1)
            out[f"vol{m}m_usd"] = round(sum(b[5] for b in w), 0)
            out[f"green{m}m"] = sum(1 for b in w if b[4] >= b[1])
            out[f"bars{m}m"] = len(w)
    return out


# ═════════════════════════════════════════ the grade ═════════════════════════════════════════

def growth_stats(rets_pct, f=STAKE_FRACTION):
    """R135: mean ln(1 + f*r) per trade with its standard error, trades per doubling and to $1M."""
    xs = [math.log(max(1e-9, 1 + f * r / 100.0)) for r in rets_pct]
    n = len(xs)
    if n == 0:
        return {"n": 0}
    mu = sum(xs) / n
    sd = math.sqrt(sum((x - mu) ** 2 for x in xs) / (n - 1)) if n > 1 else float("nan")
    se = sd / math.sqrt(n) if n > 1 else float("nan")
    wins = [r for r in rets_pct if r > 0]
    out = {"n": n, "log_growth_per_trade": mu, "se": se, "win_rate": len(wins) / n,
           "mean_pct": sum(rets_pct) / n, "balance_after_usd": START_USD * math.exp(sum(xs))}
    if mu > 0:
        out["trades_per_doubling"] = math.log(2) / mu
        out["trades_to_goal"] = math.log(GOAL_USD / START_USD) / mu
    return out


def compound_chronological(trades, f=STAKE_FRACTION, start=START_USD):
    """$25 compounded in time order: each buy stakes f of the equity at its entry (open stakes counted at cost)."""
    events = []
    for t in trades:
        events.append((t["entry_ts"], 0, t))
        events.append((t["exit_ts"], 1, t))
    events.sort(key=lambda e: (e[0], e[1]))
    cash, open_cost, stake_of = start, 0.0, {}
    for ts, kind, t in events:
        k = id(t)
        if kind == 0:
            stake = f * (cash + open_cost)
            stake_of[k] = stake
            cash -= stake
            open_cost += stake
        elif k in stake_of:
            stake = stake_of.pop(k)
            open_cost -= stake
            cash += stake * (1 + t["net_pct"] / 100.0)
    return cash + open_cost


def grade(corpus, prices, doctrine, latency_ms=DEFAULT_LATENCY_MS, worst_case=True):
    coins = {c["mint"]: c for c in corpus["coins"]}
    rows, bought, by_gate = [], [], defaultdict(lambda: {"runner": [], "other": []})
    coverage = {"coins": len(coins), "priced": 0, "unpriced": [], "not_buyable": 0}
    for mint, c in coins.items():
        p = (prices.get(mint) or {})
        bars = p.get("bars") or []
        if not bars:
            coverage["unpriced"].append(mint)
            continue
        coverage["priced"] += 1
        rn = c.get("runner") or {}
        liq = rn.get("liq_usd") if rn.get("liq_usd") and rn.get("liq_usd") > 50 else None
        if liq is None and c.get("scanner"):
            liq = c["scanner"]["liq_usd"]
        if liq is None:
            pools = p.get("pools") or []
            liq = max((float(x.get("reserve_usd") or 0) for x in pools), default=None)
        # the build as it decided: each buy on its own path with this build's exit
        for t in c["trades"]:
            res = replay_trade(bars, t["entry_ms"] - latency_ms, doctrine, t["lane"], liq, latency_ms=latency_ms,
                               worst_case=worst_case)
            if res and res.get("buyable") and "net_pct" in res:
                bought.append(dict(res, mint=mint, symbol=c["symbol"], lane=t["lane"], phone_banked_pct=t.get("banked_pct"),
                                   source=t["source"]))
        if rn.get("stage") in ("BOUGHT_AFTER_PEAK", "SOLD_BEFORE_PEAK") and rn.get("entry_ms") and not c["trades"]:
            res = replay_trade(bars, rn["entry_ms"] - latency_ms, doctrine, rn.get("position_lane") or rn["lane"], liq,
                               latency_ms=latency_ms, worst_case=worst_case)
            if res and res.get("buyable") and "net_pct" in res:
                bought.append(dict(res, mint=mint, symbol=c["symbol"], lane=rn.get("position_lane") or rn["lane"],
                                   phone_banked_pct=rn.get("banked_pct"), source=rn["report"] + f":{rn['line']}"))
        # what the refusal cost or saved: an entry at the first decision with this build's exit
        at = c.get("decision_ms")
        if at:
            lane = (rn.get("qualified") or [rn.get("lane")])[0] if rn else (c["trades"][0]["lane"] if c["trades"] else "MOONSHOT")
            rider = mint.endswith("pump") and rn.get("birth", "").startswith("KNOWN") and \
                (rn.get("first_decision_ms") or 0) - (rn.get("first_heard_ms") or 0) < 15 * 60_000
            res = replay_trade(bars, at, doctrine, lane, liq, latency_ms=latency_ms, worst_case=worst_case, rider=False)
            if not res or not res.get("buyable"):
                coverage["not_buyable"] += 1
            row = {"mint": mint, "symbol": c["symbol"], "kind": c["kind"], "lane": lane,
                   "stage": rn.get("stage") or ("BOUGHT" if c["trades"] else "SCANNED"),
                   "gate": rn.get("gate") or "-", "phone_peak_pct": rn.get("peak_pct"), "decision_ms": at,
                   "heard_to_decision_s": round(((rn.get("first_decision_ms") or 0) - (rn.get("first_heard_ms") or 0)) / 1000, 1)
                   if rn.get("first_decision_ms") and rn.get("first_heard_ms") else None,
                   "chart_before": chart_before(bars, at), "replay": res, "rider_eligible": bool(rider),
                   "qualified": rn.get("qualified"), "setup": rn.get("setup"), "liq_usd": liq}
            rows.append(row)
            if res and res.get("buyable") and "net_pct" in res and row["stage"] not in ("BOUGHT", "BOUGHT_AFTER_PEAK",
                                                                                          "SOLD_BEFORE_PEAK"):
                ran = (res["peak_pct"] >= RUNNER_PEAK_PCT)
                by_gate[row["gate"]]["runner" if ran else "other"].append(res["net_pct"])
    doors = []
    for gate, d in by_gate.items():
        allr = d["runner"] + d["other"]
        gs = growth_stats(allr)
        doors.append({"gate": gate, "refused_runners": len(d["runner"]), "refused_other": len(d["other"]),
                      "admit_growth": gs.get("log_growth_per_trade"), "admit_se": gs.get("se"),
                      "runner_mean_net_pct": (sum(d["runner"]) / len(d["runner"])) if d["runner"] else None,
                      "other_mean_net_pct": (sum(d["other"]) / len(d["other"])) if d["other"] else None,
                      "balance_if_admitted_usd": gs.get("balance_after_usd")})
    doors.sort(key=lambda x: -(x["admit_growth"] or -9) * (x["refused_runners"] + x["refused_other"]))
    as_decided = growth_stats([b["net_pct"] for b in bought])
    as_decided["chronological_balance_usd"] = compound_chronological(bought) if bought else START_USD
    phone = [b["phone_banked_pct"] for b in bought if b.get("phone_banked_pct") is not None]
    return {"coverage": dict(coverage, unpriced=len(coverage["unpriced"])), "as_decided": as_decided,
            "as_banked_on_phone": growth_stats(phone), "bought": bought, "doors": doors, "coins": rows,
            "doctrine_hash": doctrine_hash(doctrine), "latency_ms": latency_ms, "worst_case_bars": worst_case}


def grade_number(g):
    """One number per build for CI: the as-decided log-growth per trade (higher is better)."""
    x = g["as_decided"].get("log_growth_per_trade")
    return x if x is not None else float("nan")


# ═════════════════════════════════════════ writing it down ═════════════════════════════════════════

def _f(v, fmt="{:+.1f}"):
    return fmt.format(v) if isinstance(v, (int, float)) and math.isfinite(v) else "-"


def markdown(g, doctrine, prov, corpus):
    L = []
    a, ph = g["as_decided"], g["as_banked_on_phone"]
    L.append("# AATE growth grade (R150)\n")
    L.append(f"Builds in corpus: {', '.join(sorted({b['build'] or '?' for b in corpus['builds']}))}. "
             f"Coins {g['coverage']['coins']}, priced {g['coverage']['priced']}, unpriced {g['coverage']['unpriced']}. "
             f"Exit doctrine {g['doctrine_hash']} read from source; latency {g['latency_ms'] / 1000:.1f} s; "
             f"bars read {'worst case (low first)' if g['worst_case_bars'] else 'best case'}. $25 stake fraction f={STAKE_FRACTION:.3f}.\n")
    L.append("## The build as it decided\n")
    L.append(f"- Bought coins replayed with this build's exit on true prices: n={a.get('n', 0)}, "
             f"log-growth/trade {_f(a.get('log_growth_per_trade'), '{:+.4f}')} ± {_f(a.get('se'), '{:.4f}')}, "
             f"win rate {_f(100 * a['win_rate'] if a.get('n') else None, '{:.0f}')}%, average {_f(a.get('mean_pct'))}% a trade after costs "
             f"({'meets' if (a.get('mean_pct') or -1e9) >= OWNER_AVG_BAR_PCT else 'below'} the owner's +{OWNER_AVG_BAR_PCT:.0f} % bar), "
             f"$25 -> ${_f(a.get('chronological_balance_usd'), '{:.2f}')} in time order, "
             f"trades per doubling {_f(a.get('trades_per_doubling'), '{:.0f}') if a.get('trades_per_doubling') else 'never (shrinks)'}.")
    L.append(f"- The same buys as the phone banked them: n={ph.get('n', 0)}, log-growth/trade "
             f"{_f(ph.get('log_growth_per_trade'), '{:+.4f}')}, mean {_f(ph.get('mean_pct'))}%.\n")
    L.append("## Runners, coin by coin (4x+ on true prices after the first decision)\n")
    L.append("| Coin | Lane | Stopped by | Heard->decided | Before decision 5m / 15m | Buyable | Peak | Dip before peak | This build banks |")
    L.append("|---|---|---|---|---|---|---|---|---|")
    runs = [r for r in g["coins"] if r["replay"] and r["replay"].get("buyable") and "peak_pct" in r["replay"]
            and r["replay"]["peak_pct"] >= RUNNER_PEAK_PCT]
    runs.sort(key=lambda r: -r["replay"]["peak_pct"])
    for r in runs[:60]:
        cb, rp = r["chart_before"], r["replay"]
        L.append(f"| {r['symbol'][:14]} `{r['mint'][:6]}` | {r['lane']} | {r['stage']}: {r['gate'][:40]} | "
                 f"{_f(r['heard_to_decision_s'], '{:.0f}')} s | {_f(cb.get('chg5m_pct'))}% / {_f(cb.get('chg15m_pct'))}% "
                 f"(vol ${_f(cb.get('vol15m_usd'), '{:,.0f}')}) | {'yes' if rp.get('buyable') else 'no'} | "
                 f"{_f(rp['peak_pct'], '{:+.0f}')}% | {_f(rp['dd_before_peak_pct'], '{:+.0f}')}% | "
                 f"{_f(rp['net_pct'], '{:+.1f}')}% ({'/'.join(rp['tags'])}) |")
    L.append(f"\n{len(runs)} coins reached +{RUNNER_PEAK_PCT:.0f}% on true prices after the bot's first decision.\n")
    L.append("## Every refusing door: what its refused coins would have done to $25\n")
    L.append("| Door | Refused runners | Refused others | Admit log-growth/trade | Runners mean net | Others mean net |")
    L.append("|---|---|---|---|---|---|")
    for d in g["doors"][:25]:
        L.append(f"| {d['gate'][:60]} | {d['refused_runners']} | {d['refused_other']} | "
                 f"{_f(d['admit_growth'], '{:+.4f}')} ± {_f(d['admit_se'], '{:.4f}')} | "
                 f"{_f(d['runner_mean_net_pct'])}% | {_f(d['other_mean_net_pct'])}% |")
    L.append("\nThe refused-others column counts only coins the reports name. The phone's reports list every 4x runner "
             "but not every refused coin that did not run, so a door's admit growth here is an upper bound until the "
             "reports carry the full refusal census with whole mints.\n")
    L.append("## Exit doctrine read from this build\n")
    for k, v in doctrine.items():
        L.append(f"- {k} = {v} ({prov.get(k)})")
    return "\n".join(L) + "\n"



# ═════════════════════════════════════════ the hunter shadow's exit arms on true prices ═════════════════════════════════════════
# HunterShadow9375.EXITS, mirrored: (name, stop, trail arm % of peak, give-back, max hold minutes (0 = to the horizon),
# ladder part sold at the arm, moonbag held). The shadow grades them on its own 10 s tape at a 1 % fee, 2.2 % buy and 1.9 % sell
# slip; here they run on true 1-minute prices with the measured costs above. "BUILD" is the exit this build ships.
SHADOW_ARMS = [
    ("R10", 0.15, 25.0, 0.15, 0, 0.0, 0.0), ("A25G25", 0.15, 25.0, 0.25, 0, 0.0, 0.0),
    ("A50G30", 0.15, 50.0, 0.30, 0, 0.0, 0.0), ("A100G35", 0.20, 100.0, 0.35, 0, 0.0, 0.0),
    ("T10", 0.15, 1e9, 1.0, 10, 0.0, 0.0), ("HOLD", 0.15, 1e9, 1.0, 0, 0.0, 0.0),
    ("LAD45M15", 0.15, 25.0, 0.30, 0, 0.45, 0.15), ("LAD45W30", 0.30, 25.0, 0.30, 0, 0.45, 0.15),
    ("LAD50X2W35", 0.35, 100.0, 0.30, 0, 0.50, 0.25), ("TP100W30", 0.30, 100.0, 0.0, 0, 0.0, 0.0),
]
OWNER_AVG_BAR_PCT = 25.0   # owner, 14 December: "the average needs to sit at 25%-200%! no exceptions"


def _ladder_give(peak_mult):
    return 0.30 if peak_mult < 2.0 else 0.40 if peak_mult < 10.0 else 0.50


def shadow_exit(bars, entry, arm):
    """Gross multiple of one shadow arm on bars after the entry. Worst case inside a bar: the low before the high."""
    name, stop, arm_pct, give, max_min, part, moon = arm
    if not bars:
        return 1.0, 0
    t_end = bars[0][0] + max_min * 60 if max_min else None
    peak, part_px, last_j = entry, None, 0
    for j, b in enumerate(bars):
        if t_end is not None and b[0] > t_end:
            return bars[max(0, j - 1)][4] / entry, max(0, j - 1)
        last_j = j
        o, h, l = b[1], b[2], b[3]
        if part and part_px is None:
            if l <= entry * (1 - stop):
                return min(o, entry * (1 - stop)) / entry, j
            if (h / entry - 1) * 100 >= arm_pct:
                part_px = entry * (1 + arm_pct / 100)
            peak = max(peak, h)
            continue
        if part:
            peak = max(peak, h)
            line = peak * (1 - _ladder_give(peak / entry))
            if l <= line:
                rest = 1 - part - moon
                return (part * part_px + rest * min(o, line) + moon * bars[-1][4]) / entry, j
            continue
        if l <= entry * (1 - stop) and (peak / entry - 1) * 100 < arm_pct:
            return min(o, entry * (1 - stop)) / entry, j
        if arm_pct <= 100 and give == 0.0 and (h / entry - 1) * 100 >= arm_pct:      # fixed take-profit
            return 1 + arm_pct / 100, j
        peak = max(peak, h)
        if (peak / entry - 1) * 100 >= arm_pct and give < 1.0:
            line = peak * (1 - give)
            if l <= line:
                return min(o, line) / entry, j
    if part and part_px is not None:
        rest = 1 - part - moon
        return (part * part_px + (rest + moon) * bars[-1][4]) / entry, last_j
    return bars[last_j][4] / entry, last_j


def entry_at(bars, at_ms, delay_s):
    """The fill at at_ms + delay on 1-minute bars: inside a bar, the worse of its open and close; else the next open."""
    land = at_ms // 1000 + delay_s
    i0 = next((i for i, b in enumerate(bars) if b[0] + 60 > land), None)
    if i0 is None or bars[i0][0] - land > 600:
        return None
    b = bars[i0]
    if b[0] <= land:
        return max(b[1], b[4]), i0 + 1, b
    return b[1], i0, b


def net_after_costs(gross, entry_bar, exit_bar, liq_usd, stake_usd):
    fee_in = venue_fee(entry_bar[6] if len(entry_bar) > 6 else "")
    fee_out = venue_fee(exit_bar[6] if len(exit_bar) > 6 else "")
    imp = impact(stake_usd, liq_usd)
    fixed = FIXED_ROUND_TRIP_SOL * SOL_USD / stake_usd
    return (gross * (1 - fee_out) * (1 - imp) / ((1 + fee_in) * (1 + imp) * (1 + APP_FEE)) - 1 - fixed) * 100


def arms_grade(corpus, prices, doctrine, delays_s=(10, 70, 130, 310), horizon_min=60, stakes_sol=(MIN_TICKET_SOL,)):
    """Every exit arm x fill delay x stake on the coins the reports name, entered at the bot's first decision.

    Reported separately for coins that ran 4x+ after the decision on true prices and coins that did not, never blended,
    because the reports name every 4x runner but only some of the coins that did not run."""
    out = {}
    arms = SHADOW_ARMS + [("BUILD",)]
    for c in corpus["coins"]:
        bars = (prices.get(c["mint"]) or {}).get("bars") or []
        at = c.get("decision_ms")
        if not bars or not at:
            continue
        rn = c.get("runner") or {}
        liq = rn.get("liq_usd") if (rn.get("liq_usd") or 0) > 50 else (c.get("scanner") or {}).get("liq_usd")
        lane = (rn.get("qualified") or [rn.get("lane")])[0] if rn else (c["trades"][0]["lane"] if c["trades"] else "MOONSHOT")
        for d in delays_s:
            e = entry_at(bars, at, d)
            if not e:
                continue
            entry, i0, ebar = e
            path = [b for b in bars[i0:] if b[0] <= ebar[0] + horizon_min * 60]
            if not path:
                continue
            ran = max(b[2] for b in path) / entry - 1 >= RUNNER_PEAK_PCT / 100
            for arm in arms:
                if arm[0] == "BUILD":
                    gross, j, _ = simulate_exit(path, 0, entry, doctrine, lane)
                else:
                    gross, j = shadow_exit(path, entry, arm)
                for st in stakes_sol:
                    net = net_after_costs(gross, ebar, path[j], liq, st * SOL_USD)
                    key = (arm[0], d, st, "runner" if ran else "other")
                    out.setdefault(key, []).append(net)
    rows = []
    for (arm, d, st, kind), v in out.items():
        g = growth_stats(v)
        s = sorted(v)
        rows.append({"arm": arm, "delay_s": d, "stake_sol": st, "kind": kind, "n": len(v), "mean_pct": g["mean_pct"],
                     "median_pct": s[len(s) // 2], "win_rate": g["win_rate"],
                     "at_or_above_25_pct": sum(1 for x in v if x >= OWNER_AVG_BAR_PCT) / len(v),
                     "log_growth_per_trade": g["log_growth_per_trade"], "se": g["se"],
                     "meets_owner_avg_bar": g["mean_pct"] >= OWNER_AVG_BAR_PCT})
    rows.sort(key=lambda r: (r["kind"], r["delay_s"], -r["log_growth_per_trade"]))
    return rows


def arms_markdown(rows, horizon_min=60):
    L = ["## Exit arms on true prices, by fill delay (hunter shadow arms beside this build's exit)\n",
         f"Entry at the bot's first decision plus the delay, on 1-minute bars (a delay under 60 s and one just over it land "
         f"in neighbouring bars, so 10 s and 70 s are the finest steps these prices can separate). {horizon_min}-minute "
         f"horizon, like the shadow's hour. Owner's bar: an average of +{OWNER_AVG_BAR_PCT:.0f} % a trade or more after costs. "
         f"Average and $25 growth are both shown; an average can pass while the balance shrinks (R135).\n"]
    for kind in ("other", "runner"):
        L.append(f"### Coins that {'did not run' if kind == 'other' else 'ran 4x+'} after the decision\n")
        L.append("| Delay | Arm | n | Average after costs | Median | Wins | Trades at +25 %+ | Log-growth/trade at $25 | Meets +25 % bar |")
        L.append("|---|---|---|---|---|---|---|---|---|")
        for r in [x for x in rows if x["kind"] == kind]:
            L.append(f"| {r['delay_s']} s | {r['arm']} | {r['n']} | {r['mean_pct']:+.1f}% | {r['median_pct']:+.1f}% | "
                     f"{100 * r['win_rate']:.0f}% | {100 * r['at_or_above_25_pct']:.0f}% | {r['log_growth_per_trade']:+.4f} | "
                     f"{'yes' if r['meets_owner_avg_bar'] else 'no'} |")
        L.append("")
    return "\n".join(L) + "\n"



# ═════════════════════════════════════════ coin by coin (the owner's data standard, 12 December) ═════════════════════════════════════════
COIN_ARMS = ["BUILD", "R10", "A25G25", "A50G30", "A100G35", "HOLD", "LAD45W30", "LAD50X2W35", "TP100W30"]


def _hm(ms):
    return _dt.datetime.fromtimestamp(ms / 1000, BRISBANE).strftime("%d %b %H:%M:%S") if ms else "-"


def coin_rows(corpus, prices, doctrine, delay_s=10, horizon_min=60, stake_sol=MIN_TICKET_SOL):
    """One row per coin from its own true price path: when it was buyable, what its chart showed before the bot decided,
    what the bot did, its peak and worst dip, and what each exit arm banks on that coin after costs."""
    arms = {a[0]: a for a in SHADOW_ARMS}
    rows = []
    for c in corpus["coins"]:
        bars = (prices.get(c["mint"]) or {}).get("bars") or []
        rn = c.get("runner") or {}
        at = c.get("decision_ms")
        row = {"mint": c["mint"], "symbol": c["symbol"], "bot_stage": rn.get("stage") or ("BOUGHT" if c["trades"] else "SCANNED"),
               "bot_door": rn.get("gate") or "-", "bot_lane": rn.get("lane") or (c["trades"][0]["lane"] if c["trades"] else "-"),
               "phone_peak_pct": rn.get("peak_pct"), "heard": _hm(rn.get("first_heard_ms")), "decided": _hm(at),
               "phone_banked_pct": next((t.get("banked_pct") for t in c["trades"] if t.get("banked_pct") is not None),
                                        rn.get("banked_pct")),
               "bot_entry": _hm(min((t["entry_ms"] for t in c["trades"]), default=rn.get("entry_ms"))),
               "priced": bool(bars)}
        if not bars or not at:
            rows.append(row)
            continue
        liq = rn.get("liq_usd") if (rn.get("liq_usd") or 0) > 50 else (c.get("scanner") or {}).get("liq_usd")
        lane = (rn.get("qualified") or [rn.get("lane")])[0] if rn else (c["trades"][0]["lane"] if c["trades"] else "MOONSHOT")
        created = []
        for pl in (prices.get(c["mint"]) or {}).get("pools") or []:
            try:
                created.append(_dt.datetime.fromisoformat(str(pl.get("created")).replace("Z", "+00:00")).timestamp())
            except ValueError:
                pass
        first = min(created) if created else None
        if first is not None and first <= bars[0][0] + 60:
            row["first_buyable"] = _hm(first * 1000)
            row["min_from_first_buyable_to_decision"] = round((at / 1000 - first) / 60, 1)
        row["first_print_in_window"] = _hm(bars[0][0] * 1000)
        row.update(chart_before(bars, at))
        e = entry_at(bars, at, delay_s)
        if not e:
            row["buyable_at_decision"] = False
            rows.append(row)
            continue
        entry, i0, ebar = e
        row["buyable_at_decision"] = True
        path = [b for b in bars[i0:] if b[0] <= ebar[0] + horizon_min * 60]
        full = bars[i0:]
        if not path:
            rows.append(row)
            continue
        # the coin's own path around the decision, each 1-minute bar as % of the fill price (derived, not raw prices)
        row["path_pct"] = [[round((b[0] - ebar[0]) / 60), round((b[1] / entry - 1) * 100, 2), round((b[2] / entry - 1) * 100, 2),
                            round((b[3] / entry - 1) * 100, 2), round((b[4] / entry - 1) * 100, 2), round(b[5])]
                           for b in bars if ebar[0] - 15 * 60 <= b[0] <= ebar[0] + 120 * 60]
        pk = max(range(len(full)), key=lambda k: full[k][2])
        row["true_peak_pct"] = round((full[pk][2] / entry - 1) * 100, 1)
        row["min_to_peak"] = round((full[pk][0] - ebar[0]) / 60, 1)
        row["worst_dip_before_peak_pct"] = round((min(b[3] for b in full[:pk + 1]) / entry - 1) * 100, 1)
        row["peak_in_first_hour_pct"] = round((max(b[2] for b in path) / entry - 1) * 100, 1)
        row["ran_4x"] = row["true_peak_pct"] >= RUNNER_PEAK_PCT
        for name in COIN_ARMS:
            if name == "BUILD":
                gross, j, tags = simulate_exit(path, 0, entry, doctrine, lane)
                row["BUILD_exit"] = "/".join(tags)
            else:
                gross, j = shadow_exit(path, entry, arms[name])
            row[name] = round(net_after_costs(gross, ebar, path[j], liq, stake_sol * SOL_USD), 1)
        best = max(COIN_ARMS, key=lambda k: row[k])
        row["best_arm"], row["best_arm_pct"] = best, row[best]
        rows.append(row)
    order = {True: 0, False: 1, None: 2}
    rows.sort(key=lambda r: (order[r.get("ran_4x")], -(r.get("true_peak_pct") or -1e9)))
    return rows


def coin_markdown(rows, delay_s=10):
    def f(v, fmt="{:+.0f}%"):
        return fmt.format(v) if isinstance(v, (int, float)) else "-"
    L = [f"## Coin by coin, from each coin's own true price path\n",
         f"Entry {delay_s} s after the bot's first decision; each arm sold within the hour, after measured costs at the 0.0515 SOL "
         f"ticket. Runners first (4x+ after the decision on true prices), then every other coin, trade by trade.\n"]
    for title, sel in (("Coins that ran 4x+", True), ("Coins that did not run", False)):
        part = [r for r in rows if r.get("ran_4x") is sel]
        L.append(f"### {title} ({len(part)})\n")
        L.append("| Coin | Bot did | Pool born -> bot decided | Chart 15m before (vol) | Peak, minutes | Dip before peak | "
                 "Build exit | R10 | A50G30 | HOLD | LAD50X2W35 | TP100W30 | Best | Phone banked |")
        L.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|")
        for r in part:
            L.append(f"| {r['symbol'][:12]} `{r['mint'][:6]}` | {r['bot_stage']} {r['bot_door'][:34]} | "
                     f"{f(r.get('min_from_first_buyable_to_decision'), '{:.0f} min')} | {f(r.get('chg15m_pct'))} "
                     f"(${f(r.get('vol15m_usd'), '{:,.0f}')}) | {f(r.get('true_peak_pct'))} at {f(r.get('min_to_peak'), '{:.0f}')} | "
                     f"{f(r.get('worst_dip_before_peak_pct'))} | {f(r.get('BUILD'))} | {f(r.get('R10'))} | {f(r.get('A50G30'))} | "
                     f"{f(r.get('HOLD'))} | {f(r.get('LAD50X2W35'))} | {f(r.get('TP100W30'))} | {r.get('best_arm', '-')} | "
                     f"{f(r.get('phone_banked_pct'))} |")
        L.append("")
    unpriced = [r for r in rows if r.get("ran_4x") is None]
    L.append(f"{len(unpriced)} coins had no true price path or no fill near the decision; listed in the JSON with why.\n")
    L.append("### Counted from the rows above\n")
    L.append("| Arm | Runners banked +25 %+ | Non-runners lost under -15 % | $25 after every coin in order (non-runners) |")
    L.append("|---|---|---|---|")
    runs = [r for r in rows if r.get("ran_4x") is True]
    oth = [r for r in rows if r.get("ran_4x") is False]
    for a in COIN_ARMS:
        g = growth_stats([r[a] for r in oth]) if oth else {}
        L.append(f"| {a} | {sum(1 for r in runs if r[a] >= 25)}/{len(runs)} | {sum(1 for r in oth if r[a] < -15)}/{len(oth)} | "
                 f"${g.get('balance_after_usd', START_USD):.2f} |")
    return "\n".join(L) + "\n"


def write_paths(corpus, prices, out_dir):
    """Each coin's true 1-minute path as its own CSV, for the other work streams."""
    os.makedirs(out_dir, exist_ok=True)
    n = 0
    for c in corpus["coins"]:
        bars = (prices.get(c["mint"]) or {}).get("bars") or []
        if not bars:
            continue
        with open(os.path.join(out_dir, f"{c['mint']}.csv"), "w") as fh:
            fh.write("utc_s,brisbane,open_usd,high_usd,low_usd,close_usd,volume_usd,pool_dex\n")
            for b in bars:
                fh.write(f"{b[0]},{_hm(b[0] * 1000)},{b[1]:.10g},{b[2]:.10g},{b[3]:.10g},{b[4]:.10g},{b[5]:.6g},"
                         f"{b[6] if len(b) > 6 else ''}\n")
        n += 1
    return n


def _jsonable(x):
    return json.loads(json.dumps(x, default=lambda o: None))


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("corpus")
    c.add_argument("reports", nargs="+")
    c.add_argument("--out", required=True)
    f = sub.add_parser("fetch")
    f.add_argument("--corpus", required=True)
    f.add_argument("--out", required=True)
    gp = sub.add_parser("grade")
    gp.add_argument("--corpus", required=True)
    gp.add_argument("--prices", required=True)
    gp.add_argument("--apk-root", default="lifecycle_apk")
    gp.add_argument("--latency-ms", type=int, default=DEFAULT_LATENCY_MS)
    gp.add_argument("--best-case", action="store_true")
    gp.add_argument("--out-json")
    gp.add_argument("--out-md")
    gp.add_argument("--baseline", help="JSON with a frozen grade for this corpus; a lower grade fails (R150)")
    gp.add_argument("--parent-apk-root", help="the parent build's lifecycle_apk: graded on the same prices; lower fails")
    gp.add_argument("--print-rows", action="store_true", help="print every coin row as JSON lines (for the CI log)")
    gp.add_argument("--paths-dir", help="write each coin's true 1-minute path as a CSV here")
    gp.add_argument("--min-coverage", type=float, default=0.6)
    args = ap.parse_args(argv)
    if args.cmd == "corpus":
        corpus = build_corpus(args.reports)
        json.dump(corpus, open(args.out, "w"), indent=1)
        kinds = defaultdict(int)
        for x in corpus["coins"]:
            kinds[x["kind"]] += 1
        print(f"corpus: {len(corpus['coins'])} coins {dict(kinds)} from {len(args.reports)} reports -> {args.out}")
        return 0
    if args.cmd == "fetch":
        corpus = json.load(open(args.corpus))
        prices = fetch_prices(corpus, args.out)
        ok = sum(1 for v in prices.values() if v.get("bars"))
        print(f"priced {ok}/{len(prices)} -> {args.out}")
        return 0
    corpus = json.load(open(args.corpus))
    prices = json.load(open(args.prices)).get("coins", {})
    doctrine, prov = read_doctrine(args.apk_root)
    g = grade(corpus, prices, doctrine, latency_ms=args.latency_ms, worst_case=not args.best_case)
    crow = coin_rows(corpus, prices, doctrine)
    arm_rows = arms_grade(corpus, prices, doctrine)
    md = coin_markdown(crow) + "\n" + markdown(g, doctrine, prov, corpus) + "\n" + arms_markdown(arm_rows)
    g["coin_rows"], g["arms"] = crow, arm_rows
    if args.print_rows:
        print("===== BEGIN COIN ROWS (R150; prices: Data provided by GeckoTerminal) =====")
        for r in crow:
            print("COINROW " + json.dumps(r, separators=(",", ":")))
        print("===== END COIN ROWS =====")
    if args.paths_dir:
        print(f"wrote {write_paths(corpus, prices, args.paths_dir)} coin paths -> {args.paths_dir}")
    if args.out_md:
        open(args.out_md, "w").write(md)
    if args.out_json:
        json.dump(_jsonable(dict(g, doctrine=doctrine, provenance=prov)), open(args.out_json, "w"), indent=1)
    print(md)
    cov = g["coverage"]["priced"] / max(1, g["coverage"]["coins"])
    gate_line = (f"GROWTH_GRADE_R150 grade={grade_number(g):+.5f} n={g['as_decided'].get('n', 0)} "
                 f"coverage={cov:.2f} doctrine={g['doctrine_hash']}")
    print(gate_line)
    if cov < args.min_coverage:
        print(f"R150 UNGRADED: price coverage {cov:.2f} < {args.min_coverage}")
        return 3
    if args.parent_apk_root and os.path.isdir(args.parent_apk_root):
        pd, _ = read_doctrine(args.parent_apk_root)
        pg = grade(corpus, prices, pd, latency_ms=args.latency_ms, worst_case=not args.best_case)
        cur, par = grade_number(g), grade_number(pg)
        print(f"GROWTH_GRADE_R150 parent={par:+.5f} doctrine={pg['doctrine_hash']} this={cur:+.5f}")
        if math.isfinite(par) and math.isfinite(cur) and cur < par - 1e-9:
            print(f"R150 REGRESSION: this build's exit grows $25 slower than its parent's on the same coins and prices "
                  f"({cur:+.5f} < {par:+.5f} per trade). A change that lowers the grade needs a backtest and owner approval.")
            return 2
    if args.baseline and os.path.exists(args.baseline):
        base = json.load(open(args.baseline))
        cur = grade_number(g)
        if math.isfinite(base.get("grade", float("nan"))) and math.isfinite(cur) and cur < base["grade"] - base.get("tolerance", 1e-6):
            print(f"R150 REGRESSION: grade {cur:+.5f} below frozen parent {base['grade']:+.5f} on the same corpus "
                  f"(doctrine {base.get('doctrine_hash')} -> {g['doctrine_hash']}). Changes need a backtest and owner approval.")
            return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
