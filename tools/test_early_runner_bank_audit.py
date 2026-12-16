import unittest
from early_runner_bank_audit import audit, outcome

def row(mint='M', t=1000, result=-30, **changes):
    r = dict(mint=mint,t=t,lane='MOONSHOT',phase='IGNITION',age=1,
             tpPathBasis9308='OBSERVED_COMPLETION_9308_V1',
             tpBasis9264='FROM_FILL_9278',tpCompletion9308='STOP_OR_TRAIL',
             tpEntryMs9308=t+100,tpQuoteMs9308=t+200,tpWitnessMs9308=t+200,
             tpDeadlineMs9308=t+500,tpNet9264=result)
    return r | changes

class BankEvidenceTest(unittest.TestCase):
    def test_first_candidate_is_not_replaced_by_a_later_win(self):
        result = audit([row(t=2000,result=500),row(tpNet9264=None)])
        self.assertEqual(1, result['first_early_decisions'])
        self.assertEqual({'unresolved': 1}, result['counts']['no_admission_flag'])

    def test_peak_is_not_a_net_win(self):
        result = audit([row(tpPeak9264=900),row(mint='W',result=240),row(mint='P',result=35)])
        self.assertEqual(1, result['counts']['no_admission_flag']['loss'])
        self.assertEqual(1, result['counts']['no_admission_flag']['200_plus'])
        self.assertEqual(1, result['counts']['no_admission_flag']['25_to_below_200'])
        self.assertEqual('M', result['examples']['peak_200_but_loss'][0]['mint'])

    def test_stale_or_unordered_clocks_do_not_score(self):
        self.assertIsNone(outcome(row(tpQuoteMs9308=1201)))
        self.assertIsNone(outcome(row(tpEntryMs9308=999)))
        self.assertIsNone(outcome(row(tpCompletion9308='AMBIGUOUS_TIME')))
        self.assertIsNone(outcome(row(tpEntryMs9308=62001,tpQuoteMs9308=62002,tpWitnessMs9308=62002,tpDeadlineMs9308=64000)))
        self.assertEqual(-30, outcome(row()))

    def test_not_every_row_is_an_early_observation(self):
        self.assertEqual(0, audit([row(age=8),row(phase='MATURE'),row(lane='CRYPTO_ALT')])['first_early_decisions'])
