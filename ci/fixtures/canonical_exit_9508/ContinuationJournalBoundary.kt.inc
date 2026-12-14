// Injected inside the shared TradeHistoryStore adapter. Selection/mutation/queued SQL body is actual production source.
    val lock = Any()
    val trades get() = ContinuationJournal.trades
    val journalRevision7343 = java.util.concurrent.atomic.AtomicLong()
    val latestBuyByMintCache9306 = ContinuationJournal.Cache()
    val db: ContinuationJournal.Database? = ContinuationJournal.Database()
    fun postJournalWrite8368(work: Runnable) { ContinuationJournal.queued.add(work) }
