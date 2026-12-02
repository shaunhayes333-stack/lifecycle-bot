package com.lifecyclebot.engine.truth

import org.json.JSONObject

/**
 * V5.0.9204 §A_CLAIM_THAT_A_COIN_PAYS_RESTS_ON_LABELS_THAT_SAW_THE_COIN — owner, 3 Dec 00:47: "the whole app has been built on
 * misinterpreted data". Every learned record was filed from forward labels, and a label whose hour accepted 3 marks or fewer
 * never saw the coin's low: 63 % (PumpSwap) / 76 % (Meteora) of the bank's rows record a low of exactly 0; PumpSwap rows on
 * 0-3 accepted marks read +44.1 % (rug 11.8 %) against +1.0 % (rug 36.4 %) at 31+ marks; 巴菲特 +2.4 % on 3 marks, -97 % live.
 *
 * Such a label is OPTIMISTIC: it misses losses, never invents them. So a record that says a cell LOSES stays sound on any
 * label (it lost even when read optimistically), but a record that says a cell PAYS is sound only on labels that saw the
 * coin. This is the one place that says which a label is:
 *  - ForwardReturnLabeler7731 marks the label it is learning ([with9204]) as seen when it accepted more than
 *    [ResearchRows8877.MIN_ACCEPTED_9191] marks in this run (a label restored across a restart has no count: unseen);
 *  - EdgeModel8537 writes that verdict into the dataset row ("sawLow9204"), so a record rebuilt from the dataset knows it;
 *  - every PAYS record (the READY pocket, the paying cell, the agreement pocket, the edge model's pick authority and
 *    conviction tiers) files only seen labels; their LOSES records keep every label.
 * A row written before 9204 carries no verdict and counts as unseen.
 */
object LabelSight9204 {
    const val FIELD_9204 = "sawLow9204"
    private val current = ThreadLocal<Boolean>()

    /** Pure: a label saw its coin when it accepted more than 3 marks in this run. */
    internal fun sawLowPure(restored: Boolean, accepted: Int): Boolean = !restored && accepted > ResearchRows8877.MIN_ACCEPTED_9191

    /** ForwardReturnLabeler7731: learn one label with its verdict visible to every learner it reaches on this thread. */
    fun with9204(sawLow: Boolean, block: () -> Unit) {
        current.set(sawLow)
        try { block() } finally { current.remove() }
    }

    /** The label being learned on this thread saw its coin (false when unseen or not set). */
    fun seen9204(): Boolean = current.get() == true

    /** EdgeModel8537.datasetLine: the verdict as a dataset field, or nothing outside a label's learning. */
    internal fun field9204(): String = when (current.get()) {
        true -> ",\"$FIELD_9204\":true"
        false -> ",\"$FIELD_9204\":false"
        else -> ""
    }

    /** A dataset row's verdict (a row without one, written before 9204, is unseen). */
    fun rowSeen9204(o: JSONObject): Boolean = o.optBoolean(FIELD_9204, false)
}
