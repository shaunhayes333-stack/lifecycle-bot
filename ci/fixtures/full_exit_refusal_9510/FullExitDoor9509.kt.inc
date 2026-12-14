    private fun fullExitFromPartialDoor8769(ts: TokenState, reason: String, wallet: SolanaWallet?, walletBalance: Double,
                                            delivery8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Delivery8527?,
                                            receipt6566: ((PartialSellReceipt6566) -> Unit)?) {
        val capture8769 = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527(delivery8527)
        val full8769 = requestSell(ts, reason, wallet, walletBalance, receiptCapture8527 = capture8769)
        val done8769 = full8769 in setOf(SellResult.CONFIRMED, SellResult.PAPER_CONFIRMED, SellResult.ALREADY_CLOSED)
        receipt6566?.invoke(PartialSellReceipt6566(applied = done8769, terminal = done8769, authorityResult = full8769.name,
            canonicalSlice8527 = capture8769.receipt))
        try { PipelineHealthCollector.labelInc("PARTIAL_DOOR_FULL_EXIT_ROUTED_8769") } catch (_: Throwable) {}
    }

