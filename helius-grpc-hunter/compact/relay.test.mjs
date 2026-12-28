import {test} from "node:test";import assert from "node:assert/strict";
import {EventEmitter} from "node:events";
import {handler} from "./relay.mjs";import{decodeBatch}from"./codec.mjs";
const token="x".repeat(32);
const P="6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P";
class FakeSocket extends EventTarget {
 send(s){this.req=JSON.parse(s);}
 close(){this.closed=true;}
 message(v){this.dispatchEvent(new MessageEvent("message",{data:JSON.stringify(v)}))}
}
class FakeResponse extends EventEmitter {
 writableLength=0; chunks=[]; writeHead(n){this.code=n;return this} flushHeaders(){} end(){this.ended=true;return this}
 write(b){this.chunks.push(b);return true} destroy(){this.destroyed=true}
}
test("authenticated relay forwards successful exact events in bounded batches",async()=>{
 const ws=new FakeSocket(),res=new FakeResponse(),route=handler(token,()=>ws);
 route({method:"GET",url:"/v1/tape",headers:{authorization:"Bearer "+token}},res);
 try{
   ws.dispatchEvent(new Event("open"));assert.equal(ws.req.params[0].mentions[0],P);
   ws.message({id:1,result:9});
   const logs=[`Program ${P} invoke [1]`,"Program data: witness",`Program ${P} success`];
   const signature="1".repeat(64)+"A";
   ws.message({method:"logsNotification",params:{subscription:9,result:{context:{slot:99},value:{signature,err:null,logs}}}});
   await new Promise(r=>setTimeout(r,150));
   assert.equal(res.code,200);assert.equal(res.chunks.length,1);
   let b=res.chunks[0];assert.equal(b.readUInt32BE(0),b.length-4);
   assert.deepEqual(decodeBatch(b.subarray(4)).rows,[[99,signature,logs]]);
 }finally{res.emit("close")}
 assert.equal(ws.closed,true);
 const denied=new FakeResponse();route({method:"GET",url:"/v1/tape",headers:{}},denied);assert.equal(denied.code,401);
});
