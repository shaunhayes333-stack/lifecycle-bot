package com.lifecyclebot.engine

import com.lifecyclebot.perps.FlashAccountProof9549
import com.lifecyclebot.perps.flashAccountProof9549
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9549FlashAccountProofTest {
    @Test fun unavailableAndMalformedSnapshotsCannotSettleAFlashAccount() {
        val key = "lot-A"
        assertEquals(FlashAccountProof9549.UNKNOWN, flashAccountProof9549(null, key))
        assertEquals(FlashAccountProof9549.UNKNOWN, flashAccountProof9549(JSONArray("[]"), ""))
        assertEquals(FlashAccountProof9549.UNKNOWN, flashAccountProof9549(JSONArray("[{}]"), key))
        assertEquals(FlashAccountProof9549.UNKNOWN, flashAccountProof9549(JSONArray("""[{"key":123}]"""), key))
        assertEquals(FlashAccountProof9549.PRESENT, flashAccountProof9549(JSONArray("""[{},{"key":"lot-A"}]"""), key))
        assertEquals(FlashAccountProof9549.ABSENT, flashAccountProof9549(JSONArray("[]"), key))
        assertEquals(FlashAccountProof9549.ABSENT, flashAccountProof9549(JSONArray("""[{"key":"lot-B"}]"""), key))
    }

    @Test fun exactAccountProofAndProceedsPrecedeSettlementWithoutSubstitutingSpot() {
        val s = File("src/main/kotlin/com/lifecyclebot/perps/MarketsLiveExecutor.kt").readText()
        val close = s.substringAfter("suspend fun closeLivePositionProof6486(").substringBefore("@Deprecated")
        assertTrue(close.contains("flashAccountProof9549(fetchFlashPositions(flashOwner9549), flashCloseKey9549)"))
        val guard = close.indexOf("if (flashProof9549 != FlashAccountProof9549.ABSENT || proceedsSol <= 0.0)")
        assertTrue(guard > 0 && guard < close.lastIndexOf("CanonicalPositionAuthority6441.partialSell("))
        val dispatch = s.substringAfter("private suspend fun closeLivePositionCore6486(")
        assertTrue(dispatch.substringBefore("val isShortBridge").contains(
            """if (canonicalPos6486.mint.startsWith("flash:")) return@withContext Pair(false, flashSig)"""))
    }
}
