import pickle,json,gzip,collections,math,statistics as st
exec(open('run16/grade.py').read().split("def door(r):")[0])   # P, rows, sim
D={'MANIPULATED':(20,11,4,7,10,None,None),'SHITCOIN':(25,10,8,None,None,None,None),'EXPRESS':(30,8,20,None,None,None,None),
   'PROJECT_SNIPER':(25,12,5,None,None,None,None),'MOONSHOT':(None,20,60,10,12,20,-6),'CASHGEN':(15,8,45,12,8,None,None),
   'TREASURY':(15,8,45,12,8,None,None),'QUALITY':(25,8,60,None,None,None,None),'BLUECHIP':(25,8,480,None,None,None,None),
   'DIP_HUNTER':(20,12,360,None,None,None,None),'CORE':(18,6,120,None,None,None,None),'CYCLIC':(14,5,90,None,None,None,None)}
COST=3.2
def lane_sim(bars,i0,e,d):
    tp,sl,hold,arm,tr,deadMin,deadPct=d; t0=bars[i0][0]; hwm=0.0; J=len(bars); dead=False
    for j in range(i0+1,J):
        s,o,h,l,c=bars[j][:5]; held=s-t0
        if held>hold*60: return bars[j-1][4]/e-1
        lowp=(l/e-1)*100; highp=(h/e-1)*100
        line=None
        if lowp<=-sl: line=-sl
        elif arm is not None and hwm>=arm:
            tl=((1+hwm/100)*(1-tr/100)-1)*100
            if lowp<=tl: line=tl
        if line is not None:
            k=min(J-1,j+1); px=bars[k][1] if k>j else bars[k][4]
            return min(px/e-1, line/100)   # 10 s later, never better than the line
        if tp is not None and highp>=tp: return tp/100
        hwm=max(hwm,highp)
        if deadMin and not dead and held>=deadMin*60:
            dead=True
            if (c/e-1)*100<deadPct: return c/e-1
    return bars[-1][4]/e-1
first={}
for m,lane,t,adm,r in sorted(rows,key=lambda x:x[2]):
    if lane not in D: continue
    key='PASSED' if (adm and r.startswith('NATIVE_READY')) else r
    if key!='PASSED' and not key.startswith('NATIVE_'): continue
    k=(m,lane,key)
    if k not in first: first[k]=t
G=collections.defaultdict(list)
for (m,lane,key),t in first.items():
    b,bars=P[m]; sec=(t-b)/1000.0
    if sec<0 or sec>3600-120: continue
    idx=[i for i,x in enumerate(bars) if x[0]>=sec+5]
    if not idx or idx[0]+1>=len(bars): continue
    i=idx[0]; e=bars[i][1]
    if not e>0: continue
    G[(lane,key)].append((t,lane_sim(bars,i,e,D[lane])*100-COST))
out={}
for (lane,key),v in sorted(G.items()):
    if len(v)<50: continue
    v.sort(); x=[n for _,n in v]; h=len(x)//2
    out[(lane,key)]=(len(x),sum(x),sum(y*y for y in x),st.mean(x[:h]),st.mean(x[h:]))
    print(f'{lane:15s} {key:44s} n{len(x):5d} {st.mean(x):+6.2f} +-{st.pstdev(x)/math.sqrt(len(x)):4.2f} halves {st.mean(x[:h]):+6.2f}/{st.mean(x[h:]):+6.2f}')
pickle.dump(out,open('run16/lanedesign_bars.pkl','wb'))
