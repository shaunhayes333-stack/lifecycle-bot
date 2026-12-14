import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.ForensicLogger

// Full mirror and recovery bodies execute unchanged. Canonical mutation results are controlled store boundaries.
object RecoveryProbe {
    val promoted = ArrayList<String>()
    val quarantines = ArrayList<String>()
    val opened = ArrayList<String>()
    var openResult = CanonicalPositionAuthority6441.MutateResult.APPLIED
    var quarantineResult = CanonicalPositionAuthority6441.MutateResult.APPLIED
    fun reset() { promoted.clear(); quarantines.clear(); opened.clear();
        openResult = CanonicalPositionAuthority6441.MutateResult.APPLIED
        quarantineResult = CanonicalPositionAuthority6441.MutateResult.APPLIED }
}
open class RecoveryBoundary {
    var currentPositionId = "reserved"
    val mirrorFailures = AtomicLong()
    val activePositionIdByModeMint = ConcurrentHashMap<String, String>()
    val runIdHash = "fixture-run"
    private var sequence = 0
    fun canonicalMint(mint: String) = mint
    fun modeKey(mint: String, paper: Boolean) = (if (paper) "PAPER|" else "LIVE|") + mint
    fun positionIdOf(mint: String, paperMode: Boolean) = currentPositionId
    fun buyIdempotencyKey(positionId: String) = positionId
    fun allocatePositionId(mint: String, paper: Boolean): String = "fresh-${++sequence}".also {
        activePositionIdByModeMint[modeKey(mint, paper)] = it
    }
}
fun LaneAttributionLedger6427.recordEntry(positionId: String, lane: String, strategy: String, profile: String) {}
object PositionStateLedger6427 { fun registerOpen(mint: String) {} }
