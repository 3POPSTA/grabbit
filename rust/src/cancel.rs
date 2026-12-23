//! Stops a running job at once, including any program it started.

use std::sync::{Arc, Condvar, Mutex};
use std::time::Duration;

#[derive(Default)]
struct Inner {
    state: Mutex<State>,
    changed: Condvar,
}

#[derive(Default)]
struct State {
    cancelled: bool,
    children: Vec<u32>,
}

#[derive(Clone, Default)]
pub struct Cancel(Arc<Inner>);

impl Cancel {
    pub fn set(&self) {
        let mut state = self.0.state.lock().unwrap();
        state.cancelled = true;
        state.children.iter().for_each(|pid| kill_group(*pid));
        self.0.changed.notify_all();
    }

    pub fn is_set(&self) -> bool {
        self.0.state.lock().unwrap().cancelled
    }

    pub fn sleep(&self, time: Duration) {
        self.sleep_or(time, || false);
    }

    /// Waits, but returns early when cancelled or when `done` turns true.
    pub fn sleep_or(&self, time: Duration, done: impl Fn() -> bool) {
        const STEP: Duration = Duration::from_millis(25);
        let mut left = time;
        let mut state = self.0.state.lock().unwrap();
        while !state.cancelled && !left.is_zero() && !done() {
            let step = left.min(STEP);
            state = self.0.changed.wait_timeout(state, step).unwrap().0;
            left -= step;
        }
    }

    /// Registers a started program so that cancelling also ends it.
    pub fn track(&self, pid: u32) {
        let mut state = self.0.state.lock().unwrap();
        if state.cancelled {
            kill_group(pid);
        }
        state.children.push(pid);
    }

    /// Must be called before the program is waited for, so a reused id is never signalled.
    pub fn untrack(&self, pid: u32) {
        self.0.state.lock().unwrap().children.retain(|known| *known != pid);
    }
}

#[cfg(unix)]
fn kill_group(pid: u32) {
    // Programs are started as their own group, so FFmpeg started by the extractor ends too
    unsafe {
        libc::kill(-(pid as i32), libc::SIGKILL);
    }
}

#[cfg(not(unix))]
fn kill_group(_pid: u32) {}
