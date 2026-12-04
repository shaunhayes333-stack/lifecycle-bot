import pickle,math,statistics as st,datetime,collections
paths,facts,picks,crosses,tails=pickle.load(open('run13/all.pkl','rb'))
T=pickle.load(open('run13/truth.pkl','rb'))
COST=3.0
def series(m):
    b,bs,bars=paths[m]; out=[(x[0],x[1],x[2],x[3],x[4]) for x in bars]
    if m in tails:
        last=out[-1][0] if out else 0
        out+=[(x[0],x[1],x[2],x[3],x[4]) for x in tails[m][2] if x[0]>last]
    return out
def sim(bars,i0,entry,stop,arm,give,maxSec,delay=1):
    pk=entry; t0=bars[i0][0]; J=len(bars)
    for j in range(i0+1,J):
        s,o,h,l,c=bars[j]
        if s-t0>maxSec: return bars[j-1][4]/entry-1
        trig=None
        if arm is None or pk/entry-1<arm:
            if l<=entry*(1-stop): trig=entry*(1-stop)
        elif l<=pk*(1-give): trig=pk*(1-give)
        if trig is not None:
            k=min(J-1,j+delay); return (bars[k][1] if k>j else bars[k][4])/entry-1
        pk=max(pk,h)
    return bars[-1][4]/entry-1
V={'R10 stop15 arm25 give15 60m':(0.15,0.25,0.15,3600),
   'R10 shape, 4 h':(0.15,0.25,0.15,14400),
   'peak-capture arm4 give5 (lane)':(0.15,0.04,0.05,3600),
   'arm10 give8':(0.15,0.10,0.08,3600),
   'strict stop4 arm25 give15':(0.04,0.25,0.15,3600),
   'rotation: stop15, out at 10 min':(0.15,None,None,600),
   'stop10 arm15 give10':(0.10,0.15,0.10,3600),
   'stop20 arm40 give20':(0.20,0.40,0.20,3600)}
ser={}
res=collections.defaultdict(list)
for r in T:
    m=r['mint']
    if m not in ser: ser[m]=series(m)
    bars=ser[m]
    d=datetime.datetime.utcfromtimestamp(r['t']/1000+36000).strftime('%m-%d')
    for k,(s,a,g,mx) in V.items():
        res[k].append((r['lane'],d,sim(bars,r['i0'],r['entry'],s,a,g,mx)*100-COST))
base=[x[2] for x in res['R10 stop15 arm25 give15 60m']]
for k,v in res.items():
    x=[t[2] for t in v]; dd=collections.defaultdict(list)
    for l,d,y in v: dd[d].append(y)
    diff=[a-b for a,b in zip(x,base)]
    print(f"{k:34s} n{len(x)} {st.mean(x):+6.2f}±{st.pstdev(x)/math.sqrt(len(x)):.2f}  vsR10 {st.mean(diff):+5.2f}±{st.pstdev(diff)/math.sqrt(len(diff)):.2f}  >=+100 {sum(y>=100 for y in x)}  days+ {sum(st.mean(a)>0 for a in dd.values() if len(a)>50)}/{sum(1 for a in dd.values() if len(a)>50)}")
print("by lane, peak-capture arm4 vs R10:")
bl=collections.defaultdict(lambda:([],[]))
for (l,d,a),(_,_,b) in zip(res['peak-capture arm4 give5 (lane)'],res['R10 stop15 arm25 give15 60m']): bl[l][0].append(a); bl[l][1].append(b)
for l,(A,B) in sorted(bl.items(),key=lambda kv:-len(kv[1][0])):
    if len(A)<300: continue
    dif=[a-b for a,b in zip(A,B)]
    print(f"  {l:16s} n{len(A)} arm4 {st.mean(A):+.2f}  R10 {st.mean(B):+.2f}  diff {st.mean(dif):+.2f}±{st.pstdev(dif)/math.sqrt(len(dif)):.2f}")
