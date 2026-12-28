// Compact transport prototype. No PII, wallet secrets or transaction submission.
// Public successful Pump events, their original log stack, slot and signature
// survive exactly. A relay may archive the original frames separately.
import { gzipSync, gunzipSync } from "node:zlib";
export const MAX_ROWS = 256;
export const MAX_PLAIN = 1024 * 1024;
export const MAX_BATCH_MS = 100;
const PUMP = "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P";
const B58 = /^[1-9A-HJ-NP-Za-km-z]+$/;

/** Successful program-emitted Trade/Create data only. Preserve the full stack. */
export function compactFrame(frame) {
  const res = frame?.params?.result;
  const v = res?.value;
  if (!v || !Number.isSafeInteger(res?.context?.slot) || res.context.slot < 0 ||
      typeof v.signature !== "string" || v.signature.length < 64 || v.signature.length > 88 ||
      !B58.test(v.signature) || !Array.isArray(v.logs) || !Object.hasOwn(v,"err"))
    throw new Error("malformed logs notification");
  if (v.err !== null) return null;
  const stack = [];
  let event = false;
  for (const l of v.logs) {
    if (typeof l !== "string") throw new Error("invalid log line");
    const invoke = /^Program ([1-9A-HJ-NP-Za-km-z]+) invoke \[\d+\]$/.exec(l);
    const end = /^Program ([1-9A-HJ-NP-Za-km-z]+) (?:success|failed:.*)$/.exec(l);
    if (invoke) stack.push(invoke[1]);
    else if (end) {
      if (stack.at(-1) !== end[1]) throw new Error("unbalanced program stack");
      stack.pop();
    } else if (stack.at(-1) === PUMP && l.startsWith("Program data: ")) event = true;
  }
  // Preserve truncated/unknown stacks instead of silently asserting no event.
  if (stack.length || v.logs.some(l=>l==="Log truncated")) throw new Error("log provenance incomplete");
  return event ? [res.context.slot, v.signature, v.logs] : null;
}

/** A server must not discard an ambiguous notification. Preserve its full
 * original envelope as an escape row; the phone can apply its existing parser.
 * Malformed bytes are reported as a gap, never a verified event. */
export function safeCompactFrame(frame) {
  try { return compactFrame(frame); }
  catch { return ["raw", frame]; }
}

export function encodeBatch(epoch,sequence,rows) {
  if (typeof epoch !== "string" || !epoch || !Number.isSafeInteger(sequence) || sequence < 0 ||
      !Array.isArray(rows) || rows.length > MAX_ROWS) throw new Error("batch bounds");
  const plain = Buffer.from(JSON.stringify([1,epoch,sequence,rows]));
  if (plain.length>MAX_PLAIN) throw new Error("batch too large; split before send");
  return gzipSync(plain,{level:3});
}
export function decodeBatch(buf) {
  const plain=gunzipSync(buf,{maxOutputLength:MAX_PLAIN});
  const [version,epoch,seq,rows]=JSON.parse(plain.toString("utf8"));
  if (version!==1 || typeof epoch!=="string" || !epoch || !Number.isSafeInteger(seq) || seq<0 ||
      !Array.isArray(rows) || rows.length>MAX_ROWS) throw new Error("batch fields");
  return {epoch,seq,rows};
}
export function expandFrame(row,subscription=0) {
  if (row?.[0] === "raw") return row[1];
  const [slot,signature,logs]=row;
  return {jsonrpc:"2.0",method:"logsNotification",params:{subscription,result:{context:{slot},value:{signature,err:null,logs}}}};
}
