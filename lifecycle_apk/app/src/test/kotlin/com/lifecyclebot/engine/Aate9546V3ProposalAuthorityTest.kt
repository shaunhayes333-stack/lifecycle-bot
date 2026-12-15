package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9546 — embedded V3 is a scored proposal producer; BotService lane/FDG remains execution authority.
 *
 * Exact rejected-9544 device evidence contains 645 pre-restart
 * V3_EXEC_NO_FDG_TICKET_8418:EXECUTION_TICKET_MISSING_7835 callbacks.  Those callbacks could never own a
 * sealed ticket: BotService deliberately rejected them, then evaluated the same candidate through its canonical
 * lane/FDG path.  Bf8/tetsuo is the named trace: the generic callback failed at 04:07:09.086, a sealed QUALITY
 * ticket followed at 04:07:12.061 and the PAPER lot opened at 04:07:13.412.
 *
 * This test locks the authority split.  It does not assert that any proposal should trade, and it preserves the
 * missing-ticket refusal for every caller that does attempt execution without sealed provenance.
 */
class Aate9546V3ProposalAuthorityTest {
    private val orchestrator = File("src/main/kotlin/com/lifecyclebot/v3/core/BotOrchestrator.kt").readText()
    private val manager = File("src/main/kotlin/com/lifecyclebot/v3/V3EngineManager.kt").readText()
    private val service = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()

    @Test fun embeddedManagerSelectsProposalOnlyAuthority() {
        assertTrue(manager.contains("canonicalProposalOnly9546 = true"))
        assertTrue(manager.contains("is ProcessResult.ExecuteProposal ->"))
        val proposalCase = manager.substringAfter("is ProcessResult.ExecuteProposal ->")
            .substringBefore("is ProcessResult.Executed ->")
        assertTrue(proposalCase.contains("V3 PROPOSAL:"))
        assertTrue(proposalCase.contains("canonical lane/FDG required"))
        assertTrue(proposalCase.contains("V3Decision.execute("))
        assertFalse(proposalCase.contains("onExecuteCallback"))
        assertFalse(proposalCase.contains("TradeExecutor"))
    }

    @Test fun proposalReturnsBeforeAnyExecutorCallbackOrExecutedLifecycleStamp() {
        val handle = orchestrator.substringAfter("private fun handleExecute(")
            .substringBefore("fun getShadowTracker()")
        val proposalGuard = handle.indexOf("if (canonicalProposalOnly9546)")
        val proposalReturn = handle.indexOf("return ProcessResult.ExecuteProposal(")
        val executorStart = handle.indexOf("\"EXECUTOR_START\"")
        val executorCall = handle.indexOf("tradeExecutor.execute(")
        val executedStamp = handle.indexOf("LifecycleState.EXECUTED")

        assertTrue(proposalGuard >= 0)
        assertTrue(proposalReturn > proposalGuard)
        assertTrue(executorStart > proposalReturn)
        assertTrue(executorCall > proposalReturn)
        assertTrue(executedStamp > executorCall)
        assertTrue(handle.substring(proposalGuard, executorStart).contains("\"V3_PROPOSAL_READY\""))
        assertFalse(handle.substring(proposalGuard, executorStart).contains("MemePipelineTracer.blocked("))
    }

    @Test fun directUsersAndMissingTicketSafetyRemainUnchanged() {
        assertTrue(orchestrator.contains("private val canonicalProposalOnly9546: Boolean = false"))
        assertTrue(orchestrator.contains("val execResult = tradeExecutor.execute(candidate, size, decision, scoreCard)"))

        val refusal = service.substringAfter("private fun v3TicketRefusal8418(")
            .substringBefore("// ═══════════════════════════════════════════════════════════════════════════")
        assertTrue(refusal.contains("ExecutableOpenGate.ticketForAttempt(V3ExecutionTicket8418.V3_ATTEMPT_ID_8418)"))
        assertTrue(refusal.contains("V3ExecutionTicket8418.refusal8418(ticket, ts.mint, mode, sizeSol)"))
        assertTrue(refusal.contains("V3_EXEC_NO_FDG_TICKET_8418_"))
        assertTrue(refusal.contains("V3_EXEC_NO_FDG_TICKET_8418:\$refusal"))

        val bridge = service.substringAfter("fun runV3Execution(")
            .substringBefore("private fun noteShitcoinBootstrapRefused8418")
        assertTrue(bridge.indexOf("v3TicketRefusal8418(ts, req.sizeSol)") < bridge.indexOf("executor.doBuy("))
    }
}
