//! V5.0.9844 (R306, R307) — COPY FARM and COPY WAR. Owner, 29 Dec 2026 03:19: "honestly just build all that in rust bro". The
//! lab's second and third finds (lab/LAB_NOTES.md #2, #3), read from each launch's own facts, never a pooled grade.
//!
//! Each launch the phone heard is one row of four words in the caller's table: the ticker's hash (0: none), its birth (ms), its
//! opening cap in milli-SOL (the close of its first 10 s bar x supply; -1 until known) and its distinct buyers at the 15 s cut
//! (-1 until known). The verdict for a row is decided on what was known at that launch's own birth and 15 s facts: launches born
//! later never change it.
//!  - FARM: the same ticker launched 3+ times in an hour with the same opening cap (within 1 SOL, above 29 SOL, so a dev buy):
//!    one launcher repeating a template with its own buyers. hedwig, 2027, tapp, falcon9 on 27-28 Dec.
//!  - WAR: 2+ launches of a ticker inside 20 minutes (not a farm, not one same-second burst). Of the copies born in the wave's
//!    first 10 minutes, the one with the most buyers at 15 s leads (ties: the earliest). Every other copy follows.

pub const NONE: i32 = 0;
pub const FARM: i32 = 1;
pub const LEADER: i32 = 2;
pub const FOLLOWER: i32 = 3;
/// The ticker has same-cap copies already and this launch's opening cap is not known yet (its first 10 s bar).
pub const WAIT_CAP: i32 = 4;
/// The launch is in a wave's first 10 minutes and its own 15 s buyers are not known yet.
pub const WAIT_BUYERS: i32 = 5;

pub const W: usize = 4;
const HOUR_MS: i64 = 3_600_000;
const WAVE_MS: i64 = 1_200_000;
const LEAD_MS: i64 = 600_000;
const FARM_N: i32 = 3;
const CAP_FLOOR_MSOL: i64 = 29_000;
const CAP_NEAR_MSOL: i64 = 1_000;

/// The verdict for row `me` of the `n` rows in `rows`, or -1 on bad input.
pub fn verdict(rows: &[i64], n: usize, me: usize) -> i32 {
    if rows.len() < W * n || me >= n { return -1; }
    let key = rows[W * me];
    let born = rows[W * me + 1];
    let cap = rows[W * me + 2];
    let buyers = rows[W * me + 3];
    if key == 0 || born <= 0 { return NONE; }
    let same = |j: usize| -> bool { rows[W * j] == key && rows[W * j + 1] > 0 && born - rows[W * j + 1] >= 0 && born - rows[W * j + 1] <= HOUR_MS };
    // the farm
    if cap < 0 {
        // the opening cap is unknown: could it make a third same-cap copy? Two earlier copies within 2 SOL of each other could.
        let mut a = 0;
        while a < n {
            if a != me && same(a) && rows[W * a + 2] > CAP_FLOOR_MSOL {
                let mut b = a + 1;
                while b < n {
                    if b != me && same(b) && rows[W * b + 2] > CAP_FLOOR_MSOL && (rows[W * a + 2] - rows[W * b + 2]).abs() <= 2 * CAP_NEAR_MSOL { return WAIT_CAP; }
                    b += 1;
                }
            }
            a += 1;
        }
    } else {
        let mut same_cap = 0;
        let mut j = 0;
        while j < n {
            if same(j) && rows[W * j + 2] > CAP_FLOOR_MSOL && (rows[W * j + 2] - cap).abs() <= CAP_NEAR_MSOL { same_cap += 1; }
            j += 1;
        }
        if same_cap >= FARM_N { return FARM; }
    }
    // the wave: copies born up to 20 minutes before this one, this one included
    let in_wave = |j: usize| -> bool { same(j) && born - rows[W * j + 1] <= WAVE_MS };
    let (mut size, mut t0, mut burst) = (0, i64::MAX, true);
    let mut j = 0;
    while j < n {
        if in_wave(j) {
            size += 1;
            let bj = rows[W * j + 1];
            if bj < t0 { t0 = bj; }
            if bj / 1000 != born / 1000 { burst = false; }
        }
        j += 1;
    }
    if size < 2 || burst { return NONE; }
    if born - t0 > LEAD_MS { return FOLLOWER; }
    if buyers < 0 { return WAIT_BUYERS; }
    // the leader: most buyers at 15 s among the wave's first 10 minutes; a tie goes to the earliest, then the lower row
    let mut lead = me;
    let (mut lb, mut lt) = (buyers, born);
    j = 0;
    while j < n {
        if j != me && in_wave(j) && rows[W * j + 1] - t0 <= LEAD_MS {
            let bj = rows[W * j + 3];
            let tj = rows[W * j + 1];
            if bj > lb || (bj == lb && (tj < lt || (tj == lt && j < lead))) { lead = j; lb = bj; lt = tj; }
        }
        j += 1;
    }
    if lead == me { LEADER } else { FOLLOWER }
}
