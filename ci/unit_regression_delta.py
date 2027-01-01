#!/usr/bin/env python3
"""Fail on new unit failures or missing tests against the recorded main run.

The baseline is evidence, not a claim that historical failures are acceptable
forever. Required release tests run separately and must all pass. This check
also runs the complete historical suite and reports every inherited failure.
"""
import argparse
import json
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

# 8090 replaces two source-contract tests with assertions for the repaired
# attribution and HOLD semantics. Both replacements are mandatory release tests.
RENAMED_TESTS = {
    # 9989 (R410, owner 31 Dec "bro every winner the bot ever made needs to go in the l8st"): no 6-hour lane or setup average
    # refuses or shrinks a coin; the four tests that pinned the old refusal and the old size prior are replaced by their opposites.
    # 10017 (R198 amended, owner 1 Jan "helius is the core"): Helius carries the tape first; the free node is its backup.
    ('com.lifecyclebot.engine.Aate9725FreeTapeTest', 'the_free_node_is_asked_first_and_spends_no_credits'):
        ('com.lifecyclebot.engine.Aate9725FreeTapeTest', 'helius_is_the_core_and_the_free_node_its_backup'),
    # 10014: a blank is never a red flag; the rug check scores the coin's one holder record, the "cascade blind" label scores 0.
    ('com.lifecyclebot.engine.truth.Bundle6405LiveRugRiskGateTest', 'rugcheck_plus_cascade_blind_blocks'):
        ('com.lifecyclebot.engine.truth.Bundle6405LiveRugRiskGateTest', 'rugcheck_plus_read_top_holder_blocks'),
    ('com.lifecyclebot.engine.Aate8064HonestLabelsTest', 'liveBookLosingHoldsTheLane'):
        ('com.lifecyclebot.engine.Aate8064HonestLabelsTest', 'noLaneAverageHoldsOrShrinksALane'),
    ('com.lifecyclebot.engine.Aate8083CortexLiveEntryTest', 'lanePriorReachesTheOneSizeAuthority'):
        ('com.lifecyclebot.engine.Aate8083CortexLiveEntryTest', 'noLanePriorReachesTheSize'),
    ('com.lifecyclebot.engine.Aate8083CortexLiveEntryTest', 'losingLaneIsABoundedPriorNotARefusal'):
        ('com.lifecyclebot.engine.Aate8083CortexLiveEntryTest', 'aLosingLaneNeitherRefusesNorShrinks'),
    ('com.lifecyclebot.engine.Aate8083CortexLiveEntryTest', 'negativeCandidateSetupRefusesOnItsOwnBookOnly'):
        ('com.lifecyclebot.engine.Aate8083CortexLiveEntryTest', 'aSetupsOwnMoneyIsStillRead'),
    # 9977 (R513, owner 1 Jan "fix it"): the advisors move no setting by themselves and ask no LLM; the tests that pinned the
    # autonomous apply and the LLM re-rank are replaced by the tests that pin their removal.
    ('com.lifecyclebot.engine.Aate7814AutonomousSelfHealingFromTradeOneTest', 'autonomousAdvisorAppliesInLiveWithoutOperatorApproval'):
        ('com.lifecyclebot.engine.Aate7814AutonomousSelfHealingFromTradeOneTest', 'noAdvisorMovesASettingByItself9977'),
    ('com.lifecyclebot.engine.Aate8321AdvisorTunerAuthorityTest', 'advisorAsksLlmWithEmptyBaseAndVotesByDirection'):
        ('com.lifecyclebot.engine.Aate8321AdvisorTunerAuthorityTest', 'theAutoAdvisorAsksNoLlmAndAppliesNothing9977'),
    # 9923 (R609, amends R272): the Cortex has no say left that comes from pooled records; the three tests that pinned a pooled
    # seat, a paper choice and a graduated overrule are replaced by the tests that pin their removal (named in 9950's CI repair).
    ('com.lifecyclebot.engine.Aate7885CortexTest', 'aPaidFeatureIsBoughtWhileItIsBeingLearned'):
        ('com.lifecyclebot.engine.Aate7885CortexTest', 'theFirstBlockScanIsNoLongerGatedByPooledSeats9923'),
    ('com.lifecyclebot.engine.Aate7915CortexChoiceTest', 'paperChoiceNeverOverridesHardBlocks'):
        ('com.lifecyclebot.engine.Aate7915CortexChoiceTest', 'theCortexChoosesNoPaperCoin9923'),
    ('com.lifecyclebot.engine.Aate7955GraduatedAuthorityTest', 'softBlockKeepsHardSafetyAndRugOutOfReach'):
        ('com.lifecyclebot.engine.Aate7955GraduatedAuthorityTest', 'noPooledCortexOverruleReachesAnyRefusal9923'),
    # 9727 (R206, owner's repair order of 24 December): a lane's own closes no longer raise the bar for a new coin, and every lane
    # has one WAIT margin. The two tests that pinned the old raise and the old margin are replaced by their opposites.
    ('com.lifecyclebot.engine.Aate7936EntryBarsTest', 'aFloorRaiseNeedsTheLanesOwnCloses'):
        ('com.lifecyclebot.engine.Aate7936EntryBarsTest', 'aLanesClosesNeverRaiseTheBarForANewCoin'),
    ('com.lifecyclebot.engine.Aate7936EntryBarsTest', 'waitMarginFollowsEvidence'):
        ('com.lifecyclebot.engine.Aate7936EntryBarsTest', 'everyLaneWaitsOnTheSameMarginWhateverItsRecord'),
    # 9517 (R142, owner: "Small stake") replaced the $3 / 2.5 % routable minimum with the fee wall; 9585 renamed the test to say so.
    ('com.lifecyclebot.engine.Aate7951CapitalThroughputTest', 'three_dollar_minimum_keeps_fixed_cost_under_two_and_a_half_percent'):
        ('com.lifecyclebot.engine.Aate7951CapitalThroughputTest', 'routable_minimum_is_the_fee_wall_at_any_price'),
    # 9314 retains the stronger exact-position/expiry contract for durable pending entry evidence.
    ('com.lifecyclebot.engine.Aate7869SpecialistExecTest', 'pendingAttemptBindsByMintAndIsConsumedOnce'):
        ('com.lifecyclebot.engine.Aate7869SpecialistExecTest', 'pendingAttemptBindsExactPositionAndRemainsReplayableUntilItsOriginalExpiry'),
    # 8417 strengthens the old paper-only terminal contract to one canonical publisher in both modes.
    ('com.lifecyclebot.engine.Aate6679PaperOutcomeAuthorityTest', 'perps paper terminal is canonical and legacy publishers are live only'):
        ('com.lifecyclebot.engine.Aate6679PaperOutcomeAuthorityTest', 'perps terminal economics have one canonical publisher in both modes'),
    ('com.lifecyclebot.engine.Aate8082CausalPipelineTest', 'exactStrategyCountsEachPositionOnce'):
        ('com.lifecyclebot.engine.Aate8082CausalPipelineTest', 'incompleteExactIdentityDoesNotConsumeTerminalCredit'),
    ('com.lifecyclebot.engine.Aate8082CausalPipelineTest', 'exitCortexIsGradedByTheVerifiedCanonicalClose'):
        ('com.lifecyclebot.engine.Aate8082CausalPipelineTest', 'closeRecordsActualEconomicsAndPreservesFutureHoldSamples'),
    # 8521 strengthens Stop finality, price units and frozen-target contracts.
    # Every replacement must execute and pass; missing/skipped/failing replacements still block release.
    ('com.lifecyclebot.engine.Aate7433AuthorityAndStopPreservationTest', 'paper stop preserves economic positions instead of manufacturing shutdown sells'):
        ('com.lifecyclebot.engine.Aate7433AuthorityAndStopPreservationTest', 'config restart preserves positions while deliberate paper stop uses canonical closes'),
    ('com.lifecyclebot.engine.Aate7433LifecycleAuthorityRepairTest', 'paper runtime stop preserves positions and never enters shutdown liquidation block'):
        ('com.lifecyclebot.engine.Aate7433LifecycleAuthorityRepairTest', 'paper config restart preserves positions and operator stop stays mode isolated'),
    ('com.lifecyclebot.engine.Aate7446DataWasteConvergenceTest', 'paid_or_auth_dead_ohlcv_provider_is_session_circuit_broken'):
        ('com.lifecyclebot.engine.Aate7446DataWasteConvergenceTest', 'unconvertedPairRatioAndPaidSubHourCallsCannotPoisonUsdHistory'),
    ('com.lifecyclebot.engine.Aate7997ProgressiveGradingTest', 'checkpointsAreWiredIntoEveryBook'):
        ('com.lifecyclebot.engine.Aate7997ProgressiveGradingTest', 'checkpointsKeepPathLearningWithoutRetargetingTheEntryBooks'),
    ('com.lifecyclebot.engine.BuildRepair6581CoverageTest', 'p0_1_canonical_sell_fallback_uses_canonical_refund'):
        ('com.lifecyclebot.engine.BuildRepair6581CoverageTest', 'p0_1_refused_canonical_sell_never_invents_a_refund'),
    ('com.lifecyclebot.engine.GoldenTapeRegressionTest', 'V5_0_8080_setups_graded_on_own_exit_family_and_cold_start_is_bounded'):
        ('com.lifecyclebot.engine.GoldenTapeRegressionTest', 'V5_0_8080_setups_keep_the_frozen_lane_target_and_cold_start_is_bounded'),
    ('com.lifecyclebot.engine.Repair6518StopRestartOwnershipTest', 'fast shutdown bulk clears every private strategy registry'):
        ('com.lifecyclebot.engine.Repair6518StopRestartOwnershipTest', 'shutdown retires only confirmed paper projections and preserves unresolved inventory'),
}

