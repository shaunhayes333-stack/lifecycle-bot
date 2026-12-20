"""Exercise the production tape DDL and boundary query in SQLite, without a device."""
from pathlib import Path
import re
import sqlite3
import unittest

ROOT = Path(__file__).resolve().parents[1] / "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth"
BASE = "SELECT coalesce(max(rowid),0),coalesce(min(rowid),0) FROM trade"


class ChartBounds(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        ddl = re.search(r'"(CREATE TABLE IF NOT EXISTS trade\([^"]+)"', (ROOT / "LaunchHour8628.kt").read_text())[1]
        self.db.execute(ddl)
        scan = (ROOT / "RunnerChartStore9521.kt").read_text().split("private fun scan(", 1)[1]
        self.query = re.search(r'tape.rawQuery\("([^"]+)"', scan)[1]

    def test_boundary_parity(self):
        for statement in ("DELETE FROM trade", "INSERT INTO trade(rowid) VALUES(8)",
                          "INSERT INTO trade(rowid) VALUES(900000),(9),(56)",
                          "DELETE FROM trade WHERE rowid IN (8,900000)",
                          "DELETE FROM trade", "INSERT INTO trade(rowid) VALUES(1)"):
            self.db.execute(statement)
            self.assertEqual(self.db.execute(BASE).fetchone(), self.db.execute(self.query).fetchone())

    def test_constant_work_on_large_history(self):
        self.db.executemany("INSERT INTO trade(t) VALUES(?)", ((i,) for i in range(100000)))
        for query in (BASE, self.query):
            ticks = []
            self.db.set_progress_handler(lambda: ticks.append(1), 100)
            try:
                self.assertEqual((100000, 1), self.db.execute(query).fetchone())
            finally:
                self.db.set_progress_handler(None, 0)
            if query == self.query:
                self.assertLess(len(ticks), 10)
            else:
                self.assertGreater(len(ticks), 1000)
