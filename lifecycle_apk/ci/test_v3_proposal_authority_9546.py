#!/usr/bin/env python3
"""V5.0.9546 embedded-V3 proposal/execution authority source contract."""

from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
ORCHESTRATOR = (ROOT / "app/src/main/kotlin/com/lifecyclebot/v3/core/BotOrchestrator.kt").read_text()
MANAGER = (ROOT / "app/src/main/kotlin/com/lifecyclebot/v3/V3EngineManager.kt").read_text()
SERVICE = (ROOT / "app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt").read_text()


class V3ProposalAuthority9546Test(unittest.TestCase):
    def test_embedded_manager_selects_proposal_only(self):
        self.assertIn("canonicalProposalOnly9546 = true", MANAGER)
        proposal = MANAGER.split("is ProcessResult.ExecuteProposal ->", 1)[1].split(
            "is ProcessResult.Executed ->", 1
        )[0]
        self.assertIn("V3 PROPOSAL:", proposal)
        self.assertIn("canonical lane/FDG required", proposal)
        self.assertIn("V3Decision.execute(", proposal)
        self.assertNotIn("onExecuteCallback", proposal)
        self.assertNotIn("TradeExecutor", proposal)

    def test_proposal_returns_before_executor_callback(self):
        handle = ORCHESTRATOR.split("private fun handleExecute(", 1)[1].split(
            "fun getShadowTracker()", 1
        )[0]
        guard = handle.index("if (canonicalProposalOnly9546)")
        returned = handle.index("return ProcessResult.ExecuteProposal(")
        executor_start = handle.index('"EXECUTOR_START"')
        executor_call = handle.index("tradeExecutor.execute(")
        executed_stamp = handle.index("LifecycleState.EXECUTED")
        self.assertLess(guard, returned)
        self.assertLess(returned, executor_start)
        self.assertLess(returned, executor_call)
        self.assertLess(executor_call, executed_stamp)
        proposal_path = handle[guard:executor_start]
        self.assertIn('"V3_PROPOSAL_READY"', proposal_path)
        self.assertNotIn("MemePipelineTracer.blocked(", proposal_path)

    def test_direct_default_and_missing_ticket_guard_are_retained(self):
        self.assertIn("private val canonicalProposalOnly9546: Boolean = false", ORCHESTRATOR)
        self.assertIn(
            "val execResult = tradeExecutor.execute(candidate, size, decision, scoreCard)",
            ORCHESTRATOR,
        )
        refusal = SERVICE.split("private fun v3TicketRefusal8418(", 1)[1].split(
            "// ═══════════════════════════════════════════════════════════════════════════", 1
        )[0]
        self.assertIn(
            "ExecutableOpenGate.ticketForAttempt(V3ExecutionTicket8418.V3_ATTEMPT_ID_8418)",
            refusal,
        )
        self.assertIn("V3ExecutionTicket8418.refusal8418(ticket, ts.mint, mode, sizeSol)", refusal)
        self.assertIn("V3_EXEC_NO_FDG_TICKET_8418_", refusal)
        self.assertIn("V3_EXEC_NO_FDG_TICKET_8418:$refusal", refusal)

        bridge = SERVICE.split("fun runV3Execution(", 1)[1].split(
            "private fun noteShitcoinBootstrapRefused8418", 1
        )[0]
        self.assertLess(bridge.index("v3TicketRefusal8418(ts, req.sizeSol)"), bridge.index("executor.doBuy("))


if __name__ == "__main__":
    unittest.main()