def stable_message(message):
    # Runtime-generated IDs and source offsets differ on every run. Preserve
    # the assertion, reason, lane and economic values; remove only diagnostics.
    message = message.split(' active=ExecutionIntent(', 1)[0]
    message = re.sub(r'RaceBuy6512\d+', 'RaceBuy6512<ID>', message)
    message = re.sub(r'generatedAtMs=\d+', 'generatedAtMs=<TIME>', message)
    message = re.sub(r':\d{7,}:\d+(?=>|,)', ':<VERSION>:<COUNTER>', message)
    if message.startswith('java.lang.StringIndexOutOfBoundsException:'):
        message = re.sub(r'\b(begin|end|length) \d+', r'\1 <OFFSET>', message)
    return message


def compare(baseline, results):
    allowed = {(f['class'], f['test'], f['type'], stable_message(f['message']))
               for f in baseline['failures']}
    expected = {(name, test) for name, tests in baseline['suites'].items()
                for test in tests}
    observed, failed, skipped = set(), [], set()
    for path in Path(results).glob('TEST-*.xml'):
        suite = ET.parse(path).getroot()
        for case in suite.findall('testcase'):
            identity = (case.get('classname', suite.get('name', '')), case.get('name', ''))
            observed.add(identity)
            if case.find('skipped') is not None:
                skipped.add(identity)
            for error in list(case.findall('failure')) + list(case.findall('error')):
                failed.append((*identity, error.get('type', ''), error.get('message', '')))
    # Neither filtering the full suite nor adding @Ignore can manufacture a pass.
    covered = observed | {old for old, new in RENAMED_TESTS.items() if new in observed}
    missing = expected - covered
    newly_skipped = skipped & (expected | set(RENAMED_TESTS.values()))
    unexpected = [failure for failure in failed
                  if (*failure[:3], stable_message(failure[3])) not in allowed]
    return observed, failed, missing, newly_skipped, unexpected


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('baseline')
    parser.add_argument('results')
    args = parser.parse_args()
    baseline = json.loads(Path(args.baseline).read_text())
    observed, failed, missing, skipped, unexpected = compare(baseline, args.results)
    print(f"Full suite: {len(observed)} tests; {len(failed)} failures; "
          f"{len(unexpected)} new/changed failures; {len(missing)} missing; {len(skipped)} skipped baseline tests")
    print(f"Baseline: main {baseline['source_commit']} / Actions {baseline['source_run']}")
    for failure in unexpected:
        print('NEW FAILURE:', *failure)
    for identity in sorted(missing):
        print('MISSING TEST:', *identity)
    for identity in sorted(skipped):
        print('SKIPPED TEST:', *identity)
    # 8094 — job logs are not readable from the build agent and GitHub keeps only
    # ~10 error annotations per step, which the inherited failures consumed (8093).
    # Annotate the delta itself first so the cause of a red run is always visible.
    def esc(text):
        return str(text).replace('%', '%25').replace('\r', ' ').replace('\n', ' ')[:600]
    shown = 0
    for cls, test, typ, msg in unexpected:
        if shown >= 8:
            break
        print(f"::error title=NEW {cls.split('.')[-1]}.{test}::{esc(typ)} {esc(stable_message(msg))}")
        shown += 1
    for cls, test in sorted(missing)[:max(0, 8 - shown)]:
        print(f"::error title=MISSING {cls.split('.')[-1]}.{test}::test absent from the full suite")
        shown += 1
    if failed:
        print(f"::warning::{len(failed)} full-suite failures remain; see complete test reports. "
              "The baseline comparison does not declare these tests fixed.")
    return int(bool(unexpected or missing or skipped or not observed))


if __name__ == '__main__':
    sys.exit(main())
