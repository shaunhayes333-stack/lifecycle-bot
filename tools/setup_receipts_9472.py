"""Read permanent coin grade exports into exact, disk-backed context receipts. No trading authority."""
import argparse
import csv
import gzip
import json
import math
import sqlite3
import tempfile
from pathlib import Path

COLUMNS = 'mint mode lane setup horizon design basis dimension zone decision_ms observed_ms witness_ms managed_net file_index line_no'.split()
INDEX = ','.join(COLUMNS[:9])
SCHEMA = f"""CREATE TABLE cases9472 (
 mint TEXT COLLATE BINARY, mode TEXT, lane TEXT, setup TEXT, horizon INTEGER,
 design TEXT, basis TEXT, dimension TEXT, zone TEXT, decision_ms INTEGER,
 observed_ms INTEGER, witness_ms INTEGER, managed_net REAL, file_index INTEGER, line_no INTEGER);
 CREATE INDEX exact9472 ON cases9472 ({INDEX},decision_ms,observed_ms,file_index,line_no)"""
QUERY = f"""SELECT *,row_number() OVER (
 PARTITION BY {INDEX} ORDER BY decision_ms,observed_ms,file_index,line_no) AS occurrence
 FROM cases9472 ORDER BY {INDEX},decision_ms,observed_ms,file_index,line_no"""


def project(event, source, line):
    if event.get('kind') != 'HORIZON':
        return
    detail = event['detail']
    context = detail.get('setupContext9472')
    if not context:
        return
    at, observed = event['at_ms'], event['observed_ms']
    identity = [event[k] for k in COLUMNS[:4]]
    if not all(isinstance(x, str) and x.strip() for x in identity) or not 0 < at <= observed:
        raise ValueError('invalid asset, decision or observation')
    horizon = int(event['event_id'])
    exit_row = detail.get('laneExit9077') or {}
    witness = exit_row.get('witnessMs9308')
    value = exit_row.get('net')
    valid = (context.get('managed') is True and detail.get('validManaged9308') is True
             and exit_row.get('design') == context['design']
             and exit_row.get('pathBasis9308') == context['basis']
             and isinstance(witness, int) and at <= witness <= observed
             and type(value) in (float, int) and math.isfinite(value))
    for dimension, zone in context['fields'].items():
        if dimension not in ('cap', 'liq', 'age', 'style'):
            raise ValueError('unknown dimension')
        yield (*identity, horizon, context['design'], context['basis'], dimension, str(zone),
               at, observed, witness, value if valid else None, source, line)


def write(inputs, output):
    with tempfile.TemporaryDirectory() as tmp, sqlite3.connect(str(Path(tmp) / 'events.sqlite')) as db:
        db.executescript('PRAGMA cache_size=-4096; PRAGMA temp_store=FILE;' + SCHEMA)
        for i, path in enumerate(inputs, 1):
            with (gzip.open if str(path).endswith('.gz') else open)(path, 'rt', encoding='utf-8') as data:
                for n, raw in enumerate(data, 1):
                    try:
                        db.executemany('INSERT INTO cases9472 VALUES (' + ','.join('?' * len(COLUMNS)) + ')',
                                       project(json.loads(raw), i, n))
                    except Exception as error:
                        raise ValueError(f'{path} line {n}') from error
        with open(output, 'x', newline='', encoding='utf-8') as dest:
            writer = csv.writer(dest)
            writer.writerow(COLUMNS + ['occurrence'])
            writer.writerows(db.execute(QUERY))


if __name__ == '__main__':
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('output')
    args.add_argument('inputs', nargs='+')
    options = args.parse_args()
    write(options.inputs, options.output)
