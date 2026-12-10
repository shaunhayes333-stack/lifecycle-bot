import json, sys, zipfile, collections
z=zipfile.ZipFile(sys.argv[1]); f=z.open('files/edge_research_8877.jsonl')
c=collections.Counter(); cell=collections.Counter(); seen=set()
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
    c[('all',own)]+=1
    if str(o.get('mkt9107','')).startswith('PUMP') and (o.get('mcap') or 0)<5000 and 2000<=(o.get('liq') or 0)<10000:
        cell[('cell',own)]+=1
        cell[('cellnet_own' if own else 'cellnet_other')]+=o['net']
print(c); print(cell)
