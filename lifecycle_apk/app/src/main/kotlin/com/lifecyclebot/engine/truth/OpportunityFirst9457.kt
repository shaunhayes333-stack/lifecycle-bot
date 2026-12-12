package com.lifecyclebot.engine.truth

/**
 * V5.0.9457 §OPPORTUNITY_FIRST — the data-interpretation standard, locked. Owner, 12 Dec 23:02: "your scoring wrong, wrong reading
 * data wrong, your not looking for maximum profit opportunities just saying its shit it cant do it. ive proven over and over it can.
 * you have to lock your data interpretation and logic into the right thinking".
 *
 * The mistake this rule ends: grading every coin from the moment the bot first happened to look at it and averaging over all of
 * them. That measures the bot's own timing (live entries came a median 613 minutes after the first decision) and every coin it
 * saw, so it always reads "nothing works". The bot's own tape says otherwise when the opportunity is read: every first close of a
 * pump.fun launch over a 45-80 SOL cap, 57,077 launches, no selection, stop -15 %, trail 15 % from +25 %, made +10 to +11 % a
 * trade on 12 of 12 days filled 10-30 s late (9249); the launch edge's own exit +12.75 +- 4.08 % (n3,786, 9429); the runner
 * hunter's walk-forward picks +15.4 +- 2.9 % (n1,914), a quarter reaching 2x, +21.8 % filled at 10 s.
 *
 * Every analysis, backtest and gate decision reads the data this way:
 *  1. Start from the opportunities: the coins that actually ran, coin by coin.
 *  2. For each: when it was buyable by a rule that uses only what was known then (the launch tape's own print times, not the bot's
 *     decision time), what its chart, volume and buy / sell flow showed at that moment, what stopped the bot, and which exit banks
 *     the move.
 *  3. Then test the same entry signal on the coins that did not run, trade by trade, with the stop capping each loss; the sum of
 *     those trades is the rule's money.
 *  4. Grade exits at the line they are designed to fill at, and report the fill gap apart: a slow fill is a fill defect to fix,
 *     not a reason to drop the rule.
 *  5. Never conclude from the bot's own first-look timing, its own managed exit, or an average over every coin it looked at.
 */
object OpportunityFirst9457 {
    const val STANDARD_9457 = "OPPORTUNITY_FIRST: runners coin by coin -> buyable moment on the tape's own clock -> pattern then -> " +
        "what stopped the bot -> which exit banks it -> same signal on the non-runners trade by trade (stop caps each loss) -> exits " +
        "graded at their line, fill gap reported apart; never the bot's first-look timing, its own managed exit or an average over everything it saw"

    /**
     * V5.0.9461 §THE_TARGET_AND_THE_FLUID_STANDARD — owner, 13 Dec 00:33: "everything is meant to be built from a first trade mindset
     * and then self improve from there. we seem to be locking in behaviour instead of it staying fluid"; 00:35: "remember trade
     * targets are hundreds of 25%-200% winners a week and handfuls of big winners over 200% to infinity." Every grade is read
     * against that target (counts of realised winners in each band, not an average), and every learned or tuned behaviour starts
     * at its designed first-trade default and moves with its own graded record (target exit, the tape's clock, per coin). A lock
     * holds a standard, an owner rule or a fact (money safety, Mayhem, LP custody, authority, sellability, real cost) - never a
     * tuned number or a learned verdict; a learned refusal binds only once its own record proves the coins it refuses lose.
     */
    const val TARGET_9461 = "TARGET: hundreds of realised 25-200 % winners a week + a handful of 200 %+ (to infinity); graded by those counts, never by an average"
    const val FLUID_9461 = "FLUID: first-trade default -> its own graded record moves it (target exit, tape clock, per coin); locks hold standards, owner rules and facts, never tuned numbers or learned verdicts"

    fun line9457(): String = "dataStandard9457[$STANDARD_9457] [$TARGET_9461] [$FLUID_9461] " + RunnerHunter9230.targetLine9461()
}
