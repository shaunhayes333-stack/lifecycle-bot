import json
import tempfile
import unittest
from copy import deepcopy
from pathlib import Path

from build_evidence import check, read_capture, report, SPEC, ROOT
from paired_evidence import paired, STAGES


class BuildEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.plan = json.loads(SPEC.read_text())
        self.version = (ROOT / "AATE_VERSION").read_text().strip()
        self.a, self.b = "a"*40, "b"*40
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.x, self.y = [Path(temp.name)/n for n in ("before", "after")]
        self.raw = f"Build: {self.version} | Tag: {self.version}@{self.a[:9]}\n"
        self.r = dict(mint="MiNT", lane="CORE", birth_ms=90, setup="breakout", episode="first", source="pump",
                      tape="t1", from_ms=95, until_ms=1000, cost_model="c1", scenario="delay1", arm="bot",
                      kind="replay", commit=self.a, net_after_cost_sol=None, **dict.fromkeys(STAGES))
        self.r.update(heard=110, qualified=112)
        self.s = dict(self.r, commit=self.b, fdg=120)

    def compare(self):
        self.x.write_text(json.dumps(self.r))
        self.y.write_text(json.dumps(self.s))
        return paired(self.x, self.y, self.a, self.b)

    def test_missing_scope(self):
        for metric in self.plan["metrics"]:
            plan = deepcopy(self.plan)
            del plan["metrics"][metric]
            with self.assertRaises(ValueError):
                check(plan,self.version)

    def test_old_or_missing(self):
        with self.assertRaises(ValueError):
            check(self.plan, "stale")
        with self.assertRaises(ValueError):
            check(dict(self.plan,tests=["no/such/file"]), self.version)

    def test_build_identity(self):
        self.x.write_text(self.raw)
        with self.assertRaises(ValueError):
            read_capture(self.x,self.b)
        self.x.write_text(self.raw*2)
        with self.assertRaises(ValueError):
            read_capture(self.x,self.a)

    def test_unknowns(self):
        self.x.write_text(self.raw+"heardToDecision9075{ALL n=2 within5s=0% p50=7s p90=never never=1 waitingPast5s=0}\n")
        r = read_capture(self.x,self.a)
        self.assertEqual(r["sources"]["ALL"]["p90"],"never")
        self.assertNotIn("live_fills",r["measured"])
        self.assertEqual("UNPROVEN",report(self.plan,self.b,r)["conclusion"])
        with self.assertRaises(ValueError):
            report(self.plan,self.a,r,r)
        with self.assertRaises(ValueError):
            report(self.plan,self.b,None,r)

    def test_missing_is_not_zero(self):
        result = self.compare()
        self.assertEqual(result["receipts"]["fdg"]["recovered"],1)
        self.assertEqual(result["paired"][0]["timing_ms"]["heard_decision"],[None,10,None])
        self.assertEqual(result["receipts"]["confirmed"]["neither"],1)
        self.assertIsNone(result["paired"][0]["paired_closed_cash_delta_sol"])

    def test_strict_ten_seconds_keeps_failures_pending_and_unknown_overflow(self):
        prefix = "heardUnder10s9508{"
        suffix = " target=each<10s scope=retained_decisions_plus_all_waiting}"
        cases = [
            ("n=8 within10s=25% passed=2 failed=5 lateDecided=2 never=1 waitingPast10s=2 pendingUnder10s=1 overflowUnknown=0", "FAILED"),
            ("n=1 within10s=0% passed=0 failed=0 lateDecided=0 never=0 waitingPast10s=0 pendingUnder10s=1 overflowUnknown=0", "UNPROVEN"),
            ("n=1 within10s=100% passed=1 failed=0 lateDecided=0 never=0 waitingPast10s=0 pendingUnder10s=0 overflowUnknown=1", "UNPROVEN"),
            ("n=1 within10s=100% passed=1 failed=0 lateDecided=0 never=0 waitingPast10s=0 pendingUnder10s=0 overflowUnknown=0", "OBSERVED_RETAINED_DECISIONS_PASSED"),
            ("n=0 within10s=- passed=0 failed=0 lateDecided=0 never=0 waitingPast10s=0 pendingUnder10s=0 overflowUnknown=0", "UNPROVEN"),
        ]
        for body, expected in cases:
            self.x.write_text(self.raw + prefix + body + suffix + "\n")
            observed = read_capture(self.x, self.a)["measured"]["heard_under10"]["value"]
            self.assertEqual(expected, observed["status"])
            self.assertEqual(10000, observed["strict_less_than_ms"])
        self.x.write_text(self.raw + prefix + cases[0][0].replace("failed=5", "failed=4") + suffix + "\n")
        with self.assertRaises(ValueError):
            read_capture(self.x, self.a)

    def test_reverse(self):
        self.r.update(fdg=116,allowed=117,ticket=118,sent=119,confirmed=120,position_id="lot")
        result = self.compare()
        self.assertEqual(result["receipts"]["confirmed"]["lost"],1)
        self.assertEqual(result["paired"][0]["timing_ms"]["heard_decision"],[6,10,4])

    def test_heard_retry_population_keeps_first_retry_and_completion_denominators(self):
        line = ("heardRetry9533{handoffs=10 first=1 retry=9 fullPass=7 noFullPass=2 inFlight=1 "
                "scope=original_heard_episode}\n")
        self.x.write_text(self.raw + line)
        observed = read_capture(self.x, self.a)["measured"]["heard_retry"]["value"]
        self.assertEqual(10, observed["handoffs"])
        self.assertEqual(9, observed["retry"])
        self.assertEqual(1, observed["in_flight"])
        for broken in (line.replace("retry=9", "retry=8"), line.replace("noFullPass=2", "noFullPass=1")):
            self.x.write_text(self.raw + broken)
            with self.assertRaises(ValueError):
                read_capture(self.x, self.a)

    def test_bounded_heard_fallback_is_parsed_and_enforced_without_rewriting_legacy_captures(self):
        line = ("heardRetry9533{handoffs=8 first=4 retry=4 fullPass=7 noFullPass=1 inFlight=0 "
                "fallbackCap9640=1 fallbackFromHeardMs=6000 minAfterFirstMs=3000 scope=original_heard_episode}\n")
        self.x.write_text(self.raw + line)
        observed = read_capture(self.x, self.a)["measured"]["heard_retry"]["value"]
        self.assertEqual(1, observed["fallback_cap"])
        self.assertEqual(6000, observed["fallback_from_heard_ms"])
        self.assertEqual(3000, observed["min_after_first_ms"])
        for broken in (line.replace("retry=4", "retry=5"), line.replace("fallbackCap9640=1", "fallbackCap9640=2"),
                       line.replace("fallbackFromHeardMs=6000", "fallbackFromHeardMs=10000"),
                       line.replace("minAfterFirstMs=3000", "minAfterFirstMs=7000")):
            self.x.write_text(self.raw + broken)
            with self.assertRaises(ValueError):
                read_capture(self.x, self.a)

    def test_lookahead_and_unpriced(self):
        for change in (dict(fdg=1001),dict(fdg=111),dict(cost_model="free"),dict(tape="other"),
                       dict(confirmed=121),dict(net_after_cost_sol=0.03)):
            saved = self.s
            self.s = dict(saved,**change)
            with self.assertRaises(ValueError):
                self.compare()
            self.s = saved

    def test_no_pooling(self):
        self.s["mint"]="MINT"
        self.assertEqual(2,len(self.compare()["excluded"]))
        self.s.update(mint="MiNT",arm="manual")
        self.assertFalse(self.compare()["paired"])

    def test_duplicate(self):
        self.compare()
        self.x.write_text((json.dumps(self.r)+"\n")*2)
        with self.assertRaises(ValueError):
            paired(self.x,self.y,self.a,self.b)
