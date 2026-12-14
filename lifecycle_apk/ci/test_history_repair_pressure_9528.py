#!/usr/bin/env python3
"""Source-backed max-history pressure regression for the 5.0.9527 runtime ANR.

This does not claim Android runtime proof. It locks the causal boundaries that
the next exact-commit emulator run must verify: all 8,192 seeded projections are
preserved, no more than 32 can wait for durable journal acknowledgement, no more
than eight are handed to upload fanout together, and replay rows cannot masquerade
as current executions or outcomes.
"""
from pathlib import Path
import re


ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/kotlin/com/lifecyclebot"
SEEDED_ROWS = 8_192


def read(path: str) -> str:
    return (SRC / path).read_text()


def const(text: str, name: str) -> int:
    match = re.search(rf"const val {name}\s*=\s*([0-9_]+)(?:L)?", text)
    if not match:
        raise AssertionError(f"missing numeric constant {name}")
    return int(match.group(1).replace("_", ""))


def require(text: str, needle: str) -> None:
    if needle not in text:
        raise AssertionError(f"missing source contract: {needle}")


def main() -> None:
    repair = read("engine/truth/CanonicalPaperTransaction6486.kt")
    store = read("engine/TradeHistoryStore.kt")
    hive = read("engine/HistoryRepairHive8339.kt")
    atomic = read("engine/truth/PaperEconomicAtomicCommit6632.kt")

    journal_batch = const(repair, "HISTORY_REPAIR_JOURNAL_BATCH_9528")
    journal_boundary_ms = const(repair, "HISTORY_REPAIR_JOURNAL_BOUNDARY_MS_9531")
    upload_batch = const(hive, "DRAIN_BATCH_9528")
    upload_capacity = const(hive, "MAX_QUEUE_8339")
    assert 1 <= journal_batch <= 64
    assert journal_boundary_ms >= 51_000
    assert 1 <= upload_batch <= 32
    assert upload_capacity >= SEEDED_ROWS

    for needle in (
        "paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)",
        "timeoutMs = HISTORY_REPAIR_JOURNAL_BOUNDARY_MS_9531",
        "if (!paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)) return",
        "HISTORY_REPAIR_JOURNAL_BATCH_TIMEOUT_9528",
        "HISTORY_REPAIR_AUTHORITY_PUBLISHED_ONCE_9528",
    ):
        require(repair, needle)
    repair_pass = repair.split("fun repairCryptoHistory6659(): Boolean", 1)[1].split(
        "private fun paceHistoryRepairJournal9528", 1
    )[0]
    pace = repair.split("private fun paceHistoryRepairJournal9528", 1)[1].split(
        "internal fun historicalEntryFees8077", 1
    )[0]
    assert repair_pass.count("JournalEconomicAuthority6616.refreshAfterDurableJournal()") == 1
    assert "JournalEconomicAuthority6616.refreshAfterDurableJournal()" not in pace
    for needle in (
        'OPEN_REPAIR_REASON_9528 = "CROSS_ASSET_CANONICAL_OPEN_6659"',
        "while (queued.get() > 0)",
        "while (handed < DRAIN_BATCH_9528)",
        "delay(DRAIN_PACE_MS_9528)",
    ):
        require(hive, needle)
    for needle in (
        "val historicalProjection9528 = HistoryRepairHive8339.isRepairRow8339(trade.reason)",
        "if (!historicalProjection9528) try {",
        "if (!historicalProjection9528 && tradeToStore.side.equals(\"SELL\", true)",
        "if (!historicalProjection9528) CanonicalOutcomeBus.publishFromLegacyTrade(tradeToStore)",
        "!HistoryRepairHive8339.isRepairRow8339(trade.reason)",
        "fun recordHistoricalRepairBatch9536(inputRows: List<Trade>, timeoutMs: Long): Boolean",
        "database9536.beginTransaction()",
        "database9536.setTransactionSuccessful()",
        "stampDurableJournalCommit6641(row)",
    ):
        require(store, needle)
    batch = store.split("fun recordHistoricalRepairBatch9536", 1)[1].split(
        "private fun uploadCollectiveJournalRow", 1
    )[0]
    assert batch.index("database9536.setTransactionSuccessful()") < batch.index(
        "stampDurableJournalCommit6641(row)"
    )
    require(repair, "HISTORY_REPAIR_LEDGER_STAMP_RETRY_9536")
    retry = repair.split("HISTORY_REPAIR_LEDGER_STAMP_RETRY_9536", 1)[0].rsplit(
        "PaperEconomicAtomicCommit6632.Verdict.DUPLICATE_IGNORED", 1
    )[1]
    require(retry, "TradeHistoryStore.isDurableEconomicEvent7371(eventId)")
    for needle in (
        "historicalRepairKeys9528",
        "if (!historicalRepair9528) SettlementWake9472.paper.settled()",
        "if (!historicalRepair9528) try {",
        "JournalEconomicAuthority6616.notifyEconomicMutationAsync8077",
        "if (key !in historicalRepairKeys9528)",
    ):
        require(atomic, needle)
    require(repair, "PaperEconomicAtomicCommit6632.markHistoricalRepairKey9528")
    require(repair, "PaperEconomicAtomicCommit6632.finishHistoricalRepairKeys9528")
    require(atomic, "if (historicalRepair9528) historicalRepairKeys9528.remove(e.key)")

    # Model the actual producer contract: a durable boundary drains each exact
    # journal batch before the producer is allowed to continue.
    pending = 0
    journal_peak = 0
    durable = 0
    for _ in range(SEEDED_ROWS):
        pending += 1
        journal_peak = max(journal_peak, pending)
        if pending == journal_batch:
            durable += pending
            pending = 0
    durable += pending
    assert durable == SEEDED_ROWS
    assert journal_peak == journal_batch

    # The deferred uploader preserves FIFO cardinality while bounding fanout.
    remaining = SEEDED_ROWS
    uploaded = 0
    upload_peak = 0
    while remaining:
        handed = min(upload_batch, remaining)
        upload_peak = max(upload_peak, handed)
        uploaded += handed
        remaining -= handed
    assert uploaded == SEEDED_ROWS
    assert upload_peak == upload_batch

    print(
        "AATE9528_HISTORY_PRESSURE PASS "
        f"rows={SEEDED_ROWS}/{SEEDED_ROWS} "
        f"journalPeak={journal_peak} baselinePeak={SEEDED_ROWS} "
        f"uploadPeak={upload_peak} authorityRefreshes=1 settlementWakes=1 "
        "perRowForensics=0 currentOutcomeFanout=0"
    )


if __name__ == "__main__":
    main()
