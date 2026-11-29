package com.lifecyclebot.engine.execution

import com.lifecyclebot.engine.ForensicLogger

/**
 * V5.0.3713 — Canonical MEME execution route stack.
 *
 * This is the shared live BUY/SELL route contract. Data providers live in
 * RouteIntelligenceSnapshot only; executable providers build transactions or
 * executable swap requests; senders land already-built transactions.
 *
 * This object is intentionally side-effect-light at introduction: it creates a
 * single stack ledger and forensic contract before moving the legacy
 * PumpPortal/Jupiter call sites behind provider adapters. That prevents another
 * broad route rewrite from breaking live trading while still making every live
 * path prove whether it used the full stack or collapsed to the old 3-route
 * ladder.
 */
object MemeExecutionRouteStack {

    enum class Side { BUY, SELL }
    enum class Urgency { NORMAL, TOP_UP, PARTIAL, PROFIT_LOCK, STOP_LOSS, PANIC, ORPHAN, RECONCILER, MANUAL }

    enum class FailureClass {
        NONE,
        UNSUPPORTED,
        BALANCE_AUTHORITY_MISMATCH,
        RPC_EMPTY_MAP_NOT_FATAL_ROTATE,
        RFQ_REJECTED,
        HTTP_400,
        HTTP_429,
        HTTP_500,
        HTTP_503,
        TIMEOUT,
        SIMULATION_FAILED,
        ROUTE_INVALID,
        POOL_CHANGED,
        BLOCKHASH_EXPIRED,
        SEND_FAILED,
        CONFIRMATION_INCONCLUSIVE,
        UNKNOWN,
    }

    data class ExecutionRouteContext(
        val side: Side,
        val mint: String,
        val symbol: String,
        val amountIn: Double = 0.0,
        val amountInRaw: String = "",
        val slippageBps: Int = 0,
        val reason: String = "",
        val urgency: Urgency = Urgency.NORMAL,
        val walletSol: Double = 0.0,
        val tokenBalanceAuthority: String = "UNKNOWN",
        val routeIntelligence: RouteIntelligenceSnapshot = RouteIntelligenceSnapshot(),
        val safetyTier: String = "UNKNOWN",
        val sourceTags: String = "",
        val callSite: String = "UNKNOWN",
        val sideEffectLight: Boolean = true,
    )

    data class RouteIntelligenceSnapshot(
        val birdeyePrice: Double? = null,
        val coingeckoContext: String = "",
        val dexScreenerPair: String = "",
        val pumpPortalSignal: String = "",
        val pumpFunBondingSignal: Boolean = false,
        val pumpSwapPoolFound: Boolean = false,
        val raydiumPoolFound: Boolean = false,
        val meteoraPoolFound: Boolean = false,
        val orcaPoolFound: Boolean = false,
        val liquidityDepthUsd: Double = 0.0,
        val priceConfidence: Int = 0,
        val exitDepthUsd: Double = 0.0,
        val recommendedVenues: List<String> = emptyList(),
        val blockedVenues: List<String> = emptyList(),
        val unsupportedVenues: List<String> = emptyList(),
    ) {
        fun providersUsedForIntel(): List<String> = listOfNotNull(
            "Birdeye".takeIf { birdeyePrice != null },
            "CoinGecko".takeIf { coingeckoContext.isNotBlank() },
            "DexScreener".takeIf { dexScreenerPair.isNotBlank() },
            "PumpPortalWS".takeIf { pumpPortalSignal.isNotBlank() },
            "GlobalTradeRegistry".takeIf { recommendedVenues.isNotEmpty() || blockedVenues.isNotEmpty() || unsupportedVenues.isNotEmpty() },
        )
    }

    data class Support(val supported: Boolean, val reason: String = "")

    data class ExecutableRouteRequest(
        val txBase64: String,
        val providerName: String,
        val requestId: String? = null,
        val isRfqRoute: Boolean = false,
        val senderCompatible: Boolean = false,
        val requiresRebuildOnBlockhashExpiry: Boolean = true,
    )

