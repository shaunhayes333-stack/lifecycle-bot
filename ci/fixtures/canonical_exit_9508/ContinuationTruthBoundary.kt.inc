import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.*
import java.math.BigInteger

object NativeEntryProjection9320 { fun refreshVerified(ts: TokenState, attemptId: String) { ContinuationProbe.note("native-current") } }
object CanonicalMintOccupancyRegistry6464 {
    fun markOpen(mode: String, mint: String, symbol: String, source: String) { ContinuationProbe.note("occupancy-current") }
}
object PositionGenerationBridge6405 { fun set(mint: String, generation: Long) { ContinuationProbe.note("generation-current") } }
object DecimalIntegrityAuthority6405 {
    fun recordEntryRaw(mint: String, positionGeneration: Long, entryRaw: BigInteger) { ContinuationProbe.note("raw-ledger:$positionGeneration:$entryRaw") }
}
object CanonicalEventStream6405 {
    enum class Type { BUY_VERIFIED }
    fun append(wallet: String, mint: String, positionGeneration: Long, type: Type, rawQty: BigInteger,
        lamports: BigInteger, source: String, note: String) { ContinuationProbe.note("event:$positionGeneration:$lamports") }
}
object PortfolioStore6405 {
    data class PositionRow(val wallet: String, val mint: String, val positionGeneration: Long, val entryRaw: BigInteger,
        val soldRaw: BigInteger, val entryLamports: BigInteger, val isPaper: Boolean, val terminal: String?, val terminalAtMs: Long?)
    fun appendEvent(wallet: String, mint: String, positionGeneration: Long, kind: String, rawQty: BigInteger,
        lamports: BigInteger, source: String, note: String) { ContinuationProbe.note("portfolio-event:$positionGeneration:$lamports") }
    fun upsertPosition(row: PositionRow) { ContinuationProbe.note("portfolio-current") }
}
object CheckpointRecoveryAuthority6405 {
    data class OpenPosition(val wallet: String, val mint: String, val positionGeneration: Long, val entryRaw: BigInteger,
        val soldRaw: BigInteger, val entryLamports: BigInteger, val isPaper: Boolean)
    fun upsert(row: OpenPosition) { ContinuationProbe.note("checkpoint-current") }
}data class RawTokenAmount(val value: BigInteger)
sealed class MintDecimals { data class Known(val count: Int, val source: String, val proofSignature: String): MintDecimals() }
data class Lamports(val value: BigInteger) { companion object { val ZERO = Lamports(BigInteger.ZERO) } }
data class SolAmount(val value: Double) { fun toLamports() = Lamports(BigInteger.valueOf((value * 1e9).toLong())) }
data class SolPerToken(val value: Double)
data class UsdPerToken(val value: Double)
data class FillLot6386(val walletAddress: String, val mintAddress: String, val confirmedBuySignature: String,
    val entryRawQuantity: RawTokenAmount, val decimals: MintDecimals.Known, val netLamportsSpent: Lamports,
    val entrySolPerToken: SolPerToken, val entryUsdPerToken: UsdPerToken, val feeLamports: Lamports,
    val lane: String, val timestamp: Long)
object FillLotLedger6386 { fun openLot(lot: FillLot6386) { ContinuationProbe.note("immutable6386:${lot.confirmedBuySignature}") } }
object LiveDiscipline8985 {
    fun onLiveBuy8985(mint: String, lane: String, receiptDoor: String?, nowMs: Long, positionId: String, marketKind: String) {
        ContinuationProbe.note("receipt:$positionId")
    }
}
