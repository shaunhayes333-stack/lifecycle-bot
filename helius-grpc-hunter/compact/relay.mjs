// Optional lossless event relay for mobile AATE, not yet selected by the APK.
// Run on a trusted always-on host with a TLS certificate. No wallet or private
// signing data is accepted. Public confirmed RPC logs only.
import { createServer } from "node:https";
import { readFileSync } from "node:fs";
import { randomUUID, timingSafeEqual } from "node:crypto";
import { pathToFileURL } from "node:url";
import { safeCompactFrame, encodeBatch, MAX_ROWS, MAX_PLAIN, MAX_BATCH_MS } from "./codec.mjs";
const PUMP="6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P";
const UPSTREAM="wss://api.mainnet-beta.solana.com";
const MAX_WIRE_QUEUE=2*MAX_PLAIN;
const MAX_BATCH_ESTIMATE=256*1024;

function equalToken(received,expected){
  const a=Buffer.from(received||""),b=Buffer.from("Bearer "+expected);
  return a.length===b.length && timingSafeEqual(a,b);
}
export function handler(token,open=()=>new WebSocket(UPSTREAM)){
 if(typeof token!=="string" || token.length<32)throw Error("Use a separate strong relay token");
 let active=false;
 return function handle(req,res){
   if(req.method!=="GET" || req.url!=="/v1/tape"){res.writeHead(404).end();return;}
   if(!equalToken(req.headers.authorization,token)){res.writeHead(401).end();return;}
   if(active){res.writeHead(429).end();return;}
   active=true;
   const epoch=randomUUID(); let seq=0, closed=false, rows=[], size=0, sub=null, lastFrame=Date.now();
   let ws; let timer; let watchdog;
   function close(error){
     if(closed)return; closed=true; active=false;
     clearInterval(timer);clearInterval(watchdog);
     try{ws?.close();}catch{}
     // A disconnect, including overflow, invalidates downstream coverage.
     if(error)res.destroy();else res.end();
   }
   function send(){
     if(closed||!rows.length)return;
     try{
       const batch=encodeBatch(epoch,seq,rows);const header=Buffer.allocUnsafe(4);header.writeUInt32BE(batch.length);
       if(batch.length+4+res.writableLength>MAX_WIRE_QUEUE){close(true);return;}
       // One length-prefixed compressed frame; order is preserved.
       res.write(Buffer.concat([header,batch]));
       seq++;rows=[];size=0;
     }catch{close(true);}
   }
   try{
     ws=open();res.writeHead(200,{"content-type":"application/x-aate-tape-v1","cache-control":"no-store"});
     res.flushHeaders();
     timer=setInterval(send,MAX_BATCH_MS);
     watchdog=setInterval(()=>{if(Date.now()-lastFrame>15000)close(true);},5000);
     res.on("close",()=>close(false));
     ws.addEventListener("open",()=>ws.send(JSON.stringify({jsonrpc:"2.0",id:1,method:"logsSubscribe",params:[{mentions:[PUMP]},{commitment:"confirmed"}]})));
     ws.addEventListener("message",ev=>{
       if(closed)return;
       lastFrame=Date.now();
       try{
         const raw=typeof ev.data==="string"?ev.data:String(ev.data);
         if(Buffer.byteLength(raw)>MAX_PLAIN){close(true);return;}
         const msg=JSON.parse(raw);
         if(msg.id===1){if(!Number.isSafeInteger(msg.result)){close(true);return;}sub=msg.result;return;}
         if(sub===null || msg.params?.subscription!==sub || msg.method!=="logsNotification")return;
         const row=safeCompactFrame(msg);
         if(row===null)return;
         const rowSize=Buffer.byteLength(JSON.stringify(row))+1;
         if(rowSize>MAX_PLAIN-256){close(true);return;}
         if(rows.length>=MAX_ROWS || (rows.length && size+rowSize>MAX_BATCH_ESTIMATE))send();
         if(closed)return;
         rows.push(row);size+=rowSize;
         if(size>=MAX_BATCH_ESTIMATE)send();
       }catch{close(true);}
     });
     ws.addEventListener("error",()=>close(true));ws.addEventListener("close",()=>close(true));
   }catch{close(true);}
 };
}

if(process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href){
 const token=process.env.AATE_COMPACT_TOKEN;
 const key=process.env.TLS_KEY_FILE,cert=process.env.TLS_CERT_FILE;
 if(!key||!cert)throw Error("TLS key and certificate required");
 const port=Number(process.env.AATE_COMPACT_PORT||9444);
 if(!Number.isInteger(port)||port<1024||port>65535)throw Error("Invalid port");
 const server=createServer({key:readFileSync(key),cert:readFileSync(cert)},handler(token));
 server.listen(port,()=>console.log("AATE compact public event relay listening"));
}
