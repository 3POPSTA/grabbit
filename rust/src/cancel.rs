//! Stops a running job at once, including any program it started.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

#[derive(Default)]
struct Inner {
    /// The same as `State::cancelled`. Read for every block that arrives, so it must not need the lock.
    cancelled: AtomicBool,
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
        self.0.cancelled.store(true, Ordering::Release);
        state.children.iter().for_each(|pid| kill_group(*pid));
        self.0.changed.notify_all();
    }

    pub fn is_set(&self) -> bool {
        self.0.cancelled.load(Ordering::Acquire)
    }

    pub fn sleep(&self, time: Duration) {
        self.sleep_or(time, || false);
    }

    /// Makes everyone in `sleep_or` look at their condition again.
    pub fn wake(&self) {
        // Taking the lock first means that nobody is between looking and falling asleep
        let _state = self.0.state.lock().unwrap();
        self.0.changed.notify_all();
    }

    /// Waits, but returns early when cancelled, or when `done` turned true before a `wake`.
    pub fn sleep_or(&self, time: Duration, done: impl Fn() -> bool) {
        let until = Instant::now() + time;
        let mut state = self.0.state.lock().unwrap();
        while !state.cancelled && !done() {
            let left = until.saturating_duration_since(Instant::now());
            if left.is_zero() {
                return;
            }
            state = self.0.changed.wait_timeout(state, left).unwrap().0;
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
