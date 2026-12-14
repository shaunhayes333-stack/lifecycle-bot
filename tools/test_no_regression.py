from copy import deepcopy
import sys
import unittest
from no_regression import release_scope, strict_pairs, SUITE, ROOT, EXPECTED
sys.path.insert(0,str(ROOT/"lifecycle_apk/ci"))
from entry_guard_9529 import verify, LANES, CASES

class RegressionTests(unittest.TestCase):
    def test_lost_and_unreconciled_legs(self):
        row=dict(reached={s:[True,True] for s in ("heard","fdg","ticket","confirmed")},
                 timing_ms={"heard_buy":[9000,8000,-1000]}, net_after_cost_sol=[1,1])
        def check(r):
            strict_pairs({"paired":[r],"excluded":[]})
        check(row)
        for k,v in (("timing_ms",{"heard_buy":[8000,8001,1]}),
                    ("timing_ms",{"heard_buy":[10000,10000,0]}),
                    ("timing_ms",{"decision_buy":[5600,5000,-600]}),
                    ("net_after_cost_sol",[1,0]),("net_after_cost_sol",[None,0]),
                    ("net_after_cost_sol",[1,None])):
            with self.assertRaises(ValueError): check(dict(row,**{k:v}))
        for old,new in ((True,False),(False,False)):
            q=deepcopy(row);q["reached"]["confirmed"]=[old,new]
            with self.assertRaises(ValueError):check(q)
        for rows,excluded in (([],[]),([row],["unpaired"])):
            with self.assertRaises(ValueError):strict_pairs(dict(paired=rows,excluded=excluded))

    def test_no_stale_receipt_or_undeclared_source(self):
        g=dict(tested_change="stamp",controls_sha256=EXPECTED,coverage={"x":SUITE[0]},phone_status="unproven",
               unexplained_changes=[],controls=144,historical_failure_flips=36)
        p=dict(non_regression=g,tests=list(SUITE))
        release_scope(p,["x"],"stamp")
        for state in ["failed","matched",None]:
            with self.assertRaises(ValueError):
                release_scope(dict(p,non_regression=dict(g,phone_status=state)),["x"],"stamp")
        for plan,paths,stamp in (({},["x"],"stamp"),(p,["x"],"old"),(p,["x","y"],"stamp"),
                                (dict(p,non_regression=dict(g,unexplained_changes=["loss"])),["x"],"stamp")):
            with self.assertRaises(ValueError): release_scope(plan,paths,stamp)

    def test_falsified_or_missing_controls_are_rejected(self):
        x=[]; y=[]
        for lane in LANES:
            for name,*_,passed in CASES:
                key=lane+"/"+name
                x.append([key])
                expected=str(passed).lower()
                old="true" if name in {"spent_high","spent_launch","under_water"} else expected
                y.append([key,"1","1","1","1",expected,old,old,expected,"MANDATE","false"])
        verify(x,y)
        for bad in [y[:-1],y[::-1]]:
            with self.assertRaises(ValueError):verify(x,bad)
        for index,field in ((0,8),(5,8),(5,6),(0,4),(6,7)):
            bad=deepcopy(y);bad[index][field]="bad"
            with self.assertRaises(ValueError):verify(x,bad)
