import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import java.math.BigInteger

// Only external sinks are replaced. The three Executor bodies are copied unchanged by the runner.
data class ContinuationMeta(val pressScore: Double = 72.0, val volScore: Double = 66.0,
    val posInRange: Double = 30.0, val rsi: Double = 55.0, val avgAtr: Double = 3.0,
    val emafanAlignment: String = "aligned")
data class ContinuationSafety(val topHolderPct: Double = 4.0)
object BotService { val status = Status() }
object ContinuationProbe {
    val calls = ArrayList<String>()
    val trades = ArrayList<Trade>()
    val journalPositions = ArrayList<Position>()
    val exactLots = ArrayList<String>()
    var hook: ((String) -> Unit)? = null
    var monitored: TokenState? = null
    fun note(name: String) {
        check(monitored == null || !Thread.holdsLock(monitored)) { "I/O sink under token monitor: $name" }
        calls.add(name); hook?.invoke(name)
    }
    fun reset() { calls.clear(); trades.clear(); journalPositions.clear(); exactLots.clear(); hook = null; monitored = null }
}
class ContinuationWallet(val publicKeyB58: String = "fixture-wallet")
data class ContinuationIntent(val attemptId: String = "attempt-A", val candidateVersion: Long = 11L,
    val canonicalLane: String = "EXPRESS", val admissionProof: String = "proof-A")
class ContinuationTradeId(val mint: String, val symbol: String) {
    fun executed(price: Double, cost: Double, isPaper: Boolean, signature: String) { ContinuationProbe.note("attempt-executed") }
    fun monitoring() { ContinuationProbe.note("attempt-monitoring") }
}
data class ContinuationMarket(val marketCapUsd: Double = 10_000.0, val priceUsd: Double = .001)
data class ContinuationMode(val name: String = "EXPRESS", val emoji: String = "entry-style")
class ContinuationSounds { fun playBuySound() {} }
data class ContinuationProof(val amountRaw: BigInteger, val decimals: Int = 6,
    val source: ContinuationProofSource = ContinuationProofSource.TX_META_OWNER_DELTA)
enum class ContinuationProofSource { TX_META_OWNER_DELTA }
data class ContinuationEvidence(val receipt8506: com.lifecyclebot.engine.truth.EntryReceipt8500.Receipt8500 =
    com.lifecyclebot.engine.truth.EntryReceipt8500.Receipt8500("EXPRESS", "exact-door", "setup", "stage", 10.0, .8, 2.0, 1.0, 2000L))
