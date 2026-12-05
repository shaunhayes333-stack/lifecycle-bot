import csv,glob,os,collections,pickle,statistics as st,datetime
A='/mnt/user-data/attachments/0791ef74-1bd5-574d-9723-a2edf2b271f3/'
seen={}
for f in sorted(glob.glob(A+'*attachment.txt'),key=os.path.getmtime):
    try: rows=[r for r in csv.DictReader(open(f)) if r.get('rowType')=='TRADE' and r.get('Paper/Live')=='LIVE']
    except Exception: continue
    for r in rows:
        k=(r['Position ID'],r['Transaction Type'],r['Date/Time'],r['Sold Token Qty'])
        seen[k]=r   # later files overwrite (they carry the after-exit columns once filled)
pos=collections.defaultdict(list)
for r in seen.values(): pos[r['Position ID']].append(r)
def f(x):
    try: return float(x)
    except: return None
T=[]
for pid,rs in pos.items():
    sells=[r for r in rs if r['Transaction Type'] in('SELL','PARTIAL_SELL')]
    if not sells: continue
    buy=next((r for r in rs if r['Transaction Type']=='BUY'),None)
    last=max(sells,key=lambda r:r['Date/Time'])
    cost=f(last['Entry Cost Snapshot (SOL)']) or f(last['Cost Basis (SOL)']) or 0
    net=sum(f(r['Net Gain (SOL)']) or 0 for r in sells)
    et=datetime.datetime.strptime(last['Entry Timestamp'] or (buy or last)['Date/Time'],'%Y-%m-%d %H:%M:%S')
    xt=datetime.datetime.strptime(last['Date/Time'],'%Y-%m-%d %H:%M:%S')
    T.append(dict(pid=pid,mint=last['Token Address (Mint)'],sym=last['Token Symbol'],lane=last['Trading Mode'],entry=et,exit=xt,
      hold=(xt-et).total_seconds(),net=net,cost=cost,pct=100*net/cost if cost else None,reason=last['Exit Reason'],partials=len(sells)-1,
      lastpct=f(last.get('Gain/Loss (%)')),mcap=f(last.get('Entry Market Cap (USD)')),
      pk60=f(last.get('After Exit Peak 60m (%)')),lo60=f(last.get('After Exit Low 60m (%)')),at60=f(last.get('After Exit At 60m (%)')),
      fillDec=f((buy or {}).get('Fill vs Decision (%)')),decConf=f((buy or {}).get('Decision->Confirmed (ms)')),
      heardDec=f((buy or {}).get('Heard->Decision (ms)')),sellClock=last.get('Exec Path') or last.get('Buy Stage Clock')))
T.sort(key=lambda x:x['entry'])
pickle.dump(T,open('run17/live.pkl','wb'))
print(len(T),'positions',T[0]['entry'],T[-1]['entry'])
