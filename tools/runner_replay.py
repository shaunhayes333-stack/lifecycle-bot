"""Offline comparison on first mint/lane observations. No live policy or selection authority.

Requires numpy, pandas, scikit-learn and threadpoolctl. Use a versioned, privately
stored receipt export. Every pre_ field comes from a matching precursor9049 read.
"""
import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import pandas as pd
from sklearn.ensemble import HistGradientBoostingClassifier, HistGradientBoostingRegressor
from threadpoolctl import threadpool_limits

NUMERIC = [
    "pre_age", "pre_runup", "pre_pxPeak", "pre_dd", "pre_liq", "pre_mcap", "pre_v3",
    "pre_pred", "pre_cost", "pre_bp", "pre_chg5m", "pre_chg1h", "pre_txVel", "pre_top",
    "pre_turnover", "pre_cvProg", "pre_agePrice", "pre_ageBp", "pre_ageChg", "pre_ageLiq",
    "pre_secsSincePrint",
]
CLASSES = ["pre_venue", "lane", "pre_phase"]
SETTINGS = dict(learning_rate=0.06, max_iter=70, max_leaf_nodes=9, min_samples_leaf=90,
                l2_regularization=2, early_stopping=False, random_state=71)


def split(frame, cutoff):
    if (frame.duplicated(["mint", "lane"]).any() or frame.mint.isna().any()
            or frame.lane.isna().any() or not (frame.ms == 3600000).all()):
        raise ValueError("Need one first hour-label record per mint and lane")
    valid = frame.loc[
        (frame.impact == "CONSISTENT") & (frame.grade == "WITNESSED") &
        (frame.pre_mcap > 0) & (frame.pre_liq > 0) & (frame.pre_cost >= 0) &
        (frame.cost >= 0) & (frame.held <= frame.peak + 0.01) & (frame.path_ms == frame.ts) &
        (frame.entry_ms - frame.ts).between(1, 20000) & (frame.first_any <= frame.ts) &
        (frame.ts + frame.ms <= frame.first_export)
    ]
    train = valid[valid.first_export <= cutoff].copy()
    test = valid[valid.first_any > cutoff].copy()
    if train.empty or test.empty or set(train.mint) & set(test.mint):
        raise ValueError("Require two disjoint, ordered populations")
    return train, test


def features(data):
    # Cap, market, cost and liquidity in a completed row may have been updated since the decision.
    values = data[NUMERIC].copy()
    values["depth"] = data.pre_liq / data.pre_mcap
    return values, pd.get_dummies(data[CLASSES].astype(str), dtype=float)


# Model scores are probabilities for research ranking, never gross return estimates.
BAND_RANKS = ("bankable_25_200", "bankable_200_plus")
MIN_BAND_MINTS = 20


def bankable_targets(net):
    # `net` is the simulated terminal outcome after cost for the recorded route
    # basis. A price peak is not a win, and missing terminal cash is not a loss.
    known = net.notna() & np.isfinite(net) & (net >= -100)
    return {
        "bankable_25_200": ((net >= 25) & (net < 200)).astype("boolean").where(known),
        "bankable_200_plus": (net >= 200).astype("boolean").where(known),
    }


def score_bankable_heads(train, test, x, z, weights):
    for name, target in bankable_targets(train.net).items():
        labelled = target.notna()
        labels = target[labelled].astype(int)
        mints = train.loc[labelled, "mint"]
        if min(mints[labels == 1].nunique(), mints[labels == 0].nunique()) < MIN_BAND_MINTS:
            test[name] = np.nan
            continue
        model = HistGradientBoostingClassifier(**SETTINGS)
        model.fit(x[labelled], labels, sample_weight=weights[labelled])
        test[name] = model.predict_proba(z)[:, 1]


