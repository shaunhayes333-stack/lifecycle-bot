package com.lifecyclebot.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Aate9771HeliusFrameTest {
    private val share = HeliusSocketShare8191

    @Test fun methodAndNotificationHeadersKeepTheirExactWindows() {
        val method = "\"method\""
        val reply = "{\"id\":42,"
        assertNull(share.replyId8191(reply.padEnd(200 - method.length) + method))
        assertEquals(42L, share.replyId8191(reply.padEnd(201 - method.length) + method))
        val header = "Notification\""
        val tail = "\"subscription\":73}"
        assertEquals(73L, share.subscriptionId8191(header.padStart(120) + tail))
        assertNull(share.subscriptionId8191(header.padStart(121) + tail))
    }

    @Test fun onlyBoundedIdAndSubscriptionFieldsAreConsidered() {
        val id = "\"id\":42"
        assertEquals(42L, share.replyId8191(id.padStart(200) + "}"))
        assertNull(share.replyId8191(id.padStart(201) + "}"))
        val header = "{\"method\":\"logsNotification\","
        val middle = "Ω".repeat(100_000) + "\"subscription\":99," + "x".repeat(100_000)
        val tail = "\"subscription\":34}"
        assertNull(share.subscriptionId8191(header + middle))
        assertEquals(34L, share.subscriptionId8191(header + middle + tail.padEnd(120)))
        assertNull(share.subscriptionId8191(header + middle + tail.padEnd(121)))
        val head = header + "\"subscription\":12,"
        assertEquals(34L, share.subscriptionId8191(head + middle + tail))
        assertEquals(12L, share.subscriptionId8191(head + middle + tail.padEnd(121)))
    }

    @Test fun malformedOrOverlongNumbersAndUnrelatedKeysRemainUnclaimed() {
        for (raw in listOf("", "\"id\"", "\"ID\":2}", "\"id\":-1}", "\"id\":\"5\"}",
            "\"id\":1.5}", "\"id\":5", "\"id\":1234567890123456789}")) {
            assertNull(share.replyId8191(raw))
            assertNull(share.subscriptionId8191(raw))
        }
        assertEquals(123456789012345678L, share.replyId8191("\"id\"\t:\n123456789012345678,"))
    }
}