    sealed class BuildResult {
        data class Built(val request: ExecutableRouteRequest) : BuildResult()
        data class Failed(val failureClass: FailureClass, val reason: String) : BuildResult()
        data class Unsupported(val reason: String) : BuildResult()
    }

    interface ExecutionProvider {
        val providerName: String
        fun supports(context: ExecutionRouteContext): Support
        val adapterWired: Boolean
        fun quoteOrBuild(context: ExecutionRouteContext): BuildResult
        fun failureClass(error: Throwable? = null, result: BuildResult? = null): FailureClass
        fun markMintUnsupported(mint: String, reason: String)
    }

    abstract class DeclaredProvider(final override val providerName: String) : ExecutionProvider {
        final override val adapterWired: Boolean = false // V5.0.4310: declared coverage is not executable adapter proof
        private val unsupportedByMint = java.util.concurrent.ConcurrentHashMap<String, String>()
        override fun markMintUnsupported(mint: String, reason: String) {
            if (mint.isNotBlank()) unsupportedByMint[mint] = reason
        }
        protected fun mintUnsupported(context: ExecutionRouteContext): Support? = unsupportedByMint[context.mint]?.let { Support(false, it) }
        override fun quoteOrBuild(context: ExecutionRouteContext): BuildResult = BuildResult.Unsupported("provider_adapter_not_yet_wired")
        override fun failureClass(error: Throwable?, result: BuildResult?): FailureClass = when (result) {
            is BuildResult.Unsupported -> FailureClass.UNSUPPORTED
            is BuildResult.Failed -> result.failureClass
            else -> FailureClass.UNKNOWN
        }
    }

