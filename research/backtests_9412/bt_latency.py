import json, sys, collections, math
rows=[json.loads(l) for l in open(sys.argv[1])]
buys={}; out=[]
for r in sorted(rows, key=lambda r:r.get('callMs',0)):
    if r['side']=='BUY':
        buys[r['mint']]=r
    elif r['side']=='SELL' and r['mint'] in buys:
        b=buys.pop(r['mint'])
        if not (b.get('px') and r.get('px')): continue
        ret=(r['px']/b['px']-1)*100
        hf=(b['confirmMs']-b['heardMs'])/1000 if b.get('heardMs') else None
        df=(b['confirmMs']-b['decidedMs'])/1000 if b.get('decidedMs') else None
        out.append((hf,df,ret,b['reason'],b['mint'].endswith('pump')))
print('pairs',len(out))
def st(x):
    n=len(x); 
    if n<2: return f'n={n}'
    m=sum(x)/n; se=math.sqrt(sum((a-m)**2 for a in x)/(n-1))/math.sqrt(n); return f'n={n} {m:+.1f}±{se:.1f} win={sum(1 for a in x if a>0)}'
for name,idx,edges in (('heard->fill',0,[20,45,90,300,1e9]),('decided->fill',1,[5,10,20,60,1e9])):
    print(name)
    lo=0
    for e in edges:
        x=[o[2] for o in out if o[idx] is not None and lo<=o[idx]<e]
        print(f'  [{lo:.0f},{e:.0f})s', st(x)); lo=e
print('pump only heard->fill')
lo=0
for e in [20,45,90,300,1e9]:
    x=[o[2] for o in out if o[0] is not None and o[4] and lo<=o[0]<e]; print(f'  [{lo:.0f},{e:.0f})s', st(x)); lo=e
