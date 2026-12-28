//! Fixed-layout, lossless reader of the pump.fun TradeEvent. No quote conversion,
//! external state or allocation. The signed output words preserve all u64 bits.
const DISC: [u8; 8] = [189, 219, 127, 211, 78, 230, 97, 238];
pub fn pump_trade(b: &[u8], out: &mut [i64]) -> i32 {
    if out.len() < 8 { return -1; }
    if b.len() < 113 || b[..8] != DISC { return 0; }
    for (j, i) in [40, 48, 89, 97, 105].iter().enumerate() {
        let mut word = [0u8; 8];
        word.copy_from_slice(&b[*i..*i+8]);
        out[j] = i64::from_le_bytes(word);
    }
    let real = b.len() >= 129;
    for (j, i) in [113, 121].iter().enumerate() {
        let mut word = [0u8; 8];
        if real { word.copy_from_slice(&b[*i..*i+8]); }
        out[5+j] = i64::from_le_bytes(word);
    }
    out[7] = if b[56] == 1 { 1 } else { 0 };
    if real { 2 } else { 1 }
}
