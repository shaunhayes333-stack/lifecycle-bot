# V5.0.9270 backtest (DATA_MAP section 376): holder band vs real-path outcome. Inputs: the launch-hour exports named below; argv[1] = cut seconds (30 or 60).
import gzip,json,collections,datetime,statistics as st,math,sys
A='/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/'
facts={}; paths={}; birth={}
for f in ['e50dbeb2-aate_launch_hour_1796363737104.jsonl.gz','4ee76332-aate_launch_hour_1796429726860.jsonl.gz']:
    with gzip.open(A+f,'rt') as fh:
        for l in fh:
            if '"FACTS_8840"' in l[:30]: d=json.loads(l); facts[d['mint']]=d
            elif '"PATH_8741"' in l[:30]: d=json.loads(l); paths[d['mint']]=d
def sim(bars,i0,entry,stop=0.15,arm=0.25,give=0.15,maxSec=1800):
    pk=entry; t0=bars[i0][0]; J=len(bars)
    for j in range(i0+1,J):
        s,o,h,l,c=bars[j][:5]
        if s-t0>maxSec: return bars[j-1][4]/entry-1
        trig=None
        if pk/entry-1<arm:
            if l<=entry*(1-stop): trig=entry*(1-stop)
        elif l<=pk*(1-give): trig=pk*(1-give)
        if trig is not None:
            k=min(J-1,j+1); return (bars[k][1] if k>j else bars[k][4])/entry-1
        pk=max(pk,h)
    return bars[-1][4]/entry-1
cut=sys.argv[1] if len(sys.argv)>1 else '60'
G=collections.defaultdict(lambda: collections.defaultdict(list)); R=collections.defaultdict(lambda:[0,0,0])
for m,fa in facts.items():
    p=paths.get(m); c=fa.get('cuts',{}).get(cut)
    if not p or not c or p.get('barSec')!=10: continue
    b=p['bars']; sec=int(cut)
    idx=[i for i,x in enumerate(b) if x[0]>=sec]
    if not idx or idx[0]+1>=len(b): continue
    i=idx[0]+1; e=b[i][1]
    if not e>0: continue
    net=sim(b,i,e)*100-3; pk=max(x[2] for x in b[i:])/e
    t1=c.get('top1UnnamedPct', c.get('top1Pct'))
    if t1 is None: continue
    band='<5' if t1<5 else ('5-10' if t1<10 else ('10-20' if t1<20 else '20+'))
    d=datetime.datetime.utcfromtimestamp(fa['birthMs']/1000+36000).strftime('%m-%d')
    G[band][d].append(net); R[band][0]+=1; R[band][1]+=pk>=4; R[band][2]+=pk>=10
for band in ['<5','5-10','10-20','20+']:
    dd=G[band]; v=[x for l in dd.values() for x in l]
    if not v: continue
    dm=[st.mean(l) for l in dd.values() if len(l)>=20]
    print(f'cut {cut}s largest unnamed wallet {band:5s}% n{len(v):5d} R10 {st.mean(v):+6.2f} +-{st.pstdev(v)/math.sqrt(len(v)):.2f} days>0 {sum(1 for x in dm if x>0)}/{len(dm)} | 4x+ {R[band][1]} ({100*R[band][1]/R[band][0]:.1f}%) 10x+ {R[band][2]}')
