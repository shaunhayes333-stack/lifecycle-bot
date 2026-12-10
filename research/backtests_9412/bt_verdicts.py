import json, sys, zipfile, collections, math
z=zipfile.ZipFile(sys.argv[1]); H=int(sys.argv[2]); f=z.open('files/edge_research_8877.jsonl')
seen=set(); g=collections.defaultdict(list)
for raw in f:
    try: o=json.loads(raw)
    except: continue
    if o.get('horizonMs')!=H or o.get('quality9043')!='PRICED' or o.get('net') is None: continue
    if not str(o.get('mkt9107','')).startswith('PUMP'): continue
    v=(o.get('verdict9075') or 'NONE')
    if v.startswith('REFUSE:NATIVE') or v.startswith('DEFER'): v=v.split(':')[0]+':NATIVE*' if 'NATIVE' in v else v[:40]
    k=(o['mint'],v)
    if k in seen: continue
    seen.add(k)
    rp=o.get('runnerPath9049') or {}; fs=rp.get('firstStopMs'); ft=rp.get('firstTargetMs') or []
    tp=lambda i:(i<len(ft) and ft[i] is not None and (fs is None or ft[i]<fs))
    g[v[:60]].append((o['net'],tp(2),tp(5)))
rows=[]
for v,a in g.items():
    if len(a)<30: continue
    x=[r[0] for r in a]; n=len(x); m=sum(x)/n; se=math.sqrt(sum((q-m)**2 for q in x)/(n-1))/math.sqrt(n)
    rows.append((m-se,v,n,m,se,sum(r[1] for r in a),sum(r[2] for r in a)))
for t in sorted(rows,reverse=True)[:40]: print(f"{t[0]:+6.1f} {t[1][:58]:58s} n={t[2]} net={t[3]:+.1f}±{t[4]:.1f} 2x={t[5]} 11x={t[6]}")
