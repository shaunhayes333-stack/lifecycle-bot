#!/usr/bin/env python3
"""Frozen-parent proof for the 9542 runner-trail landing classification.

This proves a narrow source behavior only: four already-fired automatic profit
floors enter the existing urgent-profit execution class without becoming
emergency exits or changing sell slippage policy. It is not a fill-price or
after-cost improvement claim.
"""
from pathlib import Path
import subprocess


ROOT = Path(__file__).resolve().parents[2]
BASELINE = "b64a3ac532a4bfed61179e3cf6f40a5918334983"
IMPLEMENTATION = "82bcea9e5dd43bf229f4e366e8c0043597e6dbf0"
CLOSE = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/sell/CloseLease.kt"
BOT = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt"
SAFETY = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/sell/SellSafetyPolicy.kt"
PROTECTIVE = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/sell/ProtectiveExitClass7807.kt"
REASONS = (
    ("TRAIL_REASON_8630", "RUNNER_DOCTRINE_TRAIL_8630"),
    ("TRAIL_REASON_9230", "RUNNER_HUNTER_TRAIL_9230"),
    ("TRAIL_REASON_9278", "RUNNER_DOCTRINE_LAUNCH_TRAIL_9278"),
    ('r == "RAPID_TRAILING_STOP"', "RAPID_TRAILING_STOP"),
)


def git(*args: str) -> str:
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True)


def current(path: str) -> str:
    return (ROOT / path).read_text()


def baseline(path: str) -> str:
    return git("show", f"{BASELINE}:{path}")


def urgent_body(text: str) -> str:
    return text.split("fun urgentProfitCapture7965", 1)[1].split("\n    }", 1)[0]


def bot_urgent_region(text: str) -> str:
    """Exact 9542 BotService consumer, not unrelated later service code."""
    request = text.split("private fun requestSellOffLoop7288(", 1)[1]
    return request.split("val owner = offLoopSellsInFlight7288.compute", 1)[0].split(
        "val retryMs7392 = when {", 1
    )[1]


def main() -> None:
    # Keep the original frozen source comparison usable by test-only release
    # descendants. The production implementation must remain in the candidate's
    # ancestry and every file covered by this proof must still be byte-identical
    # to that exact implementation. A later production edit therefore fails
    # closed until this comparison is deliberately refreshed.
    head = git("rev-parse", "HEAD").strip()
    subprocess.check_call(
        ["git", "merge-base", "--is-ancestor", IMPLEMENTATION, head], cwd=ROOT
    )
    for path in (SAFETY,):
        assert current(path) == git("show", f"{IMPLEMENTATION}:{path}"), path
    # Keep CloseLease.kt byte-identical to 9542 up to the intentional 5.0.9669
    # PROFIT_LOCK/GREEN_FLOOR addition to urgentProfitCapture7965 (7yV9JzdV -60.78 pts).
    close_9669_old = '            r.startsWith("TICK_PROFIT_LOCK") || r.startsWith("LIFECYCLE_PROFIT_")'
    close_9669_new = (
        '            // V5.0.9669 — match SellRouteRace8083.urgent (9664): PROFIT_LOCK_GREEN_FLOOR (7yV9JzdV -60.78 pts) and\n'
        '            // COINEXIT_9452_PROFIT_LOCK_* must bypass the 60s soft backoff in CloseLease.acquireForLot too.\n'
        '            r.startsWith("TICK_PROFIT_LOCK") || r.startsWith("LIFECYCLE_PROFIT_") ||\n'
        '            r.contains("PROFIT_LOCK") || r.contains("GREEN_FLOOR")'
    )
    # 9749 keeps a duplicate urgent request from interrupting its own unsigned attempt.
    # Reconstruct the entire file with exactly these two reviewed changes.
    close_9749_old = """
        if (l.emergencyWaiting8087 == null) return false
        if (ProtectiveExitClass7807.isEmergency(runningReason)) return false"""
    close_9749_new = """
        val waiting = l.emergencyWaiting8087 ?: return false
        if (ProtectiveExitClass7807.isEmergency(runningReason)) return false
        // A repeated profit lock can request a retry if this attempt fails. It must not
        // interrupt its own unsigned route. A queued hard stop still takes priority.
        if (urgentProfitCapture7965(waiting) && waiting == canonicalReason(runningReason)) return false"""
    expected_close = git("show", f"{IMPLEMENTATION}:{CLOSE}").replace(close_9669_old, close_9669_new, 1)
    assert expected_close.count(close_9749_old) == 1
    assert current(CLOSE) == expected_close.replace(close_9749_old, close_9749_new, 1), CLOSE
    # Keep the complete ProtectiveExitClass7807 classifier byte-identical while
    # allowing EmergencyExitDispatcher7807's thread pool to be bounded (9651).
    def protective_classifier(text: str) -> str:
        return text.split("object EmergencyExitDispatcher7807", 1)[0]
    assert protective_classifier(current(PROTECTIVE)) == protective_classifier(
        git("show", f"{IMPLEMENTATION}:{PROTECTIVE}")
    ), PROTECTIVE
    # BotService legitimately changes in later releases. Pin the complete
    # urgent-profit coalesce classifier introduced by 9542 rather than making
    # unrelated startup/authority/UI edits fail this runner proof.
    assert bot_urgent_region(current(BOT)) == bot_urgent_region(
        git("show", f"{IMPLEMENTATION}:{BOT}")
    ), BOT

    before = urgent_body(baseline(CLOSE))
    after = urgent_body(current(CLOSE))
    for symbol, reason in REASONS:
        assert symbol not in before, f"frozen parent unexpectedly classifies {reason}"
        assert symbol in after, f"candidate does not classify {reason}"

    bot = current(BOT)
    urgent = bot.index("CloseLease.urgentProfitCapture7965(reason) ->")
    ordinary = bot.index('reason.contains("PROFIT_LOCK") || reason.contains("PEAK")')
    assert urgent < ordinary
    assert "ProtectiveExitClass7807.emergencyRetryDelayMs(1)" in bot[urgent:ordinary]

    # The production safety and emergency authorities are byte-identical to the
    # frozen parent: urgent execution must not acquire emergency slippage.
    assert current(SAFETY) == baseline(SAFETY)
    assert protective_classifier(current(PROTECTIVE)) == protective_classifier(baseline(PROTECTIVE))
    print(
        "runnerTrailLanding9542 "
        f"baseline={BASELINE} implementation={IMPLEMENTATION} reasons={len(REASONS)} "
        "urgent=0->4 safety=unchanged protective=unchanged"
    )


if __name__ == "__main__":
    main()
