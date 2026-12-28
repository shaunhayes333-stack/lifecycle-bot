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
    "learning_progress": r"FluidLearningAI\.(lerp\w*|getLearningProgress|get\w*Floor|get\w*Multiplier|getAdjustedConfidence|shouldBlockBootstrapTrade|shouldForceBootstrapEntry|getBootstrap\w*)\(",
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


def main():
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
