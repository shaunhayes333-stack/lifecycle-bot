"""Exercise the Android label-recovery SQL against SQLite, using the old trade schema."""
from pathlib import Path
import re
import sqlite3
import unittest


class LabelRecoveryTest(unittest.TestCase):
    def setUp(self):
        source = Path(__file__).resolve().parents[1] / 'app/src/main/kotlin/com/lifecyclebot/engine/truth'
        self.sql = dict(re.findall(r'const val (\w+) = "([^"]+)"', (source / 'LabelRecovery9492.kt').read_text()))
        self.db = sqlite3.connect(':memory:')
        self.addCleanup(self.db.close)
        self.db.executescript('''
            CREATE TABLE trade(m TEXT,t INTEGER,s TEXT,side INTEGER,p REAL,v REAL,r INTEGER,src TEXT,w TEXT,
                venue TEXT,history_only INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(m,s,side));
            CREATE INDEX trade_time ON trade(m,t);
        ''')
        self.db.execute(self.sql['CREATE'])
        self.db.execute(self.sql['CREATE'])

    def test_old_data_still_available_and_cutoff_excludes_new_rows(self):
        for mint, event, received, sig, venue, history, price in (
                ('b',101,102,'other','curve',0,10),
                ('a',100,110,'pre','curve',0,1),
                ('a',101,102,'history','curve',1,1),
                ('a',102,101,'premature','curve',0,1),
                ('a',103,103,'no_venue','',0,1),
                ('a',104,104,'zero','curve',0,0),
                ('a',105,30200,'late','curve',0,1),
                ('a',106,120,'first','curve',0,2),
                ('a',107,115,'sooner','curve',0,3)):
            self.db.execute('INSERT INTO trade(m,t,r,s,venue,history_only,p,side) VALUES(?,?,?,?,?,?,?,1)',
                            (mint, event, received, sig, venue, history, price))

        def read(last_row, end):
            return self.db.execute(self.sql['PRINT'], ('a','100',str(end),str(last_row),str(end))).fetchone()

        self.assertIsNone(read(7,60100))
        self.assertIsNone(read(9,114))
        self.assertEqual(read(8,60100)[4], 'first')
        self.assertEqual(read(9,60100)[4], 'sooner')
        self.assertEqual(self.db.execute('SELECT count(*) FROM trade').fetchone()[0], 9)

    def test_lanes_modes_admission_and_clocks_stay_separate(self):
        row = ['a',123,'CORE','setup',0,'LIVE','reason','HEAP_CAP',59,110,1.0,108,'SWAP','curve']
        self.db.execute(self.sql['INSERT'],row)
        self.db.execute(self.sql['INSERT'],row)
        for col, v in [(0,'b'),(1,122),(2,'CYCLIC'),(3,'different'),(4,1),(5,'PAPER'),(6,'stop'),(7,'POST_HOUR_RELEASE'),(9,105)]:
            updated = row.copy()
            updated[col] = v
            self.db.execute(self.sql['INSERT'],updated)
        self.assertEqual(len(self.db.execute(self.sql['ROWS'],('100','100','123')).fetchall()),10)
        self.assertEqual(len(self.db.execute(self.sql['ROWS'],('2','100','123')).fetchall()),2)
        self.assertEqual(len(self.db.execute(self.sql['ROWS'],('100','100','122')).fetchall()),1)


if __name__ == '__main__':
    unittest.main()