data class SolAmount(val value: Double) { companion object { fun of(value: Double) = SolAmount(value) } }
data class TokenQuantity(val value: Double) { companion object { fun of(value: Double) = TokenQuantity(value) } }
data class PriceSolPerToken(val value: Double) { companion object { fun of(value: Double) = PriceSolPerToken(value) } }
data class PriceUsdPerToken(val value: Double) { companion object { fun of(value: Double) = PriceUsdPerToken(value) } }
object LaneAlias { fun normalize(lane: String) = lane }
object FillLotLedger6344 {
    fun appendBuy(walletAddress: String, mintAddress: String, buyTxSig: String, entryCostSol: SolAmount,
        entryQty: TokenQuantity, entryPriceSolPerToken: PriceSolPerToken, entryPriceUsdPerToken: PriceUsdPerToken,
        decimals: Int, laneCanonical: String, entryTsMs: Long) {
        ContinuationProbe.exactLots.add("$buyTxSig|${entryCostSol.value}|${entryQty.value}|${entryPriceUsdPerToken.value}|$entryTsMs")
        ContinuationProbe.note("fill-ledger")
    }
}
object PerformanceFees8391 { fun bind(id: String, wallet: String, mode: String, mint: String, at: Long) { ContinuationProbe.note("fee-binding:$id:$at") } }
object BuyAppFee8418 {
    fun bookedFeeSol8418(cost: Double) = cost * .005
    fun chargeLiveBuy8418(wallet: ContinuationWallet, cost: Double, id: String, sig: String, mint: String,
        reason: String, log: (String, String) -> Unit) { ContinuationProbe.note("fee:$id:$sig:$cost") }
}
object TradeLifecycle { fun executed(mint: String, price: Double, cost: Double) { ContinuationProbe.note("lifecycle-executed") }; fun monitoring(mint: String, gain: Double) {} }
object EdgeLearning {
    fun recordEntry(mint: String, symbol: String, buyPct: Double, volumeScore: Double, phase: String,
        edgeQuality: String, wasVetoed: Boolean, vetoReason: String?, entryPrice: Double, isPaperMode: Boolean) { ContinuationProbe.note("edge-entry") }
}
object EntryIntelligence {
    data class EntryConditions(val buyPressure: Double, val volumeScore: Double, val priceVsEma: Double,
        val rsi: Double, val momentum: Double, val hourOfDay: Int, val volatility: Double, val liquidityUsd: Double,
        val topHolderPct: Double, val isNearSupport: Boolean, val isNearResistance: Boolean, val candlePattern: String)
    fun recordEntry(mint: String, conditions: EntryConditions) { ContinuationProbe.note("entry-learning") }
}
object LiquidityDepthAI { fun recordEntryLiquidity(mint: String, liquidity: Double) { ContinuationProbe.note("liquidity-entry") } }
object NotificationHistory { object NotifEntry { enum class NotifType { INFO } } }
object TradeAlerts { fun onBuy(cfg: Unit, symbol: String, cost: Double, score: Double, walletSol: Double, lane: String, isPaper: Boolean) {} }
object GlobalScope { fun launch(context: Unit, body: () -> Unit) { body() } }
object AppDispatchers { val sideEffect = Unit }
object GeminiCopilot {
    data class Reason(val humanSummary: String)
    fun explainTrade(ts: TokenState, action: String, entryScore: Double, exitScore: Double, aiLayers: Map<String, String>): Reason? = null
}
object ErrorLogger {
    fun error(tag: String, message: String, error: Throwable = IllegalStateException(message)) { ContinuationProbe.note("error") }
    fun warn(tag: String, message: String) {}
}
object PositionPersistence { fun savePosition(ts: TokenState) { ContinuationProbe.note("persist-current") } }
object WalletTokenMemory { fun recordBuy(ts: TokenState) { ContinuationProbe.note("wallet-current") } }
object HostWalletTokenTracker {
    var opened = true
    fun getOpenCount() = if (opened) 1 else 0
    fun recordBuyConfirmedWithProof(ts: TokenState, proof: ContinuationProof, sig: String) { ContinuationProbe.note("tracker-current") }
    fun recordBuyPending(mint: String, symbol: String, sig: String) { ContinuationProbe.note("tracker-pending") }
    fun hasOpenPosition(mint: String) = opened
}
object CanonicalPositionRegistry {
    enum class QuantityAuthority { WALLET_TX_DELTA }
    fun upsertQuantity(mint: String, rawAmount: BigInteger, decimals: Int, newAuthority: QuantityAuthority,
        signature: String, source: String) { ContinuationProbe.note("quantity-current") }
}
object ExitStyle9175 {
    fun bindLive9499(id: String, mint: String, lane: String, candidate: Long, proof: String) { ContinuationProbe.note("style-current") }
    fun lockAtBuy9175(mint: String, time: Long) { ContinuationProbe.note("style-lock-current") }
}
object AICrossTalk { fun bindLanded(id: String, mint: String, intent: ContinuationIntent) { ContinuationProbe.note("cross-talk-current") } }
object LiveTradeLogStore {
    enum class Phase { BUY_VERIFIED_LANDED }
    fun log(key: String, mint: String, symbol: String, side: String, phase: Phase, note: String,
        tokenAmount: Double, sig: String, traderTag: String) { ContinuationProbe.note("landed-log:$tokenAmount") }
}
fun Double.fmt(places: Int = 6): String = toString()
open class ContinuationBoundary(val ts: TokenState, val committedReceipt9508: VerifiedEntryHandoff9508.Receipt,
    val capturedEntry9508: VerifiedEntryHandoff9508.Captured?) {
    val wallet = ContinuationWallet()
    val verifyWallet = wallet
    val verifyMint = ts.mint
    val verifySymbol = ts.symbol
    val verifySig = "exact-signature-A"
    val sig = verifySig
    val verifyTradeKey = "trade-key-A"
    val tradeId = ContinuationTradeId(ts.mint, ts.symbol)
    val qtyUi = 1000.0
    val proof = ContinuationProof(BigInteger.valueOf(1_000_000_000L))
    val stage = "DIRECT_VERIFY"
    val actualCostSol6486 = .05
    val actualFeeSol6486 = .001
    val pidLive6486 get() = committedReceipt9508.positionId
    val canonicalOpen6486 = true
    val entryEvidence7863 = ContinuationEvidence()
    val sealedIntent7835 = ContinuationIntent()
    val liveBuyProofSideEffects6637 = HashSet<String>()
    val liveBuyJournaledSigs4576 = HashSet<String>()
    val walletDecimalsByMint6311 = HashMap<String, Int>()
    val lastLiveBuyStop8252 = HashMap<String, String>()
    var verifiedCurrentLot9508: () -> Boolean = { false }
    val score = 87.0
    val quality = "fixture-quality"
    val layerTag = "EXPRESS"
    val layerTagEmoji = "entry-style"
    val routedLaneTag = layerTag
    val currentMode = ContinuationMode()
    val entryMarketSnapshot = ContinuationMarket()
    val sounds: ContinuationSounds? = null
    val walletSol = 1.0
    val routerLabel = "fixture-router"
    val security: SecuritySink = object : SecuritySink {}
    interface SecuritySink { fun recordTrade(trade: Trade) { ContinuationProbe.note("security-journal") } }
    val onLog: (String, String) -> Unit = { _, _ -> }
    fun cfg() = Unit
    fun onNotify(title: String, details: String, type: NotificationHistory.NotifEntry.NotifType) {}
    fun onToast(message: String) {}
    fun liveStage(stage: String, note: String) {}
    fun buyPhase(stage: String) {}
    fun buyAttemptTrace4576(stage: String, note: String) {}
    fun recordTrade(token: TokenState, trade: Trade) {
        ContinuationProbe.trades.add(trade); ContinuationProbe.journalPositions.add(token.position)
        ContinuationProbe.note("journal")
    }
    // The frozen repair-draft promotion used this old signature. This is a sink, not a replacement body.
    fun commitVerifiedLiveBuySideEffects6637(qtyUi: Double, actualCostSol: Double, decimals: Int,
        actualRawQty: BigInteger, canonicalPositionId: String) { ContinuationProbe.note("draft-accounting") }
}
class ContentValues {
    val values = HashMap<String, Any>()
    fun put(key: String, value: Double) { values[key] = value }
    fun put(key: String, value: Int) { values[key] = value }
}
object TradeDbHelper { const val TABLE = "trades" }
object ContinuationJournal {
    val trades = ArrayList<Trade>()
    val queued = ArrayList<Runnable>()
    data class Update(val values: Map<String, Any>, val where: String, val arguments: List<String>)
    val updates = ArrayList<Update>()
    class Cache { fun invalidate() {} }
    class Database {
        fun update(table: String, values: ContentValues, where: String, arguments: Array<String>) {
            updates.add(Update(values.values.toMap(), where, arguments.toList()))
            ContinuationProbe.note("backfill-sql")
        }
    }
    fun reset() { trades.clear(); queued.clear(); updates.clear() }
    fun drain() { val work = queued.toList(); queued.clear(); work.forEach { it.run() } }
}
