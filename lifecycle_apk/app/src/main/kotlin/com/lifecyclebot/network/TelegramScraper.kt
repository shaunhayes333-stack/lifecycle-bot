package com.lifecyclebot.network

import com.lifecyclebot.data.MentionEvent
import com.lifecyclebot.engine.SentimentAnalyzer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Telegram sentiment scraper — two modes:
 *
 * MODE 1: Public channel web preview (no account/API needed)
 *   Telegram exposes public channels at t.me/s/{channel}
 *   This returns HTML we can parse for message text.
 *   Works for any public channel.
 *
 * MODE 2: Telegram Bot API (free, requires bot token)
 *   Create a bot via @BotFather in 2 minutes, get a token.
 *   Add the bot to any channel as a member.
 *   Bot can then read messages from those channels.
 *   Much more reliable than scraping.
 *
 * Built-in Solana/Pump.fun public channels we always monitor:
 *   - @pumpfun_solana (community)
 *   - @solanaalpha
 *   - @solana_gems_official
 *   - @dexscreener_trending
 *
 * User can add their own channels in settings.
 */
class TelegramScraper(private val botToken: String = "") {

    private val http = SharedHttpClient.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    // Default public Solana channels to always monitor
    private val defaultChannels = DEFAULT_CHANNELS_7830

