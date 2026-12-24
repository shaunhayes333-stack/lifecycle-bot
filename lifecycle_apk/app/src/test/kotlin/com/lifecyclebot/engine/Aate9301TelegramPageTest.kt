package com.lifecyclebot.engine

import com.lifecyclebot.network.TelegramScraper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9301 — a Telegram channel page is fetched and parsed once for every coin; each coin's selection is unchanged. */
class Aate9301TelegramPageTest {
    private fun msg(text: String, time: String? = null) =
        """<div class="tgme_widget_message_text js-message_text" dir="auto">$text</div>""" +
            (if (time != null) """<time datetime="$time" class="time">x</time>""" else "")

    private val html = "<html>" +
        msg("Big news for <b>WIF</b><br/>dev is   based", "2026-12-06T07:00:00+00:00") +
        msg("ok", "2026-12-06T07:01:00+00:00") +
        msg("nothing about any coin here at all", "2026-12-06T07:02:00+00:00") +
        msg("mint AbCdEfGh123 just launched") + "</html>"

    @Test fun thePageIsParsedOnceAndEachCoinSelectsItsOwnMentions() {
        val now = 1_800_000_000_000L
        val page = TelegramScraper.parsePage9301(html, now)
        assertEquals("the two-character message is dropped; its place on the page is kept", listOf(0, 2, 3), page.msgs.map { it.idx })
        assertEquals("Big news for WIF dev is based", page.msgs[0].text)
        val wif = TelegramScraper.eventsFor9301(page, "WIF", "ZZZZZZZZ999", now).filter { it.text.contains("WIF") }
        assertEquals(1, wif.size)
        assertEquals(java.time.Instant.parse("2026-12-06T07:00:00+00:00").toEpochMilli(), wif[0].ts)
        assertEquals("telegram", wif[0].source)
        val byMint = TelegramScraper.eventsFor9301(page, "NOSUCHSYMBOL", "AbCdEfGh123456", now).filter { it.text.contains("AbCdEfGh") }
        assertEquals("the mint's first eight characters select it", 1, byMint.size)
        assertEquals("a message with no time falls back on its place on the page", now - 3 * 5 * 60_000L, byMint[0].ts)
        val other = TelegramScraper.eventsFor9301(page, "NOSUCHSYMBOL", "QQQQQQQQ111", now)
        assertTrue("another coin gets neither", other.none { it.text.contains("WIF") || it.text.contains("AbCdEfGh") })
    }

    @Test fun aPageIsReusedForThirtySecondsOnly() {
        assertTrue(TelegramScraper.pageFresh9301(1_000L, 1_000L))
        assertTrue(TelegramScraper.pageFresh9301(1_000L, 1_000L + TelegramScraper.PAGE_TTL_MS_9301))
        assertFalse(TelegramScraper.pageFresh9301(1_000L, 1_001L + TelegramScraper.PAGE_TTL_MS_9301))
        assertFalse("a page stamped in the future is not trusted", TelegramScraper.pageFresh9301(2_000L, 1_000L))
        assertEquals(30_000L, TelegramScraper.PAGE_TTL_MS_9301)
    }

    @Test fun thePauseFollowsARealFetchAndThePatternsCompileOnce() {
        val s = File("src/main/kotlin/com/lifecyclebot/network/TelegramScraper.kt").readText()
        assertEquals("both loops pause only after the network was asked", 2, Regex("if \\(fetched\\) Thread\\.sleep\\(250\\)").findAll(s).count())
        assertFalse("no unconditional pause is left", Regex("\\n\\s+Thread\\.sleep\\(250\\)").containsMatchIn(s))
        val body = s.substringAfter("internal fun parsePage9301(").substringBefore("internal fun pageFresh9301(")
        assertFalse("no pattern is compiled per page or per message", body.contains("Regex("))
        assertTrue(s.contains("AllocMeter9261.meter9263(\"TELEGRAM_PARSE\")"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/DiagnosisBrief8438.kt").readText().contains("TelegramScraper.statusLine9301()"))
    }

    @Test fun theTapeThreadsAllocationIsMeteredAsAJob() {
        val tape = File("src/main/kotlin/com/lifecyclebot/network/HeliusCurveTape8354.kt").readText()
        val begin = tape.indexOf("val a9301 = try { com.lifecyclebot.engine.AllocMeter9261.begin9263() }")
        val parse = tape.indexOf("try { tape9728(q.tx, nowMs) }", begin)   // V5.0.9728 — the frame is parsed where it arrives; its fan-out is here
        val end = tape.indexOf("AllocMeter9261.end9263(\"CURVE_TAPE_FRAME_9301\", a9301)", parse)
        assertTrue("the meter opens before the transaction is taped and closes after its fan-out", begin in 0 until parse && parse < end)
        assertTrue("on the tape thread's own timing line", end < tape.indexOf("noteFrameWork9208(System.nanoTime() - t0)", end))
    }
}
