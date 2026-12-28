// Lossless serialization of PUBLIC address words, big-endian word order. Caller owns all buffers.
const ALPHABET: &[u8;58] = b"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
const LIMB:u64=656356768;
pub(crate) fn encode_many(input:&[i64], offset:usize, n:usize, out:&mut [u8])->i32{
    if n>512 || offset%4!=0 || offset>input.len() || n>(input.len()-offset)/4 || n>out.len()/45 {return -1;}
    for (words,row) in input[offset..offset+4*n].chunks_exact(4).zip(out.chunks_exact_mut(45)) {
        let mut limbs=[0u64;9];let mut len=0usize;let mut zeros=0usize;let mut prefix=true;
        for &word in words {
            if prefix{let z=(word as u64).leading_zeros() as usize/8;zeros+=z;if z<8 {prefix=false}}
            for sub in [(word as u64)>>32,(word as u64)&0xffffffff]{
                let mut carry=sub;
                for j in 0..len {let x=(limbs[j]<<32)+carry;limbs[j]=x%LIMB;carry=x/LIMB;}
                while carry!=0 {limbs[len]=carry%LIMB;carry/=LIMB;len+=1;}
            }
        }
        let mut digits=[0u8;45];let mut p=45;
        for j in 0..len {
            let mut v=limbs[j];
            for _ in 0..5 {p-=1;digits[p]=ALPHABET[(v%58) as usize];v/=58;if j+1==len && v==0{break;}}
        }
        let size=zeros+(45-p);if size>44{return -2;}
        row[0]=size as u8;row[1..1+zeros].fill(b'1');row[1+zeros..1+size].copy_from_slice(&digits[p..]);
    }
    n as i32
}
