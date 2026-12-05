import pickle,numpy as np,math,collections
exec(open('run17/sim.py').read())
meta,O,H,L,C,V=pickle.load(open('run17/mat.pkl','rb'))
paths,facts,picks,crosses,tails=pickle.load(open('run13/all.pkl','rb'))
P={}
exec(open('run16/grade.py').read().split("rows=pickle.load")[0].replace("paths,facts,picks,crosses,tails=pickle.load(open('run13/all.pkl','rb'))",""))
# earliest decision row per mint (any lane), and whether any lane passed it at that or later
first={}; passedAny=collections.defaultdict(bool)
for i,x in enumerate(meta):
    m=x[0]
    if x[2] and x[1] in ('EXPRESS','SHITCOIN','MOONSHOT','CORE','PROJECT_SNIPER'): passedAny[m]=True
    if m not in first or x[3]<meta[first[m]][3]: first[m]=i
idx=np.array(sorted(first.values(),key=lambda i:meta[i][3]))
F=[];names=None
for i in idx:
    m,lane,passed,t,r,sec=meta[i]
    b,bars=P[m]
    pre=[x for x in bars if x[0]+10<=sec]
    if not pre: F.append(None); continue
    p0=pre[0][1]; pn=pre[-1][4]; hi=max(x[2] for x in pre); lo=min(x[3] for x in pre)
    def win(w):
        z=[x for x in pre if x[0]>=sec-w]
        return (sum(x[5] for x in z),sum(x[6] for x in z),sum(x[7] for x in z),sum(x[8] for x in z),(z[-1][4]/z[0][1]-1) if z and z[0][1]>0 else 0.0)
    b30=win(30); b60=win(60); ball=win(1e9)
    fx=facts.get(m,{}).get('cuts',{}); cut=None
    for c in ('60','30','15'):
        if c in fx and int(c)<=sec: cut=fx[c]; break
    d=dict(age=sec,logp=math.log10(pn) if pn>0 else -12,gain=math.log(pn/p0) if p0>0 and pn>0 else 0,ddHi=pn/hi-1 if hi>0 else 0,upLo=pn/lo-1 if lo>0 else 0,
        nb=len(pre),rate=len(pre)/max(sec,10)*10,
        buys=ball[0],sells=ball[1],bsol=ball[2],ssol=ball[3],net=ball[2]-ball[3],bsr=ball[2]/(ball[2]+ball[3]+1e-9),
        b60=b60[0],s60=b60[1],bsol60=b60[2],ssol60=b60[3],net60=b60[2]-b60[3],r60=b60[4],bsr60=b60[2]/(b60[2]+b60[3]+1e-9),
        b30=b30[0],s30=b30[1],net30=b30[2]-b30[3],r30=b30[4],
        maxSellBar=max(x[8] for x in pre),maxBuyBar=max(x[7] for x in pre),
        top1=cut.get('top1Pct',np.nan) if cut else np.nan,top5=cut.get('top5Pct',np.nan) if cut else np.nan,bundle=cut.get('bundlePct',np.nan) if cut else np.nan,
        sniper=cut.get('sniperPct',np.nan) if cut else np.nan,uniq=cut.get('uniqueBuyers',np.nan) if cut else np.nan,
        devRun=facts.get(m,{}).get('devPriorRunners',np.nan),devDump=facts.get(m,{}).get('devPriorDumps',np.nan),devN=facts.get(m,{}).get('devPriorLaunches',np.nan))
    if names is None: names=list(d)
    F.append([d[k] for k in names])
ok=np.array([f is not None for f in F]); idx=idx[ok]; X=np.array([f for f in F if f is not None],float)
y=sim(O[idx],H[idx],L[idx],C[idx],V[idx],0.08,0.5,0.4,360,None,0,cost=3.2)
t=np.array([meta[i][3] for i in idx]); pa=np.array([passedAny[meta[i][0]] for i in idx])
pickle.dump((names,X,y,t,pa,idx),open('run17/feat.pkl','wb'))
print(X.shape, 'all mean %+.2f'%y.mean(), 'passed-any mean %+.2f n%d'%(y[pa].mean(),pa.sum()))
