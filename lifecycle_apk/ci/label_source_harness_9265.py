# V5.0.9265 backtest (DATA_MAP section 370). Inputs: run13/all.pkl (launch paths) and run13/truth.pkl (edge decisions joined to their true paths, 22 Nov - 4 Dec).
import pickle,math,datetime,collections,random
import numpy as np
paths,facts,picks,crosses,tails=pickle.load(open('run13/all.pkl','rb'))
T=pickle.load(open('run13/truth.pkl','rb'))
COST=3.0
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
F=['liq','mcap','age','chg5m','chg1h','bp','top','txVel','v3','cost']
def fx(r):
    v=[]
    for k in F:
        x=r.get(k)
        x=0.0 if x is None or not isinstance(x,(int,float)) or not math.isfinite(x) else float(x)
        v.append(math.copysign(math.log1p(abs(x)),x))
        v.append(1.0 if r.get(k) is None else 0.0)
    v.append(1.0 if r.get('admitted') else 0.0)
    return v
ser={}; X=[];ys=[];yt=[];day=[];adm=[];pred=[]
for r in T:
    m=r['mint']
    if r.get('net') is None or not math.isfinite(r['net']): continue
    if m not in ser: ser[m]=series(m)
    tp=sim(ser[m],r['i0'],r['entry'])*100-COST
    X.append(fx(r)); ys.append(r['net']); yt.append(tp)
    day.append(datetime.datetime.utcfromtimestamp(r['t']/1000+36000).strftime('%m-%d')); adm.append(bool(r['admitted'])); pred.append(r.get('pred'))
X=np.array(X); ys=np.array(ys); yt=np.array(yt)
print('n',len(X),'days',sorted(collections.Counter(day).items()))
def tl(y): return np.sign(y)*np.log1p(np.abs(y)/100.0)   # learner's ln(1+net) shape, sign-safe
def ridge(Xtr,y,lam=5.0):
    mu=Xtr.mean(0); sd=Xtr.std(0)+1e-9; Z=(Xtr-mu)/sd; Z=np.c_[Z,np.ones(len(Z))]
    w=np.linalg.solve(Z.T@Z+lam*np.eye(Z.shape[1]),Z.T@y); return lambda Q: np.c_[(Q-mu)/sd,np.ones(len(Q))]@w
def rankic(a,b):
    ra=np.argsort(np.argsort(a)); rb=np.argsort(np.argsort(b)); return np.corrcoef(ra,rb)[0,1]
days=sorted(set(day)); day=np.array(day)
out=collections.defaultdict(list)
# walk forward: train on all earlier days, test on the next day
for i in range(3,len(days)):
    tr=np.isin(day,days[:i]); te=day==days[i]
    if te.sum()<300: continue
    for name,y in (('sampled',ys),('truepath',yt)):
        f=ridge(X[tr],tl(y[tr])); p=f(X[te])
        real=yt[te]
        q=np.quantile(p,0.8); top=real[p>=q]; pos=real[p>=0]; neg=real[p<0]
        out[name].append((days[i],te.sum(),rankic(p,real),top.mean(),real.mean(),pos.mean() if len(pos) else float('nan'),len(pos),neg.mean() if len(neg) else float('nan')))
for name,v in out.items():
    print('==',name,'(scored on the real path, R10 exit 30 min, 3% cost)')
    for d,n,ic,tm,am,pm,pn,nm in v: print(f'  {d} n{n} IC {ic:+.3f} top20% {tm:+.2f} all {am:+.2f} | forecast>=0 n{pn} {pm:+.2f} vs <0 {nm:+.2f}')
    ics=[x[2] for x in v]; lift=[x[3]-x[4] for x in v]
    print(f'  mean IC {np.mean(ics):+.3f} (+-{np.std(ics)/math.sqrt(len(ics)):.3f}) days IC>0 {sum(1 for x in ics if x>0)}/{len(ics)}; top20% lift {np.mean(lift):+.2f} (+-{np.std(lift)/math.sqrt(len(lift)):.2f}) days>0 {sum(1 for x in lift if x>0)}/{len(lift)}')
# deployed model's own forecast on the real path
pr=np.array([p if isinstance(p,(int,float)) and p is not None and math.isfinite(p) else np.nan for p in pred]); ok=~np.isnan(pr)
print('deployed pred IC on real path', rankic(pr[ok],yt[ok]), 'n',ok.sum())
print('sampled label vs real path: corr',np.corrcoef(ys,yt)[0,1],'mean sampled',ys.mean(),'mean real',yt.mean())
