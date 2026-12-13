import csv
import json
import tempfile
import unittest
from pathlib import Path
from setup_receipts_9472 import write


class ExactReceipts(unittest.TestCase):
    def event(self, mint, at, cap, mode='LIVE', witness=None):
        return dict(mint=mint, lane='EXPRESS', setup='IGNITION', mode=mode, kind='HORIZON',
                    at_ms=at, observed_ms=at+100, event_id='3600000', detail=dict(
                        validManaged9308=True, net=600,
                        setupContext9472=dict(design='a', basis='b', managed=True, fields=dict(cap=cap, age=1)),
                        laneExit9077=dict(design='a', pathBasis9308='b', net=-18, witnessMs9308=witness or at+1)))

    def test_exact_context_and_original_unknown(self):
        with tempfile.TemporaryDirectory() as tmp:
            source, dest = Path(tmp)/'data', Path(tmp)/'out'
            events = [self.event('Aa', 200, 2), self.event('Aa', 100, 1, witness=201),
                      self.event('BB', 100, 1), self.event('Aa', 200, 2, mode='PAPER')]
            source.write_text(''.join(json.dumps(x)+'\n' for x in events))
            write([source], dest)
            with dest.open() as f:
                rows = list(csv.DictReader(f))
            self.assertEqual(len(rows), 8)
            self.assertEqual([(r['mint'],r['dimension'],r['occurrence'],r['managed_net']) for r in rows[:4]],
                             [('Aa','age','1',''), ('Aa','age','2','-18.0'), ('Aa','cap','1',''), ('Aa','cap','1','-18.0')])
            self.assertTrue(all(r['occurrence']=='1' for r in rows[4:]))
