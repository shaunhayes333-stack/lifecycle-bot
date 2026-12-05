import pickle,collections,statistics as st
res,P=pickle.load(open('run17/joined.pkl','rb'))
T=pickle.load(open('run17/live.pkl','rb'))
J={t['pid']:t for t in res}
out=[]
for t in T:
    r=dict(t)
    if t['pid'] in J:
        t=J[t['pid']]; b,bars=P[t['mint']]; s0=t['entrySec']; s1=t['exitSec']
        ib=[x for x in bars if x[0]>=s0-10]
        if ib:
            e=ib[0][4] if ib[0][0]<s0 else ib[0][1]
            dur=[x for x in bars if s0<=x[0]<=s1]
            aft=[x for x in bars if s1<x[0]<=s1+3600]
            if dur and e>0:
                r['mfe']=(max(x[2] for x in dur)/e-1)*100; r['mae']=(min(x[3] for x in dur)/e-1)*100
            xp=[x for x in bars if x[0]<=s1]; xpx=xp[-1][4] if xp else None
            if aft and xpx:
                r['bpk60']=(max(x[2] for x in aft)/xpx-1)*100; r['bend']=(aft[-1][4]/xpx-1)*100
                r['peakFromEntry']=(max(x[2] for x in aft)/e-1)*100
            r['bornAgo']=s0
    out.append(r)
pickle.dump(out,open('run17/trades.pkl','wb'))
def g(r,k,fmt='%+7.1f'): return fmt%r[k] if r.get(k) is not None else '      -'
for r in out:
    if r.get('mfe') is None and r.get('pk60') is None: continue
    pk=r.get('pk60') if r.get('pk60') is not None else r.get('bpk60')
    print(f"{(r['entry']).strftime('%m-%d %H:%M')} {r['lane'][:9]:9s} {r['sym'][:10]:10s} {r['mint'][:8]} hold{r['hold']:6.0f}s pnl{g(r,'pct')} mfe{g(r,'mfe')} mae{g(r,'mae')} afterPk60{('%+7.1f'%pk) if pk is not None else '      -'} {r['reason'][:38]}")