def score(train, test):
    x, a = features(train)
    z, b = features(test)
    use = list(a.columns[a.sum() >= 60])
    x = pd.concat([x, a[use]], axis=1)
    z = pd.concat([z, b.reindex(columns=use, fill_value=0)], axis=1)
    # Each mint carries exactly one unit of training weight across all observed lanes.
    weights = 1 / train.groupby("mint").mint.transform("size")
    target = (train.held - train.cost >= 25).astype(int)
    with threadpool_limits(limits=1):
        runner = HistGradientBoostingClassifier(**SETTINGS)
        runner.fit(x, target, sample_weight=weights)
        test["candidate"] = runner.predict_proba(z)[:, 1]
        # Unknown terminal amounts stay unknown; don't feed them to the old
        # downside comparator or silently count them as losses for either head.
        terminal = train.net.notna() & np.isfinite(train.net) & (train.net >= -100)
        if terminal.any():
            downside = HistGradientBoostingRegressor(**SETTINGS)
            # Bounded utility is this separate comparator, not either tail label.
            downside.fit(x[terminal], np.log1p(train.loc[terminal, "net"].clip(-100, 200) / 200),
                         sample_weight=weights[terminal])
            test["downside_trial"] = downside.predict(z)
        else:
            test["downside_trial"] = np.nan
        score_bankable_heads(train, test, x, z, weights)
    test["forecast"] = test.pre_pred
    test["tie"] = [hashlib.sha256(("aate|" + m + "|" + lane).encode()).hexdigest()
                   for m, lane in zip(test.mint, test.lane)]
    return test


def summarize(test):
    # One earliest usable episode per full mint. The tie break never reads an outcome.
    first = test.sort_values(["ts", "tie"]).drop_duplicates("mint")
    test["one_per_mint"] = test.index.isin(first.index)
    rows = []
    for lane, group in list(test.groupby("lane")) + [("ALL_UNIQUE", first)]:
        known = group[group.forecast.notna()]
        count = int(np.ceil(len(known) * 0.1))
        populations = {"all_with_forecast": known, "admitted": known[known.admit == 1]}
        for kind in ("forecast", "candidate", "downside_trial") + BAND_RANKS:
            if kind not in known:
                continue
            scored = known[known[kind].notna()]
            chosen = scored.sort_values([kind, "tie"], ascending=[False, True]).head(count)
            populations[kind] = chosen
            if lane == "ALL_UNIQUE":
                test["top_" + kind] = test.index.isin(chosen.index)
        for name, q in populations.items():
            held = q.held - q.cost
            rows.append(dict(lane=lane, population=len(group), missing_prediction=len(group)-len(known),
                             method=name, n=len(q), unique=q.mint.nunique(), held25=int((held >= 25).sum()),
                             held200=int((held > 200).sum()), held10000=int((held >= 10000).sum()),
                             positive25=int((q.net >= 25).sum()),
                             sim_terminal_25_200=int(((q.net >= 25) & (q.net < 200)).sum()),
                             sim_terminal_200_plus=int((q.net >= 200).sum()),
                             sim_terminal_unknown=int((q.net.isna() | ~np.isfinite(q.net) | (q.net < -100)).sum()),
                             sim_loss=int((q.net < 0).sum()),
                             sim_median_pct=round(q.net.median(), 3) if len(q) else None,
                             admitted=int(q.admit.sum())))
    return pd.DataFrame(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("table", type=Path)
    parser.add_argument("cutoff", type=int, help="First reference archive time, in epoch milliseconds")
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    frame = pd.read_csv(args.table, float_precision="round_trip", dtype={"mint": str, "lane": str})
    train, test = split(frame, args.cutoff)
    comparison = summarize(score(train, test))
    args.output.mkdir(parents=True, exist_ok=True)
    comparison.to_csv(args.output / "comparison.csv", index=False)
    columns = ["mint", "lane", "ts", "first_export", "line", "one_per_mint", "forecast", "candidate",
               "downside_trial", "top_forecast", "top_candidate", "top_downside_trial", "held", "cost", "net",
               *BAND_RANKS, *("top_" + name for name in BAND_RANKS)]
    test[columns].to_csv(args.output / "episodes.csv", index=False)
    report = dict(sha256=hashlib.sha256(args.table.read_bytes()).hexdigest(), cutoff=args.cutoff,
                  rows=len(frame), fit_mints=train.mint.nunique(), test_mints=test.mint.nunique(),
                  excluded_rows=len(frame)-len(test)-len(train), features=NUMERIC + CLASSES + ["depth"],
                  authority="OFFLINE ONLY", performance="UNPROVEN",
                  band_heads="probability of after-cost modeled terminal band; not an entry forecast",
                  min_unique_mints_per_class=MIN_BAND_MINTS)
    (args.output / "manifest.json").write_text(json.dumps(report, indent=2)+"\n")
    print(comparison[comparison.lane == "ALL_UNIQUE"].to_string(index=False))


if __name__ == "__main__":
    main()
