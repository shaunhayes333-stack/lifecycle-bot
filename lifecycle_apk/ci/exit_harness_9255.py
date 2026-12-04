# V5.0.9255 — the exit harness (DATA_MAP section 360): fair intrabar order (a bar that falls through the trail fills at the trail),
# a 10 s / 20 s reaction delay, first-bar and level picks, day by day. Input: the launch-tape study pickle (paths, facts, picks, crosses, tails).
import pickle,datetime,math,statistics as st
paths,facts,picks,crosses,tails=pickle.load(open(__import__('sys').argv[1],'rb'))
COST=3.0
THR=[0.0,35.0,45.0,60.0,100.0,150.0,220.0,330.0,500.0,750.0,1100.0]
def day(b): return datetime.datetime.utcfromtimestamp(b/1000+36000).strftime('%m-%d')
def run(bars,i0,mode,n=6,arm=0.25,stop=0.15,give=0.15,delay=0):
    e=bars[i0][4]; pk=e; J=len(bars)
    for j in range(i0+1,J):
        o,h,l=bars[j][1],bars[j][2],bars[j][3]
        trig=None
        if pk/e-1<arm:
            if l<=e*(1-stop): trig=e*(1-stop)
        else:
            if mode=='fixed': fl=pk*(1-give)
            else: fl=min(x[3] for x in bars[max(i0+1,j-n):j])
            if l<=fl: trig=fl
        if trig is not None:
            if delay==0: return min(trig,o)/e-1,0
            k=min(J-1,j+delay); return bars[k][1]/e-1 if k>j else bars[k][4]/e-1,0
        pk=max(pk,h)
    return bars[-1][4]/e-1,1
def ents(kind):
    out=[]
    for m,(birth,bs,bars) in paths.items():
        if bs!=10 or len(bars)<5: continue
        if kind=='first': out.append((birth,bars,2)); continue
        crossed=set()
        for i,b in enumerate(bars):
            cap=b[4]*1e9
            for ti,t in enumerate(THR):
                if ti==0 or ti in crossed or cap<t: continue
                crossed.add(ti)
                if 35<=t<=1100 and i+2<len(bars): out.append((birth,bars,i+2))
    return out
def rep(tag,E,**kw):
    r=[(day(b),run(bars,i,**kw)) for b,bars,i in E]
    v=[x[0]*100-COST for _,x in r]; held=sum(x[1] for _,x in r)
    days={}
    for (d,_),x in zip(r,v): days.setdefault(d,[]).append(x)
    dm=[st.mean(x) for x in days.values() if len(x)>100]
    print(f"{tag:40s} n{len(v)} {st.mean(v):+6.2f} se{st.pstdev(v)/math.sqrt(len(v)):.2f} >=400 {sum(x>=400 for x in v)} heldToEnd {held/len(v)*100:.1f}% days+ {sum(x>0 for x in dm)}/{len(dm)}")
    return v
for kind in ('first','levels'):
    E=ents(kind)
    print('==',kind)
    a=rep('fixed15',E,mode='fixed'); b=rep('struct6',E,mode='struct')
    rep('fixed15 delay10s',E,mode='fixed',delay=1); c=rep('struct6 delay10s',E,mode='struct',delay=1)
    rep('struct6 delay20s',E,mode='struct',delay=2)
    for n in (3,9,18): rep(f'struct{n}',E,mode='struct',n=n)
    for arm in (0.10,0.50,1.0): rep(f'struct6 arm{arm}',E,mode='struct',arm=arm)
    d=[x-y for x,y in zip(c,a)]; print(f"  struct6 delay10s - fixed15: {st.mean(d):+.2f} +-{st.pstdev(d)/math.sqrt(len(d)):.2f}")
