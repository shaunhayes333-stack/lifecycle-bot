import unittest

import relook_sim as s


def row(peak, end, cost=3.0):
    return {"peak": peak, "end": end, "cost": cost}


class GradeTest(unittest.TestCase):
    def test_won_first_half(self):
        result, net, peak, _ = s.grade(row(400.0, 400.0), 2.0)
        self.assertEqual(result, "WON")
        self.assertAlmostEqual(peak, 150.0)
        # first half +50; the rest ends at +150 from the buy, less cost
        self.assertAlmostEqual(net, 0.5 * 50.0 + 0.5 * (150.0 - 3.0))

    def test_over_200(self):
        result, net, peak, _ = s.grade(row(600.0, 0.0), 2.0)
        self.assertEqual(result, "OVER200")
        self.assertAlmostEqual(peak, 250.0)
        self.assertAlmostEqual(net, 125.0)

    def test_stopped(self):
        result, net, _, end = s.grade(row(110.0, -40.0), 2.0)
        self.assertEqual(result, "STOPPED")
        self.assertAlmostEqual(end, -70.0)
        self.assertAlmostEqual(net, -18.0)

    def test_flat(self):
        result, net, _, end = s.grade(row(120.0, 90.0), 2.0)
        self.assertEqual(result, "FLAT")
        self.assertAlmostEqual(end, -5.0)
        self.assertAlmostEqual(net, -8.0)


if __name__ == "__main__":
    unittest.main()
