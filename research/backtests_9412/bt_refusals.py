# Backtest: outcomes of lane decisions by (lane, reason) for pump.fun curve coins, from the bot's own edge_research_8877 rows.
# Per (mint, lane, reason) only the FIRST decision counts (no repeated rows of one coin). Horizon given in argv[2] (ms).
import json, sys, zipfile, collections, math, datetime
z=zipfile.ZipFile(sys.argv[1]); H=int(sys.argv[2]); f=z.open('files/edge_research_8877.jsonl')
LAUNCH={'SHITCOIN','MOONSHOT','EXPRESS','PROJECT_SNIPER','MANIPULATED'}
TG=[30,50,100,200,500,1000,25,10000,20000]
seen=set(); groups=collections.defaultdict(list)
def curve(o):
    pc=o.get('precursor9049') or {}
    cv=pc.get('cvProg') if isinstance(pc,dict) else None
    if cv is not None: return 0.0<=cv<1.0
    return o.get('mint','').endswith('pump') and (o.get('liq') or 0)<12000
for raw in f:
    try: o=json.loads(raw)
    except: continue
    if o.get('horizonMs')!=H or o.get('quality9043')!='PRICED' or o.get('net') is None: continue
    if o.get('mkt9107') not in ('PUMP_SOL','PUMP_SOL_NS'): continue
    if not curve(o): continue
    lane=o.get('lane'); r=(o.get('originalReason9043') or o.get('reason') or '').split(':')[0]
    if o.get('admitted'): r='ADMITTED'
    key=(o['mint'],lane,r)
    if key in seen: continue
    seen.add(key)
    rp=o.get('runnerPath9049') or {}
    fs=rp.get('firstStopMs'); ft=rp.get('firstTargetMs') or [None]*9
    def before(i):
        t=ft[i] if i<len(ft) else None
        return t is not None and (fs is None or t<fs)
    day=datetime.datetime.utcfromtimestamp(o['t']/1000).strftime('%m-%d')
    groups[(lane,r)].append((o['net'], before(2), before(4), before(5), day, o.get('cost') or 0))
def stats(rows):
    x=[r[0] for r in rows]; n=len(x); m=sum(x)/n
    sd=math.sqrt(sum((v-m)**2 for v in x)/(n-1)) if n>1 else 0; se=sd/math.sqrt(n) if n>1 else 0
    # ordered TP100 / stop40 simulation on the runner path: +100 net if reached before the stop, else endpoint net (floored at -40-cost)
    sim=[100.0 if r[1] else max(r[0], -40-r[5]) for r in rows]; ms=sum(sim)/n
    sds=math.sqrt(sum((v-ms)**2 for v in sim)/(n-1)) if n>1 else 0
    return n,m,se,sum(r[1] for r in rows),sum(r[2] for r in rows),sum(r[3] for r in rows),ms,sds/math.sqrt(n) if n>1 else 0
rows=[]
for (lane,r),v in groups.items():
    if len(v)<15: continue
    n,m,se,x2,x6,x11,ms,ses=stats(v)
    days=collections.defaultdict(list)
    for q in v: days[q[4]].append(q[0])
    rows.append((lane in LAUNCH, lane, r, n, m, se, x2, x6, x11, ms, ses, ' '.join(f"{d}:{len(a)}/{sum(a)/len(a):+.1f}" for d,a in sorted(days.items()))))
rows.sort(key=lambda t:(not t[0], t[1], -t[3]))
print(f"horizon {H/3.6e6:.0f}h; lane reason n meanNet±SE  2x/6x/11x-before-stop40  TP100/SL40 sim mean±SE  day:n/mean")
for t in rows:
    print(f"{t[1]:15s} {t[2][:38]:38s} n={t[3]:5d} net={t[4]:+7.1f}±{t[5]:4.1f} runners2x={t[6]} 6x={t[7]} 11x={t[8]} sim={t[9]:+6.1f}±{t[10]:4.1f} | {t[11]}")
