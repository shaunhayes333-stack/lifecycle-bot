"""Add actual Executor confirmation bodies to the canonical exit source witness.

Only the surrounding stores/providers/UI sinks are adapted. The account, promote,
post-promote continuation, direct gate, mint-fill record, entry receipt and journal
backfill bodies are read unchanged from the current production source. The frozen
negative control is the reviewed 9508 repair draft before its accounting split;
it is deliberately not attributed to the accepted 9507 release.
"""
from __future__ import annotations

import hashlib
from pathlib import Path


DRAFT_PROMOTION_SHA = "b404cdb770000df4219641ea76e68ba761df5606079c140d9a491b455dc14b7f"
DRAFT_CONTINUATION_SHA = "4670337a744225bcdebb167ba55f37407144689533e7c98abde63ad3bfe2dc63"


def generate(source: Path, fixtures: Path, write, read, between) -> dict:
    executor = read("com/lifecyclebot/engine/Executor.kt")
    account = between(executor, "            fun commitVerifiedLiveBuySideEffects6637(",
                      "\n            // V5.9.15 / V5.9.102:")
    promote = between(executor, "                fun promoteVerifiedLiveBuy(",
                      "\n                fun buildOwnerAccountProof(")
    complete_at = executor.index("                fun completeVerifiedLiveBuyWithProof(")
    continuation_at = executor.index("                    val isCurrentLot9508 = {", complete_at)
    continuation_end = executor.index("\n                }\n\n                if (verifiedQty > 0.0)", continuation_at)
    continuation = executor[continuation_at:continuation_end]
    direct_at = executor.index("                if (verifiedQty > 0.0)", continuation_end)
    direct_end = executor.index("                        val proof = verifiedProof", direct_at)
    direct = executor[direct_at:direct_end]
    draft_promote = (fixtures / "PromotionDraftBeforeAccountingSplit9508.kt.inc").read_text()
    draft_continuation = (fixtures / "ContinuationDraftBeforeAccountingSplit9508.kt.inc").read_text()
    assert hashlib.sha256(draft_promote.encode()).hexdigest() == DRAFT_PROMOTION_SHA, "Pre-split draft control changed"
    assert hashlib.sha256(draft_continuation.encode()).hexdigest() == DRAFT_CONTINUATION_SHA, "Pre-split draft control changed"

    constructor = """(token: TokenState, receipt: VerifiedEntryHandoff9508.Receipt,
    captured: VerifiedEntryHandoff9508.Captured?) : ContinuationBoundary(token, receipt, captured) {
"""
    run_prefix = """
    fun run(): Boolean {
        val entryForSeal9508 = VerifiedEntryHandoff9508.forSeal(capturedEntry9508, committedReceipt9508)
        promoteVerifiedLiveBuy(qtyUi, stage, proof.decimals, actualCostSol6486, proof.amountRaw,
            pidLive6486, capturedEntry9508, committedReceipt9508)
"""
    direct_run = "\n    fun runDirect(): Boolean? {\n        val verifiedQty = qtyUi\n" + direct + \
        "\n                            return run()\n                        }\n                    }\n        return null\n    }\n"
    engine_boundary = (fixtures / "ContinuationBoundary.kt.inc").read_text()
    write("ContinuationHarness.kt", "package com.lifecyclebot.engine\n" + engine_boundary +
          "\nclass CurrentContinuationHarness" + constructor + account + "\n" + promote +
          run_prefix + continuation + "\n    }\n" + direct_run + "\n}\n" +
          "\nclass DraftContinuationHarness" + constructor + draft_promote +
          run_prefix + draft_continuation + "\n    }\n}\n")
    write("ContinuationTruthBoundary.kt", "package com.lifecyclebot.engine.truth\n" +
          (fixtures / "ContinuationTruthBoundary.kt.inc").read_text())
    write("ContinuationEducationBoundary.kt", "package com.lifecyclebot.v3.scoring\n" +
          (fixtures / "ContinuationEducationBoundary.kt.inc").read_text())

    registry = read("com/lifecyclebot/engine/CanonicalBuyFillRegistry.kt")
    fill_type = between(registry, "    data class CanonicalBuyFill(", "    private val fills")
    record = between(registry, "    fun record(", "    fun get(mint:")
    registry_template = (fixtures / "ContinuationRegistryBoundary.kt.inc").read_text()
    write("ContinuationRegistry.kt", registry_template.replace("/* ACTUAL_FILL_TYPE */", fill_type)
          .replace("/* ACTUAL_RECORD_METHOD */", record))

    receipt = read("com/lifecyclebot/engine/truth/EntryReceipt8500.kt")
    receipt_type = between(receipt, "    data class Receipt8500(", "    private const val PERSIST_KEY_8500")
    receipt_method = between(receipt, "    @Synchronized\n    fun onLiveBuy8500(", "    /** RunnerCapture8017.onClose8017:")
    receipt_template = (fixtures / "ContinuationReceiptBoundary.kt.inc").read_text()
    write("ContinuationReceipt.kt", receipt_template.replace("/* ACTUAL_RECEIPT_TYPE */", receipt_type)
          .replace("/* ACTUAL_RECEIPT_METHOD */", receipt_method))

    journal = read("com/lifecyclebot/engine/TradeHistoryStore.kt")
    backfill = between(journal, "    fun backfillLastBuyEntryQty6311(", "    /**\n     * V5.0.6337 — retrieve")
    journal_members = (fixtures / "ContinuationJournalBoundary.kt.inc").read_text() + "\n" + backfill

    facts = read("com/lifecyclebot/engine/truth/TokenFacts.kt")
    fact_members = "\n".join(line for line in facts.splitlines()
                               if "enum class Field " in line or "data class Fact(" in line
                               or "fun carryObservedClocks9509(" in line) + "\n"
    supply = read("com/lifecyclebot/engine/truth/MintSupply8418.kt")
    supply_types = between(supply, "    enum class Source8418(", "    const val SPL_TOKEN_PROGRAM_8418")
    write("SupplyCopyTypes.kt", "package com.lifecyclebot.engine.truth\nimport java.math.BigInteger\n" +
          "import java.math.BigDecimal\nobject MintSupply8418 {\n" + supply_types + "\n}\n")
    # Chart read itself is the actual immutable object. Only chart producer value types are boundary adapters.
    write("ChartCopyBoundary.kt", """package com.lifecyclebot.engine
object LifecycleStrategy {
    enum class PatternName { RISING }
    data class Pattern(val pattern: PatternName, val confidence: Double)
    data class ChartFrame8521(val observedThroughMs: Long, val bars: Int, val lastClose: Double,
        val lastThreeLows: List<Double>, val pool: String, val pattern: Pattern? = null)
}
""")
    write("ChartFrameCopyBoundary.kt", """package com.lifecyclebot.engine.truth
object MultiTimeframeCharts8521 {
    enum class Frame8521(val label: String, val intervalMs: Long) { M1("1m",60000), M5("5m",300000), M15("15m",900000) }
}
""")
    read("com/lifecyclebot/engine/truth/DecisionCharts9097.kt")
    return {
        "journal_members": journal_members,
        "token_fact_members": fact_members,
        "extra_paths": [source / "com/lifecyclebot/engine/truth/DecisionCharts9097.kt",
                        fixtures / "ActualVerifiedBuyContinuationTest.kt"],
        "junit_classes": ["com.lifecyclebot.engine.ActualVerifiedBuyContinuationTest"],
        "body_sha256": {"account": hashlib.sha256(account.encode()).hexdigest(),
                        "promote": hashlib.sha256(promote.encode()).hexdigest(),
                        "continuation": hashlib.sha256(continuation.encode()).hexdigest(),
                        "direct_gate": hashlib.sha256(direct.encode()).hexdigest(),
                        "registry_record": hashlib.sha256(record.encode()).hexdigest(),
                        "entry_receipt": hashlib.sha256(receipt_method.encode()).hexdigest(),
                        "journal_backfill": hashlib.sha256(backfill.encode()).hexdigest()},
    }
