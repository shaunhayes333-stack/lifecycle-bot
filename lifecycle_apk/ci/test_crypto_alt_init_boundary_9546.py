#!/usr/bin/env python3
"""V5.0.9546 CryptoAlt late-init convergence source contract."""

from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
SERVICE = (ROOT / "app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt").read_text()
TRADER = (ROOT / "app/src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").read_text()


class CryptoAltInitBoundary9546Test(unittest.TestCase):
    def test_once_only_receipt_is_published_after_initialization_body(self):
        init = TRADER.split("fun init(context: Context)", 1)[1].split(
            "// V5.0.8045", 1
        )[0]
        self.assertIn("initStarted9546.compareAndSet(false, true)", init)
        self.assertIn("var completed9546 = false", init)
        self.assertLess(init.index("CryptoAltTrader INITIALIZED"), init.index("completed9546 = true"))
        self.assertLess(init.index("completed9546 = true"), init.index("initReceipt9546.complete(completed9546)"))

    def test_same_plan_owns_normal_exact_deadline_and_late_paths(self):
        region = SERVICE.split("val applyCryptoAltPlan9546", 1)[1].split(
            'bootstrapPhase6516("TRADER_ENGINES_STARTED")', 1
        )[0]
        self.assertEqual(1, region.count("CryptoAltTrader.setLiveMode("))
        self.assertEqual(1, region.count("CryptoAltTrader.setEnabled("))
        self.assertEqual(1, region.count("CryptoAltTrader.start()"))
        self.assertIn("initBoundaryAction9546(", region)
        self.assertIn("awaitInitialization9546()", region)
        self.assertIn("ConfigStore.load(applicationContext)", region)
        self.assertIn("CryptoAltTrader.stop()", region)


if __name__ == "__main__":
    unittest.main()
