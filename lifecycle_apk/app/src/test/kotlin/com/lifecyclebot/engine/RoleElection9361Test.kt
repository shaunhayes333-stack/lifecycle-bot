package com.lifecyclebot.engine

import com.lifecyclebot.engine.ToolkitSignalSheet.DeskHypothesis
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RoleElection9361Test {
    private fun role(lane: String, value: Double) =
        DeskHypothesis(lane, ToolkitSignalSheet.Setup.NONE, value, "", "", 1.0, 1.0, 1.0, "")

    @Test fun stableRanksKeepVetoOrderAndSeparateDistinctVoters() {
        val roles = listOf(role("CORE", 98.0), role("express", 45.0), role("EXPRESS", 45.0),
            role("QUALITY", 44.999), role("MOONSHOT", 98.0))
        val seen = mutableListOf<DeskHypothesis>()
        val sorted = RoleElection9361.rank(roles, { seen.add(it); it.lane != "MOONSHOT" }, { it.conviction })
        assertEquals(roles, seen)
        assertEquals(roles.subList(1,4), sorted)
        assertFalse(RoleElection9361.hasTwoVoters(sorted))
        assertTrue(RoleElection9361.hasTwoVoters(sorted + role("QUALITY", 45.0)))
        assertFalse(RoleElection9361.hasTwoVoters(sorted + role("QUALITY", Double.NaN)))
        assertTrue(RoleElection9361.rank(roles, { false }, { error("ineligible") }).isEmpty())
    }

    @Test fun rankAndVoteMatchThePreviousElectionAcrossEveryOrdering() {
        val values = listOf(role("CORE", 80.0), role("EXPRESS", 44.0), role("MOONSHOT", 52.0),
            role("QUALITY", 46.0), role("TREASURY", 48.0), role("quality", Double.NaN))
        fun score(h: DeskHypothesis) = h.conviction + when (h.lane) {
            "EXPRESS" -> 8.0
            "QUALITY" -> 6.0
            "TREASURY" -> 4.0
            else -> 0.0
        }
        fun visit(rows: List<DeskHypothesis>) {
            val snapshot = rows.toList()
            val expected = rows.filter { it.lane.uppercase() != "CORE" }.sortedByDescending(::score)
            val result = RoleElection9361.rank(rows, { true }, ::score)
            assertEquals(expected, result)
            assertEquals(snapshot, rows)
            assertEquals(expected.filter { it.conviction >= 45.0 }.distinctBy { it.lane.uppercase() }.size >= 2,
                RoleElection9361.hasTwoVoters(result))
            for (h in values) if (h !in rows) visit(rows + h)
        }
        visit(emptyList())
    }

    @Test fun serviceUsesLocalRanksAndReportsProviderWaitWithoutGuessingItsCause() {
        val dir = File("src/main/kotlin/com/lifecyclebot/engine")
        val service = File(dir,"BotService.kt").readText()
        assertTrue(service.contains("RoleElection9361.rank("))
        assertTrue(service.contains("RoleElection9361.hasTwoVoters(rankedRoleHypotheses6614)"))
        val brief = File(dir,"DiagnosisBrief8438.kt").readText()
        assertFalse(brief.contains("yieldedToLive="))
        assertTrue(brief.contains("slotBusy="))
        assertTrue(brief.contains("sampledAtMs="))
        assertTrue(File(dir,"truth/DowntimeRecovery8430.kt").readText().contains("sampledAtMs="))
    }
}
