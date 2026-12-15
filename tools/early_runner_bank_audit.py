#!/usr/bin/env python3
"""Read- and replay-evidence audit; never produces orders or a live signal."""
import argparse
import collections
import gzip
import json
import math

LANES = {'MOONSHOT','SHITCOIN','EXPRESS','PROJECT_SNIPER','CORE','MANIPULATED'}
EARLY = {'PRE_IGNITION','IGNITION'}
TERMINAL = {'STOP_OR_TRAIL'}

def n(row, k):
    v = row.get(k)
    return v if isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v) else None

def outcome(r):
    if r.get('tpPathBasis9308') != 'OBSERVED_COMPLETION_9308_V1' or r.get('tpBasis9264') != 'FROM_FILL_9278' or r.get('tpCompletion9308') not in TERMINAL:
        return None
    x = [n(r,k) for k in ('t','tpEntryMs9308','tpQuoteMs9308','tpWitnessMs9308','tpDeadlineMs9308','tpNet9264')]
    if None in x or not x[0] <= x[1] <= x[2] == x[3] <= x[4] or x[1] - x[0] > 60_000:
        return None
    return x[-1]

def classify(v):
    if v is None: return 'unresolved'
    if v < 0: return 'loss'
    if v < 25: return 'below_25'
    if v < 200: return '25_to_below_200'
    return '200_plus'

def audit(rows):
    first = {}
    for r in rows:
        if r.get('lane') not in LANES or r.get('phase') not in EARLY or not (r.get('mint') and n(r,'t') and n(r,'age') is not None and 0 <= r['age'] <= 2):
            continue
        # Pick the first observed decision, independent of outcome or admission.
        mint = r['mint']
        key = (r['t'], r['lane'], r.get('src') or '')
        if mint not in first or key < first[mint][0]:
            first[mint] = (key,r)
    counts = collections.defaultdict(collections.Counter)
    examples = {'200_plus':[], 'peak_200_but_loss':[]}
    for _,r in sorted(first.values(), key=lambda x:x[0]):
        v = outcome(r)
        group = 'admission_flag' if r.get('admitted') is True else 'no_admission_flag'
        counts[group][classify(v)] += 1
        peak = n(r,'tpPeak9264')
        tags = []
        if v is not None and v >= 200: tags.append('200_plus')
        if v is not None and v < 0 and peak is not None and peak >= 200: tags.append('peak_200_but_loss')
        for tag in tags:
            counts[group][tag+'_case_count'] += 1
            if len(examples[tag]) < 8:
                examples[tag].append({k:r.get(k) for k in ('mint','t','lane','phase','age','bp','tapeNetSol','txVel','cost','admitted','tpPeak9264','tpNet9264')})
    return {'first_early_decisions':len(first), 'counts':{k:dict(v) for k,v in counts.items()}, 'examples':examples,
            'note':'Modeled managed-path returns, not paid receipts. Admission flag is not a fill. Unresolved is not a loss; no hindsight replacement of first decision.'}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('gzip_jsonl')
    a=p.parse_args()
    with gzip.open(a.gzip_jsonl, 'rt', encoding='utf-8') as f: print(json.dumps(audit(json.loads(l) for l in f if l.strip()),indent=2))
if __name__ == '__main__': main()
