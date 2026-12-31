//! The functions the compiler may call for copies and compares. The library links no libc, so it carries them; volatile
//! accesses keep the compiler from turning each loop back into a call to itself.
use core::ptr::{read_volatile as rd, write_volatile as wr};

#[no_mangle]
pub unsafe extern "C" fn memcpy(d: *mut u8, s: *const u8, n: usize) -> *mut u8 {
    const W: usize = core::mem::size_of::<usize>();
    let mut i = 0;
    if (d as usize | s as usize) % W == 0 { while i + W <= n { wr(d.add(i) as *mut usize, rd(s.add(i) as *const usize)); i += W; } }
    while i < n { wr(d.add(i), rd(s.add(i))); i += 1; }
    d
}
#[no_mangle]
pub unsafe extern "C" fn memset(d: *mut u8, c: i32, n: usize) -> *mut u8 { let mut i = 0; while i < n { wr(d.add(i), c as u8); i += 1; } d }
#[no_mangle]
pub unsafe extern "C" fn memcmp(a: *const u8, b: *const u8, n: usize) -> i32 {
    let mut i = 0;
    while i < n { let (x, y) = (rd(a.add(i)), rd(b.add(i))); if x != y { return x as i32 - y as i32; } i += 1; }
    0
}

// Core's selection kernels can lower an equality compare to bcmp. Supply the same
// volatile, allocation-free byte comparison rather than relying on a platform libc.
#[no_mangle]
pub unsafe extern "C" fn bcmp(a: *const u8, b: *const u8, n: usize) -> i32 { memcmp(a, b, n) }

/// V5.0.9988 — overlapping copies (report_copy.rs moves lines within its own buffers): forward when the target is lower, else from the end.
#[no_mangle]
pub unsafe extern "C" fn memmove(d: *mut u8, s: *const u8, n: usize) -> *mut u8 {
    const W: usize = core::mem::size_of::<usize>();
    if (d as usize) <= (s as usize) || (d as usize) >= (s as usize) + n {
        let mut i = 0;
        if (d as usize | s as usize) % W == 0 && (d as usize + W <= s as usize || d as usize >= s as usize + n) {
            while i + W <= n { wr(d.add(i) as *mut usize, rd(s.add(i) as *const usize)); i += W; }
        }
        while i < n { wr(d.add(i), rd(s.add(i))); i += 1; }
    } else {
        let mut i = n;
        while i > 0 { i -= 1; wr(d.add(i), rd(s.add(i))); }
    }
    d
}
