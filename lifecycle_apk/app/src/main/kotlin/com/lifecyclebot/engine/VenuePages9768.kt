package com.lifecyclebot.engine

/**
 * V5.0.9768 §THE_REST_OF_SOLANA — owner, 27 Dec: "its still ignoring pretty much the entire sol network. theres lots of tokens
 * on sol we never look at". The free pool index was read at page 1 of its new, trending and Meteora lists and nothing else, so
 * LaunchLab, Bonk, Stonkfun, Bags, Moonshot, Orca, Raydium's own venues and every later page never reached intake. One of these
 * pages is read on every deep scan, in turn. A venue that answers with no pools (Heaven did on 27 Dec) rests, then is asked
 * again. Finding only: every coin meets the same filter, floor, safety and lane checks as before.
 */
internal object VenuePages9768 {
    const val EMPTY_REST_MS_9768 = 60L * 60_000L

    val PAGES_9768: List<String> = listOf(
        "dexes/raydium-launchlab/pools?page=1", "dexes/letsbonk-fun/pools?page=1", "new_pools?page=2",
        "dexes/meteora-damm-v2/pools?page=1", "dexes/stonkfun/pools?page=1", "trending_pools?page=2",
        "dexes/raydium/pools?page=1", "dexes/pumpswap/pools?page=1", "dexes/meteora-dbc/pools?page=1",
        "dexes/raydium-clmm/pools?page=1", "new_pools?page=3", "dexes/orca/pools?page=1",
        "dexes/bags-fm/pools?page=1", "dexes/pumpswap/pools?page=2", "trending_pools?page=3",
        "dexes/raydium/pools?page=2", "dexes/moonshot/pools?page=1", "dexes/heaven/pools?page=1",
        "dexes/moonit/pools?page=1", "dexes/raydium-clmm/pools?page=2", "dexes/boop-fun/pools?page=1",
        "dexes/orca/pools?page=2", "dexes/memefun/pools?page=1", "dexes/daos-fun/pools?page=1",
        "dexes/raydium/pools?page=3", "dexes/token-mill/pools?page=1", "dexes/virtuals-solana/pools?page=1")

    private var cursor = 0
    private val restUntil = HashMap<String, Long>()

    /** The next page whose venue is not resting; null when all are. */
    @Synchronized fun next9768(nowMs: Long): String? {
        repeat(PAGES_9768.size) {
            val p = PAGES_9768[cursor]
            cursor = (cursor + 1) % PAGES_9768.size
            if (nowMs >= (restUntil[p] ?: 0L)) return p
        }
        return null
    }

    /** [pools] listed by [page]; null = the read failed, which says nothing about the venue. */
    @Synchronized fun answered9768(page: String, pools: Int?, nowMs: Long) {
        if (pools == null) return
        if (pools == 0) restUntil[page] = nowMs + EMPTY_REST_MS_9768 else restUntil.remove(page)
    }

    @Synchronized internal fun resetForTest9768() { cursor = 0; restUntil.clear() }
}