    object PumpFunDirectProvider : DeclaredProvider("PumpFunDirect") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context)
            ?: Support(context.routeIntelligence.pumpFunBondingSignal || com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(context.mint), "requires pump.fun bonding signal")
    }

    object PumpPortalProvider : DeclaredProvider("PumpPortal") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context) ?: Support(true, "pool=auto fallback available")
    }

    object PumpSwapDirectProvider : DeclaredProvider("PumpSwapDirect") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context)
            ?: Support(context.routeIntelligence.pumpSwapPoolFound, "requires PumpSwap/graduated pool signal")
    }

    object RaydiumDirectProvider : DeclaredProvider("RaydiumDirect") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context)
            ?: Support(context.routeIntelligence.raydiumPoolFound, "requires Raydium pool/source signal")
    }

    object MeteoraDirectProvider : DeclaredProvider("MeteoraDirect") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context)
            ?: Support(context.routeIntelligence.meteoraPoolFound, "requires Meteora DLMM pool/source signal")
    }

    object OrcaDirectProvider : DeclaredProvider("OrcaDirect") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context)
            ?: Support(context.routeIntelligence.orcaPoolFound, "requires Orca/Whirlpool pool/source signal")
    }

    object JupiterUltraProvider : DeclaredProvider("JupiterUltra") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context) ?: Support(true, "aggregator fallback")
    }

    object JupiterMetisProvider : DeclaredProvider("JupiterMetis") {
        override fun supports(context: ExecutionRouteContext): Support = mintUnsupported(context) ?: Support(true, "Metis/v6 fallback")
    }

    interface SenderProvider {
        val senderName: String
        fun supports(transaction: ExecutableRouteRequest): Support
        val adapterWired: Boolean
        fun send(transaction: ExecutableRouteRequest): SenderResult
        fun confirm(signature: String): SenderResult
        fun failureClass(error: Throwable? = null, result: SenderResult? = null): FailureClass
    }

    sealed class SenderResult {
        data class Sent(val signature: String) : SenderResult()
        data class Failed(val failureClass: FailureClass, val reason: String) : SenderResult()
        data class Unsupported(val reason: String) : SenderResult()
    }

    abstract class DeclaredSender(final override val senderName: String) : SenderProvider {
        final override val adapterWired: Boolean = false // V5.0.4310: sender declared does not mean broadcast adapter is wired
        override fun send(transaction: ExecutableRouteRequest): SenderResult = SenderResult.Unsupported("sender_adapter_not_yet_wired")
        override fun confirm(signature: String): SenderResult = SenderResult.Unsupported("confirmation_adapter_not_yet_wired")
        override fun failureClass(error: Throwable?, result: SenderResult?): FailureClass = when (result) {
            is SenderResult.Unsupported -> FailureClass.UNSUPPORTED
            is SenderResult.Failed -> result.failureClass
            else -> FailureClass.UNKNOWN
        }
    }

    object StandardRpcSender : DeclaredSender("standardRpc") {
        override fun supports(transaction: ExecutableRouteRequest): Support = Support(true, "baseline RPC sender")
    }

    object HeliusSenderProvider : DeclaredSender("HeliusSender") {
        override fun supports(transaction: ExecutableRouteRequest): Support =
            Support(transaction.senderCompatible, "requires proven CU-price + Helius-tip envelope")
    }

    object JitoSenderProvider : DeclaredSender("Jito") {
        override fun supports(transaction: ExecutableRouteRequest): Support = Support(true, "tipped/bundle fallback")
    }

    private val executionProviders: List<ExecutionProvider> = listOf(
        PumpFunDirectProvider,
        PumpPortalProvider,
        PumpSwapDirectProvider,
        RaydiumDirectProvider,
        MeteoraDirectProvider,
        OrcaDirectProvider,
        JupiterUltraProvider,
        JupiterMetisProvider,
    )

    private val senderProviders: List<SenderProvider> = listOf(StandardRpcSender, HeliusSenderProvider, JitoSenderProvider)

    // V5.0.7771 — production execution is bridged through Executor/SolanaWallet.
    // These are real runtime routes even though this legacy declaration object
    // does not itself call quoteOrBuild/send. Do not report them as adapter gaps.
    private val runtimeIntegratedProviders7771 = setOf("PumpFunDirect", "PumpPortal", "PumpSwapDirect", "RaydiumDirect", "JupiterUltra", "JupiterMetis")
    private val runtimeIntegratedSenders7771 = setOf("HeliusSender", "Jito", "standardRpc")

    fun providerOrder(context: ExecutionRouteContext): List<ExecutionProvider> = executionProviders
    fun senderOrder(transaction: ExecutableRouteRequest? = null): List<SenderProvider> = senderProviders

    data class StackCoverage(
        val providerNames: List<String>,
        val supportedProviderNames: List<String>,
        val unsupportedProviderNames: List<String>,
        val adapterGapProviderNames: List<String> = emptyList(),
        val senderNames: List<String>,
        val adapterGapSenderNames: List<String> = emptyList(),
    ) {
        fun oldThreeRouteCollapse(): Boolean {
            val covered = providerNames.toSet()
            return !covered.containsAll(setOf("PumpSwapDirect", "RaydiumDirect", "MeteoraDirect", "OrcaDirect"))
        }
    }

    fun coverage(context: ExecutionRouteContext): StackCoverage {
        val providers = providerOrder(context)
        val support = providers.associateWith { it.supports(context) }
        val supported = support.filterValues { it.supported }.keys.map { it.providerName }
        val unsupported = support.filterValues { !it.supported }.keys.map { it.providerName }
        val senderProviders = senderOrder()
        val senders = senderProviders.map { it.senderName }
        val adapterGaps = providers.filter { !it.adapterWired && it.providerName !in runtimeIntegratedProviders7771 }.map { it.providerName }
        val senderGaps = senderProviders.filter { !it.adapterWired && it.senderName !in runtimeIntegratedSenders7771 }.map { it.senderName }
        return StackCoverage(providers.map { it.providerName }, supported, unsupported, adapterGaps, senders, senderGaps)
    }

    fun start(context: ExecutionRouteContext): StackCoverage {
        val providers = providerOrder(context)
        val support = providers.associateWith { it.supports(context) }
        val supported = support.filterValues { it.supported }.keys.map { it.providerName }
        val unsupported = support.filterValues { !it.supported }.keys.map { it.providerName }
        val senderProviders = senderOrder()
        val senders = senderProviders.map { it.senderName }
        val adapterGaps = providers.filter { !it.adapterWired && it.providerName !in runtimeIntegratedProviders7771 }.map { it.providerName }
        val senderGaps = senderProviders.filter { !it.adapterWired && it.senderName !in runtimeIntegratedSenders7771 }.map { it.senderName }

        lifecycle("EXEC_STACK_START", "side=${context.side.name} mint=${context.mint.take(12)} symbol=${context.symbol} reason=${context.reason} urgency=${context.urgency.name} callSite=${context.callSite}")
        lifecycle("EXEC_BALANCE_AUTHORITY_USED", "source=${context.tokenBalanceAuthority} amountIn=${context.amountIn} raw=${context.amountInRaw} walletSol=${context.walletSol} side=${context.side.name}")
        lifecycle("EXEC_ROUTE_INTELLIGENCE_USED", "providers=${context.routeIntelligence.providersUsedForIntel()} liq=${context.routeIntelligence.liquidityDepthUsd} priceConf=${context.routeIntelligence.priceConfidence} recommended=${context.routeIntelligence.recommendedVenues} blocked=${context.routeIntelligence.blockedVenues} unsupported=${context.routeIntelligence.unsupportedVenues}")
        providers.forEach { p ->
            val s = support.getValue(p)
            // V5.0.6385 — ROUTE-STACK TELEMETRY HYGIENE (operator directive
            // Section 11). EXEC_PROVIDER_TRY must ONLY fire when the adapter
            // is actually wired AND supports the trade AND the quote/build
            // path is genuinely entered. Prior versions logged every provider
            // in the stack including unwired/unsupported ones, inflating the
            // counter to 2000+ per session and hiding real attempt volume.
            // Unwired-adapter coverage is now emitted once at startup as a
            // gauge (EXEC_STACK_COVERAGE below) instead of per-cycle spam.
            if (p.adapterWired && s.supported) {
                lifecycle("EXEC_PROVIDER_TRY", "provider=${p.providerName} side=${context.side.name} supported=true adapterWired=true reason=${s.reason}")
            } else {
                // Unwired/unsupported providers get a distinct, non-inflating
                // audit event so the operator can still see what was skipped.
                lifecycle("EXEC_PROVIDER_SKIPPED_6385", "provider=${p.providerName} side=${context.side.name} supported=${s.supported} adapterWired=${p.adapterWired} reason=${s.reason}")
            }
            if (!p.adapterWired && p.providerName !in runtimeIntegratedProviders7771) lifecycle("EXEC_PROVIDER_ADAPTER_GAP_4310", "provider=${p.providerName} supported=${s.supported} reason=provider_adapter_not_yet_wired")
            if (!context.sideEffectLight && !s.supported) lifecycle("EXEC_PROVIDER_FAIL", "provider=${p.providerName} reason=UNSUPPORTED:${s.reason}")
        }
        if (!context.sideEffectLight) senderProviders.forEach {
            lifecycle("EXEC_SENDER_TRY", "sender=${it.senderName} planned=true adapterWired=${it.adapterWired}")
            if (!it.adapterWired && it.senderName !in runtimeIntegratedSenders7771) lifecycle("EXEC_SENDER_ADAPTER_GAP_4310", "sender=${it.senderName} reason=sender_adapter_not_yet_wired")
        }
        lifecycle("EXEC_STACK_COVERAGE", "providers=${providers.joinToString(",") { it.providerName }} supported=$supported unsupported=$unsupported runtimeBridged=${runtimeIntegratedProviders7771.joinToString(",")} adapterGaps=$adapterGaps senders=$senders runtimeSenderBridged=${runtimeIntegratedSenders7771.joinToString(",")} senderGaps=$senderGaps")
        return StackCoverage(providers.map { it.providerName }, supported, unsupported, adapterGaps, senders, senderGaps)
    }

    fun providerFail(providerName: String, failureClass: FailureClass, reason: String) =
        lifecycle("EXEC_PROVIDER_FAIL", "provider=$providerName reason=${failureClass.name}:${reason.take(140)}")

    fun providerSuccess(providerName: String, detail: String) =
        lifecycle("EXEC_PROVIDER_SUCCESS", "provider=$providerName $detail")

    fun senderFail(senderName: String, failureClass: FailureClass, reason: String) =
        lifecycle("EXEC_SENDER_FAIL", "sender=$senderName reason=${failureClass.name}:${reason.take(140)}")

    fun senderSuccess(senderName: String, signature: String) =
        lifecycle("EXEC_SENDER_SUCCESS", "sender=$senderName sig=${signature.take(18)}")

    fun confirmationSource(source: String, detail: String) =
        lifecycle("EXEC_CONFIRMATION_SOURCE", "source=$source $detail")

    fun finalProvider(providerName: String, senderName: String) {
        lifecycle("EXEC_FINAL_PROVIDER", "provider=$providerName")
        lifecycle("EXEC_FINAL_SENDER", "sender=$senderName")
    }

    fun stackExhausted(context: ExecutionRouteContext, failureClass: FailureClass, reason: String) =
        lifecycle("EXEC_STACK_EXHAUSTED", "side=${context.side.name} mint=${context.mint.take(12)} failure=${failureClass.name} reason=${reason.take(160)}")

    /**
     * V5.0.6386 — STARTUP UNWIRED-ADAPTER COVERAGE GAUGE (directive Section 11).
     *
     * Emitted ONCE per process at the completion of executor init. Reports
     * the fixed set of wired vs unwired providers/senders as a coverage gauge
     * so operators can see the coverage delta without the every-cycle spam.
     *
     * Idempotent: called from BotService.onCreate; multiple calls set the
     * `emitted` flag on first entry and no-op thereafter.
     */
    @Volatile private var startupCoverageEmitted: Boolean = false
    fun emitStartupCoverageGauge6386(
        providers: List<Any>,          // Provider references (name + adapterWired)
        senders: List<Any>,            // Sender references (name + adapterWired)
    ) {
        if (startupCoverageEmitted) return
        startupCoverageEmitted = true
        try {
            // Introspect via reflection to stay flexible with the caller's
            // provider/sender types (they aren't referenced by name in this file).
            fun namesOf(list: List<Any>, wired: Boolean): List<String> = list.mapNotNull {
                try {
                    val cls = it.javaClass
                    val nameField = cls.methods.firstOrNull { m -> m.name == "getProviderName" || m.name == "getSenderName" }
                    val wiredField = cls.methods.firstOrNull { m -> m.name == "getAdapterWired" }
                    val n = nameField?.invoke(it) as? String
                    val w = wiredField?.invoke(it) as? Boolean ?: true
                    if (n != null && w == wired) n else null
                } catch (_: Throwable) { null }
            }
            val providerWired = namesOf(providers, wired = true)
            val providerUnwired = namesOf(providers, wired = false)
            val senderWired = namesOf(senders, wired = true)
            val senderUnwired = namesOf(senders, wired = false)
            lifecycle(
                "EXEC_STACK_STARTUP_COVERAGE_6386",
                "providersWired=${providerWired.size}(${providerWired.joinToString(",")}) " +
                    "providersUnwired=${providerUnwired.size}(${providerUnwired.joinToString(",")}) " +
                    "sendersWired=${senderWired.size}(${senderWired.joinToString(",")}) " +
                    "sendersUnwired=${senderUnwired.size}(${senderUnwired.joinToString(",")})",
            )
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXEC_STACK_STARTUP_COVERAGE_6386_PROVIDERS_WIRED_${providerWired.size}")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXEC_STACK_STARTUP_COVERAGE_6386_PROVIDERS_UNWIRED_${providerUnwired.size}")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXEC_STACK_STARTUP_COVERAGE_6386_SENDERS_WIRED_${senderWired.size}")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXEC_STACK_STARTUP_COVERAGE_6386_SENDERS_UNWIRED_${senderUnwired.size}")
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }

    private fun lifecycle(event: String, fields: String) {
        try { ForensicLogger.lifecycle(event, fields) } catch (_: Throwable) {}
    }
}
