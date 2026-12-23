use std::time::{SystemTime, UNIX_EPOCH};

pub fn now_ms() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64)
}

/// Today in the phone's time zone, such as "Dec 23".
pub fn date_label() -> String {
    const MONTHS: [&str; 12] = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    let (month, day) = month_and_day(now_ms() / 1000);
    format!("{} {day}", MONTHS[month])
}

#[cfg(unix)]
fn month_and_day(seconds: i64) -> (usize, i32) {
    let time = seconds as libc::time_t;
    // SAFETY: both pointers are valid for the call, and an all-zero tm is a valid value
    let local = unsafe {
        let mut local: libc::tm = std::mem::zeroed();
        libc::localtime_r(&time, &mut local);
        local
    };
    (local.tm_mon.clamp(0, 11) as usize, local.tm_mday)
}

#[cfg(not(unix))]
fn month_and_day(_seconds: i64) -> (usize, i32) {
    (0, 1) // only used by tests on the build computer
}
