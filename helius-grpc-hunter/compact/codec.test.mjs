import { test } from "node:test";
import assert from "node:assert/strict";
import { compactFrame, safeCompactFrame, encodeBatch, decodeBatch, expandFrame, MAX_ROWS } from "./codec.mjs";
const P="6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P";
const other="11111111111111111111111111111111";
function frame(n,logs,err=null){return {jsonrpc:"2.0",method:"logsNotification",params:{subscription:400,result:{context:{slot:350000000+n},value:{signature:"1".repeat(64)+["A","B","C","D"][n%4],err,logs}}}}}
test("preserve event frames including nested stack, exact slot, signature and log ordering",()=>{
 const a=frame(0,[`Program ${P} invoke [1]`,`Program ${other} invoke [2]`,"Program data: forged",`Program ${other} success`,"Program data: vdt/007mABC",`Program ${P} success`]);
 const row=compactFrame(a);
 assert.deepEqual(expandFrame(row,400),a);
 const packed=encodeBatch("epoch-1",10,[row,row]);
 assert.deepEqual(decodeBatch(packed),{epoch:"epoch-1",seq:10,rows:[row,row]});
});
test("failed/eventless discarded; malformed and incomplete provenance cannot appear successful",()=>{
 assert.equal(compactFrame(frame(0,[`Program ${P} invoke [1]`,`Program ${P} success`])),null);
 assert.equal(compactFrame(frame(0,["Program data: vdt/007m"],{InstructionError:[0,"Custom"]})),null);
 assert.throws(()=>compactFrame(frame(0,[`Program ${P} invoke [1]`,"Program data: vdt/007m"])));
 assert.throws(()=>compactFrame({}));
 const truncated=frame(0,[`Program ${P} invoke [1]`, "Program data: vdt/007m"]);
 assert.deepEqual(expandFrame(safeCompactFrame(truncated),400),truncated);
 assert.throws(()=>encodeBatch("e",0,Array(MAX_ROWS+1).fill([])));
 assert.throws(()=>decodeBatch(Buffer.from("bad")));
});
