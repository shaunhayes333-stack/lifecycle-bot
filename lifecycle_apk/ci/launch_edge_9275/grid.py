import pickle,numpy as np,itertools,time
exec(open('run17/sim.py').read())
meta,O,H,L,C,V=pickle.load(open('run17/mat.pkl','rb'))
lanes=('EXPRESS','SHITCOIN','MOONSHOT','CORE','PROJECT_SNIPER')
idx=np.array([i for i,x in enumerate(meta) if x[2] and x[1] in lanes])
o,h,l,c,v=O[idx],H[idx],L[idx],C[idx],V[idx]
t=np.array([meta[i][3] for i in idx]); med=np.median(t); first=t<med
lane=np.array([meta[i][1] for i in idx])
res=[]
SL=[0.08,0.12,0.15,0.20,0.30,0.40,0.60,0.99]; ARM=[0.15,0.30,0.50,1.0,3.0]; GIVE=[0.10,0.20,0.30,0.40,0.50]
HOLD=[30,90,180,360]; LAD=[(None,0),(0.5,0.5),(1.0,0.5),(1.0,0.33),(0.3,1.0)]
for sl,arm,give,hb,(tp,fr) in itertools.product(SL,ARM,GIVE,HOLD,LAD):
    r=sim(o,h,l,c,v,sl,arm,give,hb,tp,fr)
    res.append(((sl,arm,give,hb,tp,fr),r.mean(),r[first].mean(),r[~first].mean(),{ln:r[lane==ln].mean() for ln in lanes}, np.median(r), (r>0).mean()))
pickle.dump(res,open('run17/grid.pkl','wb'))
res.sort(key=lambda x:-min(x[2],x[3]))
for x in res[:25]: print(x[0],'all %+.2f h1 %+.2f h2 %+.2f'%x[1:4],' '.join('%s %+.1f'%(k[:4],v) for k,v in x[4].items()),'med %+.1f win %.2f'%(x[5],x[6]))