    companion object {
        /**
         * V5.0.7830 — shared with engine.market.TelegramCallSweeper7830, which
         * seeds its channel registry from these (then grows by discovery).
         */
        val DEFAULT_CHANNELS_7830: List<String> = listOf(
            "pumpfunsol",
            "solanaalpha",
            "solana_defi_news",
            "newsolanatoken",
            "solananewlistings",
        )

        // ── V5.0.9301 §ONE_PAGE_MANY_COINS ────────────────────────────────────────────────────────────────────────
        // 6 Dec 17:53 report (5.0.9296, LIVE): TELEGRAM_PARSE 209 MB in four metered minutes, 344 parses (607 KB each),
        // while the app allocated 2.7 GB a minute and threads stood blocked on garbage collection 57 % of the time
        // (prints 30 s+ late). Every coin's sentiment read fetched and parsed the SAME five channel pages again (and
        // slept 250 ms after each): the page does not depend on the coin, only the selection from it does. A channel's
        // page is now fetched and parsed once per [PAGE_TTL_MS_9301] and each coin selects its mentions from that parse.
        // The selection, the sentiment score, the timestamps and the rug stop are the same; the patterns compile once.
        internal const val PAGE_TTL_MS_9301 = 30_000L
        private const val MAX_PAGES_9301 = 64
        private val MSG_RE_9301 = Regex(
            """<div class="tgme_widget_message_text[^"]*"[^>]*>(.*?)</div>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val TIME_RE_9301 = com.lifecyclebot.engine.Rx9764.of("datetime=\"([^\"]+)\"")
        private val BR_RE_9301 = com.lifecyclebot.engine.Rx9764.of("<br\\s*/?>")
        private val TAG_RE_9301 = com.lifecyclebot.engine.Rx9764.of("<[^>]+>")
        private val WS_RE_9301 = com.lifecyclebot.engine.Rx9764.of("\\s+")

        /** One message of a channel page: [idx] is its place on the page (the timestamp fallback counts from it). */
        internal class Msg9301(val idx: Int, val text: String, val lower: String, val tsMs: Long?, val scored: SentimentAnalyzer.TextScore)
        internal class Page9301(val atMs: Long, val msgs: List<Msg9301>)

        private val pages9301 = java.util.concurrent.ConcurrentHashMap<String, Page9301>()
        private val locks9301 = java.util.concurrent.ConcurrentHashMap<String, Any>()
        private val fetched9301 = java.util.concurrent.atomic.AtomicLong(0L)
        private val reused9301 = java.util.concurrent.atomic.AtomicLong(0L)

        /** Pure: a channel page parsed once, for every coin (nothing here depends on the coin). */
        internal fun parsePage9301(html: String, nowMs: Long): Page9301 {
            val times = TIME_RE_9301.findAll(html).map { it.groupValues[1] }.toList()
            val out = ArrayList<Msg9301>()
            var idx = 0
            for (match in MSG_RE_9301.findAll(html)) {
                val i = idx++
                val raw = match.groupValues[1].replace(BR_RE_9301, "\n").replace(TAG_RE_9301, " ").replace(WS_RE_9301, " ").trim()
                if (raw.length < 5) continue
                val ts = if (i < times.size) try { java.time.Instant.parse(times[i]).toEpochMilli() } catch (_: Exception) { null } else null
                out += Msg9301(i, raw, raw.lowercase(), ts, SentimentAnalyzer.scoreText(raw))
            }
            return Page9301(nowMs, out)
        }

        /** Pure: the mentions of one coin on [page]: its symbol or mint prefix, or a pump-channel message; stops at a rug signal. */
        internal fun eventsFor9301(page: Page9301, symbol: String, mintAddress: String, nowMs: Long): List<MentionEvent> {
            val events = mutableListOf<MentionEvent>()
            val symLower = symbol.lowercase()
            val mintPfx = mintAddress.take(8).lowercase()
            for (m in page.msgs) {
                if (!(m.lower.contains(symLower) || m.lower.contains(mintPfx)) && !m.scored.isPumpChannel) continue
                events.add(MentionEvent(source = "telegram", ts = m.tsMs ?: (nowMs - (m.idx * 5 * 60_000L)),
                    sentiment = m.scored.score, text = m.text.take(500)))
                if (m.scored.hardBlock) return events  // stop on rug signal
            }
            return events
        }

        /** Pure: is a page parsed at [atMs] still the one to read at [nowMs]? */
        internal fun pageFresh9301(atMs: Long, nowMs: Long): Boolean = nowMs - atMs in 0L..PAGE_TTL_MS_9301

        fun statusLine9301(): String = "telegramPages9301[fetched=${fetched9301.get()} reused=${reused9301.get()} held=${pages9301.size} " +
            "rule=a channel page is fetched and parsed once per ${PAGE_TTL_MS_9301 / 1000} s; every coin selects its mentions from that parse]"

        internal fun resetForTest9301() { pages9301.clear(); locks9301.clear(); fetched9301.set(0L); reused9301.set(0L) }
    }

    /** The channel's page (fresh within [PAGE_TTL_MS_9301], else fetched now) and whether this call went to the network. */
    private fun page9301(handle: String): Pair<Page9301?, Boolean> {
        val key = handle.trimStart('@').lowercase()
        pages9301[key]?.takeIf { pageFresh9301(it.atMs, System.currentTimeMillis()) }?.let { reused9301.incrementAndGet(); return it to false }
        synchronized(locks9301.computeIfAbsent(key) { Any() }) {
            pages9301[key]?.takeIf { pageFresh9301(it.atMs, System.currentTimeMillis()) }?.let { reused9301.incrementAndGet(); return it to false }
            val html = get("https://t.me/s/${handle.trimStart('@')}") ?: return null to true
            val now = System.currentTimeMillis()
            val page = com.lifecyclebot.engine.AllocMeter9261.meter9263("TELEGRAM_PARSE") { parsePage9301(html, now) }   // V5.0.9263
            if (pages9301.size >= MAX_PAGES_9301) pages9301.entries.removeIf { !pageFresh9301(it.value.atMs, now) }
            if (pages9301.size < MAX_PAGES_9301) pages9301[key] = page
            fetched9301.incrementAndGet()
            return page to true
        }
    }

    private fun scrape9301(channelHandle: String, symbol: String, mintAddress: String): Pair<List<MentionEvent>, Boolean> {
        val (page, fetched) = page9301(channelHandle)
        if (page == null) return emptyList<MentionEvent>() to fetched
        return eventsFor9301(page, symbol, mintAddress, System.currentTimeMillis()) to fetched
    }

    // ── public web scraping (no auth) ─────────────────────────────────

    /**
     * Scrape public channel for mentions of this symbol.
     * Telegram's web preview at t.me/s/{channel} returns the last ~20 messages.
     */
    fun scrapePublicChannel(channelHandle: String, symbol: String, mintAddress: String): List<MentionEvent> =
        scrape9301(channelHandle, symbol, mintAddress).first

    /**
     * Scrape all default Solana channels for this token.
     */
    fun scrapeDefaultChannels(symbol: String, mintAddress: String): List<MentionEvent> {
        val events = mutableListOf<MentionEvent>()
        for (channel in defaultChannels) {
            try {
                val (channelEvents, fetched) = scrape9301(channel, symbol, mintAddress)
                events.addAll(channelEvents)
                if (fetched) Thread.sleep(250)   // V5.0.9301 — the pause paces t.me; a page read from memory asked nothing
            } catch (_: Exception) { continue }
        }
        return events
    }

    /**
     * Scrape user-configured channels.
     */
    fun scrapeUserChannels(channels: List<String>, symbol: String, mintAddress: String): List<MentionEvent> {
        val events = mutableListOf<MentionEvent>()
        for (channel in channels.take(10)) {
            try {
                val (channelEvents, fetched) = scrape9301(channel, symbol, mintAddress)
                events.addAll(channelEvents)
                if (fetched) Thread.sleep(250)
            } catch (_: Exception) { continue }
        }
        return events
    }

    // ── Bot API mode (requires token) ─────────────────────────────────

    /**
     * Read recent messages from a channel via Bot API.
     * Bot must be a member of the channel.
     * channelId format: "@channelname" or numeric "-100xxxxxxx"
     */
    fun readViaBot(channelId: String, symbol: String, mintAddress: String,
                   limit: Int = 20): List<MentionEvent> {
        if (botToken.isBlank()) return emptyList()

        val url  = "https://api.telegram.org/bot$botToken/getUpdates?limit=$limit&timeout=0"
        val body = get(url) ?: return emptyList()

        return parseBotUpdates(body, symbol, mintAddress)
    }

    private fun parseBotUpdates(body: String, symbol: String, mintAddress: String): List<MentionEvent> {
        val events   = mutableListOf<MentionEvent>()
        val symLower = symbol.lowercase()
        val mintPfx  = mintAddress.take(8).lowercase()
        try {
            val json    = JSONObject(body)
            val results = json.optJSONArray("result") ?: return emptyList()
            for (i in 0 until results.length()) {
                val update  = results.getJSONObject(i)
                val msg     = update.optJSONObject("message")
                    ?: update.optJSONObject("channel_post") ?: continue
                val text    = msg.optString("text", "")
                    .ifBlank { msg.optString("caption", "") }
                if (text.isBlank()) continue
                val textLower = text.lowercase()
                if (!textLower.contains(symLower) && !textLower.contains(mintPfx)) continue
                val ts     = msg.optLong("date", 0L) * 1000L
                val scored = SentimentAnalyzer.scoreText(text)
                events.add(MentionEvent("telegram", ts, scored.score, text.take(500)))
                if (scored.hardBlock) return events
            }
        } catch (_: Exception) {}
        return events
    }

    // ── Wallet concentration check via Solana RPC ─────────────────────
    // V5.0.8419 — removed: checkWalletConcentration divided the top ten of getTokenLargestAccounts by the total of the
    // 20 rows returned (pool / curve accounts included) and returned 50.0 when the RPC failed. SentimentEngine reads the
    // verified figure (OnChainHolderConcentration7379 via HolderShare8419) instead.

    // ── HTTP helpers ──────────────────────────────────────────────────

    private fun get(url: String): String? = try {
        val req  = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (compatible; AATE/1.0)")
            .build()
        val resp = com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = "telegram")
        if (resp.isSuccessful) resp.body?.string() else null
    } catch (_: Exception) { null }

}
