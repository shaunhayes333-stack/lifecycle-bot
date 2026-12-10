import json, sys, zipfile, collections
z=zipfile.ZipFile(sys.argv[1]); f=z.open('files/edge_research_8877.jsonl')
c=collections.Counter(); gaps=collections.defaultdict(list); seen=set()
for raw in f:
    try: o=json.loads(raw)
    except: continue
    if o.get('horizonMs')!=3600000 or o.get('quality9043')!='PRICED' or o.get('net') is None: continue
    k=(o['mint'],o['lane'])
    if k in seen: continue
    seen.add(k)
    g=o.get('gross'); pk=o.get('peakPct')
    own = g is not None and pk is not None and abs(g-pk)<1e-6 and g>0
    rp=o.get('runnerPath9049') or {}
    rr=(o.get('readReason9043') or o.get('reason') or '')
    src='JUP' if rr.startswith('JUP') else ('LATE' if 'LATE' in rr else ('LOST' if 'LOSTMARK' in rr else 'OK'))
    c[(own,src,rp.get('kind'))]+=1
    eg=rp.get('endGapMs')
    if eg is not None: gaps[own].append(eg/60000)
for k,v in sorted(c.items(), key=lambda kv:-kv[1])[:14]: print(k,v)
for own,a in gaps.items():
    a.sort(); print('ownHigh' if own else 'other', 'endGap min p50', a[len(a)//2], 'p90', a[int(len(a)*.9)], 'n', len(a))
