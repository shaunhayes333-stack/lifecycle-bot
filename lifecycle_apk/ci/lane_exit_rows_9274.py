import json,gzip,glob,collections,math,statistics as st,sys,pickle
REC={'MANIPULATED':3600e3,'SHITCOIN':3600e3,'EXPRESS':3600e3,'PROJECT_SNIPER':3600e3,'MOONSHOT':3600e3,'CASHGEN':3600e3,'TREASURY':3600e3,'QUALITY':3600e3,'BLUECHIP':24*3600e3,'DIP_HUNTER':24*3600e3,'CORE':4*3600e3,'CYCLIC':4*3600e3}
files=glob.glob('/mnt/user-data/uploads/aate_edge_research_8877_*')+glob.glob('/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/*edge_research_8877*')
first={}
for f in files:
    op=gzip.open if f.endswith('gz') else open
    try:
        with op(f,'rt') as fh:
            for l in fh:
                if 'laneExit9077' not in l: continue
                try: d=json.loads(l)
                except: continue
                lane=d.get('lane')
                if lane not in REC or d.get('horizonMs')!=REC[lane]: continue
                g=d['laneExit9077']
                if g.get('kind')=='OPEN_AT_HORIZON' or not isinstance(g.get('net'),(int,float)): continue
                r=(d.get('originalReason9043') or d.get('reason') or '').split('/')[-1]
                key='PASSED' if (d.get('admitted') and r.startswith('NATIVE_READY')) else r
                k=(d['mint'],lane,key)
                if k not in first or d['t']<first[k][0]: first[k]=(d['t'],g['net'])
    except Exception as e: print('skip',f,e,file=sys.stderr)
G=collections.defaultdict(list)
for (m,lane,key),(t,net) in first.items(): G[(lane,key)].append((t,net))
out={}
for (lane,key),v in sorted(G.items()):
    if len(v)<30: continue
    if key!='PASSED' and not key.startswith('NATIVE_'): continue
    v.sort(); x=[n for _,n in v]; h=len(x)//2
    out[(lane,key)]=(len(x),sum(x),sum(y*y for y in x))
    print(f'{lane:15s} {key:44s} n{len(x):5d} {st.mean(x):+6.2f} +-{st.pstdev(x)/math.sqrt(len(x)):4.2f} halves {st.mean(x[:h]):+6.2f}/{st.mean(x[h:]):+6.2f}')
pickle.dump(out,open('run16/lanegrade.pkl','wb'))
