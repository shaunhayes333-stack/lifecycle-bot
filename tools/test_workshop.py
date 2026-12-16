import unittest
from collections import Counter

import workshop as w


class WorkshopTest(unittest.TestCase):
    def test_classes(self):
        self.assertEqual(w.classify(150.0, 3.0), "RUNNER")
        self.assertEqual(w.classify(25.0, 3.0), "HIT")
        self.assertEqual(w.classify(-25.0, 3.0), "TRASH")
        self.assertEqual(w.classify(-3.4, 3.0), "UNSEEN")   # the label is only the cost: never seen to move
        self.assertEqual(w.classify(-12.0, 3.0), "SMALL")

    def test_a_door_opens_only_when_winners_double_the_trash_on_both_halves(self):
        good = [Counter(HIT=8, TRASH=3), Counter(RUNNER=6, TRASH=2)]
        self.assertEqual(w.verdict_of(good[0] + good[1], good), "OPEN_PAPER_FIRST")
        one_half = [Counter(HIT=12, TRASH=1), Counter(HIT=2, TRASH=5)]
        self.assertEqual(w.verdict_of(one_half[0] + one_half[1], one_half), "UNPROVEN")
        bad = [Counter(HIT=3, TRASH=30), Counter(HIT=4, TRASH=25)]
        self.assertEqual(w.verdict_of(bad[0] + bad[1], bad), "KEEP")
        few = [Counter(HIT=3), Counter(HIT=3)]
        self.assertEqual(w.verdict_of(few[0] + few[1], few), "UNPROVEN")   # a runner count alone opens nothing

    def test_ladders(self):
        tp25 = [(1.0, 25.0)]
        half = [(0.5, 50.0), (0.5, 200.0)]
        self.assertAlmostEqual(w.ladder_net(1000.0, 900.0, 3.0, tp25, 15.0), 25.0)       # a 10x coin banks +25 %
        self.assertAlmostEqual(w.ladder_net(1000.0, 900.0, 3.0, half, 15.0), 125.0)
        self.assertAlmostEqual(w.ladder_net(60.0, -40.0, 3.0, half, 15.0), 0.5 * 50 + 0.5 * (-15 - 3))
        self.assertAlmostEqual(w.ladder_net(10.0, -40.0, 3.0, half, 15.0), -18.0)          # stopped whole
        self.assertAlmostEqual(w.ladder_net(10.0, -5.0, 3.0, tp25, 15.0), -8.0)            # flat at the end

    def test_door_of(self):
        self.assertEqual(w.door_of("REFUSE:LIVE_STAGE_UNREAD_8711@SHITCOIN"), ("REFUSE", "LIVE_STAGE_UNREAD_8711"))
        self.assertEqual(w.door_of("ADMIT:LAUNCH_EDGE_ADMIT_9277@CORE"), ("ADMIT", "LAUNCH_EDGE_ADMIT_9277"))
        self.assertEqual(w.door_of("")[0], "UNKNOWN")

    def test_one_coin_is_counted_once_per_group(self):
        rows = [("A", "12-13", "HIT", 30.0), ("B", "12-14", "TRASH", -40.0)]
        counts, halves, per_day, med = w.grade_group(rows)
        self.assertEqual((counts["HIT"], counts["TRASH"]), (1, 1))
        self.assertEqual(halves[0]["HIT"], 1)
        self.assertEqual(halves[1]["TRASH"], 1)


if __name__ == "__main__":
    unittest.main()
