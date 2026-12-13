"""The real launch-read query against SQLite including the old, receipt-free shape."""
import re
import sqlite3
import unittest
from pathlib import Path


class RunnerClockQuery(unittest.TestCase):
    def setUp(self):
        src = (Path(__file__).resolve().parents[1] /
               'app/src/main/kotlin/com/lifecyclebot/engine/truth/RunnerClock9494.kt').read_text()
        self.births = re.search(r'const val BIRTHS = "([^"]+)"', src).group(1)
        self.query = re.search('const val WITH_CROSS = """(.*?)"""\\n    const val RATES', src, re.S).group(1)
        self.query = self.query.replace('""" + BIRTHS + """', self.births)
        self.db = sqlite3.connect(':memory:')
        self.addCleanup(self.db.close)
        self.db.executescript("""
          CREATE TABLE birth(m TEXT,b INTEGER,PRIMARY KEY(m,b));
          CREATE TABLE trade(m TEXT,t INTEGER,s TEXT,side INTEGER,p REAL,r INTEGER,history_only INTEGER,
                             PRIMARY KEY(m,s,side));
          CREATE INDEX trade_time ON trade(m,t);
          CREATE TABLE runner_cross_9050(m TEXT,b INTEGER,t INTEGER,r INTEGER,p REAL,sol_usd REAL,x TEXT,PRIMARY KEY(m,b));
          INSERT INTO birth VALUES('mint',100),('mint',120),('other',125),('old',4);
          INSERT INTO runner_cross_9050 VALUES('mint',120,200,201,0.001,60,'0|1|NaN');
          INSERT INTO trade VALUES('mint',200,'sig1',1,0.001,201,0);
        """)

    def read(self, q=None):
        return self.db.execute(q or self.query, ('50', '20')).fetchall()

    def test_one_absolute_event_with_two_birth_estimates(self):
        rows = self.read()
        self.assertEqual([x[:2] for x in rows], self.read(self.births))
        self.assertEqual(rows[1][1:6], (100, 1, 120, 200, 201))
        self.assertEqual(rows[1][-1], 1)
        self.assertIsNone(rows[0][2])
        self.db.execute('DROP TABLE runner_cross_9050')
        self.assertEqual(self.read(self.births), [('other',125), ('mint',100)])

    def test_signed_print_is_scoped_by_mint_price_event_receipt_and_backfill(self):
        for expr in ("s=' '", "m='other'", 'p=0.002', 't=199', 'r=202', 'history_only=1'):
            with self.subTest(expr=expr):
                self.db.execute('SAVEPOINT same')
                self.db.execute('UPDATE trade SET '+expr)
                self.assertEqual(self.read()[1][-1], 0)
                self.db.execute('ROLLBACK TO same')
                self.db.execute('RELEASE same')

    def test_ambiguous_signatures_and_crosses_are_visible(self):
        self.db.execute("INSERT INTO trade VALUES('mint',200,'sig2',1,0.001,201,0)")
        self.assertEqual(self.read()[1][-1], 2)
        self.db.execute("INSERT INTO runner_cross_9050 VALUES('mint',100,200,201,0.001,60,'0|1|NaN')")
        self.assertEqual(self.read()[1][2], 2)
        self.assertEqual(self.read()[1][-1], 0)


if __name__ == '__main__':
    unittest.main()
