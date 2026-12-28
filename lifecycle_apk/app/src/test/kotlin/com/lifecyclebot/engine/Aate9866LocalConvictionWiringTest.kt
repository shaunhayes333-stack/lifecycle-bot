package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9866LocalConvictionWiringTest {
    @Test fun resolverUsesOnlySameInvocationEvidenceAndNoMintRegistryWrite() {
        val body = File("src/main/kotlin/com/lifecyclebot/engine/truth/OrderSizeResolver6441.kt").readText()
        assertTrue(body.contains("val localConviction7863 = (ssiMult6684 * labMult6684 * expressAdmissionMult6833)"))
        assertTrue(body.contains("convictionMultiplier6909, localConviction7863, mint.isNotBlank(), paperMode"))
        assertFalse(body.contains("EntryConvictionRegistry6909.stamp6909("))
        assertFalse(body.contains("EntryConvictionRegistry6909.convictionFor6909("))
    }
}
