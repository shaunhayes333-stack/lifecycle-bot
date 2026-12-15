"""Run alongside the offline challenger, separately from Android CI."""
import unittest

import pandas as pd

from runner_replay import NUMERIC, bankable_targets, features, score_bankable_heads, split, summarize


class RunnerReplayTest(unittest.TestCase):
    def setUp(self):
        common = dict(impact="CONSISTENT", grade="WITNESSED", ms=3600000, cost=3, held=33, peak=45,
                      pre_mcap=4000, pre_liq=1000, pre_cost=3, lane="CORE", net=4, admit=0)
        self.rows = pd.DataFrame([
            dict(common, mint="AAAA", ts=100, first_any=100, first_export=4000000, path_ms=100, entry_ms=500),
            dict(common, mint="aaaa", ts=5000000, first_any=5000000, first_export=9000000,
                 path_ms=5000000, entry_ms=5000400),
        ])

    def test_disjoint_assets_and_clocks(self):
        a,b = split(self.rows,4000000)
        self.assertEqual(["AAAA"], list(a.mint))
        self.assertEqual(["aaaa"], list(b.mint))
        self.rows.loc[1,"mint"]="AAAA"
        self.rows.loc[1,"lane"]="CYCLIC"
        with self.assertRaises(ValueError):
            split(self.rows,4000000)

    def test_no_future_labels_or_absent_marks(self):
        for column,value in [("first_export",8300000),("entry_ms",5000000),("entry_ms",5020001),
                             ("path_ms",5100000),("pre_cost",None),("impact","REVIEW_COST")]:
            bad=self.rows.copy()
            bad.loc[1,column]=value
            with self.assertRaises(ValueError):
                split(bad,4000000)

    def test_completed_fields_cannot_move_a_feature(self):
        a=self.rows.assign(pre_venue=2,pre_phase="EARLY")
        for k in NUMERIC:
            if k not in a:
                a[k]=1
        b=a.assign(cap=1, liq=3, cost=19, market="other", net=120, held=1020, admit=1, setup="different")
        for x,y in zip(features(a),features(b)):
            pd.testing.assert_frame_equal(x,y)

    def test_missing_forecast_is_visible_and_mint_counted_once(self):
        a=self.rows.assign(forecast=[0.45,None],candidate=0.6,downside_trial=1,tie=["a","b"])
        doubled=pd.concat([a,a.assign(lane="CYCLIC",ts=a.ts+10)],ignore_index=True)
        table=summarize(doubled)
        row=table[(table.lane=="ALL_UNIQUE") & (table.method=="candidate")].iloc[0]
        self.assertEqual(2,row.population)
        self.assertEqual(1,row.missing_prediction)
        self.assertEqual(1,row.n)


    def test_terminal_targets_keep_runner_rewards_and_missing_cash_separate(self):
        r = bankable_targets(pd.Series([-101, -30, 24.99, 25, 150, 199.9, 200, 400, None, float("inf")]))
        self.assertEqual([3, 4, 5], list(r["bankable_25_200"].fillna(False).loc[lambda x: x].index))
        self.assertEqual([6, 7], list(r["bankable_200_plus"].fillna(False).loc[lambda x: x].index))
        self.assertEqual([0, 8, 9], list(r["bankable_200_plus"].loc[lambda x: x.isna()].index))

    def test_two_heads_fit_different_terminal_classes(self):
        import numpy as np
        from threadpoolctl import threadpool_limits
        groups = np.repeat([0, 1, 2], 120)
        train = pd.DataFrame(dict(mint=[f"M{i}" for i in range(len(groups))],
                                  net=np.array([-25., 45., 260.])[groups]))
        x = pd.DataFrame(dict(signal=groups))
        z = pd.DataFrame(dict(signal=[0, 1, 2]))
        test = pd.DataFrame(index=z.index)
        with threadpool_limits(limits=1):
            score_bankable_heads(train, test, x, z, pd.Series(1., index=x.index))
        self.assertEqual(1, int(test.bankable_25_200.idxmax()))
        self.assertEqual(2, int(test.bankable_200_plus.idxmax()))

    def test_unfitted_tail_head_selects_nothing_even_when_forecast_and_peak_exist(self):
        a = self.rows.assign(forecast=0.45, candidate=0.6, downside_trial=1,
                             bankable_25_200=None, bankable_200_plus=None, tie=["a", "b"], peak=300)
        table = summarize(a)
        selected = table[(table.lane == "ALL_UNIQUE") & (table.method == "bankable_200_plus")].iloc[0]
        self.assertEqual(0, selected.n)
        self.assertEqual(0, selected.sim_terminal_200_plus)



if __name__ == "__main__":
    unittest.main()
