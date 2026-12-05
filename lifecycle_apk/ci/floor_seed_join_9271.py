# V5.0.9271 (DATA_MAP section 377): join every edge-research export to the recorded launch paths.
import pickle,json,gzip,glob,os,collections,math,statistics as st,datetime,sys
paths,facts,picks,crosses,tails=pickle.load(open('run13/all.pkl','rb'))
P={m:(b,bs,bars) for m,(b,bs,bars) in paths.items() if bs==10}
for f in ['/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/4ee76332-aate_launch_hour_1796429726860.jsonl.gz','/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/e50dbeb2-aate_launch_hour_1796363737104.jsonl.gz']:
    with gzip.open(f,'rt') as fh:
        for l in fh:
            if '"PATH_8741"' in l[:30]:
                d=json.loads(l)
                if d.get('barSec')==10 and d['mint'] not in P: P[d['mint']]=(d['birthMs'],10,d['bars'])
print('paths',len(P),file=sys.stderr)
files=glob.glob('/mnt/user-data/uploads/aate_edge_research_8877_*')+glob.glob('/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/*edge_research_8877*')
seen=set(); rows=[]
for f in files:
    op=gzip.open if f.endswith('gz') else open
    try:
        with op(f,'rt') as fh:
            for l in fh:
                i=l.find('"mint":"'); m=l[i+8:i+52].split('"')[0]
                if m not in P: continue
                try: d=json.loads(l)
                except: continue
                k=(m,d.get('lane'),d.get('t'))
                if k in seen: continue
                seen.add(k)
                r=(d.get('originalReason9043') or d.get('reason') or '').split('/')[-1]
                rows.append((m,d.get('lane'),d['t'],bool(d.get('admitted')),r))
    except Exception as e: print('skip',f,e,file=sys.stderr)
print('rows',len(rows),file=sys.stderr)
pickle.dump(rows,open('run16/rows.pkl','wb'))
