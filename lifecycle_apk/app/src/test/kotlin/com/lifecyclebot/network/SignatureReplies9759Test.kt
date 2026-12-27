package com.lifecyclebot.network

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SignatureReplies9759Test {
    private val unseen = JSONObject("""{"value":[null]}""")

    @Test fun oneNodeCannotAnswerForAnother() {
        val replies = SignatureReplies9759(3)
        assertTrue(SignatureReplies9759(0).unread(true))
        assertTrue(replies.unread(false))
        replies.record(0, unseen)
        replies.record(0, unseen)
        replies.record(1, unseen)
        assertFalse(replies.unread(false))
        assertTrue(replies.unread(true))
        replies.record(2, unseen)
        assertFalse(replies.unread(true))
    }

    @Test fun unknownCannotProveExpiry() {
        for (bad in listOf(null, "{}", """{"value":[]}""", """{"value":[false]}""",
                """{"value":[0]}""", """{"value":["null"]}""", """{"value":[null,null]}""")) {
            val replies = SignatureReplies9759(2)
            assertNull(replies.record(0, bad?.let { JSONObject(it) }))
            assertTrue(replies.unread(false))
            replies.record(1, unseen)
            assertTrue(replies.unread(true))
        }
    }

    @Test fun positiveAndFailedReceiptsSurviveOtherNodesBeingBehind() {
        for (err in listOf("null", """{"InstructionError":[0,"InvalidArgument"]}""")) {
            val replies = SignatureReplies9759(2)
            replies.record(0, unseen)
            val landed = JSONObject("""{"value":[{"confirmationStatus":"confirmed","err":$err}]}""")
            assertSame(landed.getJSONArray("value").getJSONObject(0), replies.record(1, landed))
            assertTrue(replies.unread(true))
        }
    }
}
