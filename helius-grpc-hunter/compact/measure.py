# Optional read-only public-RPC measurement (15 seconds, no API keys).
# pip install websockets zstandard; no wallet or order functions.
import asyncio,json,time,hashlib,collections,zlib,websockets,zstandard
P='6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P'; E='Ce6TQqeHC9p8KetsN6JsjHK7UTZk7nasjjnr7XxXp9F1'
async def main():
  url='wss://api.mainnet-beta.solana.com'
  async with websockets.connect(url,open_timeout=12,max_size=2**22,ping_interval=15) as ws:
    for i,k in enumerate([P,E],1):
      await ws.send(json.dumps({'jsonrpc':'2.0','id':i,'method':'logsSubscribe','params':[{'mentions':[k]},{'commitment':'confirmed'}]}))
    ids={}; records={1:{},2:{}}; counts=collections.Counter(); raw=collections.Counter(); gzip=collections.Counter(); zstd=collections.Counter(); compact=collections.Counter(); zc=zstandard.ZstdCompressor(level=3); start=time.monotonic(); chunks=[]; full=[]; seen=0; groups=collections.defaultdict(list); z=zlib.compressobj(wbits=-15); deflate=0
    while time.monotonic()-start<15:
      try: t=await asyncio.wait_for(ws.recv(),timeout=8)
      except asyncio.TimeoutError:break
      d=json.loads(t)
      if 'id' in d:
        if isinstance(d.get('result'),int):ids[d['result']]=d['id']
        else: print('subscription rejected',d.get('error'))
        continue
      if 'params' not in d:continue
      p=d['params']; k=ids.get(p.get('subscription'))
      if k is None:continue
      v=p['result']['value']; b=t.encode(); counts[k]+=1;raw[k]+=len(b);gzip[k]+=len(zlib.compress(b)); zstd[k]+=len(zc.compress(b))
      if k==1:
        deflate+=len(z.compress(b))+len(z.flush(zlib.Z_SYNC_FLUSH))-4
      if v.get('err') is not None: continue
      stack=[]; ev=[]
      for l in v.get('logs',[]):
        if ' invoke [' in l and l.startswith('Program '):stack.append(l.split()[1])
        elif l.startswith('Program ') and (l.endswith(' success') or ' failed:' in l):
          if stack:stack.pop()
        elif stack and stack[-1]==P and l.startswith('Program data: '):ev.append(l[14:])
      if ev:
        sig=v['signature']; digest=hashlib.sha256(json.dumps(ev,separators=(',',':')).encode()).hexdigest();records[k][sig]=(time.monotonic()-start,digest)
        if k==1:
          # Keep public chain signature, slot, logs in original order. Only remove RPC wrappers and failed/eventless frames.
          full.append(b); chunks.append(json.dumps([p['result']['context']['slot'],sig,v['logs']],separators=(',',':')).encode())
          groups[int((time.monotonic()-start)*10)].append(chunks[-1])
          seen+=1
    def inner(k): return {sig:d for sig,(at,d) in records[k].items() if 3<=at<=12}
    a=inner(1); e=inner(2); missing=[s for s,d in a.items() if records[2].get(s,(None,None))[1]!=d]; extra=[s for s,d in e.items() if records[1].get(s,(None,None))[1]!=d]
    batch=b'\n'.join(chunks); baseline=b'\n'.join(full)
    print('ack',len(ids),'frames',dict(counts),'payload_bytes',dict(raw),'per_message_zlib',dict(gzip),'per_message_zstd',dict(zstd))
    print('program inner events',len(a),'authority inner events',len(e),'missing_or_different',len(missing),'extra_or_different',len(extra))
    if seen:
      print('successful event frames',seen,'raw_event_json_bytes',len(baseline),'compact_exact_logs_bytes',len(batch),'compact_zstd_bytes',len(zc.compress(batch)),'raw_zstd_bytes',len(zc.compress(baseline)))
      # Prove lossless retained fields, not just ratio.
      assert zc.compress(batch) and zstandard.ZstdDecompressor().decompress(zc.compress(batch))==batch
      for b,c in zip(full,chunks):
        d=json.loads(b)['params']['result']; slot,sig,logs=json.loads(c); assert (slot,sig,logs)==(d['context']['slot'],d['value']['signature'],d['value']['logs'])
      print('exact signed-event log+slot preservation PASS')
      import gzip as gz
      batches=[b'\n'.join(v) for _,v in sorted(groups.items())]
      sizes=[len(gz.compress(v,compresslevel=3)) for v in batches]
      zsizes=[len(zc.compress(v)) for v in batches]
      assert all(gz.decompress(gz.compress(v,compresslevel=3))==v for v in batches)
      print('100ms_batches',len(batches),'max_events',max(map(len,groups.values())),'gzip_bytes',sum(sizes),'zstd_bytes',sum(zsizes),'all_program_context_deflate_bytes',deflate,'raw_program_bytes',raw[1])
asyncio.run(main())
