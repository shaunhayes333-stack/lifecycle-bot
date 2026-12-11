package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731 as L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9434 — the labeler holds each precursor deflated: the same text back, a fraction of the bytes. */
class Aate9434LabelerPrecursorDeflatedTest {
    @Test fun sameTextFewerBytes() {
        val text = org.json.JSONObject().put("v", 1).put("assetId", "So11111111111111111111111111111111111111112")
            .put("lane", "EXPRESS").put("sc9121", org.json.JSONObject().put("u.momentum", 12.5).put("u.flow", 3.0)).toString().repeat(8)
        val z = L.deflate9434(text)!!
        assertEquals(text, L.inflate9434(z))
        assertTrue("deflated ${z.size} of ${text.length}", z.size * 3 < text.length)
        assertNull(L.deflate9434(""))
        assertEquals("", L.inflate9434(null))
        assertEquals("", L.inflate9434(byteArrayOf(1, 2, 3)))
    }
}
