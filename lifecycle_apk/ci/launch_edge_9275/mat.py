# Dense 10 s matrices of every lane's first decision per coin (passed and refused), entry 10 s after the decision (median live buy 9.3 s)
import pickle,numpy as np,collections,datetime
exec(open('run16/grade.py').read().split("rows=pickle.load")[0])
rows=pickle.load(open('run16/rows.pkl','rb'))
DELAY=10; H=360
first={}
for m,lane,t,adm,r in sorted(rows,key=lambda x:x[2]):
    if lane is None: continue
    passed = bool(adm) and r.startswith('NATIVE_READY')
    k=(m,lane,passed)
    if k not in first: first[k]=(t,r)
meta=[];O=[];Hh=[];L=[];C=[];V=[]
for (m,lane,passed),(t,r) in first.items():
    if m not in P: continue
    b,bars=P[m]; sec=(t-b)/1000.0
    if sec<0 or sec>3600-120: continue
    s0=int((sec+DELAY)//10*10+10)   # first full bar starting after decision+delay
    dense={int(x[0]):x for x in bars}
    # price at entry: open of first traded bar at/after s0, else last close before
    prev=None
    for x in bars:
        if x[0]<s0: prev=x[4]
    o=np.full(H,np.nan);h=np.full(H,np.nan);l=np.full(H,np.nan);c=np.full(H,np.nan);v=np.zeros(H,bool)
    last=prev
    for j in range(H):
        s=s0+10*j
        if s>=3600: break
        x=dense.get(s)
        if x is not None:
            o[j],h[j],l[j],c[j]=x[1],x[2],x[3],x[4]; last=x[4]
        elif last is not None:
            o[j]=h[j]=l[j]=c[j]=last
        v[j]=last is not None
    if not (o[0]>0): continue
    meta.append((m,lane,passed,t,r,sec)); O.append(o);Hh.append(h);L.append(l);C.append(c);V.append(v)
O=np.array(O);Hh=np.array(Hh);L=np.array(L);C=np.array(C);V=np.array(V)
pickle.dump((meta,O,Hh,L,C,V),open('run17/mat.pkl','wb'),protocol=4)
print(len(meta),collections.Counter((x[1],x[2]) for x in meta).most_common(30))
