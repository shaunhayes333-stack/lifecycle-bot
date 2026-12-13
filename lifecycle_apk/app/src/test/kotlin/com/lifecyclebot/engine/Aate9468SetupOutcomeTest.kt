package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LanePocket8934 as Pocket
import com.lifecyclebot.engine.truth.SetupBand9342 as Band
import com.lifecyclebot.engine.truth.StopTargetPocket9440 as Stops
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class Aate9468SetupOutcomeTest {
    @Test fun aLaterEndpointCannotReverseAStopOrStandInForAnUnknownPath() {
        // Synthetic identities with the archived PROJECT_SNIPER stop and endpoint.
        val start = 1796611954270L
        fun row(i: Int) = JSONObject().put("mint","synthetic-mint-$i").put("lane","PROJECT_SNIPER")
            .put("setup","MICRO_CAP_IGNITION").put("t",start).put("horizonMs",3600000L)
            .put("net",63.9657).put("gross",66.84754).put("peakPct",70.0).put("minPct",-89.70816)
            .put("cost",2.88184).put("mcap",12000.0).put("diag8891",JSONObject().put("accepted",56))
        fun verdict() = Band.verdictOf("PROJECT_SNIPER","MICRO_CAP_IGNITION",12000.0)
        fun clear() { Pocket.resetForTest8934(); Band.resetForTest(); Stops.resetForTest() }
        clear()
        try {
            repeat(24) { Pocket.fileForTest8934(row(it)) }
            assertEquals(Band.Verdict.UNPROVEN,verdict())
            repeat(24) { i ->
                val exit = JSONObject().put("kind","SL").put("design","tp25/sl12/5m").put("basis9286",1)
                    .put("net",-92.59).put("pathBasis9308","OBSERVED_COMPLETION_9308_V1")
                    .put("entryMs9308",start).put("deadlineMs9308",start+300000L)
                    .put("quoteMs9308",start+203000L).put("witnessMs9308",start+203000L)
                Pocket.fileForTest8934(row(i).put("laneExit9077",exit))
            }
            assertEquals(Band.Verdict.LOSES,verdict())
        } finally { clear() }
    }
}
