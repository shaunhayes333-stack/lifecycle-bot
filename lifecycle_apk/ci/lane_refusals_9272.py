# V5.0.9272 (DATA_MAP section 378): every lane refusal of the research exports on the recorded launch paths. Runs after ci/floor_seed_join_9271.py (run16/rows.pkl); reads the loaders of ci/floor_seed_grade_9271.py (copied as run16/grade.py).
import pickle,json,gzip,collections,math,statistics as st,datetime,re
exec(open('run16/grade.py').read().split("def door(r):")[0])   # loads P, rows, sim
def norm(r):
    r=r.split('/')[-1]
    return re.sub(r'[-+]?[0-9.]+','#',r)[:48]
first={}
for m,lane,t,adm,r in sorted(rows,key=lambda x:x[2]):
    if lane is None: continue
    k=(m,lane,'PASSED' if (adm and r.startswith('NATIVE_READY')) else norm(r))
    if k not in first: first[k]=t
G=collections.defaultdict(list); H=collections.defaultdict(list)
for (m,lane,d),t in first.items():
    b,bars=P[m]; sec=(t-b)/1000.0
    if sec<0 or sec>3600-120: continue
    idx=[i for i,x in enumerate(bars) if x[0]>=sec+5]
    if not idx or idx[0]+1>=len(bars): continue
    i=idx[0]; e=bars[i][1]
    if not e>0: continue
    net=sim(bars,i,e)*100-3
    G[(lane,d)].append(net); H[(lane,d)].append((t,net))
passed=[x for (l,d),v in G.items() if d=='PASSED' for x in v]
print('ALL LANES PASSED n%d %+.2f'%(len(passed),st.mean(passed)))
res={}
for (lane,d),v in sorted(G.items()):
    if len(v)<50 or d=='PASSED': continue
    hs=sorted(H[(lane,d)]); h1=st.mean([x for _,x in hs[:len(hs)//2]]); h2=st.mean([x for _,x in hs[len(hs)//2:]])
    se=st.pstdev(v)/math.sqrt(len(v))
    res[(lane,d)]=(len(v),sum(v),sum(x*x for x in v),h1,h2,se)
    flag='BETTER' if st.mean(v)>=st.mean(passed) and h1>=st.mean(passed) and h2>=st.mean(passed) else ''
    print(f'{lane:15s} {d:48s} n{len(v):5d} {st.mean(v):+6.2f} +-{se:4.2f} halves {h1:+6.2f}/{h2:+6.2f} {flag}')
pickle.dump((st.mean(passed),len(passed),res),open('run16/allreasons.pkl','wb'))
