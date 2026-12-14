import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical

// Boundary-only adapters. Production snapshot bodies, Position, projector, profile
// shapes, protected-scope predicates and witness guard are extracted without edits.
object RuntimeModeAuthority { var paper = false; fun isPaper() = paper }
object BotRuntimeController { fun currentGeneration() = 1L }
data class Buy(val entryPriceSnapshot: Double = 0.0, val price: Double = 0.0)
object TradeHistoryStore {
    var buys = emptyMap<String, Buy>()
    var reads = 0
    fun getLatestBuyByMintSnapshot(): Map<String, Buy> { reads++; return buys }
}
data class TokenMap(val priceUsd: Double? = null, val liquidityUsd: Double? = null,
    val sourceScanner: String = "", val updatedAtMs: Long = 0L, val poolAddress: String = "",
    val pairAddress: String = "", val dexId: String = "")
object TokenMapAuthority {
    var cached: TokenMap? = null
    fun cachedForExit6513(mint: String): TokenMap? = cached
}
object PipelineHealthCollector {
    val labels = ArrayList<String>()
    fun labelInc(label: String) { labels.add(label) }
    var committedHook: ((String) -> Unit)? = null
    fun onCanonicalBuyCommitted7863(positionId: String, paper: Boolean) { committedHook?.invoke(positionId) }
}
object ForensicLogger { fun lifecycle(kind: String, details: String) {} }
object MarkRefreshDedupTtl6594 { const val TTL_SUCCESS_MS = 30_000L; const val TTL_FAILURE_MS = 1_000L }
class Context { operator fun plus(name: CoroutineName) = this }
class CoroutineName(val name: String)
object Dispatchers { val IO = Context() }
class Scope { fun launch(context: Context, body: () -> Unit) { body() } }
class Status { val tokens = java.util.concurrent.ConcurrentHashMap<String, TokenState>() }
open class SnapshotBoundary {
    val status = Status()
    val scope = Scope()
    val exitMarkRefreshPending6513 = HashSet<String>()
    val exitMarkRefreshLastAttemptMs6594 = HashMap<String, Long>()
    val exitMarkRefreshLastSuccessMs6594 = HashMap<String, Long>()
    val providerTargets = ArrayList<TokenState>()
    var providerPrice = 0.0
    // The standalone witness supplies only Solana fixtures. Provider calls are inert.
    fun solanaExitScope7819(rows: List<Canonical.Position>) = rows
    fun refreshExitMarkFromVenue7948(mint: String, token: TokenState): Boolean {
        providerTargets.add(token)
        if (providerPrice <= 0.0) return false
        token.lastPrice = providerPrice
        token.lastPriceUpdate = System.currentTimeMillis()
        return true
    }
    fun tryFallbackPriceData(mint: String, token: TokenState, secondaryStaleAfterMs7225: Long) = false
}
