#!/usr/bin/env python3
"""V5.0.9787 (R251) — no average decides. Owner, 28 Dec 2026: "0 averages should have influence. aggregate data and scoring
is banned"; "it cant go backwards the longer it runs".

Counts, per production file, the calls that read a pooled outcome (learning progress from the trade count and pooled win
rate, past closes by hold time or exit reason, lane streaks, lane regret books, lane-learned bands, the AI exit guess) and
fails the build when any file's count rises above ci/no_average_baseline_9787.json or a new file starts one. The baseline
only falls: every rewrite that takes a read out lowers it in the same build (--write). Run from lifecycle_apk/.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(os.path.dirname(HERE), "app", "src", "main", "kotlin", "com", "lifecyclebot")
BASE = os.path.join(HERE, "no_average_baseline_9787.json")
PATTERNS = {
    "fluid_floor": r"FluidLearningAI\.fluid\w*\(",
    "past_closes": r"(HoldDurationTracker\.bucketMean|ExitReasonTracker\.reasonMean)\(",
    "lane_streak": r"ScratchStreakRegistry\.(isInTrap|streakFor)\(",
    "lane_regret": r"ExitRegret7752\.\w+\(",
    "ai_exit_guess": r"SentienceHooks\.shouldExit\(",
}
OWNERS = ("FluidLearningAI.kt", "HoldDurationTracker.kt", "ExitReasonTracker.kt", "ScratchStreakRegistry.kt", "ExitRegret7752.kt", "SentienceHooks.kt")


def count():
    out = {}
    for root, _, files in os.walk(SRC):
        for f in files:
            if not f.endswith(".kt") or f in OWNERS:
                continue
            p = os.path.relpath(os.path.join(root, f), SRC)
            text = open(os.path.join(root, f), encoding="utf-8", errors="ignore").read()
            for k, rx in PATTERNS.items():
                n = len(re.findall(rx, text))
                if n:
                    out[f"{k}|{p}"] = n
    return out


# V5.0.9790 (R254) — the learning progress itself reads no trade count and no win rate, so its readers left the count above.
# This holds the source to that: each progress function stays the fixed no-average value.
FLUID = os.path.join(SRC, "v3", "scoring", "FluidLearningAI.kt")
PROGRESS_SOURCES = (
    "fun getLearningProgress(): Double = NO_AVERAGE_PROGRESS_9790",
    "fun getMarketsLearningProgress(): Double = NO_AVERAGE_PROGRESS_9790",
    "fun getAltsLearningProgress(): Double = NO_AVERAGE_PROGRESS_9790",
    "internal const val NO_AVERAGE_PROGRESS_9790 = 0.0",
    "fun lerp(bootstrap: Double, mature: Double): Double = bootstrap + (mature - bootstrap) * dialProgress9790(aggressionModifier)",
)


def progress_errors():
    text = open(FLUID, encoding="utf-8", errors="ignore").read()
    return [f"FluidLearningAI.kt no longer holds: {line}" for line in PROGRESS_SOURCES if line not in text]


def main():
    bad = progress_errors()
    if bad:
        print("NO_AVERAGE_DECIDES_9787 FAIL (R254): the learning progress reads a count or rate again:\n  " + "\n  ".join(bad)); return 1
    now = count()
    if "--write" in sys.argv:
        json.dump(dict(sorted(now.items())), open(BASE, "w"), indent=1); open(BASE, "a").write("\n")
        print(f"baseline written: {sum(now.values())} reads in {len(now)} file-kinds"); return 0
    base = json.load(open(BASE))
    errs = [f"{k}: {n} > {base.get(k, 0)}" for k, n in sorted(now.items()) if n > base.get(k, 0)]
    stale = [k for k, n in base.items() if now.get(k, 0) < n]
    if errs:
        print("NO_AVERAGE_DECIDES_9787 FAIL (R251): a pooled outcome read was added:\n  " + "\n  ".join(errs)); return 1
    if stale:
        print("NO_AVERAGE_DECIDES_9787 FAIL (R251): reads were removed; lower the baseline with --write:\n  " + "\n  ".join(stale)); return 1
    print(f"NO_AVERAGE_DECIDES_9787 OK: {sum(now.values())} pooled reads left in {len(now)} file-kinds, none added"); return 0


if __name__ == "__main__":
    sys.exit(main())
