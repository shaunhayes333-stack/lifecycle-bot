# V5.0.9265 backtest (DATA_MAP section 370). Inputs: run13/all.pkl (launch paths) and run13/truth.pkl (edge decisions joined to their true paths, 22 Nov - 4 Dec).
import pickle,math,datetime,collections,statistics as st
paths,facts,picks,crosses,tails=pickle.load(open('run13/all.pkl','rb'))
T=pickle.load(open('run13/truth.pkl','rb'))
def series(m):
    b,bs,bars=paths[m]; out=[(x[0],x[1],x[2],x[3],x[4]) for x in bars]
    if m in tails:
        last=out[-1][0] if out else 0
        out+=[(x[0],x[1],x[2],x[3],x[4]) for x in tails[m][2] if x[0]>last]
    return out
def sim(bars,i0,entry,stop=0.15,arm=0.25,give=0.15,maxSec=1800,delay=1):
    pk=entry; t0=bars[i0][0]; J=len(bars)
    for j in range(i0+1,J):
        s,o,h,l,c=bars[j]
        if s-t0>maxSec: return bars[j-1][4]/entry-1
        trig=None
        if pk/entry-1<arm:
            if l<=entry*(1-stop): trig=entry*(1-stop)
        elif l<=pk*(1-give): trig=pk*(1-give)
        if trig is not None:
            k=min(J-1,j+delay); return (bars[k][1] if k>j else bars[k][4])/entry-1
        pk=max(pk,h)
    return bars[-1][4]/entry-1
ser={}
res=collections.defaultdict(lambda: collections.defaultdict(list))
for r in T:
    m=r['mint']
    if m not in ser: ser[m]=series(m)
    b=ser[m]; i0=r['i0']; e=r['entry']
    d=datetime.datetime.utcfromtimestamp(r['t']/1000+36000).strftime('%m-%d')
    g='admitted' if r['admitted'] else 'refused'
    res[(g,'now')][d].append(sim(b,i0,e)*100-3)
    for dip in (0.05,0.10,0.15):
        for W in (120,300):
            t0=b[i0][0]; got=None
            for j in range(i0+1,len(b)):
                if b[j][0]-t0>W: break
                if b[j][3]<=e*(1-dip):
                    k=min(len(b)-1,j+1); fill=max(b[k][1],e*(1-dip)) if k>j else e*(1-dip)  # 10 s later at next open, never better than the line
                    got=(k,fill); break
            key=(g,f'dip{int(dip*100)} in {W}s')
            if got: res[key][d].append(sim(b,got[0],got[1])*100-3)
            else: res[key][d].append(None)
for k in sorted(res):
    allv=[x for v in res[k].values() for x in v]; tr=[x for x in allv if x is not None]
    per=[ (x if x is not None else 0.0) for x in allv]
    se=st.pstdev(tr)/math.sqrt(len(tr)) if len(tr)>1 else 0
    days=sorted(res[k]); dm=[]
    for dd in days:
        t=[x for x in res[k][dd] if x is not None]
        if len(t)>=30: dm.append(st.mean(t))
    print(f'{k[0]:9s} {k[1]:14s} traded {len(tr):6d}/{len(allv):6d}  per-trade {st.mean(tr):+6.2f} +-{se:.2f}  per-decision {st.mean(per):+6.2f}  days>0 {sum(1 for x in dm if x>0)}/{len(dm)}')
