#!/usr/bin/env python3
"""Source-backed pressure/fairness regression for finalized-bus retry 9540.

This is a deterministic model and source contract, not Android heap or live-profit proof.
It compares the captured 5.0.9494 population with the bounded unresolved-ID design.
"""
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt"
CAPTURED_TERMINALS = 5_494
REGISTERED_CONSUMERS = 29
PAPER_CORRESPONDENCE_CONSUMERS = 1
EXACT_POLICY_CHALLENGER_CONSUMERS = 1
RETRY_BATCH = 32


def require(source: str, needle: str) -> None:
    if needle not in source:
        raise AssertionError(f"missing 9540 source contract: {needle}")


def main() -> None:
    source = SOURCE.read_text()
    for needle in (
        "private val pendingRetries9540",
        "private const val RETRY_BATCH_9540 = 32",
        "internal fun retryBatch9540(",
        "for (env in retryBatch9540(name, limit = limit))",
        "val limit = if (name == PaperCorrespondence9018.CONSUMER_9864) PAPER_CORRESPONDENCE_BATCH_9864 else RETRY_BATCH_9540",
        "private const val PAPER_CORRESPONDENCE_BATCH_9864 = 32",
        "private const val PAPER_CORRESPONDENCE_WRITES_9864 = 8",
        "it.exactPolicyAttempts9866 < 32 && it.exactPolicyWrites9866 < 4",
        "if (name == com.lifecyclebot.engine.ExactPolicyChallenger9866.CONSUMER && !exactPolicyWorkerEligible9866()) continue",
        "val pending = pendingRetries9540[\"ModeLearning9465\"]",
        "settlePending9540(consumer, tradeId)",
        "!consumerAcks.containsKey(consumer)",
        "retry9540[pending=$pending9540",
    ):
        require(source, needle)

    redelivery = source.split("fun redeliverPending6486()", 1)[1].split(
        "fun requestRetry6486()", 1
    )[0]
    assert "for (env in canonicalSeen.values)" not in redelivery
    assert "canonicalSeen.values.filter" not in redelivery
    pending = source.split("fun pending(consumer: String", 1)[1].split(
        "fun canonicalUnique()", 1
    )[0]
    assert "canonicalSeen.keys.filter" not in pending
    assert "consumer !in consumerAcks" not in pending

    baseline = CAPTURED_TERMINALS * REGISTERED_CONSUMERS
    bounded = RETRY_BATCH * (REGISTERED_CONSUMERS + PAPER_CORRESPONDENCE_CONSUMERS + EXACT_POLICY_CHALLENGER_CONSUMERS)
    reduction = (baseline - bounded) * 100.0 / baseline

    # One permanently failing ID is reinserted at the tail; four bounded passes
    # still visit all 101 identities instead of starving the later 100.
    queue = list(range(101))
    seen = set()
    for _ in range(4):
        batch = queue[:RETRY_BATCH]
        queue = queue[RETRY_BATCH:]
        for identity in batch:
            seen.add(identity)
            queue.append(identity)
    assert len(seen) == 101
    print(
        f"baselineDeliverOne={baseline} boundedPerPass<={bounded} "
        f"reduction={reduction:.2f}% failureFairness={len(seen)}/101 exact"
    )


if __name__ == "__main__":
    main()
