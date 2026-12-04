# V5.0.9260 — the open-curve harness (DATA_MAP section 365): every launch path, decision moments 10 s .. 5 min, coins that never
# traded again included, fill one bar later, stop 15 / trail 15 from +25, 10 s reaction delay, 3 % cost, one decision per coin.
import pickle,datetime,math,statistics as st,collections
paths,facts,picks,crosses,tails=pickle.load(open(__import__('sys').argv[1],'rb'))
COST=3.0
def day(b): return datetime.datetime.utcfromtimestamp(b/1000+36000).strftime('%m-%d')
def real_sol(capSol):  # pump curve: price ~ vSol^2 / k, start vSol=30 at cap ~27.96 SOL
    return 30*math.sqrt(max(capSol,1e-9)/27.96)-30
def run(bars,i0,stop=0.15,arm=0.25,give=0.15,delay=1):
    e=bars[i0][4]; pk=e; J=len(bars)
    for j in range(i0+1,J):
        o,h,l=bars[j][1],bars[j][2],bars[j][3]; trig=None
        if pk/e-1<arm:
            if l<=e*(1-stop): trig=e*(1-stop)
        elif l<=pk*(1-give): trig=pk*(1-give)
        if trig is not None:
            k=min(J-1,j+delay); return (bars[k][1] if k>j else bars[k][4])/e-1
        pk=max(pk,h)
    return bars[-1][4]/e-1
rows=[]
for m,(birth,bs,bars) in paths.items():
    if bs!=10 or len(bars)<1: continue
    for age in (10,20,30,60,120,300):   # decision moments (s after birth)
        # state at decision: last bar ending <= age
        past=[b for b in bars if b[0]+10<=age]
        if not past: continue
        cap=past[-1][4]*1e9; rs=real_sol(cap)
        prints60=sum(b[5]+b[6] for b in past if b[0]+10>age-60)
        buys60=sum(b[5] for b in past if b[0]+10>age-60)
        nxt=[i for i,b in enumerate(bars) if b[0]>=age+10]   # fill at the close of the bar 10-20 s later
        if not nxt:
            # no print after the decision: filled at the last price, the coin never trades again (exit at the same price)
            net=-COST
        else:
            i0=nxt[0]
            net=run(bars,i0)*100-COST if i0+1<len(bars) else -COST
        rows.append((day(birth),age,rs,prints60,buys60,net,m))
def rep(tag,v):
    if len(v)<30: print(f"  {tag:46s} n{len(v)}"); return
    x=[r[5] for r in v]; d=collections.defaultdict(list)
    for r in v: d[r[0]].append(r[5])
    dm=[st.mean(a) for a in d.values() if len(a)>=20]
    print(f"  {tag:46s} n{len(x):6d} {st.mean(x):+6.2f} ±{st.pstdev(x)/math.sqrt(len(x)):.2f}  days+ {sum(a>0 for a in dm)}/{len(dm)}  >=+100 {sum(a>=100 for a in x)/len(x)*100:.1f}%")

def first(rows, cond):
    seen=set(); out=[]
    for r in sorted(rows,key=lambda r:r[1]):
        if r[6] in seen or not cond(r): continue
        seen.add(r[6]); out.append(r)
    return out
print("one decision per coin (its first moment meeting the condition):")
for k in (3,5,10):
    rep(f"real<0.5 & prints60>={k}", first(rows, lambda r,k=k: r[2]<0.5 and r[3]>=k))
for k in (3,5,10):
    rep(f"real 0.5-3 & prints60>={k}", first(rows, lambda r,k=k: 0.5<=r[2]<3 and r[3]>=k))
rep("real>=3 (passes today)", first(rows, lambda r: r[2]>=3))
rep("real>=3 & prints60>=5", first(rows, lambda r: r[2]>=3 and r[3]>=5))
rep("real<0.5 & prints60==0", first(rows, lambda r: r[2]<0.5 and r[3]==0))
