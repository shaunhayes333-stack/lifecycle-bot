# V5.0.9271 (DATA_MAP section 377): grade the lane floors / holder refusals vs passed coins on the joined paths.
import pickle,json,gzip,collections,math,statistics as st,datetime,sys
paths,facts,picks,crosses,tails=pickle.load(open('run13/all.pkl','rb'))
P={m:(b,bars) for m,(b,bs,bars) in paths.items() if bs==10}
for f in ['/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/4ee76332-aate_launch_hour_1796429726860.jsonl.gz','/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/e50dbeb2-aate_launch_hour_1796363737104.jsonl.gz']:
    with gzip.open(f,'rt') as fh:
        for l in fh:
            if '"PATH_8741"' in l[:30]:
                d=json.loads(l)
                if d.get('barSec')==10 and d['mint'] not in P: P[d['mint']]=(d['birthMs'],d['bars'])
rows=pickle.load(open('run16/rows.pkl','rb'))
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
def door(r):
    if 'NATIVE_LANE_LIQ_BELOW_FLOOR' in r: return 'NATIVE_LANE_LIQ_BELOW_FLOOR'
    if 'NATIVE_MCAP_TOO_LOW' in r: return 'NATIVE_MCAP_TOO_LOW'
    if 'TOP_HOLDER_CONCENTRATION' in r: return 'TOP_HOLDER_CONCENTRATION'
    if r.startswith('NATIVE_READY'): return 'PASSED'
    return None
first={}
for m,lane,t,adm,r in sorted(rows,key=lambda x:x[2]):
    d=door(r)
    if d is None or lane is None: continue
    if d=='PASSED' and not adm: continue
    k=(m,lane,d)
    if k not in first: first[k]=t
G=collections.defaultdict(lambda: collections.defaultdict(list)); H=collections.defaultdict(list)
for (m,lane,d),t in first.items():
    b,bars=P[m]; sec=(t-b)/1000.0
    if sec<0 or sec>3600-120: continue
    idx=[i for i,x in enumerate(bars) if x[0]>=sec+5]
    if not idx or idx[0]+1>=len(bars): continue
    i=idx[0]; e=bars[i][1]
    if not e>0: continue
    net=sim(bars,i,e)*100-3
    day=datetime.datetime.utcfromtimestamp(t/1000+36000).strftime('%m-%d')
    G[(lane,d)][day].append(net); H[(lane,d)].append((t,net))
out={}
for (lane,d),dd in sorted(G.items()):
    v=[x for l in dd.values() for x in l]
    if len(v)<20: continue
    hs=sorted(H[(lane,d)]); h1=[x for _,x in hs[:len(hs)//2]]; h2=[x for _,x in hs[len(hs)//2:]]
    se=st.pstdev(v)/math.sqrt(len(v))
    ss=sum(x*x for x in v)
    out[(lane,d)]=(len(v),sum(v),ss)
    print(f'{lane:15s} {d:28s} n{len(v):5d} {st.mean(v):+6.2f} +-{se:4.2f} halves {st.mean(h1):+6.2f}/{st.mean(h2):+6.2f} days {len(dd)}')
pickle.dump(out,open('run16/seeds.pkl','wb'))
