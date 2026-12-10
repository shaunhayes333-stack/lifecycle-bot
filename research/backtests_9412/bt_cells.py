# Backtest cells: every lane decision (admitted or not) grouped by lane x setup x mcap band x liq band; first decision per (mint,lane).
import json, sys, zipfile, collections, math, datetime
z=zipfile.ZipFile(sys.argv[1]); H=int(sys.argv[2]); f=z.open('files/edge_research_8877.jsonl')
def band(v, edges):
    if v is None: return 'NA'
    for e in edges:
        if v < e: return f"<{e//1000}k"
    return f">={edges[-1]//1000}k"
seen=set(); g=collections.defaultdict(list)
for raw in f:
    try: o=json.loads(raw)
    except: continue
    if o.get('horizonMs')!=H or o.get('quality9043')!='PRICED' or o.get('net') is None: continue
    k=(o['mint'],o['lane'])
    if k in seen: continue
    seen.add(k)
    rp=o.get('runnerPath9049') or {}; fs=rp.get('firstStopMs'); ft=rp.get('firstTargetMs') or []
    tp=lambda i: (i<len(ft) and ft[i] is not None and (fs is None or ft[i]<fs))
    mk='PUMP' if str(o.get('mkt9107','')).startswith('PUMP') else 'OTHER'
    cell=(o['lane'], mk, o.get('setup') or 'NONE', band(o.get('mcap'),[5000,10000,20000,50000,100000,500000]), band(o.get('liq'),[2000,10000,50000,100000]))
    day=datetime.datetime.fromtimestamp(o['t']/1000, datetime.timezone.utc).strftime('%d')
    g[cell].append((o['net'], tp(2), tp(0), day, o.get('cost') or 0, o.get('admitted')))
out=[]
for c,v in g.items():
    n=len(v)
    if n<40: continue
    x=[r[0] for r in v]; m=sum(x)/n; se=math.sqrt(sum((a-m)**2 for a in x)/(n-1))/math.sqrt(n)
    sim=[30.0 if r[2] else max(r[0],-40-r[4]) for r in v]; ms=sum(sim)/n; ses=math.sqrt(sum((a-ms)**2 for a in sim)/(n-1))/math.sqrt(n)
    days=collections.defaultdict(list)
    for r in v: days[r[3]].append(r[0])
    dpos=sum(1 for a in days.values() if len(a)>=10 and sum(a)/len(a)>0); dn=sum(1 for a in days.values() if len(a)>=10)
    out.append((m-se, c, n, m, se, ms, ses, sum(r[1] for r in v), dpos, dn, sum(1 for r in v if r[5])))
out.sort(reverse=True)
print(f"H={H/3.6e6:.0f}h cells n>=40 ranked by mean-SE (endpoint net); sim=TP30/SL40 ordered; 2x=reached +100 before stop40; days positive/with n>=10; adm=admitted rows")
for t in out[:30]: print(f"{t[0]:+6.1f} {t[1]} n={t[2]} net={t[3]:+.1f}±{t[4]:.1f} sim30={t[5]:+.1f}±{t[6]:.1f} 2x={t[7]} days+={t[8]}/{t[9]} adm={t[10]}")
print('cells', len(out), 'positive mean-SE', sum(1 for t in out if t[0]>0))
