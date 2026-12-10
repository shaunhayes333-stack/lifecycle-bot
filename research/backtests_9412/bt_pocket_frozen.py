import json, sys, zipfile, collections, math
z=zipfile.ZipFile(sys.argv[1]); f=z.open('files/edge_research_8877.jsonl')
def frozen(o):
    g,p,m=o.get('gross'),o.get('peakPct'),o.get('minPct')
    return g is not None and p is not None and p>10 and abs(g-p)<1 and not (m is not None and m< -0.5)
res=collections.defaultdict(list); seen=set()
for raw in f:
    try: o=json.loads(raw)
    except: continue
    if o.get('quality9043')!='PRICED' or o.get('net') is None: continue
    if (o.get('reason') or '').startswith('LATE_READ_8884:'): continue
    lane=o.get('lane'); H=o.get('horizonMs'); liq=o.get('liq') or 0
    if lane not in ('CORE','CYCLIC','MOONSHOT','EXPRESS','SHITCOIN') : continue
    k=(o['mint'],lane,H)
    if k in seen: continue
    seen.add(k)
    zone = '20-100k' if 20000<=liq<100000 else ('10-50k' if 10000<=liq<50000 else 'other')
    res[(lane,H//3600000,zone)].append((o['net'], frozen(o)))
def st(x):
    n=len(x)
    if n<2: return f"n={n}"
    m=sum(x)/n; se=math.sqrt(sum((a-m)**2 for a in x)/(n-1))/math.sqrt(n); return f"n={n} {m:+.1f}±{se:.1f}"
for k in sorted(res):
    if k[2]=='other': continue
    a=res[k]; allx=[r[0] for r in a]; nof=[r[0] for r in a if not r[1]]; fz=[r[0] for r in a if r[1]]
    print(k, 'all', st(allx), '| without frozen', st(nof), '| frozen', st(fz))
