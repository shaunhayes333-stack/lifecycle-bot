# V5.0.9265 backtest (DATA_MAP section 370). Input: a launch-hour export (.jsonl.gz) as argv[1].
import sys,json,gzip,collections,datetime,math
f=sys.argv[1]
launch={}; lanes=collections.defaultdict(list); paths={}
with gzip.open(f,'rt') as fh:
    for l in fh:
        try: d=json.loads(l)
        except: continue
        k=d.get('kind'); m=d.get('mint')
        if not m: continue
        if k=='PATH_8741': paths[m]=d; continue
        if k: continue
        if d.get('lane')=='ALL_LAUNCHES': launch[m]=d
        else: lanes[m].append(d)
def sim(bars,i0,entry,stop=0.15,arm=0.25,give=0.15,maxSec=1800,delay=1):
    pk=entry; t0=bars[i0][0]; J=len(bars)
    for j in range(i0+1,J):
        s,o,h,l,c=bars[j][:5]
        if s-t0>maxSec: return bars[j-1][4]/entry-1
        trig=None
        if pk/entry-1<arm:
            if l<=entry*(1-stop): trig=entry*(1-stop)
        elif l<=pk*(1-give): trig=pk*(1-give)
        if trig is not None:
            k=min(J-1,j+delay); return (bars[k][1] if k>j else bars[k][4])/entry-1
        pk=max(pk,h)
    return bars[-1][4]/entry-1
res=collections.defaultdict(list); byday=collections.defaultdict(list)
for m,d in launch.items():
    p=paths.get(m)
    if not p or p.get('barSec')!=10: continue
    bars=p['bars']
    # activation: first bar index i (sec>=30) where prints in bars within the last 60 s >= 3
    act=None
    for i,b in enumerate(bars):
        if b[0]<30: continue
        n=sum(x[5]+x[6] for x in bars if b[0]-60<x[0]<=b[0])
        if n>=3: act=i; break
    if act is None or act+1>=len(bars): continue
    # gap: a bot acts ~10 s later: enter at the next bar's open (bars are sparse; use next bar)
    e=bars[act+1][1]
    if not e>0: continue
    g='decided' if m in lanes else 'never'
    if g=='decided':
        first=min(x['decisionMs'] for x in lanes[m])
        actMs=d['birthMs']+bars[act][0]*1000
        g='decided_before_active' if first<=actMs+10000 else 'decided_after_active'
    net=sim(bars,act+1,e)*100-3
    pk=max(x[2] for x in bars[act+1:])/e
    res[g].append((net,pk))
    day=datetime.datetime.utcfromtimestamp(d['birthMs']/1000+36000).strftime('%m-%d')
    byday[(day,g)].append(net)
import statistics as st
for g,v in res.items():
    n=[x[0] for x in v]; se=st.pstdev(n)/math.sqrt(len(n))
    print(g,'n',len(v),'R10 net %.2f +-%.2f'%(st.mean(n),se),'median %.1f'%st.median(n),'peak>=2x',sum(1 for x in v if x[1]>=2),'>=5x',sum(1 for x in v if x[1]>=5))
for k in sorted(byday): v=byday[k]; print(k,len(v),'%.2f'%st.mean(v))
