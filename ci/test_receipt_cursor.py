"""Run the Kotlin trades predicates against a real SQLite table offline."""
import re
import sqlite3
import unittest
from pathlib import Path


class ReceiptCursor(unittest.TestCase):
    def setUp(self):
        source = (Path(__file__).resolve().parents[1] /
                  "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").read_text()
        ddl = source.split("CREATE TABLE IF NOT EXISTS $TABLE", 1)[1].split('"""', 1)[0]
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.execute("CREATE TABLE trades " + ddl)
        self.indexes = [stmt.replace("$TABLE", "trades") for stmt in
                        re.findall(r'"(CREATE INDEX IF NOT EXISTS [^"]+)"', source)]
        for stmt in self.indexes:
            self.db.execute(stmt)
        section = source.split("fun liveBuyBackfillsNeedingEconomicRecovery9644", 1)[1].split("fun getAllTradesFromDb", 1)[0]
        self.read, self.stamp = re.findall(r'"(side = [^"]+)"', section)
        self.order = re.search(r'"([^"]+)", bounded.toString', section)[1]
        self.args = ("BUY", "live", "LIVE_BUY_JOURNAL_BACKFILL_7948")
        for i in range(19):
            self.db.execute("INSERT INTO trades(ts,side,mode,reason,position_id,sig,mint) VALUES(10,?,?,?,?,?,?)",
                            (*self.args, str(i), f"S{i}" if i else "S", "M"))

    def test_unresolved_page_and_new_arrivals(self):
        before = 2**63 - 1
        seen = []
        for _ in range(3):
            ids = [r[0] for r in self.db.execute(
                f"SELECT id FROM trades WHERE {self.read} ORDER BY {self.order} LIMIT 8",
                (*self.args, before))]
            seen.extend(ids)
            before = ids[-1]
            self.db.execute("INSERT INTO trades(ts,side,mode,reason,position_id,sig,mint) VALUES(11,?,?,?,'new','S','M')", self.args)
        self.assertEqual(seen, list(range(19, 0, -1)))

    def test_exact_update_and_duplicate(self):
        def stamp(*identity):
            return self.db.execute(f"UPDATE trades SET economic_event_id='buy_live_tx_S' WHERE {self.stamp}",
                                   (*self.args, *identity)).rowcount
        self.db.execute("""UPDATE trades SET trading_mode='CORE',entry_ts_ms=10,proof_state='LIVE_SIG_CONFIRMED',entry_raw_qty='9007199254740993',
                         token_decimals=6,entry_decimals=6,entry_cost_sol=0.050603087,sol=0.050603087 WHERE id=1""")
        good = ["0", "S", "1", "M", "10", "CORE", "9007199254740993", "6", "0.050603087"]
        for field, value in (("entry_decimals", 7), ("sol", 0.052321927),
                             ("entry_ts_ms", 0), ("ts", 11), ("proof_state", "LIVE_BALANCE_CONFIRMED"),
                             ("mode", "paper"), ("side", "SELL"), ("reason", "unrelated"),
                             ("entry_raw_qty", "9007199254740992"), ("entry_cost_sol", 0.050603088)):
            with self.subTest(field=field):
                self.db.execute("SAVEPOINT changed")
                self.db.execute(f"UPDATE trades SET {field}=? WHERE id=1", (value,))
                self.assertEqual(stamp(*good), 0)
                self.db.execute("ROLLBACK TO changed")
                self.db.execute("RELEASE changed")
        for i in range(len(good)):
            bad = good.copy()
            bad[i] = "wrong"
            self.assertEqual(stamp(*bad), 0)
        self.db.execute("UPDATE trades SET sig='S' WHERE id=2")
        self.assertEqual(stamp(*good), 0)
        self.db.execute("UPDATE trades SET sig='S2', economic_event_id='buy_live_tx_S' WHERE id=2")
        self.assertEqual(stamp(*good), 0)
        self.db.execute("UPDATE trades SET economic_event_id='' WHERE id=2")
        self.assertEqual(stamp(*good), 1)
        self.assertEqual(stamp(*good), 0)

    def test_scan_budget_for_sparse_history(self):
        self.db.executemany("INSERT INTO trades(ts,side,mode) VALUES(?, 'BUY', 'paper')",
                            ((i,) for i in range(100000)))
        q = f"SELECT id FROM trades WHERE {self.read} ORDER BY {self.order} LIMIT 8"
        args = (*self.args, 2**63-1)
        def run():
            steps = [0]
            def tick():
                steps[0] += 1
                return 0
            self.db.set_progress_handler(tick, 1)
            rows = self.db.execute(q, args).fetchall()
            self.db.set_progress_handler(None, 0)
            return rows, steps[0]
        indexed, seeks = run()
        self.db.execute("DROP INDEX idx_buy_recovery")
        original, scans = run()
        self.assertEqual(original, indexed)
        self.assertLess(seeks, 500)
        self.assertGreater(scans, 100000)
        self.measurement = (scans, seeks)
